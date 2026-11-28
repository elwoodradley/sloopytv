package android.view

/**
 * Base of the stand-in views hosted by the desktop `AndroidView`: instead of being a native view,
 * each one draws itself as a composable.
 */
abstract class View {
    var visibility: Int = VISIBLE
    @androidx.compose.runtime.Composable
    abstract fun Content(modifier: androidx.compose.ui.Modifier)
    companion object { const val VISIBLE = 0; const val GONE = 8 }
}
