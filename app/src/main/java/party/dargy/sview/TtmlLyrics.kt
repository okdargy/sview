package party.dargy.sview

import android.util.Xml
import java.io.StringReader
import kotlin.math.abs
import kotlin.math.roundToInt
import org.json.JSONObject
import org.xmlpull.v1.XmlPullParser
import party.dargy.sview.ui.lyrics.LyricLine
import party.dargy.sview.ui.lyrics.LyricWord

private const val TTML_METADATA_NS = "http://www.w3.org/ns/ttml#metadata"

fun fetchLyricsFromLrcRed(trackName: String, artistName: String, durationSeconds: Int): List<LyricLine>? {
    val body = httpGet("https://lrc.red/search.json?q=${"$trackName $artistName".urlEncode()}") ?: return null
    val hits = JSONObject(body).optJSONArray("hits") ?: return null
    val hit = (0 until hits.length()).map { hits.getJSONObject(it) }
        .filter { it.matches(trackName, artistName, durationSeconds) }
        .minByOrNull { abs(it.optDouble("duration") - durationSeconds) }
        ?: return null
    val ttml = httpGet("https://lrc.red/s/${hit.getString("isrc").urlEncode()}.ttml") ?: return null
    return parseTtml(ttml, expectedSeconds = null)
}

fun fetchLyricsFromUnison(trackName: String, artistName: String, durationSeconds: Int): List<LyricLine>? {
    val body = httpGet("https://unison.boidu.dev/lyrics?song=${trackName.urlEncode()}&artist=${artistName.urlEncode()}&format=ttml")
        ?: return null
    val data = JSONObject(body).optJSONObject("data")?.takeIf { !it.optBoolean("hidden") } ?: return null
    return parseTtml(data.optString("lyrics"), durationSeconds)
}

private fun JSONObject.matches(trackName: String, artistName: String, durationSeconds: Int): Boolean {
    val title = lettersAndDigits(optString("title"))
    val wanted = lettersAndDigits(trackName)
    return (title.contains(wanted) || wanted.contains(title)) &&
        abs(optDouble("duration") - durationSeconds) <= SAME_RECORDING_MAX_DURATION_DIFF_SEC &&
        artistWords(optString("artist")).any { it in artistWords(artistName) }
}

// lrc.red's body dur is unreliable on line-timed entries, so callers that already matched on length pass null.
fun parseTtml(ttml: String, expectedSeconds: Int?): List<LyricLine>? {
    if (ttml.isBlank()) return null
    val parser = Xml.newPullParser().apply {
        setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, true)
        setInput(StringReader(ttml))
    }
    val lines = mutableListOf<LyricLine>()
    var firstAgent: String? = null
    var paragraph: Paragraph? = null
    var word: LyricWord? = null
    var backgroundDepth = 0
    var depth = 0

    while (parser.next() != XmlPullParser.END_DOCUMENT) {
        when (parser.eventType) {
            XmlPullParser.START_TAG -> {
                depth++
                when (parser.name) {
                    "body" -> {
                        val duration = parser.timeAttribute("dur")
                        if (duration != null && expectedSeconds != null && abs(duration / 1000.0 - expectedSeconds) > SAME_RECORDING_MAX_DURATION_DIFF_SEC) return null
                    }
                    "p" -> {
                        val agent = parser.getAttributeValue(TTML_METADATA_NS, "agent")
                        if (firstAgent == null) firstAgent = agent
                        paragraph = Paragraph(
                            parser.timeAttribute("begin") ?: 0,
                            parser.timeAttribute("end"),
                            secondVoice = agent != null && agent != firstAgent
                        )
                    }
                    "span" -> {
                        if (parser.getAttributeValue(TTML_METADATA_NS, "role") == "x-bg") {
                            backgroundDepth = depth
                        } else {
                            val start = parser.timeAttribute("begin")
                            if (start != null) word = LyricWord("", start, parser.timeAttribute("end") ?: start)
                        }
                    }
                }
            }
            XmlPullParser.TEXT -> paragraph?.let { p ->
                val words = if (backgroundDepth > 0) p.background else p.main
                val current = word
                when {
                    current != null -> word = current.copy(text = current.text + parser.text)
                    words.isNotEmpty() -> words[words.lastIndex] = words.last().let { it.copy(text = it.text + parser.text) }
                    backgroundDepth == 0 -> p.plainText.append(parser.text)
                    else -> {}
                }
            }
            XmlPullParser.END_TAG -> {
                when {
                    parser.name == "span" && depth == backgroundDepth -> backgroundDepth = 0
                    parser.name == "span" -> word?.let { (if (backgroundDepth > 0) paragraph?.background else paragraph?.main)?.add(it) }
                        .also { word = null }
                    parser.name == "p" -> paragraph?.let { lines += it.toLines() }.also { paragraph = null }
                }
                depth--
            }
        }
    }
    if (lines.none { it.timestampMs > 0 }) return null
    return lines.sortedBy { it.timestampMs }.withInstrumentalBreaks()
}

private class Paragraph(val begin: Int, val end: Int?, val secondVoice: Boolean) {
    val main = mutableListOf<LyricWord>()
    val background = mutableListOf<LyricWord>()
    val plainText = StringBuilder()

    fun toLines(): List<LyricLine> {
        val mainText = if (main.isEmpty()) plainText.toString().trim() else main.joinToString("") { it.text }.trim()
        val mainLine = LyricLine(begin, mainText, main.trimmed(), end ?: main.lastOrNull()?.endMs ?: begin, secondVoice = secondVoice)
        val backgroundLine = background.takeIf { it.isNotEmpty() }?.let { words ->
            LyricLine(words.first().startMs, words.joinToString("") { it.text }.trim(), words.trimmed(), words.last().endMs, background = true, secondVoice = secondVoice)
        }
        return listOfNotNull(mainLine.takeIf { it.text.isNotBlank() }, backgroundLine)
    }

    private fun List<LyricWord>.trimmed(): List<LyricWord> =
        mapIndexed { i, w -> if (i == 0) w.copy(text = w.text.trimStart()) else w }
}

private fun XmlPullParser.timeAttribute(name: String): Int? = getAttributeValue(null, name)?.let(::parseTtmlTime)

internal fun parseTtmlTime(value: String): Int? {
    val parts = value.trim().removeSuffix("s").split(':')
    val seconds = parts.fold(0.0) { total, part -> total * 60 + (part.toDoubleOrNull() ?: return null) }
    return (seconds * 1000).roundToInt()
}
