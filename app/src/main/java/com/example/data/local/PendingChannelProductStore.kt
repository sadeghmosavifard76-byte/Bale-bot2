package com.example.data.local

import android.content.Context
import android.util.Log
import com.example.BuildConfig
import com.example.data.model.BaleChannelPost
import com.example.data.model.ChannelAdminCheckResult
import com.example.data.model.ChannelExtractionLogEntry
import com.example.data.model.ChannelMonitorStatus
import com.example.data.model.PendingChannelProduct
import com.example.data.remote.BaleFileReference
import com.example.util.SecretMasker
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

private const val TAG = "PendingChannelStore"
private const val STORE_FILENAME = "pending_channel_products.json"
private const val SEEN_POSTS_LIMIT = 500
private const val LOGS_LIMIT = 40

class PendingChannelProductStore(
    private val storageFile: File
) {
    constructor(context: Context) : this(File(context.applicationContext.filesDir, STORE_FILENAME))

    private val lock = Any()
    private val _pendingProducts = MutableStateFlow<List<PendingChannelProduct>>(emptyList())
    val pendingProducts: StateFlow<List<PendingChannelProduct>> = _pendingProducts.asStateFlow()

    private val _channelStatuses = MutableStateFlow<List<ChannelMonitorStatus>>(emptyList())
    val channelStatuses: StateFlow<List<ChannelMonitorStatus>> = _channelStatuses.asStateFlow()

    private val _extractionLogs = MutableStateFlow<List<ChannelExtractionLogEntry>>(emptyList())
    val extractionLogs: StateFlow<List<ChannelExtractionLogEntry>> = _extractionLogs.asStateFlow()

    private val seenPostKeys = LinkedHashSet<String>()

    init {
        loadFromDisk()
    }

    fun hasSeenPost(channelId: String, messageId: Long): Boolean {
        if (channelId.isBlank() || messageId <= 0L) return false
        synchronized(lock) {
            return seenPostKeys.contains(postKey(channelId, messageId))
        }
    }

    fun markPostSeen(channelId: String, messageId: Long) {
        if (channelId.isBlank() || messageId <= 0L) return
        synchronized(lock) {
            seenPostKeys.add(postKey(channelId, messageId))
            trimSeenKeys()
            persistLocked()
        }
    }

    fun upsertPending(draft: PendingChannelProduct): Boolean {
        synchronized(lock) {
            val sanitizedDraft = draft.copy(
                rawPostText = SecretMasker.sanitizeText(draft.rawPostText),
                description = SecretMasker.sanitizeText(draft.description),
                imageUrl = BaleFileReference.stripTokenToFilePath(draft.imageUrl),
                paymentUrl = draft.paymentUrl?.takeIf { it.isNotBlank() && !BaleFileReference.containsBotToken(it) }
            )
            val existing = _pendingProducts.value
            val isNew = existing.none { it.id == sanitizedDraft.id }
            val updated = listOf(sanitizedDraft) + existing.filterNot { it.id == sanitizedDraft.id }
            _pendingProducts.value = updated.sortedByDescending { it.capturedAtEpochMs }
            if (sanitizedDraft.sourceChannelId.isNotBlank() && sanitizedDraft.sourceMessageId > 0L) {
                seenPostKeys.add(postKey(sanitizedDraft.sourceChannelId, sanitizedDraft.sourceMessageId))
                trimSeenKeys()
            }
            persistLocked()
            return isNew
        }
    }

    fun removePending(draftId: String) {
        synchronized(lock) {
            val next = _pendingProducts.value.filterNot { it.id == draftId }
            if (next.size != _pendingProducts.value.size) {
                _pendingProducts.value = next
                persistLocked()
            }
        }
    }

    fun clearAllPending() {
        synchronized(lock) {
            _pendingProducts.value = emptyList()
            persistLocked()
        }
    }

    fun recordAdminCheck(result: ChannelAdminCheckResult) {
        synchronized(lock) {
            val key = normalizeChannelKey(result.channelUsername.ifBlank { result.chatId.ifBlank { result.channelQuery } })
            val current = _channelStatuses.value.toMutableList()
            val idx = current.indexOfFirst {
                it.channelKey == key ||
                    (result.chatId.isNotBlank() && it.resolvedChatId == result.chatId)
            }
            val base = if (idx >= 0) current[idx] else ChannelMonitorStatus(channelKey = key)
            val updated = base.copy(
                channelKey = key,
                resolvedChatId = result.chatId.ifBlank { base.resolvedChatId },
                channelTitle = result.channelTitle.ifBlank { base.channelTitle },
                channelUsername = result.channelUsername.ifBlank { base.channelUsername },
                isBotAdmin = result.isBotAdmin,
                adminDetailFa = SecretMasker.sanitizeText(result.detailFa),
                lastAdminCheckEpochMs = result.checkedAtEpochMs,
                lastErrorFa = if (result.isBotAdmin == false) SecretMasker.sanitizeText(result.detailFa) else ""
            )
            if (idx >= 0) current[idx] = updated else current.add(0, updated)
            _channelStatuses.value = current
            appendLogLocked(
                channelLabel = updated.channelTitle.ifBlank { result.channelQuery },
                isError = result.isBotAdmin == false,
                messageFa = result.detailFa
            )
            persistLocked()
        }
    }

    fun recordChannelPostReceived(post: BaleChannelPost, extractedProductTitle: String? = null) {
        synchronized(lock) {
            val key = normalizeChannelKey(post.channelUsername.ifBlank { post.chatId })
            val current = _channelStatuses.value.toMutableList()
            val idx = current.indexOfFirst {
                it.channelKey == key || (post.chatId.isNotBlank() && it.resolvedChatId == post.chatId)
            }
            val nowMs = System.currentTimeMillis()
            val base = if (idx >= 0) current[idx] else ChannelMonitorStatus(channelKey = key)
            val isDuplicateUpdate = extractedProductTitle != null &&
                base.lastPostMessageId == post.messageId &&
                base.receivedPostCount > 0
            val updated = base.copy(
                channelKey = key,
                resolvedChatId = post.chatId.ifBlank { base.resolvedChatId },
                channelTitle = post.channelTitle.ifBlank { base.channelTitle },
                channelUsername = post.channelUsername.ifBlank { base.channelUsername },
                lastPostEpochMs = if (post.dateEpochSeconds > 0L) post.dateEpochSeconds * 1000L else nowMs,
                lastPostMessageId = post.messageId,
                lastPostPreview = SecretMasker.sanitizeText(post.text).take(80),
                lastPostWasEdited = post.isEdited,
                lastPostHadPhoto = !post.photoFileId.isNullOrBlank(),
                receivedPostCount = if (isDuplicateUpdate) base.receivedPostCount else base.receivedPostCount + 1,
                lastErrorFa = ""
            )
            if (idx >= 0) current[idx] = updated else current.add(0, updated)
            _channelStatuses.value = current
            val kindLabel = when {
                post.isForwarded -> "پست فورواردشده"
                post.isEdited -> "پست ویرایش‌شده"
                else -> "پست جدید"
            }
            val msg = if (!extractedProductTitle.isNullOrBlank()) {
                "$kindLabel #${post.messageId} دریافت و محصول «$extractedProductTitle» به صف تأیید اضافه شد."
            } else {
                "$kindLabel #${post.messageId} از کانال دریافت و برای تحلیل ارسال شد."
            }
            appendLogLocked(
                channelLabel = updated.channelTitle.ifBlank { updated.channelKey },
                isError = false,
                messageFa = msg
            )
            persistLocked()
        }
    }

    /**
     * Records a Persian rejection/skip log entry with its exact cause and updates channel monitor metadata
     * so managers can see why any channel post or forwarded post was skipped.
     */
    fun recordPostRejected(post: BaleChannelPost, reasonFa: String) {
        synchronized(lock) {
            val cleanReason = SecretMasker.sanitizeText(reasonFa).trim().take(200)
            val key = normalizeChannelKey(post.channelUsername.ifBlank { post.chatId })
            val current = _channelStatuses.value.toMutableList()
            val idx = current.indexOfFirst {
                it.channelKey == key || (post.chatId.isNotBlank() && it.resolvedChatId == post.chatId)
            }
            val nowMs = System.currentTimeMillis()
            val base = if (idx >= 0) current[idx] else ChannelMonitorStatus(channelKey = key)
            val updated = base.copy(
                channelKey = key,
                resolvedChatId = post.chatId.ifBlank { base.resolvedChatId },
                channelTitle = post.channelTitle.ifBlank { base.channelTitle },
                channelUsername = post.channelUsername.ifBlank { base.channelUsername },
                lastPostEpochMs = if (post.dateEpochSeconds > 0L) post.dateEpochSeconds * 1000L else base.lastPostEpochMs.takeIf { it > 0L } ?: nowMs,
                lastPostMessageId = if (post.messageId > 0L) post.messageId else base.lastPostMessageId,
                lastPostPreview = SecretMasker.sanitizeText(post.text).take(80).ifBlank { base.lastPostPreview },
                lastPostWasEdited = post.isEdited,
                lastPostHadPhoto = !post.photoFileId.isNullOrBlank(),
                lastErrorFa = cleanReason,
                lastErrorEpochMs = nowMs
            )
            if (idx >= 0) current[idx] = updated else current.add(0, updated)
            _channelStatuses.value = current

            val kindLabel = when {
                post.isForwarded -> "پست فورواردشده"
                post.isEdited -> "پست ویرایش‌شده"
                else -> "پست"
            }
            val idTag = if (post.messageId > 0L) " #${post.messageId}" else ""
            appendLogLocked(
                channelLabel = updated.channelTitle.ifBlank { updated.channelKey },
                isError = true,
                messageFa = "$kindLabel$idTag رد شد: $cleanReason"
            )
            persistLocked()
        }
    }

    fun recordChannelError(channelLabel: String, errorMessageFa: String) {
        synchronized(lock) {
            val cleanErr = SecretMasker.sanitizeText(errorMessageFa).take(180)
            val key = normalizeChannelKey(channelLabel)
            val current = _channelStatuses.value.toMutableList()
            val idx = current.indexOfFirst { it.channelKey == key }
            val nowMs = System.currentTimeMillis()
            if (idx >= 0) {
                current[idx] = current[idx].copy(lastErrorFa = cleanErr, lastErrorEpochMs = nowMs)
                _channelStatuses.value = current
            }
            appendLogLocked(channelLabel = channelLabel, isError = true, messageFa = cleanErr)
            persistLocked()
        }
    }

    private fun appendLogLocked(channelLabel: String, isError: Boolean, messageFa: String) {
        val entry = ChannelExtractionLogEntry(
            id = UUID.randomUUID().toString().take(8),
            timestampEpochMs = System.currentTimeMillis(),
            channelLabel = SecretMasker.sanitizeText(channelLabel).ifBlank { "کانال" },
            isError = isError,
            messageFa = SecretMasker.sanitizeText(messageFa).take(220)
        )
        _extractionLogs.value = (listOf(entry) + _extractionLogs.value).take(LOGS_LIMIT)
    }

    private fun normalizeChannelKey(raw: String): String =
        raw.trim().removePrefix("@").lowercase().ifBlank { "channel" }

    private fun postKey(channelId: String, messageId: Long): String = "${channelId.trim()}_$messageId"

    private fun trimSeenKeys() {
        while (seenPostKeys.size > SEEN_POSTS_LIMIT) {
            val first = seenPostKeys.firstOrNull() ?: break
            seenPostKeys.remove(first)
        }
    }

    private fun loadFromDisk() {
        synchronized(lock) {
            if (!storageFile.exists()) return
            runCatching {
                val raw = storageFile.readText(Charsets.UTF_8)
                if (raw.isBlank()) return
                val root = JSONObject(raw)
                val items = root.optJSONArray("items") ?: JSONArray()
                val loaded = mutableListOf<PendingChannelProduct>()
                for (i in 0 until items.length()) {
                    val obj = items.optJSONObject(i) ?: continue
                    val id = obj.optString("id", "").trim()
                    if (id.isBlank()) continue
                    loaded.add(
                        PendingChannelProduct(
                            id = id,
                            sourceChannelId = obj.optString("sourceChannelId", ""),
                            sourceChannelUsername = obj.optString("sourceChannelUsername", ""),
                            sourceChannelTitle = obj.optString("sourceChannelTitle", ""),
                            sourceMessageId = obj.optLong("sourceMessageId", 0L),
                            rawPostText = obj.optString("rawPostText", ""),
                            title = obj.optString("title", ""),
                            category = obj.optString("category", ""),
                            leatherType = obj.optString("leatherType", ""),
                            priceToman = obj.optLong("priceToman", 0L),
                            stockCount = obj.optLong("stockCount", 5L),
                            sizes = obj.optString("sizes", ""),
                            colors = obj.optString("colors", ""),
                            description = obj.optString("description", ""),
                            imageUrl = BaleFileReference.stripTokenToFilePath(obj.optString("imageUrl", "")),
                            paymentUrl = obj.optString("paymentUrl", "").ifBlank { null }?.takeIf { !BaleFileReference.containsBotToken(it) },
                            aiCompleted = obj.optBoolean("aiCompleted", false),
                            aiConfidence = obj.optInt("aiConfidence", 70),
                            aiNote = obj.optString("aiNote", ""),
                            capturedAtEpochMs = obj.optLong("capturedAtEpochMs", System.currentTimeMillis())
                        )
                    )
                }
                val seenArr = root.optJSONArray("seenKeys") ?: JSONArray()
                seenPostKeys.clear()
                for (i in 0 until seenArr.length()) {
                    val key = seenArr.optString(i, "")
                    if (key.isNotBlank()) seenPostKeys.add(key)
                }
                _pendingProducts.value = loaded.sortedByDescending { it.capturedAtEpochMs }

                val statusesArr = root.optJSONArray("channelStatuses") ?: JSONArray()
                val loadedStatuses = mutableListOf<ChannelMonitorStatus>()
                for (i in 0 until statusesArr.length()) {
                    val s = statusesArr.optJSONObject(i) ?: continue
                    val ck = s.optString("channelKey", "").trim()
                    if (ck.isBlank()) continue
                    loadedStatuses.add(
                        ChannelMonitorStatus(
                            channelKey = ck,
                            resolvedChatId = s.optString("resolvedChatId", ""),
                            channelTitle = s.optString("channelTitle", ""),
                            channelUsername = s.optString("channelUsername", ""),
                            isBotAdmin = if (s.has("isBotAdmin") && !s.isNull("isBotAdmin")) s.optBoolean("isBotAdmin") else null,
                            adminDetailFa = s.optString("adminDetailFa", ""),
                            lastAdminCheckEpochMs = s.optLong("lastAdminCheckEpochMs", 0L),
                            lastPostEpochMs = s.optLong("lastPostEpochMs", 0L),
                            lastPostMessageId = s.optLong("lastPostMessageId", 0L),
                            lastPostPreview = s.optString("lastPostPreview", ""),
                            lastPostWasEdited = s.optBoolean("lastPostWasEdited", false),
                            lastPostHadPhoto = s.optBoolean("lastPostHadPhoto", false),
                            receivedPostCount = s.optInt("receivedPostCount", 0),
                            lastErrorFa = s.optString("lastErrorFa", ""),
                            lastErrorEpochMs = s.optLong("lastErrorEpochMs", 0L)
                        )
                    )
                }
                _channelStatuses.value = loadedStatuses

                val logsArr = root.optJSONArray("extractionLogs") ?: JSONArray()
                val loadedLogs = mutableListOf<ChannelExtractionLogEntry>()
                for (i in 0 until logsArr.length()) {
                    val l = logsArr.optJSONObject(i) ?: continue
                    val lid = l.optString("id", "").trim()
                    if (lid.isBlank()) continue
                    loadedLogs.add(
                        ChannelExtractionLogEntry(
                            id = lid,
                            timestampEpochMs = l.optLong("timestampEpochMs", 0L),
                            channelLabel = l.optString("channelLabel", ""),
                            isError = l.optBoolean("isError", false),
                            messageFa = l.optString("messageFa", "")
                        )
                    )
                }
                _extractionLogs.value = loadedLogs.take(LOGS_LIMIT)
            }.onFailure { err ->
                if (BuildConfig.DEBUG) Log.w(TAG, "Failed to load pending channel drafts: ${err.message}")
            }
        }
    }

    private fun persistLocked() {
        runCatching {
            val items = JSONArray()
            _pendingProducts.value.forEach { d ->
                items.put(
                    JSONObject()
                        .put("id", d.id)
                        .put("sourceChannelId", d.sourceChannelId)
                        .put("sourceChannelUsername", d.sourceChannelUsername)
                        .put("sourceChannelTitle", d.sourceChannelTitle)
                        .put("sourceMessageId", d.sourceMessageId)
                        .put("rawPostText", SecretMasker.sanitizeText(d.rawPostText))
                        .put("title", SecretMasker.sanitizeText(d.title))
                        .put("category", d.category)
                        .put("leatherType", d.leatherType)
                        .put("priceToman", d.priceToman)
                        .put("stockCount", d.stockCount)
                        .put("sizes", d.sizes)
                        .put("colors", d.colors)
                        .put("description", SecretMasker.sanitizeText(d.description))
                        .put("imageUrl", BaleFileReference.stripTokenToFilePath(d.imageUrl).orEmpty())
                        .put("paymentUrl", d.paymentUrl?.takeIf { !BaleFileReference.containsBotToken(it) }.orEmpty())
                        .put("aiCompleted", d.aiCompleted)
                        .put("aiConfidence", d.aiConfidence)
                        .put("aiNote", d.aiNote)
                        .put("capturedAtEpochMs", d.capturedAtEpochMs)
                )
            }
            val seenArr = JSONArray()
            seenPostKeys.forEach { seenArr.put(it) }

            val statusesArr = JSONArray()
            _channelStatuses.value.forEach { s ->
                statusesArr.put(
                    JSONObject()
                        .put("channelKey", s.channelKey)
                        .put("resolvedChatId", s.resolvedChatId)
                        .put("channelTitle", s.channelTitle)
                        .put("channelUsername", s.channelUsername)
                        .put("isBotAdmin", s.isBotAdmin ?: JSONObject.NULL)
                        .put("adminDetailFa", s.adminDetailFa)
                        .put("lastAdminCheckEpochMs", s.lastAdminCheckEpochMs)
                        .put("lastPostEpochMs", s.lastPostEpochMs)
                        .put("lastPostMessageId", s.lastPostMessageId)
                        .put("lastPostPreview", s.lastPostPreview)
                        .put("lastPostWasEdited", s.lastPostWasEdited)
                        .put("lastPostHadPhoto", s.lastPostHadPhoto)
                        .put("receivedPostCount", s.receivedPostCount)
                        .put("lastErrorFa", s.lastErrorFa)
                        .put("lastErrorEpochMs", s.lastErrorEpochMs)
                )
            }

            val logsArr = JSONArray()
            _extractionLogs.value.take(LOGS_LIMIT).forEach { l ->
                logsArr.put(
                    JSONObject()
                        .put("id", l.id)
                        .put("timestampEpochMs", l.timestampEpochMs)
                        .put("channelLabel", l.channelLabel)
                        .put("isError", l.isError)
                        .put("messageFa", l.messageFa)
                )
            }

            val root = JSONObject()
                .put("items", items)
                .put("seenKeys", seenArr)
                .put("channelStatuses", statusesArr)
                .put("extractionLogs", logsArr)

            val tmp = File(storageFile.parentFile, "${storageFile.name}.tmp")
            tmp.writeText(root.toString(), Charsets.UTF_8)
            if (!tmp.renameTo(storageFile)) {
                storageFile.writeText(root.toString(), Charsets.UTF_8)
                tmp.delete()
            }
        }.onFailure { err ->
            if (BuildConfig.DEBUG) Log.w(TAG, "Failed to persist pending channel drafts: ${err.message}")
        }
    }
}
