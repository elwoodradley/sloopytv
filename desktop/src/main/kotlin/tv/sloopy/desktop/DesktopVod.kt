package tv.sloopy.desktop

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material.icons.automirrored.outlined.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import tv.sloopy.player.VideoSurface
import tv.sloopy.ui.*
import tv.sloopy.ui.theme.Sloopy as S

@Composable
internal fun DesktopVod(vm: SloopyViewModel, back: () -> Unit) {
    val desktop = LocalDesktop.current
    val playing by vm.playing.collectAsState()
    val media = playing as? Playing.Vod
    val state by vm.player.state.collectAsState()
    val player = vm.player.player
    var position by remember(media?.id) { mutableStateOf<Float?>(null) }
    var motion by remember { mutableStateOf(0L) }
    var visible by remember { mutableStateOf(true) }
    var menu by remember { mutableStateOf(false) }
    val next = remember(media) { if (media?.kind == "episode") vm.nextEpisodeAfter(media.id) else null }
    var countdown by remember(media) { mutableStateOf(-1) }
    fun playNext() {
        val series = vm.episodeQueueSeries ?: return
        val ep = next ?: return
        vm.saveProgress()
        vm.playVod(ep.id, series.second, "S${ep.season} E${ep.number} · ${ep.title}", ep.image ?: vm.episodeQueueImage,
            ep.container, "episode", series.first, 0)
    }
    LaunchedEffect(state.ended, media) {
        if (state.ended && next != null) {
            countdown = 8
            while (countdown > 0) { delay(1000); if (countdown > 0) countdown-- }
            if (countdown == 0) playNext()
        }
    }
    LaunchedEffect(motion, state.isPlaying, menu, position != null) {
        visible = true
        if (state.isPlaying && !menu && position == null) { delay(3200); visible = false }
    }
    fun leave() { vm.saveProgress(); vm.stopPlayback(); back() }
    BackHandler { if (desktop.fullscreen) desktop.toggleFullscreen() else leave() }
    DesktopPage {
        Box(Modifier.fillMaxSize().background(Color.Black).onPointerEvent(PointerEventType.Move) {
            motion = System.currentTimeMillis() / 200
        }) {
            VideoSurface(player, Modifier.fillMaxSize().pointerInput(Unit) {
                detectTapGestures(onTap = { togglePlay(vm); motion++ }, onDoubleTap = { desktop.toggleFullscreen() })
            })
            if (state.isBuffering) CircularProgressIndicator(Modifier.align(Alignment.Center), color = S.amber)
            state.error?.let { Label(it, 16, modifier = Modifier.align(Alignment.Center)) }
            if (visible) {
                Row(Modifier.fillMaxWidth().background(S.scrim).padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Action(Icons.Outlined.ChevronLeft, "Back", click = ::leave)
                    Label(listOfNotNull(media?.title, media?.subtitle).joinToString("   ·   "), 18, bold = true, modifier = Modifier.weight(1f))
                    if (next != null) Action(Icons.Outlined.SkipNext, "Next episode", caption = true, click = ::playNext)
                }
                Column(Modifier.align(Alignment.BottomCenter).background(S.scrim).padding(16.dp)) {
                    if (countdown > 0) Action(Icons.Outlined.Close, "Cancel next episode ($countdown)", caption = true) { countdown = -1 }
                    if (state.durationMs > 0L) Slider(position ?: state.positionMs.toFloat(), { position = it }, valueRange = 0f..state.durationMs.toFloat(),
                        onValueChangeFinished = { position?.let { player.seekTo(it.toLong()) }; position = null })
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Action(Icons.Outlined.Replay10, "Back 10 seconds") { vm.seekBy(-10000) }
                        Action(if (state.isPlaying) Icons.Outlined.Pause else Icons.Outlined.PlayArrow, "Play or pause") { togglePlay(vm) }
                        Action(Icons.Outlined.Forward10, "Forward 10 seconds") { vm.seekBy(10000) }
                        Label(tv.sloopy.ui.library.fmtMs(position?.toLong() ?: state.positionMs) + " / " + tv.sloopy.ui.library.fmtMs(state.durationMs))
                        Spacer(Modifier.weight(1f))
                        Action(if (state.muted) Icons.AutoMirrored.Outlined.VolumeOff else Icons.AutoMirrored.Outlined.VolumeUp, "Mute") { player.toggleMute() }
                        Slider(if (state.muted) 0f else state.volume.toFloat(), { player.setVolume(it.toInt()) }, Modifier.width(130.dp), valueRange = 0f..130f)
                        Box {
                            Action(Icons.Outlined.Tune, "Sound and picture") { menu = true }
                            DropdownMenu(menu, { menu = false }) {
                                DropdownMenuItem({ vm.player.audioAuto(); menu = false }) { Label("Automatic audio") }
                                state.audioTracks.forEach { t ->
                                    DropdownMenuItem({ vm.player.selectAudio(t.id); menu = false }) { Label(t.label) }
                                }
                                PictureOptions(vm) { menu = false }
                            }
                        }
                        Action(if (desktop.fullscreen) Icons.Outlined.FullscreenExit else Icons.Outlined.Fullscreen, "Fullscreen") { desktop.toggleFullscreen() }
                    }
                }
            }
        }
    }
}

@Composable
internal fun PictureOptions(vm: SloopyViewModel, close: () -> Unit) {
    val player = vm.player.player
    val subs = remember(player) { player.subtitles() }
    Divider(color = S.hair)
    if (subs.isNotEmpty()) {
        DropdownMenuItem({ player.subtitle("no"); close() }) { Label("Subtitles off") }
        subs.forEach { (id, name) -> DropdownMenuItem({ player.subtitle(id); close() }) { Label("Subtitles · $name") } }
    }
    Label("Audio delay", 12, S.muted, modifier = Modifier.padding(start = 14.dp, top = 10.dp))
    Row(Modifier.padding(horizontal = 8.dp)) {
        listOf(-250, -100, 0, 100, 250).forEach { ms ->
            TextButton({ player.delayAudio(ms); close() }) { Text("$ms ms") }
        }
    }
    Label("Aspect ratio", 12, S.muted, modifier = Modifier.padding(start = 14.dp))
    Row(Modifier.padding(horizontal = 8.dp)) {
        listOf("-1" to "Auto", "16:9" to "16:9", "4:3" to "4:3").forEach { (id, name) ->
            TextButton({ player.aspect(id); close() }) { Text(name) }
        }
    }
}
