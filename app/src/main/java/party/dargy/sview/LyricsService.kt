package party.dargy.sview

import android.os.SystemClock
import android.util.Log
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import kotlin.math.abs
import org.json.JSONArray
import org.json.JSONObject
import party.dargy.sview.ui.lyrics.LyricLine
import party.dargy.sview.ui.lyrics.parseLrc

internal const val SAME_RECORDING_MAX_DURATION_DIFF_SEC = 3.0
private const val NO_WORD_SYNC_PENALTY_SEC = 5.0
private const val MAX_WORD_SYNC_CANDIDATES = 3
private const val USER_AGENT = "sview/1.0 (+https://github.com/okdargy/sview)"

data class FetchedLyrics(val lines: List<LyricLine>, val credit: String? = null)

// Detached so a winning source can return without waiting for slower ones; blocking HTTP can't be cancelled anyway.
private val sourceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

// Each HTTPS request costs seconds on the Echo, so all sources run at once and the first non-empty one by priority wins.
suspend fun fetchLyrics(trackName: String, artistName: String, albumName: String, durationSeconds: Int): FetchedLyrics {
    val ttmlSources = listOf(
        "lrc.red" to sourceScope.async { timed("lrc.red") { fetchLyricsFromLrcRed(trackName, artistName, durationSeconds) } },
        "Unison" to sourceScope.async { timed("Unison") { fetchLyricsFromUnison(trackName, artistName, durationSeconds) } }
    )
    val lrclib = sourceScope.async { timed("LRCLIB") { fetchLyricsFromLrclib(trackName, artistName, albumName, durationSeconds) } }
    for ((name, source) in ttmlSources) {
        val lines = runCatching { source.await() }.onFailure { if (it !is CancellationException) Log.w("LyricsService", "$name request failed", it) }.getOrNull()
        if (!lines.isNullOrEmpty()) return FetchedLyrics(lines, name)
    }
    return FetchedLyrics(lrclib.await())
}

private inline fun <T : List<*>?> timed(source: String, fetch: () -> T): T {
    val started = SystemClock.elapsedRealtime()
    return fetch().also { Log.i("LyricsService", "$source: ${it?.size ?: 0} lines in ${SystemClock.elapsedRealtime() - started} ms") }
}

private fun fetchLyricsFromLrclib(trackName: String, artistName: String, albumName: String, durationSeconds: Int): List<LyricLine> {
    val title = "track_name=${trackName.urlEncode()}"
    val track = "$title&artist_name=${artistName.urlEncode()}"
    val exact = lrclibGet("get", "$track&album_name=${albumName.urlEncode()}&duration=$durationSeconds")?.let(::JSONObject)
    if (exact != null) {
        val exactLines = exact.toLyricLines()
        if (exactLines.any { it.words.isNotEmpty() }) return exactLines
        val results = searchResults(lrclibGet("search", track))
        val sameLengthEntries = results.filter {
            it.optLong("id") != exact.optLong("id") && it.containsTitle(trackName) && it.isSameLength(durationSeconds) &&
                it.text("syncedLyrics").isNotBlank()
        }
        val references = listOf(exactLines) + sameLengthEntries.map { parseLrc(it.text("syncedLyrics")) }
        return wordSyncedEquivalent(results, trackName, durationSeconds, references) ?: exactLines
    }
    val record = bestSearchMatch(searchResults(lrclibGet("search", track)), trackName, durationSeconds)
        ?: bestSearchMatch(searchResults(lrclibGet("search", title)), trackName, durationSeconds) {
            it.isSameTitleAndLength(trackName, durationSeconds) && it.sharesArtistWith(artistName)
        }
        ?: return emptyList()
    return record.toLyricLines()
}

private fun wordSyncedEquivalent(
    results: List<JSONObject>,
    trackName: String,
    durationSeconds: Int,
    references: List<List<LyricLine>>
): List<LyricLine>? = results
    .filter { it.hasWordSync() && it.hasTitle(trackName) }
    .sortedBy { it.searchScore(trackName, durationSeconds) }
    .take(MAX_WORD_SYNC_CANDIDATES)
    .firstNotNullOfOrNull { candidate ->
        val lines = runCatching { parseWordSyncedLyrics(candidate.text("lyricsfile")) }.getOrNull()
        lines?.let { alignTo(it, references) ?: it.takeIf { candidate.isSameTitleAndLength(trackName, durationSeconds) } }
    }

private fun searchResults(body: String?): List<JSONObject> {
    val results = JSONArray(body ?: return emptyList())
    return (0 until results.length()).map { results.getJSONObject(it) }
}

private fun JSONObject.hasWordSync(): Boolean = optBoolean("hasWordSync")

private fun JSONObject.hasTitle(trackName: String): Boolean =
    text("trackName").trim().equals(trackName.trim(), ignoreCase = true)

private fun JSONObject.containsTitle(trackName: String): Boolean =
    lettersAndDigits(text("trackName")).contains(lettersAndDigits(trackName))

internal fun lettersAndDigits(text: String): String = text.lowercase().replace(Regex("[^\\p{L}\\p{N}]+"), "")

private fun JSONObject.isSameLength(durationSeconds: Int): Boolean =
    abs(optDouble("duration", 0.0) - durationSeconds) <= SAME_RECORDING_MAX_DURATION_DIFF_SEC

private fun JSONObject.isSameTitleAndLength(trackName: String, durationSeconds: Int): Boolean =
    hasTitle(trackName) && isSameLength(durationSeconds)

private fun JSONObject.sharesArtistWith(artistName: String): Boolean =
    artistWords(text("artistName")).any { it in artistWords(artistName) }

private val ignoredArtistWords = setOf("the", "and", "feat", "ft", "featuring", "with", "x")

internal fun artistWords(artist: String): Set<String> =
    artist.lowercase().split(Regex("[^\\p{L}\\p{N}]+")).filter { it.length > 1 && it !in ignoredArtistWords }.toSet()

private fun JSONObject.searchScore(wantedTitle: String, wantedSec: Int): Double {
    val titlePenalty = if (hasTitle(wantedTitle)) 0.0 else 100_000.0
    val syncedPenalty = if (text("syncedLyrics").isBlank()) 10_000.0 else 0.0
    val wordSyncPenalty = if (hasWordSync()) 0.0 else NO_WORD_SYNC_PENALTY_SEC
    return titlePenalty + syncedPenalty + wordSyncPenalty + abs(optDouble("duration", 0.0) - wantedSec)
}

private fun bestSearchMatch(
    results: List<JSONObject>,
    trackName: String,
    durationSeconds: Int,
    accept: (JSONObject) -> Boolean = { true }
): JSONObject? = results.filter(accept).minByOrNull { it.searchScore(trackName, durationSeconds) }

private fun JSONObject.toLyricLines(): List<LyricLine> {
    if (hasWordSync()) {
        runCatching { parseWordSyncedLyrics(text("lyricsfile")) }.getOrNull()?.let { return it }
    }
    val synced = text("syncedLyrics")
    if (synced.isNotBlank()) return parseLrc(synced)
    return text("plainLyrics").lines().filter { it.isNotBlank() }.map { LyricLine(timestampMs = Int.MAX_VALUE, text = it) }
}

private fun lrclibGet(path: String, query: String): String? = httpGet("https://lrclib.net/api/$path?$query")

internal fun httpGet(url: String): String? {
    val connection = URL(url).openConnection() as HttpURLConnection
    try {
        connection.connectTimeout = 12_000
        connection.readTimeout = 12_000
        connection.setRequestProperty("User-Agent", USER_AGENT)
        val code = connection.responseCode
        if (code !in 200..299) {
            connection.errorStream?.close()
            if (code == HttpURLConnection.HTTP_NOT_FOUND) return null
            throw IllegalStateException("We couldn't find lyrics to this song... ($code)")
        }
        return connection.inputStream.bufferedReader().use { it.readText() }
    } finally {
        connection.disconnect()
    }
}

private fun JSONObject.text(key: String): String = if (isNull(key)) "" else optString(key)

internal fun String.urlEncode(): String = URLEncoder.encode(this, StandardCharsets.UTF_8.toString())
