package party.dargy.sview

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.SystemClock
import android.util.Log
import androidx.compose.ui.graphics.Color
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.net.InetSocketAddress
import java.net.Socket
import java.util.Base64
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal const val PC_BRIDGE_PORT = 8975
private const val RETRY_MS = 2_000L
private const val READ_TIMEOUT_MS = 15_000

internal class PcBridge(
    private val scope: CoroutineScope,
    private val onUpdate: (state: PcState, receivedAt: Long, cover: Bitmap?, colors: List<Color>?) -> Unit,
    private val onDisconnect: () -> Unit
) {
    private var job: Job? = null
    @Volatile private var socket: Socket? = null

    fun start() {
        if (job?.isActive == true) return
        job = scope.launch(Dispatchers.IO) {
            while (isActive) {
                try {
                    Socket().use { s ->
                        socket = s
                        s.connect(InetSocketAddress("127.0.0.1", PC_BRIDGE_PORT), READ_TIMEOUT_MS)
                        s.soTimeout = READ_TIMEOUT_MS
                        val reader = s.getInputStream().bufferedReader()
                        while (isActive) {
                            val line = reader.readLine() ?: break
                            val receivedAt = SystemClock.elapsedRealtime()
                            val state = runCatching { parsePcState(line) }
                                .onFailure { Log.w("PcBridge", "Bad PC bridge line", it) }
                                .getOrNull() ?: continue
                            val cover = state.art?.let { BitmapFactory.decodeByteArray(it, 0, it.size) }
                            val colors = cover?.let { extractPaletteColors(it) }
                            withContext(Dispatchers.Main) {
                                if (isActive) onUpdate(state, receivedAt, cover, colors)
                            }
                        }
                    }
                } catch (e: Exception) {
                    if (!isActive) break
                    Log.d("PcBridge", "PC bridge unavailable: ${e.message}")
                } finally {
                    socket = null
                }
                withContext(Dispatchers.Main) { onDisconnect() }
                delay(RETRY_MS)
            }
        }
    }

    fun stop() {
        job?.cancel()
        job = null
        runCatching { socket?.close() }
    }
}

internal class PcState(
    val title: String?,
    val artist: String?,
    val album: String?,
    val durationMs: Long,
    val positionMs: Long,
    val playing: Boolean,
    val hasArt: Boolean,
    val art: ByteArray?
)

internal fun parsePcState(line: String): PcState {
    val json = JsonParser.parseString(line).asJsonObject
    return PcState(
        title = json.str("title"),
        artist = json.str("artist"),
        album = json.str("album"),
        durationMs = json.long("durationMs"),
        positionMs = json.long("positionMs"),
        playing = json.get("playing")?.takeUnless { it.isJsonNull }?.asBoolean ?: false,
        hasArt = json.has("art"),
        art = json.str("art")?.let { Base64.getDecoder().decode(it) }
    )
}

private fun JsonObject.str(key: String): String? =
    get(key)?.takeUnless { it.isJsonNull }?.asString?.takeIf { it.isNotEmpty() }

private fun JsonObject.long(key: String): Long =
    get(key)?.takeUnless { it.isJsonNull }?.asLong?.coerceAtLeast(0L) ?: 0L
