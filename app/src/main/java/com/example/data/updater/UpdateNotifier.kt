package com.example.data.updater

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R

sealed interface NotificationPostResult {
    object Posted : NotificationPostResult
    object PermissionDenied : NotificationPostResult
    data class Failed(val cause: Throwable? = null) : NotificationPostResult
}

interface UpdateNotificationPoster {
    fun ensureNotificationChannel()
    fun canPostNotifications(): Boolean
    fun postUpdateAvailableNotification(release: ReleaseInfo): NotificationPostResult
}

class UpdateNotifier(private val context: Context) : UpdateNotificationPoster {

    private val appContext = context.applicationContext

    override fun ensureNotificationChannel() {
        val channel = NotificationChannel(
            CHANNEL_ID,
            appContext.getString(R.string.update_channel_name),
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            description = appContext.getString(R.string.update_channel_description)
            setShowBadge(true)
        }
        val manager = appContext.getSystemService(NotificationManager::class.java)
        manager?.createNotificationChannel(channel)
    }

    override fun canPostNotifications(): Boolean {
        val runtimeGranted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                appContext,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
        if (!runtimeGranted) return false
        return try {
            NotificationManagerCompat.from(appContext).areNotificationsEnabled()
        } catch (_: Throwable) {
            false
        }
    }

    override fun postUpdateAvailableNotification(release: ReleaseInfo): NotificationPostResult {
        ensureNotificationChannel()
        if (!canPostNotifications()) {
            return NotificationPostResult.PermissionDenied
        }

        val launchIntent = createOpenUpdaterIntent(appContext, release.tagName)
        val pendingIntent = PendingIntent.getActivity(
            appContext,
            NOTIFICATION_REQUEST_CODE,
            launchIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val viewChangelogIntent = createViewChangelogIntent(appContext, release.tagName)
        val viewChangelogPendingIntent = PendingIntent.getActivity(
            appContext,
            CHANGELOG_REQUEST_CODE,
            viewChangelogIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val title = appContext.getString(R.string.update_notification_title)
        val content = buildNotificationContent(
            release = release,
            title = title,
            fallbackMessage = formatNotificationMessage(appContext, release.cleanVersionName)
        )

        val notification = NotificationCompat.Builder(appContext, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_lyricbar_notification)
            .setContentTitle(content.title)
            .setContentText(content.collapsedText)
            .setStyle(NotificationCompat.BigTextStyle().bigText(content.expandedText))
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setCategory(NotificationCompat.CATEGORY_RECOMMENDATION)
            .setAutoCancel(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(pendingIntent)
            .addAction(
                0,
                appContext.getString(R.string.update_notification_action_changelog),
                viewChangelogPendingIntent
            )
            .build()

        return try {
            NotificationManagerCompat.from(appContext).notify(NOTIFICATION_ID, notification)
            NotificationPostResult.Posted
        } catch (_: SecurityException) {
            NotificationPostResult.PermissionDenied
        } catch (t: Throwable) {
            NotificationPostResult.Failed(t)
        }
    }

    companion object {
        const val CHANNEL_ID = "lyricbar_app_updates"
        const val NOTIFICATION_ID = 4001
        const val NOTIFICATION_REQUEST_CODE = 4001
        const val CHANGELOG_REQUEST_CODE = 4002
        const val ACTION_OPEN_UPDATER = "com.example.action.OPEN_UPDATER"
        const val ACTION_VIEW_CHANGELOG = "com.example.action.VIEW_CHANGELOG"
        const val EXTRA_OPEN_UPDATER = "extra_open_updater"
        const val EXTRA_VIEW_CHANGELOG = "extra_view_changelog"
        const val EXTRA_UPDATE_VERSION_TAG = "extra_update_version_tag"

        const val MAX_NEW_HIGHLIGHTS = 2
        const val MAX_FIXED_HIGHLIGHTS = 2

        data class UpdateNotificationContent(
            val title: String,
            val collapsedText: String,
            val expandedText: String,
            val highlightNew: List<String>,
            val highlightFixed: List<String>
        )

        fun buildNotificationContent(
            release: ReleaseInfo,
            title: String = "LyricBar update available",
            fallbackMessage: String = formatNotificationMessage(release.cleanVersionName)
        ): UpdateNotificationContent {
            val notes = ReleaseNotesParser.parse(release)
            val highlightNew = notes.newItems.take(MAX_NEW_HIGHLIGHTS)
            val highlightFixed = notes.fixedItems.take(MAX_FIXED_HIGHLIGHTS)

            if (highlightNew.isEmpty() && highlightFixed.isEmpty()) {
                return UpdateNotificationContent(
                    title = title,
                    collapsedText = fallbackMessage,
                    expandedText = fallbackMessage,
                    highlightNew = emptyList(),
                    highlightFixed = emptyList()
                )
            }

            val topHighlight = highlightNew.firstOrNull() ?: highlightFixed.first()
            val collapsedText = "v${release.cleanVersionName} • $topHighlight"

            val sections = mutableListOf<String>()
            if (highlightNew.isNotEmpty()) {
                sections.add(
                    buildString {
                        append("New\n")
                        highlightNew.forEachIndexed { idx, item ->
                            append("• ").append(item)
                            if (idx < highlightNew.lastIndex) append('\n')
                        }
                    }
                )
            }
            if (highlightFixed.isNotEmpty()) {
                sections.add(
                    buildString {
                        append("Fixed\n")
                        highlightFixed.forEachIndexed { idx, item ->
                            append("• ").append(item)
                            if (idx < highlightFixed.lastIndex) append('\n')
                        }
                    }
                )
            }

            return UpdateNotificationContent(
                title = title,
                collapsedText = collapsedText,
                expandedText = sections.joinToString("\n\n"),
                highlightNew = highlightNew,
                highlightFixed = highlightFixed
            )
        }

        fun formatNotificationMessage(versionName: String): String {
            val clean = versionName.trim().removePrefix("v").removePrefix("V")
            return "LyricBar v$clean is now available. Tap to see what's new."
        }

        fun formatNotificationMessage(context: Context, versionName: String): String {
            val clean = versionName.trim().removePrefix("v").removePrefix("V")
            return context.getString(R.string.update_notification_message, clean)
        }

        fun createOpenUpdaterIntent(context: Context, versionTag: String? = null): Intent {
            return Intent(context, MainActivity::class.java).apply {
                action = ACTION_OPEN_UPDATER
                putExtra(EXTRA_OPEN_UPDATER, true)
                if (!versionTag.isNullOrBlank()) {
                    putExtra(EXTRA_UPDATE_VERSION_TAG, versionTag)
                }
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
        }

        fun createViewChangelogIntent(context: Context, versionTag: String? = null): Intent {
            return Intent(context, MainActivity::class.java).apply {
                action = ACTION_VIEW_CHANGELOG
                putExtra(EXTRA_OPEN_UPDATER, true)
                putExtra(EXTRA_VIEW_CHANGELOG, true)
                if (!versionTag.isNullOrBlank()) {
                    putExtra(EXTRA_UPDATE_VERSION_TAG, versionTag)
                }
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
        }

        fun isOpenUpdaterIntent(intent: Intent?): Boolean {
            if (intent == null) return false
            return intent.action == ACTION_OPEN_UPDATER ||
                intent.action == ACTION_VIEW_CHANGELOG ||
                intent.getBooleanExtra(EXTRA_OPEN_UPDATER, false) ||
                intent.getBooleanExtra(EXTRA_VIEW_CHANGELOG, false)
        }
    }
}
