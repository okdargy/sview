package party.dargy.sview

import com.spotify.android.appremote.api.error.AuthenticationFailedException
import com.spotify.android.appremote.api.error.NotLoggedInException
import com.spotify.android.appremote.api.error.OfflineModeException
import com.spotify.android.appremote.api.error.SpotifyConnectionTerminatedException
import com.spotify.android.appremote.api.error.SpotifyDisconnectedException
import com.spotify.android.appremote.api.error.SpotifyRemoteServiceException
import com.spotify.android.appremote.api.error.UnsupportedFeatureVersionException
import com.spotify.android.appremote.api.error.UserNotAuthorizedException

internal enum class SpotifyConnectionState {
    Connecting,
    Connected,
    Reconnecting,
    Failed
}

private val reconnectDelaysMs = longArrayOf(1_000L, 2_000L, 4_000L, 8_000L, 15_000L, 30_000L)

internal fun reconnectDelayMs(failureCount: Int): Long {
    val index = (failureCount - 1).coerceIn(0, reconnectDelaysMs.lastIndex)
    return reconnectDelaysMs[index]
}

internal fun isTerminalSpotifyError(error: Throwable): Boolean = when (error) {
    is AuthenticationFailedException,
    is NotLoggedInException,
    is UnsupportedFeatureVersionException,
    is UserNotAuthorizedException -> true
    else -> false
}

internal fun isConnectionLoss(error: Throwable): Boolean = when (error) {
    is OfflineModeException,
    is SpotifyConnectionTerminatedException,
    is SpotifyDisconnectedException,
    is SpotifyRemoteServiceException -> true
    else -> false
}

internal fun shouldShowPauseOverlay(
    connectionState: SpotifyConnectionState,
    isPlaying: Boolean
): Boolean = connectionState == SpotifyConnectionState.Connected && !isPlaying

internal class ConnectionAttemptGuard {
    private var generation = 0L

    var isStarted: Boolean = false
        private set

    fun start() {
        isStarted = true
        generation += 1
    }

    fun stop() {
        isStarted = false
        generation += 1
    }

    fun newAttempt(): Long? {
        if (!isStarted) return null
        generation += 1
        return generation
    }

    fun invalidate(token: Long) {
        if (isCurrent(token)) generation += 1
    }

    fun isCurrent(token: Long): Boolean = isStarted && token == generation
}
