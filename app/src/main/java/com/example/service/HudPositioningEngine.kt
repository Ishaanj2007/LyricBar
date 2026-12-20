package com.example.service

import android.content.Context
import android.graphics.Point
import android.os.Build
import android.util.TypedValue
import android.view.WindowInsets
import android.view.WindowManager
import androidx.core.view.WindowInsetsCompat
import com.example.data.preferences.UserPreferences
import kotlin.math.roundToInt

enum class HudOrientation {
    PORTRAIT,
    LANDSCAPE
}

data class HudOverlayProfile(
    val x: Int,
    val y: Int,
    val widthPx: Int,
    val heightPx: Int
)

data class HudDisplayGeometry(
    val windowWidthPx: Int,
    val windowHeightPx: Int,
    val density: Float,
    val cutoutLeftPx: Int = 0,
    val cutoutTopPx: Int = 0,
    val cutoutRightPx: Int = 0,
    val cutoutBottomPx: Int = 0,
    val navLeftPx: Int = 0,
    val navTopPx: Int = 0,
    val navRightPx: Int = 0,
    val navBottomPx: Int = 0,
    val statusTopPx: Int = 0
) {
    val orientation: HudOrientation
        get() = if (windowWidthPx > windowHeightPx) HudOrientation.LANDSCAPE else HudOrientation.PORTRAIT

    val minSafeX: Int
        get() = maxOf(cutoutLeftPx, navLeftPx)
            .coerceIn(0, (windowWidthPx - 1).coerceAtLeast(0))

    val maxSafeRight: Int
        get() = (windowWidthPx - maxOf(cutoutRightPx, navRightPx))
            .coerceIn(minSafeX, windowWidthPx.coerceAtLeast(minSafeX))

    val safeWidthPx: Int
        get() = (maxSafeRight - minSafeX).coerceAtLeast(1)

    val safeTopInsetPx: Int
        get() = maxOf(cutoutTopPx, statusTopPx, navTopPx)
            .coerceIn(0, (windowHeightPx - 1).coerceAtLeast(0))

    val maxSafeBottom: Int
        get() = (windowHeightPx - maxOf(cutoutBottomPx, navBottomPx))
            .coerceIn(0, windowHeightPx.coerceAtLeast(0))

    val safeHeightBelowTopInsetPx: Int
        get() = (maxSafeBottom - safeTopInsetPx).coerceAtLeast(1)

    val usableHeightForClampingPx: Int
        get() = maxSafeBottom.coerceAtLeast(1)
}

data class HudBoundsConstraints(
    val minX: Int,
    val maxX: Int,
    val minY: Int,
    val maxY: Int,
    val minWidthPx: Int,
    val maxWidthPx: Int,
    val minHeightPx: Int,
    val maxHeightPx: Int,
    val minSafeRightPx: Int,
    val maxSafeBottomPx: Int
)

data class HudResolvedBounds(
    val x: Int,
    val y: Int,
    val widthPx: Int,
    val heightPx: Int,
    val effectiveHeightPx: Int,
    val constraints: HudBoundsConstraints
)

data class HudOrientationInfoSnapshot(
    val orientation: HudOrientation,
    val chipLabel: String,
    val modeTitle: String,
    val modeSubtitle: String,
    val explanation: String,
    val autoSwitchNote: String,
    val screenSizeDpLabel: String,
    val hudSizeDpLabel: String,
    val hudPositionDpLabel: String
)

object HudPositioningEngine {

    const val DEFAULT_PORTRAIT_X = 0
    const val DEFAULT_PORTRAIT_Y = 180
    const val DEFAULT_PORTRAIT_WIDTH_PX = 850
    const val DEFAULT_PORTRAIT_HEIGHT_PX = 130

    const val MIN_HUD_SIZE_DP = 30f
    private const val MIN_WIDTH_DP = 100f
    private const val MIN_HEIGHT_DP = MIN_HUD_SIZE_DP
    private const val DEFAULT_LANDSCAPE_MIN_WIDTH_DP = 240f
    private const val DEFAULT_LANDSCAPE_MAX_WIDTH_DP = 440f
    private const val DEFAULT_LANDSCAPE_HEIGHT_DP = 52f
    private const val DEFAULT_LANDSCAPE_TOP_MARGIN_DP = 12f

    fun computeMinBackdropHeightPx(prefs: UserPreferences, density: Float): Int {
        return 0
    }

    fun computeMinBackdropHeightPx(
        prefs: UserPreferences,
        displayMetrics: android.util.DisplayMetrics
    ): Int {
        return 0
    }

    /**
     * Returns bounds only when they were calculated from valid metrics for the requested
     * orientation. In particular, callers must not pass dimensions swapped from another
     * orientation and treat them as observed safe geometry.
     */
    fun resolveBoundsForObservedGeometry(
        profile: HudOverlayProfile,
        geometry: HudDisplayGeometry,
        orientation: HudOrientation,
        minBackdropHeightPx: Int = 0
    ): HudResolvedBounds? {
        if (!hasValidObservedGeometry(geometry, orientation)) return null

        val bounds = resolveBounds(profile, geometry, minBackdropHeightPx)
        val constraints = bounds.constraints
        val constraintsAreValid = constraints.minX <= constraints.maxX &&
            constraints.minY <= constraints.maxY &&
            constraints.minWidthPx <= constraints.maxWidthPx &&
            constraints.minHeightPx <= constraints.maxHeightPx
        val boundsAreSafe = bounds.x >= geometry.minSafeX &&
            bounds.y >= 0 &&
            bounds.x + bounds.widthPx <= geometry.maxSafeRight &&
            bounds.y + bounds.effectiveHeightPx <= geometry.maxSafeBottom

        return bounds.takeIf { constraintsAreValid && boundsAreSafe }
    }

    fun hasValidObservedGeometry(
        geometry: HudDisplayGeometry,
        orientation: HudOrientation
    ): Boolean {
        if (geometry.orientation != orientation) return false
        if (geometry.windowWidthPx <= 0 || geometry.windowHeightPx <= 0) return false
        if (!geometry.density.isFinite() || geometry.density <= 0f) return false

        val insets = listOf(
            geometry.cutoutLeftPx, geometry.cutoutTopPx, geometry.cutoutRightPx, geometry.cutoutBottomPx,
            geometry.navLeftPx, geometry.navTopPx, geometry.navRightPx, geometry.navBottomPx,
            geometry.statusTopPx
        )
        if (insets.any { it < 0 }) return false

        val leftInsets = maxOf(geometry.cutoutLeftPx, geometry.navLeftPx)
        val rightInsets = maxOf(geometry.cutoutRightPx, geometry.navRightPx)
        val topInsets = maxOf(geometry.cutoutTopPx, geometry.navTopPx, geometry.statusTopPx)
        val bottomInsets = maxOf(geometry.cutoutBottomPx, geometry.navBottomPx)
        if (leftInsets > geometry.windowWidthPx || rightInsets > geometry.windowWidthPx ||
            topInsets > geometry.windowHeightPx || bottomInsets > geometry.windowHeightPx ||
            leftInsets + rightInsets >= geometry.windowWidthPx ||
            topInsets + bottomInsets >= geometry.windowHeightPx
        ) return false

        return geometry.minSafeX in 0 until geometry.windowWidthPx &&
            geometry.maxSafeRight in 1..geometry.windowWidthPx &&
            geometry.minSafeX < geometry.maxSafeRight &&
            geometry.safeTopInsetPx in 0 until geometry.windowHeightPx &&
            geometry.maxSafeBottom in 1..geometry.windowHeightPx &&
            geometry.safeTopInsetPx < geometry.maxSafeBottom
    }

    fun computeConstraints(
        geometry: HudDisplayGeometry,
        currentWidthPx: Int,
        currentEffectiveHeightPx: Int,
        minBackdropHeightPx: Int = 0
    ): HudBoundsConstraints {
        val safeDensity = geometry.density.coerceAtLeast(0.75f)
        val maxWidthPx = geometry.safeWidthPx.coerceAtLeast(1)
        val minWidthPx = minOf(kotlin.math.round(MIN_WIDTH_DP * safeDensity).toInt().coerceAtLeast(1), maxWidthPx)

        val maxHeightPx = geometry.usableHeightForClampingPx.coerceAtLeast(1)
        val baseMinHeightPx = minOf(kotlin.math.round(MIN_HEIGHT_DP * safeDensity).toInt().coerceAtLeast(1), maxHeightPx)
        val minHeightPx = maxOf(baseMinHeightPx, minBackdropHeightPx).coerceAtMost(maxHeightPx)

        val clampedW = currentWidthPx.coerceIn(minWidthPx, maxWidthPx)
        val clampedH = currentEffectiveHeightPx.coerceIn(minHeightPx, maxHeightPx)

        val minX = geometry.minSafeX
        val maxX = (geometry.maxSafeRight - clampedW).coerceAtLeast(minX)
        val minY = 0
        val maxY = (geometry.maxSafeBottom - clampedH).coerceAtLeast(minY)

        return HudBoundsConstraints(
            minX = minX,
            maxX = maxX,
            minY = minY,
            maxY = maxY,
            minWidthPx = minWidthPx,
            maxWidthPx = maxWidthPx,
            minHeightPx = minHeightPx,
            maxHeightPx = maxHeightPx,
            minSafeRightPx = geometry.maxSafeRight,
            maxSafeBottomPx = geometry.maxSafeBottom
        )
    }

    fun resolveBounds(
        profile: HudOverlayProfile,
        geometry: HudDisplayGeometry,
        minBackdropHeightPx: Int = 0
    ): HudResolvedBounds {
        val safeDensity = geometry.density.coerceAtLeast(0.75f)
        val maxWidthPx = geometry.safeWidthPx.coerceAtLeast(1)
        val minWidthPx = minOf(kotlin.math.round(MIN_WIDTH_DP * safeDensity).toInt().coerceAtLeast(1), maxWidthPx)
        val resolvedWidth = profile.widthPx.coerceIn(minWidthPx, maxWidthPx)

        val maxHeightPx = geometry.usableHeightForClampingPx.coerceAtLeast(1)
        val baseMinHeightPx = minOf(kotlin.math.round(MIN_HEIGHT_DP * safeDensity).toInt().coerceAtLeast(1), maxHeightPx)
        val resolvedHeight = profile.heightPx.coerceIn(baseMinHeightPx, maxHeightPx)
        val effectiveHeight = maxOf(resolvedHeight, minBackdropHeightPx)
            .coerceIn(baseMinHeightPx, maxHeightPx)

        val constraints = computeConstraints(
            geometry = geometry,
            currentWidthPx = resolvedWidth,
            currentEffectiveHeightPx = effectiveHeight,
            minBackdropHeightPx = minBackdropHeightPx
        )

        val resolvedX = profile.x.coerceIn(constraints.minX, constraints.maxX)
        val resolvedY = profile.y.coerceIn(constraints.minY, constraints.maxY)

        return HudResolvedBounds(
            x = resolvedX,
            y = resolvedY,
            widthPx = resolvedWidth,
            heightPx = resolvedHeight,
            effectiveHeightPx = effectiveHeight,
            constraints = constraints
        )
    }

    fun createDefaultLandscapeProfile(
        geometry: HudDisplayGeometry,
        minBackdropHeightPx: Int = 0
    ): HudOverlayProfile {
        val safeDensity = geometry.density.coerceAtLeast(0.75f)
        val safeWidthDp = geometry.safeWidthPx / safeDensity
        val maxSafeWidthDp = (safeWidthDp - 16f).coerceAtLeast(140f)
        val targetWidthDp = (safeWidthDp * 0.56f)
            .coerceIn(DEFAULT_LANDSCAPE_MIN_WIDTH_DP, DEFAULT_LANDSCAPE_MAX_WIDTH_DP)
            .coerceAtMost(maxSafeWidthDp)

        val maxWidthPx = geometry.safeWidthPx.coerceAtLeast(1)
        val minWidthPx = minOf(
            kotlin.math.round(MIN_WIDTH_DP * safeDensity).toInt().coerceAtLeast(1),
            maxWidthPx
        )
        val widthPx = kotlin.math.round(targetWidthDp * safeDensity).toInt()
            .coerceIn(minWidthPx, maxWidthPx)

        val safeHeightBelowTopDp = geometry.safeHeightBelowTopInsetPx / safeDensity
        val targetHeightDp = DEFAULT_LANDSCAPE_HEIGHT_DP
            .coerceAtMost((safeHeightBelowTopDp * 0.30f).coerceAtLeast(40f))
        val rawHeightPx = kotlin.math.round(targetHeightDp * safeDensity).toInt()

        val maxAllowedHeightPx = geometry.usableHeightForClampingPx.coerceAtLeast(1)
        val minHeightPx = minOf(
            kotlin.math.round(MIN_HEIGHT_DP * safeDensity).toInt().coerceAtLeast(1),
            maxAllowedHeightPx
        )
        val heightPx = maxOf(rawHeightPx, minBackdropHeightPx).coerceIn(minHeightPx, maxAllowedHeightPx)

        val minX = geometry.minSafeX
        val maxX = (geometry.maxSafeRight - widthPx).coerceAtLeast(minX)
        val centeredX = (geometry.minSafeX + (geometry.safeWidthPx - widthPx) / 2)
            .coerceIn(minX, maxX)

        val topMarginPx = kotlin.math.round(DEFAULT_LANDSCAPE_TOP_MARGIN_DP * safeDensity).toInt()
        val maxY = (geometry.maxSafeBottom - heightPx).coerceAtLeast(0)
        val minSafeTopY = geometry.safeTopInsetPx.coerceAtMost(maxY)
        val safeY = (geometry.safeTopInsetPx + topMarginPx).coerceIn(minSafeTopY, maxY)

        return HudOverlayProfile(
            x = centeredX,
            y = safeY,
            widthPx = widthPx,
            heightPx = heightPx
        )
    }

    fun computeCenteredProfile(
        widthPx: Int,
        heightPx: Int,
        geometry: HudDisplayGeometry,
        minBackdropHeightPx: Int = 0
    ): HudOverlayProfile {
        val preResolved = resolveBounds(
            profile = HudOverlayProfile(0, 0, widthPx, heightPx),
            geometry = geometry,
            minBackdropHeightPx = minBackdropHeightPx
        )
        val minX = geometry.minSafeX
        val maxX = (geometry.maxSafeRight - preResolved.widthPx).coerceAtLeast(minX)
        val centeredX = (geometry.minSafeX + (geometry.safeWidthPx - preResolved.widthPx) / 2)
            .coerceIn(minX, maxX)

        val maxY = (geometry.maxSafeBottom - preResolved.effectiveHeightPx).coerceAtLeast(0)
        val minSafeTopY = geometry.safeTopInsetPx.coerceAtMost(maxY)
        val safeY = (geometry.safeTopInsetPx + kotlin.math.round(geometry.safeHeightBelowTopInsetPx * 0.14f).toInt())
            .coerceIn(minSafeTopY, maxY)

        return HudOverlayProfile(
            x = centeredX,
            y = safeY,
            widthPx = preResolved.widthPx,
            heightPx = preResolved.heightPx
        )
    }

    fun defaultPlaceholderForGeometry(geometry: HudDisplayGeometry): HudOverlayProfile {
        return if (geometry.orientation == HudOrientation.LANDSCAPE) {
            createDefaultLandscapeProfile(geometry)
        } else {
            val resolved = resolveBounds(
                HudOverlayProfile(
                    x = DEFAULT_PORTRAIT_X,
                    y = DEFAULT_PORTRAIT_Y,
                    widthPx = DEFAULT_PORTRAIT_WIDTH_PX,
                    heightPx = DEFAULT_PORTRAIT_HEIGHT_PX
                ),
                geometry
            )
            HudOverlayProfile(resolved.x, resolved.y, resolved.widthPx, resolved.heightPx)
        }
    }

    fun buildOrientationInfoSnapshot(
        orientation: HudOrientation,
        geometry: HudDisplayGeometry,
        resolvedBounds: HudResolvedBounds
    ): HudOrientationInfoSnapshot {
        val safeDensity = geometry.density.coerceAtLeast(0.75f)
        val isLandscape = orientation == HudOrientation.LANDSCAPE
        val orientationName = if (isLandscape) "Landscape" else "Portrait"
        val screenWDp = (geometry.windowWidthPx / safeDensity).roundToInt()
        val screenHDp = (geometry.windowHeightPx / safeDensity).roundToInt()
        val hudWDp = (resolvedBounds.widthPx / safeDensity).roundToInt()
        val hudHDp = (resolvedBounds.heightPx / safeDensity).roundToInt()
        val hudXDp = (resolvedBounds.x / safeDensity).roundToInt()
        val hudYDp = (resolvedBounds.y / safeDensity).roundToInt()

        return HudOrientationInfoSnapshot(
            orientation = orientation,
            chipLabel = "HUD • $orientationName",
            modeTitle = "$orientationName HUD Profile",
            modeSubtitle = if (isLandscape) "Horizontal / Wide layout" else "Vertical layout",
            explanation = "LyricBar saves separate floating lyrics size and position settings for Portrait and Landscape orientations. Adjustments made now apply only to your $orientationName profile.",
            autoSwitchNote = "Rotating your device or resizing its window switches profiles automatically and keeps the overlay within safe display bounds.",
            screenSizeDpLabel = "$screenWDp × $screenHDp dp",
            hudSizeDpLabel = "$hudWDp × $hudHDp dp",
            hudPositionDpLabel = "X: $hudXDp dp • Y: $hudYDp dp"
        )
    }
}

object HudDisplayMetricsProvider {

    private val observedGeometryByOrientation = mutableMapOf<HudOrientation, HudDisplayGeometry>()
    private var observedDisplaySizeKey: Pair<Int, Int>? = null
    private var observedDensity: Float? = null

    /** Returns a previously measured geometry only; it never synthesizes another orientation. */
    @Synchronized
    fun getObservedGeometry(orientation: HudOrientation): HudDisplayGeometry? {
        return observedGeometryByOrientation[orientation]?.takeIf {
            HudPositioningEngine.hasValidObservedGeometry(it, orientation)
        }
    }

    @Synchronized
    private fun rememberObservedGeometry(geometry: HudDisplayGeometry) {
        val sizeKey = minOf(geometry.windowWidthPx, geometry.windowHeightPx) to
            maxOf(geometry.windowWidthPx, geometry.windowHeightPx)
        if (observedDisplaySizeKey != null && observedDisplaySizeKey != sizeKey ||
            observedDensity != null && observedDensity != geometry.density
        ) {
            observedGeometryByOrientation.clear()
        }

        val priorSameOrientation = observedGeometryByOrientation[geometry.orientation]
        if (priorSameOrientation != null && priorSameOrientation != geometry) {
            // A metrics or inset change in a measured orientation invalidates the other sample.
            observedGeometryByOrientation.remove(
                if (geometry.orientation == HudOrientation.PORTRAIT) HudOrientation.LANDSCAPE
                else HudOrientation.PORTRAIT
            )
        }
        observedDisplaySizeKey = sizeKey
        observedDensity = geometry.density
        if (HudPositioningEngine.hasValidObservedGeometry(geometry, geometry.orientation)) {
            observedGeometryByOrientation[geometry.orientation] = geometry
        }
    }

    fun getOverlayDisplayGeometry(
        context: Context,
        windowManager: WindowManager? = null,
        rootWindowInsets: WindowInsets? = null
    ): HudDisplayGeometry {
        val wm = windowManager ?: (context.applicationContext.getSystemService(Context.WINDOW_SERVICE) as WindowManager)
        val dm = context.resources.displayMetrics
        val density = dm.density.coerceAtLeast(0.75f)

        var windowWidthPx = dm.widthPixels.coerceAtLeast(1)
        var windowHeightPx = dm.heightPixels.coerceAtLeast(1)

        var cutoutLeft = 0
        var cutoutTop = 0
        var cutoutRight = 0
        var cutoutBottom = 0

        var navLeft = 0
        var navTop = 0
        var navRight = 0
        var navBottom = 0

        var statusTop = 0

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            try {
                val metrics = wm.currentWindowMetrics
                val bounds = metrics.bounds
                if (bounds.width() > 0 && bounds.height() > 0) {
                    windowWidthPx = bounds.width()
                    windowHeightPx = bounds.height()
                }
                val insets = metrics.windowInsets
                val cutout = insets.getInsetsIgnoringVisibility(WindowInsets.Type.displayCutout())
                val nav = insets.getInsetsIgnoringVisibility(WindowInsets.Type.navigationBars())
                val status = insets.getInsetsIgnoringVisibility(WindowInsets.Type.statusBars())

                cutoutLeft = cutout.left
                cutoutTop = cutout.top
                cutoutRight = cutout.right
                cutoutBottom = cutout.bottom

                navLeft = nav.left
                navTop = nav.top
                navRight = nav.right
                navBottom = nav.bottom

                statusTop = status.top
            } catch (_: Throwable) {
                readLegacyDisplayDimensions(wm, dm).let { (w, h, navL, navR, navB) ->
                    windowWidthPx = w
                    windowHeightPx = h
                    navLeft = maxOf(navLeft, navL)
                    navRight = maxOf(navRight, navR)
                    navBottom = maxOf(navBottom, navB)
                }
            }
        } else {
            readLegacyDisplayDimensions(wm, dm).let { (w, h, navL, navR, navB) ->
                windowWidthPx = w
                windowHeightPx = h
                navLeft = navL
                navRight = navR
                navBottom = navB
            }
        }

        // Merge any attached WindowInsets via WindowInsetsCompat (covers API 26-29 status/nav/cutouts and dynamic updates)
        if (rootWindowInsets != null) {
            val compat = WindowInsetsCompat.toWindowInsetsCompat(rootWindowInsets)
            val cutout = compat.getInsetsIgnoringVisibility(WindowInsetsCompat.Type.displayCutout())
            val nav = compat.getInsetsIgnoringVisibility(WindowInsetsCompat.Type.navigationBars())
            val status = compat.getInsetsIgnoringVisibility(WindowInsetsCompat.Type.statusBars())
            cutoutLeft = maxOf(cutoutLeft, cutout.left)
            cutoutTop = maxOf(cutoutTop, cutout.top)
            cutoutRight = maxOf(cutoutRight, cutout.right)
            cutoutBottom = maxOf(cutoutBottom, cutout.bottom)
            navLeft = maxOf(navLeft, nav.left)
            navTop = maxOf(navTop, nav.top)
            navRight = maxOf(navRight, nav.right)
            navBottom = maxOf(navBottom, nav.bottom)
            statusTop = maxOf(statusTop, status.top)
        }

        val geometry = HudDisplayGeometry(
            windowWidthPx = windowWidthPx,
            windowHeightPx = windowHeightPx,
            density = density,
            cutoutLeftPx = cutoutLeft,
            cutoutTopPx = cutoutTop,
            cutoutRightPx = cutoutRight,
            cutoutBottomPx = cutoutBottom,
            navLeftPx = navLeft,
            navTopPx = navTop,
            navRightPx = navRight,
            navBottomPx = navBottom,
            statusTopPx = statusTop
        )
        rememberObservedGeometry(geometry)
        return geometry
    }

    @Suppress("DEPRECATION")
    private fun readLegacyDisplayDimensions(
        wm: WindowManager,
        dm: android.util.DisplayMetrics
    ): LegacyDisplayMetrics {
        val realSize = Point()
        val usableSize = Point()
        var width = dm.widthPixels.coerceAtLeast(1)
        var height = dm.heightPixels.coerceAtLeast(1)
        var navLeft = 0
        var navRight = 0
        var navBottom = 0

        try {
            val display = wm.defaultDisplay
            if (display != null) {
                display.getRealSize(realSize)
                display.getSize(usableSize)
                if (realSize.x > 0 && realSize.y > 0) {
                    width = realSize.x
                    height = realSize.y
                    if (usableSize.x in 1 until realSize.x) {
                        navRight = realSize.x - usableSize.x
                    }
                    if (usableSize.y in 1 until realSize.y) {
                        navBottom = realSize.y - usableSize.y
                    }
                }
            }
        } catch (_: Throwable) {}

        return LegacyDisplayMetrics(
            width = width,
            height = height,
            navLeft = navLeft,
            navRight = navRight,
            navBottom = navBottom
        )
    }

    private data class LegacyDisplayMetrics(
        val width: Int,
        val height: Int,
        val navLeft: Int,
        val navRight: Int,
        val navBottom: Int
    )
}
