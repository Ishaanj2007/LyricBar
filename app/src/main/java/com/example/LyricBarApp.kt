package com.example

import android.app.Application
import android.provider.Settings
import com.example.data.preferences.UserPreferencesRepository
import com.example.data.updater.UpdateCheckScheduler
import com.example.data.updater.UpdateCheckTrigger
import com.example.data.updater.UpdateManager
import com.example.data.updater.UpdateNotifier
import com.example.service.MediaPlaybackManager
import com.example.service.OverlayService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class LyricBarApp : Application() {

    private val appScope = CoroutineScope(Dispatchers.Main + SupervisorJob())
    lateinit var playbackManager: MediaPlaybackManager
        private set
    lateinit var preferencesRepository: UserPreferencesRepository
        private set

    override fun onCreate() {
        super.onCreate()
        playbackManager = MediaPlaybackManager.getInstance(this)
        preferencesRepository = playbackManager.preferencesRepository

        // Run legacy preference migration once on IO before collecting preferences or scheduling updates
        val migrationJob = appScope.launch(Dispatchers.IO) {
            preferencesRepository.migrateLegacyPreferencesIfNeeded()
        }

        // Observe playback state & overlay preferences with distinctUntilChanged to avoid redundant service starts
        appScope.launch {
            migrationJob.join()
            combine(
                playbackManager.playbackState,
                preferencesRepository.userPreferencesFlow
            ) { state, prefs ->
                shouldAutoStartOverlay(
                    overlayEnabled = prefs.overlayEnabled,
                    autoShowOnPlayback = prefs.autoShowOnPlayback,
                    isPlaying = state.isPlaying
                )
            }
                .distinctUntilChanged()
                .collect { shouldAutoStart ->
                    if (shouldAutoStart && Settings.canDrawOverlays(this@LyricBarApp)) {
                        OverlayService.start(this@LyricBarApp)
                    }
                }
        }

        // Ensure update notification channel, synchronize periodic WorkManager schedule,
        // and perform initial/catch-up update check when due.
        appScope.launch(Dispatchers.IO) {
            migrationJob.join()
            val prefs = preferencesRepository.userPreferencesFlow.first()
            UpdateNotifier(this@LyricBarApp).ensureNotificationChannel()
            UpdateCheckScheduler.syncPeriodicSchedule(
                context = this@LyricBarApp,
                enabled = prefs.autoUpdateChecksEnabled,
                interval = prefs.updateCheckInterval
            )
            if (
                UpdateCheckScheduler.shouldCheckOnAppLaunch(
                    autoUpdateChecksEnabled = prefs.autoUpdateChecksEnabled,
                    lastSuccessfulCheckTimestampMs = prefs.lastUpdateCheckTimestampMs,
                    interval = prefs.updateCheckInterval,
                    nowMs = System.currentTimeMillis()
                )
            ) {
                UpdateManager.getInstance(this@LyricBarApp)
                    .performBackgroundUpdateCheck(trigger = UpdateCheckTrigger.LAUNCH)
            }
        }
    }

    companion object {
        internal fun shouldAutoStartOverlay(
            overlayEnabled: Boolean,
            autoShowOnPlayback: Boolean,
            isPlaying: Boolean
        ): Boolean = overlayEnabled && autoShowOnPlayback && isPlaying
    }
}
