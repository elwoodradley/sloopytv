package tv.sloopy.desktop

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.focus.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.input.key.*
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import kotlinx.coroutines.delay
import tv.sloopy.data.RefreshState
import tv.sloopy.data.db.ChannelEntity
import tv.sloopy.ui.*
import tv.sloopy.ui.theme.Sloopy as S

@Composable
fun LiveScreen(vm: SloopyViewModel, go: (String) -> Unit, onQuit: () -> Unit, onBack: () -> Unit) {
    val desktop = LocalDesktop.current
    val channels by vm.visibleChannels.collectAsState()
    val current by vm.currentChannel.collectAsState()
    val provider by vm.active.collectAsState()
    val focus = LocalFocusManager.current
    val search = remember { FocusRequester() }
    var query by rememberSaveable(provider?.id) { mutableStateOf("") }
    var typing by remember { mutableStateOf(false) }
    LaunchedEffect(desktop.fullscreen) { if (desktop.fullscreen) typing = false }
    var showNav by rememberSaveable { mutableStateOf(true) }
    var classic by rememberSaveable { mutableStateOf(false) }
    if (classic) {
        Box(Modifier.fillMaxSize()) {
            tv.sloopy.ui.live.LiveScreen(vm, go, onQuit) { classic = false }
            Box(Modifier.align(Alignment.TopEnd).padding(16.dp).background(S.surface)) {
                Action(Icons.Outlined.DesktopWindows, "Desktop", caption = true) { classic = false }
            }
        }
        return
    }
    LaunchedEffect(provider?.id, channels.isNotEmpty()) {
        if (channels.isNotEmpty() && current == null) vm.resumeLastChannel()
    }
    BackHandler {
        when {
            desktop.fullscreen -> desktop.toggleFullscreen()
            typing -> focus.clearFocus()
            query.isNotEmpty() -> query = ""
            else -> onBack()
        }
    }
    DesktopPage {
        Row(Modifier.fillMaxSize().background(S.ground).onPreviewKeyEvent {
            when {
                it.type != KeyEventType.KeyDown || vm.modalUp -> false
                it.key == Key.F && (it.isMetaPressed || it.isCtrlPressed) && !desktop.fullscreen -> {
                    search.requestFocus(); true
                }
                typing -> false
                it.key == Key.Spacebar -> { togglePlay(vm); true }
                else -> false
            }
        }) {
            if (!desktop.fullscreen) {
                if (showNav) Navigation(go, { classic = true }, { showNav = false })
                ChannelBrowser(vm, channels, current, query, { query = it }, search, { typing = it },
                    showNav, { showNav = true }, { focus.clearFocus(); vm.tune(it) })
            }
            Box(Modifier.weight(1f).fillMaxHeight()) {
                PlayerPane(vm, current, go)
            }
        }
    }
}

@Composable
private fun Navigation(go: (String) -> Unit, classic: () -> Unit, hide: () -> Unit) {
    Column(Modifier.width(174.dp).fillMaxHeight().background(S.surface).padding(horizontal = 10.dp, vertical = 12.dp)) {
        Row(Modifier.fillMaxWidth().height(50.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("SLOOPY", color = S.text, fontFamily = S.display, fontSize = 29.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 8.dp))
            Text("TV", color = S.amber, fontFamily = S.display, fontSize = 29.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.weight(1f))
            Action(Icons.AutoMirrored.Outlined.MenuOpen, "Hide navigation", click = hide)
        }
        Spacer(Modifier.height(14.dp))
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            Action(Icons.Outlined.LiveTv, "Live TV", true, true, Modifier.fillMaxWidth()) { go("live") }
            for ((route, name, icon) in listOf(
                Triple("guide", "TV guide", Icons.Outlined.GridView),
                Triple("scores", "Sports", Icons.Outlined.SportsBasketball),
                Triple("tonight", "Tonight", Icons.Outlined.NightsStay),
                Triple("movies", "Movies", Icons.Outlined.Movie),
                Triple("series", "Series", Icons.Outlined.VideoLibrary),
                Triple("recordings", "Recordings", Icons.Outlined.RadioButtonChecked),
                Triple("history", "History", Icons.Outlined.History),
                Triple("search", "Search all", Icons.Outlined.Search)
            )) Action(icon, name, caption = true, modifier = Modifier.fillMaxWidth()) { go(route) }
        }
        Divider(color = S.hair)
        Action(Icons.Outlined.Tv, "TV mode", caption = true, modifier = Modifier.fillMaxWidth(), click = classic)
        Action(Icons.Outlined.Settings, "Settings", caption = true, modifier = Modifier.fillMaxWidth()) { go("settings") }
    }
}

internal fun filterChannels(list: List<ChannelEntity>, query: String): List<ChannelEntity> {
    val q = query.trim()
    return if (q.isEmpty()) list else list.filter { it.name.contains(q, true) || it.number.toString().startsWith(q) }
}

@Composable
private fun ChannelBrowser(vm: SloopyViewModel, channels: List<ChannelEntity>, current: ChannelEntity?,
                           query: String, change: (String) -> Unit, search: FocusRequester,
                           focused: (Boolean) -> Unit, showNav: Boolean, open: () -> Unit, tune: (ChannelEntity) -> Unit) {
    val groups by vm.liveCategories.collectAsState()
    val hidden by vm.hiddenGroups.collectAsState()
    val locked by vm.lockedGroups.collectAsState()
    val unlocked by vm.unlockedSession.collectAsState()
    val group by vm.group.collectAsState()
    val favourites by vm.favouriteIds.collectAsState()
    val now by vm.nowPlaying.collectAsState()
    val refresh by vm.refreshState.collectAsState()
    val filtered = remember(channels, query) { filterChannels(channels, query) }
    val state = rememberLazyListState()
    var menu by remember { mutableStateOf(false) }
    LaunchedEffect(query, group) { state.scrollToItem(0) }
    Column(Modifier.width(278.dp).fillMaxHeight().background(S.ground)) {
        Row(Modifier.padding(12.dp).height(40.dp), verticalAlignment = Alignment.CenterVertically) {
            if (!showNav) Action(Icons.Outlined.Menu, "Show navigation", click = open)
            Box(Modifier.weight(1f)) {
                Row(Modifier.fillMaxSize().pointerHoverIcon(PointerIcon.Hand).clickable { menu = true },
                    verticalAlignment = Alignment.CenterVertically) {
                    Label(when (group) {
                        Groups.ALL -> "All channels"
                        Groups.FAV -> "Favorites"
                        else -> groups.firstOrNull { it.id == group }?.name ?: "Select group"
                    }, 18, bold = true, modifier = Modifier.weight(1f).padding(start = 6.dp))
                    Label(filtered.size.toString(), 13, S.muted)
                    Icon(Icons.Outlined.ExpandMore, "Choose group", Modifier.padding(start = 6.dp), tint = S.amber)
                }
                DropdownMenu(menu, { menu = false }, Modifier.width(254.dp).heightIn(max = 400.dp)) {
                    val choices = listOf(Groups.ALL to "All channels", Groups.FAV to "Favorites") +
                        groups.filter { it.id !in hidden && (unlocked || it.id !in locked) }.map { it.id to it.name }
                    choices.forEach { (id, name) ->
                        DropdownMenuItem({ vm.selectGroup(id); change(""); menu = false }) {
                            Label(name, color = if (id == group) S.amber else S.text)
                        }
                    }
                }
            }
        }
        Row(Modifier.padding(horizontal = 12.dp).fillMaxWidth().height(38.dp).background(S.surface2),
            verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Outlined.Search, null, Modifier.padding(horizontal = 10.dp).size(17.dp), tint = S.muted)
            BasicTextField(query, change, Modifier.weight(1f).focusRequester(search).onFocusChanged { focused(it.isFocused) },
                singleLine = true, textStyle = TextStyle(color = S.text, fontFamily = S.sans, fontSize = 14.sp),
                cursorBrush = SolidColor(S.amber), decorationBox = {
                    Box { if (query.isEmpty()) Label("Find a channel", 14, S.muted); it() }
                })
            if (query.isNotEmpty()) Action(Icons.Outlined.Close, "Clear search") { change("") }
        }
        Spacer(Modifier.height(12.dp))
        if (refresh is RefreshState.Running) LinearProgressIndicator(Modifier.fillMaxWidth(), color = S.amber)
        Box(Modifier.fillMaxSize()) {
            LazyColumn(Modifier.fillMaxSize(), state) {
                items(filtered, key = { it.id }) { c ->
                    val playing = current?.id == c.id && current.providerId == c.providerId
                    val fav = c.id in favourites
                    val toggle = { vm.toggleFavourite(c); Unit }
                    ContextMenuArea(items = { listOf(
                        ContextMenuItem("Watch") { tune(c) },
                        ContextMenuItem(if (fav) "Remove from favorites" else "Add to favorites", toggle),
                        ContextMenuItem("Record now") { vm.recordNow(c) }
                    ) }) {
                        var hover by remember { mutableStateOf(false) }
                        Row(Modifier.fillMaxWidth().height(60.dp)
                            .onPointerEvent(PointerEventType.Enter) { hover = true }
                            .onPointerEvent(PointerEventType.Exit) { hover = false }
                            .background(when { playing -> S.amber.copy(alpha = .11f); hover -> S.surface2; else -> S.ground })
                            .pointerHoverIcon(PointerIcon.Hand).clickable { tune(c) }.padding(end = 6.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Spacer(Modifier.width(3.dp).fillMaxHeight().background(if (playing) S.amber else Color.Transparent))
                            Label(c.number.toString(), 12, if (playing) S.amber else S.muted, modifier = Modifier.padding(start = 12.dp).width(35.dp))
                            Column(Modifier.weight(1f)) {
                                Label(c.name, 14, if (playing) S.amber else S.text, true)
                                now[c.epgId]?.let { Label(it.title, 12, S.textSoft, modifier = Modifier.padding(top = 3.dp)) }
                            }
                            Action(if (fav) Icons.Outlined.Star else Icons.Outlined.StarBorder,
                                if (fav) "Remove from favorites" else "Add to favorites", fav, click = toggle)
                        }
                    }
                }
            }
            VerticalScrollbar(rememberScrollbarAdapter(state), Modifier.align(Alignment.CenterEnd).fillMaxHeight())
            if (filtered.isEmpty()) Column(Modifier.padding(18.dp)) {
                Label(when {
                    query.isNotBlank() -> "No matching channels in this group."
                    group == Groups.FAV -> "Select a star to save a favorite."
                    refresh is RefreshState.Running -> (refresh as RefreshState.Running).step
                    refresh is RefreshState.Failed -> (refresh as RefreshState.Failed).message
                    else -> "No channels in this group."
                }, color = S.textSoft, lines = 4)
                if (refresh is RefreshState.Failed) Action(Icons.Outlined.Refresh, "Retry", caption = true) { vm.refresh(force = true) }
            }
        }
    }
}
