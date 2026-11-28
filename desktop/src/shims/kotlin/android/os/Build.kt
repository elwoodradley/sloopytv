package android.os

object Build {
    val MODEL: String = "Linux desktop"
    val MANUFACTURER: String = System.getProperty("os.name") ?: "Linux"
    object VERSION { const val SDK_INT = 35; val RELEASE: String = System.getProperty("os.version") ?: "" }
}
