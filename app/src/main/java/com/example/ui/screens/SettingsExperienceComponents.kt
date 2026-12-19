package com.example.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AspectRatio
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.automirrored.filled.ArrowForwardIos
import androidx.compose.material.icons.filled.StayCurrentLandscape
import androidx.compose.material.icons.filled.StayCurrentPortrait
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.graphics.vector.ImageVector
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
import kotlinx.coroutines.isActive
import kotlinx.coroutines.delay
import kotlin.math.ceil

@Composable
internal fun SettingsDestinationScaffold(
    title: String,
    subtitle: String,
    hasBottomNavPill: Boolean,
    scrollState: androidx.compose.foundation.ScrollState,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .windowInsetsPadding(WindowInsets.statusBars.union(WindowInsets.displayCutout))
            .padding(horizontal = 20.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(64.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack, modifier = Modifier.size(48.dp)) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = MaterialTheme.colorScheme.onSurface)
            }
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface)
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .verticalScroll(scrollState)
                .padding(top = 8.dp, bottom = if (hasBottomNavPill) 112.dp else 20.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp),
            content = content
        )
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
    Surface(
        onClick = onClick,
        modifier = modifier.fillMaxWidth().testTag(testTag),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.72f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f))
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().height(76.dp).padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface)
                Text(description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (!summary.isNullOrBlank()) {
                Text(summary, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Icon(Icons.AutoMirrored.Filled.ArrowForwardIos, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(14.dp))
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
    var expanded by remember { androidx.compose.runtime.mutableStateOf(false) }
    val icon = if (selectedOrientation == HudOrientation.LANDSCAPE) Icons.Default.StayCurrentLandscape else Icons.Default.StayCurrentPortrait
    Box(modifier = modifier) {
        Surface(
            onClick = { expanded = true },
            modifier = Modifier.testTag(testTag),
            shape = CircleShape,
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.62f),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f))
        ) {
            Row(Modifier.padding(horizontal = 14.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(icon, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                Text("HUD · ${if (selectedOrientation == HudOrientation.LANDSCAPE) "Landscape" else "Portrait"}", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurface)
                Icon(Icons.Default.ArrowDropDown, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }, properties = PopupProperties(focusable = true)) {
            HudOrientation.entries.forEach { orientation ->
                val label = if (orientation == HudOrientation.LANDSCAPE) "Landscape" else "Portrait"
                DropdownMenuItem(
                    text = { Text(if (orientation == physicalOrientation) "$label · Current" else label) },
                    leadingIcon = {
                        Icon(
                            if (orientation == HudOrientation.LANDSCAPE) Icons.Default.StayCurrentLandscape else Icons.Default.StayCurrentPortrait,
                            contentDescription = null
                        )
                    },
                    onClick = { expanded = false; onSelect(orientation) },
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
    val sampleLines = listOf("Stay for the song", "Until the morning", "When the lights come on")
    val activeLine = sampleLines[previewIndex.mod(sampleLines.size)]
    val previousLine = if (previewIndex.mod(sampleLines.size) == 0) "Hold me close" else sampleLines[(previewIndex - 1).mod(sampleLines.size)]
    val nextLine = sampleLines[(previewIndex + 1).mod(sampleLines.size)]
    val frosted = preferences.hudBackdropStyle == HudBackdropStyle.FROSTED
    val isKaraoke = preset == HudVisualPreset.KARAOKE || preferences.animationStyle == OverlayAnimationStyle.KARAOKE.name
    val radius = preferences.hudBackdropCornerRadiusDp.coerceIn(0, 32).dp
    val startPadding = if (preferences.hudBackdropAdvancedPadding) preferences.hudBackdropLeftPaddingDp else preferences.hudBackdropHorizontalPaddingDp
    val endPadding = if (preferences.hudBackdropAdvancedPadding) preferences.hudBackdropRightPaddingDp else preferences.hudBackdropHorizontalPaddingDp
    val topPadding = if (preferences.hudBackdropAdvancedPadding) preferences.hudBackdropTopPaddingDp else preferences.hudBackdropVerticalPaddingDp
    val bottomPadding = if (preferences.hudBackdropAdvancedPadding) preferences.hudBackdropBottomPaddingDp else preferences.hudBackdropVerticalPaddingDp
    val activeColor = Color(preferences.hudActiveLyricColor).copy(alpha = preferences.overlayTextOpacity.coerceIn(0.15f, 1f))
    val inactiveColor = Color(preferences.hudInactiveLyricColor).copy(alpha = preferences.overlayTextOpacity.coerceIn(0.15f, 1f) * 0.62f)
    val ink = if (preferences.hudBackdropStyle == HudBackdropStyle.WHITE) Color.Black else Color.White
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
        (previewProfile.widthPx.toFloat() / availableWidthPx!!.toFloat()).coerceIn(0.55f, 1f)
    } else 1f
    val previewHeight = if (previewProfile != null && density > 0f) {
        (previewProfile.heightPx / density).coerceIn(64f, 132f).dp
    } else 92.dp
    val karaokeProgress = remember { Animatable(0f) }
    LaunchedEffect(previewIndex, isKaraoke, isVisible) {
        karaokeProgress.snapTo(0f)
        if (isKaraoke && isVisible) {
            karaokeProgress.animateTo(1f, animationSpec = tween(2_500))
        }
    }

    Column(modifier = modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(
            modifier = Modifier
                .fillMaxWidth(previewWidthFraction)
                .heightIn(min = previewHeight)
                .shadow(shadow, RoundedCornerShape(radius))
                .clip(RoundedCornerShape(radius))
                .background(
                    when {
                        !preferences.hudBackdropEnabled -> MaterialTheme.colorScheme.surface.copy(alpha = 0.18f)
                        preferences.hudBackdropStyle == HudBackdropStyle.BLACK -> Color.Black.copy(alpha = preferences.hudBackdropOpacity)
                        preferences.hudBackdropStyle == HudBackdropStyle.WHITE -> Color.White.copy(alpha = preferences.hudBackdropOpacity)
                        else -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.76f)
                    }
                )
                .drawBehind {
                    if (frosted && preferences.glassFinishEnabled && preferences.glassRimEnabled) {
                        val rimAlpha = preferences.glassRimIntensity.coerceIn(0, 100) / 1_000f
                        drawRect(Brush.verticalGradient(listOf(Color.White.copy(alpha = rimAlpha), Color.Transparent, Color.White.copy(alpha = rimAlpha * 0.5f)), endY = size.height))
                    }
                    if (frosted && preferences.glassFinishEnabled && preferences.glassRefractionEnabled) {
                        val refractionAlpha = preferences.glassRefractionIntensity.coerceIn(0, 100) / 1_000f
                        drawRect(Brush.verticalGradient(listOf(Color.White.copy(alpha = refractionAlpha), Color.Transparent, Color.Transparent, Color.White.copy(alpha = refractionAlpha * 0.45f)), endY = size.height))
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
                modifier = Modifier.fillMaxWidth().padding(
                    start = startPadding.dp,
                    top = (topPadding + 8).dp,
                    end = endPadding.dp,
                    bottom = (bottomPadding + 8).dp
                ),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(previousLine, Modifier.fillMaxWidth(), style = MaterialTheme.typography.bodySmall.copy(fontFamily = previewLyricsFontFamily), color = inactiveColor, textAlign = previewTextAlign, maxLines = 1, overflow = TextOverflow.Ellipsis)
                AnimatedContent(
                    targetState = activeLine,
                    transitionSpec = {
                        val slide = preferences.animationStyle in setOf("SMOOTH_SLIDE", "KARAOKE")
                        val enter = if (slide) slideInVertically(tween(360)) { it / 3 } + fadeIn(tween(300)) else fadeIn(tween(300))
                        val exit = if (slide) slideOutVertically(tween(260)) { -it / 4 } + fadeOut(tween(260)) else fadeOut(tween(260))
                        enter togetherWith exit
                    },
                    label = "settings_sample_lyric"
                ) { line ->
                    Text(
                        text = if (isKaraoke) karaokeText(line, activeColor, ink.copy(alpha = 0.35f), karaokeProgress.value) else AnnotatedString(line),
                        modifier = Modifier.fillMaxWidth(),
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
                Text(nextLine, Modifier.fillMaxWidth(), style = MaterialTheme.typography.bodySmall.copy(fontFamily = previewLyricsFontFamily), color = inactiveColor, textAlign = previewTextAlign, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        Text(
            "${previewProfile?.let { "${(it.widthPx / density).toInt()} × ${(it.heightPx / density).toInt()} dp · " } ?: ""}Illustrative sample · does not reproduce native cross-window blur",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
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

@Composable
internal fun HudPresetGrid(
    selectedPreset: HudVisualPreset?,
    onSelect: (HudVisualPreset) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(9.dp)) {
        HudVisualPreset.entries.chunked(2).forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                row.forEach { preset ->
                    val selected = selectedPreset == preset
                    Surface(
                        onClick = { onSelect(preset) },
                        modifier = Modifier.weight(1f).height(112.dp).testTag("hud_visual_preset_${preset.name.lowercase() }"),
                        shape = RoundedCornerShape(18.dp),
                        color = if (selected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.60f) else MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.67f),
                        border = BorderStroke(if (selected) 1.4.dp else 0.8.dp, if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.62f))
                    ) {
                        Row(
                            Modifier.fillMaxSize().padding(horizontal = 10.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            val thumbnailColor = when (preset.hudBackdropStyle) {
                                HudBackdropStyle.BLACK -> Color.Black.copy(alpha = preset.hudBackdropOpacity)
                                HudBackdropStyle.WHITE -> Color.White.copy(alpha = preset.hudBackdropOpacity)
                                else -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.82f)
                            }
                            Column(
                                Modifier.weight(0.82f).clip(RoundedCornerShape(12.dp)).background(thumbnailColor).padding(horizontal = 8.dp, vertical = 7.dp),
                                verticalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                Text("Hold me close", style = MaterialTheme.typography.labelSmall, color = if (preset.hudBackdropStyle == HudBackdropStyle.WHITE) Color.Black.copy(alpha = 0.60f) else Color.White.copy(alpha = 0.64f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text("Stay for the song", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, color = Color(preset.hudActiveLyricColor), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(preset.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface, maxLines = 1)
                                Text(preset.description, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
                if (row.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}

@Composable
internal fun HudLayoutUnavailableGeometry(
    orientation: HudOrientation,
    profile: com.example.service.HudOverlayProfile?,
    density: Float,
    selectedTextAlign: String,
    onTextAlign: (String) -> Unit
) {
    val profileName = if (orientation == HudOrientation.LANDSCAPE) "Landscape" else "Portrait"
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.74f)) {
            Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("$profileName profile", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface)
                Text("Size", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(profile?.let { "${(it.widthPx / density).toInt()} × ${(it.heightPx / density).toInt()} dp" } ?: "Not configured", style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface)
            }
        }
        Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.74f)) {
            Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Lyrics Alignment", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface)
                Text("This preference applies to both orientation profiles.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("Left" to "LEFT", "Center" to "CENTER", "Right" to "RIGHT").forEach { (label, code) ->
                        FilledTonalButton(
                            onClick = { onTextAlign(code) },
                            modifier = Modifier.weight(1f),
                            contentPadding = PaddingValues(vertical = 10.dp),
                            colors = androidx.compose.material3.ButtonDefaults.filledTonalButtonColors(
                                containerColor = if (selectedTextAlign.equals(code, true)) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
                                contentColor = if (selectedTextAlign.equals(code, true)) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        ) { Text(label) }
                    }
                }
            }
        }
        Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.74f)) {
            Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Overlay Position", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface)
                Text("Horizontal Position (X)", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(profile?.let { "${it.x} px · ${(it.x / density).toInt()} dp" } ?: "Not configured", style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface)
                Text("Vertical Position (Y)", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(profile?.let { "${it.y} px · ${(it.y / density).toInt()} dp" } ?: "Not configured", style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface)
                Text(
                    "Position is read-only until LyricBar has valid dimensions, safe insets, and engine bounds for $profileName. Rotate to that orientation and return here to edit it.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}
