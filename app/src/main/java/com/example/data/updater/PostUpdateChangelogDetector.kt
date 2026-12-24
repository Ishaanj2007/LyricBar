package com.example.data.updater

import android.content.Context
import android.os.Build

/**
 * Snapshot of the installed app's package metadata used for upgrade detection.
 * Abstracted so unit tests can evaluate all upgrade/fresh-install/downgrade paths deterministically.
 */
data class AppInstallMetadata(
    val currentVersionCode: Long,
    val currentVersionName: String,
    val firstInstallTimeMs: Long,
    val lastUpdateTimeMs: Long
)

sealed interface PostUpdateDecision {
    /**
     * No popup should be displayed. If [persistVersionCode] is non-null, initialize the
     * persisted version marker silently (fresh installation).
     */
    data class NoPopup(val persistVersionCode: Long? = null) : PostUpdateDecision

    /**
     * Genuine app upgrade detected; display the compact post-update changelog dialog
     * once for [versionCode] / [versionName].
     */
    data class ShowPopup(val versionCode: Long, val versionName: String) : PostUpdateDecision
}

/**
 * Pure, deterministic detector distinguishing fresh installs, upgrades, downgrades,
 * ordinary subsequent launches, and pre-F4 installations without a saved version marker.
 */
object PostUpdateChangelogDetector {

    fun evaluate(
        install: AppInstallMetadata,
        lastSeenVersionCode: Long,
        hasExistingUserData: Boolean = false
    ): PostUpdateDecision {
        val current = install.currentVersionCode
        if (current <= 0L) return PostUpdateDecision.NoPopup()

        // 1. Persisted marker takes strict precedence over timestamps.
        if (lastSeenVersionCode > 0L) {
            return when {
                current > lastSeenVersionCode ->
                    PostUpdateDecision.ShowPopup(current, install.currentVersionName)
                else ->
                    PostUpdateDecision.NoPopup() // Same version, reinstall, or downgrade
            }
        }

        // 2. No saved marker yet (fresh install vs. upgrade from a pre-F4 build).
        val updatedAfterInstall = install.firstInstallTimeMs > 0L &&
            install.lastUpdateTimeMs > install.firstInstallTimeMs
        return if (updatedAfterInstall || hasExistingUserData) {
            PostUpdateDecision.ShowPopup(current, install.currentVersionName)
        } else {
            PostUpdateDecision.NoPopup(persistVersionCode = current)
        }
    }

    /**
     * Safely reads the installed package's version and install/update timestamps.
     */
    fun readAppInstallMetadata(context: Context): AppInstallMetadata? {
        return try {
            val pm = context.packageManager
            val info = pm.getPackageInfo(context.packageName, 0)
            val versionCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                info.longVersionCode
            } else {
                @Suppress("DEPRECATION")
                info.versionCode.toLong()
            }
            AppInstallMetadata(
                currentVersionCode = versionCode,
                currentVersionName = info.versionName.orEmpty(),
                firstInstallTimeMs = info.firstInstallTime,
                lastUpdateTimeMs = info.lastUpdateTime
            )
        } catch (_: Throwable) {
            null
        }
    }
}
