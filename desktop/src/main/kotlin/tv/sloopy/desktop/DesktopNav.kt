package tv.sloopy.desktop

import androidx.activity.compose.BackHandler
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.unit.dp
import androidx.navigation.NavType
import androidx.navigation.compose.*
import androidx.navigation.navArgument
import tv.sloopy.ui.SloopyViewModel
import tv.sloopy.ui.getString
import tv.sloopy.ui.getLong
import tv.sloopy.ui.theme.Sloopy as S

@Composable
internal fun DesktopNav(vm: SloopyViewModel, startAtProviders: Boolean, onQuit: () -> Unit) {
    val desktop = LocalDesktop.current
    val nav = rememberNavController()
    val start = remember { if (startAtProviders) "provider/new" else "live" }
    fun home() {
        if (!nav.popBackStack("live", inclusive = false)) {
            nav.navigate("live") { popUpTo(0) { inclusive = true }; launchSingleTop = true }
        }
    }
    fun go(route: String) {
        if (route == "live") home()
        else nav.navigate(route) { launchSingleTop = true; popUpTo("live") }
    }
    fun back() { if (!nav.popBackStack()) home() }
    fun play() { nav.navigate("vodplayer") { launchSingleTop = true } }
    fun details(kind: String, id: Long) { nav.navigate("details/$kind/$id") }
    LaunchedEffect(vm) { vm.homeEvents.collect { home() } }
    LaunchedEffect(vm) { vm.toadEvents.collect { go(it) } }
    LaunchedEffect(desktop.search) {
        if (desktop.search) {
            desktop.search = false
            val here = nav.currentDestination?.route
            if (here != "vodplayer" && here != "provider/{id}") nav.navigate("search") { launchSingleTop = true }
        }
    }
    NavHost(nav, startDestination = start, enterTransition = { EnterTransition.None },
        exitTransition = { ExitTransition.None }, popEnterTransition = { EnterTransition.None },
        popExitTransition = { ExitTransition.None }) {
        composable("live") { LiveScreen(vm, ::go, onQuit) { go("guide") } }
        composable("guide") {
            if (desktop.classic) tv.sloopy.ui.guide.GuideScreen(vm, ::go, onQuit)
            else DesktopGuide(vm, ::go, ::home)
        }
        composable("guide-tv") { ClassicBack(::back) { tv.sloopy.ui.guide.GuideScreen(vm, ::go, onQuit) } }
        composable("settings") { DesktopSettings(vm, ::go, ::home) }
        composable("advanced") {
            ClassicBack(::back) { tv.sloopy.ui.settings.SettingsScreen(vm, ::go, ::back) { nav.navigate("provider/$it") } }
        }
        composable("search") { DesktopSearch(vm, ::back, ::home, ::details, ::play) }
        composable("recordings") { DesktopRecordings(vm, ::home, ::play, ::go) }
        composable("all-recordings") {
            ClassicBack(::back) { tv.sloopy.ui.record.RecordingsScreen(vm, ::go, ::back, ::play) }
        }
        composable("history") { ClassicBack(::home) { tv.sloopy.ui.library.HistoryScreen(vm, ::go, ::home, ::play) } }
        for ((route, kind) in listOf("movies" to "vod", "series" to "series")) {
            composable(route) { DesktopLibrary(vm, kind, ::home) { details(kind, it) } }
        }
        composable("details/{kind}/{id}", arguments = listOf(navArgument("kind") { type = NavType.StringType },
            navArgument("id") { type = NavType.LongType })) { e ->
            ClassicBack(::back) {
                tv.sloopy.ui.library.DetailsScreen(vm, e.arguments!!.getString("kind")!!, e.arguments!!.getLong("id"), ::back, ::play)
            }
        }
        composable("vodplayer") { DesktopVod(vm, ::back) }
        composable("scores") { DesktopSports(vm, ::home, ::go) }
        composable("leagues") { ClassicBack(::back) { tv.sloopy.ui.scores.ScoresScreen(vm, ::go, ::back, ::home) } }
        composable("tonight") { ClassicBack(::home) { tv.sloopy.ui.tonight.TonightScreen(vm, ::go, ::home, ::details) } }
        composable("toad") { ClassicBack(::home) { tv.sloopy.ui.toad.ToadScreen(vm, ::go, ::home) } }
        composable("provider/{id}", arguments = listOf(navArgument("id") { type = NavType.StringType })) { e ->
            ProviderScreen(vm, e.arguments!!.getString("id")?.takeUnless { it == "new" }, {
                nav.navigate("live") { popUpTo(0) { inclusive = true } }
            }, ::back)
        }
    }
}

@Composable
private fun ClassicBack(back: () -> Unit, content: @Composable () -> Unit) {
    Box(Modifier.fillMaxSize()) {
        content()
        Box(Modifier.align(Alignment.TopStart).padding(8.dp).background(S.surface2)) {
            Action(Icons.Outlined.ChevronLeft, "Back", click = back)
        }
    }
}

@Composable
internal fun Page(title: String, back: () -> Unit, actions: @Composable RowScope.() -> Unit = {},
                  content: @Composable ColumnScope.() -> Unit) {
    BackHandler { back() }
    DesktopPage {
        Column(Modifier.fillMaxSize().background(S.ground)) {
            Row(Modifier.fillMaxWidth().height(62.dp).background(S.surface).padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Action(Icons.Outlined.ChevronLeft, "Back", click = back)
                Label(title, 21, bold = true, modifier = Modifier.padding(start = 8.dp))
                Spacer(Modifier.weight(1f))
                actions()
            }
            Divider(color = S.hair)
            content()
        }
    }
}
