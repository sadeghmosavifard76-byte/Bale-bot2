package com.example.data.local

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
import java.util.UUID

data class QueuedOutboundMessage(
    val id: String = UUID.randomUUID().toString(),
    val chatId: String,
    val text: String,
    val replyMarkupJson: String? = null,
    val menuTag: String? = null,
    val sourceTag: String = "AUTO_REPLY",
    val dedupeFingerprint: String = buildFingerprint(chatId, text, replyMarkupJson),
    val createdAtEpochMs: Long = System.currentTimeMillis(),
    val attemptCount: Int = 0,
    val lastErrorFa: String = ""
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("chatId", chatId)
        put("text", text)
        if (!replyMarkupJson.isNullOrBlank()) put("replyMarkupJson", replyMarkupJson)
        if (!menuTag.isNullOrBlank()) put("menuTag", menuTag)
        put("sourceTag", sourceTag)
        put("dedupeFingerprint", dedupeFingerprint)
        put("createdAtEpochMs", createdAtEpochMs)
        put("attemptCount", attemptCount)
        put("lastErrorFa", lastErrorFa)
    }

    companion object {
        fun buildFingerprint(chatId: String, text: String, replyMarkupJson: String?): String {
            val raw = "${chatId.trim()}|${text.trim()}|${replyMarkupJson.orEmpty().trim()}"
            val digest = MessageDigest.getInstance("SHA-256").digest(raw.toByteArray(Charsets.UTF_8))
            return digest.joinToString("") { "%02x".format(it) }
        }

        fun fromJson(obj: JSONObject): QueuedOutboundMessage? {
            val chatId = obj.optString("chatId", "").trim()
            val text = obj.optString("text", "")
            if (chatId.isBlank() || text.isBlank()) return null
            val markup = obj.optString("replyMarkupJson", "").takeIf { it.isNotBlank() }
            return QueuedOutboundMessage(
                id = obj.optString("id", "").ifBlank { UUID.randomUUID().toString() },
                chatId = chatId,
                text = text,
                replyMarkupJson = markup,
                menuTag = obj.optString("menuTag", "").takeIf { it.isNotBlank() },
                sourceTag = obj.optString("sourceTag", "AUTO_REPLY").ifBlank { "AUTO_REPLY" },
                dedupeFingerprint = obj.optString("dedupeFingerprint", "")
                    .ifBlank { buildFingerprint(chatId, text, markup) },
                createdAtEpochMs = obj.optLong("createdAtEpochMs", System.currentTimeMillis()),
                attemptCount = obj.optInt("attemptCount", 0).coerceAtLeast(0),
                lastErrorFa = obj.optString("lastErrorFa", "")
            )
        }
    }
}

/**
 * Atomic, persistent JSON queue for outbound Bale messages that could not be sent while offline.
 *
 * Security & Reliability Guarantees:
 * - NEVER stores the bot token or any API key on disk.
 * - Deduplicates identical messages by SHA-256 fingerprint before adding to queue.
 * - Bounded size (max 200 items) and 24-hour expiration to prevent stale message floods.
 * - All queued items MUST be flushed through `BaleBotService.sendMessage(..., bypassDedupe = false)`
 *   so every retry passes through `OutboundGuard`.
 */
class OfflineOutboundQueueStore(
    private val storageFile: File
) {
    constructor(context: Context) : this(
        File(context.applicationContext.filesDir, FILE_NAME)
    )

    private val mutex = Mutex()
    private val _queuedMessages = MutableStateFlow(loadFromDisk())
    val queuedMessages: StateFlow<List<QueuedOutboundMessage>> = _queuedMessages.asStateFlow()

    val currentCount: Int
        get() = _queuedMessages.value.size

    suspend fun enqueue(
        chatId: String,
        text: String,
        replyMarkupJson: String? = null,
        menuTag: String? = null,
        sourceTag: String = "AUTO_REPLY",
        lastErrorFa: String = "",
        nowMs: Long = System.currentTimeMillis()
    ): QueuedOutboundMessage? = mutex.withLock {
        val cleanChat = chatId.trim()
        val cleanText = text.trim()
        if (cleanChat.isBlank() || cleanText.isBlank()) return@withLock null

        val fingerprint = QueuedOutboundMessage.buildFingerprint(cleanChat, cleanText, replyMarkupJson)
        val current = _queuedMessages.value.filter { nowMs - it.createdAtEpochMs <= MAX_ITEM_AGE_MS }

        // Deduplicate already-queued identical message
        val existing = current.firstOrNull { it.dedupeFingerprint == fingerprint }
        if (existing != null) {
            return@withLock existing
        }

        val item = QueuedOutboundMessage(
            chatId = cleanChat,
            text = cleanText,
            replyMarkupJson = replyMarkupJson?.takeIf { it.isNotBlank() },
            menuTag = menuTag?.takeIf { it.isNotBlank() },
            sourceTag = sourceTag.ifBlank { "AUTO_REPLY" },
            dedupeFingerprint = fingerprint,
            createdAtEpochMs = nowMs,
            attemptCount = 0,
            lastErrorFa = lastErrorFa.take(200)
        )
        val updated = (current + item).takeLast(MAX_QUEUE_SIZE)
        persistLocked(updated)
        item
    }

    suspend fun snapshot(nowMs: Long = System.currentTimeMillis()): List<QueuedOutboundMessage> = mutex.withLock {
        val valid = _queuedMessages.value.filter { nowMs - it.createdAtEpochMs <= MAX_ITEM_AGE_MS }
        if (valid.size != _queuedMessages.value.size) {
            persistLocked(valid)
        }
        valid
    }

    suspend fun remove(id: String) = mutex.withLock {
        val updated = _queuedMessages.value.filterNot { it.id == id }
        if (updated.size != _queuedMessages.value.size) {
            persistLocked(updated)
        }
    }

    suspend fun recordFailedAttempt(
        id: String,
        errorFa: String,
        maxAttempts: Int = MAX_FLUSH_ATTEMPTS
    ): Boolean = mutex.withLock {
        var dropped = false
        val updated = _queuedMessages.value.mapNotNull { item ->
            if (item.id != id) {
                item
            } else {
                val nextCount = item.attemptCount + 1
                if (nextCount >= maxAttempts) {
                    dropped = true
                    null
                } else {
                    item.copy(
                        attemptCount = nextCount,
                        lastErrorFa = errorFa.take(200)
                    )
                }
            }
        }
        persistLocked(updated)
        dropped
    }

    suspend fun clear() = mutex.withLock {
        persistLocked(emptyList())
    }

    /**
     * Flushes queued outbound messages strictly through [BaleBotService.sendMessage] with
     * `bypassDedupe = false` so every retried send passes through [com.example.data.remote.OutboundGuard]
     * and never causes duplicate customer messages.
     */
    suspend fun flushTo(
        token: String,
        baleService: com.example.data.remote.BaleBotService,
        nowMs: Long = System.currentTimeMillis()
    ): OfflineQueueFlushResult {
        if (token.isBlank()) {
            return OfflineQueueFlushResult(
                sentCount = 0,
                droppedCount = 0,
                remainingCount = currentCount,
                stoppedOnNetworkError = false
            )
        }
        val items = snapshot(nowMs)
        if (items.isEmpty()) {
            return OfflineQueueFlushResult(0, 0, 0, false)
        }
        var sent = 0
        var dropped = 0
        var stoppedOnNet = false

        for (item in items) {
            val markupObj = item.replyMarkupJson?.let { raw ->
                runCatching { JSONObject(raw) }.getOrNull()
            }
            val sendRes = baleService.sendMessage(
                token = token,
                chatId = item.chatId,
                text = item.text,
                replyMarkup = markupObj,
                menuTag = item.menuTag,
                bypassDedupe = false,
                allowOfflineQueue = false
            )
            if (sendRes.isSuccess) {
                remove(item.id)
                sent++
            } else {
                val errMsg = com.example.util.SecretMasker.safeMessage(
                    sendRes.exceptionOrNull(),
                    "خطای ارسال مجدد صف آفلاین"
                )
                val isPermanent4xx = errMsg.contains("(۴۰۰)") ||
                    errMsg.contains("(۴۰۱)") ||
                    errMsg.contains("(۴۰۳)") ||
                    errMsg.contains("(۴۰۴)")
                if (isPermanent4xx) {
                    remove(item.id)
                    dropped++
                } else {
                    val wasDropped = recordFailedAttempt(item.id, errMsg)
                    if (wasDropped) dropped++
                    stoppedOnNet = true
                    break
                }
            }
        }
        return OfflineQueueFlushResult(
            sentCount = sent,
            droppedCount = dropped,
            remainingCount = currentCount,
            stoppedOnNetworkError = stoppedOnNet
        )
    }

    private fun loadFromDisk(): List<QueuedOutboundMessage> = runCatching {
        if (!storageFile.exists()) return emptyList()
        val raw = storageFile.readText(Charsets.UTF_8)
        if (raw.isBlank()) return emptyList()
        val arr = JSONArray(raw)
        buildList {
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val parsed = QueuedOutboundMessage.fromJson(obj) ?: continue
                add(parsed)
            }
        }
    }.getOrDefault(emptyList())

    private fun persistLocked(items: List<QueuedOutboundMessage>) {
        _queuedMessages.value = items
        runCatching {
            storageFile.parentFile?.mkdirs()
            val arr = JSONArray()
            items.forEach { arr.put(it.toJson()) }
            val tmp = File(storageFile.parentFile, "${storageFile.name}.tmp")
            tmp.writeText(arr.toString(), Charsets.UTF_8)
            if (!tmp.renameTo(storageFile)) {
                storageFile.writeText(arr.toString(), Charsets.UTF_8)
                tmp.delete()
            }
        }
    }

    companion object {
        private const val FILE_NAME = "offline_outbound_queue.json"
        const val MAX_QUEUE_SIZE = 200
        const val MAX_ITEM_AGE_MS = 24L * 60L * 60L * 1000L
        const val MAX_FLUSH_ATTEMPTS = 5
    }
}

data class OfflineQueueFlushResult(
    val sentCount: Int,
    val droppedCount: Int,
    val remainingCount: Int,
    val stoppedOnNetworkError: Boolean
)
