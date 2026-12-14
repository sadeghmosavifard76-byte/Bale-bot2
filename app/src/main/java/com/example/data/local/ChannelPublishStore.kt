package com.example.data.local

import android.content.Context
import android.util.Log
import com.example.BuildConfig
import com.example.data.remote.BaleFileReference
import com.example.util.SecretMasker
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

private const val TAG = "ChannelPublishStore"
private const val PUBLISH_STORE_FILENAME = "channel_publish_store.json"
private const val PUBLISH_LOGS_LIMIT = 80
private const val SCHEDULED_LIMIT = 50

data class ChannelPublishLogEntry(
    val id: String = UUID.randomUUID().toString().take(10),
    val timestampEpochMs: Long = System.currentTimeMillis(),
    val channelTarget: String,
    val productId: String,
    val productTitle: String,
    val success: Boolean,
    val messageId: Long = 0L,
    val skippedAsDuplicate: Boolean = false,
    val isScheduledRun: Boolean = false,
    val isAutoPublish: Boolean = false,
    val detailFa: String
)

data class ScheduledChannelPost(
    val id: String = UUID.randomUUID().toString().take(12),
    val productId: String,
    val productTitle: String,
    val priceToman: Long,
    val imageUrl: String? = null,
    val channelTarget: String,
    val captionText: String,
    val buttonsJson: String,
    val scheduledForEpochMs: Long,
    val createdAtEpochMs: Long = System.currentTimeMillis(),
    val status: String = STATUS_PENDING
) {
    companion object {
        const val STATUS_PENDING = "PENDING"
        const val STATUS_SENT = "SENT"
        const val STATUS_FAILED = "FAILED"
        const val STATUS_CANCELLED = "CANCELLED"
    }
}

/**
 * Atomic JSON store persisting:
 * 1) Channel publish logs (channel, timestamp, success/failure, duplicate skip, detail).
 * 2) Manager-scheduled channel product posts executed by WorkManager.
 */
class ChannelPublishStore(
    private val storageFile: File
) {
    constructor(context: Context) : this(File(context.applicationContext.filesDir, PUBLISH_STORE_FILENAME))

    private val lock = Any()

    private val _publishLogs = MutableStateFlow<List<ChannelPublishLogEntry>>(emptyList())
    val publishLogs: StateFlow<List<ChannelPublishLogEntry>> = _publishLogs.asStateFlow()

    private val _scheduledPosts = MutableStateFlow<List<ScheduledChannelPost>>(emptyList())
    val scheduledPosts: StateFlow<List<ScheduledChannelPost>> = _scheduledPosts.asStateFlow()

    init {
        loadFromDisk()
    }

    fun recordPublishResult(entry: ChannelPublishLogEntry) {
        synchronized(lock) {
            val safeEntry = entry.copy(
                channelTarget = SecretMasker.sanitizeText(entry.channelTarget.trim()),
                productTitle = SecretMasker.sanitizeText(entry.productTitle.trim()).take(100),
                detailFa = SecretMasker.sanitizeText(entry.detailFa.trim()).take(220)
            )
            _publishLogs.value = (listOf(safeEntry) + _publishLogs.value).take(PUBLISH_LOGS_LIMIT)
            persistLocked()
        }
    }

    fun enqueueScheduledPost(post: ScheduledChannelPost): ScheduledChannelPost {
        synchronized(lock) {
            val safePost = post.copy(
                channelTarget = SecretMasker.sanitizeText(post.channelTarget.trim()),
                productTitle = SecretMasker.sanitizeText(post.productTitle.trim()).take(100),
                captionText = SecretMasker.sanitizeText(post.captionText.trim()).take(4000),
                imageUrl = BaleFileReference.stripTokenToFilePath(post.imageUrl)
            )
            _scheduledPosts.value = (listOf(safePost) + _scheduledPosts.value.filterNot { it.id == safePost.id })
                .sortedBy { it.scheduledForEpochMs }
                .take(SCHEDULED_LIMIT)
            persistLocked()
            return safePost
        }
    }

    fun getScheduledPostById(postId: String): ScheduledChannelPost? {
        synchronized(lock) {
            return _scheduledPosts.value.firstOrNull { it.id == postId }
        }
    }

    fun getDueScheduledPosts(nowEpochMs: Long = System.currentTimeMillis()): List<ScheduledChannelPost> {
        synchronized(lock) {
            return _scheduledPosts.value.filter {
                it.status == ScheduledChannelPost.STATUS_PENDING && it.scheduledForEpochMs <= nowEpochMs
            }
        }
    }

    fun updateScheduledStatus(postId: String, newStatus: String) {
        synchronized(lock) {
            var changed = false
            val updated = _scheduledPosts.value.map { item ->
                if (item.id == postId) {
                    changed = true
                    item.copy(status = newStatus)
                } else {
                    item
                }
            }
            if (changed) {
                _scheduledPosts.value = updated
                persistLocked()
            }
        }
    }

    fun cancelScheduledPost(postId: String) {
        updateScheduledStatus(postId, ScheduledChannelPost.STATUS_CANCELLED)
    }

    private fun loadFromDisk() {
        synchronized(lock) {
            if (!storageFile.exists()) return
            runCatching {
                val raw = storageFile.readText(Charsets.UTF_8)
                if (raw.isBlank()) return
                val root = JSONObject(raw)

                val logsArr = root.optJSONArray("publishLogs") ?: JSONArray()
                val loadedLogs = mutableListOf<ChannelPublishLogEntry>()
                for (i in 0 until logsArr.length()) {
                    val o = logsArr.optJSONObject(i) ?: continue
                    val id = o.optString("id", "").trim()
                    if (id.isBlank()) continue
                    loadedLogs.add(
                        ChannelPublishLogEntry(
                            id = id,
                            timestampEpochMs = o.optLong("timestampEpochMs", 0L),
                            channelTarget = o.optString("channelTarget", ""),
                            productId = o.optString("productId", ""),
                            productTitle = o.optString("productTitle", ""),
                            success = o.optBoolean("success", false),
                            messageId = o.optLong("messageId", 0L),
                            skippedAsDuplicate = o.optBoolean("skippedAsDuplicate", false),
                            isScheduledRun = o.optBoolean("isScheduledRun", false),
                            isAutoPublish = o.optBoolean("isAutoPublish", false),
                            detailFa = o.optString("detailFa", "")
                        )
                    )
                }
                _publishLogs.value = loadedLogs.take(PUBLISH_LOGS_LIMIT)

                val schedArr = root.optJSONArray("scheduledPosts") ?: JSONArray()
                val loadedSched = mutableListOf<ScheduledChannelPost>()
                for (i in 0 until schedArr.length()) {
                    val o = schedArr.optJSONObject(i) ?: continue
                    val id = o.optString("id", "").trim()
                    if (id.isBlank()) continue
                    loadedSched.add(
                        ScheduledChannelPost(
                            id = id,
                            productId = o.optString("productId", ""),
                            productTitle = o.optString("productTitle", ""),
                            priceToman = o.optLong("priceToman", 0L),
                            imageUrl = BaleFileReference.stripTokenToFilePath(o.optString("imageUrl", "")),
                            channelTarget = o.optString("channelTarget", ""),
                            captionText = o.optString("captionText", ""),
                            buttonsJson = o.optString("buttonsJson", ""),
                            scheduledForEpochMs = o.optLong("scheduledForEpochMs", 0L),
                            createdAtEpochMs = o.optLong("createdAtEpochMs", 0L),
                            status = o.optString("status", ScheduledChannelPost.STATUS_PENDING)
                        )
                    )
                }
                _scheduledPosts.value = loadedSched.take(SCHEDULED_LIMIT)
            }.onFailure { err ->
                if (BuildConfig.DEBUG) Log.w(TAG, "Failed to load channel publish store: ${err.message}")
            }
        }
    }

    private fun persistLocked() {
        runCatching {
            val logsArr = JSONArray()
            _publishLogs.value.take(PUBLISH_LOGS_LIMIT).forEach { e ->
                logsArr.put(
                    JSONObject()
                        .put("id", e.id)
                        .put("timestampEpochMs", e.timestampEpochMs)
                        .put("channelTarget", e.channelTarget)
                        .put("productId", e.productId)
                        .put("productTitle", e.productTitle)
                        .put("success", e.success)
                        .put("messageId", e.messageId)
                        .put("skippedAsDuplicate", e.skippedAsDuplicate)
                        .put("isScheduledRun", e.isScheduledRun)
                        .put("isAutoPublish", e.isAutoPublish)
                        .put("detailFa", e.detailFa)
                )
            }
            val schedArr = JSONArray()
            _scheduledPosts.value.take(SCHEDULED_LIMIT).forEach { s ->
                schedArr.put(
                    JSONObject()
                        .put("id", s.id)
                        .put("productId", s.productId)
                        .put("productTitle", s.productTitle)
                        .put("priceToman", s.priceToman)
                        .put("imageUrl", BaleFileReference.stripTokenToFilePath(s.imageUrl).orEmpty())
                        .put("channelTarget", s.channelTarget)
                        .put("captionText", s.captionText)
                        .put("buttonsJson", s.buttonsJson)
                        .put("scheduledForEpochMs", s.scheduledForEpochMs)
                        .put("createdAtEpochMs", s.createdAtEpochMs)
                        .put("status", s.status)
                )
            }
            val root = JSONObject()
                .put("publishLogs", logsArr)
                .put("scheduledPosts", schedArr)

            val tmp = File(storageFile.parentFile, "${storageFile.name}.tmp")
            tmp.writeText(root.toString(), Charsets.UTF_8)
            if (!tmp.renameTo(storageFile)) {
                storageFile.writeText(root.toString(), Charsets.UTF_8)
                tmp.delete()
            }
        }.onFailure { err ->
            if (BuildConfig.DEBUG) Log.w(TAG, "Failed to persist channel publish store: ${err.message}")
        }
    }
}
