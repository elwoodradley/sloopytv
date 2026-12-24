package tv.sloopy.desktop

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*
import tv.sloopy.data.db.RecordingEntity
import tv.sloopy.record.Recorder
import tv.sloopy.ui.SloopyViewModel
import tv.sloopy.ui.common.TimeFmt
import tv.sloopy.ui.theme.Palettes
import tv.sloopy.ui.theme.Sloopy as S

@Composable
private fun Toggle(name: String, value: Boolean, change: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().height(48.dp).clickable { change(!value) }, verticalAlignment = Alignment.CenterVertically) {
        Label(name, 15, modifier = Modifier.weight(1f))
        Switch(value, change, colors = SwitchDefaults.colors(checkedThumbColor = S.amber, checkedTrackColor = S.amber))
    }
}

@Composable
private fun Options(name: String, current: String, choices: List<Pair<String,String>>, select: (String) -> Unit) {
    var menu by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().height(48.dp), verticalAlignment = Alignment.CenterVertically) {
        Label(name, 15, modifier = Modifier.weight(1f))
        Box {
            Action(Icons.Outlined.ExpandMore, choices.firstOrNull { it.first == current }?.second ?: current, true, true) { menu = true }
            DropdownMenu(menu, { menu = false }) {
                choices.forEach { (id, label) -> DropdownMenuItem({ select(id); menu = false }) { Label(label) } }
            }
        }
    }
}

@Composable
internal fun DesktopSettings(vm: SloopyViewModel, go: (String) -> Unit, home: () -> Unit) {
    val scope = rememberCoroutineScope()
    val providers by vm.providerList.collectAsState()
    val active by vm.active.collectAsState()
    val theme by vm.theme.collectAsState()
    val clock by vm.clock12.collectAsState()
    val intro by vm.introEnabled.collectAsState()
    val duplicates by vm.collapseDupes.collectAsState()
    val order by vm.channelSort.collectAsState()
    val folder by vm.recordFolder.collectAsState()
    val buffer by vm.bufferSize.collectAsState()
    val pass by vm.audioPassthrough.collectAsState()
    val state by vm.player.state.collectAsState()
    val scroll = rememberScrollState()
    val desktop = LocalDesktop.current
    var section by remember { mutableStateOf("Appearance") }
    val sections = listOf("Appearance", "Playback", "Providers", "Recordings", "Shortcuts")
    Page("Settings", home, { Action(Icons.Outlined.Tune, "Advanced settings", caption = true) { go("advanced") } }) {
        Row {
            Column(Modifier.width(224.dp).fillMaxHeight().background(S.surface).padding(vertical = 12.dp)) {
                sections.forEach { Choice(it, section == it) { section = it; scope.launch { scroll.scrollTo(0) } } }
            }
            Column(Modifier.weight(1f).verticalScroll(scroll).padding(30.dp)) {
                Label(section, 24, bold = true)
                Spacer(Modifier.height(18.dp))
                when (section) {
                    "Appearance" -> {
                        Options("Theme", theme, Palettes.all.map { it.id to it.name }) { scope.launch { vm.prefs.setTheme(it) } }
                        Options("Channel order in this group", order, listOf("provider" to "Provider", "name" to "Name", "number" to "Number")) { vm.setChannelSort(it) }
                        Toggle("12-hour clock", clock) { scope.launch { vm.prefs.setClock12(it) } }
                        Toggle("Show startup animation", intro) { scope.launch { vm.prefs.setIntroEnabled(it) } }
                        Toggle("Group duplicate channels", duplicates) { scope.launch { vm.prefs.setCollapseDupes(it) } }
                        Toggle("Compact TV guide", desktop.compact) { desktop.compact = it }
                        Toggle("Keep mini player on top", desktop.pinned) { desktop.pinned = it }
                    }
                    "Playback" -> {
                        Options("Stream buffer", buffer, listOf("small" to "Small", "medium" to "Medium", "large" to "Large")) { scope.launch { vm.prefs.setBufferSize(it) } }
                        Options("Live rewind buffer", desktop.rewind.toString(), listOf(50, 128, 256, 512).map { it.toString() to "$it MB" }) { desktop.rewind = it.toInt() }
                        Toggle("Pass Dolby audio to receiver", pass) { scope.launch { vm.prefs.setAudioPassthrough(it) } }
                        Toggle("Hardware decoding", desktop.hardware) { desktop.hardware = it; vm.player.player.hardware(it) }
                        Divider(color = S.hair)
                        Label("Current stream", 16, S.amber, true, Modifier.padding(top = 24.dp, bottom = 12.dp))
                        Label(vm.player.player.unavailable ?: state.quality ?: "No stream information yet", lines = 3)
                        Label(vm.player.player.diagnostics(), 14, S.textSoft, modifier = Modifier.padding(top = 8.dp), lines = 3)
                    }
                    "Providers" -> {
                        providers.forEach { p ->
                            Row(Modifier.height(52.dp), verticalAlignment = Alignment.CenterVertically) {
                                Label(p.name, 16, if (p.id == active?.id) S.amber else S.text, true, Modifier.weight(1f))
                                if (p.id != active?.id) Action(Icons.Outlined.SwapHoriz, "Switch", caption = true) { vm.setActive(p.id); home() }
                                if (p.id != "demo") Action(Icons.Outlined.Edit, "Edit provider") { go("provider/" + p.id) }
                            }
                        }
                        Action(Icons.Outlined.Add, "Add provider", caption = true) { go("provider/new") }
                        Action(Icons.Outlined.Refresh, "Refresh channels and guide", caption = true) { vm.refresh(force = true) }
                    }
                    "Recordings" -> {
                        Label(Recorder.describeFolder(folder), lines = 3)
                        Action(Icons.Outlined.Folder, "Choose folder", caption = true) { FolderPicker.pick { dir -> dir?.let { vm.setRecordFolder(it.toURI().toString()) } } }
                        Label("Keep SloopyTV running for scheduled recordings. Each separate recording can use another provider connection.", 14, S.textSoft, lines = 4)
                    }
                    else -> listOf("Search all" to "⌘ / Ctrl + K", "Find a channel" to "⌘ / Ctrl + F",
                        "Play or pause" to "Space", "Last channel" to "L", "Theater mode" to "T", "Mini player" to "P",
                        "Fullscreen" to "F / F11", "Mute" to "M", "Volume" to "+ / −", "Back" to "Esc").forEach { (name, shortcut) ->
                        Row(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                            Label(name, modifier = Modifier.weight(1f)); Label(shortcut, color = S.amber, bold = true)
                        }
                    }
                }
            }
            VerticalScrollbar(rememberScrollbarAdapter(scroll), Modifier.fillMaxHeight())
        }
    }
}

@Composable
internal fun DesktopRecordings(vm: SloopyViewModel, home: () -> Unit, play: () -> Unit, go: (String) -> Unit) {
    val rows by vm.recordings.collectAsState()
    val folder by vm.recordFolder.collectAsState()
    var remove by remember { mutableStateOf<RecordingEntity?>(null) }
    val now = clockSeconds()
    Page("Recordings", home, {
        Action(Icons.Outlined.GridView, "Schedule from guide", caption = true) { go("guide") }
        Action(Icons.Outlined.MoreHoriz, "More options") { go("all-recordings") }
    }) {
        Label(Recorder.describeFolder(folder), 13, S.textSoft, modifier = Modifier.padding(18.dp))
        if (rows.isEmpty()) Label("Choose a program in the TV guide to schedule your first recording.", modifier = Modifier.padding(18.dp))
        LazyColumn(Modifier.fillMaxSize().padding(horizontal = 18.dp)) {
            items(rows.sortedBy { if (it.status == "recording") 0 else if (it.status == "scheduled") 1 else 2 }, key = { it.id }) { r ->
                Row(Modifier.fillMaxWidth().heightIn(min = 84.dp).padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Label(r.title, 16, bold = true)
                        Label(r.channelName + "   ·   " + TimeFmt.dateTime(r.startEpoch * 1000) + "   ·   " + r.status +
                            (if (r.bytes > 0) "   ·   " + r.bytes / 1048576 + " MB" else ""), 13, S.textSoft)
                        if (r.status == "recording") LinearProgressIndicator(((now - r.startEpoch).toFloat() /
                            (r.stopEpoch - r.startEpoch).coerceAtLeast(1)).coerceIn(0f, 1f), color = S.amber)
                        r.error?.let { Label(it, 13, S.amber, lines = 2) }
                    }
                    if (r.uri != null && r.status == "done") Action(Icons.Outlined.PlayArrow, "Play", true, true) { vm.playRecording(r); play() }
                    if (r.status == "recording") Action(Icons.Outlined.Stop, "Stop", caption = true) { vm.stopRecording(r) }
                    else Action(Icons.Outlined.DeleteOutline, if (r.status == "scheduled") "Cancel" else "Delete") { remove = r }
                }
                Divider(color = S.hair)
            }
        }
        remove?.let { r ->
            AlertDialog(onDismissRequest = { remove = null }, title = { Label(if (r.status == "scheduled") "Cancel recording?" else "Delete recording?", 18, bold = true) },
                text = { Label(r.title) }, dismissButton = { TextButton({ remove = null }) { Text("Keep") } },
                confirmButton = { TextButton({ vm.deleteRecording(r); remove = null }) { Text("Remove") } })
        }
    }
}

@Composable
internal fun DesktopSports(vm: SloopyViewModel, home: () -> Unit, go: (String) -> Unit) {
    val games by vm.games.collectAsState()
    val hidden by vm.hideScores.collectAsState()
    val followed by vm.followedTeams.collectAsState()
    val reminders by vm.reminders.collectAsState()
    val busy by vm.scoresBusy.collectAsState()
    val day by vm.scoresDay.collectAsState()
    var mine by remember { mutableStateOf(false) }
    var filter by remember { mutableStateOf("") }
    LaunchedEffect(Unit) { while (true) { vm.refreshScores(); delay(60000) } }
    Page("Sports", home, {
        Action(Icons.Outlined.Star, "My teams", mine, true) { mine = !mine }
        Action(Icons.Outlined.VisibilityOff, "Hide scores", hidden, true) { vm.setHideScores(!hidden) }
        Action(Icons.Outlined.Leaderboard, "Leagues", caption = true) { go("leagues") }
    }) {
        Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Action(Icons.Outlined.ChevronLeft, "Previous day") { vm.setScoresDay((day - 1).coerceAtLeast(-7)) }
            Label(java.time.LocalDate.now().plusDays(day.toLong()).format(java.time.format.DateTimeFormatter.ofPattern("EEE, MMM d")), 16, bold = true)
            Action(Icons.Outlined.ChevronRight, "Next day") { vm.setScoresDay((day + 1).coerceAtMost(7)) }
            Action(Icons.Outlined.Today, "Today", day == 0, true) { vm.setScoresDay(0) }
            Spacer(Modifier.weight(1f))
            Filter(filter, "Find teams or leagues", Modifier.width(280.dp)) { filter = it }
        }
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth(), color = S.amber)
        val shown = games.filter { row ->
            val g = row.game
            (!mine || followed.any { g.has(it.league, it.id) }) && (g.away + " " + g.home + " " + g.league).contains(filter, true)
        }
        if (!busy && shown.isEmpty()) Label(if (mine) "Star teams in the game list to follow them." else "No matching games available.", modifier = Modifier.padding(22.dp))
        LazyColumn(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
            items(shown) { row ->
                val g = row.game
                val c = row.channel?.takeIf { vm.permitted(it) }
                Row(Modifier.padding(vertical = 10.dp).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.width(150.dp)) {
                        Label(g.league.uppercase(), 13, S.amber, true)
                        Label(if (hidden && g.state != "pre") "Scores hidden" else g.detail, 13, S.textSoft)
                    }
                    Column(Modifier.weight(1f)) {
                        for (away in listOf(true, false)) {
                            val name = if (away) g.away else g.home
                            val id = if (away) g.awayId else g.homeId
                            val team = SloopyViewModel.FollowedTeam(g.league, id, name, if (away) g.awayShort else g.homeShort, if (away) g.awayLogo else g.homeLogo)
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                if (id.isNotBlank()) Action(Icons.Outlined.Star, "Follow $name", followed.any { it.league == g.league && it.id == id }) { vm.toggleFollow(team) }
                                Label(name, 16, bold = true, modifier = Modifier.weight(1f))
                                if (!hidden && g.state != "pre") Label((if (away) g.awayScore else g.homeScore).toString(), 18, bold = true)
                            }
                        }
                    }
                    Column(Modifier.width(260.dp).padding(start = 20.dp)) {
                        Label(c?.name ?: g.networks.joinToString(), 13, S.textSoft)
                        if (c != null && g.state != "post") {
                            if (g.state == "in") Action(Icons.Outlined.PlayArrow, "Watch game", true, true) { if (vm.permitted(c)) { vm.watchLive(c); home() } }
                            else {
                                val has = reminders.any { it.channelId == c.id && it.startEpoch == g.startEpoch }
                                Action(Icons.Outlined.Alarm, if (has) "Remove reminder" else "Remind me", has, true) {
                                    if (has) vm.removeReminder(c, g.startEpoch)
                                    else vm.addReminder(c, g.away + " vs " + g.home, g.startEpoch, g.startEpoch + 3 * 3600)
                                }
                            }
                        }
                    }
                }
                Divider(color = S.hair)
            }
        }
    }
}
