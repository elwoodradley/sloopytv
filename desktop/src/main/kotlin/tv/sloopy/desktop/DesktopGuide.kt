package tv.sloopy.desktop

import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ViewList
import androidx.compose.material.icons.outlined.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*
import tv.sloopy.data.RefreshState
import tv.sloopy.data.channelEpgKey
import tv.sloopy.data.db.ChannelEntity
import tv.sloopy.data.db.ProgrammeEntity
import tv.sloopy.player.VideoSurface
import tv.sloopy.ui.*
import tv.sloopy.ui.common.ChannelLogo
import tv.sloopy.ui.common.TimeFmt
import tv.sloopy.ui.theme.Sloopy as S
import java.time.*
import java.time.format.DateTimeFormatter

internal data class Slot(val left: Float, val width: Float)
internal fun visibleSlot(from: Long, to: Long, origin: Long, unit: Float, scroll: Float, width: Float): Slot? {
    val left = ((from - origin) * unit - scroll).coerceAtLeast(0f)
    val right = ((to - origin) * unit - scroll).coerceAtMost(width)
    return if (right - left > 2f) Slot(left, right - left) else null
}

@Composable
internal fun clockSeconds(): Long {
    val time by produceState(System.currentTimeMillis() / 1000) {
        while (true) { delay(15000); value = System.currentTimeMillis() / 1000 }
    }
    return time
}

@Composable
internal fun DesktopGuide(vm: SloopyViewModel, go: (String) -> Unit, home: () -> Unit) {
    val desktop = LocalDesktop.current
    val group by vm.group.collectAsState()
    val categories by vm.liveCategories.collectAsState()
    val hidden by vm.hiddenGroups.collectAsState()
    val locked by vm.lockedGroups.collectAsState()
    val unlocked by vm.unlockedSession.collectAsState()
    val groups = remember(categories, hidden, locked, unlocked) {
        listOf(Groups.ALL to "All channels", Groups.FAV to "Favorites") +
            categories.filter { it.id !in hidden && (unlocked || it.id !in locked) }.map { it.id to it.name }
    }
    val channels by vm.visibleChannels.collectAsState()
    val current by vm.currentChannel.collectAsState()
    val favorites by vm.favouriteIds.collectAsState()
    val guide by vm.groupGuide.collectAsState()
    val now = clockSeconds()
    val refresh by vm.refreshState.collectAsState()
    val finished = refresh as? RefreshState.Done
    var start by remember { mutableLongStateOf(vm.guideWindowStart(now)) }
    val slots = ((GUIDE_HOURS_BACK + GUIDE_HOURS_FWD) * 2).toInt()
    val end = start + slots * 1800L
    val list = rememberLazyListState()
    val scroll = rememberScrollState()
    val scope = rememberCoroutineScope()
    var hover by remember(group) { mutableStateOf<Pair<ChannelEntity, ProgrammeEntity?>?>(null) }
    var selected by remember(group) { mutableStateOf<Pair<ChannelEntity, ProgrammeEntity?>?>(null) }
    var showGroups by remember { mutableStateOf(true) }
    var preview by remember { mutableStateOf(true) }
    val rowHeight = if (desktop.compact) 42.dp else 62.dp
    val slotWidth = if (desktop.compact) 138 else 186
    val zone = ZoneId.systemDefault()
    val dates = remember(start) {
        val first = Instant.ofEpochSecond(start).atZone(zone).toLocalDate()
        val last = Instant.ofEpochSecond(end - 1).atZone(zone).toLocalDate()
        generateSequence(first) { it.plusDays(1) }.takeWhile { it <= last }.toList()
    }
    Page("TV guide", home, {
        val scale = LocalDensity.current.density
        fun jump(time: Long) { scope.launch { scroll.scrollTo(((time - start) * slotWidth / 1800f * scale).toInt().coerceAtLeast(0)) } }
        var datesOpen by remember { mutableStateOf(false) }
        val day = Instant.ofEpochSecond(start + (scroll.value / scale * 1800 / slotWidth).toLong()).atZone(zone).toLocalDate()
        Action(Icons.AutoMirrored.Outlined.ViewList, "Groups", showGroups, true) { showGroups = !showGroups }
        Box {
            Action(Icons.Outlined.CalendarMonth, day.format(DateTimeFormatter.ofPattern("EEE, MMM d")), caption = true) { datesOpen = true }
            DropdownMenu(datesOpen, { datesOpen = false }) {
                dates.forEach { date ->
                    DropdownMenuItem({ datesOpen = false; jump(date.atStartOfDay(zone).toEpochSecond()) }) {
                        Label(date.format(DateTimeFormatter.ofPattern("EEEE, MMM d")))
                    }
                }
            }
        }
        Action(Icons.Outlined.ChevronLeft, "One hour earlier") { scope.launch { scroll.scrollBy(-2f * slotWidth * scale) } }
        Action(Icons.Outlined.MyLocation, "Now", true, true) { jump(now - 900) }
        Action(Icons.Outlined.ChevronRight, "One hour later") { scope.launch { scroll.scrollBy(2f * slotWidth * scale) } }
        if (refresh is RefreshState.Running) {
            CircularProgressIndicator(Modifier.padding(10.dp).size(18.dp), color = S.amber, strokeWidth = 2.dp)
        } else {
            Action(Icons.Outlined.Refresh, "Refresh guide") { vm.refreshEpgNow(force = true) }
        }
        Action(Icons.Outlined.DensitySmall, "Compact rows", desktop.compact) { desktop.compact = !desktop.compact }
        Action(Icons.Outlined.PictureInPicture, "Preview", preview) { preview = !preview }
        Action(Icons.Outlined.Tv, "Classic guide") { go("guide-tv") }
    }) {
        val scale = LocalDensity.current.density
        val slotPx = with(LocalDensity.current) { slotWidth.dp.roundToPx() }
        val unit = slotPx / 1800f
        val channelWidth = 218.dp
        val first by remember { derivedStateOf { list.firstVisibleItemIndex / 15 } }
        val hour by remember(unit) { derivedStateOf { (scroll.value / unit / 3600).toLong() } }
        // Keep following the clock while at Now. Preserve the time being browsed otherwise.
        var previousTick by remember(slotPx) { mutableStateOf<Long?>(null) }
        LaunchedEffect(now, slotPx) {
            if (scroll.isScrollInProgress) return@LaunchedEffect
            val origin = vm.guideWindowStart(now)
            val left = start + (scroll.value / unit).toLong()
            val previous = previousTick
            val follow = previous == null || kotlin.math.abs(left - (previous - 900)) < 30
            if (follow || origin != start) {
                start = origin
                val target = if (follow) now - 900 else left
                scroll.scrollTo(((target - origin) * unit).toInt().coerceAtLeast(0))
            }
            previousTick = now
        }
        LaunchedEffect(group, channels.isEmpty()) {
            val playing = channels.indexOfFirst { it.id == current?.id }
            list.scrollToItem((playing - 2).coerceAtLeast(0))
        }
        LaunchedEffect(channels, group, first, hour, start, finished, guide?.key) {
            val t = start + hour * 3600
            vm.ensureGuide(group, channels, first * 15 - 15, first * 15 + 90,
                maxOf(start, t - 3600), minOf(end, t + 8 * 3600), first * 15 + 8)
        }
        LaunchedEffect(group, first) { vm.kickSweep() }
        LaunchedEffect(finished) { hover = null }
        GuideStatus(vm, refresh)
        fun watch(c: ChannelEntity) { vm.watchLive(c); home() }
        if (preview) {
            Row(Modifier.fillMaxWidth().height(136.dp).padding(horizontal = 20.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.width(206.dp).fillMaxHeight().clickable { home() }) {
                    VideoSurface(vm.player.player, Modifier.fillMaxSize())
                }
                val c = hover?.first ?: current
                val p = hover?.second ?: c?.let { guide?.rows?.get(channelEpgKey(it))?.firstOrNull { r -> now in r.startEpoch until r.stopEpoch } }
                Column(Modifier.weight(1f).padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Label(listOfNotNull(c?.name, p?.let { TimeFmt.hhmm(it.startEpoch) + " – " + TimeFmt.hhmm(it.stopEpoch) }).joinToString("    ·    "), 13, S.amber, true)
                    Label(p?.title ?: "Select a channel", 22, bold = true)
                    Label(p?.description.orEmpty(), 14, S.textSoft, lines = 2)
                }
                if (current != null) Action(Icons.Outlined.PlayArrow, "Live TV", caption = true, click = home)
            }
        }
        Row(Modifier.weight(1f)) {
            if (showGroups) {
                val groupList = rememberLazyListState()
                var filter by remember { mutableStateOf("") }
                val matches = remember(groups, filter) { groups.filter { it.second.contains(filter.trim(), true) } }
                LaunchedEffect(matches) {
                    groupList.scrollToItem(if (filter.isEmpty()) matches.indexOfFirst { it.first == group }.coerceAtLeast(0) else 0)
                }
                Column(Modifier.width(196.dp).fillMaxHeight().background(S.surface)) {
                    Label("GROUPS", 12, S.muted, true, Modifier.padding(14.dp))
                    if (groups.size > 8) Filter(filter, "Find a group", Modifier.fillMaxWidth()) { filter = it }
                    if (matches.isEmpty()) Label("No matching groups", 13, S.muted, modifier = Modifier.padding(12.dp))
                    Box(Modifier.weight(1f)) {
                        LazyColumn(state = groupList) {
                            items(matches, key = { it.first }) { (id, name) ->
                                Choice(name, group == id) { vm.selectGroup(id) }
                            }
                        }
                        VerticalScrollbar(rememberScrollbarAdapter(groupList), Modifier.align(Alignment.CenterEnd).fillMaxHeight())
                    }
                }
            }
            Column(Modifier.weight(1f).fillMaxHeight()) {
                Row(Modifier.height(44.dp).fillMaxWidth().background(S.surface2), verticalAlignment = Alignment.CenterVertically) {
                    Label("${channels.size} channels", 14, S.textSoft, true, Modifier.width(channelWidth).padding(start = 14.dp))
                    Row(Modifier.horizontalScroll(scroll)) {
                        repeat(slots) { i ->
                            Label(TimeFmt.hhmm(start + i * 1800L), 13, S.textSoft, true, Modifier.width(slotWidth.dp).padding(start = 10.dp))
                        }
                    }
                }
                Box(Modifier.weight(1f).fillMaxWidth()) {
                    if (channels.isEmpty()) Label(if (group == Groups.FAV) "Star a channel to add it here." else "No channels in this group", modifier = Modifier.align(Alignment.Center))
                    LazyColumn(Modifier.fillMaxSize(), list) {
                        items(channels, key = { it.id }) { c ->
                            val entries = guide?.takeIf { it.key == group }?.rows?.get(channelEpgKey(c))
                            Row(Modifier.fillMaxWidth().height(rowHeight)) {
                                val active = c.id == current?.id
                                Row(Modifier.width(channelWidth).fillMaxHeight().background(if (active) S.focus else S.surface)
                                    .pointerHoverIcon(PointerIcon.Hand).onPointerEvent(PointerEventType.Enter) { hover = c to null }
                                    .onPointerEvent(PointerEventType.Press) {
                                        if (it.button == PointerButton.Secondary) selected = c to entries?.firstOrNull { show ->
                                            now in show.startEpoch until show.stopEpoch
                                        }
                                    }
                                    .clickable { watch(c) }.padding(start = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                                    ChannelLogo(c.logo, c.name, 26.dp)
                                    Label(c.name, 13, if (active) S.amber else S.text, true, Modifier.weight(1f).padding(start = 8.dp))
                                    Action(if (c.id in favorites) Icons.Outlined.Star else Icons.Outlined.StarBorder, "Favorite", c.id in favorites) { vm.toggleFavourite(c) }
                                }
                                BoxWithConstraints(Modifier.weight(1f).fillMaxHeight().clipToBounds().draggable(
                                    rememberDraggableState { scroll.dispatchRawDelta(-it) }, Orientation.Horizontal)
                                    .onPointerEvent(PointerEventType.Scroll) { event ->
                                        val change = event.changes.first()
                                        if (change.scrollDelta.x != 0f) { scroll.dispatchRawDelta(change.scrollDelta.x * 48 * scale); change.consume() }
                                    }) {
                                    if (entries.isNullOrEmpty()) {
                                        Box(Modifier.fillMaxSize().clickable { watch(c) }.padding(start = 10.dp), contentAlignment = Alignment.CenterStart) {
                                            Label(if (entries == null) "Loading…" else "No listings · Watch live", 13, S.muted)
                                        }
                                    }
                                    val offset = scroll.value.toFloat()
                                    entries?.forEach { p ->
                                        val part = visibleSlot(p.startEpoch, p.stopEpoch, start, unit, offset, constraints.maxWidth.toFloat()) ?: return@forEach
                                        val live = now in p.startEpoch until p.stopEpoch
                                        val past = p.stopEpoch <= now
                                        val over = hover?.first?.id == c.id && hover?.second == p
                                        Box(Modifier.offset(x = (part.left / scale).dp).width((part.width / scale).dp).fillMaxHeight()
                                            .padding(1.dp).background(when { over -> S.focus; live -> S.amber.copy(alpha = .13f); else -> S.surface })
                                            .pointerHoverIcon(PointerIcon.Hand)
                                            .onPointerEvent(PointerEventType.Enter) { hover = c to p }
                                            .onPointerEvent(PointerEventType.Press) { if (it.button == PointerButton.Secondary) selected = c to p }
                                            .clickable { if (live) watch(c) else selected = c to p }
                                            .padding(horizontal = 9.dp), contentAlignment = Alignment.CenterStart) {
                                            if (part.width > 32 * scale) Column {
                                                Label(p.title, 14, if (past) S.muted else S.text, live)
                                                if (!desktop.compact) Label(TimeFmt.hhmm(p.startEpoch) + " – " + TimeFmt.hhmm(p.stopEpoch), 12, if (live) S.amber else S.muted)
                                            }
                                        }
                                    }
                                    val line = (now - start) * unit - offset
                                    if (line in 0f..constraints.maxWidth.toFloat()) Spacer(Modifier.offset(x = (line / scale).dp).width(1.dp).fillMaxHeight().background(S.amber))
                                }
                            }
                            Divider(color = S.hair)
                        }
                    }
                    VerticalScrollbar(rememberScrollbarAdapter(list), Modifier.align(Alignment.CenterEnd).fillMaxHeight())
                }
                HorizontalScrollbar(rememberScrollbarAdapter(scroll), Modifier.padding(start = channelWidth).fillMaxWidth().height(12.dp))
            }
        }
        selected?.let { (c, p) -> ShowActions(vm, c, p, { selected = null }, home) }
    }
}

@Composable
private fun GuideStatus(vm: SloopyViewModel, refresh: RefreshState) {
    val provider by vm.active.collectAsState()
    val storage by vm.catalog.spaceNote.collectAsState()
    val sweep by vm.sweepProgress.collectAsState()
    val interval by vm.epgIntervalHours.collectAsState()
    val updated by produceState(0L, provider?.id, refresh is RefreshState.Done) {
        value = provider?.let { vm.prefs.refreshedAt(it.id, "epg") } ?: 0L
    }
    val status = when (refresh) {
        is RefreshState.Running -> if (refresh.step == "Guide")
            "Updating guide…" + if (refresh.count > 0) "   ${refresh.count} listings" else ""
            else "Refreshing provider · ${refresh.step}"
        is RefreshState.Failed -> "Refresh failed · " + refresh.message
        else -> storage ?: if (updated > 0) "Guide updated ${TimeFmt.dateTime(updated)}   ·   Every $interval h"
            else "Waiting for guide listings"
    }
    val progress = sweep?.let { (done, count) -> "Checking individual channels   $done / $count" }
    Row(Modifier.fillMaxWidth().background(S.surface2).padding(horizontal = 18.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Label(status, 13, if (refresh is RefreshState.Failed || storage != null) S.amber else S.textSoft,
            modifier = Modifier.weight(1f), lines = 2)
        if (progress != null) Label(progress, 13, S.textSoft)
    }
}

@Composable
internal fun ShowActions(vm: SloopyViewModel, c: ChannelEntity, p: ProgrammeEntity?, close: () -> Unit, home: () -> Unit) {
    val now = clockSeconds()
    AlertDialog(onDismissRequest = close, title = { Label(p?.title ?: c.name, 20, bold = true, lines = 2) },
        text = { Column {
            Label(c.name, 14, S.amber)
            if (p != null) {
                Label(TimeFmt.dateTime(p.startEpoch * 1000) + " – " + TimeFmt.hhmm(p.stopEpoch), 14)
                Label(p.description.orEmpty(), 14, S.textSoft, lines = 5)
                if (p.startEpoch > now) {
                    val has = vm.hasReminder(c.id, p.startEpoch)
                    Action(Icons.Outlined.Alarm, if (has) "Remove reminder" else "Set reminder", caption = true) {
                        if (has) vm.removeReminder(c, p.startEpoch) else vm.addReminder(c, p.title, p.startEpoch, p.stopEpoch)
                        close()
                    }
                }
                if (p.stopEpoch <= now && c.archive && now - p.startEpoch < c.archiveDays.coerceAtLeast(1) * 86400L)
                    Action(Icons.Outlined.Replay, "Watch catch-up", caption = true) { vm.playCatchup(c, p.title, p.startEpoch, p.stopEpoch); close(); home() }
            }
            if (p == null || p.stopEpoch > now) {
                val bookings by vm.recordings.collectAsState()
                val conflicts = bookings.filter { it.status in listOf("scheduled", "recording") &&
                    it.startEpoch < (p?.stopEpoch ?: now + 7200) + 120 && it.stopEpoch > (p?.startEpoch ?: now) - 60 }
                val duplicate = conflicts.any { it.channelId == c.id && (if (p == null)
                    it.startEpoch <= now && it.stopEpoch > now else it.title == p.title && it.stopEpoch == p.stopEpoch + 120) }
                when {
                    duplicate -> Label("Already recording or scheduled", 14, S.amber)
                    c.directUrl?.contains(".m3u8", true) == true ->
                        Label("Recording is unavailable for HLS playlists.", 13, S.textSoft, lines = 2)
                    else -> {
                        if (conflicts.isNotEmpty()) Label("Overlaps with " + conflicts.first().title, 13, S.amber)
                        Label("Recording uses an additional stream. Check your connection limit and keep SloopyTV open.", 13, S.textSoft, lines = 3)
                        Action(Icons.Outlined.FiberManualRecord, if (p == null || p.startEpoch <= now) "Record now" else "Schedule recording", caption = true) {
                            if (p == null) vm.recordNow(c) else vm.scheduleRecording(c, p.title, p.startEpoch, p.stopEpoch)
                            close()
                        }
                    }
                }
            }
        } },
        dismissButton = { TextButton(close) { Text("Close") } },
        confirmButton = { TextButton({ vm.watchLive(c); close(); home() }) { Text("Watch live") } })
}

@Composable
internal fun Choice(name: String, active: Boolean, select: () -> Unit) {
    Row(Modifier.fillMaxWidth().height(40.dp).background(if (active) S.amber.copy(alpha = .12f) else Color.Transparent)
        .pointerHoverIcon(PointerIcon.Hand).clickable(onClick = select).padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        Label(name, 14, if (active) S.amber else S.textSoft, active)
    }
}
