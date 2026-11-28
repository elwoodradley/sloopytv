package androidx.compose.ui.platform

/** Android's screen configuration, as far as the app reads it: the width the UI is laid out on. */
class Configuration(@JvmField val screenWidthDp: Int, @JvmField val screenHeightDp: Int)

val LocalConfiguration = androidx.compose.runtime.compositionLocalOf { Configuration(1280, 720) }
