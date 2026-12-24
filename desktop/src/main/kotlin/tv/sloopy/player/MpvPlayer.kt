package tv.sloopy.player

import androidx.compose.runtime.mutableLongStateOf
import kotlinx.serialization.json.*
import com.sun.jna.Memory
import com.sun.jna.Pointer
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.ImageInfo
import tv.sloopy.TLog
import tv.sloopy.core.Redact
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit

/**
 * libmpv driven from two threads of its own:
 *  - events: waits on mpv's event queue, reads the playback properties four times a second and
 *    reports them through [onUpdate];
 *  - render: woken by mpv when a new frame is due, renders it with mpv's software renderer
 *    straight into a Skia bitmap (decoding itself uses the GPU when the system allows), then
 *    swaps it to the front for [VideoSurface] to draw.
 *
 * The frame is rendered at the picture's own aspect, no larger than the source and no larger
 * than the surface showing it, so a 1080p channel in the guide's small preview costs little.
 *
 * The API mirrors the ExoPlayer calls the shared screens make: [isPlaying], [play], [pause],
 * [seekTo], [currentPosition], [duration].
 */
class MpvPlayer(private val userAgent: String, private val onUpdate: (Update) -> Unit) {
    sealed class Update {
        data class Props(
            val playing: Boolean, val buffering: Boolean, val width: Int, val height: Int,
            val positionMs: Long, val durationMs: Long, val quality: String?, val fps: Float,
            val tracks: List<AudioTrack>, val manual: Boolean, val volume: Int, val muted: Boolean,
        ) : Update()
        data object Ended : Update()
        data class Failed(val message: String, val detail: String) : Update()
    }

    private val lib = LibMpv.instance
    /** Null when libmpv is missing or would not start; [unavailable] says why. */
    private val handle: Pointer?
    private var render: Pointer? = null
    val unavailable: String?

    @Volatile var isPlaying = false; private set
    @Volatile var currentPosition = 0L; private set
    @Volatile var duration = 0L; private set
    @Volatile private var released = false
    @Volatile private var loaded = false
    @Volatile private var lastHttpError: String? = null
    private val events = Thread(::eventLoop, "mpv-events").apply { isDaemon = true }
    private val frameSignal = Semaphore(0)
    private val updateCallback = LibMpv.UpdateCallback { frameSignal.release() }

    init {
        var h: Pointer? = null
        var why: String? = null
        if (lib == null) why = if (com.sun.jna.Platform.isMac()) "Install mpv with Homebrew (brew install mpv), then reopen SloopyTV." else "SloopyTV needs mpv to play video. Install it with your package manager (Arch: mpv · Debian/Ubuntu: libmpv2 · Fedora: mpv-libs) and start SloopyTV again."
        else {
            runCatching { LibC.instance.setlocale(LibC.LC_NUMERIC, "C") }
            h = lib.mpv_create()
            if (h == null) why = "mpv could not start"
            else {
                // Ours alone: none of the user's mpv.conf, scripts, key bindings or youtube-dl.
                for ((k, v) in listOf(
                    "config" to "no", "load-scripts" to "no", "ytdl" to "no", "osc" to "no",
                    "input-default-bindings" to "no", "input-vo-keyboard" to "no", "terminal" to "no",
                    "vo" to "libmpv", "hwdec" to "auto-copy-safe", "keep-open" to "no", "idle" to "yes",
                    "sid" to "no", "sub-auto" to "no", "audio-client-name" to "SloopyTV", "title" to "SloopyTV",
                    "user-agent" to userAgent, "network-timeout" to "12",
                    "stream-lavf-o" to "reconnect=1,reconnect_streamed=1,reconnect_on_network_error=1,reconnect_delay_max=4",
                    "demuxer-seekable-cache" to "yes", "cache" to "yes", "cache-secs" to "30", "demuxer-max-bytes" to "300MiB", "demuxer-max-back-bytes" to "50MiB",
                    "video-sync" to "audio", "framedrop" to "vo",
                )) lib.mpv_set_option_string(h, k, v)
                if (lib.mpv_initialize(h) < 0) { why = "mpv could not start"; lib.mpv_terminate_destroy(h); h = null }
                else {
                    lib.mpv_request_log_messages(h, "warn")
                    val api = cString("sw")
                    val out = arrayOfNulls<Pointer>(1)
                    val params = RenderParams(LibMpv.RENDER_PARAM_API_TYPE to api)
                    if (lib.mpv_render_context_create(out, h, params.memory) < 0 || out[0] == null) {
                        why = "mpv's video output could not start"
                    } else render = out[0]
                }
            }
        }
        handle = h
        unavailable = why
        if (h != null) {
            events.start()
            if (render != null) {
                lib!!.mpv_render_context_set_update_callback(render!!, updateCallback, null)
                Thread(::renderLoop, "mpv-render").apply { isDaemon = true; priority = Thread.MAX_PRIORITY - 1 }.start()
            }
        }
    }

    // ---- control -----------------------------------------------------------------------------

    private fun command(vararg args: String) { val h = handle ?: return; lib!!.mpv_command(h, arrayOf(*args, null)) }
    private fun set(name: String, value: String) { val h = handle ?: return; lib!!.mpv_set_property_string(h, name, value) }
    private fun get(name: String): String? {
        val h = handle ?: return null
        val p = lib!!.mpv_get_property_string(h, name) ?: return null
        return try { p.getString(0) } finally { lib.mpv_free(p) }
    }

    @Volatile private var manualAudio = false
    private var tracks = emptyList<AudioTrack>()

    fun selectAudio(id: String?) {
        manualAudio = id != null
        set("aid", id ?: "auto")
    }

    fun setPassthrough(enabled: Boolean) {
        set("audio-spdif", if (enabled) "ac3,eac3,dts" else "")
    }

    fun rewindBuffer(mib: Int) = set("demuxer-max-back-bytes", "${mib.coerceIn(16, 512)}MiB")

    /** Only seek within an actual demuxer range, never ask a provider to open a second stream. */
    fun jumpInCache(seconds: Int?): Boolean {
        val time = get("time-pos")?.toDoubleOrNull() ?: return false
        val ms = cacheTarget(get("demuxer-cache-state") ?: return false, time, seconds) ?: return false
        seekTo(ms)
        if (seconds == null) play()
        return true
    }
    fun hardware(enabled: Boolean) = set("hwdec", if (enabled) "auto-copy-safe" else "no")
    fun subtitle(id: String) = set("sid", id)
    fun subtitles(): List<Pair<String, String>> {
        val count = get("track-list/count")?.toIntOrNull() ?: return emptyList()
        return (0 until count).mapNotNull { i ->
            val path = "track-list/$i"
            if (get("$path/type") != "sub") return@mapNotNull null
            val id = get("$path/id") ?: return@mapNotNull null
            id to listOfNotNull(get("$path/lang"), get("$path/title")).joinToString(" · ").ifBlank { "Track $id" }
        }
    }
    fun delayAudio(ms: Int) = set("audio-delay", (ms / 1000.0).toString())
    fun aspect(ratio: String) = set("video-aspect-override", ratio)
    fun diagnostics(): String = listOfNotNull(
        get("hwdec-current")?.let { "Decoder: $it" }, get("frame-drop-count")?.let { "Dropped frames: $it" },
        get("demuxer-cache-duration")?.toDoubleOrNull()?.let { "Buffer: %.1f s".format(it) },
        get("video-bitrate")?.toDoubleOrNull()?.let { "%.2f Mbps".format(it / 1e6) }
    ).joinToString("   ·   ")

    fun setVolume(percent: Int) {
        set("volume", percent.coerceIn(0, 130).toString())
        set("mute", "no")
    }

    private fun audioTracks(): List<AudioTrack> {
        val count = get("track-list/count")?.toIntOrNull() ?: return emptyList()
        return (0 until count).mapNotNull { i ->
            val path = "track-list/$i"
            if (get("$path/type") != "audio") return@mapNotNull null
            val id = get("$path/id") ?: return@mapNotNull null
            val label = listOfNotNull(get("$path/lang"), get("$path/title"), get("$path/codec"),
                get("$path/audio-channels")?.let { "$it ch" }).joinToString(" · ").ifBlank { "Track $id" }
            AudioTrack(id, label)
        }
    }

    fun load(url: String, startMs: Long = 0) {
        if (handle == null) { onUpdate(Update.Failed(unavailable ?: "mpv is not available", "unavailable")); return }
        selectAudio(null)
        lastHttpError = null
        loaded = false
        clearPicture()
        set("start", if (startMs > 0) "+" + "%.3f".format(java.util.Locale.ROOT, startMs / 1000.0) else "none")
        set("pause", "no")
        // File.toURI() uses file:/path. mpv expects file:///path.
        val source = if (url.startsWith("file:/") && !url.startsWith("file://")) {
            "file://" + url.removePrefix("file:")
        } else url
        command("loadfile", source, "replace")
    }

    fun stopPlayback() { loaded = false; command("stop"); isPlaying = false; currentPosition = 0; duration = 0 }

    fun play() = set("pause", "no")
    fun pause() = set("pause", "yes")
    fun seekTo(ms: Long) = command("seek", "%.3f".format(java.util.Locale.ROOT, ms / 1000.0), "absolute")
    /** Kept as a property for the screens that read `p.playWhenReady`. */
    var playWhenReady: Boolean
        get() = get("pause") != "yes"
        set(v) = set("pause", if (v) "no" else "yes")

    fun setBuffer(mode: String) {
        set("cache-secs", when (mode) { "small" -> "6"; "medium" -> "12"; else -> "30" })
        set("demuxer-max-bytes", when (mode) { "small" -> "50MiB"; "medium" -> "120MiB"; else -> "300MiB" })
    }

    /** Volume in percent, 0..130. */
    fun changeVolume(delta: Int): Int {
        val v = ((get("volume")?.toDoubleOrNull() ?: 100.0) + delta).coerceIn(0.0, 130.0)
        set("volume", "%.0f".format(java.util.Locale.ROOT, v)); set("mute", "no")
        return v.toInt()
    }
    fun toggleMute(): Boolean { val m = get("mute") != "yes"; set("mute", if (m) "yes" else "no"); return m }

    @Synchronized fun release() {
        if (released) return
        released = true
        frameSignal.release()
        val h = handle ?: return
        // A property read after mpv_wait_event can otherwise race native handle destruction.
        lib!!.mpv_wakeup(h)
        events.join()
        synchronized(renderLock) { render?.let { lib!!.mpv_render_context_free(it) }; render = null }
        lib!!.mpv_terminate_destroy(h)
    }

    // ---- events and properties -----------------------------------------------------------------

    private fun eventLoop() {
        val h = handle ?: return
        var lastProps = 0L
        while (!released) {
            val ev = lib!!.mpv_wait_event(h, 0.25)
            if (released) return
            when (ev.getInt(0)) {
                LibMpv.EVENT_SHUTDOWN -> return
                LibMpv.EVENT_LOG_MESSAGE -> ev.getPointer(16)?.let { onLog(it) }
                LibMpv.EVENT_FILE_LOADED -> { tracks = audioTracks(); loaded = true }
                LibMpv.EVENT_END_FILE -> {
                    val data = ev.getPointer(16)
                    val reason = data?.getInt(0) ?: -1
                    val err = data?.getInt(4) ?: 0
                    loaded = false
                    when (reason) {
                        LibMpv.END_FILE_REASON_EOF -> onUpdate(Update.Ended)
                        LibMpv.END_FILE_REASON_ERROR -> onUpdate(failure(err))
                    }
                }
            }
            val now = System.currentTimeMillis()
            if (now - lastProps >= 250) { lastProps = now; readProps() }
        }
    }

    private fun onLog(p: Pointer) {
        val text = p.getPointer(16)?.getString(0)?.trim() ?: return
        Regex("HTTP error (\\d{3})").find(text)?.let { lastHttpError = it.groupValues[1] }
        if (text.contains("Connection refused") || text.contains("timed out", true) || text.contains("Failed to resolve")) lastHttpError = lastHttpError ?: "net"
        TLog.d { "mpv: " + Redact.apply(text) }
    }

    private fun failure(err: Int): Update.Failed {
        val code = lastHttpError
        val detail = runCatching { lib!!.mpv_error_string(err) }.getOrDefault("error $err")
        return when {
            code == "404" -> Update.Failed("Stream not found on the provider", "http 404")
            code == "net" -> Update.Failed("No connection to the stream", "network")
            code != null -> Update.Failed("The provider refused this stream (HTTP $code). Often the connection limit, or the account.", "http $code")
            err == -17 -> Update.Failed("The stream is not in a format this computer can play", "unknown format")
            err == -13 || err == -16 -> Update.Failed("No connection to the stream", detail)
            else -> Update.Failed("Playback failed ($detail)", detail)
        }
    }

    private fun readProps() {
        val idle = get("idle-active") == "yes"
        val paused = get("pause") == "yes"
        val cachePause = get("paused-for-cache") == "yes"
        val coreIdle = get("core-idle") == "yes"
        val w = get("dwidth")?.toIntOrNull() ?: 0
        val hgt = get("dheight")?.toIntOrNull() ?: 0
        videoW = w; videoH = hgt
        val playing = loaded && !idle && !paused && !coreIdle
        val buffering = !idle && !paused && (cachePause || !loaded || (coreIdle && get("seeking") != "yes" && !playing))
        currentPosition = ((get("time-pos")?.toDoubleOrNull() ?: 0.0) * 1000).toLong()
        duration = ((get("duration")?.toDoubleOrNull() ?: 0.0) * 1000).toLong()
        isPlaying = playing
        val fps = (get("container-fps") ?: get("estimated-vf-fps"))?.toFloatOrNull() ?: 0f
        if (loaded) {
            val selected = get("aid")
            tracks = tracks.map { it.copy(selected = it.id == selected) }
        }
        onUpdate(Update.Props(playing, buffering, w, hgt, currentPosition, duration, if (loaded) describe(hgt, fps) else null, fps,
            if (loaded) tracks else emptyList(), manualAudio, get("volume")?.toDoubleOrNull()?.toInt() ?: 100, get("mute") == "yes"))
    }

    private fun describe(h: Int, fps: Float): String? {
        val parts = ArrayList<String>()
        if (h > 0) parts.add(when { h >= 2000 -> "4K"; h >= 1000 -> "1080p"; h >= 700 -> "720p"; h >= 500 -> "576p"; else -> "${h}p" })
        if (fps > 0f) parts.add(if (fps % 1f == 0f) "${fps.toInt()} fps" else "%.2f fps".format(fps))
        when (val v = get("video-format")) {
            null -> {}
            "h264" -> parts.add("H.264"); "hevc" -> parts.add("H.265"); "mpeg2video" -> parts.add("MPEG-2")
            "vp9" -> parts.add("VP9"); "av1" -> parts.add("AV1"); else -> parts.add(v.uppercase().take(8))
        }
        get("audio-codec-name")?.let { a ->
            val name = when (a) { "aac", "aac_latm" -> "AAC"; "ac3" -> "AC-3"; "eac3" -> "E-AC-3"; "mp2", "mp3" -> "MP2"; "dts" -> "DTS"; "opus" -> "Opus"; else -> a.uppercase().take(8) }
            val ch = get("audio-params/channel-count")?.toIntOrNull() ?: 0
            parts.add(name + when (ch) { 1 -> " mono"; 2 -> " 2.0"; 6 -> " 5.1"; 8 -> " 7.1"; else -> "" })
        }
        return parts.takeIf { it.isNotEmpty() }?.joinToString(" · ")
    }

    // ---- frames --------------------------------------------------------------------------------

    @Volatile private var videoW = 0
    @Volatile private var videoH = 0
    @Volatile private var viewW = 640
    @Volatile private var viewH = 360

    private val renderLock = Any()
    private val frontLock = Any()
    private var back: Bitmap? = null
    /** The newest finished frame; read under [frontLock]. */
    internal var front: Bitmap? = null
        private set
    /** Bumped for every new frame, so the surface redraws (draw phase only). */
    internal val frames = mutableLongStateOf(0L)

    private val viewSizes = HashMap<Any, Pair<Int, Int>>()

    /** Each surface on screen reports its pixel size; frames are rendered for the largest. */
    internal fun setViewSize(owner: Any, w: Int, h: Int) = synchronized(viewSizes) {
        if (w > 0 && h > 0) viewSizes[owner] = w to h else viewSizes.remove(owner)
        val big = viewSizes.values.maxByOrNull { it.first * it.second } ?: (640 to 360)
        viewW = big.first; viewH = big.second
        frameSignal.release()
    }

    internal inline fun <T> withFront(block: (Bitmap?) -> T): T = synchronized(frontLock) { block(front) }

    private fun targetSize(): Pair<Int, Int> {
        val vw = videoW; val vh = videoH
        if (vw <= 0 || vh <= 0) return viewW.coerceAtLeast(16) to viewH.coerceAtLeast(16)
        val scale = minOf(viewW.toDouble() / vw, viewH.toDouble() / vh, 1.0)
        return (vw * scale).toInt().coerceAtLeast(16) to (vh * scale).toInt().coerceAtLeast(16)
    }

    private fun renderLoop() {
        val size = Memory(8)
        val stride = Memory(8)
        val format = cString("bgr0")   // B, G, R, unused: Skia's BGRA_8888 with alpha ignored
        while (!released) {
            frameSignal.tryAcquire(100, TimeUnit.MILLISECONDS)
            frameSignal.drainPermits()
            if (released) return
            synchronized(renderLock) {
                val ctx = render ?: return
                val flags = lib!!.mpv_render_context_update(ctx)
                if (flags and LibMpv.RENDER_UPDATE_FRAME == 0L) return@synchronized
                val (w, h) = targetSize()
                var bmp = back
                if (bmp == null || bmp.width != w || bmp.height != h) {
                    bmp?.close()
                    bmp = Bitmap().apply { allocPixels(ImageInfo(w, h, ColorType.BGRA_8888, ColorAlphaType.OPAQUE)) }
                }
                val pixels = bmp.peekPixels() ?: return@synchronized
                size.setInt(0, w); size.setInt(4, h)
                stride.setLong(0, bmp.rowBytes.toLong())
                val params = RenderParams(
                    LibMpv.RENDER_PARAM_SW_SIZE to size,
                    LibMpv.RENDER_PARAM_SW_FORMAT to format,
                    LibMpv.RENDER_PARAM_SW_STRIDE to stride,
                    LibMpv.RENDER_PARAM_SW_POINTER to Pointer(pixels.addr),
                )
                val r = lib.mpv_render_context_render(ctx, params.memory)
                pixels.close()
                if (r < 0) { back = bmp; return@synchronized }
                bmp.notifyPixelsChanged()
                synchronized(frontLock) { back = front; front = bmp }
                frames.longValue++
            }
        }
    }

    /** Drops the last picture (a channel change cuts to black, never a frozen frame). */
    internal fun clearPicture() = synchronized(frontLock) { front?.close(); front = null; frames.longValue++ }
}

// libmpv exposes this node as a single JSON value. Its array indices are not property paths.
internal fun cacheTarget(state: String, time: Double, seconds: Int?): Long? = runCatching {
    val ranges = Json.parseToJsonElement(state).jsonObject["seekable-ranges"]?.jsonArray
    ranges?.firstNotNullOfOrNull { range ->
        val start = range.jsonObject["start"]?.jsonPrimitive?.doubleOrNull ?: return@firstNotNullOfOrNull null
        val end = range.jsonObject["end"]?.jsonPrimitive?.doubleOrNull ?: return@firstNotNullOfOrNull null
        if (time !in start..end || end <= start) return@firstNotNullOfOrNull null
        val target = if (seconds == null) maxOf(time, end - 1) else (time + seconds).coerceIn(start, end)
        if (seconds != null && target == time) null else kotlin.math.ceil(target * 1000).toLong()
    }
}.getOrNull()
