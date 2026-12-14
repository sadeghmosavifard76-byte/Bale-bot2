package com.example.service

import android.content.Context
import android.util.Log
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.example.BuildConfig
import com.example.CharmYarApplication
import com.example.data.local.ScheduledChannelPost
import com.example.util.SecretMasker
import kotlinx.coroutines.flow.firstOrNull
import java.util.concurrent.TimeUnit

private const val TAG_SCHED_PUBLISH = "ScheduledChannelPublish"

/**
 * WorkManager worker executing manager-scheduled product posts to Bale channels.
 * All sends pass through [ChannelProductPublisher] -> [OutboundGuard] and are logged in [ChannelPublishStore].
 */
class ScheduledChannelPublishWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val container = (applicationContext as? CharmYarApplication)?.container ?: return Result.success()
        val settings = container.preferencesRepository.settingsFlow.firstOrNull() ?: return Result.success()
        val targetPostId = inputData.getString(KEY_POST_ID)?.trim().orEmpty()

        return runCatching {
            val store = container.channelPublishStore
            val publisher = container.channelProductPublisher

            val postsToRun = if (targetPostId.isNotBlank()) {
                listOfNotNull(
                    store.getScheduledPostById(targetPostId)
                        ?.takeIf { it.status == ScheduledChannelPost.STATUS_PENDING }
                )
            } else {
                store.getDueScheduledPosts()
            }

            for (post in postsToRun) {
                val outcome = publisher.executeScheduledPost(post, settings)
                if (BuildConfig.DEBUG) {
                    Log.d(
                        TAG_SCHED_PUBLISH,
                        "Executed scheduled post ${post.id}: success=${outcome.success}, dup=${outcome.skippedAsDuplicate}"
                    )
                }
            }
            Result.success()
        }.getOrElse { err ->
            if (BuildConfig.DEBUG) {
                Log.w(TAG_SCHED_PUBLISH, "ScheduledChannelPublishWorker failed: ${SecretMasker.safeMessage(err)}")
            }
            Result.retry()
        }
    }

    companion object {
        const val KEY_POST_ID = "scheduled_channel_post_id"
        private const val WORK_PREFIX = "charmyar_channel_publish_"

        fun workNameFor(postId: String): String = "$WORK_PREFIX$postId"

        fun schedule(context: Context, postId: String, delayMs: Long) {
            runCatching {
                val safeDelay = delayMs.coerceAtLeast(10_000L)
                val constraints = Constraints.Builder()
                    .setRequiredNetworkType(NetworkType.CONNECTED)
                    .build()
                val input = Data.Builder()
                    .putString(KEY_POST_ID, postId)
                    .build()
                val request = OneTimeWorkRequestBuilder<ScheduledChannelPublishWorker>()
                    .setConstraints(constraints)
                    .setInitialDelay(safeDelay, TimeUnit.MILLISECONDS)
                    .setInputData(input)
                    .build()
                WorkManager.getInstance(context.applicationContext)
                    .enqueueUniqueWork(workNameFor(postId), ExistingWorkPolicy.REPLACE, request)
            }
        }

        fun cancel(context: Context, postId: String) {
            runCatching {
                WorkManager.getInstance(context.applicationContext)
                    .cancelUniqueWork(workNameFor(postId))
            }
        }
    }
}
