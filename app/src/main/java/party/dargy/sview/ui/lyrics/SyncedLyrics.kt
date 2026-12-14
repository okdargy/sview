package party.dargy.sview.ui.lyrics

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.structuralEqualityPolicy
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private const val SWEEP_DIM_ALPHA = 0.5f
private const val LINE_SYNCED_LEAD_MS = 1_000L
private const val WORD_SYNCED_LEAD_MS = 300L

data class LyricWord(val text: String, val startMs: Int, val endMs: Int)

data class LyricLine(
    val timestampMs: Int,
    val text: String,
    val words: List<LyricWord> = emptyList(),
    val endMs: Int = timestampMs
)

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
fun SyncedLyrics(
    lyrics: List<LyricLine>,
    positionMs: () -> Long,
    livePositionMs: () -> Long,
    frameTimeMs: () -> Long,
    durationMs: Long,
    color: Color
) {
    val renderLines = remember(lyrics) {
        lyrics.mapIndexed { index, line ->
            val gap = lyrics.getOrNull(index + 1)?.let { it.timestampMs - line.timestampMs } ?: 0
            val showNote = line.text.isBlank() && index > 0 && gap > 10_000
            RenderLine(line, showNote, selectable = line.text.isNotBlank() || showNote)
        }
    }

    val listState = rememberLazyListState()
    val currentPositionMs by rememberUpdatedState(positionMs)
    val activeIndices by remember(renderLines, durationMs) {
        derivedStateOf(structuralEqualityPolicy()) { activeLineIndices(renderLines, currentPositionMs(), durationMs) }
    }
    val scrollTarget = activeIndices.firstOrNull()
    LaunchedEffect(scrollTarget) {
        if (scrollTarget != null) listState.animateScrollToItem(scrollTarget)
    }

    LazyColumn(
        Modifier.fillMaxSize(),
        listState,
        PaddingValues(top = 24.dp, bottom = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        items(renderLines.size) { index ->
            val renderLine = renderLines[index]
            val isActive = index in activeIndices
            val alpha by animateFloatAsState(
                if (isActive) 1f else if (renderLine.selectable) 0.55f else 0.4f,
                tween(durationMillis = 200),
                label = "lyricAlpha"
            )
            val modifier = Modifier.padding(horizontal = 4.dp, vertical = 6.dp)
            if (isActive && renderLine.line.words.isNotEmpty()) {
                SweepText(renderLine.line, livePositionMs, frameTimeMs, color, modifier)
            } else {
                Text(
                    text = if (renderLine.showNote) "♪" else renderLine.line.text,
                    modifier = modifier,
                    color = color.copy(alpha = alpha),
                    fontSize = 22.sp,
                    fontWeight = FontWeight.Bold,
                    fontStyle = if (renderLine.line.text.isBlank()) FontStyle.Italic else FontStyle.Normal
                )
            }
        }
    }
}

private fun activeLineIndices(lines: List<RenderLine>, positionMs: Long, durationMs: Long): List<Int> {
    val lead = if (lines.any { it.line.words.isNotEmpty() }) WORD_SYNCED_LEAD_MS else LINE_SYNCED_LEAD_MS
    val leadPosition = (positionMs + lead).coerceAtMost(durationMs.coerceAtLeast(0L))
    val lastStarted = lines.indexOfLast { leadPosition >= it.line.timestampMs }.takeIf { it >= 0 && lines[it].selectable }
    val stillSung = lines.indices.filter {
        val line = lines[it].line
        line.words.isNotEmpty() && line.timestampMs <= leadPosition && positionMs < line.endMs
    }
    return (stillSung + listOfNotNull(lastStarted)).distinct().sorted()
}

@Composable
private fun SweepText(
    line: LyricLine,
    livePositionMs: () -> Long,
    frameTimeMs: () -> Long,
    color: Color,
    modifier: Modifier
) {
    var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
    Box(modifier) {
        Text(
            line.text,
            color = color.copy(alpha = SWEEP_DIM_ALPHA),
            fontSize = 22.sp,
            fontWeight = FontWeight.Bold,
            onTextLayout = { layout = it }
        )
        Text(
            line.text,
            Modifier.drawWithContent {
                val textLayout = layout ?: return@drawWithContent
                if (frameTimeMs() < 0) return@drawWithContent
                clipPath(sungArea(textLayout, sweepOffset(line, livePositionMs()))) {
                    this@drawWithContent.drawContent()
                }
            },
            color = color,
            fontSize = 22.sp,
            fontWeight = FontWeight.Bold
        )
    }
}

internal fun sweepOffset(line: LyricLine, positionMs: Long): Float {
    var charStart = 0
    for (word in line.words) {
        if (positionMs < word.startMs) return charStart.toFloat()
        if (positionMs < word.endMs) {
            val progress = (positionMs - word.startMs).toFloat() / (word.endMs - word.startMs)
            return charStart + word.text.trimEnd().length * progress
        }
        charStart += word.text.length
    }
    return line.text.length.toFloat()
}

private fun sungArea(layout: TextLayoutResult, offset: Float): Path {
    val width = layout.size.width.toFloat()
    val charIndex = offset.toInt()
    if (charIndex >= layout.layoutInput.text.length) {
        return Path().apply { addRect(Rect(0f, 0f, width, layout.size.height.toFloat())) }
    }
    val box = layout.getBoundingBox(charIndex)
    val lineIndex = layout.getLineForOffset(charIndex)
    val top = layout.getLineTop(lineIndex)
    val sweepX = box.left + (offset - charIndex) * box.width
    return Path().apply {
        addRect(Rect(0f, 0f, width, top))
        addRect(Rect(0f, top, sweepX, layout.getLineBottom(lineIndex)))
    }
}
