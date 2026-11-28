package android.content

import java.io.File

/** The desktop app's one context: its data, cache and database folders under the XDG dirs. */
open class Context(val filesDir: File, val cacheDir: File) {
    open val applicationContext: Context get() = this
    val packageName: String = "tv.sloopy"
    val packageManager: android.content.pm.PackageManager = android.content.pm.PackageManager()
    val contentResolver: ContentResolver = ContentResolver()
    /** The Android app's assets/ folder, copied onto the classpath under /assets. */
    val assets: AssetManager = AssetManager()
    fun getDatabasePath(name: String): File = File(filesDir, "databases/$name").also { it.parentFile.mkdirs() }
    fun getExternalFilesDir(type: String?): File? = null
}

class ContentResolver {
    fun takePersistableUriPermission(uri: android.net.Uri, flags: Int) {}
}

/** Only carries data; nothing on the desktop resolves an Intent. */
class Intent(val action: String? = null) {
    var data: android.net.Uri? = null; private set
    private val extras = HashMap<String, Any?>()
    fun putExtra(name: String, value: Any?): Intent { extras[name] = value; return this }
    fun setDataAndTypeAndNormalize(uri: android.net.Uri, type: String?): Intent { data = uri; return this }
    fun setPackage(pkg: String?): Intent = this
    fun addFlags(flags: Int): Intent = this
    fun resolveActivity(pm: android.content.pm.PackageManager): Any? = null
    @Suppress("UNCHECKED_CAST")
    fun getStringArrayListExtra(name: String): ArrayList<String>? = extras[name] as? ArrayList<String>
    companion object {
        const val ACTION_VIEW = "android.intent.action.VIEW"
        const val FLAG_GRANT_READ_URI_PERMISSION = 1
        const val FLAG_GRANT_WRITE_URI_PERMISSION = 2
    }
}

class AssetManager {
    fun open(path: String): java.io.InputStream =
        AssetManager::class.java.getResourceAsStream("/assets/$path") ?: throw java.io.FileNotFoundException(path)
}
