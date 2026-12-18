package party.dargy.sview

import android.graphics.Bitmap
import android.os.Bundle
import android.os.SystemClock
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.lifecycleScope
import com.spotify.android.appremote.api.ConnectionParams
import com.spotify.android.appremote.api.Connector
import com.spotify.android.appremote.api.SpotifyAppRemote
import com.spotify.android.appremote.api.error.NotLoggedInException
import com.spotify.android.appremote.api.error.UnsupportedFeatureVersionException
import com.spotify.android.appremote.api.error.UserNotAuthorizedException
import com.spotify.protocol.client.CallResult
import com.spotify.protocol.client.Subscription
import com.spotify.protocol.types.ImageUri
import com.spotify.protocol.types.PlayerState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import party.dargy.sview.ui.lyrics.LyricsScreen
import party.dargy.sview.ui.theme.SviewTheme

private const val SPOTIFY_CLIENT_ID = "d78a9e1cabc148c38ce2176c2914bc7b"
private const val SPOTIFY_REDIRECT_URI = "https://party.dargy.sview/callback"
private const val RECONNECT_NOTICE_DELAY_MS = 2_000L
private const val PC_DURATION_SHORTFALL_MS = 3_000L

private data class TrackInfo(val title: String, val artist: String, val cover: Bitmap?)

class MainActivity : ComponentActivity() {
    private var spotifyAppRemote: SpotifyAppRemote? = null
    private var playerStateSubscription: Subscription<PlayerState>? = null
    private var artworkRequest: CallResult<Bitmap>? = null
    private val connectionGuard = ConnectionAttemptGuard()
    private var isConnecting = false
    private var hasConnectedOnce = false
    private var reconnectFailureCount = 0
    private var reconnectJob: Job? = null
    private var reconnectNoticeJob: Job? = null
    private var remoteGeneration = 0L
    private var connectionState by mutableStateOf(SpotifyConnectionState.Connecting)
    private var connectionMessage: String? by mutableStateOf(null)

    private var trackInfo by mutableStateOf(TrackInfo(title = "Title", artist = "Artist", cover = null))
    private var backgroundColors by mutableStateOf(DefaultBackgroundColors)
    private var foregroundColor by mutableStateOf(DefaultForeground)
    private var artworkSignature: String? = null

    private val clock = PlaybackClock(lifecycleScope)
    private val lyricsLoader = LyricsLoader(lifecycleScope)
    private var pcActive by mutableStateOf(false)
    private var pcPausedReportMs: Long? = null
    private val pcBridge = PcBridge(lifecycleScope, ::applyPcState, onDisconnect = { if (pcActive) onPcLost() })

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        hideSystemBars()
        setContent {
            SviewTheme {
                // Window keep-screen-on holds a bright wake lock: undims on resume, lets the system dim again on pause.
                val view = LocalView.current
                val playing = clock.isPlaying
                SideEffect { view.keepScreenOn = playing }
                val track = trackInfo
                LyricsScreen(
                    title = track.title,
                    artist = track.artist,
                    cover = track.cover,
                    lyrics = lyricsLoader.lyrics,
                    isLoading = lyricsLoader.isLoading,
                    errorMessage = lyricsLoader.error,
                    lyricsCredit = lyricsLoader.credit,
                    positionMs = { clock.positionMs },
                    livePositionMs = clock::livePositionMs,
                    durationMs = clock.durationMs,
                    connectionMessage = if (pcActive) null else connectionMessage,
                    showPauseOverlay = if (pcActive) !clock.isPlaying else shouldShowPauseOverlay(connectionState, clock.isPlaying),
                    backgroundColors = backgroundColors,
                    foregroundColor = foregroundColor
                )
            }
        }
    }

    override fun onStart() {
        super.onStart()
        connectionGuard.start()
        connectionMessage = null
        connectToSpotify(isReconnect = hasConnectedOnce)
        pcBridge.start()
    }

    override fun onStop() {
        connectionGuard.stop()
        cancelReconnect()
        reconnectFailureCount = 0
        isConnecting = false
        pcBridge.stop()
        pcActive = false
        tearDownRemote(continuePlaybackEstimate = false)
        cancelInFlightTrackWork()
        super.onStop()
    }

    private fun connectToSpotify(isReconnect: Boolean) {
        if (isConnecting || !connectionGuard.isStarted) return
        val generation = connectionGuard.newAttempt() ?: return
        isConnecting = true
        connectionState = if (isReconnect) SpotifyConnectionState.Reconnecting else SpotifyConnectionState.Connecting

        val connectionParams = ConnectionParams.Builder(SPOTIFY_CLIENT_ID)
            .setRedirectUri(SPOTIFY_REDIRECT_URI)
            .showAuthView(!hasConnectedOnce && !isReconnect)
            .build()

        SpotifyAppRemote.connect(this, connectionParams, object : Connector.ConnectionListener {
            override fun onConnected(remote: SpotifyAppRemote) {
                if (!connectionGuard.isCurrent(generation)) {
                    runCatching { SpotifyAppRemote.disconnect(remote) }
                    return
                }
                isConnecting = false
                spotifyAppRemote = remote
                remoteGeneration = generation
                refreshPlayerState(remote, generation)
            }

            override fun onFailure(throwable: Throwable) {
                handleConnectionFailure(generation, throwable, "connection")
            }
        })
    }

    private fun refreshPlayerState(remote: SpotifyAppRemote, generation: Long) {
        remote.playerApi.playerState
            .setResultCallback { state ->
                if (!isCurrentRemote(generation, remote)) return@setResultCallback
                reconnectFailureCount = 0
                cancelReconnect()
                connectionMessage = null
                connectionState = SpotifyConnectionState.Connected
                hasConnectedOnce = true
                handlePlayerState(generation, state)
                subscribeToPlayerState(remote, generation)
            }
            .setErrorCallback { handleConnectionFailure(generation, it, "initial player state") }
    }

    private fun subscribeToPlayerState(remote: SpotifyAppRemote, generation: Long) {
        playerStateSubscription?.cancel()
        playerStateSubscription = remote.playerApi.subscribeToPlayerState().apply {
            setEventCallback { if (isCurrentRemote(generation, remote)) handlePlayerState(generation, it) }
            setErrorCallback { handleConnectionFailure(generation, it, "player state subscription") }
        }
    }

    private fun handleConnectionFailure(generation: Long, error: Throwable, source: String) {
        if (!connectionGuard.isCurrent(generation)) return

        connectionGuard.invalidate(generation)
        isConnecting = false
        Log.w("MainActivity", "Spotify $source failed", error)
        tearDownRemote(continuePlaybackEstimate = true)
        if (!pcActive) cancelInFlightTrackWork()

        if (isTerminalSpotifyError(error)) {
            cancelReconnect()
            if (!pcActive) clock.stopTicking()
            connectionState = SpotifyConnectionState.Failed
            connectionMessage = getString(terminalMessage(error))
            return
        }

        scheduleReconnect()
    }

    private fun terminalMessage(error: Throwable): Int = when (error) {
        is NotLoggedInException -> R.string.spotify_not_logged_in
        is UserNotAuthorizedException -> R.string.spotify_not_authorized
        is UnsupportedFeatureVersionException -> R.string.spotify_unsupported
        else -> R.string.spotify_connection_failed
    }

    private fun scheduleReconnect() {
        if (!connectionGuard.isStarted) return

        connectionState = SpotifyConnectionState.Reconnecting
        reconnectFailureCount += 1
        val retryDelay = reconnectDelayMs(reconnectFailureCount)

        if (reconnectNoticeJob == null) {
            reconnectNoticeJob = lifecycleScope.launch(Dispatchers.Main) {
                delay(RECONNECT_NOTICE_DELAY_MS)
                if (isStillReconnecting()) connectionMessage = getString(R.string.spotify_reconnecting)
            }
        }

        reconnectJob?.cancel()
        reconnectJob = lifecycleScope.launch(Dispatchers.Main) {
            delay(retryDelay)
            reconnectJob = null
            if (isStillReconnecting()) connectToSpotify(isReconnect = true)
        }
    }

    private fun isStillReconnecting() =
        connectionGuard.isStarted && connectionState == SpotifyConnectionState.Reconnecting

    private fun cancelReconnect() {
        reconnectJob?.cancel()
        reconnectJob = null
        reconnectNoticeJob?.cancel()
        reconnectNoticeJob = null
    }

    private fun isCurrentRemote(generation: Long, remote: SpotifyAppRemote): Boolean =
        connectionGuard.isCurrent(generation) && spotifyAppRemote === remote

    private fun tearDownRemote(continuePlaybackEstimate: Boolean) {
        clock.freeze()
        if (!continuePlaybackEstimate) clock.stopTicking()
        playerStateSubscription?.cancel()
        playerStateSubscription = null
        if (artworkRequest != null) artworkSignature = null
        cancelArtwork()
        spotifyAppRemote?.let { runCatching { SpotifyAppRemote.disconnect(it) } }
        spotifyAppRemote = null
    }

    private fun cancelArtwork() {
        artworkRequest?.cancel()
        artworkRequest = null
    }

    private fun cancelInFlightTrackWork() {
        cancelArtwork()
        lyricsLoader.cancel()
    }

    private fun handlePlayerState(generation: Long, state: PlayerState) {
        if (!connectionGuard.isCurrent(generation) || pcActive) return
        val track = state.track ?: return
        clock.set(state.playbackPosition, SystemClock.elapsedRealtime(), !state.isPaused, track.duration)

        val title = track.name
        val artist = track.artist?.name
        val imageUri = track.imageUri?.raw
        val newArtworkSignature = listOf(title, artist, imageUri).joinToString("|")
        if (newArtworkSignature != artworkSignature) {
            artworkSignature = newArtworkSignature
            fetchCoverAndUpdate(generation, title, artist, imageUri)
        }
        lyricsLoader.load({ connectionGuard.isCurrent(generation) && !pcActive }, title, artist, track.album?.name, track.duration)
    }

    private fun fetchCoverAndUpdate(generation: Long, title: String?, artist: String?, imageUriRaw: String?) {
        val remote = spotifyAppRemote ?: return
        cancelArtwork()
        if (imageUriRaw == null) {
            showCover(title, artist, null, null)
            return
        }

        val request = remote.imagesApi.getImage(ImageUri(imageUriRaw))
        artworkRequest = request
        request.setResultCallback { bitmap ->
            if (!isCurrentRemote(generation, remote) || pcActive) return@setResultCallback
            artworkRequest = null
            lifecycleScope.launch(Dispatchers.Default) {
                val colors = extractPaletteColors(bitmap)
                withContext(Dispatchers.Main) {
                    if (isCurrentRemote(generation, remote) && !pcActive) showCover(title, artist, bitmap, colors)
                }
            }
        }
        request.setErrorCallback { error ->
            if (!isCurrentRemote(generation, remote)) return@setErrorCallback
            artworkRequest = null
            if (isConnectionLoss(error)) {
                handleConnectionFailure(generation, error, "artwork request")
            } else if (!pcActive) {
                Log.w("MainActivity", "Spotify artwork request failed", error)
                showCover(title, artist, null, null)
            }
        }
    }

    private fun showCover(title: String?, artist: String?, cover: Bitmap?, colors: List<Color>?) {
        val (background, foreground) = colors?.let(::readableColors) ?: (DefaultBackgroundColors to DefaultForeground)
        backgroundColors = background
        foregroundColor = foreground
        trackInfo = TrackInfo(title.orEmpty(), artist.orEmpty(), cover)
    }

    private fun applyPcState(state: PcState, receivedAt: Long, cover: Bitmap?, colors: List<Color>?) {
        if (state.title == null) {
            if (pcActive) onPcLost()
            return
        }
        val sameTrack = pcActive && state.title == trackInfo.title && state.artist.orEmpty() == trackInfo.artist
        if (!pcActive) {
            pcActive = true
            cancelArtwork()
        }
        val durationMs = if (state.durationMs > 0) state.durationMs + PC_DURATION_SHORTFALL_MS else 0L
        // Windows reports a stale position when paused, so keep our own estimate; a changed report while paused is a seek.
        if (sameTrack && !state.playing && (clock.isPlaying || state.positionMs == pcPausedReportMs)) {
            clock.pause()
        } else {
            clock.set(state.positionMs, receivedAt, state.playing, durationMs)
        }
        pcPausedReportMs = if (state.playing) null else state.positionMs
        if (state.hasArt) {
            showCover(state.title, state.artist, cover, colors)
        } else {
            trackInfo = TrackInfo(state.title, state.artist.orEmpty(), trackInfo.cover)
        }
        artworkSignature = null
        lyricsLoader.load({ pcActive }, state.title, state.artist, state.album, durationMs)
    }

    private fun onPcLost() {
        pcActive = false
        clock.pause()
        cancelInFlightTrackWork()
        val remote = spotifyAppRemote ?: return
        val generation = remoteGeneration
        remote.playerApi.playerState.setResultCallback { state ->
            if (isCurrentRemote(generation, remote)) handlePlayerState(generation, state)
        }
    }

    private fun hideSystemBars() = WindowInsetsControllerCompat(window, window.decorView).run {
        hide(WindowInsetsCompat.Type.systemBars())
        systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) hideSystemBars()
    }
}
