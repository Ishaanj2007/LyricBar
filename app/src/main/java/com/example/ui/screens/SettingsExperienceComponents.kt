package com.example.ui.screens

import android.os.Build
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForwardIos
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.AspectRatio
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.StayCurrentLandscape
import androidx.compose.material.icons.filled.StayCurrentPortrait
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.PopupProperties
import com.example.data.preferences.HudBackdropStyle
import com.example.data.preferences.HudVisualPreset
import com.example.data.preferences.OverlayAnimationStyle
import com.example.data.preferences.UserPreferences
import com.example.service.HudOrientation
import com.example.service.HudOverlayProfile
import com.example.ui.components.HudVisualSpecs
import com.example.ui.components.LocalHazeState
import com.example.ui.components.TonalSurface
import com.example.ui.components.clipToShape
import dev.chrisbanes.haze.HazeStyle
import dev.chrisbanes.haze.HazeTint
import dev.chrisbanes.haze.hazeEffect
import kotlin.math.ceil
import kotlin.math.roundToInt

internal val SETTINGS_PAGE_HORIZONTAL_PADDING = 14.dp

@Composable
internal fun SettingsDestinationScaffold(
    title: String,
    subtitle: String,
    hasBottomNavPill: Boolean,
    scrollState: androidx.compose.foundation.ScrollState,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    headerAction: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    // Transparent root keeps MainActivity's shared ambient background & Haze source visible behind content.
    Box(
        modifier = modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.statusBars.union(WindowInsets.displayCutout)),
        contentAlignment = Alignment.TopCenter
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 760.dp)
                .padding(horizontal = SETTINGS_PAGE_HORIZONTAL_PADDING)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 58.dp)
                    .padding(top = 4.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                IconButton(onClick = onBack, modifier = Modifier.size(44.dp)) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "Back",
                        tint = MaterialTheme.colorScheme.onSurface
                    )
                }
                Column(Modifier.weight(1f)) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (headerAction != null) {
                    headerAction()
                }
            }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .verticalScroll(scrollState)
                    .padding(top = 4.dp, bottom = if (hasBottomNavPill) 112.dp else 20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                content = content
            )
        }
    }
}

@Composable
internal fun SettingsNavigationRow(
    title: String,
    description: String,
    summary: String? = null,
    icon: ImageVector = Icons.Default.AspectRatio,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    testTag: String
) {
    TonalSurface(
        modifier = modifier
            .fillMaxWidth()
            .testTag(testTag)
            .clickable(role = Role.Button, onClick = onClick),
        shape = RoundedCornerShape(16.dp),
        backgroundAlpha = 0.42f,
        borderWidth = 0.75.dp
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 66.dp)
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.13f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp)
                )
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (!summary.isNullOrBlank()) {
                Text(
                    text = summary,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Icon(
                imageVector = Icons.AutoMirrored.Filled.ArrowForwardIos,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(14.dp)
            )
        }
    }
}

@Composable
internal fun HudOrientationProfileSelector(
    selectedOrientation: HudOrientation,
    physicalOrientation: HudOrientation,
    onSelect: (HudOrientation) -> Unit,
    modifier: Modifier = Modifier,
    testTag: String = "hud_orientation_profile_selector"
) {
    var expanded by remember { mutableStateOf(false) }
    val icon = if (selectedOrientation == HudOrientation.LANDSCAPE) {
        Icons.Default.StayCurrentLandscape
    } else {
        Icons.Default.StayCurrentPortrait
    }
    Box(modifier = modifier) {
        Surface(
            onClick = { expanded = true },
            modifier = Modifier
                .heightIn(min = 38.dp)
                .testTag(testTag),
            shape = CircleShape,
            color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.56f),
            border = BorderStroke(0.75.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.48f))
        ) {
            Row(
                Modifier.padding(start = 11.dp, end = 6.dp, top = 7.dp, bottom = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Icon(icon, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(16.dp))
                Text(
                    text = if (selectedOrientation == HudOrientation.LANDSCAPE) "Landscape" else "Portrait",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1
                )
                Icon(
                    imageVector = Icons.Default.ArrowDropDown,
                    contentDescription = "Select HUD orientation profile",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            properties = PopupProperties(focusable = true)
        ) {
            HudOrientation.entries.forEach { orientation ->
                val label = if (orientation == HudOrientation.LANDSCAPE) "Landscape" else "Portrait"
                val isSelected = orientation == selectedOrientation
                DropdownMenuItem(
                    text = {
                        Text(
                            text = if (orientation == physicalOrientation) "$label · Current" else label,
                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                        )
                    },
                    leadingIcon = {
                        Icon(
                            if (orientation == HudOrientation.LANDSCAPE) Icons.Default.StayCurrentLandscape else Icons.Default.StayCurrentPortrait,
                            contentDescription = null,
                            tint = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    },
                    onClick = {
                        expanded = false
                        onSelect(orientation)
                    },
                    modifier = Modifier.testTag("hud_orientation_option_${orientation.name.lowercase()}")
                )
            }
        }
    }
}

@Composable
internal fun HudSettingsPreview(
    preferences: UserPreferences,
    previewIndex: Int,
    preset: HudVisualPreset?,
    previewLyricsFontFamily: FontFamily,
    previewTextAlign: TextAlign,
    isVisible: Boolean,
    previewProfile: HudOverlayProfile?,
    availableWidthPx: Int?,
    density: Float,
    onPositioned: (Float, Float) -> Unit,
    modifier: Modifier = Modifier
) {
    val sampleLines = remember {
        listOf("Stay for the song", "Until the morning", "When the lights come on")
    }
    val safeIndex = previewIndex.mod(sampleLines.size)
    val activeLine = sampleLines[safeIndex]
    val previousLine = if (safeIndex == 0) "Hold me close" else sampleLines[(safeIndex - 1).mod(sampleLines.size)]
    val nextLine = sampleLines[(safeIndex + 1).mod(sampleLines.size)]

    val backdropEnabled = preferences.hudBackdropEnabled
    val frosted = backdropEnabled && preferences.hudBackdropStyle == HudBackdropStyle.FROSTED
    val animStyle = preferences.animationStyle
    val isKaraoke = preset == HudVisualPreset.KARAOKE || animStyle == OverlayAnimationStyle.KARAOKE.name
    val isTypewriter = animStyle == OverlayAnimationStyle.TYPEWRITER.name
    val isBlurReveal = animStyle == OverlayAnimationStyle.BLUR_REVEAL.name
    val isInstant = animStyle == OverlayAnimationStyle.INSTANT.name
    val isSmoothSlide = animStyle == OverlayAnimationStyle.SMOOTH_SLIDE.name || isKaraoke

    val radius = preferences.hudBackdropCornerRadiusDp.coerceIn(0, 32).dp
    val shape = RoundedCornerShape(radius)
    val startPadding = if (preferences.hudBackdropAdvancedPadding) preferences.hudBackdropLeftPaddingDp else preferences.hudBackdropHorizontalPaddingDp
    val endPadding = if (preferences.hudBackdropAdvancedPadding) preferences.hudBackdropRightPaddingDp else preferences.hudBackdropHorizontalPaddingDp
    val topPadding = if (preferences.hudBackdropAdvancedPadding) preferences.hudBackdropTopPaddingDp else preferences.hudBackdropVerticalPaddingDp
    val bottomPadding = if (preferences.hudBackdropAdvancedPadding) preferences.hudBackdropBottomPaddingDp else preferences.hudBackdropVerticalPaddingDp

    val effectiveTextOpacity = preferences.overlayTextOpacity.coerceIn(0.15f, 1f)
    val activeColor = Color(preferences.hudActiveLyricColor).copy(alpha = effectiveTextOpacity)
    val inactiveColor = Color(preferences.hudInactiveLyricColor).copy(alpha = effectiveTextOpacity * 0.62f)
    val ink = if (backdropEnabled && preferences.hudBackdropStyle == HudBackdropStyle.WHITE) Color.Black else Color.White
    val shadow = if (frosted && preferences.glassFinishEnabled && preferences.glassShadowEnabled) {
        (preferences.glassShadowIntensity.coerceIn(0, 100) / 100f * 7f).dp
    } else 0.dp
    val lyricShadow = when {
        isKaraoke && preferences.karaokeEnhancedGlow && !preferences.hudDynamicAccentEnabled -> Shadow(
            color = activeColor.copy(alpha = 0.42f), offset = Offset.Zero, blurRadius = density * 5f
        )
        preferences.textShadowEnabled -> Shadow(
            color = Color.Black.copy(alpha = 0.30f), offset = Offset(0f, density), blurRadius = density * 2f
        )
        else -> null
    }
    val previewWidthFraction = if (previewProfile != null && (availableWidthPx ?: 0) > 0) {
        (previewProfile.widthPx.toFloat() / availableWidthPx!!.toFloat()).coerceIn(0.62f, 1f)
    } else 1f
    val previewHeight = if (previewProfile != null && density > 0f) {
        (previewProfile.heightPx / density).coerceIn(68f, 118f).dp
    } else 86.dp

    val karaokeProgress = remember { Animatable(0f) }
    val typewriterProgress = remember { Animatable(1f) }
    val blurRevealProgress = remember { Animatable(1f) }

    LaunchedEffect(previewIndex, animStyle, isKaraoke, isVisible, preferences.karaokeGlowSpeed, preferences.typewriterSpeed, preferences.blurRevealSpeed) {
        if (!isVisible) return@LaunchedEffect
        if (isKaraoke) {
            val durationMs = (2_400f / preferences.karaokeGlowSpeed.coerceIn(0.5f, 1.5f)).roundToInt()
            karaokeProgress.snapTo(0f)
            karaokeProgress.animateTo(1f, animationSpec = tween(durationMs))
        } else {
            karaokeProgress.snapTo(1f)
        }
        if (isTypewriter) {
            val durationMs = (1_400f / preferences.typewriterSpeed.coerceIn(0.4f, 2.0f)).roundToInt()
            typewriterProgress.snapTo(0f)
            typewriterProgress.animateTo(1f, animationSpec = tween(durationMs))
        } else {
            typewriterProgress.snapTo(1f)
        }
        if (isBlurReveal) {
            val durationMs = (650f / preferences.blurRevealSpeed.coerceIn(0.5f, 1.5f)).roundToInt()
            blurRevealProgress.snapTo(0f)
            blurRevealProgress.animateTo(1f, animationSpec = tween(durationMs, easing = FastOutSlowInEasing))
        } else {
            blurRevealProgress.snapTo(1f)
        }
    }

    val hazeState = LocalHazeState.current
    val backdropModifier = when {
        // When No Backdrop is selected, draw no background fill and no fake translucent card.
        !backdropEnabled -> Modifier
        preferences.hudBackdropStyle == HudBackdropStyle.BLACK -> Modifier
            .clip(shape)
            .background(Color.Black.copy(alpha = preferences.hudBackdropOpacity.coerceIn(0f, 1f)))
        preferences.hudBackdropStyle == HudBackdropStyle.WHITE -> Modifier
            .clip(shape)
            .background(Color.White.copy(alpha = preferences.hudBackdropOpacity.coerceIn(0f, 1f)))
        frosted && hazeState != null -> Modifier
            .shadow(shadow, shape, clip = false)
            .clip(shape)
            .hazeEffect(
                state = hazeState,
                style = HazeStyle(
                    backgroundColor = Color.Transparent,
                    tint = HazeTint(Color.Black.copy(alpha = 0.22f)),
                    blurRadius = preferences.hudBlurIntensityDp.coerceIn(8, 36).dp,
                    noiseFactor = 0.04f
                )
            )
            .clipToShape(shape)
        else -> Modifier
            .shadow(shadow, shape, clip = false)
            .clip(shape)
            .background(Color.Black.copy(alpha = 0.28f))
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth(previewWidthFraction)
                .heightIn(min = previewHeight)
                .then(backdropModifier)
                .drawBehind {
                    if (frosted && preferences.glassFinishEnabled && preferences.glassRefractionEnabled && preferences.glassRefractionIntensity > 0) {
                        val profile = HudVisualSpecs.computeRefractionProfile(preferences.glassRefractionIntensity)
                        val grey = HudVisualSpecs.REFRACTION_GREY_CHANNEL
                        val greyColor = Color(grey, grey, grey)
                        val topEdgeDepth = HudVisualSpecs.REFRACTION_TOP_DEPTH_DP.dp.toPx()
                            .coerceAtMost(size.height * HudVisualSpecs.REFRACTION_TOP_DEPTH_MAX_RATIO)
                            .coerceAtLeast(1f)
                        val bottomEdgeDepth = HudVisualSpecs.REFRACTION_BOTTOM_DEPTH_DP.dp.toPx()
                            .coerceAtMost(size.height * HudVisualSpecs.REFRACTION_BOTTOM_DEPTH_MAX_RATIO)
                            .coerceAtLeast(1f)
                        drawRect(
                            brush = Brush.verticalGradient(
                                0f to greyColor.copy(alpha = profile.topPeakAlpha / 255f),
                                0.34f to greyColor.copy(alpha = profile.topSoftAlpha / 255f),
                                0.70f to greyColor.copy(alpha = profile.topTailAlpha / 255f),
                                1f to Color.Transparent,
                                startY = 0f,
                                endY = topEdgeDepth
                            ),
                            size = androidx.compose.ui.geometry.Size(size.width, topEdgeDepth)
                        )
                        drawRect(
                            brush = Brush.verticalGradient(
                                0f to Color.Transparent,
                                0.30f to greyColor.copy(alpha = profile.bottomTailAlpha / 255f),
                                0.66f to greyColor.copy(alpha = profile.bottomSoftAlpha / 255f),
                                1f to greyColor.copy(alpha = profile.bottomPeakAlpha / 255f),
                                startY = size.height - bottomEdgeDepth,
                                endY = size.height
                            ),
                            topLeft = Offset(0f, size.height - bottomEdgeDepth),
                            size = androidx.compose.ui.geometry.Size(size.width, bottomEdgeDepth)
                        )
                    }
                    if (frosted && preferences.glassFinishEnabled && preferences.glassRimEnabled && preferences.glassRimIntensity > 0) {
                        val rimAlpha = preferences.glassRimIntensity.coerceIn(0, 100) / 100f * 0.24f
                        drawRoundRect(
                            brush = Brush.verticalGradient(
                                listOf(
                                    Color.White.copy(alpha = rimAlpha),
                                    Color.White.copy(alpha = rimAlpha * 0.22f),
                                    Color(0xFFD2E6FF).copy(alpha = rimAlpha * 0.45f)
                                )
                            ),
                            cornerRadius = androidx.compose.ui.geometry.CornerRadius(radius.toPx(), radius.toPx()),
                            style = androidx.compose.ui.graphics.drawscope.Stroke(width = 1.dp.toPx())
                        )
                    }
                }
                .onGloballyPositioned { coordinates ->
                    val bounds = coordinates.boundsInRoot()
                    onPositioned(bounds.top, bounds.bottom)
                }
                .testTag("settings_hud_preview"),
            contentAlignment = Alignment.Center
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(
                        start = startPadding.dp,
                        top = (topPadding + 2).dp,
                        end = endPadding.dp,
                        bottom = (bottomPadding + 2).dp
                    ),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = previousLine,
                    modifier = Modifier.fillMaxWidth(),
                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = previewLyricsFontFamily),
                    color = inactiveColor,
                    textAlign = previewTextAlign,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                AnimatedContent(
                    targetState = activeLine,
                    transitionSpec = {
                        when {
                            isInstant || isTypewriter -> EnterTransition.None togetherWith ExitTransition.None
                            isSmoothSlide -> {
                                val enter = slideInVertically(tween(340)) { it / 3 } + fadeIn(tween(280))
                                val exit = slideOutVertically(tween(240)) { -it / 4 } + fadeOut(tween(240))
                                enter togetherWith exit
                            }
                            else -> fadeIn(tween(280)) togetherWith fadeOut(tween(220))
                        }
                    },
                    label = "settings_sample_lyric"
                ) { line ->
                    val displayText = when {
                        isKaraoke -> karaokeText(line, activeColor, ink.copy(alpha = 0.35f), karaokeProgress.value)
                        isTypewriter -> AnnotatedString(typewriterSlice(line, typewriterProgress.value))
                        else -> AnnotatedString(line)
                    }
                    val revealModifier = if (isBlurReveal) {
                        val p = blurRevealProgress.value.coerceIn(0f, 1f)
                        val blurDp = ((1f - p) * 10f).dp
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && blurDp > 0.2.dp) {
                            Modifier.blur(blurDp).graphicsLayer { alpha = 0.35f + p * 0.65f }
                        } else {
                            Modifier.graphicsLayer {
                                alpha = 0.25f + p * 0.75f
                                val s = 0.96f + p * 0.04f
                                scaleX = s
                                scaleY = s
                            }
                        }
                    } else {
                        Modifier
                    }
                    Text(
                        text = displayText,
                        modifier = Modifier
                            .fillMaxWidth()
                            .then(revealModifier),
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontFamily = previewLyricsFontFamily,
                            fontSize = preferences.overlayTextSizeSp.sp,
                            lineHeight = (preferences.overlayTextSizeSp * 1.24f).sp,
                            fontWeight = if (preferences.hudBoldLyrics) FontWeight.Bold else FontWeight.Medium,
                            shadow = lyricShadow
                        ),
                        color = activeColor,
                        textAlign = previewTextAlign,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Text(
                    text = nextLine,
                    modifier = Modifier.fillMaxWidth(),
                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = previewLyricsFontFamily),
                    color = inactiveColor,
                    textAlign = previewTextAlign,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        Text(
            text = "Sample preview · Live blur may differ",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.68f),
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 4.dp)
        )
    }
}

private fun karaokeText(text: String, active: Color, inactive: Color, progress: Float): AnnotatedString {
    val words = text.split(' ')
    val activeCount = ceil(words.size * progress.coerceIn(0f, 1f)).toInt().coerceIn(0, words.size)
    return buildAnnotatedString {
        words.forEachIndexed { index, word ->
            if (index > 0) append(" ")
            withStyle(SpanStyle(color = if (index < activeCount) active else inactive)) { append(word) }
        }
    }
}

internal fun typewriterSlice(text: String, progress: Float): String {
    if (text.isEmpty()) return text
    val visibleCount = ceil(text.length * progress.coerceIn(0f, 1f)).toInt().coerceIn(0, text.length)
    return text.substring(0, visibleCount)
}

@Composable
internal fun HudPresetGrid(
    selectedPreset: HudVisualPreset?,
    onSelect: (HudVisualPreset) -> Unit,
    modifier: Modifier = Modifier
) {
    val fontScale = LocalDensity.current.fontScale
    BoxWithConstraints(modifier = modifier.fillMaxWidth()) {
        val useSingleColumn = maxWidth < 290.dp || fontScale > 1.35f
        val rows = if (useSingleColumn) HudVisualPreset.entries.map { listOf(it) } else HudVisualPreset.entries.chunked(2)
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            rows.forEach { row ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    row.forEach { preset ->
                        val selected = selectedPreset == preset
                        val cardShape = RoundedCornerShape(16.dp)
                        val cardModifier = Modifier
                            .weight(1f)
                            .heightIn(min = 66.dp)
                            .testTag("hud_visual_preset_${preset.name.lowercase()}")
                            .clickable(role = Role.RadioButton, onClick = { onSelect(preset) })
                        if (selected) {
                            Surface(
                                modifier = cardModifier,
                                shape = cardShape,
                                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.56f),
                                border = BorderStroke(1.25.dp, MaterialTheme.colorScheme.primary)
                            ) {
                                PresetCardContent(preset = preset, selected = true)
                            }
                        } else {
                            TonalSurface(
                                modifier = cardModifier,
                                shape = cardShape,
                                backgroundAlpha = 0.36f,
                                borderWidth = 0.75.dp
                            ) {
                                PresetCardContent(preset = preset, selected = false)
                            }
                        }
                    }
                    if (!useSingleColumn && row.size == 1) Spacer(Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun PresetCardContent(
    preset: HudVisualPreset,
    selected: Boolean
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 13.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = preset.title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = preset.description,
                style = MaterialTheme.typography.bodySmall,
                color = if (selected) {
                    MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.88f)
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                maxLines = 2
            )
        }
        if (selected) {
            Box(
                modifier = Modifier
                    .size(20.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primary),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.Check,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier.size(13.dp)
                )
            }
        }
    }
}

@Composable
internal fun HudLayoutUnavailableGeometry(
    orientation: HudOrientation,
    profile: HudOverlayProfile?,
    density: Float,
    selectedTextAlign: String,
    onTextAlign: (String) -> Unit
) {
    val profileName = if (orientation == HudOrientation.LANDSCAPE) "Landscape" else "Portrait"
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        TonalSurface(shape = RoundedCornerShape(16.dp), backgroundAlpha = 0.42f) {
            Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("$profileName profile", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface)
                Text("Size", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(profile?.let { "${(it.widthPx / density).roundToInt()} × ${(it.heightPx / density).roundToInt()} dp" } ?: "Not configured", style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface)
            }
        }
        TonalSurface(shape = RoundedCornerShape(16.dp), backgroundAlpha = 0.42f) {
            Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Lyrics Alignment", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface)
                Text("This preference applies to both orientation profiles.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("Left" to "LEFT", "Center" to "CENTER", "Right" to "RIGHT").forEach { (label, code) ->
                        FilledTonalButton(
                            onClick = { onTextAlign(code) },
                            modifier = Modifier.weight(1f),
                            contentPadding = PaddingValues(vertical = 10.dp),
                            colors = ButtonDefaults.filledTonalButtonColors(
                                containerColor = if (selectedTextAlign.equals(code, true)) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                                contentColor = if (selectedTextAlign.equals(code, true)) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        ) { Text(label) }
                    }
                }
            }
        }
        TonalSurface(shape = RoundedCornerShape(16.dp), backgroundAlpha = 0.42f) {
            Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Overlay Position", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface)
                Text("Horizontal Position (X)", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(profile?.let { "${it.x} px · ${(it.x / density).roundToInt()} dp" } ?: "Not configured", style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface)
                Text("Vertical Position (Y)", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(profile?.let { "${it.y} px · ${(it.y / density).roundToInt()} dp" } ?: "Not configured", style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface)
                Text(
                    "Position is read-only until LyricBar has valid dimensions, safe insets, and engine bounds for $profileName. Rotate to that orientation and return here to edit it.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}
