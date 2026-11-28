package tv.sloopy.player

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.dp
import org.jetbrains.skia.FilterMipmap
import org.jetbrains.skia.FilterMode
import org.jetbrains.skia.Image
import org.jetbrains.skia.MipmapMode
import org.jetbrains.skia.Rect

/**
 * mpv's picture, fitted inside the given space on black (letterboxed, never cropped). Only the
 * draw phase reads the frame counter, so a new frame repaints this box and nothing else.
 */
@Composable
fun VideoSurface(player: MpvPlayer, modifier: Modifier = Modifier) {
    val owner = androidx.compose.runtime.remember { Any() }
    androidx.compose.runtime.DisposableEffect(player) { onDispose { player.setViewSize(owner, 0, 0) } }
    Box(
        modifier
            .onSizeChanged { player.setViewSize(owner, it.width, it.height) }
            .drawBehind {
                drawRect(Color.Black)
                player.frames.longValue   // subscribe to new frames
                val img = player.withFront { bmp -> bmp?.let { Image.makeFromBitmap(it) } } ?: return@drawBehind
                try {
                    val scale = minOf(size.width / img.width, size.height / img.height)
                    val w = img.width * scale; val h = img.height * scale
                    val x = (size.width - w) / 2f; val y = (size.height - h) / 2f
                    drawIntoCanvas { c ->
                        c.nativeCanvas.drawImageRect(
                            img, Rect.makeWH(img.width.toFloat(), img.height.toFloat()), Rect.makeXYWH(x, y, w, h),
                            FilterMipmap(FilterMode.LINEAR, MipmapMode.NONE), null, true,
                        )
                    }
                } finally { img.close() }
            }
    ) {
        player.unavailable?.let { why ->
            androidx.tv.material3.Text(why, color = Color.White, modifier = Modifier.align(Alignment.Center).widthIn(max = 640.dp).padding(24.dp))
        }
    }
}
