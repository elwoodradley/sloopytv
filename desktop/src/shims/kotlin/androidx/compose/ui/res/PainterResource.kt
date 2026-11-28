package androidx.compose.ui.res

import androidx.compose.ui.graphics.toComposeImageBitmap

/** `R.drawable.x` ids are indexes into [tv.sloopy.R.drawable.paths]; the PNGs ride on the classpath. */
@androidx.compose.runtime.Composable
fun painterResource(id: Int): androidx.compose.ui.graphics.painter.Painter {
    val path = tv.sloopy.R.drawable.paths[id]
    return androidx.compose.runtime.remember(path) {
        val bytes = tv.sloopy.R::class.java.getResourceAsStream("/$path")!!.use { it.readBytes() }
        androidx.compose.ui.graphics.painter.BitmapPainter(org.jetbrains.skia.Image.makeFromEncoded(bytes).toComposeImageBitmap())
    }
}
