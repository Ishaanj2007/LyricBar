package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.data.updater.StructuredReleaseNotes
import com.example.ui.components.FrostedCard

data class PostUpdatePopupContent(
    val versionName: String,
    val newItems: List<String>,
    val fixedItems: List<String>
)

private const val MAX_POPUP_NEW_ITEMS = 2
private const val MAX_POPUP_FIXED_ITEMS = 2

/**
 * Extracts compact popup highlights from the shared F3 [StructuredReleaseNotes].
 * Returns null if there are no meaningful New or Fixed items to display so the app
 * never shows an empty post-update popup.
 */
fun resolvePostUpdatePopupContent(notes: StructuredReleaseNotes): PostUpdatePopupContent? {
    val newItems = notes.newItems.take(MAX_POPUP_NEW_ITEMS)
    val fixedItems = notes.fixedItems.take(MAX_POPUP_FIXED_ITEMS)
    if (newItems.isEmpty() && fixedItems.isEmpty()) return null
    return PostUpdatePopupContent(
        versionName = notes.cleanVersionName,
        newItems = newItems,
        fixedItems = fixedItems
    )
}

@Composable
fun PostUpdateChangelogDialog(
    content: PostUpdatePopupContent,
    onViewChangelog: () -> Unit,
    onDismiss: () -> Unit
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            dismissOnBackPress = true,
            dismissOnClickOutside = true,
            usePlatformDefaultWidth = false
        )
    ) {
        FrostedCard(
            modifier = Modifier
                .fillMaxWidth(0.90f)
                .padding(vertical = 24.dp),
            shape = RoundedCornerShape(24.dp),
            backgroundAlpha = 0.90f,
            borderAlpha = 0.32f
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(20.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "LyricBar updated",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    if (content.versionName.isNotBlank()) {
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f),
                            border = BorderStroke(
                                1.dp,
                                MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)
                            )
                        ) {
                            Text(
                                text = "v${content.versionName}",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 260.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    if (content.newItems.isNotEmpty()) {
                        PopupSection(heading = "New", items = content.newItems)
                    }
                    if (content.fixedItems.isNotEmpty()) {
                        PopupSection(heading = "Fixed", items = content.fixedItems)
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(onClick = onViewChangelog) {
                        Text(text = "View Changelog")
                    }
                    Spacer(modifier = Modifier.padding(horizontal = 4.dp))
                    Button(onClick = onDismiss) {
                        Text(text = "Got it")
                    }
                }
            }
        }
    }
}

@Composable
private fun PopupSection(
    heading: String,
    items: List<String>
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            text = heading,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.primary
        )
        items.forEach { item ->
            Text(
                text = "• $item",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
