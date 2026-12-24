package tv.sloopy.desktop

import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.*
import androidx.compose.material.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.WindowPlacement
import androidx.compose.ui.window.WindowState
import tv.sloopy.ui.theme.Sloopy as S

internal class DesktopWindow(val state: WindowState, val small: WindowState, store: LayoutStore) {
    var mini by mutableStateOf(false)
    var theater by mutableStateOf(false)
    var nav by mutableStateOf(store.flag("nav", true))
    var channels by mutableStateOf(store.flag("channels", true))
    var navWidth by mutableStateOf(store.int("navWidth", 180).coerceIn(174, 260).toFloat())
    var channelWidth by mutableStateOf(store.int("channelWidth", 318).coerceIn(260, 480).toFloat())
    var rewind by mutableStateOf(store.int("rewind", 50).coerceIn(16, 512))
    var hardware by mutableStateOf(store.flag("hardware", true))
    var pinned by mutableStateOf(store.flag("pinned", true))
    var compact by mutableStateOf(store.flag("compact", false))
    var classic by mutableStateOf(false)
    var search by mutableStateOf(false)
    val cinema get() = theater || fullscreen

    // Outgoing and incoming navigation pages overlap during transitions.
    var desktopPages by mutableIntStateOf(0)
    val expanded get() = desktopPages > 0
    private var previous = WindowPlacement.Floating
    val fullscreen get() = state.placement == WindowPlacement.Fullscreen
    fun toggleFullscreen() {
        if (fullscreen) state.placement = previous
        else {
            previous = state.placement
            state.placement = WindowPlacement.Fullscreen
        }
    }
}

internal val LocalDesktop = staticCompositionLocalOf<DesktopWindow> { error("Missing desktop window") }
internal val LocalNativeDensity = staticCompositionLocalOf<Density> { error("Missing desktop density") }

@Composable
internal fun DesktopPage(content: @Composable () -> Unit) {
    val desktop = LocalDesktop.current
    DisposableEffect(desktop) {
        desktop.desktopPages++
        onDispose { desktop.desktopPages-- }
    }
    CompositionLocalProvider(LocalDensity provides LocalNativeDensity.current) {
        MaterialTheme(colors = darkColors(primary = S.amber, surface = S.surface2, onSurface = S.text)) {
            content()
        }
    }
}

@Composable
internal fun Label(text: String, size: Int = 14, color: Color = S.text, bold: Boolean = false,
                   modifier: Modifier = Modifier, lines: Int = 1) {
    Text(text, modifier, color = color, fontSize = size.sp, fontFamily = S.sans,
        fontWeight = if (bold) FontWeight.SemiBold else FontWeight.Normal,
        overflow = TextOverflow.Ellipsis, maxLines = lines)
}

@Composable
internal fun Action(icon: ImageVector, name: String, active: Boolean = false,
                    caption: Boolean = false, modifier: Modifier = Modifier, click: () -> Unit) {
    val interactions = remember { MutableInteractionSource() }
    val hover by interactions.collectIsHoveredAsState()
    val ink = when { active -> S.amber; hover -> S.text; else -> S.textSoft }
    TooltipArea(tooltip = {
        Box(Modifier.background(S.surface2).padding(8.dp)) { Label(name, 13) }
    }, delayMillis = 500) {
        Row(modifier.height(38.dp).background(when {
            hover -> S.focus
            active && caption -> S.amber.copy(alpha = .10f)
            else -> Color.Transparent
        }).pointerHoverIcon(PointerIcon.Hand).hoverable(interactions).clickable(onClick = click)
            .padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, name, Modifier.size(18.dp), tint = ink)
            if (caption) Label(name, 14, ink, active, Modifier.padding(start = 10.dp))
        }
    }
}
