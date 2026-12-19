package party.dargy.sview.ui.lyrics

import AnimatedBlobBackground
import android.graphics.Bitmap
import android.os.SystemClock
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import party.dargy.sview.R

private const val LAYOUT_ANIMATION_MS = 600
private const val TRACK_TRANSITION_MS = 500
private val LOADING = Any()
private const val ANIMATION_FRAME_MS = 40L
private const val PAUSE_OVERLAY_MS = 250
private const val BACKGROUND_EASE_MS = 1_000
private const val PAUSED_LYRICS_ALPHA = 0.4f
private val SidePadding = 48.dp
private val ColumnGap = 48.dp
private val MarqueeGap = 48.dp
private val MarqueeFade = 24.dp
private const val MARQUEE_PAUSE_MS = 2000L
private const val MARQUEE_DP_PER_SECOND = 30f

@Composable
fun LyricsScreen(
    title: String,
    artist: String,
    cover: Bitmap?,
    lyrics: List<LyricLine>?,
    isLoading: Boolean,
    errorMessage: String?,
    lyricsCredit: String?,
    positionMs: () -> Long,
    livePositionMs: () -> Long,
    durationMs: Long,
    connectionMessage: String?,
    showPauseOverlay: Boolean,
    backgroundColors: List<Color>,
    foregroundColor: Color
) {
    val foreground by animateColorAsState(foregroundColor, tween(TRACK_TRANSITION_MS), label = "foreground")
    var centered by remember { mutableStateOf(!isLoading && lyrics.isNullOrEmpty()) }
    LaunchedEffect(isLoading, lyrics) {
        if (!isLoading) centered = lyrics.isNullOrEmpty()
    }
    var frameTimeMs by remember { mutableLongStateOf(0L) }
    // Background has its own clock that eases to a stop while paused and resumes where it left off.
    val backgroundSpeed by animateFloatAsState(if (showPauseOverlay) 0f else 1f, tween(BACKGROUND_EASE_MS), label = "backgroundSpeed")
    var backgroundTimeMs by remember { mutableLongStateOf(SystemClock.uptimeMillis()) }
    LaunchedEffect(Unit) {
        var last = SystemClock.uptimeMillis()
        while (true) {
            val now = SystemClock.uptimeMillis()
            frameTimeMs = now
            backgroundTimeMs += ((now - last) * backgroundSpeed).toLong()
            last = now
            delay(ANIMATION_FRAME_MS - SystemClock.uptimeMillis() % ANIMATION_FRAME_MS)
        }
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        AnimatedBlobBackground(backgroundColors) { backgroundTimeMs }
        val columnWidth = (maxWidth - SidePadding * 2 - ColumnGap) / 2
        val nowPlayingX by animateDpAsState(
            if (centered) (maxWidth - columnWidth) / 2 else SidePadding,
            tween(LAYOUT_ANIMATION_MS),
            label = "nowPlayingX"
        )
        val infoWidth = animateDpAsState(
            if (centered) maxWidth - SidePadding * 2 else columnWidth * 0.8f,
            tween(LAYOUT_ANIMATION_MS),
            label = "infoWidth"
        )
        val lyricsAlpha by animateFloatAsState(if (centered) 0f else 1f, tween(LAYOUT_ANIMATION_MS), label = "lyricsAlpha")
        val lyricsDim by animateFloatAsState(if (showPauseOverlay) PAUSED_LYRICS_ALPHA else 1f, tween(PAUSE_OVERLAY_MS), label = "lyricsDim")

        NowPlaying(
            title, artist, cover, positionMs, durationMs, showPauseOverlay, backgroundColors, foreground, { infoWidth.value }, { frameTimeMs },
            Modifier.offset { IntOffset(nowPlayingX.roundToPx(), 0) }.width(columnWidth).fillMaxHeight()
        )

        Box(
            Modifier.offset { IntOffset((SidePadding + columnWidth + ColumnGap * (2 - lyricsAlpha)).roundToPx(), 0) }
                .width(columnWidth)
                .fillMaxHeight()
                .graphicsLayer { alpha = lyricsAlpha * lyricsDim }
        ) {
            val content: Any? = if (isLoading) LOADING else lyrics?.takeIf { it.isNotEmpty() }
            Crossfade(content, animationSpec = tween(TRACK_TRANSITION_MS), label = "lyricsContent") { shown ->
                Box(Modifier.fillMaxSize()) {
                    when (shown) {
                        LOADING -> CircularProgressIndicator(
                            Modifier.align(Alignment.CenterStart).padding(16.dp),
                            foreground,
                            trackColor = foreground.copy(alpha = 0.22f)
                        )
                        is List<*> -> @Suppress("UNCHECKED_CAST") SyncedLyrics(
                            shown as List<LyricLine>, lyricsCredit, positionMs, livePositionMs, { frameTimeMs }, durationMs, foreground
                        )
                    }
                }
            }
        }

        (connectionMessage ?: errorMessage)?.let { Notice(it, Modifier.align(Alignment.BottomEnd)) }
    }
}

@Composable
private fun NowPlaying(
    title: String,
    artist: String,
    cover: Bitmap?,
    positionMs: () -> Long,
    durationMs: Long,
    showPauseOverlay: Boolean,
    backgroundColors: List<Color>,
    foregroundColor: Color,
    infoWidth: () -> Dp,
    frameTimeMs: () -> Long,
    modifier: Modifier
) {
    Column(modifier, verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        val coverShape = RoundedCornerShape(16.dp)
        val shadowColor = backgroundColors.firstOrNull() ?: Color.Black
        Box(
            Modifier.fillMaxWidth(0.8f).aspectRatio(1f).weight(1f, false)
                .shadow(14.dp, coverShape, ambientColor = shadowColor.copy(alpha = 0.45f), spotColor = shadowColor.copy(alpha = 0.6f))
                .clip(coverShape)
                .background(Color.LightGray),
            contentAlignment = Alignment.Center
        ) {
            Crossfade(cover, animationSpec = tween(TRACK_TRANSITION_MS), label = "cover") { shown ->
                shown?.let { Image(it.asImageBitmap(), "Cover art", Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
            }
            val pause by animateFloatAsState(if (showPauseOverlay) 1f else 0f, tween(PAUSE_OVERLAY_MS), label = "pauseOverlay")
            if (pause > 0f) {
                Box(Modifier.fillMaxSize().graphicsLayer { alpha = pause }.background(Color.Black.copy(alpha = 0.28f)))
                Image(
                    painterResource(R.drawable.pause_24px), "Paused",
                    Modifier.fillMaxWidth(0.32f).graphicsLayer {
                        alpha = pause
                        scaleX = 0.6f + 0.4f * pause
                        scaleY = scaleX
                    }
                )
            }
        }

        // Width is read in the layout phase so the animation skips recomposition; may overhang the cover column.
        val info = Modifier.layout { measurable, constraints ->
            val line = measurable.measure(Constraints(maxWidth = infoWidth().roundToPx()))
            layout(constraints.maxWidth, line.height) { line.place((constraints.maxWidth - line.width) / 2, 0) }
        }
        Column(Modifier.fillMaxWidth(0.8f)) {
            PlaybackProgress(positionMs, durationMs, foregroundColor)
            Crossfade(title to artist, animationSpec = tween(TRACK_TRANSITION_MS), label = "trackInfo") { (shownTitle, shownArtist) ->
                Column {
                    InfoLine(shownTitle.ifBlank { "Unknown title" }, 24.sp, FontWeight.Bold, foregroundColor, frameTimeMs, info.padding(top = 8.dp, bottom = 2.dp))
                    InfoLine(shownArtist.ifBlank { "Unknown artist" }, 20.sp, FontWeight.Normal, foregroundColor.copy(alpha = 0.86f), frameTimeMs, info)
                }
            }
        }
    }
}

@Composable
private fun PlaybackProgress(positionMs: () -> Long, durationMs: Long, color: Color) {
    LinearProgressIndicator(
        progress = (positionMs().toFloat() / durationMs.coerceAtLeast(1L)).coerceIn(0f, 1f),
        modifier = Modifier.fillMaxWidth().padding(start = 12.dp, top = 12.dp, end = 12.dp),
        color = color,
        trackColor = color.copy(alpha = 0.24f),
        strokeCap = StrokeCap.Round
    )
}

@Composable
private fun Notice(text: String, modifier: Modifier) {
    Text(
        text,
        modifier.padding(16.dp).clip(RoundedCornerShape(12.dp))
            .background(Color.Black.copy(alpha = 0.42f)).padding(horizontal = 14.dp, vertical = 10.dp),
        Color.White,
        14.sp
    )
}

@Composable
private fun InfoLine(text: String, size: TextUnit, weight: FontWeight, color: Color, frameTimeMs: () -> Long, modifier: Modifier) {
    val startMs = remember(text) { SystemClock.uptimeMillis() }
    Text(
        text,
        modifier.marquee { frameTimeMs() - startMs },
        color,
        size,
        fontWeight = weight,
        softWrap = false,
        maxLines = 1
    )
}

// Driven by the shared 25 fps clock; basicMarquee redraws at 60 fps and doubled CPU on the Echo.
private fun Modifier.marquee(elapsedMs: () -> Long): Modifier {
    var visibleWidth = 0
    val layerPaint = Paint()
    return clipToBounds()
        .layout { measurable, constraints ->
            val text = measurable.measure(constraints.copy(maxWidth = Constraints.Infinity))
            visibleWidth = text.width.coerceAtMost(constraints.maxWidth)
            layout(visibleWidth, text.height) { text.place(0, 0) }
        }
        .drawWithContent {
            if (size.width <= visibleWidth) return@drawWithContent drawContent()
            val period = size.width + MarqueeGap.toPx()
            val pxPerMs = MARQUEE_DP_PER_SECOND.dp.toPx() / 1000f
            val cycleMs = (period / pxPerMs).toLong() + MARQUEE_PAUSE_MS
            val x = ((elapsedMs() % cycleMs) - MARQUEE_PAUSE_MS).coerceAtLeast(0L) * pxPerMs
            
            val fade = MarqueeFade.toPx()
            val right = visibleWidth.toFloat()
            drawIntoCanvas { it.saveLayer(Rect(0f, 0f, right, size.height), layerPaint) }

            translate(-x) { this@drawWithContent.drawContent() }
            translate(period - x) { this@drawWithContent.drawContent() }

            val leftStrength = minOf(x, period - x, fade) / fade
            if (leftStrength > 0f) {
                drawRect(
                    Brush.horizontalGradient(listOf(Color.Black.copy(alpha = leftStrength), Color.Transparent), 0f, fade),
                    size = Size(fade, size.height),
                    blendMode = BlendMode.DstOut
                )
            }
            drawRect(
                Brush.horizontalGradient(listOf(Color.Transparent, Color.Black), right - fade, right),
                Offset(right - fade, 0f),
                Size(fade, size.height),
                blendMode = BlendMode.DstOut
            )
            drawIntoCanvas { it.restore() }
        }
}
