package tv.sloopy.desktop

import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import tv.sloopy.data.db.ChannelEntity
import tv.sloopy.data.db.ProgrammeEntity
import tv.sloopy.player.VideoSurface
import tv.sloopy.ui.SloopyViewModel
import tv.sloopy.ui.common.TimeFmt
import tv.sloopy.ui.theme.Sloopy as S

internal fun togglePlay(vm: SloopyViewModel) {
    val player = vm.player.player
    if (player.isPlaying) player.pause() else player.play()
}

@Composable
internal fun PlayerPane(vm: SloopyViewModel, current: ChannelEntity?, go: (String) -> Unit) {
    val desktop = LocalDesktop.current
    val player = vm.player.player
    val state by vm.player.state.collectAsState()
    val focus = LocalFocusManager.current
    var motion by remember { mutableStateOf(0L) }
    var controls by remember { mutableStateOf(true) }
    var audio by remember(current, state.audioTracks.isEmpty()) { mutableStateOf(false) }
    var drag by remember { mutableStateOf<Float?>(null) }
    LaunchedEffect(motion, desktop.fullscreen, audio, drag != null) {
        controls = true
        if (desktop.fullscreen && !audio && drag == null) { delay(2800); controls = false }
    }
    Box(Modifier.fillMaxSize().background(Color.Black)
        .onPointerEvent(PointerEventType.Move) { motion = System.currentTimeMillis() / 250 }) {
        Column(Modifier.fillMaxSize()) {
            Box(Modifier.weight(1f).fillMaxWidth().pointerInput(desktop) {
                detectTapGestures(onTap = { focus.clearFocus(); motion++ },
                    onDoubleTap = { focus.clearFocus(); desktop.toggleFullscreen() })
            }, contentAlignment = Alignment.Center) {
                VideoSurface(player, Modifier.fillMaxSize())
                when {
                    player.unavailable != null -> Unit
                    state.error != null -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Label(state.error.orEmpty(), 16)
                        current?.let { Action(Icons.Outlined.Refresh, "Retry", caption = true) { vm.tune(it) } }
                    }
                    state.isBuffering || state.reconnecting -> CircularProgressIndicator(Modifier.size(30.dp), color = S.amber)
                    current == null -> Label("Choose a channel to watch", 18, S.textSoft)
                }
            }
            if (!desktop.fullscreen) {
                Spacer(Modifier.height(50.dp))
                Programme(vm, current, state.quality, go)
            }
        }
        if (controls) {
            Row(Modifier.align(Alignment.BottomCenter).padding(bottom = if (desktop.fullscreen) 0.dp else 116.dp)
                .fillMaxWidth().height(50.dp).background(S.surface).padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Action(if (state.isPlaying) Icons.Outlined.Pause else Icons.Outlined.PlayArrow,
                    if (state.isPlaying) "Pause" else "Play") { togglePlay(vm) }
                Action(if (state.muted || state.volume == 0) Icons.AutoMirrored.Outlined.VolumeOff else Icons.AutoMirrored.Outlined.VolumeUp,
                    if (state.muted) "Unmute" else "Mute") { player.toggleMute() }
                Slider(drag ?: if (state.muted) 0f else state.volume.toFloat(),
                    { drag = it; player.setVolume(it.toInt()) }, Modifier.width(108.dp), valueRange = 0f..130f,
                    onValueChangeFinished = { drag = null })
                Spacer(Modifier.weight(1f))
                current?.let { c ->
                    Action(Icons.Outlined.FiberManualRecord, "Record now") { vm.recordNow(c) }
                }
                if (state.audioTracks.isNotEmpty()) Box {
                    Action(Icons.Outlined.GraphicEq, "Audio track") { audio = true }
                    DropdownMenu(audio, { audio = false }) {
                        DropdownMenuItem({ vm.player.audioAuto(); audio = false }) {
                            Label("Automatic", color = if (!state.audioManual) S.amber else S.text)
                        }
                        state.audioTracks.forEach { t ->
                            DropdownMenuItem({ vm.player.selectAudio(t.id); audio = false }) {
                                Label(t.label, color = if (t.selected) S.amber else S.text)
                            }
                        }
                    }
                }
                Action(if (desktop.fullscreen) Icons.Outlined.FullscreenExit else Icons.Outlined.Fullscreen,
                    if (desktop.fullscreen) "Exit fullscreen" else "Fullscreen") { desktop.toggleFullscreen() }
            }
        }
    }
}

@Composable
private fun Programme(vm: SloopyViewModel, channel: ChannelEntity?, quality: String?, go: (String) -> Unit) {
    var now by remember { mutableStateOf(System.currentTimeMillis() / 1000) }
    var schedule by remember(channel) { mutableStateOf(emptyList<ProgrammeEntity>()) }
    val refresh by vm.refreshState.collectAsState()
    LaunchedEffect(channel, refresh) {
        val epg = channel?.epgId ?: return@LaunchedEffect
        while (true) {
            now = System.currentTimeMillis() / 1000
            schedule = runCatching { vm.catalog.nowAndNext(channel.providerId, epg, now) }.getOrDefault(emptyList())
            delay(30_000)
        }
    }
    val live = schedule.firstOrNull { now >= it.startEpoch && now < it.stopEpoch }
    val next = schedule.firstOrNull { it.startEpoch > now }
    Column(Modifier.height(116.dp).fillMaxWidth().background(S.surface).padding(horizontal = 20.dp)) {
        if (live != null) LinearProgressIndicator(
            (now - live.startEpoch).toFloat() / (live.stopEpoch - live.startEpoch), Modifier.fillMaxWidth().height(2.dp), color = S.amber)
        else Divider(color = S.hair)
        Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Label(listOfNotNull(channel?.name, quality).joinToString("   ·   "), 13, S.amber, true)
                Label(live?.title ?: channel?.name ?: "Live TV", 21, bold = true)
                if (live != null) Label(TimeFmt.hhmm(live.startEpoch) + " – " + TimeFmt.hhmm(live.stopEpoch) +
                    (next?.let { "     Up next    " + it.title } ?: ""), 13, S.textSoft)
            }
            Action(Icons.Outlined.GridView, "Guide", caption = true) { go("guide") }
        }
    }
}
