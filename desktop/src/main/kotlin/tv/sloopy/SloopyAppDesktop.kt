package tv.sloopy

import android.app.Application
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import tv.sloopy.data.AndroidHttp
import tv.sloopy.data.Catalog
import tv.sloopy.data.Prefs
import tv.sloopy.data.ProviderStore
import tv.sloopy.data.Vault
import tv.sloopy.data.db.SloopyDb
import java.io.File

/** Plain service locator, as on Android. */
class Graph(app: Application) {
    val vault = Vault(app)
    val prefs = Prefs(app)
    val providers = ProviderStore(vault)
    val db = SloopyDb.open(app)
    val catalog = Catalog(db, providers, prefs)
    val updater = tv.sloopy.update.Updater(app)
}

/**
 * The desktop application: data in $XDG_DATA_HOME/sloopytv (~/.local/share/sloopytv), cache in
 * $XDG_CACHE_HOME/sloopytv. Both folders are private to the user (0700).
 */
class SloopyApp private constructor(files: File, cache: File) : Application(files, cache) {
    lateinit var graph: Graph
        private set

    companion object {
        fun graph(context: android.content.Context): Graph = (context.applicationContext as SloopyApp).graph

        fun create(): SloopyApp {
            fun xdg(env: String, fallback: String) = File(System.getenv(env)?.takeIf { it.isNotBlank() } ?: (System.getProperty("user.home") + fallback), "sloopytv")
            val files = xdg("XDG_DATA_HOME", if (com.sun.jna.Platform.isMac()) "/Library/Application Support" else "/.local/share")
            val cache = xdg("XDG_CACHE_HOME", if (com.sun.jna.Platform.isMac()) "/Library/Caches" else "/.cache")
            for (d in listOf(files, cache)) { d.mkdirs(); private(d) }
            val app = SloopyApp(files, cache)
            CrashLog.install(app)
            app.graph = Graph(app)
            SingletonImageLoader.setSafe { ctx: PlatformContext ->
                ImageLoader.Builder(ctx)
                    .components { add(OkHttpNetworkFetcherFactory(callFactory = { AndroidHttp.client })) }
                    .build()
            }
            return app
        }

        /** rwx for the owner only. */
        fun private(f: File) {
            runCatching { java.nio.file.Files.setPosixFilePermissions(f.toPath(), java.nio.file.attribute.PosixFilePermissions.fromString(if (f.isDirectory) "rwx------" else "rw-------")) }
        }
    }
}
