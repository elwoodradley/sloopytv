package tv.sloopy.player

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.audio.AudioCapabilities
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import java.util.Locale
import tv.sloopy.core.player.AudioCandidate
import tv.sloopy.core.player.AudioPick
import tv.sloopy.core.player.StallWatch
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import tv.sloopy.TLog
import tv.sloopy.core.Redact
import tv.sloopy.data.AndroidHttp

/** One audio track of the stream, for the picker. `id` is "group:track" within the current stream. */
data class AudioTrack(val id: String, val label: String, val selected: Boolean, val supported: Boolean)

data class PlayerState(
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    val reconnecting: Boolean = false,
    val error: String? = null,
    val videoWidth: Int = 0,
    val videoHeight: Int = 0,
    val isLive: Boolean = true,
    val positionMs: Long = 0,
    val durationMs: Long = 0,
    /** e.g. "1080p · 50 fps · H.264 · AAC 2.0", once the decoders have started. */
    val quality: String? = null,
    /** Frames per second of the video being decoded, 0 until known. Drives refresh-rate matching. */
    val frameRate: Float = 0f,
    /** Playback reached the end of a film or episode. */
    val ended: Boolean = false,
    /** Every audio track the stream offers, in stream order, with the one playing marked. */
    val audioTracks: List<AudioTrack> = emptyList(),
    /** The viewer picked the audio track by hand (the picker shows it against Automatic). */
    val audioManual: Boolean = false,
)

/**
 * The stock renderers, except that with passthrough off the audio sink claims to be a plain
 * stereo PCM output, so Dolby and DTS tracks are decoded on the box instead of being sent as a
 * bitstream to the receiver. Decoded sound follows the box's own volume; a bitstream does not.
 */
@UnstableApi
private class SloopyRenderers(ctx: Context, private val passthrough: Boolean) : DefaultRenderersFactory(ctx) {
    override fun buildAudioSink(context: Context, enableFloatOutput: Boolean, enableAudioTrackPlaybackParams: Boolean): AudioSink? =
        if (passthrough) super.buildAudioSink(context, enableFloatOutput, enableAudioTrackPlaybackParams)
        else @Suppress("DEPRECATION") DefaultAudioSink.Builder(context).setAudioCapabilities(AudioCapabilities.DEFAULT_AUDIO_CAPABILITIES).build()
}

/**
 * One ExoPlayer for the whole app. Live TV uses MPEG-TS over HTTP or HLS; VOD is plain
 * progressive files. The data source is the shared OkHttp client, so the same scheme guard
 * and user agent apply, and nothing is ever logged.
 */
@UnstableApi
class PlayerHolder(context: Context) {
    private val _state = MutableStateFlow(PlayerState())
    val state: StateFlow<PlayerState> = _state

    private var retries = 0
    /** When the stream was last reopened; `retries` only clears after a stretch of good playback. */
    private var lastReopenAt = 0L
    private var currentUrl: String? = null
    /** Called once the retries are spent: the view model may switch to a copy or diagnose. */
    var onFailed: ((PlaybackException) -> Unit)? = null

    /**
     * The stall watch (see `StallWatch`): every two seconds on a live stream, reopen it when it
     * has been buffering for ten seconds or the picture has not moved for eight while "playing".
     * The buddy's report, 2026-12-08: "when a channel freezes it's stuck; flip away and back and
     * it's fine". The library only reports a failure when the connection breaks; a feed that goes
     * quiet with the socket open never fails, so nothing reopened it.
     */
    private val watch = StallWatch()
    private val handler = Handler(Looper.getMainLooper())
    private var watching = false
    private val tick = object : Runnable {
        override fun run() {
            if (!watching || currentUrl == null || !_state.value.isLive) return
            val p = player
            val now = SystemClock.elapsedRealtime()
            if (p.isPlaying && now - lastReopenAt > GOOD_RUN_MS) retries = 0
            val rendered = if (p.videoFormat != null) p.videoDecoderCounters?.let { it.ensureUpdated(); it.renderedOutputBufferCount.toLong() } else null
            when (watch.tick(now, p.playbackState == Player.STATE_BUFFERING && p.playWhenReady, p.isPlaying, rendered)) {
                StallWatch.Verdict.BUFFERING -> stalled("stuck buffering", "The stream stopped sending")
                StallWatch.Verdict.FROZEN -> stalled("picture frozen", "The picture froze and the stream would not come back")
                StallWatch.Verdict.OK -> {}
            }
            // `stalled` may have stopped the watch (retries spent): do not post the next tick then.
            if (watching) handler.postDelayed(this, TICK_MS)
        }
    }

    private fun startWatch() { handler.removeCallbacks(tick); watch.reset(); watching = true; handler.postDelayed(tick, TICK_MS) }
    private fun stopWatch() { watching = false; handler.removeCallbacks(tick) }

    /**
     * Tear the stream down and open it again, as the viewer would by changing channel and back.
     * `prepare()` alone does nothing unless the player is idle, so `stop()` first; that closes the
     * socket and the new prepare opens a fresh one at the live edge. False when the retries are
     * spent, so the caller can give up.
     */
    private fun reopen(why: String): Boolean {
        val url = currentUrl ?: return false
        if (retries >= MAX_RETRIES) return false
        retries++
        lastReopenAt = SystemClock.elapsedRealtime()
        TLog.w { "stream $why; reopening ($retries/$MAX_RETRIES) ${Redact.apply(url)}" }
        watch.reset()
        _state.value = _state.value.copy(reconnecting = true, error = null)
        val p = player
        p.stop()
        p.seekToDefaultPosition()
        p.prepare()
        p.play()
        return true
    }

    private fun stalled(why: String, text: String) {
        if (reopen(why)) return
        TLog.w { "stream $why; retries spent" }
        stopWatch()
        _state.value = _state.value.copy(error = text, isPlaying = false, isBuffering = false, reconnecting = false)
        onFailed?.invoke(PlaybackException(text, null, PlaybackException.ERROR_CODE_TIMEOUT))
    }

    private val appContext = context.applicationContext
    private var bufferMode = "large"
    private var passthrough = true
    /** Audio track groups of the current stream by picker id, for overrides. */
    private var audioGroups: Map<String, Pair<Tracks.Group, Int>> = emptyMap()
    /** The URL the automatic audio choice has already been made for, so it runs once per stream. */
    private var autoPickedUrl: String? = null
    private var manualAudio = false
    /** Rebuilt when the buffer size changes; Compose reads it as state so views re-attach. */
    var player: ExoPlayer by mutableStateOf(build("large"))
        private set

    /** Seconds of stream kept ahead: small for quick starts, large for shaky connections. */
    fun setBuffer(mode: String) {
        if (mode == bufferMode) return
        bufferMode = mode
        rebuild()
    }

    /** Dolby/DTS as a bitstream to the receiver (true, the default) or decoded to PCM on the box. */
    fun setPassthrough(on: Boolean) {
        if (on == passthrough) return
        passthrough = on
        rebuild()
    }

    private fun rebuild() {
        val url = currentUrl; val live = _state.value.isLive
        val pos = if (live) 0L else player.currentPosition
        val old = player
        stopWatch()
        old.stop(); old.release()
        player = build(bufferMode)
        if (url != null) play(url, live, pos)
    }

    private fun build(mode: String): ExoPlayer = ExoPlayer.Builder(appContext)
        .setRenderersFactory(
            SloopyRenderers(appContext, passthrough)
                .setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_PREFER)
                .setEnableDecoderFallback(true)
        )
        .setMediaSourceFactory(
            DefaultMediaSourceFactory(appContext)
                .setDataSourceFactory(
                    // http(s) through OkHttp; content:// and file:// (recordings) through the platform sources.
                    // smb:// (recordings on a network share) through SmbDataSource.
                    RecordTee.Factory(SmbDataSource.Factory(appContext, androidx.media3.datasource.DefaultDataSource.Factory(appContext, OkHttpDataSource.Factory(AndroidHttp.client).setUserAgent(AndroidHttp.USER_AGENT))))
                )
        )
        .setLoadControl(
            DefaultLoadControl.Builder()
                .setBufferDurationsMs(
                    when (mode) { "small" -> 6_000; "medium" -> 12_000; else -> 30_000 },
                    when (mode) { "small" -> 20_000; "medium" -> 45_000; else -> 120_000 },
                    1_200, 2_000,
                )
                .setPrioritizeTimeOverSizeThresholds(true)
                .build()
        )
        .setHandleAudioBecomingNoisy(true)
        .setWakeMode(C.WAKE_MODE_NETWORK)
        .build()
        .apply {
            // Subtitles off until the viewer turns them on from the track menu.
            trackSelectionParameters = trackSelectionParameters.buildUpon()
                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                .build()
            addListener(object : Player.Listener {
                override fun onIsPlayingChanged(isPlaying: Boolean) {
                    _state.value = _state.value.copy(isPlaying = isPlaying, error = if (isPlaying) null else _state.value.error, reconnecting = if (isPlaying) false else _state.value.reconnecting)
                    // Live streams clear their strikes from the watch after a good run; VOD has no watch.
                    if (isPlaying && !_state.value.isLive) retries = 0
                }
                override fun onPlaybackStateChanged(playbackState: Int) {
                    // A live feed whose server closes the connection cleanly "ends": no error, the
                    // last frame stays up. Treat it as a stall and reopen.
                    if (playbackState == Player.STATE_ENDED && _state.value.isLive && currentUrl != null) {
                        stalled("ended", "The stream ended and would not come back")
                        return
                    }
                    _state.value = _state.value.copy(
                        isBuffering = playbackState == Player.STATE_BUFFERING,
                        durationMs = if (duration == C.TIME_UNSET) 0 else duration,
                        ended = playbackState == Player.STATE_ENDED,
                    )
                }
                override fun onVideoSizeChanged(videoSize: androidx.media3.common.VideoSize) {
                    _state.value = _state.value.copy(videoWidth = videoSize.width, videoHeight = videoSize.height, quality = describe(videoSize.width, videoSize.height))
                }
                override fun onTracksChanged(tracks: Tracks) {
                    val s = _state.value
                    val q = describe(s.videoWidth, s.videoHeight) ?: s.quality   // early track events carry no formats yet
                    TLog.d { "stream quality: $q" }
                    val fps = player.videoFormat?.frameRate ?: 0f
                    _state.value = s.copy(quality = q, frameRate = if (fps > 0f) fps else s.frameRate)
                    audioTracksChanged(tracks)
                }
                override fun onPlayerError(error: PlaybackException) {
                    TLog.w { "player error ${error.errorCodeName}: ${Redact.apply(error.message)}" }
                    if (error.errorCode != PlaybackException.ERROR_CODE_DECODER_INIT_FAILED && reopen("failed (${error.errorCodeName})")) return
                    stopWatch()
                    _state.value = _state.value.copy(error = friendly(error), isPlaying = false, isBuffering = false, reconnecting = false)
                    onFailed?.invoke(error)
                }
            })
        }

    /**
     * Lists the stream's audio tracks for the picker, logs them, and once per stream, after the
     * library has made its choice, moves to the track `AudioPick` prefers when that differs: a
     * main track over audio description or commentary, the box's language, then the most
     * channels. A viewer's own pick (`selectAudio`) stands until the next stream.
     */
    private fun audioTracksChanged(tracks: Tracks) {
        val groups = tracks.groups.filter { it.type == C.TRACK_TYPE_AUDIO }
        val byId = LinkedHashMap<String, Pair<Tracks.Group, Int>>()
        val cands = ArrayList<AudioCandidate>()
        val infos = ArrayList<AudioTrack>()
        groups.forEachIndexed { gi, g ->
            for (ti in 0 until g.length) {
                val f = g.getTrackFormat(ti)
                val id = "$gi:$ti"
                byId[id] = g to ti
                val desc = f.roleFlags and C.ROLE_FLAG_DESCRIBES_VIDEO != 0
                val comm = f.roleFlags and C.ROLE_FLAG_COMMENTARY != 0
                val main = f.roleFlags and C.ROLE_FLAG_MAIN != 0
                val ok = g.isTrackSupported(ti)
                cands.add(AudioCandidate(id, ok, f.language, f.label, f.channelCount, f.bitrate, desc, comm, main))
                val parts = ArrayList<String>()
                languageName(f.language)?.let { parts.add(it) }
                codecName(f.sampleMimeType)?.let { parts.add(it) }
                channelsName(f.channelCount)?.let { parts.add(it) }
                if (desc) parts.add("audio description") else if (comm) parts.add("commentary") else if (main) parts.add("main")
                f.label?.takeIf { it.isNotBlank() && parts.none { p -> p.equals(it, true) } }?.let { parts.add(it) }
                if (!ok) parts.add("not playable on this box")
                infos.add(AudioTrack(id, parts.joinToString(" · ").ifEmpty { "Track ${infos.size + 1}" }, g.isTrackSelected(ti), ok))
            }
        }
        audioGroups = byId
        _state.value = _state.value.copy(audioTracks = infos, audioManual = manualAudio)
        TLog.d { "audio tracks: " + infos.joinToString(" | ") { (if (it.selected) "* " else "") + it.label }.ifEmpty { "none" } }
        val url = currentUrl ?: return
        val selected = infos.firstOrNull { it.selected } ?: return   // the library has not chosen yet
        if (manualAudio || autoPickedUrl == url) return
        autoPickedUrl = url
        val best = AudioPick.best(cands, Locale.getDefault().language) ?: return
        if (best.id == selected.id || !best.supported) return
        val (g, ti) = byId[best.id] ?: return
        TLog.d { "audio: library chose ${selected.label}; switching to ${infos.first { it.id == best.id }.label}" }
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .setOverrideForType(TrackSelectionOverride(g.mediaTrackGroup, ti)).build()
    }

    /** The viewer's pick from the audio menu; holds until the next stream. */
    fun selectAudio(id: String) {
        val (g, ti) = audioGroups[id] ?: return
        manualAudio = true
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .setOverrideForType(TrackSelectionOverride(g.mediaTrackGroup, ti)).build()
    }

    /** Back to the automatic choice for this stream. */
    fun audioAuto() {
        manualAudio = false
        autoPickedUrl = null
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon().clearOverridesOfType(C.TRACK_TYPE_AUDIO).build()
    }

    private fun languageName(code: String?): String? {
        val c = code?.trim()?.takeIf { it.isNotEmpty() && !it.equals("und", true) } ?: return null
        val name = runCatching { Locale.forLanguageTag(c).getDisplayLanguage(Locale.getDefault()) }.getOrNull()
        return if (name.isNullOrBlank() || name.equals(c, true)) c.uppercase() else name
    }

    private fun channelsName(ch: Int): String? = when (ch) { 1 -> "mono"; 2 -> "2.0"; 6 -> "5.1"; 8 -> "7.1"; else -> if (ch > 0) "$ch ch" else null }

    /** Human line for the badge from the formats the player is actually decoding. */
    private fun describe(w: Int, h: Int): String? {
        val v = player.videoFormat
        // During an audio track switch the renderer has no format for a moment; the selected
        // track's own format keeps the badge's audio part from blinking out.
        val a = player.audioFormat ?: player.currentTracks.groups.firstOrNull { it.type == C.TRACK_TYPE_AUDIO && it.isSelected }
            ?.let { g -> (0 until g.length).firstOrNull { g.isTrackSelected(it) }?.let { g.getTrackFormat(it) } }
        if (v == null && a == null && h <= 0) return null
        val parts = ArrayList<String>()
        val height = if (h > 0) h else v?.height ?: 0
        if (height > 0) parts.add(
            when {
                height >= 2000 -> "4K"
                height >= 1000 -> "1080p"
                height >= 700 -> "720p"
                height >= 500 -> "576p"
                else -> "${height}p"
            }
        )
        val fps = v?.frameRate ?: 0f
        if (fps > 0f) parts.add(if (fps % 1f == 0f) "${fps.toInt()} fps" else "%.2f fps".format(fps))
        codecName(v?.sampleMimeType)?.let { parts.add(it) }
        val audio = codecName(a?.sampleMimeType)
        if (audio != null) {
            val ch = a?.channelCount ?: 0
            parts.add(audio + when (ch) { 1 -> " mono"; 2 -> " 2.0"; 6 -> " 5.1"; 8 -> " 7.1"; else -> "" })
        }
        return parts.takeIf { it.isNotEmpty() }?.joinToString(" · ")
    }

    private fun codecName(mime: String?): String? = when (mime) {
        null -> null
        androidx.media3.common.MimeTypes.VIDEO_H264 -> "H.264"
        androidx.media3.common.MimeTypes.VIDEO_H265 -> "H.265"
        androidx.media3.common.MimeTypes.VIDEO_MPEG2 -> "MPEG-2"
        androidx.media3.common.MimeTypes.VIDEO_VP9 -> "VP9"
        androidx.media3.common.MimeTypes.VIDEO_AV1 -> "AV1"
        androidx.media3.common.MimeTypes.AUDIO_AAC -> "AAC"
        androidx.media3.common.MimeTypes.AUDIO_AC3 -> "AC-3"
        androidx.media3.common.MimeTypes.AUDIO_E_AC3, androidx.media3.common.MimeTypes.AUDIO_E_AC3_JOC -> "E-AC-3"
        androidx.media3.common.MimeTypes.AUDIO_MPEG, androidx.media3.common.MimeTypes.AUDIO_MPEG_L2 -> "MP2"
        androidx.media3.common.MimeTypes.AUDIO_DTS -> "DTS"
        androidx.media3.common.MimeTypes.AUDIO_OPUS -> "Opus"
        else -> mime.substringAfter('/').uppercase().take(8)
    }

    fun play(url: String, isLive: Boolean, startPositionMs: Long = 0) {
        _state.value = _state.value.copy(frameRate = 0f)
        currentUrl = url
        RecordTee.playingUrl = if (isLive) url else null
        retries = 0
        // Audio overrides are per stream: a pick made on one channel must not pin a track group
        // index on the next.
        manualAudio = false; autoPickedUrl = null; audioGroups = emptyMap()
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon().clearOverridesOfType(C.TRACK_TYPE_AUDIO).build()
        _state.value = PlayerState(isLive = isLive, isBuffering = true)
        val item = MediaItem.Builder().setUri(url).apply {
            if (isLive) setLiveConfiguration(MediaItem.LiveConfiguration.Builder().setTargetOffsetMs(6_000).build())
        }.build()
        player.setMediaItem(item, if (isLive || startPositionMs <= 0) C.TIME_UNSET else startPositionMs)
        player.prepare()
        player.playWhenReady = true
        if (isLive) startWatch() else stopWatch()
    }

    fun stop() {
        stopWatch()
        currentUrl = null
        RecordTee.playingUrl = null      // a recording riding this stream switches to its own download
        player.stop()
        player.clearMediaItems()
        _state.value = PlayerState()
    }

    fun position(): Long = player.currentPosition
    fun duration(): Long = if (player.duration == C.TIME_UNSET) 0 else player.duration

    fun release() {
        stopWatch()
        player.release()
    }

    private companion object {
        const val TICK_MS = 2_000L
        const val MAX_RETRIES = 3
        /** Playing this long after a reopen clears the strike count. */
        const val GOOD_RUN_MS = 20_000L
    }

    private fun friendly(e: PlaybackException): String = when (e.errorCode) {
        PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
        PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT -> "No connection to the stream"
        PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS -> {
            val code = (e.cause as? androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException)?.responseCode
            "The provider refused this stream" + (if (code != null) " (HTTP $code)" else "") + ". Often the connection limit, or the account."
        }
        PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND -> "Stream not found on the provider"
        PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED,
        PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED -> "The stream is not in a format this box can play"
        PlaybackException.ERROR_CODE_DECODER_INIT_FAILED -> "This box has no decoder for the stream's video codec"
        PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW -> "Fell behind the live stream"
        else -> "Playback failed (${e.errorCodeName.removePrefix("ERROR_CODE_").lowercase().replace('_', ' ')})"
    }
}
