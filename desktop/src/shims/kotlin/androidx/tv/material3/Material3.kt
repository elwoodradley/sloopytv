package androidx.tv.material3

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerButton
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit

// The subset of androidx.tv.material3 the app uses, rebuilt on Compose Foundation. Behaviour
// matches the TV library where the app relies on it: Surface is focusable, OK/Enter clicks on
// key-up, holding OK long-clicks. Desktop additions: the mouse focuses what it moves onto, left
// click clicks, right click long-clicks.

val LocalContentColor = compositionLocalOf { Color.White }
private val LocalTextStyle = compositionLocalOf { TextStyle.Default }

class ColorScheme internal constructor(val background: Color, val onBackground: Color, val surface: Color, val onSurface: Color)

fun darkColorScheme(
    primary: Color = Color.White, onPrimary: Color = Color.Black, secondary: Color = Color.White,
    background: Color = Color.Black, onBackground: Color = Color.White, surface: Color = Color.Black,
    onSurface: Color = Color.White, surfaceVariant: Color = Color.Black, onSurfaceVariant: Color = Color.White,
    border: Color = Color.Gray,
): ColorScheme = ColorScheme(background, onBackground, surface, onSurface)

private val LocalColorScheme = staticCompositionLocalOf { darkColorScheme() }

object MaterialTheme {
    val colorScheme: ColorScheme @Composable get() = LocalColorScheme.current
}

@Composable
fun MaterialTheme(colorScheme: ColorScheme, content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalColorScheme provides colorScheme, LocalContentColor provides colorScheme.onSurface, content = content)
}

@Composable
fun Text(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = Color.Unspecified,
    fontSize: TextUnit = TextUnit.Unspecified,
    fontStyle: FontStyle? = null,
    fontWeight: FontWeight? = null,
    fontFamily: FontFamily? = null,
    letterSpacing: TextUnit = TextUnit.Unspecified,
    textDecoration: TextDecoration? = null,
    textAlign: TextAlign? = null,
    lineHeight: TextUnit = TextUnit.Unspecified,
    overflow: TextOverflow = TextOverflow.Clip,
    softWrap: Boolean = true,
    maxLines: Int = Int.MAX_VALUE,
    minLines: Int = 1,
    onTextLayout: (TextLayoutResult) -> Unit = {},
    style: TextStyle = LocalTextStyle.current,
) {
    val c = color.takeOrElse { style.color.takeOrElse { LocalContentColor.current } }
    val merged = style.merge(TextStyle(
        color = c, fontSize = fontSize, fontWeight = fontWeight, fontStyle = fontStyle, fontFamily = fontFamily,
        letterSpacing = letterSpacing, textDecoration = textDecoration, textAlign = textAlign ?: androidx.compose.ui.text.style.TextAlign.Unspecified, lineHeight = lineHeight,
    ))
    BasicText(text, modifier, merged, onTextLayout, overflow, softWrap, maxLines, minLines)
}

@Composable
fun Text(
    text: androidx.compose.ui.text.AnnotatedString,
    modifier: Modifier = Modifier,
    color: Color = Color.Unspecified,
    fontSize: TextUnit = TextUnit.Unspecified,
    fontWeight: FontWeight? = null,
    fontFamily: FontFamily? = null,
    letterSpacing: TextUnit = TextUnit.Unspecified,
    textAlign: TextAlign? = null,
    lineHeight: TextUnit = TextUnit.Unspecified,
    overflow: TextOverflow = TextOverflow.Clip,
    softWrap: Boolean = true,
    maxLines: Int = Int.MAX_VALUE,
    minLines: Int = 1,
    onTextLayout: (TextLayoutResult) -> Unit = {},
    style: TextStyle = LocalTextStyle.current,
) {
    val c = color.takeOrElse { style.color.takeOrElse { LocalContentColor.current } }
    val merged = style.merge(TextStyle(color = c, fontSize = fontSize, fontWeight = fontWeight, fontFamily = fontFamily, letterSpacing = letterSpacing,
        textAlign = textAlign ?: androidx.compose.ui.text.style.TextAlign.Unspecified, lineHeight = lineHeight))
    BasicText(text, modifier, merged, onTextLayout, overflow, softWrap, maxLines, minLines)
}

private inline fun Color.takeOrElse(block: () -> Color): Color = if (this != Color.Unspecified) this else block()

class Border(val border: BorderStroke, val inset: androidx.compose.ui.unit.Dp = androidx.compose.ui.unit.Dp(0f), val shape: Shape = RectangleShape) {
    companion object { val None = Border(BorderStroke(androidx.compose.ui.unit.Dp(0f), Color.Transparent)) }
}

class ClickableSurfaceShape internal constructor(val shape: Shape, val focusedShape: Shape)
class ClickableSurfaceColors internal constructor(
    val containerColor: Color, val contentColor: Color, val focusedContainerColor: Color, val focusedContentColor: Color,
    val pressedContainerColor: Color, val pressedContentColor: Color, val disabledContainerColor: Color, val disabledContentColor: Color,
)
class ClickableSurfaceBorder internal constructor(val border: Border, val focusedBorder: Border, val pressedBorder: Border, val disabledBorder: Border)
class ClickableSurfaceScale internal constructor(val scale: Float, val focusedScale: Float, val pressedScale: Float)
class ClickableSurfaceGlow internal constructor()

object ClickableSurfaceDefaults {
    fun shape(shape: Shape = RectangleShape, focusedShape: Shape = shape, pressedShape: Shape = shape, disabledShape: Shape = shape, focusedDisabledShape: Shape = shape) =
        ClickableSurfaceShape(shape, focusedShape)

    @Composable
    fun colors(
        containerColor: Color = Color(0xFF1B1B1F),
        contentColor: Color = LocalContentColor.current,
        focusedContainerColor: Color = Color(0xFFEBE9E4),
        focusedContentColor: Color = Color(0xFF0B0B0C),
        pressedContainerColor: Color = focusedContainerColor,
        pressedContentColor: Color = focusedContentColor,
        disabledContainerColor: Color = containerColor.copy(alpha = 0.4f),
        disabledContentColor: Color = contentColor.copy(alpha = 0.6f),
    ) = ClickableSurfaceColors(containerColor, contentColor, focusedContainerColor, focusedContentColor, pressedContainerColor, pressedContentColor, disabledContainerColor, disabledContentColor)

    fun border(border: Border = Border.None, focusedBorder: Border = border, pressedBorder: Border = focusedBorder, disabledBorder: Border = border, focusedDisabledBorder: Border = disabledBorder) =
        ClickableSurfaceBorder(border, focusedBorder, pressedBorder, disabledBorder)

    fun scale(scale: Float = 1f, focusedScale: Float = 1.1f, pressedScale: Float = scale, disabledScale: Float = scale, focusedDisabledScale: Float = disabledScale) =
        ClickableSurfaceScale(scale, focusedScale, pressedScale)

    fun glow() = ClickableSurfaceGlow()
}

/** How long OK must be held for a long click, as on the TV library. */
private const val LONG_PRESS_MS = 500L

@Composable
fun Surface(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onLongClick: (() -> Unit)? = null,
    enabled: Boolean = true,
    tonalElevation: androidx.compose.ui.unit.Dp = androidx.compose.ui.unit.Dp(0f),
    shape: ClickableSurfaceShape = ClickableSurfaceDefaults.shape(),
    colors: ClickableSurfaceColors = ClickableSurfaceDefaults.colors(),
    scale: ClickableSurfaceScale = ClickableSurfaceDefaults.scale(),
    border: ClickableSurfaceBorder = ClickableSurfaceDefaults.border(),
    glow: ClickableSurfaceGlow = ClickableSurfaceDefaults.glow(),
    interactionSource: MutableInteractionSource? = null,
    content: @Composable BoxScope.() -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    var downAt by remember { mutableStateOf(-1L) }
    var longFired by remember { mutableStateOf(false) }
    val fr = remember { FocusRequester() }
    val container = when { !enabled -> colors.disabledContainerColor; focused -> colors.focusedContainerColor; else -> colors.containerColor }
    val contentColor = when { !enabled -> colors.disabledContentColor; focused -> colors.focusedContentColor; else -> colors.contentColor }
    val b = when { !enabled -> border.disabledBorder; focused -> border.focusedBorder; else -> border.border }
    val s = if (focused) shape.focusedShape else shape.shape
    Box(
        modifier
            .scale(if (focused) scale.focusedScale else scale.scale)
            .onFocusChanged { focused = it.isFocused }
            .focusRequester(fr)
            .onKeyEvent { ev ->
                if (!enabled || ev.key !in OK) return@onKeyEvent false
                val now = System.currentTimeMillis()
                when (ev.type) {
                    KeyEventType.KeyDown -> {
                        if (downAt < 0) { downAt = now; longFired = false }
                        else if (!longFired && onLongClick != null && now - downAt >= LONG_PRESS_MS) { longFired = true; onLongClick() }
                        true
                    }
                    KeyEventType.KeyUp -> {
                        val wasDown = downAt >= 0
                        downAt = -1
                        if (wasDown && !longFired) onClick()
                        true
                    }
                    else -> false
                }
            }
            .focusable(enabled)
            .onPointerEvent(PointerEventType.Enter) { if (enabled && pointerMoved(it)) runCatching { fr.requestFocus() } }
            .onPointerEvent(PointerEventType.Release) { ev ->
                if (!enabled) return@onPointerEvent
                when (ev.button) {
                    PointerButton.Primary -> { runCatching { fr.requestFocus() }; onClick() }
                    PointerButton.Secondary -> { runCatching { fr.requestFocus() }; (onLongClick ?: onClick)() }
                    else -> {}
                }
            }
            .semantics { role = Role.Button; onClick { onClick(); true } }
            .clip(s)
            .background(container, s)
            .then(if (b.border.width.value > 0f) Modifier.border(b.border, b.shape) else Modifier),
        propagateMinConstraints = true,
    ) {
        CompositionLocalProvider(LocalContentColor provides contentColor) { content() }
    }
}

private val OK = setOf(androidx.compose.ui.input.key.Key.DirectionCenter, androidx.compose.ui.input.key.Key.Enter, androidx.compose.ui.input.key.Key.NumPadEnter)

/**
 * Hover focuses only after a real mouse move: a list scrolling under a still pointer would
 * otherwise steal focus from the keyboard on every frame.
 */
private fun pointerMoved(ev: androidx.compose.ui.input.pointer.PointerEvent): Boolean = MouseMotion.recentlyMoved()

object MouseMotion {
    @Volatile var lastMoveAt = 0L
    fun recentlyMoved() = System.currentTimeMillis() - lastMoveAt < 120
}
