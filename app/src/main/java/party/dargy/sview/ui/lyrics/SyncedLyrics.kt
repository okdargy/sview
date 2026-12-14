package party.dargy.sview.ui.lyrics

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

data class LyricLine(val timestampMs: Int, val text: String)

private data class RenderLine(val line: LyricLine, val showNote: Boolean, val selectable: Boolean)

fun parseLrc(raw: String): List<LyricLine> {
    return raw.lineSequence()
        .flatMap { line ->
            var rest = line.trim()
            val stamps = mutableListOf<Int>()
            while (rest.startsWith('[')) {
                val close = rest.indexOf(']')
                if (close < 0) break
                stamps += parseTimestampMs(rest.substring(1, close)) ?: break
                rest = rest.substring(close + 1)
            }
            val text = rest.trim()
            stamps.map { LyricLine(timestampMs = it, text = text) }
        }
        .sortedBy { it.timestampMs }
        .toList()
}

private fun parseTimestampMs(raw: String): Int? {
    val parts = raw.split(":", limit = 2)
    if (parts.size != 2) return null
    val minutes = parts[0].toIntOrNull() ?: return null
    val secondsParts = parts[1].split('.', ':')
    val seconds = secondsParts.getOrNull(0)?.toIntOrNull() ?: return null
    val hundredths = secondsParts.getOrNull(1)?.padEnd(2, '0')?.take(2)?.toIntOrNull() ?: 0
    return minutes * 60_000 + seconds * 1_000 + hundredths * 10
}

@Composable
fun SyncedLyrics(lyrics: List<LyricLine>, positionMs: Long, durationMs: Long, color: Color) {
    val position = positionMs.coerceAtMost(durationMs.coerceAtLeast(0L))
    val renderLines = remember(lyrics) {
        lyrics.mapIndexed { index, line ->
            val gap = lyrics.getOrNull(index + 1)?.let { it.timestampMs - line.timestampMs } ?: 0
            val showNote = line.text.isBlank() && index > 0 && gap > 10_000
            RenderLine(line, showNote, selectable = line.text.isNotBlank() || showNote)
        }
    }

    val listState = rememberLazyListState()
    val lastTimedIndex = renderLines.indexOfLast { position >= it.line.timestampMs }
    val activeIndex = if (lastTimedIndex >= 0 && renderLines[lastTimedIndex].selectable) lastTimedIndex else -1
    LaunchedEffect(activeIndex) {
        if (activeIndex >= 0) listState.animateScrollToItem(activeIndex)
    }

    LazyColumn(
        Modifier.fillMaxSize(),
        listState,
        PaddingValues(top = 24.dp, bottom = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        items(renderLines.size) { index ->
            val renderLine = renderLines[index]
            val isActive = index == activeIndex
            val alpha by animateFloatAsState(
                if (isActive) 1f else if (renderLine.selectable) 0.55f else 0.4f,
                tween(durationMillis = 200),
                label = "lyricAlpha"
            )
            Text(
                text = if (renderLine.showNote) "♪" else renderLine.line.text,
                modifier = Modifier.padding(horizontal = 4.dp, vertical = 6.dp),
                color = color.copy(alpha = alpha),
                fontSize = 22.sp,
                fontWeight = if (isActive) FontWeight.Bold else FontWeight.SemiBold,
                fontStyle = if (renderLine.line.text.isBlank()) FontStyle.Italic else FontStyle.Normal
            )
        }
    }
}
