package com.example

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FormatQuote
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.SaveableStateHolder
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.flow.first
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.data.preferences.UserPreferences
import com.example.data.updater.UpdateNotifier
import com.example.service.OverlayService
import com.example.ui.components.AdaptiveNavRail
import com.example.ui.components.FloatingBottomNavPill
import com.example.ui.components.HorizontalSwipeDirection
import com.example.ui.components.HorizontalSwipeNavigation
import com.example.ui.components.LocalHazeState
import com.example.ui.screens.*
import com.example.ui.theme.MyApplicationTheme
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeSource
import kotlinx.coroutines.launch

enum class AppTab(val title: String, val icon: androidx.compose.ui.graphics.vector.ImageVector) {
    NOW_PLAYING("Now Playing", Icons.Default.PlayCircle),
    LYRICS("Lyrics", Icons.Default.FormatQuote),
    SETTINGS("Settings", Icons.Default.Tune),
    HISTORY("History", Icons.Default.History)
}

class MainActivity : ComponentActivity() {

    private var openUpdaterSignal by mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        )

        if (savedInstanceState == null && UpdateNotifier.isOpenUpdaterIntent(intent)) {
            openUpdaterSignal++
        }

        val app = application as LyricBarApp
        val playbackManager = app.playbackManager

        setContent {
            val context = LocalContext.current
            val prefs by app.preferencesRepository.userPreferencesFlow.collectAsStateWithLifecycle(
                initialValue = UserPreferences()
            )
            val customFontRepo = remember(context) {
                com.example.data.fonts.CustomFontRepository.getInstance(context)
            }
            val customFonts by customFontRepo.customFontsFlow.collectAsStateWithLifecycle()
            val appCustomFontPath = remember(prefs.appCustomFontId, customFonts) {
                customFontRepo.resolveValidFontFile(prefs.appCustomFontId)?.absolutePath
            }

            MyApplicationTheme(
                useWallpaperDynamicColor = prefs.useWallpaperDynamicColor,
                themePreset = prefs.themePreset,
                themeMode = prefs.themeMode,
                fontOption = prefs.selectedFont,
                appFontOption = prefs.appFontOption,
                appCustomFontPath = appCustomFontPath,
                appBoldTitles = prefs.appBoldTitles
            ) {

                var hasCheckedPermissions by rememberSaveable { mutableStateOf(false) }
                var showPermissionsOnboarding by rememberSaveable { mutableStateOf(false) }

                val lifecycleOwner = LocalLifecycleOwner.current
                DisposableEffect(lifecycleOwner) {
                    val observer = LifecycleEventObserver { _, event ->
                        if (event == Lifecycle.Event.ON_RESUME) {
                            val overlayGranted = Settings.canDrawOverlays(context)
                            val listenerGranted = checkNotificationListenerGranted(context)
                            showPermissionsOnboarding = !overlayGranted || !listenerGranted
                            hasCheckedPermissions = true
                        }
                    }
                    lifecycleOwner.lifecycle.addObserver(observer)
                    onDispose {
                        lifecycleOwner.lifecycle.removeObserver(observer)
                    }
                }

                if (!hasCheckedPermissions) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(MaterialTheme.colorScheme.background)
                    )
                } else if (showPermissionsOnboarding) {
                    PermissionsScreen(
                        onContinue = {
                            showPermissionsOnboarding = false
                            if (prefs.overlayEnabled && Settings.canDrawOverlays(context)) {
                                OverlayService.start(context)
                            }
                        }
                    )
                } else {
                    var postUpdateCheckDone by rememberSaveable { mutableStateOf(false) }
                    var activePopupContent by remember { mutableStateOf<com.example.ui.screens.PostUpdatePopupContent?>(null) }
                    var activePopupVersionCode by remember { mutableStateOf(-1L) }

                    LaunchedEffect(postUpdateCheckDone, prefs.lastSeenChangelogVersionCode, prefs.cachedLatestReleaseJson) {
                        if (postUpdateCheckDone || openUpdaterSignal > 0) return@LaunchedEffect
                        val install = com.example.data.updater.PostUpdateChangelogDetector.readAppInstallMetadata(context)
                            ?: return@LaunchedEffect
                        val hasExistingData = prefs.lastUpdateCheckTimestampMs > 0L ||
                            !prefs.lastNotifiedUpdateVersion.isNullOrBlank()
                        val decision = com.example.data.updater.PostUpdateChangelogDetector.evaluate(
                            install = install,
                            lastSeenVersionCode = prefs.lastSeenChangelogVersionCode,
                            hasExistingUserData = hasExistingData
                        )
                        when (decision) {
                            is com.example.data.updater.PostUpdateDecision.NoPopup -> {
                                decision.persistVersionCode?.let { code ->
                                    app.preferencesRepository.setLastSeenChangelogVersionCode(code)
                                }
                                postUpdateCheckDone = true
                            }
                            is com.example.data.updater.PostUpdateDecision.ShowPopup -> {
                                val cachedRelease = com.example.data.updater.UpdateRepository()
                                    .parseCachedReleaseOrNull(prefs.cachedLatestReleaseJson)
                                val matchesInstalledVersion = cachedRelease != null &&
                                    cachedRelease.cleanVersionName.equals(
                                        decision.versionName.trim().removePrefix("v").removePrefix("V"),
                                        ignoreCase = true
                                    )
                                val popup = if (matchesInstalledVersion && cachedRelease != null) {
                                    com.example.ui.screens.resolvePostUpdatePopupContent(cachedRelease.structuredNotes)
                                } else {
                                    null
                                }
                                if (popup != null) {
                                    activePopupVersionCode = decision.versionCode
                                    activePopupContent = popup
                                } else {
                                    app.preferencesRepository.setLastSeenChangelogVersionCode(decision.versionCode)
                                }
                                postUpdateCheckDone = true
                            }
                        }
                    }

                    MainAppScaffold(
                        playbackManager = playbackManager,
                        userPreferences = prefs,
                        openUpdaterSignal = openUpdaterSignal,
                        onOpenUpdaterConsumed = { openUpdaterSignal = 0 }
                    )

                    val popup = activePopupContent
                    if (popup != null) {
                        com.example.ui.screens.PostUpdateChangelogDialog(
                            content = popup,
                            onViewChangelog = {
                                val code = activePopupVersionCode
                                activePopupContent = null
                                lifecycleScope.launch {
                                    if (code > 0L) {
                                        app.preferencesRepository.setLastSeenChangelogVersionCode(code)
                                    }
                                }
                                openUpdaterSignal++
                            },
                            onDismiss = {
                                val code = activePopupVersionCode
                                activePopupContent = null
                                lifecycleScope.launch {
                                    if (code > 0L) {
                                        app.preferencesRepository.setLastSeenChangelogVersionCode(code)
                                    }
                                }
                            }
                        )
                    }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        val app = application as? LyricBarApp ?: return
        lifecycleScope.launch {
            val prefs = app.preferencesRepository.userPreferencesFlow.first()
            if (
                prefs.overlayEnabled &&
                prefs.autoShowOnPlayback &&
                app.playbackManager.playbackState.value.isPlaying &&
                Settings.canDrawOverlays(this@MainActivity) &&
                !OverlayService.isActive()
            ) {
                OverlayService.start(this@MainActivity)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (UpdateNotifier.isOpenUpdaterIntent(intent)) {
            openUpdaterSignal++
        }
    }
}

@Composable
fun MainAppScaffold(
    playbackManager: com.example.service.MediaPlaybackManager,
    userPreferences: UserPreferences,
    openUpdaterSignal: Int = 0,
    onOpenUpdaterConsumed: () -> Unit = {}
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val hapticFeedback = LocalHapticFeedback.current
    val density = LocalDensity.current
    val layoutDirection = LocalLayoutDirection.current
    val saveableStateHolder = rememberSaveableStateHolder()
    val boundaryOffsetPx = remember { Animatable(0f) }
    var currentTab by rememberSaveable { mutableStateOf(AppTab.NOW_PLAYING) }
    val latestCurrentTab by rememberUpdatedState(currentTab)
    val onHorizontalSwipe: (HorizontalSwipeDirection) -> Unit = { direction ->
        val resolution = HorizontalSwipeNavigation.resolveTabSwipe(latestCurrentTab, direction)
        if (resolution.navigated) {
            currentTab = resolution.targetTab
        } else if (resolution.hitBoundary) {
            val nudge = HorizontalSwipeNavigation.computeBoundaryNudgePx(direction, density.density)
            hapticFeedback.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            coroutineScope.launch {
                boundaryOffsetPx.stop()
                boundaryOffsetPx.animateTo(
                    targetValue = nudge,
                    animationSpec = tween(durationMillis = 110, easing = FastOutSlowInEasing)
                )
                boundaryOffsetPx.animateTo(
                    targetValue = 0f,
                    animationSpec = spring(
                        dampingRatio = Spring.DampingRatioNoBouncy,
                        stiffness = Spring.StiffnessMedium
                    )
                )
            }
        }
    }
    var settingsCategoryExpansionState by remember {
        mutableStateOf(SettingsCategoryState.encode(SettingsCategoryState.newUserDefaults))
    }
    LaunchedEffect(currentTab) {
        if (currentTab != AppTab.SETTINGS) {
            settingsCategoryExpansionState = SettingsCategoryState.encode(SettingsCategoryState.newUserDefaults)
        }
    }
    val navHazeState = remember { HazeState() }
    val playbackState by playbackManager.playbackState.collectAsStateWithLifecycle()
    val artworkBitmap = com.example.ui.components.rememberArtworkBitmap(playbackState.track)

    LaunchedEffect(openUpdaterSignal) {
        if (openUpdaterSignal > 0) {
            currentTab = AppTab.SETTINGS
        }
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { _ ->
        coroutineScope.launch {
            playbackManager.preferencesRepository.setHasRequestedUpdateNotificationPermission(true)
        }
    }

    LaunchedEffect(
        userPreferences.autoUpdateChecksEnabled,
        userPreferences.hasRequestedUpdateNotificationPermission
    ) {
        if (
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            userPreferences.autoUpdateChecksEnabled &&
            !userPreferences.hasRequestedUpdateNotificationPermission
        ) {
            val alreadyGranted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            playbackManager.preferencesRepository.setHasRequestedUpdateNotificationPermission(true)
            if (!alreadyGranted) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    // Intercept back button when on sub-tabs to return to Now Playing
    BackHandler(enabled = currentTab != AppTab.NOW_PLAYING) {
        currentTab = AppTab.NOW_PLAYING
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val isExpanded = maxWidth >= 600.dp

        // Root Edge-to-Edge Ambient Background (covers entire window: status bar to gesture nav)
        if (currentTab == AppTab.NOW_PLAYING || currentTab == AppTab.LYRICS || currentTab == AppTab.SETTINGS || currentTab == AppTab.HISTORY) {
            com.example.ui.components.CinematicArtworkBackground(
                artworkBitmap = artworkBitmap,
                trackKey = playbackState.track?.key ?: "",
                hazeState = navHazeState,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            com.example.ui.components.CalmThemedBackground(
                hazeState = navHazeState,
                modifier = Modifier.fillMaxSize()
            )
        }

        val systemGesturesInsets = WindowInsets.systemGestures
        val statusBarInsets = WindowInsets.statusBars
        val navigationBarInsets = WindowInsets.navigationBars
        val minEdgePx = with(density) { HorizontalSwipeNavigation.MIN_SYSTEM_EDGE_EXCLUSION_DP.dp.toPx() }
        val bottomNavClearancePx = with(density) { HorizontalSwipeNavigation.BOTTOM_NAV_CLEARANCE_DP.dp.toPx() }
        val leftEdgeExclusionPx = maxOf(systemGesturesInsets.getLeft(density, layoutDirection).toFloat(), minEdgePx)
        val rightEdgeExclusionPx = maxOf(systemGesturesInsets.getRight(density, layoutDirection).toFloat(), minEdgePx)
        val topExclusionPx = maxOf(
            systemGesturesInsets.getTop(density).toFloat(),
            statusBarInsets.getTop(density).toFloat()
        )
        val baseBottomExclusionPx = maxOf(
            systemGesturesInsets.getBottom(density).toFloat(),
            navigationBarInsets.getBottom(density).toFloat()
        )
        val compactBottomExclusionPx = baseBottomExclusionPx + bottomNavClearancePx

        CompositionLocalProvider(LocalHazeState provides navHazeState) {
            if (isExpanded) {
                // Adaptive Navigation Rail for Expanded / Tablet / Landscape mode
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .windowInsetsPadding(WindowInsets.statusBars)
                        .windowInsetsPadding(WindowInsets.navigationBars)
                        .windowInsetsPadding(WindowInsets.displayCutout)
                ) {
                    AdaptiveNavRail(
                        currentTab = currentTab,
                        onTabSelected = { currentTab = it },
                        hazeState = navHazeState
                    )

                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .horizontalTabSwipeNavigation(
                                leftExclusionPx = leftEdgeExclusionPx,
                                rightExclusionPx = rightEdgeExclusionPx,
                                topExclusionPx = 0f,
                                bottomExclusionPx = 0f,
                                density = density.density,
                                onSwipe = onHorizontalSwipe
                            )
                            .graphicsLayer { translationX = boundaryOffsetPx.value }
                    ) {
                        TabContent(
                            currentTab = currentTab,
                            saveableStateHolder = saveableStateHolder,
                            playbackManager = playbackManager,
                            userPreferences = userPreferences,
                            hasBottomNavPill = false,
                            onNavigateToLyrics = { currentTab = AppTab.LYRICS },
                            openUpdaterSignal = openUpdaterSignal,
                            onOpenUpdaterConsumed = onOpenUpdaterConsumed,
                            settingsCategoryExpansionState = settingsCategoryExpansionState,
                            onSettingsCategoryExpansionStateChange = { settingsCategoryExpansionState = it }
                        )
                    }
                }
            } else {
                // Compact / Phone layout: true edge-to-edge ambient container
                Box(modifier = Modifier.fillMaxSize()) {
                    // Content area: NowPlaying, Lyrics, Settings, and History handle status bars internally for seamless background
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .then(
                                if (currentTab == AppTab.NOW_PLAYING || currentTab == AppTab.LYRICS || currentTab == AppTab.SETTINGS || currentTab == AppTab.HISTORY) {
                                    Modifier
                                } else {
                                    Modifier
                                        .windowInsetsPadding(WindowInsets.statusBars)
                                        .windowInsetsPadding(WindowInsets.navigationBars)
                                        .padding(bottom = 76.dp)
                                }
                            )
                            .horizontalTabSwipeNavigation(
                                leftExclusionPx = leftEdgeExclusionPx,
                                rightExclusionPx = rightEdgeExclusionPx,
                                topExclusionPx = topExclusionPx,
                                bottomExclusionPx = compactBottomExclusionPx,
                                density = density.density,
                                onSwipe = onHorizontalSwipe
                            )
                            .graphicsLayer { translationX = boundaryOffsetPx.value }
                    ) {
                        TabContent(
                            currentTab = currentTab,
                            saveableStateHolder = saveableStateHolder,
                            playbackManager = playbackManager,
                            userPreferences = userPreferences,
                            hasBottomNavPill = true,
                            onNavigateToLyrics = { currentTab = AppTab.LYRICS },
                            openUpdaterSignal = openUpdaterSignal,
                            onOpenUpdaterConsumed = onOpenUpdaterConsumed,
                            settingsCategoryExpansionState = settingsCategoryExpansionState,
                            onSettingsCategoryExpansionStateChange = { settingsCategoryExpansionState = it }
                        )
                    }

                    // Floating Frosted Navigation Pill anchored above gesture bar over continuous ambient artwork
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .windowInsetsPadding(WindowInsets.navigationBars)
                            .padding(horizontal = 20.dp, vertical = 8.dp)
                    ) {
                        FloatingBottomNavPill(
                            currentTab = currentTab,
                            onTabSelected = { currentTab = it },
                            hazeState = navHazeState
                        )
                    }
                }
            }
        }
    }
}

/**
 * Detects intentional horizontal swipes on the main pass after child controls (sliders, text fields,
 * horizontal carousels, buttons) have had first chance to consume pointer events. Excludes system
 * Back edges, status bar, and bottom navigation regions so platform gestures keep priority.
 */
private fun Modifier.horizontalTabSwipeNavigation(
    leftExclusionPx: Float,
    rightExclusionPx: Float,
    topExclusionPx: Float,
    bottomExclusionPx: Float,
    density: Float,
    onSwipe: (HorizontalSwipeDirection) -> Unit
): Modifier = pointerInput(leftExclusionPx, rightExclusionPx, topExclusionPx, bottomExclusionPx, density) {
    awaitEachGesture {
        // Observe DOWN on Initial without consuming so child controls (verticalScroll, LazyColumn,
        // clickable, Slider, TextField) receive the gesture first on the Main pass.
        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        val widthPx = size.width.toFloat()
        val heightPx = size.height.toFloat()
        val insideSafeZone = HorizontalSwipeNavigation.isWithinAppSwipeRegion(
            startX = down.position.x,
            startY = down.position.y,
            widthPx = widthPx,
            heightPx = heightPx,
            leftExclusionPx = leftExclusionPx,
            rightExclusionPx = rightExclusionPx,
            topExclusionPx = topExclusionPx,
            bottomExclusionPx = bottomExclusionPx
        )
        if (!insideSafeZone) return@awaitEachGesture

        val thresholdPx = HorizontalSwipeNavigation.computeSwipeThresholdPx(widthPx, density)
        val touchSlopPx = viewConfiguration.touchSlop
        val pointerId = down.id
        var totalDragX = 0f
        var totalDragY = 0f
        var aborted = false
        var triggered = false

        while (true) {
            // Observe MOVE/UP on Final (after children had their turn on Main). If a child
            // Slider, horizontal pager, or scroll container consumed the move, abort immediately.
            val event = awaitPointerEvent(pass = PointerEventPass.Final)
            if (event.changes.count { it.pressed } > 1) {
                aborted = true
                break
            }
            val change = event.changes.firstOrNull { it.id == pointerId } ?: break
            if (!change.pressed) break
            if (change.isConsumed) {
                aborted = true
                break
            }
            val delta = change.position - change.previousPosition
            totalDragX += delta.x
            totalDragY += delta.y

            if (HorizontalSwipeNavigation.isVerticalScrollIntent(totalDragX, totalDragY, touchSlopPx)) {
                aborted = true
                break
            }

            if (!triggered) {
                val direction = HorizontalSwipeNavigation.classifyHorizontalSwipe(
                    totalDragX = totalDragX,
                    totalDragY = totalDragY,
                    thresholdPx = thresholdPx
                )
                if (direction != null) {
                    triggered = true
                    change.consume()
                    onSwipe(direction)
                    break
                }
            }
        }
        // Drain remaining events for this gesture so a single drag never re-triggers.
        if (triggered || aborted) {
            while (true) {
                val event = awaitPointerEvent(pass = PointerEventPass.Main)
                if (event.changes.none { it.pressed }) break
            }
        }
    }
}

@Composable
private fun TabContent(
    currentTab: AppTab,
    saveableStateHolder: SaveableStateHolder,
    playbackManager: com.example.service.MediaPlaybackManager,
    userPreferences: UserPreferences,
    hasBottomNavPill: Boolean,
    onNavigateToLyrics: () -> Unit,
    openUpdaterSignal: Int = 0,
    onOpenUpdaterConsumed: () -> Unit = {},
    settingsCategoryExpansionState: String,
    onSettingsCategoryExpansionStateChange: (String) -> Unit
) {
    AnimatedContent(
        targetState = currentTab,
        transitionSpec = {
            val movingForward = targetState.ordinal >= initialState.ordinal
            val enter = slideInHorizontally(
                animationSpec = tween(durationMillis = 260, easing = FastOutSlowInEasing)
            ) { fullWidth ->
                if (movingForward) fullWidth / 5 else -fullWidth / 5
            } + fadeIn(animationSpec = tween(durationMillis = 220, easing = FastOutSlowInEasing))
            val exit = slideOutHorizontally(
                animationSpec = tween(durationMillis = 200, easing = FastOutLinearInEasing)
            ) { fullWidth ->
                if (movingForward) -fullWidth / 5 else fullWidth / 5
            } + fadeOut(animationSpec = tween(durationMillis = 160, easing = FastOutLinearInEasing))
            enter togetherWith exit
        },
        label = "tab_animation"
    ) { target ->
        saveableStateHolder.SaveableStateProvider(key = target.name) {
            when (target) {
                AppTab.NOW_PLAYING -> NowPlayingScreen(
                    playbackManager = playbackManager,
                    userPreferences = userPreferences,
                    onNavigateToLyrics = onNavigateToLyrics,
                    hasBottomNavPill = hasBottomNavPill
                )
                AppTab.LYRICS -> LyricsScreen(
                    playbackManager = playbackManager,
                    userPreferences = userPreferences,
                    hasBottomNavPill = hasBottomNavPill
                )
                AppTab.SETTINGS -> SettingsScreen(
                    playbackManager = playbackManager,
                    userPreferences = userPreferences,
                    hasBottomNavPill = hasBottomNavPill,
                    openUpdaterSignal = openUpdaterSignal,
                    onOpenUpdaterConsumed = onOpenUpdaterConsumed,
                    categoryExpansionState = settingsCategoryExpansionState,
                    onCategoryExpansionStateChange = onSettingsCategoryExpansionStateChange
                )
                AppTab.HISTORY -> HistoryScreen(
                    hasBottomNavPill = hasBottomNavPill
                )
            }
        }
    }
}
