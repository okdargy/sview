package party.dargy.sview

import kotlin.math.abs
import org.snakeyaml.engine.v2.api.Load
import org.snakeyaml.engine.v2.api.LoadSettings
import party.dargy.sview.ui.lyrics.LyricLine
import party.dargy.sview.ui.lyrics.LyricWord

private const val INSTRUMENTAL_BREAK_MS = 10_000
private const val MIN_MATCHED_LINE_FRACTION = 0.6
private const val MIN_CONSISTENT_LINE_FRACTION = 0.7
private const val ALIGNMENT_TOLERANCE_MS = 500

fun alignTo(lines: List<LyricLine>, references: List<List<LyricLine>>): List<LyricLine>? {
    val offsets = references.mapNotNull { offsetTo(lines, it) }
    val consensus = offsets.maxByOrNull { offset -> offsets.count { abs(it - offset) <= ALIGNMENT_TOLERANCE_MS } }
        ?: return null
    return lines.map { it.shiftedBy(consensus) }
}

private fun offsetTo(lines: List<LyricLine>, reference: List<LyricLine>): Int? {
    val timedReference = reference.filter { it.text.isNotBlank() && it.timestampMs != Int.MAX_VALUE }
    if (timedReference.isEmpty()) return null
    val referenceTimes = timedReference.groupBy({ normalizedText(it.text) }, { it.timestampMs })
        .mapValues { it.value.toMutableList() }
    val deltas = lines.filter { it.text.isNotBlank() }
        .mapNotNull { line -> referenceTimes[normalizedText(line.text)]?.removeFirstOrNull()?.minus(line.timestampMs) }
    if (deltas.isEmpty() || deltas.size < timedReference.size * MIN_MATCHED_LINE_FRACTION) return null
    val offset = deltas.sorted()[deltas.size / 2]
    if (deltas.count { abs(it - offset) <= ALIGNMENT_TOLERANCE_MS } < deltas.size * MIN_CONSISTENT_LINE_FRACTION) return null
    return offset
}

private fun normalizedText(text: String): String = text.lowercase().replace(Regex("[^\\p{L}\\p{N}]+"), "")

private fun LyricLine.shiftedBy(ms: Int): LyricLine = copy(
    timestampMs = timestampMs + ms,
    words = words.map { it.copy(startMs = it.startMs + ms, endMs = it.endMs + ms) },
    endMs = endMs + ms
)

fun parseWordSyncedLyrics(lyricsfile: String): List<LyricLine>? {
    val doc = Load(LoadSettings.builder().build()).loadFromString(lyricsfile) as? Map<*, *> ?: return null
    val lines = (doc["lines"] as? List<*>).orEmpty().filterIsInstance<Map<*, *>>().mapNotNull(::toLyricLine)
        .sortedBy { it.timestampMs }
    if (lines.none { it.words.isNotEmpty() }) return null
    return lines.withInstrumentalBreaks()
}

private fun toLyricLine(line: Map<*, *>): LyricLine? {
    val start = line.ms("start_ms") ?: return null
    val end = line.ms("end_ms") ?: start
    val words = (line["words"] as? List<*>).orEmpty().filterIsInstance<Map<*, *>>()
    val texts = words.map { it["text"]?.toString().orEmpty() }
    val starts = words.map { it.ms("start_ms") ?: start }
    val lyricWords = words.indices.map { i -> LyricWord(texts[i], starts[i], starts.getOrNull(i + 1) ?: maxOf(end, starts[i])) }
    val text = if (lyricWords.isEmpty()) line["text"]?.toString().orEmpty().trim() else texts.joinToString("").trimEnd()
    return LyricLine(start, text, lyricWords, end)
}

internal fun List<LyricLine>.withInstrumentalBreaks(): List<LyricLine> = flatMapIndexed { i, line ->
    val next = getOrNull(i + 1) ?: return@flatMapIndexed listOf(line)
    if (next.timestampMs - line.endMs > INSTRUMENTAL_BREAK_MS) listOf(line, LyricLine(line.endMs, "")) else listOf(line)
}

private fun Map<*, *>.ms(key: String): Int? = (get(key) as? Number)?.toInt()
