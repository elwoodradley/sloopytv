package androidx.media3.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier

/** The player screens' video view: on the desktop, mpv's picture drawn by [tv.sloopy.player.VideoSurface]. */
class PlayerView(context: android.content.Context) : android.view.View() {
    var useController: Boolean = false
    var resizeMode: Int = AspectRatioFrameLayout.RESIZE_MODE_FIT
    var player: tv.sloopy.player.MpvPlayer? by mutableStateOf(null)
    val subtitleView: android.view.View? = null
    fun setShutterBackgroundColor(color: Int) {}
    fun setKeepContentOnPlayerReset(keep: Boolean) {}

    @Composable
    override fun Content(modifier: Modifier) {
        val p = player ?: return
        tv.sloopy.player.VideoSurface(p, modifier)
    }
}

object AspectRatioFrameLayout { const val RESIZE_MODE_FIT = 0 }
