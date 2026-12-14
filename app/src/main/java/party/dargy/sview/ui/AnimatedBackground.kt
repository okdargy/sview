import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import party.dargy.sview.DefaultBackgroundColors

private const val BLOB_ALPHA = 0.55f
private const val SOFTNESS = 1.15f

private val blobs = listOf(
    floatArrayOf(1.00f, 0.55f, 0.65f, 0.55f, 0.05f, 0.05f),
    floatArrayOf(0.78f, 0.45f, 0.60f, 0.60f, 0.15f, 0.10f),
    floatArrayOf(0.62f, 0.50f, 0.70f, 0.50f, 0.00f, 0.20f),
)

@Composable
fun AnimatedBlobBackground(colors: List<Color>) {
    val c = (colors + DefaultBackgroundColors).take(3)
    val time = remember { Animatable(0f) }

    LaunchedEffect(Unit) {
        while (true) {
            if (time.value >= 50f) time.snapTo(time.value - 50f)
            time.animateTo(time.value + 1f, tween(durationMillis = 30_000, easing = LinearEasing))
        }
    }

    Box(
        Modifier.fillMaxSize().drawWithCache {
            val base = Brush.linearGradient(c, start = Offset.Zero, end = Offset(size.width, size.height))
            onDrawBehind {
                drawRect(base)
                blobs.forEachIndexed { i, (speed, radius, ax, ay) ->
                    val a = (time.value * speed * 2 * PI).toFloat()
                    val center = Offset(
                        size.width * (blobs[i][4] + ax * (0.5f + 0.5f * cos(a))),
                        size.height * (blobs[i][5] + ay * (0.5f + 0.5f * sin(a)))
                    )
                    val r = size.minDimension * radius * SOFTNESS
                    val brush = Brush.radialGradient(listOf(c[i].copy(alpha = BLOB_ALPHA), Color.Transparent), center, r)
                    drawCircle(brush, r, center)
                }
            }
        }
    )
}
