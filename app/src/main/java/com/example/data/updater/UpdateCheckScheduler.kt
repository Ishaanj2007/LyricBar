package com.example.data.updater

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequest
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkRequest
import com.example.data.preferences.UpdateCheckInterval
import java.util.concurrent.TimeUnit

interface UpdateScheduleBackend {
    fun enqueueUniquePeriodic(
        uniqueWorkName: String,
        policy: ExistingPeriodicWorkPolicy,
        request: PeriodicWorkRequest
    )

    fun cancelUnique(uniqueWorkName: String)
}

class WorkManagerScheduleBackend(private val context: Context) : UpdateScheduleBackend {
    override fun enqueueUniquePeriodic(
        uniqueWorkName: String,
        policy: ExistingPeriodicWorkPolicy,
        request: PeriodicWorkRequest
    ) {
        WorkManager.getInstance(context.applicationContext)
            .enqueueUniquePeriodicWork(uniqueWorkName, policy, request)
    }

    override fun cancelUnique(uniqueWorkName: String) {
        WorkManager.getInstance(context.applicationContext)
            .cancelUniqueWork(uniqueWorkName)
    }
}

object UpdateCheckScheduler {

    const val UPDATE_CHECK_WORK_NAME = "lyricbar_auto_update_check"
    const val UPDATE_CHECK_WORK_TAG = "lyricbar_auto_update_tag"

    fun buildConstraints(): Constraints {
        return Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()
    }

    fun buildPeriodicWorkRequest(
        interval: UpdateCheckInterval = UpdateCheckInterval.DEFAULT
    ): PeriodicWorkRequest {
        return PeriodicWorkRequestBuilder<UpdateCheckWorker>(
            interval.hours,
            TimeUnit.HOURS
        )
            .setConstraints(buildConstraints())
            .setBackoffCriteria(
                BackoffPolicy.EXPONENTIAL,
                WorkRequest.MIN_BACKOFF_MILLIS,
                TimeUnit.MILLISECONDS
            )
            .addTag(UPDATE_CHECK_WORK_TAG)
            .build()
    }

    fun syncPeriodicSchedule(
        context: Context,
        enabled: Boolean,
        interval: UpdateCheckInterval = UpdateCheckInterval.DEFAULT,
        replaceExisting: Boolean = false
    ) {
        syncPeriodicSchedule(
            backend = WorkManagerScheduleBackend(context),
            enabled = enabled,
            interval = interval,
            replaceExisting = replaceExisting
        )
    }

    fun syncPeriodicSchedule(
        backend: UpdateScheduleBackend,
        enabled: Boolean,
        interval: UpdateCheckInterval = UpdateCheckInterval.DEFAULT,
        replaceExisting: Boolean = false
    ) {
        if (enabled) {
            val policy = if (replaceExisting) {
                ExistingPeriodicWorkPolicy.CANCEL_AND_REENQUEUE
            } else {
                ExistingPeriodicWorkPolicy.UPDATE
            }
            backend.enqueueUniquePeriodic(
                uniqueWorkName = UPDATE_CHECK_WORK_NAME,
                policy = policy,
                request = buildPeriodicWorkRequest(interval)
            )
        } else {
            backend.cancelUnique(UPDATE_CHECK_WORK_NAME)
        }
    }

    fun schedulePeriodicChecks(
        context: Context,
        interval: UpdateCheckInterval = UpdateCheckInterval.DEFAULT,
        replaceExisting: Boolean = false
    ) {
        syncPeriodicSchedule(
            context = context,
            enabled = true,
            interval = interval,
            replaceExisting = replaceExisting
        )
    }

    fun cancelPeriodicChecks(context: Context) {
        syncPeriodicSchedule(context, enabled = false)
    }

    fun shouldCheckOnAppLaunch(
        autoUpdateChecksEnabled: Boolean,
        lastSuccessfulCheckTimestampMs: Long,
        interval: UpdateCheckInterval = UpdateCheckInterval.DEFAULT,
        nowMs: Long = System.currentTimeMillis()
    ): Boolean {
        if (!autoUpdateChecksEnabled) return false
        if (lastSuccessfulCheckTimestampMs <= 0L) return true
        val elapsed = nowMs - lastSuccessfulCheckTimestampMs
        return elapsed >= interval.intervalMs || elapsed < 0L
    }
}
