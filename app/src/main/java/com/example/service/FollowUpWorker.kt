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

private const val TAG_FOLLOW_UP = "FollowUpWorker"
private const val TAG_BIRTHDAY = "BirthdayReminderWorker"

/**
 * WorkManager worker executing due Stage 8 automated customer follow-up reminders.
 * Schedules itself precisely to the earliest pending `nextDueEpochMs` so battery and network usage stay minimal.
 */
class FollowUpWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val container = (applicationContext as? CharmYarApplication)?.container ?: return Result.success()
        val settings = container.preferencesRepository.settingsFlow.firstOrNull()
        if (settings == null || !settings.followUpEnabled || settings.botToken.isBlank()) {
            cancelPending(applicationContext)
            return Result.success()
        }

        return runCatching {
            val products = container.database.leatherProductDao().getAllOnce().map { it.toDomain() }
            val summary = container.followUpEngine.processDueFollowUps(
                settings = settings,
                catalogProducts = products
            )
            if (BuildConfig.DEBUG && summary.dueChecked > 0) {
                Log.d(TAG_FOLLOW_UP, "FollowUpWorker ran: checked=${summary.dueChecked}, sent=${summary.sentCount}")
            }
            Result.success()
        }.getOrElse { err ->
            if (BuildConfig.DEBUG) Log.w(TAG_FOLLOW_UP, "FollowUpWorker failed: ${SecretMasker.safeMessage(err)}")
            Result.retry()
        }
    }

    companion object {
        const val UNIQUE_FOLLOW_UP_WORK = "charmyar_stage8_follow_up_next"

        fun scheduleNext(context: Context, delayMs: Long) {
            runCatching {
                val safeDelay = delayMs.coerceAtLeast(15_000L)
                val constraints = Constraints.Builder()
                    .setRequiredNetworkType(NetworkType.CONNECTED)
                    .build()
                val req = OneTimeWorkRequestBuilder<FollowUpWorker>()
                    .setConstraints(constraints)
                    .setInitialDelay(safeDelay, TimeUnit.MILLISECONDS)
                    .build()
                WorkManager.getInstance(context.applicationContext)
                    .enqueueUniqueWork(UNIQUE_FOLLOW_UP_WORK, ExistingWorkPolicy.REPLACE, req)
            }
        }

        fun cancelPending(context: Context) {
            runCatching {
                WorkManager.getInstance(context.applicationContext)
                    .cancelUniqueWork(UNIQUE_FOLLOW_UP_WORK)
            }
        }
    }
}

/**
 * WorkManager periodic worker checking upcoming Jalali birthdays twice daily (every 12 hours).
 */
class BirthdayReminderWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val container = (applicationContext as? CharmYarApplication)?.container ?: return Result.success()
        val settings = container.preferencesRepository.settingsFlow.firstOrNull()
        if (settings == null || !settings.birthdayReminderEnabled || settings.botToken.isBlank()) {
            return Result.success()
        }

        return runCatching {
            val products = container.database.leatherProductDao().getAllOnce().map { it.toDomain() }
            val summary = container.birthdayReminderEngine.processUpcomingBirthdays(
                settings = settings,
                catalogProducts = products
            )
            if (BuildConfig.DEBUG && summary.sentGreetings > 0) {
                Log.d(TAG_BIRTHDAY, "BirthdayReminderWorker sent ${summary.sentGreetings} greetings")
            }
            Result.success()
        }.getOrElse { err ->
            if (BuildConfig.DEBUG) Log.w(TAG_BIRTHDAY, "BirthdayReminderWorker failed: ${SecretMasker.safeMessage(err)}")
            Result.retry()
        }
    }

    companion object {
        const val UNIQUE_BIRTHDAY_WORK = "charmyar_stage8_birthday_periodic"

        fun schedulePeriodic(context: Context) {
            runCatching {
                val constraints = Constraints.Builder()
                    .setRequiredNetworkType(NetworkType.CONNECTED)
                    .build()
                val periodic = PeriodicWorkRequestBuilder<BirthdayReminderWorker>(12, TimeUnit.HOURS)
                    .setConstraints(constraints)
                    .build()
                WorkManager.getInstance(context.applicationContext)
                    .enqueueUniquePeriodicWork(
                        UNIQUE_BIRTHDAY_WORK,
                        ExistingPeriodicWorkPolicy.KEEP,
                        periodic
                    )
            }
        }

        fun cancel(context: Context) {
            runCatching {
                WorkManager.getInstance(context.applicationContext)
                    .cancelUniqueWork(UNIQUE_BIRTHDAY_WORK)
            }
        }
    }
}
