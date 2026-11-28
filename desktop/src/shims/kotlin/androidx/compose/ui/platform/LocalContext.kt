package androidx.compose.ui.platform

val LocalContext = androidx.compose.runtime.staticCompositionLocalOf<android.content.Context> { error("No context") }
