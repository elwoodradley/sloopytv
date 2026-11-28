package androidx.activity.compose

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState

/**
 * Android's back dispatcher for the desktop. The window sends Escape (and the mouse's back
 * button) here when no composable consumed it, the way Android delivers an unconsumed Back key;
 * the newest enabled handler gets it.
 */
object BackDispatcher {
    class Entry(var enabled: Boolean, var onBack: () -> Unit)
    private val stack = ArrayList<Entry>()
    fun add(e: Entry) { synchronized(stack) { stack.add(e) } }
    fun remove(e: Entry) { synchronized(stack) { stack.remove(e) } }
    /** True when a handler took it. */
    fun dispatch(): Boolean {
        val e = synchronized(stack) { stack.lastOrNull { it.enabled } } ?: return false
        e.onBack(); return true
    }
}

@Composable
fun BackHandler(enabled: Boolean = true, onBack: () -> Unit) {
    val current = rememberUpdatedState(onBack)
    val entry = remember { BackDispatcher.Entry(enabled) { current.value() } }
    SideEffect { entry.enabled = enabled }
    DisposableEffect(entry) {
        BackDispatcher.add(entry)
        onDispose { BackDispatcher.remove(entry) }
    }
}

class ManagedActivityResultLauncher<I, O>(private val launchFn: (I) -> Unit) {
    fun launch(input: I) = launchFn(input)
}

/**
 * Speech recognition has no desktop counterpart (launch throws, so callers show their "could not
 * start" toast); the folder picker opens the desktop's own folder chooser.
 */
@Composable
fun <I, O> rememberLauncherForActivityResult(
    contract: androidx.activity.result.contract.ActivityResultContract<I, O>,
    onResult: (O) -> Unit,
): ManagedActivityResultLauncher<I, O> {
    val cb = rememberUpdatedState(onResult)
    return remember(contract) { ManagedActivityResultLauncher { input -> contract.run(input) { cb.value(it) } } }
}
