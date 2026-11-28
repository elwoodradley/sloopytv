package android.content.pm

/** No other apps to find on the desktop: every lookup comes back empty. */
class PackageManager {
    fun getLaunchIntentForPackage(pkg: String): android.content.Intent? = null
}
