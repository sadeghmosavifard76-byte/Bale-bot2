package com.example.service

import android.content.Context
import android.util.Log
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.example.BuildConfig
import com.example.CharmYarApplication
import com.example.util.SecretMasker
import kotlinx.coroutines.flow.firstOrNull
import java.util.concurrent.TimeUnit

private const val TAG = "BaleSyncWorker"

/**
 * WorkManager continuation & maintenance worker.
 * Takes over Bale polling automatically when Android 15's 6-hour dataSync Foreground Service
 * limit is reached (`onTimeout`), and periodically cleans up stale internal media files.
 */
class BaleSyncWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val container = (applicationContext as? CharmYarApplication)?.container ?: return Result.success()

        // Always perform periodic internal storage cleanup for old recordings/downloads
        runCatching { container.voiceAudioHelper.cleanupOldMediaFiles() }

        val settings = container.preferencesRepository.settingsFlow.firstOrNull()
        val failoverActive = container.serverSyncCoordinator.currentState().phoneFailoverActive
        if (settings == null || !settings.isPhonePollingPermitted(failoverActive)) {
            cancelAll(applicationContext)
            return Result.success()
        }

        // Foreground service is already actively polling every few seconds; avoid redundant work
        if (BalePollingService.isRunning.value) {
            return Result.success()
        }

        // Flush any queued offline outbound messages through OutboundGuard first
        val flushRes = runCatching { container.flushOfflineOutboundQueue(settings) }.getOrNull()
        runCatching { container.knowledgeServerSyncCoordinator.flushPendingQueue() }

        val syncRes = container.syncBaleUpdates(
            autoRespondMatches = true,
            settingsOverride = settings
        )
        return syncRes.fold(
            onSuccess = { summary ->
                val replied = summary.aiReplies + summary.ruleReplies
                val imported = summary.importedChannelDrafts
                val flushed = flushRes?.sentCount ?: 0
                if (replied > 0 || imported > 0 || flushed > 0) {
                    val importNote = if (imported > 0) " و $imported محصول کانال آماده تایید شد" else ""
                    val flushNote = if (flushed > 0) " و $flushed پیام صف‌آفلاین ارسال شد" else ""
                    container.preferencesRepository.savePollingStatusNote(
                        "همگام‌سازی دوره‌ای WorkManager فعال است (آخرین اجرا: $replied پاسخ خودکار$flushNote$importNote)."
                    )
                }
                Result.success()
            },
            onFailure = { err ->
                if (BuildConfig.DEBUG) Log.w(TAG, "Periodic sync failed: ${SecretMasker.safeMessage(err)}")
                Result.retry()
            }
        )
    }

    companion object {
        const val UNIQUE_PERIODIC_WORK = "charmyar_bale_sync_periodic"
        const val UNIQUE_ONETIME_WORK = "charmyar_bale_sync_immediate"

        fun schedulePeriodicFallback(context: Context) {
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()

            val immediate = OneTimeWorkRequestBuilder<BaleSyncWorker>()
                .setConstraints(constraints)
                .build()

            val periodic = PeriodicWorkRequestBuilder<BaleSyncWorker>(15, TimeUnit.MINUTES)
                .setConstraints(constraints)
                .build()

            val wm = WorkManager.getInstance(context.applicationContext)
            wm.enqueueUniqueWork(UNIQUE_ONETIME_WORK, ExistingWorkPolicy.REPLACE, immediate)
            wm.enqueueUniquePeriodicWork(
                UNIQUE_PERIODIC_WORK,
                ExistingPeriodicWorkPolicy.UPDATE,
                periodic
            )
        }

        fun schedulePeriodicWatchdog(context: Context) {
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()

            val periodic = PeriodicWorkRequestBuilder<BaleSyncWorker>(15, TimeUnit.MINUTES)
                .setConstraints(constraints)
                .build()

            val wm = WorkManager.getInstance(context.applicationContext)
            wm.enqueueUniquePeriodicWork(
                UNIQUE_PERIODIC_WORK,
                ExistingPeriodicWorkPolicy.KEEP,
                periodic
            )
        }

        fun cancelAll(context: Context) {
            val wm = WorkManager.getInstance(context.applicationContext)
            wm.cancelUniqueWork(UNIQUE_ONETIME_WORK)
            wm.cancelUniqueWork(UNIQUE_PERIODIC_WORK)
        }
    }
}
