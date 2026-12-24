package tv.sloopy.desktop

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import tv.sloopy.ui.theme.Sloopy

/** A channel click always tunes live. The timeline starts after the fixed channel column. */
internal fun guideEpoch(x: Float, channelWidth: Int, scroll: Int, start: Long, pxPerSec: Float): Long? {
    if (x < channelWidth) return null
    return start + ((x - channelWidth + scroll) / pxPerSec).toLong()
}

// Use pointer input rather than focusable buttons so the keyboard cursor still owns the grid.
@Composable
internal fun guideRowInput(
    name: String, channelWidth: Dp, scroll: ScrollState, start: Long, pxPerSec: Float,
    select: (epoch: Long?, menu: Boolean) -> Unit
): Modifier {
    val pick by rememberUpdatedState(select)
    var hover by remember { mutableStateOf(false) }
    return Modifier.pointerHoverIcon(PointerIcon.Hand)
        .onPointerEvent(PointerEventType.Enter) { hover = true }
        .onPointerEvent(PointerEventType.Exit) { hover = false }
        .then(if (hover) Modifier.background(Sloopy.amber.copy(alpha = .12f)) else Modifier)
        .semantics(mergeDescendants = true) {
            role = Role.Button
            onClick("Watch $name") { pick(null, false); true }
        }
        .pointerInput(channelWidth, scroll, start, pxPerSec) {
            val width = channelWidth.roundToPx()
            awaitEachGesture {
                // awaitFirstDown filters out secondary mouse presses on desktop.
                var event: PointerEvent
                do { event = awaitPointerEvent() } while (event.type != PointerEventType.Press)
                val down = event.changes.firstOrNull { it.pressed && !it.isConsumed } ?: return@awaitEachGesture
                val button = event.button
                if (button != PointerButton.Primary && button != PointerButton.Secondary && button != null) return@awaitEachGesture
                val up = waitForUpOrCancellation() ?: return@awaitEachGesture
                if ((up.position - down.position).getDistance() > viewConfiguration.touchSlop) return@awaitEachGesture
                up.consume()
                val epoch = guideEpoch(up.position.x, width, scroll.value, start, pxPerSec)
                pick(epoch, button == PointerButton.Secondary)
            }
        }
}

@Composable
internal fun groupHeader(open: () -> Unit): Modifier {
    val show by rememberUpdatedState(open)
    return Modifier.pointerHoverIcon(PointerIcon.Hand)
        .semantics { onClick("Show groups") { show(); true } }
        .pointerInput(Unit) { detectTapGestures { show() } }
}
