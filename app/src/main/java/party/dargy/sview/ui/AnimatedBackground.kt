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
import androidx.compose.ui.unit.IntSize
import kotlin.math.PI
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
            val small = Size((size.width / DOWNSCALE).coerceAtLeast(1f), (size.height / DOWNSCALE).coerceAtLeast(1f))
            val bitmap = ImageBitmap(small.width.roundToInt(), small.height.roundToInt())
            val canvas = Canvas(bitmap)
            val offscreen = CanvasDrawScope()
            val fullSize = IntSize(size.width.roundToInt(), size.height.roundToInt())
            onDrawBehind {
                val time = (frameTimeMs() % TIME_WRAP_MS) / CYCLE_MS
                val c = animated.map { it.value }
                val base = Brush.linearGradient(c, start = Offset.Zero, end = Offset(small.width, small.height))
                offscreen.draw(this, layoutDirection, canvas, small) { drawBlobs(base, c, time) }
                drawImage(bitmap, dstSize = fullSize, filterQuality = FilterQuality.Low)
            }
        }
    )
}

private fun DrawScope.drawBlobs(base: Brush, c: List<Color>, time: Float) {
    drawRect(base)
    blobs.forEachIndexed { i, (speed, radius, ax, ay) ->
        val a = (time * speed * 2 * PI).toFloat()
        val center = Offset(
            size.width * (blobs[i][4] + ax * (0.5f + 0.5f * cos(a))),
            size.height * (blobs[i][5] + ay * (0.5f + 0.5f * sin(a)))
        )
        val r = size.minDimension * radius * SOFTNESS
        val brush = Brush.radialGradient(listOf(c[i].copy(alpha = BLOB_ALPHA), Color.Transparent), center, r)
        drawRect(brush, topLeft = Offset(center.x - r, center.y - r), size = Size(2 * r, 2 * r))
    }
}
