package tv.sloopy

import tv.sloopy.core.Redact

/**
 * The only logger in the app. Every message is passed through [Redact]; nothing is written
 * unless the app runs with SLOOPY_DEBUG=1 (or -Dsloopy.debug=true), and then only to stderr.
 */
object TLog {
    private val enabled = BuildConfig.DEBUG
    private fun out(level: String, s: String) = System.err.println("Sloopy $level ${Redact.apply(s)}")

    fun d(msg: () -> String) { if (enabled) out("D", msg()) }
    fun i(msg: () -> String) { if (enabled) out("I", msg()) }
    fun w(msg: () -> String) { if (enabled) out("W", msg()) }
    fun e(t: Throwable? = null, msg: () -> String) {
        if (enabled) out("E", Redact.apply(msg()) + (t?.let { " | " + Redact.apply(it) } ?: ""))
    }

    /** A user-facing message for an exception, scrubbed. */
    fun userMessage(t: Throwable): String = Redact.apply(t.message ?: t::class.simpleName ?: "Something went wrong")
}
