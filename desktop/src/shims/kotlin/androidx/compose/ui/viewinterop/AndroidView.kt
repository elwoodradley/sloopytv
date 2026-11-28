package androidx.compose.ui.viewinterop

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier

/** Hosts a stand-in [android.view.View]: the view draws itself as a composable. */
@Composable
fun <T : android.view.View> AndroidView(
    factory: (android.content.Context) -> T,
    modifier: Modifier = Modifier,
    update: (T) -> Unit = {},
) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val view = remember { factory(ctx) }
    update(view)
    if (view.visibility != android.view.View.GONE) view.Content(modifier)
}
