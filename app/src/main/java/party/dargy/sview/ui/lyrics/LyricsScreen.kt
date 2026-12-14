package party.dargy.sview.ui.lyrics

import AnimatedBlobBackground
import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import party.dargy.sview.R

private const val LYRICS_LEAD_MS = 1000L

@Composable
fun LyricsScreen(
    title: String,
    artist: String,
    cover: Bitmap?,
    lyrics: List<LyricLine>?,
    isLoading: Boolean,
    errorMessage: String?,
    positionMs: Long,
    durationMs: Long,
    connectionMessage: String?,
    showPauseOverlay: Boolean,
    backgroundColors: List<Color>,
    foregroundColor: Color
) {
    Box(Modifier.fillMaxSize()) {
        AnimatedBlobBackground(backgroundColors)
        Row(Modifier.fillMaxSize().padding(horizontal = 48.dp), horizontalArrangement = Arrangement.spacedBy(48.dp)) {
            Column(
                Modifier.weight(1f).fillMaxHeight(),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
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
                    LinearProgressIndicator(
                        progress = (positionMs.toFloat() / durationMs.coerceAtLeast(1L)).coerceIn(0f, 1f),
                        modifier = Modifier.fillMaxWidth().padding(start = 12.dp, top = 12.dp, end = 12.dp),
                        color = foregroundColor,
                        trackColor = foregroundColor.copy(alpha = 0.24f),
                        strokeCap = StrokeCap.Round
                    )
                    InfoLine(title.ifBlank { "Unknown title" }, 24.sp, FontWeight.Bold, foregroundColor, Modifier.padding(top = 8.dp, bottom = 2.dp))
                    InfoLine(artist.ifBlank { "Unknown artist" }, 20.sp, FontWeight.Normal, foregroundColor.copy(alpha = 0.86f))
                }
            }

            Box(Modifier.weight(1f).fillMaxHeight()) {
                val status = Modifier.align(Alignment.CenterStart).padding(16.dp)
                when {
                    isLoading -> CircularProgressIndicator(status, foregroundColor, trackColor = foregroundColor.copy(alpha = 0.22f))
                    !lyrics.isNullOrEmpty() -> SyncedLyrics(lyrics, positionMs + LYRICS_LEAD_MS, durationMs, foregroundColor)
                    else -> Text(errorMessage ?: "No lyrics found", status, foregroundColor)
                }
                connectionMessage?.let {
                    Text(
                        it,
                        Modifier.align(Alignment.BottomStart).padding(16.dp).clip(RoundedCornerShape(12.dp))
                            .background(Color.Black.copy(alpha = 0.42f)).padding(horizontal = 14.dp, vertical = 10.dp),
                        Color.White,
                        14.sp
                    )
                }
            }
        }
    }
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
