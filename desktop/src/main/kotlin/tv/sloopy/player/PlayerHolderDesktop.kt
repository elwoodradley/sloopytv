package tv.sloopy.player

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import tv.sloopy.TLog
import tv.sloopy.core.player.StallWatch
import tv.sloopy.core.Redact
import tv.sloopy.data.AndroidHttp

data class AudioTrack(val id: String, val label: String, val selected: Boolean = false, val supported: Boolean = true)

data class PlayerState(
    val audioTracks: List<AudioTrack> = emptyList(),
    val audioManual: Boolean = false,
    val volume: Int = 100,
    val muted: Boolean = false,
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
    /** Frames per second of the video being decoded, 0 until known. */
    val frameRate: Float = 0f,
    /** Playback reached the end of a film or episode. */
    val ended: Boolean = false,
)

/** What [PlayerHolder.onFailed] hands the view model once the retries are spent. */
class PlaybackException(message: String) : Exception(message)

/**
 * One player for the whole app, as on Android, on libmpv instead of ExoPlayer: mpv (FFmpeg)
 * reads the stream, decodes with the GPU where it can, and hands finished frames to
 * [VideoSurface]. The same retry rules apply: three quiet reconnects, then [onFailed].
 *
 * The view model and screens use the same calls as on Android: [play], [stop], [state],
 * [position], [duration], and `player.isPlaying / play() / pause() / seekTo()`.
 */
class PlayerHolder(@Suppress("UNUSED_PARAMETER") context: Context) {
    private val _state = MutableStateFlow(PlayerState())
    val state: StateFlow<PlayerState> = _state

    private val stall = StallWatch()
    private var stableSince = 0L
    private var retries = 0
    private var currentUrl: String? = null
    private var currentLive = true
    var onFailed: ((PlaybackException) -> Unit)? = null

    val player: MpvPlayer = MpvPlayer(
        userAgent = AndroidHttp.USER_AGENT,
        onUpdate = { update -> onPlayerUpdate(update) },
    )

    fun setPassthrough(enabled: Boolean) = player.setPassthrough(enabled)
    fun selectAudio(id: String) = player.selectAudio(id)
    fun audioAuto() = player.selectAudio(null)

    fun setBuffer(mode: String) = player.setBuffer(mode)

    @Synchronized private fun onPlayerUpdate(u: MpvPlayer.Update) {
        when (u) {
            is MpvPlayer.Update.Props -> {
                val s = _state.value
                if (currentUrl != null && currentLive && !s.ended && s.error == null) {
                    val now = System.nanoTime() / 1_000_000
                    val frames = if (u.width > 0 && u.height > 0) player.frames.longValue else null
                    val verdict = stall.tick(now, u.buffering, u.playing, frames)
                    if (verdict != StallWatch.Verdict.OK) {
                        fail("The stream stopped responding", verdict.name)
                        return
                    }
                    if (!u.playing || stableSince == 0L) stableSince = if (u.playing) now else 0L
                    if (u.playing && now - stableSince >= 20000) retries = 0
                } else if (!currentLive && u.playing) retries = 0
                _state.value = s.copy(
                    isPlaying = u.playing, audioTracks = u.tracks, audioManual = u.manual, volume = u.volume, muted = u.muted,
                    isBuffering = u.buffering,
                    reconnecting = if (u.playing) false else s.reconnecting,
                    error = if (u.playing) null else s.error,
                    videoWidth = u.width, videoHeight = u.height,
                    positionMs = u.positionMs, durationMs = u.durationMs,
                    quality = u.quality ?: s.quality,
                    frameRate = if (u.fps > 0f) u.fps else s.frameRate,
                )
            }
            is MpvPlayer.Update.Ended -> {
                if (!currentLive) { _state.value = _state.value.copy(ended = true, isPlaying = false, isBuffering = false); return }
                // A live stream that ends is a dropped connection: reconnect like an error.
                fail("The stream ended", "eof")
            }
            is MpvPlayer.Update.Failed -> fail(u.message, u.detail)
        }
    }

    private fun fail(message: String, detail: String) {
        TLog.w { "player error: ${Redact.apply(detail)}" }
        val url = currentUrl ?: return
        stall.reset()
        stableSince = 0L
        if (retries < 3 && !detail.startsWith("unknown format")) {
            retries++
            _state.value = _state.value.copy(reconnecting = true)
            player.load(url, startMs = if (currentLive) 0 else player.currentPosition)
            return
        }
        currentUrl = null
        player.stopPlayback()
        _state.value = _state.value.copy(error = message, isPlaying = false, isBuffering = false, reconnecting = false)
        onFailed?.invoke(PlaybackException(message))
    }

    @Synchronized fun play(url: String, isLive: Boolean, startPositionMs: Long = 0) {
        val scheme = url.substringBefore(':').lowercase()
        if (scheme !in setOf("http", "https", "file")) {
            _state.value = PlayerState(isLive = isLive, error = if (scheme == "smb") "Recordings on a network share play on the TV app only for now" else "Not a stream address")
            return
        }
        stall.reset()
        stableSince = 0L
        currentUrl = url
        currentLive = isLive
        retries = 0
        _state.value = PlayerState(isLive = isLive, isBuffering = true)
        player.load(url, startMs = if (isLive) 0 else startPositionMs)
    }

    @Synchronized fun stop() {
        currentUrl = null
        player.stopPlayback()
        _state.value = PlayerState()
    }

    fun position(): Long = player.currentPosition
    fun duration(): Long = player.duration

    fun release() = player.release()
}
