package com.example.service

import android.app.*
import android.content.Context
import android.content.Intent
import android.graphics.PixelFormat
import android.graphics.RectF
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import android.view.Gravity
import android.view.WindowManager
import androidx.core.app.NotificationCompat
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.ui.graphics.toArgb
import android.animation.ValueAnimator
import android.content.res.Configuration
import android.hardware.display.DisplayManager
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.animation.DecelerateInterpolator
import com.example.MainActivity
import com.example.R
import com.example.data.preferences.ThemePreset
import android.graphics.Bitmap
import com.example.ui.components.MinimalOverlayView
import com.example.ui.components.LiveHudBackdropWindow
import com.example.data.preferences.HudBlurSettings
import com.example.ui.components.loadArtworkBitmapSafely
import com.example.ui.theme.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine

class OverlayService : Service() {

    private val serviceScope = CoroutineScope(Dispatchers.Main + SupervisorJob())
    private var windowManager: WindowManager? = null
    private var overlayView: MinimalOverlayView? = null
    private var layoutParams: WindowManager.LayoutParams? = null
    private var liveBackdropWindow: LiveHudBackdropWindow? = null
    private var crossWindowBlurEnabled = false
    private var blurAvailabilityListenerRegistered = false
    private val lastBackdropRect = RectF()
    private val backdropScreenRect = RectF()
    private val backdropTransform = android.graphics.Matrix()
    private var hasLastBackdropRect = false
    private var lastBackdropRadiusPx = 0f
    private var lastBackdropColor = android.graphics.Color.TRANSPARENT
    private var lastBackdropAlpha = 0
    private val blurAvailabilityListener = java.util.function.Consumer<Boolean> { enabled ->
        crossWindowBlurEnabled = enabled
        applyLiveBackdropState()
    }

    private lateinit var playbackManager: MediaPlaybackManager
    private lateinit var customFontRepository: com.example.data.fonts.CustomFontRepository

    private var displayManager: DisplayManager? = null
    private lateinit var displayGeometryFlow: MutableStateFlow<HudDisplayGeometry>

    private var currentX = 0
    private var currentY = 180
    private var isDragMode = false
    private var isClickThroughMode = false
    private var isInteractionLocked = false
    private var hasAppliedInitialPrefs = false
    private var isInitializingLandscapeProfile = false
    private var currentPrefs = com.example.data.preferences.UserPreferences()
    private var dynamicAccentResult: DynamicAccentResult? = null
    private var dynamicAccentExtractionJob: Job? = null
    private sealed interface AccentExtractionState {
        data object NotAttempted : AccentExtractionState
        data class InProgress(val signature: String) : AccentExtractionState
        data class Succeeded(val signature: String, val result: DynamicAccentResult) : AccentExtractionState
        data class NoUsableAccent(val signature: String) : AccentExtractionState
        data class TransientFailure(val signature: String) : AccentExtractionState
    }

    private var accentExtractionState: AccentExtractionState = AccentExtractionState.NotAttempted
    private var lastCheckedArtworkSignature: String? = null
    private var lastEmbeddedBitmapRef: Bitmap? = null
    private var lastEmbeddedArtIdentity: String? = null

    private val displayListener = object : DisplayManager.DisplayListener {
        override fun onDisplayAdded(displayId: Int) = Unit
        override fun onDisplayRemoved(displayId: Int) = Unit
        override fun onDisplayChanged(displayId: Int) {
            refreshDisplayGeometry()
            liveBackdropWindow?.refreshScreenCoordinateOffset()
            liveBackdropWindow?.refreshBlurSurface()
        }
    }

    private val screenReceiver = object : android.content.BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                Intent.ACTION_SCREEN_OFF -> {
                    overlayView?.setScreenOn(false)
                    liveBackdropWindow?.clearBackdrop()
                }
                Intent.ACTION_SCREEN_ON -> {
                    overlayView?.setScreenOn(true)
                    overlayView?.invalidate()
                    liveBackdropWindow?.refreshBlurSurface()
                    applyLiveBackdropState()
                }
            }
        }
    }

    private fun readCurrentDisplayGeometry(
        insets: android.view.WindowInsets? = overlayView?.rootWindowInsets
    ): HudDisplayGeometry {
        return HudDisplayMetricsProvider.getOverlayDisplayGeometry(
            context = this,
            windowManager = windowManager,
            rootWindowInsets = insets
        )
    }

    private fun refreshDisplayGeometry(insets: android.view.WindowInsets? = overlayView?.rootWindowInsets) {
        if (!::displayGeometryFlow.isInitialized) return
        val newGeometry = readCurrentDisplayGeometry(insets)
        val prevGeometry = displayGeometryFlow.value
        if (prevGeometry != newGeometry) {
            if (prevGeometry.orientation != newGeometry.orientation ||
                prevGeometry.windowWidthPx != newGeometry.windowWidthPx ||
                prevGeometry.windowHeightPx != newGeometry.windowHeightPx
            ) {
                overlayView?.cancelActiveDrag()
            }
            displayGeometryFlow.value = newGeometry
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        val expectedOrientation = when (newConfig.orientation) {
            Configuration.ORIENTATION_LANDSCAPE -> HudOrientation.LANDSCAPE
            Configuration.ORIENTATION_PORTRAIT -> HudOrientation.PORTRAIT
            else -> null
        }
        if (expectedOrientation != null && ::displayGeometryFlow.isInitialized &&
            displayGeometryFlow.value.orientation != expectedOrientation
        ) {
            overlayView?.cancelActiveDrag()
        }
        refreshDisplayGeometry()
        liveBackdropWindow?.refreshScreenCoordinateOffset()
    }

    override fun onCreate() {
        super.onCreate()
        playbackManager = MediaPlaybackManager.getInstance(this)
        customFontRepository = com.example.data.fonts.CustomFontRepository.getInstance(this)
        windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        displayManager = getSystemService(Context.DISPLAY_SERVICE) as? DisplayManager
        displayGeometryFlow = MutableStateFlow(readCurrentDisplayGeometry(null))

        createNotificationChannel()
        startForeground(NOTIFICATION_ID, buildNotification("LyricBar Overlay Active"))
        activeInstance = this

        val screenFilter = android.content.IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
        }
        registerReceiver(screenReceiver, screenFilter)
        displayManager?.registerDisplayListener(displayListener, Handler(Looper.getMainLooper()))

        if (Settings.canDrawOverlays(this)) {
            setupOverlayWindow()
            observeState()
        } else {
            stopSelf()
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        liveBackdropWindow?.refreshBlurSurface()
        when (intent?.action) {
            ACTION_TOGGLE_DRAG_MODE -> {
                if (isClickThroughMode || isInteractionLocked) {
                    updateOverlayFlags()
                    updateNotification()
                    return START_STICKY
                }
                isDragMode = !isDragMode
                serviceScope.launch {
                    playbackManager.preferencesRepository.setDragRepositionMode(isDragMode)
                }
                updateOverlayFlags()
                updateNotification()
                updateOverlayVisibility(playbackManager.playbackState.value, true)
            }
            ACTION_STOP_OVERLAY -> {
                overlayView?.cancelActiveDrag()
                serviceScope.launch {
                    playbackManager.preferencesRepository.setOverlayEnabled(false)
                }
                stopSelf()
            }
        }
        return START_STICKY
    }

    private fun setupOverlayWindow() {
        val wm = windowManager ?: return
        val initialGeometry = displayGeometryFlow.value
        val placeholderBounds = HudPositioningEngine.defaultPlaceholderForGeometry(initialGeometry)
        currentX = placeholderBounds.x
        currentY = placeholderBounds.y

        // Start non-touchable while hidden until persisted preferences apply
        val flags = computeOverlayWindowFlags(clickThroughEnabled = true)

        val params = WindowManager.LayoutParams(
            placeholderBounds.widthPx,
            placeholderBounds.heightPx,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            flags,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = currentX
            y = currentY
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                resolveOverlayCutoutMode(Build.VERSION.SDK_INT)?.let { mode ->
                    layoutInDisplayCutoutMode = mode
                }
            }
        }
        layoutParams = params

        val view = MinimalOverlayView(
            context = this,
            windowManager = wm,
            layoutParams = params,
            onBoundsChanged = { dragOrientation, newX, newY, newW, newH ->
                currentX = newX
                currentY = newY
                serviceScope.launch {
                    playbackManager.preferencesRepository.setOverlayBounds(
                        x = newX,
                        y = newY,
                        widthPx = newW,
                        heightPx = newH,
                        orientation = dragOrientation
                    )
                }
            },
            onResyncRequested = {
                playbackManager.resyncLyrics(forceRefresh = false)
            },
            onTripleTapRequested = {
                openMainActivityFromOverlay()
            },
            onBackdropGeometryChanged = { rect, cornerRadiusPx, color, alpha ->
                hasLastBackdropRect = rect != null && !rect.isEmpty
                if (rect != null && !rect.isEmpty) lastBackdropRect.set(rect) else lastBackdropRect.setEmpty()
                lastBackdropRadiusPx = cornerRadiusPx
                lastBackdropColor = color
                lastBackdropAlpha = alpha
                applyLiveBackdropState()
            }
        ).apply {
            activeOrientation = initialGeometry.orientation
            displayGeometry = initialGeometry
            setOnApplyWindowInsetsListener { _, insets ->
                refreshDisplayGeometry(insets)
                insets
            }
            addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
                override fun onViewAttachedToWindow(v: View) {
                    v.requestApplyInsets()
                    refreshDisplayGeometry(v.rootWindowInsets)
                }

                override fun onViewDetachedFromWindow(v: View) = Unit
            })
        }
        overlayView = view

        // Keep initial window hidden until persisted portrait/landscape preferences are applied
        view.visibility = View.GONE
        view.alpha = 0.0f
        view.scaleX = 0.97f
        view.scaleY = 0.97f
        lastTargetVisible = null

        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                // Add the backdrop window first so the existing touchable HUD is always above it.
                try {
                    val backdropWindow = LiveHudBackdropWindow(
                        this,
                        resolveOverlayCutoutMode(Build.VERSION.SDK_INT)
                    )
                    backdropWindow.showUnderHud()
                    liveBackdropWindow = backdropWindow
                } catch (blurWindowError: Exception) {
                    android.util.Log.w("OverlayService", "Native HUD blur window unavailable; using tinted backdrop", blurWindowError)
                }
            }
            wm.addView(view, params)
        } catch (e: Exception) {
            android.util.Log.e("OverlayService", "Failed to add overlay view: ${e.message}")
            try { liveBackdropWindow?.dismiss() } catch (_: Exception) { }
            liveBackdropWindow = null
        }
    }

    private var visibilityAnimator: ValueAnimator? = null
    private var lastTargetVisible: Boolean? = null
    private var isFadingIn = false
    private var isFadingOut = false

    private fun cancelVisibilityAnimation() {
        visibilityAnimator?.cancel()
        visibilityAnimator = null
        isFadingIn = false
        isFadingOut = false
    }

    private fun updateOverlayVisibility(playbackState: com.example.data.model.PlaybackStateInfo, overlayEnabled: Boolean) {
        val view = overlayView ?: return
        if (!overlayEnabled) {
            cancelVisibilityAnimation()
            view.cancelActiveDrag()
            view.visibility = android.view.View.GONE
            view.alpha = 0f
            liveBackdropWindow?.setBackdropWindowAlpha(0f)
            liveBackdropWindow?.clearBackdrop()
            view.scaleX = 0.97f
            view.scaleY = 0.97f
            view.stopLoop()
            lastTargetVisible = false
            return
        }

        val effectiveDragMode = resolveEffectiveDragMode(
            dragModeRequested = isDragMode,
            clickThroughEnabled = isClickThroughMode
        )
        val shouldShow = effectiveDragMode || (playbackState.isPlaying && playbackState.hasActiveSession && playbackState.track != null)

        if (shouldShow) {
            if (lastTargetVisible == true && view.visibility == android.view.View.VISIBLE && !isFadingOut && view.alpha >= 1f) {
                return
            }
            lastTargetVisible = true

            // Cancel any exit animation safely
            if (isFadingOut) {
                visibilityAnimator?.cancel()
                isFadingOut = false
            } else if (isFadingIn) {
                return // already fading in
            }

            val startAlpha = if (view.visibility == android.view.View.VISIBLE) view.alpha.coerceIn(0f, 1f) else 0f
            val startScale = if (view.visibility == android.view.View.VISIBLE) view.scaleX.coerceIn(0.97f, 1.0f) else 0.97f

            view.visibility = android.view.View.VISIBLE
            val pivotW = if (view.width > 0) view.width else (layoutParams?.width ?: 0)
            val pivotH = if (view.height > 0) view.height else (layoutParams?.height ?: 0)
            view.pivotX = pivotW / 2f
            view.pivotY = pivotH / 2f
            view.alpha = startAlpha
            view.scaleX = startScale
            view.scaleY = startScale
            liveBackdropWindow?.setBackdropWindowAlpha(startAlpha)

            val remaining = (1f - startAlpha).coerceIn(0f, 1f)
            val animDuration = kotlin.math.round(FADE_IN_DURATION_MS.toDouble() * remaining.toDouble()).toLong().coerceIn(30L, FADE_IN_DURATION_MS)

            isFadingIn = true
            val anim = ValueAnimator.ofFloat(0f, 1f).apply {
                duration = animDuration
                interpolator = DecelerateInterpolator(1.5f)
                addUpdateListener { va ->
                    val frac = va.animatedFraction
                    val currentA = startAlpha + (1.0f - startAlpha) * frac
                    val currentS = startScale + (1.0f - startScale) * frac
                    view.alpha = currentA
                    liveBackdropWindow?.setBackdropWindowAlpha(currentA)
                    view.scaleX = currentS
                    view.scaleY = currentS
                }
                addListener(object : android.animation.AnimatorListenerAdapter() {
                    override fun onAnimationEnd(animation: android.animation.Animator) {
                        if (isFadingIn) {
                            view.alpha = 1.0f
                            liveBackdropWindow?.setBackdropWindowAlpha(1f)
                            view.scaleX = 1.0f
                            view.scaleY = 1.0f
                            isFadingIn = false
                        }
                    }
                    override fun onAnimationCancel(animation: android.animation.Animator) {
                        isFadingIn = false
                    }
                })
            }
            visibilityAnimator = anim
            anim.start()
        } else {
            if (lastTargetVisible == false && view.visibility == android.view.View.GONE && !isFadingIn) {
                view.stopLoop()
                return
            }
            lastTargetVisible = false

            // Ensure lyric scrolling, active drag, and playback-dependent animations stop immediately when playback is inactive
            view.cancelActiveDrag()
            view.stopLoop()

            // Cancel any entrance animation safely
            if (isFadingIn) {
                visibilityAnimator?.cancel()
                isFadingIn = false
            } else if (isFadingOut) {
                return // already fading out
            }

            if (view.visibility != android.view.View.VISIBLE || view.alpha <= 0.01f) {
                view.visibility = android.view.View.GONE
                view.alpha = 0f
                liveBackdropWindow?.setBackdropWindowAlpha(0f)
                liveBackdropWindow?.clearBackdrop()
                view.scaleX = 0.97f
                view.scaleY = 0.97f
                return
            }

            val startAlpha = view.alpha.coerceIn(0f, 1f)
            val startScale = view.scaleX.coerceIn(0.97f, 1.0f)

            val pivotW = if (view.width > 0) view.width else (layoutParams?.width ?: 0)
            val pivotH = if (view.height > 0) view.height else (layoutParams?.height ?: 0)
            view.pivotX = pivotW / 2f
            view.pivotY = pivotH / 2f

            val animDuration = kotlin.math.round(FADE_OUT_DURATION_MS.toDouble() * startAlpha.toDouble()).toLong().coerceIn(30L, FADE_OUT_DURATION_MS)

            isFadingOut = true
            val anim = ValueAnimator.ofFloat(0f, 1f).apply {
                duration = animDuration
                interpolator = DecelerateInterpolator(1.5f)
                addUpdateListener { va ->
                    val frac = va.animatedFraction
                    val currentA = startAlpha + (0.0f - startAlpha) * frac
                    val currentS = startScale + (0.97f - startScale) * frac
                    view.alpha = currentA
                    liveBackdropWindow?.setBackdropWindowAlpha(currentA)
                    view.scaleX = currentS
                    view.scaleY = currentS
                }
                addListener(object : android.animation.AnimatorListenerAdapter() {
                    override fun onAnimationEnd(animation: android.animation.Animator) {
                        if (isFadingOut) {
                            view.visibility = android.view.View.GONE
                            view.alpha = 0f
                            liveBackdropWindow?.setBackdropWindowAlpha(0f)
                            liveBackdropWindow?.clearBackdrop()
                            view.scaleX = 0.97f
                            view.scaleY = 0.97f
                            view.stopLoop()
                            isFadingOut = false
                        }
                    }
                    override fun onAnimationCancel(animation: android.animation.Animator) {
                        isFadingOut = false
                    }
                })
            }
            visibilityAnimator = anim
            anim.start()
        }
    }

    private fun updateOverlayFlags() {
        val wm = windowManager ?: return
        val view = overlayView ?: return
        val params = layoutParams ?: return

        val effectiveDragMode = resolveEffectiveDragMode(
            dragModeRequested = isDragMode,
            clickThroughEnabled = isClickThroughMode,
            interactionLocked = isInteractionLocked
        )
        if (isClickThroughMode || isInteractionLocked) {
            view.cancelActiveDrag()
        }
        view.isClickThroughEnabled = isClickThroughMode
        view.isInteractionLocked = isInteractionLocked
        view.isDragMode = effectiveDragMode

        val flags = computeOverlayWindowFlags(clickThroughEnabled = isClickThroughMode)
        params.flags = flags

        try {
            wm.updateViewLayout(view, params)
            view.invalidate()
            view.startLoopIfNeeded()
        } catch (_: Exception) {}
    }

    private fun isLiveBlurEffective(prefs: com.example.data.preferences.UserPreferences): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            prefs.hudBackdropStyle == com.example.data.preferences.HudBackdropStyle.FROSTED &&
            prefs.hudBackdropEnabled &&
            crossWindowBlurEnabled

    private fun updateBlurAvailabilityListener(required: Boolean) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
            crossWindowBlurEnabled = false
            applyLiveBackdropState()
            return
        }
        val wm = windowManager ?: return
        if (required && !blurAvailabilityListenerRegistered) {
            try {
                crossWindowBlurEnabled = wm.isCrossWindowBlurEnabled
                wm.addCrossWindowBlurEnabledListener(mainExecutor, blurAvailabilityListener)
                blurAvailabilityListenerRegistered = true
            } catch (e: RuntimeException) {
                crossWindowBlurEnabled = false
                android.util.Log.w("OverlayService", "Cross-window blur availability listener unavailable", e)
            }
        } else if (!required && blurAvailabilityListenerRegistered) {
            try { wm.removeCrossWindowBlurEnabledListener(blurAvailabilityListener) } catch (_: RuntimeException) { }
            blurAvailabilityListenerRegistered = false
            crossWindowBlurEnabled = false
        }
        applyLiveBackdropState()
    }

    private fun applyLiveBackdropState() {
        val view = overlayView ?: return
        val blurWindow = liveBackdropWindow ?: return
        blurWindow.setBackdropWindowAlpha(view.alpha)
        val enabled = isLiveBlurEffective(currentPrefs) && view.isShown && view.alpha > 0f
        val wasEnabled = view.nativeBackdropEnabled
        view.nativeBackdropEnabled = enabled
        if (wasEnabled != enabled) view.invalidate()
        if (!enabled) {
            blurWindow.clearBackdrop()
            return
        }
        if (!hasLastBackdropRect || lastBackdropRect.isEmpty) {
            blurWindow.clearBackdrop()
            return
        }
        backdropScreenRect.set(lastBackdropRect)
        backdropTransform.reset()
        view.transformMatrixToGlobal(backdropTransform)
        backdropTransform.mapRect(backdropScreenRect)
        val screenRadius = backdropTransform.mapRadius(lastBackdropRadiusPx)
        val radiusPx = HudBlurSettings.toRadiusPx(currentPrefs.hudBlurIntensityDp, resources.displayMetrics.density)
        blurWindow.updateBackdrop(
            screenRect = backdropScreenRect,
            radiusPx = screenRadius,
            tintColor = lastBackdropColor,
            tintAlpha = lastBackdropAlpha,
            blurRadiusPx = radiusPx
        )
    }

    private fun openMainActivityFromOverlay() {
        if (isClickThroughMode || !currentPrefs.overlayEnabled) return
        try {
            startActivity(createMainActivityLaunchIntent(this))
        } catch (_: Throwable) {}
    }

    private fun observeState() {
        // Observe lyrics, playback state, preferences, and display geometry
        serviceScope.launch {
            var lastAppliedLine: com.example.data.model.LyricLine? = null
            var lastAppliedLyricsKey: String? = null
            var lastAppliedTrackKey: String? = null
            var lastAppliedPrefs: com.example.data.preferences.UserPreferences? = null
            var lastAppliedCustomFontPath: String? = null
            var lastAppliedGeometry: HudDisplayGeometry? = null

            var lastFontCheckId: String? = null
            var lastFontList: List<*>? = null
            var cachedCustomFontPath: String? = null

            val prefsWithFontsFlow = combine(
                playbackManager.preferencesRepository.userPreferencesFlow,
                customFontRepository.customFontsFlow
            ) { prefs, fonts ->
                if (prefs.selectedCustomFontId != lastFontCheckId || fonts != lastFontList) {
                    lastFontCheckId = prefs.selectedCustomFontId
                    lastFontList = fonts
                    cachedCustomFontPath = customFontRepository.resolveValidFontFile(prefs.selectedCustomFontId)?.absolutePath
                }
                prefs to cachedCustomFontPath
            }

            val lyricsWithOffsetFlow = combine(
                playbackManager.currentLyrics,
                playbackManager.trackOffsetMs
            ) { lyrics, trackOffset ->
                lyrics to trackOffset
            }

            combine(
                playbackManager.activeLyricObject,
                lyricsWithOffsetFlow,
                playbackManager.playbackState,
                prefsWithFontsFlow,
                displayGeometryFlow
            ) { lineObj, lyricsWithOffset, playbackState, prefsWithFont, geometry ->
                OverlayStateBundle(
                    lineObj = lineObj,
                    lyrics = lyricsWithOffset.first,
                    trackOffsetMs = lyricsWithOffset.second,
                    playbackState = playbackState,
                    prefs = prefsWithFont.first,
                    resolvedCustomFontPath = prefsWithFont.second,
                    geometry = geometry
                )
            }.collect { bundle ->
                val view = overlayView ?: return@collect
                val params = layoutParams ?: return@collect
                val prefs = bundle.prefs
                val resolvedCustomFontPath = bundle.resolvedCustomFontPath
                val lineObj = bundle.lineObj
                val lyrics = bundle.lyrics
                val trackOffsetMs = bundle.trackOffsetMs
                val playbackState = bundle.playbackState
                val geometry = bundle.geometry

                currentPrefs = prefs
                if (!prefs.overlayEnabled) {
                    view.cancelActiveDrag()
                    stopSelf()
                    return@collect
                }

                // Verify runtime overlay permission; stop gracefully if revoked
                if (!Settings.canDrawOverlays(this@OverlayService)) {
                    view.cancelActiveDrag()
                    stopSelf()
                    return@collect
                }

                // 1. Update track duration BEFORE activeLyricLine so layout/timing queries see fresh duration
                val trackKey = playbackState.track?.key
                val trackChanged = trackKey != lastAppliedTrackKey
                if (trackChanged) {
                    lastAppliedTrackKey = trackKey
                    val trackDurationSec = playbackState.track?.durationSec ?: 0
                    view.trackDurationMs = if (trackDurationSec > 0) trackDurationSec * 1000L else null
                }

                // 2. Keep HUD word/scroll timing offsets synchronized BEFORE activeLyricLine layout & loop checks
                view.setTimingOffsets(
                    lyricsOffsetMs = lyrics?.offsetMs ?: 0L,
                    trackOffsetMs = trackOffsetMs
                )

                // 3. Update next timestamp BEFORE activeLyricLine so layout & animation window are accurate on first pass
                val currentLyricsKey = lyrics?.let { "${trackKey.orEmpty()}|${it.title}|${it.artist}|${it.lines.size}|${it.offsetMs}" }
                if (trackChanged || lineObj != lastAppliedLine || currentLyricsKey != lastAppliedLyricsKey) {
                    lastAppliedLine = lineObj
                    lastAppliedLyricsKey = currentLyricsKey

                    val nextTimestampMs = if (lineObj != null && lyrics != null) {
                        lyrics.lines.firstOrNull { it.timeMs > lineObj.timeMs }?.timeMs
                    } else null

                    view.nextLyricTimestampMs = nextTimestampMs
                    view.activeLyricLine = lineObj
                }

                // Dynamic HUD Accent Colour handling
                if (!prefs.hudDynamicAccentEnabled) {
                    dynamicAccentExtractionJob?.cancel()
                    dynamicAccentExtractionJob = null
                    accentExtractionState = AccentExtractionState.NotAttempted
                    lastCheckedArtworkSignature = null
                    lastEmbeddedBitmapRef = null
                    lastEmbeddedArtIdentity = null
                    if (dynamicAccentResult != null) {
                        dynamicAccentResult = null
                        val resolved = resolveHudAccentColors(prefs, null)
                        view.activeLyricColor = resolved.activeLyricColor
                        view.dynamicGlowColor = resolved.dynamicGlowColor
                    }
                } else {
                    val track = playbackState.track
                    val currentTrackKey = track?.key
                    if (currentTrackKey.isNullOrBlank()) {
                        dynamicAccentExtractionJob?.cancel()
                        dynamicAccentExtractionJob = null
                        accentExtractionState = AccentExtractionState.NotAttempted
                        lastCheckedArtworkSignature = null
                        lastEmbeddedBitmapRef = null
                        lastEmbeddedArtIdentity = null
                        if (dynamicAccentResult != null) {
                            dynamicAccentResult = null
                            val resolved = resolveHudAccentColors(prefs, null)
                            view.activeLyricColor = resolved.activeLyricColor
                            view.dynamicGlowColor = resolved.dynamicGlowColor
                        }
                    } else {
                        val embeddedBitmap = track.albumArtBitmap
                        val artUri = track.albumArtUri
                        val isEmbeddedValid = embeddedBitmap != null && try {
                            !embeddedBitmap.isRecycled
                        } catch (_: Throwable) {
                            false
                        }
                        val embeddedIdentity = if (isEmbeddedValid) {
                            if (embeddedBitmap === lastEmbeddedBitmapRef && lastEmbeddedArtIdentity != null && !trackChanged) {
                                lastEmbeddedArtIdentity!!
                            } else {
                                com.example.ui.components.ArtworkCanonicalizer
                                    .getArtworkIdentity(currentTrackKey, embeddedBitmap)
                                    .also {
                                        lastEmbeddedBitmapRef = embeddedBitmap
                                        lastEmbeddedArtIdentity = it
                                    }
                            }
                        } else {
                            lastEmbeddedBitmapRef = null
                            lastEmbeddedArtIdentity = null
                            null
                        }
                        val artworkSignature = buildHudArtworkSignature(
                            trackKey = currentTrackKey,
                            artUri = artUri,
                            embeddedArtIdentity = embeddedIdentity
                        )
                        val artworkChanged = artworkSignature != lastCheckedArtworkSignature

                        if (trackChanged || artworkChanged) {
                            lastCheckedArtworkSignature = artworkSignature
                            val hasEmbedded = isEmbeddedValid
                            val hasLocalUri = !artUri.isNullOrBlank() &&
                                !artUri.startsWith("http://", ignoreCase = true) &&
                                !artUri.startsWith("https://", ignoreCase = true)
                            val cachedRemoteBitmap = if (!hasEmbedded && !hasLocalUri && !artUri.isNullOrBlank()) {
                                com.example.ui.components.ArtworkMemoryCache.get(
                                    com.example.ui.components.buildArtworkCacheKey(currentTrackKey, artUri, "full_512")
                                )?.takeIf { !it.isRecycled }
                            } else {
                                null
                            }

                            if (!hasEmbedded && !hasLocalUri && cachedRemoteBitmap == null) {
                                // No extractable artwork yet: reset to default without launching a loop.
                                // When delayed artwork arrives later, artworkSignature will change and re-trigger.
                                dynamicAccentExtractionJob?.cancel()
                                dynamicAccentExtractionJob = null
                                accentExtractionState = AccentExtractionState.NotAttempted
                                dynamicAccentResult = null
                                val resolved = resolveHudAccentColors(prefs, null)
                                view.activeLyricColor = resolved.activeLyricColor
                                view.dynamicGlowColor = resolved.dynamicGlowColor
                            } else {
                                val cached = ArtworkAccentExtractor.getCachedAccentResult(artworkSignature)
                                when {
                                    cached != null -> {
                                        dynamicAccentExtractionJob?.cancel()
                                        dynamicAccentExtractionJob = null
                                        accentExtractionState = AccentExtractionState.Succeeded(artworkSignature, cached)
                                        dynamicAccentResult = cached
                                        val resolved = resolveHudAccentColors(prefs, cached)
                                        view.activeLyricColor = resolved.activeLyricColor
                                        view.dynamicGlowColor = resolved.dynamicGlowColor
                                    }
                                    ArtworkAccentExtractor.hasKnownNoUsableAccent(artworkSignature) -> {
                                        dynamicAccentExtractionJob?.cancel()
                                        dynamicAccentExtractionJob = null
                                        accentExtractionState = AccentExtractionState.NoUsableAccent(artworkSignature)
                                        dynamicAccentResult = null
                                        val resolved = resolveHudAccentColors(prefs, null)
                                        view.activeLyricColor = resolved.activeLyricColor
                                        view.dynamicGlowColor = resolved.dynamicGlowColor
                                    }
                                    accentExtractionState is AccentExtractionState.InProgress &&
                                        (accentExtractionState as AccentExtractionState.InProgress).signature == artworkSignature -> {
                                        // Extraction already in flight for this exact artwork signature
                                    }
                                    else -> {
                                        dynamicAccentExtractionJob?.cancel()
                                        accentExtractionState = AccentExtractionState.InProgress(artworkSignature)
                                        if (trackChanged) {
                                            dynamicAccentResult = null
                                            val resolved = resolveHudAccentColors(prefs, null)
                                            view.activeLyricColor = resolved.activeLyricColor
                                            view.dynamicGlowColor = resolved.dynamicGlowColor
                                        }
                                        dynamicAccentExtractionJob = serviceScope.launch(Dispatchers.Default) {
                                            val bitmapToUse: Bitmap? = when {
                                                hasEmbedded -> embeddedBitmap
                                                cachedRemoteBitmap != null -> cachedRemoteBitmap
                                                else -> loadArtworkBitmapSafely(applicationContext, artUri!!, reqSize = 512)
                                            }

                                            val extracted = if (bitmapToUse != null) {
                                                ArtworkAccentExtractor.extractAccent(artworkSignature, bitmapToUse)
                                            } else {
                                                null
                                            }
                                            withContext(Dispatchers.Main) {
                                                if (
                                                    isActive &&
                                                    lastAppliedTrackKey == currentTrackKey &&
                                                    lastCheckedArtworkSignature == artworkSignature &&
                                                    currentPrefs.hudDynamicAccentEnabled
                                                ) {
                                                    accentExtractionState = when {
                                                        bitmapToUse == null -> AccentExtractionState.TransientFailure(artworkSignature)
                                                        extracted != null -> AccentExtractionState.Succeeded(artworkSignature, extracted)
                                                        else -> AccentExtractionState.NoUsableAccent(artworkSignature)
                                                    }
                                                    dynamicAccentResult = extracted
                                                    val resolved = resolveHudAccentColors(currentPrefs, extracted)
                                                    overlayView?.activeLyricColor = resolved.activeLyricColor
                                                    overlayView?.dynamicGlowColor = resolved.dynamicGlowColor
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // 3. Update styling properties, primary color, and orientation-aware bounds when preferences or display geometry change
                val customFontChanged = resolvedCustomFontPath != lastAppliedCustomFontPath
                val prefsChanged = prefs != lastAppliedPrefs
                val geometryChanged = geometry != lastAppliedGeometry
                if (prefsChanged || customFontChanged || geometryChanged || !hasAppliedInitialPrefs) {
                    if (customFontChanged) {
                        lastAppliedCustomFontPath = resolvedCustomFontPath
                        view.customFontPath = resolvedCustomFontPath
                    }
                    if (prefsChanged) {
                        lastAppliedPrefs = prefs

                        view.textSizeSp = prefs.overlayTextSizeSp
                        view.textOpacity = prefs.overlayTextOpacity
                        view.hudBackdropEnabled = prefs.hudBackdropEnabled
                        view.nativeBackdropEnabled = isLiveBlurEffective(prefs)
                        view.hudBackdropStyle = prefs.hudBackdropStyle.name
                        view.hudBackdropOpacity = prefs.hudBackdropOpacity
                        view.hudBackdropCornerRadiusDp = prefs.hudBackdropCornerRadiusDp.toFloat()
                        view.hudBackdropHorizontalPaddingDp = prefs.hudBackdropHorizontalPaddingDp.toFloat()
                        view.hudBackdropVerticalPaddingDp = prefs.hudBackdropVerticalPaddingDp.toFloat()
                        view.hudBackdropAdvancedPadding = prefs.hudBackdropAdvancedPadding
                        view.hudBackdropLeftPaddingDp = prefs.hudBackdropLeftPaddingDp.toFloat()
                        view.hudBackdropRightPaddingDp = prefs.hudBackdropRightPaddingDp.toFloat()
                        view.hudBackdropTopPaddingDp = prefs.hudBackdropTopPaddingDp.toFloat()
                        view.hudBackdropBottomPaddingDp = prefs.hudBackdropBottomPaddingDp.toFloat()
                        view.glassFinishEnabled = prefs.glassFinishEnabled
                        view.glassRimEnabled = prefs.glassRimEnabled
                        view.glassRimIntensity = prefs.glassRimIntensity
                        view.glassRefractionEnabled = prefs.glassRefractionEnabled
                        view.glassRefractionIntensity = prefs.glassRefractionIntensity
                        view.glassShadowEnabled = prefs.glassShadowEnabled
                        view.glassShadowIntensity = prefs.glassShadowIntensity
                        val resolvedAccent = resolveHudAccentColors(prefs, dynamicAccentResult)
                        view.activeLyricColor = resolvedAccent.activeLyricColor
                        view.dynamicGlowColor = resolvedAccent.dynamicGlowColor
                        view.inactiveLyricColor = prefs.hudInactiveLyricColor
                        view.typewriterSpeed = prefs.typewriterSpeed
                        view.smoothTransitionSpeed = prefs.smoothTransitionSpeed
                        view.fadeSpeed = prefs.fadeSpeed
                        view.blurRevealSpeed = prefs.blurRevealSpeed
                        view.karaokeGlowSpeed = prefs.karaokeGlowSpeed
                        view.karaokeEnhancedGlow = prefs.karaokeEnhancedGlow && !prefs.hudDynamicAccentEnabled
                        view.textShadowEnabled = prefs.textShadowEnabled
                        view.textAlignMode = prefs.overlayTextAlign
                        view.animationStyle = prefs.animationStyle
                        view.singleLineMode = prefs.singleLineLyrics
                        view.adaptiveScrollingEnabled = prefs.adaptiveLyricScrolling
                        view.scrollSpeedMultiplier = prefs.lyricScrollSpeedMultiplier
                        view.fontResId = prefs.selectedFont.fontResId
                        view.customFontPath = resolvedCustomFontPath
                        view.boldLyricsEnabled = prefs.hudBoldLyrics

                        val resolvedPrimary = if (prefs.useWallpaperDynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                            try {
                                dynamicDarkColorScheme(this@OverlayService).primary.toArgb()
                            } catch (_: Exception) {
                                resolveThemePrimaryColor(prefs.themePreset).toArgb()
                            }
                        } else {
                            resolveThemePrimaryColor(prefs.themePreset).toArgb()
                        }
                        view.primaryColor = resolvedPrimary
                        updateBlurAvailabilityListener(
                            prefs.hudBackdropStyle == com.example.data.preferences.HudBackdropStyle.FROSTED &&
                                prefs.hudBackdropEnabled
                        )
                        applyLiveBackdropState()

                        // Synchronize click-through and drag modes when preferences load or change
                        val effectiveDrag = resolveEffectiveDragMode(
                            dragModeRequested = prefs.isDragRepositionMode,
                            clickThroughEnabled = prefs.clickThroughOverlay,
                            interactionLocked = prefs.hudInteractionLocked
                        )
                        if (!hasAppliedInitialPrefs ||
                            isClickThroughMode != prefs.clickThroughOverlay ||
                            isInteractionLocked != prefs.hudInteractionLocked ||
                            isDragMode != prefs.isDragRepositionMode ||
                            view.isDragMode != effectiveDrag ||
                            view.isInteractionLocked != prefs.hudInteractionLocked ||
                            view.isClickThroughEnabled != prefs.clickThroughOverlay
                        ) {
                            isClickThroughMode = prefs.clickThroughOverlay
                            isInteractionLocked = prefs.hudInteractionLocked
                            isDragMode = if (prefs.hudInteractionLocked) false else prefs.isDragRepositionMode
                            updateOverlayFlags()
                            updateNotification()
                        }
                    }

                    lastAppliedGeometry = geometry
                    val minBackdropHeightPx = HudPositioningEngine.computeMinBackdropHeightPx(
                        prefs = prefs,
                        displayMetrics = resources.displayMetrics
                    )

                    if (geometry.orientation == HudOrientation.LANDSCAPE &&
                        !prefs.hasLandscapeProfile &&
                        !isInitializingLandscapeProfile
                    ) {
                        isInitializingLandscapeProfile = true
                        val defaultLandscape = HudPositioningEngine.createDefaultLandscapeProfile(
                            geometry = geometry,
                            minBackdropHeightPx = minBackdropHeightPx
                        )
                        serviceScope.launch {
                            try {
                                playbackManager.preferencesRepository.ensureLandscapeProfile(defaultLandscape)
                            } finally {
                                isInitializingLandscapeProfile = false
                            }
                        }
                    }

                    val activeProfile = prefs.resolveProfile(
                        orientation = geometry.orientation,
                        displayGeometry = geometry,
                        minBackdropHeightPx = minBackdropHeightPx
                    )
                    val resolvedBounds = HudPositioningEngine.resolveBounds(
                        profile = activeProfile,
                        geometry = geometry,
                        minBackdropHeightPx = minBackdropHeightPx
                    )

                    view.activeOrientation = geometry.orientation
                    view.displayGeometry = geometry
                    view.minBackdropHeightPx = minBackdropHeightPx

                    var layoutChanged = false
                    if (params.x != resolvedBounds.x || params.y != resolvedBounds.y) {
                        params.x = resolvedBounds.x
                        params.y = resolvedBounds.y
                        currentX = resolvedBounds.x
                        currentY = resolvedBounds.y
                        layoutChanged = true
                    }
                    if (resolvedBounds.widthPx > 0 && params.width != resolvedBounds.widthPx) {
                        params.width = resolvedBounds.widthPx
                        layoutChanged = true
                    }
                    if (resolvedBounds.effectiveHeightPx > 0 && params.height != resolvedBounds.effectiveHeightPx) {
                        params.height = resolvedBounds.effectiveHeightPx
                        layoutChanged = true
                    }

                    if (layoutChanged) {
                        try {
                            windowManager?.updateViewLayout(view, params)
                        } catch (_: Exception) {}
                    }
                }

                hasAppliedInitialPrefs = true
                updateOverlayVisibility(playbackState, prefs.overlayEnabled)
            }
        }

        // Observe playback position and speed for real-time word highlight sync
        serviceScope.launch {
            var lastSyncPlaying: Boolean? = null
            var lastSyncPosMs: Long = Long.MIN_VALUE
            var lastSyncSpeed: Float = -1f
            var lastSyncUpdatedMs: Long = Long.MIN_VALUE

            playbackManager.playbackState.collect { state ->
                val view = overlayView ?: return@collect
                if (hasAppliedInitialPrefs) {
                    updateOverlayVisibility(state, currentPrefs.overlayEnabled)
                }
                if (lastSyncPlaying == state.isPlaying &&
                    lastSyncPosMs == state.positionMs &&
                    lastSyncSpeed == state.playbackSpeed &&
                    lastSyncUpdatedMs == state.lastUpdatedMs
                ) {
                    return@collect
                }
                lastSyncPlaying = state.isPlaying
                lastSyncPosMs = state.positionMs
                lastSyncSpeed = state.playbackSpeed
                lastSyncUpdatedMs = state.lastUpdatedMs

                view.updatePlaybackState(
                    playing = state.isPlaying,
                    positionMs = state.positionMs,
                    speed = state.playbackSpeed,
                    updatedTimestamp = state.lastUpdatedMs
                )
            }
        }
    }

    private fun createNotificationChannel() {
        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.lyrics_channel_name),
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = getString(R.string.lyrics_channel_description)
            setShowBadge(false)
        }
        val notificationManager = getSystemService(NotificationManager::class.java)
        notificationManager.createNotificationChannel(channel)
    }

    private fun buildNotification(status: String): Notification {
        val openAppIntent = Intent(this, MainActivity::class.java)
        val openAppPendingIntent = PendingIntent.getActivity(
            this, 0, openAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val toggleDragIntent = Intent(this, OverlayService::class.java).apply {
            action = ACTION_TOGGLE_DRAG_MODE
        }
        val toggleDragPendingIntent = PendingIntent.getService(
            this, 1, toggleDragIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val stopIntent = Intent(this, OverlayService::class.java).apply {
            action = ACTION_STOP_OVERLAY
        }
        val stopPendingIntent = PendingIntent.getService(
            this, 2, stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val effectiveDrag = resolveEffectiveDragMode(
            dragModeRequested = isDragMode,
            clickThroughEnabled = isClickThroughMode,
            interactionLocked = isInteractionLocked
        )
        val dragTitle = if (effectiveDrag) "Save Position (Lock)" else getString(R.string.notification_reposition)

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle(getString(R.string.notification_title))
            .setContentText(status)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentIntent(openAppPendingIntent)
            .addAction(0, dragTitle, toggleDragPendingIntent)
            .addAction(0, getString(R.string.notification_stop), stopPendingIntent)
            .setOngoing(true)
            .setSilent(true)
            .build()
    }

    private fun updateNotification() {
        val notificationManager = getSystemService(NotificationManager::class.java)
        val status = when {
            isClickThroughMode -> "Click-through active — touches pass through HUD"
            resolveEffectiveDragMode(isDragMode, isClickThroughMode, isInteractionLocked) -> "Repositioning active — drag lyrics on screen"
            isInteractionLocked -> "HUD locked — position & size protected"
            else -> "Minimal Floating Lyrics active"
        }
        notificationManager.notify(NOTIFICATION_ID, buildNotification(status))
    }

    override fun onDestroy() {
        if (activeInstance === this) {
            activeInstance = null
        }
        super.onDestroy()
        cancelVisibilityAnimation()
        dynamicAccentExtractionJob?.cancel()
        dynamicAccentExtractionJob = null
        dynamicAccentResult = null
        lastCheckedArtworkSignature = null
        lastEmbeddedBitmapRef = null
        lastEmbeddedArtIdentity = null
        serviceScope.cancel()
        try {
            displayManager?.unregisterDisplayListener(displayListener)
        } catch (_: Exception) {}
        updateBlurAvailabilityListener(false)
        try {
            unregisterReceiver(screenReceiver)
        } catch (_: Exception) {}
        overlayView?.let {
            try {
                it.cancelActiveDrag()
                it.stopLoop()
                windowManager?.removeView(it)
            } catch (_: Exception) {}
        }
        overlayView = null
        try { liveBackdropWindow?.dismiss() } catch (_: Exception) { }
        liveBackdropWindow = null
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        const val CHANNEL_ID = "lyricbar_overlay_channel"
        const val NOTIFICATION_ID = 1001

        const val FADE_IN_DURATION_MS = 1000L
        const val FADE_OUT_DURATION_MS = 1000L

        const val ACTION_TOGGLE_DRAG_MODE = "com.example.lyricbar.action.TOGGLE_DRAG_MODE"
        const val ACTION_STOP_OVERLAY = "com.example.lyricbar.action.STOP_OVERLAY"

        const val BASE_OVERLAY_WINDOW_FLAGS: Int =
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED

        fun computeOverlayWindowFlags(clickThroughEnabled: Boolean): Int {
            return if (clickThroughEnabled) {
                BASE_OVERLAY_WINDOW_FLAGS or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
            } else {
                BASE_OVERLAY_WINDOW_FLAGS
            }
        }

        fun resolveEffectiveDragMode(
            dragModeRequested: Boolean,
            clickThroughEnabled: Boolean,
            interactionLocked: Boolean = false
        ): Boolean {
            return dragModeRequested && !clickThroughEnabled && !interactionLocked
        }

        internal fun resolveOverlayCutoutMode(sdkInt: Int): Int? {
            return when {
                sdkInt >= Build.VERSION_CODES.R ->
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                sdkInt >= Build.VERSION_CODES.P ->
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                else -> null
            }
        }

        const val MAIN_ACTIVITY_LAUNCH_FLAGS: Int =
            Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_SINGLE_TOP or
                Intent.FLAG_ACTIVITY_CLEAR_TOP

        fun createMainActivityLaunchIntent(context: Context): Intent {
            return Intent(context, MainActivity::class.java).apply {
                action = Intent.ACTION_MAIN
                addCategory(Intent.CATEGORY_LAUNCHER)
                flags = MAIN_ACTIVITY_LAUNCH_FLAGS
            }
        }

        internal data class HudResolvedAccentColors(
            val activeLyricColor: Int,
            val dynamicGlowColor: Int?
        )

        /**
         * Resolves the neutral fallback text colour for Dynamic Accent mode when artwork is missing,
         * unsuitable, or fails contrast validation against the effective backdrop.
         * Never falls back to manual [UserPreferences.hudActiveLyricColor].
         */
        internal fun resolveDynamicFallbackTextColor(
            prefs: com.example.data.preferences.UserPreferences
        ): Int {
            if (!prefs.hudBackdropEnabled ||
                (prefs.hudBackdropStyle != com.example.data.preferences.HudBackdropStyle.GREY &&
                    prefs.hudBackdropStyle != com.example.data.preferences.HudBackdropStyle.WHITE &&
                    prefs.hudBackdropStyle != com.example.data.preferences.HudBackdropStyle.FROSTED) ||
                prefs.hudBackdropOpacity < com.example.ui.components.HudColorSystem.MIN_BACKDROP_EVALUATION_OPACITY
            ) {
                return com.example.ui.components.HudColorSystem.DEFAULT_ACTIVE_LYRIC_COLOR
            }
            val effectiveBg = com.example.ui.components.HudColorSystem.effectiveBackdropColor(
                backdropStyle = prefs.hudBackdropStyle,
                backdropOpacity = prefs.hudBackdropOpacity
            )
            return if (com.example.ui.components.HudColorSystem.relativeLuminance(effectiveBg) >= 0.18) {
                com.example.ui.components.HudColorSystem.GREY_BACKDROP_ACTIVE_LYRIC_COLOR
            } else {
                com.example.ui.components.HudColorSystem.DEFAULT_ACTIVE_LYRIC_COLOR
            }
        }

        /**
         * Resolves the final HUD active lyric and glow colours against the current [prefs] backdrop.
         * Always derives dynamic active text colour from [DynamicAccentResult.sourceAccentColor]
         * rather than reading the cached dark-backdrop [DynamicAccentResult.activeTextColor],
         * and falls back to neutral backdrop-appropriate defaults (never manual/yellow) in dynamic mode.
         */
        internal fun resolveHudAccentColors(
            prefs: com.example.data.preferences.UserPreferences,
            dynamicAccentResult: DynamicAccentResult?
        ): HudResolvedAccentColors {
            if (!prefs.hudDynamicAccentEnabled) {
                return HudResolvedAccentColors(
                    activeLyricColor = prefs.hudActiveLyricColor,
                    dynamicGlowColor = null
                )
            }
            if (dynamicAccentResult == null) {
                return HudResolvedAccentColors(
                    activeLyricColor = resolveDynamicFallbackTextColor(prefs),
                    dynamicGlowColor = null
                )
            }
            val resolvedTextColor = ArtworkAccentExtractor.resolveActiveTextColorForBackdrop(
                sourceColor = dynamicAccentResult.sourceAccentColor,
                backdropEnabled = prefs.hudBackdropEnabled,
                backdropStyle = prefs.hudBackdropStyle,
                backdropOpacity = prefs.hudBackdropOpacity
            )
            val effectiveBg = if (prefs.hudBackdropEnabled &&
                (prefs.hudBackdropStyle == com.example.data.preferences.HudBackdropStyle.GREY ||
                    prefs.hudBackdropStyle == com.example.data.preferences.HudBackdropStyle.WHITE ||
                    prefs.hudBackdropStyle == com.example.data.preferences.HudBackdropStyle.FROSTED) &&
                prefs.hudBackdropOpacity >= com.example.ui.components.HudColorSystem.MIN_BACKDROP_EVALUATION_OPACITY
            ) {
                com.example.ui.components.HudColorSystem.effectiveBackdropColor(
                    backdropStyle = prefs.hudBackdropStyle,
                    backdropOpacity = prefs.hudBackdropOpacity
                )
            } else {
                com.example.ui.components.HudColorSystem.BLACK_BACKDROP_COLOR
            }
            val contrast = com.example.ui.components.HudColorSystem.contrastRatio(resolvedTextColor, effectiveBg)
            return if (contrast >= ArtworkAccentExtractor.MIN_ACTIVE_TEXT_CONTRAST - 0.05) {
                HudResolvedAccentColors(
                    activeLyricColor = resolvedTextColor,
                    dynamicGlowColor = dynamicAccentResult.glowColor
                )
            } else {
                HudResolvedAccentColors(
                    activeLyricColor = resolveDynamicFallbackTextColor(prefs),
                    dynamicGlowColor = null
                )
            }
        }

        fun buildHudArtworkSignature(
            trackKey: String,
            artUri: String?,
            embeddedArtIdentity: String?
        ): String {
            val cleanKey = trackKey.trim()
            if (cleanKey.isBlank()) return ""
            val cleanUri = artUri?.trim().orEmpty()
            return when {
                !embeddedArtIdentity.isNullOrBlank() && !embeddedArtIdentity.endsWith("::none") ->
                    "$embeddedArtIdentity|uri:$cleanUri"
                cleanUri.isNotBlank() ->
                    "$cleanKey::uri:$cleanUri"
                else ->
                    "$cleanKey::none"
            }
        }

        @Volatile
        private var activeInstance: OverlayService? = null
        private val startLock = Any()

        fun isActive(): Boolean = activeInstance != null

        fun start(context: Context): Boolean {
            if (!Settings.canDrawOverlays(context)) return false
            synchronized(startLock) {
                if (activeInstance != null) return true
                val intent = Intent(context, OverlayService::class.java)
                return try {
                    context.startForegroundService(intent)
                    true
                } catch (e: Exception) {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                        e is android.app.ForegroundServiceStartNotAllowedException
                    ) {
                        android.util.Log.w(
                            "OverlayService",
                            "Foreground service start blocked from background: ${e.message}"
                        )
                        false
                    } else if (e is SecurityException || e is IllegalStateException) {
                        android.util.Log.w(
                            "OverlayService",
                            "Unable to start foreground service: ${e.message}"
                        )
                        false
                    } else {
                        throw e
                    }
                }
            }
        }

        fun stop(context: Context) {
            val intent = Intent(context, OverlayService::class.java)
            context.stopService(intent)
        }
    }

    private data class OverlayStateBundle(
        val lineObj: com.example.data.model.LyricLine?,
        val lyrics: com.example.data.model.ParsedLyrics?,
        val trackOffsetMs: Long,
        val playbackState: com.example.data.model.PlaybackStateInfo,
        val prefs: com.example.data.preferences.UserPreferences,
        val resolvedCustomFontPath: String?,
        val geometry: HudDisplayGeometry
    )
}
