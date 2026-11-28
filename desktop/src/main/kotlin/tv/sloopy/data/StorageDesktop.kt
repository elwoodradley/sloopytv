package tv.sloopy.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import tv.sloopy.TLog
import java.io.File

/** Free space and the one failure that must never close the app, a full disk (see the Android twin). */
object Storage {
    private val _full = MutableStateFlow<String?>(null)
    val full: StateFlow<String?> = _full

    fun freeBytes(path: String): Long = runCatching { File(path).let { if (it.exists()) it else it.parentFile }.usableSpace }.getOrDefault(-1L)
    fun totalBytes(path: String): Long = runCatching { File(path).let { if (it.exists()) it else it.parentFile }.totalSpace }.getOrDefault(-1L)
    fun mb(b: Long): Long = b / 1_000_000

    fun isNoSpace(t: Throwable?): Boolean {
        var c = t; var depth = 0
        while (c != null && depth++ < 8) {
            val m = c.message ?: ""
            if (m.contains("ENOSPC") || m.contains("No space left", ignoreCase = true) || m.contains("disk is full", ignoreCase = true) || m.contains("SQLITE_FULL")) return true
            c = c.cause
        }
        return false
    }

    fun noteFull(t: Throwable) {
        TLog.w { "storage full: ${TLog.userMessage(t)}" }
        _full.value = "Storage is full on this computer · settings and the guide cannot be saved until space is freed"
    }

    fun clearIfRoom(path: String) { if (_full.value != null && freeBytes(path) > 64L * 1024 * 1024) _full.value = null }

    /** "Linux 6.x · 120.4 GB free of 500 GB · 32.0 GB memory", for About. */
    fun deviceLine(context: Context): String {
        val path = context.filesDir.path
        val free = freeBytes(path); val total = totalBytes(path)
        val mem = runCatching { (java.lang.management.ManagementFactory.getOperatingSystemMXBean() as com.sun.management.OperatingSystemMXBean).totalMemorySize }.getOrDefault(0L)
        val distro = runCatching { File("/etc/os-release").readLines().firstOrNull { it.startsWith("PRETTY_NAME=") }?.substringAfter('=')?.trim('"') }.getOrNull()
        return "${distro ?: "Linux"} · kernel ${System.getProperty("os.version")} · ${"%.1f".format(free / 1e9)} GB free of ${"%.0f".format(total / 1e9)} GB · ${"%.1f".format(mem / 1e9)} GB memory"
    }
}
