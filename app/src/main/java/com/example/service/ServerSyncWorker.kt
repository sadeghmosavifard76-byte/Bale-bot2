package com.example.service

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.example.CharmYarApplication
import com.example.data.model.ResponderMode
import kotlinx.coroutines.flow.firstOrNull
import java.util.concurrent.TimeUnit

/**
 * Periodic WorkManager worker dedicated to two-way synchronization between phone Room DB
 * and the external Bale bot server (`/api/health`, `/api/sync`, legacy `/api/knowledge`),
 * completely independent from phone Bale polling so SERVER responder mode stays active.
 */
class ServerSyncWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val container = (applicationContext as? CharmYarApplication)?.container ?: return Result.success()
        val settings = container.preferencesRepository.settingsFlow.firstOrNull() ?: return Result.success()
        if (!settings.isServerConfigured) {
            return Result.success()
        }

        val summary = container.serverSyncCoordinator.syncNow(settings)
        // Re-evaluate emergency 3-minute failover after health/sync check
        val syncState = container.serverSyncCoordinator.currentState()
        val shouldPhoneRespond = settings.responderModeEnum() != ResponderMode.SERVER &&
            settings.isPhonePollingPermitted(syncState.phoneFailoverActive)

        if (shouldPhoneRespond) {
            BalePollingService.start(applicationContext)
        } else if (BalePollingService.isRunning.value) {
            BalePollingService.stop(applicationContext)
        }

        return if (summary.ok || summary.errorCount == 0) Result.success() else Result.retry()
    }

    companion object {
        private const val UNIQUE_PERIODIC_SERVER_SYNC = "bazoyar_server_sync_periodic"
        private const val UNIQUE_IMMEDIATE_SERVER_SYNC = "bazoyar_server_sync_immediate"

        fun schedulePeriodic(context: Context) {
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()

            val periodic = PeriodicWorkRequestBuilder<ServerSyncWorker>(15, TimeUnit.MINUTES)
                .setConstraints(constraints)
                .build()

            WorkManager.getInstance(context.applicationContext).enqueueUniquePeriodicWork(
                UNIQUE_PERIODIC_SERVER_SYNC,
                ExistingPeriodicWorkPolicy.KEEP,
                periodic
            )
        }

        fun enqueueImmediate(context: Context) {
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()

            val immediate = OneTimeWorkRequestBuilder<ServerSyncWorker>()
                .setConstraints(constraints)
                .build()

            WorkManager.getInstance(context.applicationContext).enqueueUniqueWork(
                UNIQUE_IMMEDIATE_SERVER_SYNC,
                ExistingWorkPolicy.REPLACE,
                immediate
            )
        }
    }
}
