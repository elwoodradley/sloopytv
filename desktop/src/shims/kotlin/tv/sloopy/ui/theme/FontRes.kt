package tv.sloopy.ui.theme

import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight

private val fontBytes = HashMap<Int, ByteArray>()

/**
 * Desktop form of Android's `Font(R.font.x, weight, variationSettings)`: the same variable TTF read
 * from the classpath, with the weight axis set. Theme.kt compiles against this unchanged.
 */
fun Font(resId: Int, weight: FontWeight, variationSettings: FontVariation.Settings): androidx.compose.ui.text.font.Font {
    val path = tv.sloopy.R.font.paths[resId]
    val bytes = synchronized(fontBytes) { fontBytes.getOrPut(resId) { tv.sloopy.R::class.java.getResourceAsStream("/$path")!!.use { it.readBytes() } } }
    return androidx.compose.ui.text.platform.Font("$path#${weight.weight}", bytes, weight, androidx.compose.ui.text.font.FontStyle.Normal, variationSettings)
}
