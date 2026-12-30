package com.example.musicplayer.presentation.components

import android.graphics.Bitmap
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import coil3.BitmapImage
import coil3.imageLoader
import coil3.request.ImageRequest
import coil3.request.allowHardware
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private const val AMBIENT_ARTWORK_SIZE_PX = 48

@Composable
internal fun Modifier.artworkGradient(uri: String?, compact: Boolean): Modifier {
    val context = LocalContext.current
    val revision = LocalArtworkRevision.current
    val shades by produceState<CoverShades?>(null, uri, revision, context) {
        value = if (uri.isNullOrBlank()) null else withContext(Dispatchers.IO) {
            val request = ImageRequest.Builder(context)
                .data(uri)
                .size(AMBIENT_ARTWORK_SIZE_PX, AMBIENT_ARTWORK_SIZE_PX)
                .allowHardware(false)
                .build()
            val image = context.imageLoader.execute(request).image as? BitmapImage
            image?.bitmap?.let { bitmap ->
                val middle = bitmap.height / 2
                CoverShades(
                    top = bitmap.averageColor(0, middle.coerceAtLeast(1)),
                    bottom = bitmap.averageColor(middle, bitmap.height),
                )
            }
        }
    }

    val colors = MaterialTheme.colorScheme
    val base = if (compact) colors.surfaceContainer else colors.background
    val fallback = if (compact) lerp(base, colors.primary, 0.18f) else base
    val top by animateColorAsState(shades?.top ?: fallback, tween(550), label = "Cover top")
    val bottom by animateColorAsState(shades?.bottom ?: base, tween(550), label = "Cover bottom")

    return drawWithCache {
        val brush = if (compact) {
            Brush.horizontalGradient(
                0f to lerp(base, top, 0.65f),
                1f to lerp(base, bottom, 0.48f),
            )
        } else {
            Brush.verticalGradient(
                0f to top.copy(alpha = 0.65f),
                0.22f to top.copy(alpha = 0.88f),
                0.5f to bottom.copy(alpha = 0.68f),
                0.75f to bottom.copy(alpha = 0.24f),
                1f to bottom.copy(alpha = 0f),
            )
        }
        onDrawBehind { drawRect(brush) }
    }
}

private data class CoverShades(val top: Color, val bottom: Color)

private fun Bitmap.averageColor(startRow: Int, endRow: Int): Color {
    val pixels = IntArray(width * (endRow - startRow))
    getPixels(pixels, 0, width, 0, startRow, width, endRow - startRow)
    var red = 0
    var green = 0
    var blue = 0
    for (pixel in pixels) {
        red += android.graphics.Color.red(pixel)
        green += android.graphics.Color.green(pixel)
        blue += android.graphics.Color.blue(pixel)
    }
    // Restore saturation lost to averaging and limit brightness for light covers.
    val hsv = FloatArray(3)
    android.graphics.Color.RGBToHSV(red / pixels.size, green / pixels.size, blue / pixels.size, hsv)
    return Color.hsv(
        hue = hsv[0],
        saturation = (hsv[1] * 1.55f).coerceAtMost(1f),
        value = (hsv[2] * 1.3f).coerceAtMost(0.64f),
    )
}
