package tv.sloopy

object BuildConfig {
    val DEBUG: Boolean = System.getProperty("sloopy.debug") == "true" || System.getenv("SLOOPY_DEBUG") == "1"
    const val VERSION_NAME = "0.6.51-desktop-preview"
    const val VERSION_CODE = 651
    const val CODE_SERVER = "https://sloopytv-codes.sloopytv.workers.dev"
}
