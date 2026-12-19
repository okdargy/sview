import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import party.dargy.sview.DefaultBackgroundColors

private const val BLOB_ALPHA = 0.55f
private const val SOFTNESS = 1.15f
private const val CYCLE_MS = 30_000f
private const val TIME_WRAP_MS = 1_500_000L
private const val DOWNSCALE = 8
private const val COLOR_TRANSITION_MS = 800

private val blobs = listOf(
    floatArrayOf(1.00f, 0.55f, 0.65f, 0.55f, 0.05f, 0.05f),
    floatArrayOf(0.78f, 0.45f, 0.60f, 0.60f, 0.15f, 0.10f),
    floatArrayOf(0.62f, 0.50f, 0.70f, 0.50f, 0.00f, 0.20f),
)

@Composable
fun AnimatedBlobBackground(colors: List<Color>, frameTimeMs: () -> Long) {
    val animated = (colors + DefaultBackgroundColors).take(3).mapIndexed { i, color ->
        animateColorAsState(color, tween(COLOR_TRANSITION_MS), label = "background$i")
    }
    Spacer(
        Modifier.fillMaxSize().drawWithCache {
            val c = animated.map { it.value }
            val base = rasterize(Size(size.width / DOWNSCALE, size.height / DOWNSCALE)) {
                drawRect(Brush.linearGradient(c, start = Offset.Zero, end = Offset(size.width, size.height)))
            }
            val fullSize = IntSize(size.width.roundToInt(), size.height.roundToInt())
            val radii = blobs.map { size.minDimension * it[1] * SOFTNESS }
            val sprites = radii.mapIndexed { i, r ->
                val small = r / DOWNSCALE
                rasterize(Size(2 * small, 2 * small)) {
                    drawRect(Brush.radialGradient(listOf(c[i].copy(alpha = BLOB_ALPHA), Color.Transparent), center, small))
                }
            }
            onDrawBehind {
                val time = (frameTimeMs() % TIME_WRAP_MS) / CYCLE_MS
                drawImage(base, dstSize = fullSize, filterQuality = FilterQuality.Low)
                blobs.forEachIndexed { i, blob ->
                    val a = (time * blob[0] * 2 * PI).toFloat()
                    val r = radii[i]
                    val x = size.width * (blob[4] + blob[2] * (0.5f + 0.5f * cos(a))) - r
                    val y = size.height * (blob[5] + blob[3] * (0.5f + 0.5f * sin(a))) - r
                    val d = (2 * r).roundToInt()
                    drawImage(sprites[i], dstOffset = IntOffset(x.roundToInt(), y.roundToInt()), dstSize = IntSize(d, d), filterQuality = FilterQuality.Low)
                }
            }
        }
    )
}

private fun Density.rasterize(size: Size, block: DrawScope.() -> Unit): ImageBitmap {
    val bitmap = ImageBitmap(ceil(size.width).toInt().coerceAtLeast(1), ceil(size.height).toInt().coerceAtLeast(1))
    CanvasDrawScope().draw(this, LayoutDirection.Ltr, Canvas(bitmap), size, block)
    return bitmap
}
