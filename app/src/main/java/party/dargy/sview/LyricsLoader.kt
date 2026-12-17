package party.dargy.sview

import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import party.dargy.sview.ui.lyrics.LyricLine

internal class LyricsLoader(private val scope: CoroutineScope) {
    var lyrics: List<LyricLine>? by mutableStateOf(null)
        private set
    var isLoading by mutableStateOf(false)
        private set
    var error: String? by mutableStateOf(null)
        private set
    var credit: String? by mutableStateOf(null)
        private set

    private var shownSignature: String? = null
    private var fetchSignature: String? = null
    private var job: Job? = null
    private val cache = object : LinkedHashMap<String, FetchedLyrics>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, FetchedLyrics>) = size > 50
    }

    fun load(isCurrent: () -> Boolean, title: String?, artist: String?, album: String?, durationMs: Long) {
        val safeTitle = title?.takeIf { it.isNotBlank() } ?: return
        val durationSec = ((durationMs + 500) / 1000).toInt().coerceAtLeast(1)
        val signature = listOf(safeTitle, artist.orEmpty(), album.orEmpty(), durationSec).joinToString("|")

        if (signature == shownSignature) return
        if (job?.isActive == true && signature == fetchSignature) return

        job?.cancel()
        job = null
        error = null
        cache[signature]?.let { cached ->
            show(signature, cached)
            return
        }
        
        isLoading = true
        shownSignature = null
        fetchSignature = signature

        job = scope.launch(Dispatchers.IO) {
            val result = runCatching { fetchLyrics(safeTitle, artist.orEmpty(), album.orEmpty(), durationSec) }
            withContext(Dispatchers.Main) {
                if (!isCurrent() || fetchSignature != signature) return@withContext
                result.onSuccess { fetched ->
                    cache[signature] = fetched
                    show(signature, fetched)
                }.onFailure { e ->
                    Log.w("LyricsLoader", "Lyrics request failed", e)
                    show(signature, FetchedLyrics(emptyList()))
                    error = e.message
                }
                job = null
            }
        }
    }

    fun cancel() {
        if (job?.isActive != true) return
        job?.cancel()
        job = null
        fetchSignature = null
        isLoading = false
    }

    private fun show(signature: String, fetched: FetchedLyrics) {
        lyrics = fetched.lines.takeIf { it.isNotEmpty() }
        credit = fetched.credit
        isLoading = false
        shownSignature = signature
        fetchSignature = null
    }
}
