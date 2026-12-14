package party.dargy.sview.ui.lyrics

import AnimatedBlobBackground
import android.graphics.Bitmap
import android.os.SystemClock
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
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import party.dargy.sview.R

private const val LAYOUT_ANIMATION_MS = 600
private const val ANIMATION_FRAME_MS = 40L
private val SidePadding = 48.dp
private val ColumnGap = 48.dp

@Composable
fun LyricsScreen(
    title: String,
    artist: String,
    cover: Bitmap?,
    lyrics: List<LyricLine>?,
    isLoading: Boolean,
    errorMessage: String?,
    positionMs: () -> Long,
    livePositionMs: () -> Long,
    durationMs: Long,
    connectionMessage: String?,
    showPauseOverlay: Boolean,
    backgroundColors: List<Color>,
    foregroundColor: Color
) {
    var centered by remember { mutableStateOf(!isLoading && lyrics.isNullOrEmpty()) }
    LaunchedEffect(isLoading, lyrics) {
        if (!isLoading) centered = lyrics.isNullOrEmpty()
    }
    var frameTimeMs by remember { mutableLongStateOf(0L) }
    LaunchedEffect(Unit) {
        while (true) {
            frameTimeMs = SystemClock.uptimeMillis()
            delay(ANIMATION_FRAME_MS)
        }
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        AnimatedBlobBackground(backgroundColors) { frameTimeMs }
        val columnWidth = (maxWidth - SidePadding * 2 - ColumnGap) / 2
        val nowPlayingX by animateDpAsState(
            if (centered) (maxWidth - columnWidth) / 2 else SidePadding,
            tween(LAYOUT_ANIMATION_MS),
            label = "nowPlayingX"
        )
        val lyricsAlpha by animateFloatAsState(if (centered) 0f else 1f, tween(LAYOUT_ANIMATION_MS), label = "lyricsAlpha")

        NowPlaying(
            title, artist, cover, positionMs, durationMs, showPauseOverlay, backgroundColors, foregroundColor,
            Modifier.offset { IntOffset(nowPlayingX.roundToPx(), 0) }.width(columnWidth).fillMaxHeight()
        )

        Box(
            Modifier.offset { IntOffset((SidePadding + columnWidth + ColumnGap * (2 - lyricsAlpha)).roundToPx(), 0) }
                .width(columnWidth)
                .fillMaxHeight()
                .graphicsLayer { alpha = lyricsAlpha }
        ) {
            when {
                isLoading -> CircularProgressIndicator(
                    Modifier.align(Alignment.CenterStart).padding(16.dp),
                    foregroundColor,
                    trackColor = foregroundColor.copy(alpha = 0.22f)
                )
                !lyrics.isNullOrEmpty() -> SyncedLyrics(
                    lyrics, positionMs, livePositionMs, { frameTimeMs }, durationMs, foregroundColor
                )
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
            cover?.let { Image(it.asImageBitmap(), "Cover art", Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
            if (showPauseOverlay) {
                Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.28f)))
                Image(painterResource(R.drawable.pause_24px), "Paused", Modifier.fillMaxWidth(0.32f))
            }
        }

        Column(Modifier.fillMaxWidth(0.8f)) {
            PlaybackProgress(positionMs, durationMs, foregroundColor)
            InfoLine(title.ifBlank { "Unknown title" }, 24.sp, FontWeight.Bold, foregroundColor, Modifier.padding(top = 8.dp, bottom = 2.dp))
            InfoLine(artist.ifBlank { "Unknown artist" }, 20.sp, FontWeight.Normal, foregroundColor.copy(alpha = 0.86f))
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
private fun InfoLine(text: String, size: TextUnit, weight: FontWeight, color: Color, modifier: Modifier = Modifier) {
    Text(
        text,
        modifier.fillMaxWidth(),
        color,
        size,
        fontWeight = weight,
        textAlign = TextAlign.Center,
        overflow = TextOverflow.Clip,
        softWrap = false,
        maxLines = 1
    )
}
