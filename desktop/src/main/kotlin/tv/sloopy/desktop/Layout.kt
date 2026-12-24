package tv.sloopy.desktop

import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.window.WindowDraggableArea
import androidx.compose.material.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material.icons.automirrored.outlined.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.*
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import tv.sloopy.player.VideoSurface
import tv.sloopy.ui.SloopyViewModel
import tv.sloopy.ui.theme.Sloopy as S
import java.awt.Cursor
import java.awt.GraphicsEnvironment
import java.io.File
import java.util.Properties

internal class LayoutStore(private val file: File) {
    private val values = Properties().apply {
        if (file.isFile) runCatching { file.inputStream().use { load(it) } }
    }
    fun int(key: String, fallback: Int) = values.getProperty(key)?.toIntOrNull() ?: fallback
    fun flag(key: String, fallback: Boolean) = values.getProperty(key)?.toBooleanStrictOrNull() ?: fallback
    fun position(prefix: String): WindowPosition {
        val x = int(prefix + "X", Int.MIN_VALUE)
        val y = int(prefix + "Y", Int.MIN_VALUE)
        val screens = GraphicsEnvironment.getLocalGraphicsEnvironment().screenDevices
        return if (screens.any { it.defaultConfiguration.bounds.contains(x + 60, y + 10) })
            WindowPosition(x.dp, y.dp) else WindowPosition(Alignment.Center)
    }
    @Synchronized fun save(data: Map<String, String>) {
        runCatching {
            values.putAll(data)
            val tmp = File(file.parentFile, file.name + ".tmp")
            tmp.outputStream().use { values.store(it, null) }
            java.nio.file.Files.move(tmp.toPath(), file.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING)
        }
    }
}

private fun MutableMap<String, String>.window(prefix: String, state: WindowState) {
    if (state.placement != WindowPlacement.Floating || state.isMinimized) return
    val pos = state.position as? WindowPosition.Absolute ?: return
    put(prefix + "X", pos.x.value.toInt().toString())
    put(prefix + "Y", pos.y.value.toInt().toString())
    put(prefix + "W", state.size.width.value.toInt().toString())
    put(prefix + "H", state.size.height.value.toInt().toString())
}

@Composable
internal fun rememberDesktop(store: LayoutStore): DesktopWindow {
    val state = rememberWindowState(position = store.position("main"), size = DpSize(
        store.int("mainW", 1280).coerceIn(960, 7680).dp, store.int("mainH", 720).coerceIn(540, 4320).dp))
    val small = rememberWindowState(position = store.position("mini"), size = DpSize(
        store.int("miniW", 480).coerceIn(320, 3840).dp, store.int("miniH", 270).coerceIn(180, 2160).dp))
    val d = remember { DesktopWindow(state, small, store) }
    LaunchedEffect(d) {
        snapshotFlow {
            buildMap {
                window("main", state)
                window("mini", small)
                put("nav", d.nav.toString())
                put("channels", d.channels.toString())
                put("navWidth", d.navWidth.toInt().toString())
                put("channelWidth", d.channelWidth.toInt().toString())
                put("rewind", d.rewind.toString())
                put("hardware", d.hardware.toString())
                put("pinned", d.pinned.toString())
                put("compact", d.compact.toString())
            }
        }.collectLatest { data -> delay(350); withContext(Dispatchers.IO) { store.save(data) } }
    }
    return d
}

@Composable
internal fun Splitter(resize: (Float) -> Unit) {
    val scale = LocalDensity.current.density
    val onDrag by rememberUpdatedState(resize)
    var over by remember { mutableStateOf(false) }
    Box(Modifier.width(6.dp).fillMaxHeight().background(if (over) S.amber else S.hair2)
        .pointerHoverIcon(PointerIcon(Cursor.getPredefinedCursor(Cursor.E_RESIZE_CURSOR)))
        .onPointerEvent(PointerEventType.Enter) { over = true }
        .onPointerEvent(PointerEventType.Exit) { over = false }
        .pointerInput(scale) { detectHorizontalDragGestures { change, dx -> change.consume(); onDrag(dx / scale) } })
}

@Composable
internal fun ApplicationScope.MiniPlayer(d: DesktopWindow, vm: SloopyViewModel) {
    val locked by vm.locked.collectAsState()
    if (!d.mini || locked) {
        if (locked && d.mini) SideEffect { d.mini = false }
        return
    }
    Window(onCloseRequest = { d.mini = false }, state = d.small, title = "SloopyTV • Mini player",
        alwaysOnTop = d.pinned, undecorated = true, resizable = true, onKeyEvent = {
            if (it.type != KeyEventType.KeyDown) false else when (it.key) {
                Key.Escape -> { d.mini = false; true }
                Key.Spacebar -> { togglePlay(vm); true }
                Key.M -> { vm.player.player.toggleMute(); true }
                else -> false
            }
        }) {
        LaunchedEffect(Unit) { window.minimumSize = java.awt.Dimension(320, 180) }
        val current by vm.currentChannel.collectAsState()
        val state by vm.player.state.collectAsState()
        val channels by vm.visibleChannels.collectAsState()
        var over by remember { mutableStateOf(true) }
        Box(Modifier.fillMaxSize().background(Color.Black)
            .onPointerEvent(PointerEventType.Enter) { over = true }
            .onPointerEvent(PointerEventType.Exit) { over = false }
            .pointerInput(Unit) { detectTapGestures(onDoubleTap = { d.mini = false }) }) {
            VideoSurface(vm.player.player, Modifier.fillMaxSize())
            if (state.isBuffering) CircularProgressIndicator(Modifier.align(Alignment.Center).size(22.dp), color = S.amber)
            state.error?.let { Label(it, modifier = Modifier.align(Alignment.Center)) }
            if (over) {
                Row(Modifier.fillMaxWidth().background(S.scrim), verticalAlignment = Alignment.CenterVertically) {
                    WindowDraggableArea(Modifier.weight(1f)) {
                        Label(current?.name ?: "SloopyTV", 13, modifier = Modifier.fillMaxWidth().padding(10.dp))
                    }
                    Action(Icons.Outlined.PushPin, "Always on top", d.pinned) { d.pinned = !d.pinned }
                    Action(Icons.Outlined.OpenInFull, "Restore window") { d.mini = false }
                }
                Row(Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(S.scrim),
                    verticalAlignment = Alignment.CenterVertically) {
                    Action(Icons.Outlined.SkipPrevious, "Previous channel") { if (channels.isNotEmpty()) vm.step(-1) }
                    Action(if (state.isPlaying) Icons.Outlined.Pause else Icons.Outlined.PlayArrow, "Play or pause") { togglePlay(vm) }
                    Action(Icons.Outlined.SkipNext, "Next channel") { if (channels.isNotEmpty()) vm.step(1) }
                    Action(if (state.muted) Icons.AutoMirrored.Outlined.VolumeOff else Icons.AutoMirrored.Outlined.VolumeUp, "Toggle mute") { vm.player.player.toggleMute() }
                    Slider(if (state.muted) 0f else state.volume.toFloat(), { vm.player.player.setVolume(it.toInt()) },
                        Modifier.weight(1f).height(38.dp), valueRange = 0f..130f, colors = SliderDefaults.colors(thumbColor = S.amber, activeTrackColor = S.amber))
                    Spacer(Modifier.width(14.dp))
                }
            }
        }
    }
}
