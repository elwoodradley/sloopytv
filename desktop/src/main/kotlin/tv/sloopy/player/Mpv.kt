package tv.sloopy.player

import com.sun.jna.Callback
import com.sun.jna.Library
import com.sun.jna.Memory
import com.sun.jna.Native
import com.sun.jna.Pointer

/**
 * The slice of libmpv's C API the player uses (client.h, render.h), bound with JNA. libmpv comes
 * from the system's mpv package (Arch `mpv`, Debian/Ubuntu `libmpv2`, Fedora `mpv-libs`).
 */
internal interface LibMpv : Library {
    fun mpv_create(): Pointer?
    fun mpv_initialize(ctx: Pointer): Int
    fun mpv_terminate_destroy(ctx: Pointer)
    fun mpv_set_option_string(ctx: Pointer, name: String, value: String): Int
    fun mpv_set_property_string(ctx: Pointer, name: String, value: String): Int
    fun mpv_get_property_string(ctx: Pointer, name: String): Pointer?
    fun mpv_free(data: Pointer)
    fun mpv_command(ctx: Pointer, args: Array<String?>): Int
    fun mpv_command_async(ctx: Pointer, reply: Long, args: Array<String?>): Int
    fun mpv_wait_event(ctx: Pointer, timeout: Double): Pointer
    fun mpv_wakeup(ctx: Pointer)
    fun mpv_request_log_messages(ctx: Pointer, minLevel: String): Int
    fun mpv_error_string(error: Int): String

    fun mpv_render_context_create(res: Array<Pointer?>, mpv: Pointer, params: Pointer): Int
    fun mpv_render_context_set_update_callback(ctx: Pointer, cb: UpdateCallback?, data: Pointer?)
    fun mpv_render_context_update(ctx: Pointer): Long
    fun mpv_render_context_render(ctx: Pointer, params: Pointer): Int
    fun mpv_render_context_free(ctx: Pointer)

    fun interface UpdateCallback : Callback { fun invoke(data: Pointer?) }

    companion object {
        const val EVENT_NONE = 0
        const val EVENT_SHUTDOWN = 1
        const val EVENT_LOG_MESSAGE = 2
        const val EVENT_START_FILE = 6
        const val EVENT_END_FILE = 7
        const val EVENT_FILE_LOADED = 8
        const val EVENT_PLAYBACK_RESTART = 21

        const val END_FILE_REASON_EOF = 0
        const val END_FILE_REASON_ERROR = 4

        const val RENDER_PARAM_INVALID = 0
        const val RENDER_PARAM_API_TYPE = 1
        const val RENDER_PARAM_SW_SIZE = 17
        const val RENDER_PARAM_SW_FORMAT = 18
        const val RENDER_PARAM_SW_STRIDE = 19
        const val RENDER_PARAM_SW_POINTER = 20
        const val RENDER_UPDATE_FRAME = 1L

        /** Null when libmpv is not installed; the UI then says how to get it. */
        val instance: LibMpv? by lazy {
            if (com.sun.jna.Platform.isMac()) {
                listOf("/opt/homebrew/lib/libmpv.dylib", "/usr/local/lib/libmpv.dylib", "mpv")
                    .firstNotNullOfOrNull { runCatching { Native.load(it, LibMpv::class.java) }.getOrNull() }
            } else runCatching { Native.load("mpv", LibMpv::class.java) }
                .recoverCatching { Native.load("libmpv.so.2", LibMpv::class.java) }
                .getOrNull()
        }
    }
}

/** libc's setlocale: libmpv refuses to start unless numbers are formatted the C way. */
internal interface LibC : Library {
    fun setlocale(category: Int, locale: String?): Pointer?
    companion object {
        val LC_NUMERIC = if (com.sun.jna.Platform.isMac()) 4 else 1
        val instance: LibC by lazy { Native.load("c", LibC::class.java) }
    }
}

/** An array of mpv_render_param ({int type; void *data}, 16 bytes each on 64-bit), zero-terminated. */
internal class RenderParams(vararg params: Pair<Int, Pointer?>) {
    val memory = Memory(16L * (params.size + 1)).apply { clear() }
    init {
        params.forEachIndexed { i, (type, data) ->
            memory.setInt(16L * i, type)
            memory.setPointer(16L * i + 8, data)
        }
    }
}

internal fun cString(s: String): Memory = Memory(s.toByteArray().size + 1L).apply { clear(); setString(0, s) }
