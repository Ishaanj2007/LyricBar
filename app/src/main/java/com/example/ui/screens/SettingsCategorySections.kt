package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.preferences.HudBackdropStyle
import com.example.data.preferences.OverlayAnimationStyle
import com.example.ui.components.HudContrastWarning
import com.example.ui.components.TonalSurface

internal data class AnimationCardLabel(
    val style: OverlayAnimationStyle,
    val shortTitle: String,
    val shortDescription: String
)

internal val ANIMATION_CARD_LABELS: List<AnimationCardLabel> = listOf(
    AnimationCardLabel(OverlayAnimationStyle.KARAOKE, "Karaoke", "Word-by-word highlighting"),
    AnimationCardLabel(OverlayAnimationStyle.SMOOTH_SLIDE, "Smooth Slide", "Gentle lyric transitions"),
    AnimationCardLabel(OverlayAnimationStyle.FADE, "Fade", "Soft opacity transition"),
    AnimationCardLabel(OverlayAnimationStyle.BLUR_REVEAL, "Blur Reveal", "Blur-to-clear transition"),
    AnimationCardLabel(OverlayAnimationStyle.TYPEWRITER, "Typewriter", "Progressive text reveal"),
    AnimationCardLabel(OverlayAnimationStyle.INSTANT, "Instant", "Immediate lyric replacement")
)

internal enum class BackdropUiMode(val label: String, val description: String) {
    NONE("None", "No backdrop behind the floating lyrics"),
    FROSTED("Frosted", "Live native blur of content behind the HUD"),
    BLACK("Black", "Deep neutral black surface with crisp contrast"),
    WHITE("White", "Light neutral surface with crisp contrast");

    companion object {
        fun fromPreferences(enabled: Boolean, style: HudBackdropStyle): BackdropUiMode = when {
            !enabled -> NONE
            style == HudBackdropStyle.FROSTED -> FROSTED
            style == HudBackdropStyle.WHITE || style == HudBackdropStyle.GREY -> WHITE
            else -> BLACK
        }
    }
}

@Composable
internal fun BackdropModeSelector(
    backdropEnabled: Boolean,
    backdropStyle: HudBackdropStyle,
    onSelectNone: () -> Unit,
    onSelectStyle: (HudBackdropStyle) -> Unit,
    modifier: Modifier = Modifier
) {
    val activeMode = BackdropUiMode.fromPreferences(backdropEnabled, backdropStyle)
    val options = BackdropUiMode.entries
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = "Backdrop Mode",
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface
        )
        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
            options.forEachIndexed { index, mode ->
                SegmentedButton(
                    selected = activeMode == mode,
                    onClick = {
                        when (mode) {
                            BackdropUiMode.NONE -> onSelectNone()
                            BackdropUiMode.FROSTED -> onSelectStyle(HudBackdropStyle.FROSTED)
                            BackdropUiMode.BLACK -> onSelectStyle(HudBackdropStyle.BLACK)
                            BackdropUiMode.WHITE -> onSelectStyle(HudBackdropStyle.WHITE)
                        }
                    },
                    shape = SegmentedButtonDefaults.itemShape(index = index, count = options.size),
                    modifier = Modifier.testTag("hud_backdrop_style_${mode.name.lowercase()}")
                ) {
                    Text(mode.label, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        Text(
            text = activeMode.description,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
internal fun LyricsAnimationGrid(
    selectedStyleName: String,
    onSelect: (OverlayAnimationStyle) -> Unit,
    modifier: Modifier = Modifier
) {
    val fontScale = LocalDensity.current.fontScale
    BoxWithConstraints(modifier = modifier.fillMaxWidth()) {
        val useSingleColumn = maxWidth < 290.dp || fontScale > 1.35f
        val rows = if (useSingleColumn) {
            ANIMATION_CARD_LABELS.map { listOf(it) }
        } else {
            ANIMATION_CARD_LABELS.chunked(2)
        }
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            rows.forEach { row ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    row.forEach { item ->
                        val isSelected = selectedStyleName == item.style.name
                        val shape = RoundedCornerShape(14.dp)
                        val cardModifier = Modifier
                            .weight(1f)
                            .heightIn(min = 66.dp)
                            .testTag("animation_style_card_${item.style.name.lowercase()}")
                            .clickable(role = Role.RadioButton) { onSelect(item.style) }
                        if (isSelected) {
                            Surface(
                                modifier = cardModifier,
                                shape = shape,
                                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.56f),
                                border = BorderStroke(1.25.dp, MaterialTheme.colorScheme.primary)
                            ) {
                                AnimationGridCardContent(item = item, selected = true)
                            }
                        } else {
                            TonalSurface(
                                modifier = cardModifier,
                                shape = shape,
                                backgroundAlpha = 0.36f,
                                borderWidth = 0.75.dp
                            ) {
                                AnimationGridCardContent(item = item, selected = false)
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
private fun AnimationGridCardContent(
    item: AnimationCardLabel,
    selected: Boolean
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = item.shortTitle,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.SemiBold,
                color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = item.shortDescription,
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
                    .size(18.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primary),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.Check,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier.size(12.dp)
                )
            }
        }
    }
}

@Composable
internal fun CompactContrastWarningBanner(
    warning: HudContrastWarning,
    onApplyDefaults: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag("hud_color_contrast_warning"),
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.42f),
        border = BorderStroke(0.75.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.36f))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = Icons.Outlined.WarningAmber,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onErrorContainer,
                modifier = Modifier.size(18.dp)
            )
            Text(
                text = warning.message,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onErrorContainer,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            TextButton(
                onClick = onApplyDefaults,
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                modifier = Modifier
                    .heightIn(min = 36.dp)
                    .testTag("hud_color_apply_readable_defaults")
            ) {
                Text(
                    text = "Fix",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onErrorContainer
                )
            }
        }
    }
}
