package com.example.service

import android.content.Context
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import android.util.Log
import com.example.data.model.LyricLine
import com.example.data.model.ParsedLyrics
import com.example.data.model.PlaybackStateInfo
import com.example.data.model.TrackMetadata
import com.example.data.preferences.LyricsProviderPreference
import com.example.data.preferences.UserPreferencesRepository
import com.example.data.repository.CompositeLyricsRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

class MediaPlaybackManager private constructor(context: Context) {

    private val packageManager = context.applicationContext.packageManager
    private val scope = CoroutineScope(Dispatchers.Main + SupervisorJob())
    private val lyricsRepository = CompositeLyricsRepository.getInstance(context.applicationContext)
    val preferencesRepository = UserPreferencesRepository.getInstance(context.applicationContext)

    private val pipeline = MediaSessionPipelineEngine(
        scope = scope,
        repository = CompositeLyricsPipelineRepository(lyricsRepository),
        offsetStore = PreferencesTrackOffsetStore(preferencesRepository),
        requireHistoryPreferenceBeforeRecording = true
    )

    val playbackState: StateFlow<PlaybackStateInfo> = pipeline.playbackState
    val currentLyrics: StateFlow<ParsedLyrics?> = pipeline.currentLyrics
    val activeLyricLine: StateFlow<String?> = pipeline.activeLyricLine
    val activeLyricObject: StateFlow<LyricLine?> = pipeline.activeLyricObject
    val activeLyricIndex: StateFlow<Int> = pipeline.activeLyricIndex
    val trackOffsetMs: StateFlow<Long> = pipeline.trackOffsetMs
    val isLoadingLyrics: StateFlow<Boolean> = pipeline.isLoadingLyrics

    private val mainHandler = Handler(Looper.getMainLooper())

    var activeController: MediaController? = null
        private set

    private var activeControllerToken: MediaSession.Token? = null
    private var activeCallback: BoundControllerCallback? = null

    var onSessionDestroyedListener: (() -> Unit)? = null

    private var tickerJob: Job? = null

    /**
     * Binds callback delivery strictly to the exact [MediaController] and [MediaSession.Token]
     * that were attached. Any queued Main-Looper message from an evicted controller is dropped
     * so stale metadata or playback states never contaminate the newly selected session.
     */
    private inner class BoundControllerCallback(
        private val boundController: MediaController,
        private val boundToken: MediaSession.Token
    ) : MediaController.Callback() {

        private fun isStillBound(): Boolean =
            activeController === boundController &&
                activeCallback === this &&
                activeControllerToken == boundToken

        override fun onMetadataChanged(metadata: MediaMetadata?) {
            if (!isStillBound()) return
            val pkg = safePackageName(boundController)
            val appName = TrackMetadata.resolveAppName(pkg, packageManager)
            val pbState = safePlaybackState(boundController)
            val snapshot = MediaSessionEligibilityEvaluator.fromMediaMetadata(
                packageName = pkg,
                appName = appName,
                metadata = metadata,
                playbackState = pbState
            )
            pipeline.updateMetadata(boundToken, snapshot, force = false)
            if (pipeline.currentSessionToken == null) {
                detachControllerCallbackOnly()
                onSessionDestroyedListener?.invoke()
            }
        }

        override fun onPlaybackStateChanged(state: PlaybackState?) {
            if (!isStillBound()) return
            updateFromPlaybackState(state)
            if (pipeline.currentSessionToken == null) {
                detachControllerCallbackOnly()
                onSessionDestroyedListener?.invoke()
            } else if (state?.state == PlaybackState.STATE_PAUSED) {
                // Re-evaluate all active sessions when the current session pauses (e.g. audio
                // focus loss while YouTube/Chrome or another music app has started playing).
                onSessionDestroyedListener?.invoke()
            }
        }

        override fun onSessionDestroyed() {
            if (!isStillBound()) return
            handleSessionDestroyed()
        }
    }

    val autoFetchLyrics: Boolean
        get() = pipeline.autoFetchLyrics

    val selectedLyricsProvider: LyricsProviderPreference
        get() = pipeline.selectedLyricsProvider

    init {
        lyricsRepository.setHistorySavingGate { pipeline.isHistorySavingAllowed() }
        startLyricsTicker()
        scope.launch {
            preferencesRepository.userPreferencesFlow.collect { prefs ->
                pipeline.onPreferencesChanged(
                    newAutoFetch = prefs.autoFetchLyrics,
                    newProvider = prefs.lyricsProvider,
                    newProviderOrder = prefs.lyricsProviderOrder,
                    newPlaybackHistoryEnabled = prefs.playbackHistoryEnabled
                )
            }
        }
    }

    fun setLyricsProvider(provider: LyricsProviderPreference) {
        scope.launch {
            preferencesRepository.setLyricsProvider(provider)
        }
    }

    fun setLyricsProviderOrder(order: List<LyricsProviderPreference>) {
        scope.launch {
            preferencesRepository.setLyricsProviderOrder(order)
        }
    }

    fun attachMediaController(controller: MediaController?) {
        if (controller == null) {
            detachActiveController()
            return
        }

        val token = try {
            controller.sessionToken
        } catch (_: Exception) {
            null
        }
        if (token == null) {
            detachActiveController()
            return
        }

        val snapshot = MediaSessionEligibilityEvaluator.fromMediaController(controller, packageManager)
        val evaluation = MediaSessionEligibilityEvaluator.evaluate(snapshot)
        if (!evaluation.isEligible) {
            detachActiveController()
            return
        }

        val isSameSession = activeControllerToken == token && activeCallback != null
        if (isSameSession) {
            pipeline.attachSession(token, snapshot)
            if (pipeline.currentSessionToken == null) {
                detachControllerCallbackOnly()
            }
            return
        }

        detachControllerCallbackOnly()
        val callback = BoundControllerCallback(controller, token)
        activeController = controller
        activeControllerToken = token
        activeCallback = callback

        try {
            controller.registerCallback(callback, mainHandler)
        } catch (e: Exception) {
            Log.w("MediaPlaybackManager", "Error registering controller callback: ${e.message}")
        }

        val attached = pipeline.attachSession(token, snapshot)
        if (!attached) {
            detachControllerCallbackOnly()
        }
    }

    fun handleNoActiveSessions() {
        detachActiveController()
    }

    private fun handleSessionDestroyed() {
        detachActiveController()
        onSessionDestroyedListener?.invoke()
    }

    private fun handleSessionUnavailable() {
        detachActiveController()
        onSessionDestroyedListener?.invoke()
    }

    private fun detachControllerCallbackOnly() {
        val oldController = activeController
        val oldCallback = activeCallback
        activeController = null
        activeControllerToken = null
        activeCallback = null
        if (oldController != null && oldCallback != null) {
            try {
                oldController.unregisterCallback(oldCallback)
            } catch (_: Exception) {}
        }
    }

    private fun detachActiveController() {
        detachControllerCallbackOnly()
        pipeline.invalidateActiveSession(clearTrack = true)
    }

    fun updateFromPlaybackState(state: PlaybackState?) {
        val controller = activeController ?: return
        val speed = if (state == null) {
            1.0f
        } else if (state.state == PlaybackState.STATE_BUFFERING || state.state == PlaybackState.STATE_CONNECTING) {
            0.0f
        } else {
            state.playbackSpeed
        }
        pipeline.updatePlaybackState(
            token = controller.sessionToken,
            rawState = state?.state,
            positionMs = state?.position ?: -1L,
            speed = speed
        )
        if (pipeline.currentSessionToken == null) {
            detachControllerCallbackOnly()
        }
    }

    private fun startLyricsTicker() {
        tickerJob?.cancel()
        tickerJob = scope.launch {
            var consecutiveInvalidTicks = 0
            while (isActive) {
                val controller = activeController
                if (controller != null) {
                    try {
                        val realState = controller.playbackState
                        if (realState != null) {
                            consecutiveInvalidTicks = 0
                            val realPlaying = realState.state == PlaybackState.STATE_PLAYING
                            val stateValue = playbackState.value
                            val isStoppedOrError = realState.state == PlaybackState.STATE_STOPPED ||
                                realState.state == PlaybackState.STATE_NONE ||
                                realState.state == PlaybackState.STATE_ERROR
                            if (realPlaying != stateValue.isPlaying ||
                                (isStoppedOrError && stateValue.hasActiveSession)
                            ) {
                                updateFromPlaybackState(realState)
                                if (pipeline.currentSessionToken == null) {
                                    onSessionDestroyedListener?.invoke()
                                }
                            }
                        } else if (playbackState.value.hasActiveSession) {
                            consecutiveInvalidTicks++
                            if (consecutiveInvalidTicks >= MAX_CONSECUTIVE_INVALID_TICKS) {
                                consecutiveInvalidTicks = 0
                                handleSessionUnavailable()
                            }
                        }
                    } catch (e: Exception) {
                        if (e is android.os.DeadObjectException || e is android.os.RemoteException) {
                            consecutiveInvalidTicks = 0
                            handleSessionUnavailable()
                        } else if (playbackState.value.hasActiveSession) {
                            consecutiveInvalidTicks++
                            if (consecutiveInvalidTicks >= MAX_CONSECUTIVE_INVALID_TICKS) {
                                consecutiveInvalidTicks = 0
                                handleSessionUnavailable()
                            }
                        }
                    }
                } else {
                    consecutiveInvalidTicks = 0
                }

                pipeline.tickActiveLyrics()

                if (!playbackState.value.isPlaying) {
                    delay(300)
                } else {
                    delay(50)
                }
            }
        }
    }

    fun adjustTrackOffset(deltaMs: Long) {
        pipeline.adjustTrackOffset(deltaMs)
    }

    fun setExplicitOffset(offsetMs: Long) {
        pipeline.setExplicitOffset(offsetMs)
    }

    suspend fun saveImportedLyrics(
        track: TrackMetadata,
        content: String,
        source: String = "Local Import"
    ): ParsedLyrics = pipeline.saveImportedLyrics(track, content, source)

    fun setManualLyrics(lyrics: ParsedLyrics) {
        pipeline.setManualLyrics(lyrics)
    }

    private fun isControllerControllable(controller: MediaController?): Boolean {
        if (controller == null) return false
        return try {
            controller.playbackState != null || controller.metadata != null
        } catch (_: Exception) {
            false
        }
    }

    fun togglePlayPause() {
        val controller = activeController
        if (controller == null || !isControllerControllable(controller)) {
            handleSessionUnavailable()
            return
        }
        val expectedToken = controller.sessionToken
        val expectedGeneration = pipeline.sessionGeneration
        try {
            val controls = controller.transportControls ?: run {
                handleSessionUnavailable()
                return
            }
            val state = controller.playbackState
            val isPlaying = state?.state == PlaybackState.STATE_PLAYING || playbackState.value.isPlaying
            val actions = state?.actions ?: 0L

            if (isPlaying) {
                if (actions == 0L || (actions and PlaybackState.ACTION_PAUSE) != 0L || (actions and PlaybackState.ACTION_PLAY_PAUSE) != 0L) {
                    controls.pause()
                } else if ((actions and PlaybackState.ACTION_STOP) != 0L) {
                    controls.stop()
                } else {
                    controls.pause()
                }
            } else {
                controls.play()
            }

            scope.launch {
                delay(80)
                refreshIfSameGeneration(expectedToken, expectedGeneration, refreshMetadata = false)
                delay(180)
                refreshIfSameGeneration(expectedToken, expectedGeneration, refreshMetadata = false)
            }
        } catch (e: Exception) {
            Log.w("MediaPlaybackManager", "Error in togglePlayPause: ${e.message}")
            handleSessionUnavailable()
        }
    }

    fun playPause() = togglePlayPause()

    fun next() {
        val controller = activeController
        if (controller == null || !isControllerControllable(controller)) {
            handleSessionUnavailable()
            return
        }
        val expectedToken = controller.sessionToken
        val expectedGeneration = pipeline.sessionGeneration
        try {
            val controls = controller.transportControls ?: run {
                handleSessionUnavailable()
                return
            }
            controls.skipToNext()
            scope.launch {
                delay(100)
                refreshIfSameGeneration(expectedToken, expectedGeneration, refreshMetadata = true)
            }
        } catch (e: Exception) {
            Log.w("MediaPlaybackManager", "Error in next: ${e.message}")
            handleSessionUnavailable()
        }
    }

    fun previous() {
        val controller = activeController
        if (controller == null || !isControllerControllable(controller)) {
            handleSessionUnavailable()
            return
        }
        val expectedToken = controller.sessionToken
        val expectedGeneration = pipeline.sessionGeneration
        try {
            val controls = controller.transportControls ?: run {
                handleSessionUnavailable()
                return
            }
            controls.skipToPrevious()
            scope.launch {
                delay(100)
                refreshIfSameGeneration(expectedToken, expectedGeneration, refreshMetadata = true)
            }
        } catch (e: Exception) {
            Log.w("MediaPlaybackManager", "Error in previous: ${e.message}")
            handleSessionUnavailable()
        }
    }

    fun seekTo(positionMs: Long) {
        val controller = activeController
        if (controller == null || !isControllerControllable(controller)) {
            handleSessionUnavailable()
            return
        }
        val expectedToken = controller.sessionToken
        val expectedGeneration = pipeline.sessionGeneration
        try {
            val controls = controller.transportControls ?: run {
                handleSessionUnavailable()
                return
            }
            controls.seekTo(positionMs)
            pipeline.updateSeekPreviewPosition(positionMs)
            scope.launch {
                delay(80)
                refreshIfSameGeneration(expectedToken, expectedGeneration, refreshMetadata = false)
            }
        } catch (e: Exception) {
            Log.w("MediaPlaybackManager", "Error in seekTo: ${e.message}")
            handleSessionUnavailable()
        }
    }

    private fun refreshIfSameGeneration(
        expectedToken: Any?,
        expectedGeneration: Long,
        refreshMetadata: Boolean
    ) {
        val controller = activeController ?: return
        if (controller.sessionToken != expectedToken) return
        if (pipeline.currentSessionToken != expectedToken) return
        if (pipeline.sessionGeneration != expectedGeneration) return

        if (refreshMetadata) {
            val snapshot = MediaSessionEligibilityEvaluator.fromMediaController(controller, packageManager)
            pipeline.updateMetadata(expectedToken, snapshot, force = false)
            if (pipeline.currentSessionToken == null) {
                detachControllerCallbackOnly()
                onSessionDestroyedListener?.invoke()
                return
            }
        }
        safePlaybackState(controller)?.let { updateFromPlaybackState(it) }
    }

    fun resyncLyrics(forceRefresh: Boolean = false) {
        val controller = activeController ?: return
        val snapshot = try {
            MediaSessionEligibilityEvaluator.fromMediaController(controller, packageManager)
        } catch (e: Exception) {
            Log.w("MediaPlaybackManager", "Error querying playback state in resync: ${e.message}")
            handleSessionUnavailable()
            return
        }
        pipeline.resyncLyrics(forceRefresh = forceRefresh, latestSnapshot = snapshot)
        if (pipeline.currentSessionToken == null) {
            detachControllerCallbackOnly()
            onSessionDestroyedListener?.invoke()
        }
    }

    fun reAnchorTimelineToCurrentPosition(targetLineIndex: Int? = null) {
        val controller = activeController ?: return
        val snapshot = try {
            MediaSessionEligibilityEvaluator.fromMediaController(controller, packageManager)
        } catch (e: Exception) {
            Log.w("MediaPlaybackManager", "Error querying playback state in reAnchor: ${e.message}")
            handleSessionUnavailable()
            return
        }
        pipeline.reAnchorTimelineToCurrentPosition(
            targetLineIndex = targetLineIndex,
            latestSnapshot = snapshot
        )
    }

    private fun safePackageName(controller: MediaController): String = try {
        controller.packageName ?: ""
    } catch (_: Exception) {
        ""
    }

    private fun safePlaybackState(controller: MediaController): PlaybackState? = try {
        controller.playbackState
    } catch (_: Exception) {
        null
    }

    companion object {
        private const val MAX_CONSECUTIVE_INVALID_TICKS = 2

        @Volatile
        private var INSTANCE: MediaPlaybackManager? = null

        fun getInstance(context: Context): MediaPlaybackManager {
            return INSTANCE ?: synchronized(this) {
                val instance = MediaPlaybackManager(context.applicationContext)
                INSTANCE = instance
                instance
            }
        }
    }
}
