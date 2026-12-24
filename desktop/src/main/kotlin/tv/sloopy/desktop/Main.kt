package tv.sloopy.desktop

import androidx.activity.compose.BackDispatcher
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.*
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.platform.Configuration
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.tv.material3.MouseMotion
import kotlinx.coroutines.delay
import tv.sloopy.SloopyApp
import tv.sloopy.ui.SloopyRoot
import tv.sloopy.ui.SloopyViewModel
import tv.sloopy.ui.theme.SloopyTheme

fun main() {
    // X11 window class "sloopytv" (instead of the JVM's "java-lang-Thread"), so the launcher entry,
    // the dock icon and window rules all match the app.
    runCatching {
        val tk = java.awt.Toolkit.getDefaultToolkit()
        tk.javaClass.getDeclaredField("awtAppClassName").apply { isAccessible = true }.set(tk, "sloopytv")
    }
    // Wayland sessions: Compose draws through XWayland; let the toolkit pick the scale itself.
    System.setProperty("awt.useSystemAAFontSettings", "on")
    // Override the drawing backend (OPENGL by default; SOFTWARE keeps drawing while the window is
    // on a hidden workspace, which automated checks need, and is a fallback for broken GL drivers).
    System.getenv("SLOOPY_RENDER_API")?.takeIf { it.isNotBlank() }?.let { System.setProperty("skiko.renderApi", it) }
    val app = SloopyApp.create()
    val store = ViewModelStore()
    val owner = object : ViewModelStoreOwner { override val viewModelStore = store }
    val vm = ViewModelProvider.create(store, viewModelFactory { initializer { SloopyViewModel(app) } })[SloopyViewModel::class]
    tv.sloopy.record.Recorder.rearm(app)
    // Debug builds: SLOOPY_TEST_DEMO=1 starts on the public demo streams (automated checks).
    if (tv.sloopy.BuildConfig.DEBUG && System.getenv("SLOOPY_TEST_DEMO") == "1" && app.graph.providers.providers.value.isEmpty()) vm.addDemo()
    val icon = runCatching { BitmapPainter(org.jetbrains.skia.Image.makeFromEncoded(SloopyApp::class.java.getResourceAsStream("/sloopytv.png")!!.readBytes()).toComposeImageBitmap()) }.getOrNull()

    val layout = LayoutStore(java.io.File(app.filesDir, "window.properties"))
    application {
        val desktop = rememberDesktop(layout)
        val state = desktop.state
        LaunchedEffect(desktop.rewind) { vm.player.player.rewindBuffer(desktop.rewind) }
        LaunchedEffect(Unit) { if (!desktop.hardware) vm.player.player.hardware(false) }
        var confirmExit by remember { mutableStateOf(false) }
        var backHeld by remember { mutableStateOf(false) }
        var backTracking by remember { mutableStateOf(false) }
        fun quit() {
            vm.saveProgress()
            vm.stopPlayback()
            store.clear()   // onCleared: flushes a pending backup, closes the player
            exitApplication()
        }
        fun toggleFullscreen() {
            desktop.toggleFullscreen()
        }

        fun requestQuit() {
            if (tv.sloopy.record.Recorder.hasPending()) {
                desktop.mini = false
                confirmExit = true
            } else quit()
        }
        MiniPlayer(desktop, vm)
        Window(
            visible = !desktop.mini,
            onCloseRequest = ::requestQuit,
            title = "SloopyTV",
            icon = icon,
            state = state,
            onPreviewKeyEvent = { ev ->
                KeyRepeat.track(ev)
                if (ev.type == KeyEventType.KeyDown && (ev.key == Key.Escape || ev.key == Key.Back) && KeyRepeat.repeatCount(ev.nativeKeyEvent) == 0) backTracking = false
                when {
                    ev.type == KeyEventType.KeyDown && ev.key == Key.K && (ev.isMetaPressed || ev.isCtrlPressed)
                        && !vm.locked.value && !vm.modalUp && vm.active.value != null -> { desktop.search = true; true }
                    // Holding Back (Escape) returns to the picture from anywhere, as on the TV.
                    ev.key == Key.Escape && ev.type == KeyEventType.KeyDown && KeyRepeat.repeatCount(ev.nativeKeyEvent) > 0 -> {
                        if (!backHeld) { backHeld = true; vm.goHome() }; true
                    }
                    ev.key == Key.Escape && ev.type == KeyEventType.KeyUp && backHeld -> { backHeld = false; true }
                    ev.type == KeyEventType.KeyDown && (ev.key == Key.F11 || (ev.key == Key.Enter && ev.isAltPressed)) -> { toggleFullscreen(); true }
                    else -> false
                }
            },
            onKeyEvent = { ev ->
                // Keys no screen took: Back goes to the screen's BackHandler, as Android does.
                when {
                    // As on Android, Back fires on release only when its press also went unclaimed:
                    // an overlay that closes on the press must not also take the screen back.
                    ev.type == KeyEventType.KeyDown && (ev.key == Key.Escape || ev.key == Key.Back) -> { if (KeyRepeat.repeatCount(ev.nativeKeyEvent) == 0) backTracking = true; true }
                    ev.type == KeyEventType.KeyUp && (ev.key == Key.Escape || ev.key == Key.Back) -> { val t = backTracking; backTracking = false; if (t) BackDispatcher.dispatch() else true }
                    ev.type == KeyEventType.KeyDown && ev.key == Key.F -> { toggleFullscreen(); true }
                    ev.type == KeyEventType.KeyDown && (ev.key == Key.Plus || ev.key == Key.Equals || ev.key == Key.NumPadAdd || ev.key == Key.VolumeUp) -> { vm.toast("Volume ${vm.player.player.changeVolume(5)}%"); true }
                    ev.type == KeyEventType.KeyDown && (ev.key == Key.Minus || ev.key == Key.NumPadSubtract || ev.key == Key.VolumeDown) -> { vm.toast("Volume ${vm.player.player.changeVolume(-5)}%"); true }
                    ev.type == KeyEventType.KeyDown && (ev.key == Key.M || ev.key == Key.VolumeMute) -> { vm.toast(if (vm.player.player.toggleMute()) "Muted" else "Sound on"); true }
                    ev.type == KeyEventType.KeyDown && ev.key == Key.Home -> { vm.goHome(); true }
                    else -> false
                }
            },
        ) {
            LaunchedEffect(Unit) { delay(300); window.minimumSize = java.awt.Dimension(960, 540) }
            LaunchedEffect(Unit) { TestKeys.start(window) }
            if (confirmExit) androidx.compose.ui.window.DialogWindow(onCloseRequest = { confirmExit = false },
                title = "Recordings", resizable = false,
                state = androidx.compose.ui.window.rememberDialogState(size = DpSize(430.dp, 180.dp))) {
                androidx.compose.foundation.layout.Column(Modifier.fillMaxSize().background(tv.sloopy.ui.theme.Sloopy.surface).padding(20.dp)) {
                    Label("Quit SloopyTV?", 20, bold = true)
                    Label("Quitting stops active recordings. Scheduled recordings need SloopyTV open to start.", lines = 3)
                    androidx.compose.foundation.layout.Row {
                        androidx.compose.material.TextButton({ confirmExit = false }) { Label("Keep open") }
                        androidx.compose.material.TextButton({ confirmExit = false; quit() }) { Label("Quit anyway") }
                    }
                }
            }
            CompositionLocalProvider(LocalContext provides app, LocalViewModelStoreOwner provides owner) {
                // Keep the classic screens at their original aspect ratio. Desktop views fill the window.
                BoxWithConstraints(
                    Modifier.fillMaxSize().background(Color.Black)
                        .onPointerEvent(PointerEventType.Move) { MouseMotion.lastMoveAt = System.currentTimeMillis() }
                ) {
                    val w = if (desktop.expanded) maxWidth else minOf(maxWidth, maxHeight * 16f / 9f)
                    val h = if (desktop.expanded) maxHeight else w * 9f / 16f
                    Box(Modifier.size(w, h).align(Alignment.Center)) {
                        CompositionLocalProvider(
                            LocalDesktop provides desktop,
                            LocalNativeDensity provides androidx.compose.ui.platform.LocalDensity.current,
                            LocalConfiguration provides Configuration(w.value.toInt(), h.value.toInt())) {
                            SloopyTheme { SloopyRoot(vm = vm, onQuit = ::requestQuit) }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Android reports how many times a held key has repeated; AWT does not. The window counts
 * key-downs per key between presses and the shared screens read it back through
 * `nativeKeyEvent.repeatCount`.
 */
object KeyRepeat {
    private val downs = HashMap<Int, Int>()
    private val seen = java.util.WeakHashMap<Any, Int>()

    fun track(ev: KeyEvent) {
        val awt = ev.nativeKeyEvent as? java.awt.event.KeyEvent ?: return
        val code = awt.keyCode
        synchronized(this) {
            when (ev.type) {
                KeyEventType.KeyDown -> { val n = downs[code]?.plus(1) ?: 0; downs[code] = n; seen[awt] = n }
                KeyEventType.KeyUp -> { seen[awt] = 0; downs.remove(code) }
            }
        }
    }

    fun repeatCount(native: Any): Int = synchronized(this) { seen[native] ?: 0 }
}

/** The desktop's folder chooser, for Settings › Recordings › Choose a folder. */
object FolderPicker {
    fun pick(done: (java.io.File?) -> Unit) {
        Thread({
            val dir = runCatching {
                // The desktop portal's own dialog when zenity or kdialog is there; Swing's otherwise.
                val cmd = when {
                    java.io.File("/usr/bin/zenity").canExecute() -> listOf("/usr/bin/zenity", "--file-selection", "--directory", "--title=Where SloopyTV saves recordings")
                    java.io.File("/usr/bin/kdialog").canExecute() -> listOf("/usr/bin/kdialog", "--getexistingdirectory", System.getProperty("user.home"))
                    else -> null
                }
                if (cmd != null) {
                    val p = ProcessBuilder(cmd).redirectError(ProcessBuilder.Redirect.DISCARD).start()
                    val out = p.inputStream.bufferedReader().readText().trim()
                    if (p.waitFor() == 0 && out.isNotBlank()) java.io.File(out) else null
                } else {
                    var chosen: java.io.File? = null
                    javax.swing.SwingUtilities.invokeAndWait {
                        val fc = javax.swing.JFileChooser().apply { fileSelectionMode = javax.swing.JFileChooser.DIRECTORIES_ONLY; dialogTitle = "Where SloopyTV saves recordings" }
                        if (fc.showOpenDialog(null) == javax.swing.JFileChooser.APPROVE_OPTION) chosen = fc.selectedFile
                    }
                    chosen
                }
            }.getOrNull()
            javax.swing.SwingUtilities.invokeLater { done(dir) }
        }, "folder-picker").apply { isDaemon = true }.start()
    }
}

/**
 * Debug builds only (SLOOPY_DEBUG=1 with SLOOPY_TEST_KEYS=<fifo>): key names written to the fifo
 * ("Down", "Enter", "Escape", or "hold Enter") are delivered to the window as if typed, without
 * the window needing the desktop's focus. For automated checks; inert in normal use.
 */
object TestKeys {
    fun start(window: java.awt.Window) {
        if (!tv.sloopy.BuildConfig.DEBUG) return
        val path = System.getenv("SLOOPY_TEST_KEYS")?.takeIf { it.isNotBlank() } ?: return
        Thread({
            while (true) {
                runCatching {
                    java.io.File(path).bufferedReader().useLines { lines ->
                        for (line in lines) {
                            val parts = line.trim().split(" ")
                            val hold = parts.first() == "hold"
                            val name = parts.last()
                            val code = java.awt.event.KeyEvent::class.java.getField("VK_" + name.uppercase()).getInt(null)
                            fun send(id: Int) = javax.swing.SwingUtilities.invokeAndWait {
                                val target = focusTarget(window)
                                // Tell the canvas it has focus (the desktop may have it elsewhere).
                                if (!target.isFocusOwner) target.dispatchEvent(java.awt.event.FocusEvent(target, java.awt.event.FocusEvent.FOCUS_GAINED))
                                target.dispatchEvent(java.awt.event.KeyEvent(target, id, System.currentTimeMillis(), 0, code, java.awt.event.KeyEvent.CHAR_UNDEFINED))
                            }
                            send(java.awt.event.KeyEvent.KEY_PRESSED)
                            if (hold) repeat(12) { Thread.sleep(60); send(java.awt.event.KeyEvent.KEY_PRESSED) }
                            Thread.sleep(40)
                            send(java.awt.event.KeyEvent.KEY_RELEASED)
                            Thread.sleep(120)
                        }
                    }
                }
            }
        }, "test-keys").apply { isDaemon = true }.start()
    }

    /** The component Compose listens to for keys: the deepest focusable one in the window. */
    private fun focusTarget(window: java.awt.Window): java.awt.Component {
        fun walk(c: java.awt.Component): java.awt.Component? {
            if (c is java.awt.Container) for (child in c.components) walk(child)?.let { return it }
            return if (c.isFocusable && c !is java.awt.Window && c.javaClass.name.contains("Skia", true)) c else null
        }
        return window.mostRecentFocusOwner ?: walk(window) ?: window
    }
}
