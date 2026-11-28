package tv.sloopy

import android.content.Context
import java.io.File

/** A short record of what changed the settings, kept outside the settings store (see the Android twin). */
object SettingsLog {
    private const val MAX = 40
    private fun file(context: Context) = File(context.applicationContext.filesDir, "settings_log.txt")
    private val writer = java.util.concurrent.Executors.newSingleThreadExecutor { r -> Thread(r, "settings-log").apply { isDaemon = true } }

    fun note(context: Context, what: String) {
        val app = context.applicationContext
        val stamp = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.US).format(java.util.Date())
        writer.execute {
            runCatching {
                val f = file(app)
                val lines = (if (f.exists()) f.readLines() else emptyList()) + "$stamp · v${BuildConfig.VERSION_NAME} · $what"
                f.writeText(lines.takeLast(MAX).joinToString("\n") + "\n")
            }
        }
    }

    fun read(context: Context, last: Int = 10): List<String> = runCatching { file(context).readLines().filter { it.isNotBlank() }.takeLast(last) }.getOrDefault(emptyList())

    /** When this computer's SloopyTV data folder was made: a recent date means the settings started over. */
    fun installLine(context: Context): String = runCatching {
        val attrs = java.nio.file.Files.readAttributes(context.filesDir.toPath(), java.nio.file.attribute.BasicFileAttributes::class.java)
        val f = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.US)
        "Data folder made ${f.format(java.util.Date(attrs.creationTime().toMillis()))}"
    }.getOrDefault("")
}
