package tv.sloopy.desktop

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.focus.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.*
import coil3.compose.AsyncImage
import kotlinx.coroutines.*
import tv.sloopy.data.channelEpgKey
import tv.sloopy.data.db.*
import tv.sloopy.ui.SloopyViewModel
import tv.sloopy.ui.common.TimeFmt
import tv.sloopy.ui.theme.Sloopy as S

@Composable
internal fun Filter(text: String, placeholder: String, modifier: Modifier, autofocus: Boolean = false, change: (String) -> Unit) {
    val request = remember { FocusRequester() }
    if (autofocus) LaunchedEffect(Unit) { request.requestFocus() }
    Row(modifier.height(40.dp).background(S.surface2), verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Outlined.Search, null, Modifier.padding(horizontal = 10.dp).size(18.dp), tint = S.textSoft)
        BasicTextField(text, change, Modifier.weight(1f).focusRequester(request), singleLine = true,
            cursorBrush = SolidColor(S.amber), textStyle = TextStyle(fontFamily = S.sans, color = S.text, fontSize = 15.sp),
            decorationBox = { Box { if (text.isBlank()) Label(placeholder, 14, S.muted); it() } })
        if (text.isNotEmpty()) Action(Icons.Outlined.Close, "Clear") { change("") }
    }
}

internal fun SloopyViewModel.permitted(c: ChannelEntity): Boolean =
    c.providerId == active.value?.id && c.id !in hiddenChannels.value && c.categoryId !in hiddenGroups.value &&
        (unlockedSession.value || c.categoryId !in lockedGroups.value) &&
        (activeProfile.value?.groups?.contains(c.categoryId) != false)

// Returning to a channel from the guide should preserve playback and its rewind buffer.
internal fun SloopyViewModel.watchLive(c: ChannelEntity) {
    if (!permitted(c)) return
    val live = (playing.value as? tv.sloopy.ui.Playing.Live)?.channel
    if (live?.id != c.id || live.providerId != c.providerId || player.state.value.error != null) tune(c)
    else if (!player.player.isPlaying) player.player.play()
}

private data class Result(val section: String, val name: String, val note: String, val open: () -> Unit)

@Composable
internal fun DesktopSearch(vm: SloopyViewModel, back: () -> Unit, home: () -> Unit,
                           details: (String, Long) -> Unit, play: () -> Unit) {
    val provider by vm.active.collectAsState()
    val channels by vm.channels.collectAsState()
    val profile by vm.activeProfile.collectAsState()
    val recordings by vm.recordings.collectAsState()
    val refresh by vm.refreshState.collectAsState()
    val locks by vm.lockedGroups.collectAsState()
    val unlocked by vm.unlockedSession.collectAsState()
    val hidden by vm.hiddenGroups.collectAsState()
    val disabled by vm.hiddenChannels.collectAsState()
    var text by rememberSaveable { mutableStateOf(vm.lastSearch) }
    var selected by remember { mutableStateOf<Pair<ChannelEntity, ProgrammeEntity>?>(null) }
    var results by remember { mutableStateOf(emptyList<Result>()) }
    var status by remember { mutableStateOf("") }
    val query = text.trim()
    val now = clockSeconds()
    LaunchedEffect(provider?.id, query, channels, profile, recordings, locks, unlocked, hidden, disabled, now / 60, refresh is tv.sloopy.data.RefreshState.Done) {
        results = emptyList()
        vm.lastSearch = text
        val id = provider?.id ?: return@LaunchedEffect
        if (query.isEmpty()) { status = "Search channels, programs, movies, series and recordings."; return@LaunchedEffect }
        status = "Searching…"
        delay(180)
        try {
            val matches = withContext(Dispatchers.Default) {
                val visible = vm.collapse(channels.filter { vm.permitted(it) })
                val byGuide = visible.associateBy(::channelEpgKey)
                val db = vm.graph.db
                buildList {
                    filterChannels(visible, query).take(50).forEach { c ->
                        add(Result("Channels", c.name, "Channel " + c.number) { if (vm.permitted(c)) { vm.watchLive(c); home() } })
                    }
                    if (query.length >= 2) {
                        vm.catalog.searchProgrammes(id, query, now).sortedBy { it.startEpoch }.forEach { p ->
                            val c = byGuide[p.epgId] ?: return@forEach
                            val live = now in p.startEpoch until p.stopEpoch
                            add(Result(if (live) "Live now" else "Upcoming", p.title, c.name + "   ·   " + TimeFmt.dateTime(p.startEpoch * 1000)) {
                                if (vm.permitted(c)) {
                                    if (live) { vm.watchLive(c); home() } else selected = c to p
                                }
                            })
                        }
                        db.vod().search(id, query, 50).filter { profile?.vodCats?.contains(it.categoryId) != false }.forEach { v ->
                            add(Result("Movies", v.name, v.year.orEmpty()) { details("vod", v.id) })
                        }
                        db.series().search(id, query, 50).filter { profile?.seriesCats?.contains(it.categoryId) != false }.forEach { s ->
                            add(Result("Series", s.name, s.releaseDate.orEmpty().take(4)) { details("series", s.id) })
                        }
                    }
                    val allowed = visible.mapTo(HashSet()) { it.id }
                    recordings.filter { it.status == "done" && it.uri != null && it.channelId in allowed &&
                        (it.title.contains(query, true) || it.channelName.contains(query, true)) }.forEach { r ->
                        add(Result("Recordings", r.title, r.channelName) { vm.playRecording(r); play() })
                    }
                }
            }
            results = matches
            status = if (matches.isEmpty()) "No matches" else ""
        } catch (e: CancellationException) { throw e }
        catch (e: Exception) { status = tv.sloopy.TLog.userMessage(e) }
    }
    Page("Search", back, { Action(Icons.Outlined.LiveTv, "Live TV", caption = true, click = home) }) {
        Filter(text, "Search your provider", Modifier.fillMaxWidth().padding(20.dp), true) { text = it }
        if (status.isNotEmpty()) Label(status, color = S.textSoft, modifier = Modifier.padding(horizontal = 22.dp))
        val state = rememberLazyListState()
        LaunchedEffect(query) { state.scrollToItem(0) }
        Box(Modifier.weight(1f)) {
            LazyColumn(Modifier.fillMaxSize().padding(horizontal = 20.dp), state) {
                results.groupBy { it.section }.forEach { (section, rows) ->
                    item { Label(section.uppercase() + "    " + rows.size, 12, S.amber, true, Modifier.padding(vertical = 12.dp)) }
                    items(rows) { r ->
                        Row(Modifier.fillMaxWidth().height(52.dp).pointerHoverIcon(PointerIcon.Hand).clickable(onClick = r.open)
                            .padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Label(r.name, 16, bold = true, modifier = Modifier.weight(1f))
                            Label(r.note, 13, S.textSoft, modifier = Modifier.widthIn(max = 360.dp))
                            Icon(Icons.Outlined.ChevronRight, null, tint = S.muted)
                        }
                        Divider(color = S.hair)
                    }
                }
            }
            VerticalScrollbar(rememberScrollbarAdapter(state), Modifier.align(Alignment.CenterEnd).fillMaxHeight())
        }
        selected?.let { (c, p) -> ShowActions(vm, c, p, { selected = null }, home) }
    }
}

private data class Poster(val id: Long, val title: String, val image: String?, val year: String?, val category: String?)

@Composable
internal fun DesktopLibrary(vm: SloopyViewModel, kind: String, home: () -> Unit, open: (Long) -> Unit) {
    val movie = kind == "vod"
    val provider by vm.active.collectAsState()
    val id = provider?.id ?: return
    val profile by vm.activeProfile.collectAsState()
    val allowed = vm.allowedCats(kind)
    val fav by (if (movie) vm.favouriteVodIds else vm.favouriteSeriesIds).collectAsState()
    val refresh by vm.refreshState.collectAsState()
    val db = vm.graph.db
    val categories by produceState(emptyList<CategoryEntity>(), id, profile, refresh) {
        value = db.categories().byKindOnce(id, kind).filter { allowed == null || it.id in allowed }
    }
    val history by remember(id) { db.progress().recent(id) }.collectAsState(initial = emptyList())
    var shelf by rememberSaveable(id, profile, kind) { mutableStateOf("recent") }
    var query by rememberSaveable(id, profile, kind) { mutableStateOf("") }
    var posters by remember { mutableStateOf(emptyList<Poster>()) }
    var message by remember { mutableStateOf("") }
    LaunchedEffect(shelf, query, id, profile, fav, refresh, history) {
        message = "Loading…"
        val search = query.trim()
        if (search.isNotEmpty()) delay(200)
        val ids = if (shelf == "continue") history.filter { it.kind == if (movie) "vod" else "episode" }
            .map { it.parentId ?: it.itemId }.distinct() else fav.toList()
        val cat = shelf.removePrefix("cat:")
        try {
            posters = withContext(Dispatchers.IO) {
                val rows = if (movie) with(db.vod()) {
                    when {
                        search.isNotEmpty() -> search(id, search, 250)
                        shelf == "recent" -> recent(id, 150)
                        shelf.startsWith("cat:") -> byCategory(id, cat)
                        else -> ids.chunked(400).flatMap { byIds(id, it) }
                    }.map { Poster(it.id, it.name, it.poster, it.year, it.categoryId) }
                } else with(db.series()) {
                    when {
                        search.isNotEmpty() -> search(id, search, 250)
                        shelf == "recent" -> recent(id, 150)
                        shelf.startsWith("cat:") -> byCategory(id, cat)
                        else -> ids.chunked(400).flatMap { byIds(id, it) }
                    }.map { Poster(it.id, it.name, it.cover, it.releaseDate?.take(4), it.categoryId) }
                }
                val visible = rows.filter { allowed == null || it.category in allowed }
                if (shelf == "continue" && search.isBlank()) visible.sortedBy { ids.indexOf(it.id) } else visible
            }
            message = if (posters.isEmpty()) "No titles here. Try another category or provider." else ""
        } catch (e: CancellationException) { throw e }
        catch (e: Exception) { message = tv.sloopy.TLog.userMessage(e) }
    }
    Page(if (movie) "Movies" else "Series", home, {
        Filter(query, "Search all categories", Modifier.width(300.dp)) { query = it }
    }) {
        Row(Modifier.fillMaxSize()) {
            LazyColumn(Modifier.width(222.dp).fillMaxHeight().background(S.surface)) {
                items(listOf("recent" to "Recently added", "continue" to "Continue watching", "saved" to "My list") +
                    categories.map { "cat:" + it.id to it.name }) { (key, title) ->
                    Choice(title, key == shelf && query.isEmpty()) { query = ""; shelf = key }
                }
            }
            if (message.isNotBlank()) Label(message, modifier = Modifier.padding(24.dp))
            else key(shelf, query) {
                val state = rememberLazyGridState()
                Box(Modifier.weight(1f)) {
                    LazyVerticalGrid(GridCells.Adaptive(144.dp), Modifier.fillMaxSize(), state,
                        contentPadding = PaddingValues(18.dp), horizontalArrangement = Arrangement.spacedBy(14.dp),
                        verticalArrangement = Arrangement.spacedBy(18.dp)) {
                        items(posters, key = { it.id }) { item ->
                            Column(Modifier.pointerHoverIcon(PointerIcon.Hand).clickable { open(item.id) }) {
                                Box(Modifier.fillMaxWidth().aspectRatio(2f / 3).background(S.surface2)) {
                                    Label(item.title, 18, bold = true, lines = 4, modifier = Modifier.align(Alignment.Center).padding(10.dp))
                                    AsyncImage(item.image, item.title, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                                    val saved = item.id in fav
                                    Box(Modifier.align(Alignment.TopEnd).background(S.scrim)) {
                                        Action(if (saved) Icons.Outlined.Star else Icons.Outlined.StarBorder, "My list", saved) {
                                            vm.toggleItemFavourite(kind, item.id)
                                        }
                                    }
                                }
                                Label(item.title, 14, bold = true, modifier = Modifier.padding(top = 8.dp))
                                Label(item.year.orEmpty(), 12, S.muted)
                            }
                        }
                    }
                    VerticalScrollbar(rememberScrollbarAdapter(state), Modifier.align(Alignment.CenterEnd).fillMaxHeight())
                }
            }
        }
    }
}
