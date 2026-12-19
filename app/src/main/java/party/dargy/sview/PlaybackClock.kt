package party.dargy.sview

import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private const val TICK_MS = 120L

internal class PlaybackClock(private val scope: CoroutineScope) {
    var positionMs by mutableLongStateOf(0L)
        private set
    var isPlaying by mutableStateOf(false)
        private set
    var durationMs by mutableLongStateOf(0L)
        private set

    private var anchorMs = 0L
    private var anchorTime = 0L
    private var ticker: Job? = null

    fun set(positionMs: Long, anchorTime: Long, playing: Boolean, durationMs: Long) {
        anchorMs = positionMs
        this.anchorTime = anchorTime
        isPlaying = playing
        this.durationMs = durationMs
        this.positionMs = positionMs
        startTicking()
    }

    fun freeze() {
        anchorMs = livePositionMs()
        anchorTime = SystemClock.elapsedRealtime()
        positionMs = anchorMs
    }

    fun pause() {
        freeze()
        isPlaying = false
    }

    fun stopTicking() {
        ticker?.cancel()
        ticker = null
    }

    fun livePositionMs(): Long {
        val elapsed = if (isPlaying) SystemClock.elapsedRealtime() - anchorTime else 0L
        return (anchorMs + elapsed).coerceAtMost(durationMs)
    }

    private fun startTicking() {
        stopTicking()
        ticker = scope.launch(Dispatchers.Main) {
            while (true) {
                positionMs = livePositionMs()
                delay(TICK_MS - SystemClock.uptimeMillis() % TICK_MS)
            }
        }
    }
}
