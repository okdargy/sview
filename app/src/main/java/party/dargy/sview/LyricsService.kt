package party.dargy.sview

import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import kotlin.math.abs
import org.json.JSONArray
import org.json.JSONObject
import party.dargy.sview.ui.lyrics.LyricLine
import party.dargy.sview.ui.lyrics.parseLrc

private const val TITLE_ONLY_MAX_DURATION_DIFF_SEC = 3.0

fun fetchLyricsFromLrclib(trackName: String, artistName: String, albumName: String, durationSeconds: Int): List<LyricLine> {
    val title = "track_name=${trackName.urlEncode()}"
    val track = "$title&artist_name=${artistName.urlEncode()}"
    val record = lrclibGet("get", "$track&album_name=${albumName.urlEncode()}&duration=$durationSeconds")?.let(::JSONObject)
        ?: bestSearchMatch(lrclibGet("search", track), trackName, durationSeconds)
        ?: bestSearchMatch(lrclibGet("search", title), trackName, durationSeconds)
            ?.takeIf { it.isSameRecording(trackName, durationSeconds) }
        ?: return emptyList()
    return record.toLyricLines()
}

private fun JSONObject.isSameRecording(trackName: String, durationSeconds: Int): Boolean =
    text("trackName").trim().equals(trackName.trim(), ignoreCase = true) &&
        abs(optDouble("duration", 0.0) - durationSeconds) <= TITLE_ONLY_MAX_DURATION_DIFF_SEC

internal fun searchScore(wantedTitle: String, title: String, hasSynced: Boolean, durationSec: Double, wantedSec: Int): Double {
    val titlePenalty = if (title.trim().equals(wantedTitle.trim(), ignoreCase = true)) 0.0 else 100_000.0
    val syncedPenalty = if (hasSynced) 0.0 else 10_000.0
    return titlePenalty + syncedPenalty + abs(durationSec - wantedSec)
}

private fun bestSearchMatch(body: String?, trackName: String, durationSeconds: Int): JSONObject? {
    val results = JSONArray(body ?: return null)
    return (0 until results.length()).map { results.getJSONObject(it) }.minByOrNull {
        searchScore(trackName, it.text("trackName"), it.text("syncedLyrics").isNotBlank(), it.optDouble("duration", 0.0), durationSeconds)
    }
}

private fun JSONObject.toLyricLines(): List<LyricLine> {
    val synced = text("syncedLyrics")
    if (synced.isNotBlank()) return parseLrc(synced)
    return text("plainLyrics").lines().filter { it.isNotBlank() }.map { LyricLine(timestampMs = Int.MAX_VALUE, text = it) }
}

private fun lrclibGet(path: String, query: String): String? {
    val connection = URL("https://lrclib.net/api/$path?$query").openConnection() as HttpURLConnection
    try {
        connection.connectTimeout = 12_000
        connection.readTimeout = 12_000
        connection.setRequestProperty("User-Agent", "sview-demo/0.1")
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

private fun String.urlEncode(): String = URLEncoder.encode(this, StandardCharsets.UTF_8.toString())
