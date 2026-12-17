package com.example.data.local

import android.content.Context
import com.example.data.remote.KnowledgeSyncPayload
import com.example.util.SecretMasker
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

enum class KnowledgeSyncStatus(val faLabel: String) {
    SENT("ارسال شد"),
    PENDING("در انتظار"),
    ERROR("خطا");

    companion object {
        fun fromRaw(raw: String?): KnowledgeSyncStatus =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: PENDING
    }
}

enum class KnowledgeSyncOpType {
    UPSERT,
    DELETE;

    companion object {
        fun fromRaw(raw: String?): KnowledgeSyncOpType =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: UPSERT
    }
}

data class KnowledgeItemSyncRecord(
    val itemId: String,
    val status: KnowledgeSyncStatus,
    val updatedAtEpochMs: Long = System.currentTimeMillis(),
    val lastSyncedEpochMs: Long = 0L,
    val lastErrorFa: String = ""
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("itemId", itemId)
        put("status", status.name)
        put("updatedAtEpochMs", updatedAtEpochMs)
        put("lastSyncedEpochMs", lastSyncedEpochMs)
        put("lastErrorFa", lastErrorFa)
    }

    companion object {
        fun fromJson(obj: JSONObject): KnowledgeItemSyncRecord? {
            val id = obj.optString("itemId").trim()
            if (id.isBlank()) return null
            return KnowledgeItemSyncRecord(
                itemId = id,
                status = KnowledgeSyncStatus.fromRaw(obj.optString("status")),
                updatedAtEpochMs = obj.optLong("updatedAtEpochMs", 0L),
                lastSyncedEpochMs = obj.optLong("lastSyncedEpochMs", 0L),
                lastErrorFa = obj.optString("lastErrorFa", "")
            )
        }
    }
}

data class PendingKnowledgeSyncOp(
    val itemId: String,
    val opType: KnowledgeSyncOpType,
    val type: String = "faq",
    val title: String = "",
    val content: String = "",
    val price: Long? = null,
    val active: Boolean = true,
    val updatedAtIso: String = KnowledgeSyncPayload.formatIso8601Utc(System.currentTimeMillis()),
    val queuedAtEpochMs: Long = System.currentTimeMillis(),
    val attemptCount: Int = 0,
    val lastErrorFa: String = ""
) {
    fun toPayload(): KnowledgeSyncPayload = KnowledgeSyncPayload(
        id = itemId,
        type = type,
        title = title,
        content = content,
        price = price,
        active = active,
        updatedAt = updatedAtIso
    )

    fun toJson(): JSONObject = JSONObject().apply {
        put("itemId", itemId)
        put("opType", opType.name)
        put("type", type)
        put("title", title)
        put("content", content)
        put("price", price ?: JSONObject.NULL)
        put("active", active)
        put("updatedAtIso", updatedAtIso)
        put("queuedAtEpochMs", queuedAtEpochMs)
        put("attemptCount", attemptCount)
        put("lastErrorFa", lastErrorFa)
    }

    companion object {
        fun fromJson(obj: JSONObject): PendingKnowledgeSyncOp? {
            val itemId = obj.optString("itemId").trim()
            if (itemId.isBlank()) return null
            val priceVal = if (obj.has("price") && !obj.isNull("price")) {
                obj.optLong("price", -1L).takeIf { it >= 0L }
            } else null
            return PendingKnowledgeSyncOp(
                itemId = itemId,
                opType = KnowledgeSyncOpType.fromRaw(obj.optString("opType")),
                type = obj.optString("type", "faq").ifBlank { "faq" },
                title = obj.optString("title", ""),
                content = obj.optString("content", ""),
                price = priceVal,
                active = obj.optBoolean("active", true),
                updatedAtIso = obj.optString("updatedAtIso", "")
                    .ifBlank { KnowledgeSyncPayload.formatIso8601Utc(System.currentTimeMillis()) },
                queuedAtEpochMs = obj.optLong("queuedAtEpochMs", System.currentTimeMillis()),
                attemptCount = obj.optInt("attemptCount", 0).coerceAtLeast(0),
                lastErrorFa = obj.optString("lastErrorFa", "")
            )
        }
    }
}

/**
 * Atomic persistent JSON store tracking:
 * 1) Per-item knowledge server sync status (`SENT`, `PENDING`, `ERROR`)
 * 2) Pending offline UPSERT/DELETE operations to flush automatically when internet returns.
 *
 * Security guarantee: NEVER persists `serverAdminKey` or any Bearer/API credentials on disk.
 */
class KnowledgeServerSyncStore(
    private val storageFile: File
) {
    constructor(context: Context) : this(
        File(context.applicationContext.filesDir, FILE_NAME)
    )

    private val mutex = Mutex()

    private val initialLoaded = loadFromDisk()
    private val _statuses = MutableStateFlow(initialLoaded.first)
    val statuses: StateFlow<Map<String, KnowledgeItemSyncRecord>> = _statuses.asStateFlow()

    private val _pendingOps = MutableStateFlow(initialLoaded.second)
    val pendingOps: StateFlow<List<PendingKnowledgeSyncOp>> = _pendingOps.asStateFlow()

    suspend fun enqueueUpsert(
        payload: KnowledgeSyncPayload,
        status: KnowledgeSyncStatus = KnowledgeSyncStatus.PENDING,
        errorFa: String = "",
        nowMs: Long = System.currentTimeMillis()
    ) = mutex.withLock {
        val nextOp = PendingKnowledgeSyncOp(
            itemId = payload.id,
            opType = KnowledgeSyncOpType.UPSERT,
            type = payload.type,
            title = payload.title,
            content = payload.content,
            price = payload.price,
            active = payload.active,
            updatedAtIso = payload.updatedAt,
            queuedAtEpochMs = nowMs,
            attemptCount = 0,
            lastErrorFa = SecretMasker.sanitizeForLog(errorFa).take(220)
        )
        val filtered = _pendingOps.value.filterNot { it.itemId == payload.id }
        val updatedQueue = (filtered + nextOp).takeLast(MAX_QUEUE_SIZE)
        val updatedStatuses = _statuses.value.toMutableMap().apply {
            val prev = get(payload.id)
            put(
                payload.id,
                KnowledgeItemSyncRecord(
                    itemId = payload.id,
                    status = status,
                    updatedAtEpochMs = nowMs,
                    lastSyncedEpochMs = prev?.lastSyncedEpochMs ?: 0L,
                    lastErrorFa = SecretMasker.sanitizeForLog(errorFa).take(220)
                )
            )
        }
        persistLocked(updatedStatuses, updatedQueue)
    }

    suspend fun enqueueDelete(
        itemId: String,
        status: KnowledgeSyncStatus = KnowledgeSyncStatus.PENDING,
        errorFa: String = "",
        nowMs: Long = System.currentTimeMillis()
    ) = mutex.withLock {
        val cleanId = itemId.trim()
        if (cleanId.isBlank()) return@withLock
        val nextOp = PendingKnowledgeSyncOp(
            itemId = cleanId,
            opType = KnowledgeSyncOpType.DELETE,
            queuedAtEpochMs = nowMs,
            attemptCount = 0,
            lastErrorFa = SecretMasker.sanitizeForLog(errorFa).take(220)
        )
        val filtered = _pendingOps.value.filterNot { it.itemId == cleanId }
        val updatedQueue = (filtered + nextOp).takeLast(MAX_QUEUE_SIZE)
        val updatedStatuses = _statuses.value.toMutableMap().apply {
            val prev = get(cleanId)
            put(
                cleanId,
                KnowledgeItemSyncRecord(
                    itemId = cleanId,
                    status = status,
                    updatedAtEpochMs = nowMs,
                    lastSyncedEpochMs = prev?.lastSyncedEpochMs ?: 0L,
                    lastErrorFa = SecretMasker.sanitizeForLog(errorFa).take(220)
                )
            )
        }
        persistLocked(updatedStatuses, updatedQueue)
    }

    suspend fun markSent(
        itemId: String,
        opType: KnowledgeSyncOpType,
        nowMs: Long = System.currentTimeMillis()
    ) = mutex.withLock {
        val cleanId = itemId.trim()
        if (cleanId.isBlank()) return@withLock
        val updatedQueue = _pendingOps.value.filterNot { it.itemId == cleanId }
        val updatedStatuses = _statuses.value.toMutableMap().apply {
            if (opType == KnowledgeSyncOpType.DELETE) {
                remove(cleanId)
            } else {
                put(
                    cleanId,
                    KnowledgeItemSyncRecord(
                        itemId = cleanId,
                        status = KnowledgeSyncStatus.SENT,
                        updatedAtEpochMs = nowMs,
                        lastSyncedEpochMs = nowMs,
                        lastErrorFa = ""
                    )
                )
            }
        }
        persistLocked(updatedStatuses, updatedQueue)
    }

    suspend fun markError(
        itemId: String,
        errorFa: String,
        keepInQueue: Boolean,
        nowMs: Long = System.currentTimeMillis()
    ) = mutex.withLock {
        val cleanId = itemId.trim()
        if (cleanId.isBlank()) return@withLock
        val safeErr = SecretMasker.sanitizeForLog(errorFa).take(220)
        val updatedQueue = if (keepInQueue) {
            _pendingOps.value.map { op ->
                if (op.itemId == cleanId) {
                    op.copy(attemptCount = op.attemptCount + 1, lastErrorFa = safeErr)
                } else op
            }
        } else {
            _pendingOps.value.filterNot { it.itemId == cleanId }
        }
        val updatedStatuses = _statuses.value.toMutableMap().apply {
            val prev = get(cleanId)
            put(
                cleanId,
                KnowledgeItemSyncRecord(
                    itemId = cleanId,
                    status = KnowledgeSyncStatus.ERROR,
                    updatedAtEpochMs = nowMs,
                    lastSyncedEpochMs = prev?.lastSyncedEpochMs ?: 0L,
                    lastErrorFa = safeErr
                )
            )
        }
        persistLocked(updatedStatuses, updatedQueue)
    }

    suspend fun markPendingRetry(
        itemId: String,
        errorFa: String,
        nowMs: Long = System.currentTimeMillis()
    ) = mutex.withLock {
        val cleanId = itemId.trim()
        if (cleanId.isBlank()) return@withLock
        val safeErr = SecretMasker.sanitizeForLog(errorFa).take(220)
        val updatedQueue = _pendingOps.value.map { op ->
            if (op.itemId == cleanId) {
                op.copy(attemptCount = op.attemptCount + 1, lastErrorFa = safeErr)
            } else op
        }
        val updatedStatuses = _statuses.value.toMutableMap().apply {
            val prev = get(cleanId)
            put(
                cleanId,
                KnowledgeItemSyncRecord(
                    itemId = cleanId,
                    status = KnowledgeSyncStatus.PENDING,
                    updatedAtEpochMs = nowMs,
                    lastSyncedEpochMs = prev?.lastSyncedEpochMs ?: 0L,
                    lastErrorFa = safeErr
                )
            )
        }
        persistLocked(updatedStatuses, updatedQueue)
    }

    suspend fun pendingSnapshot(): List<PendingKnowledgeSyncOp> = mutex.withLock {
        _pendingOps.value.toList()
    }

    private fun loadFromDisk(): Pair<Map<String, KnowledgeItemSyncRecord>, List<PendingKnowledgeSyncOp>> {
        return runCatching {
            if (!storageFile.exists()) return emptyMap<String, KnowledgeItemSyncRecord>() to emptyList()
            val raw = storageFile.readText(Charsets.UTF_8).trim()
            if (raw.isBlank()) return emptyMap<String, KnowledgeItemSyncRecord>() to emptyList()
            val root = JSONObject(raw)
            val statusArr = root.optJSONArray("statuses")
            val statusMap = linkedMapOf<String, KnowledgeItemSyncRecord>()
            if (statusArr != null) {
                for (i in 0 until statusArr.length()) {
                    val obj = statusArr.optJSONObject(i) ?: continue
                    val rec = KnowledgeItemSyncRecord.fromJson(obj) ?: continue
                    statusMap[rec.itemId] = rec
                }
            }
            val queueArr = root.optJSONArray("pendingOps")
            val queueList = buildList {
                if (queueArr != null) {
                    for (i in 0 until queueArr.length()) {
                        val obj = queueArr.optJSONObject(i) ?: continue
                        val op = PendingKnowledgeSyncOp.fromJson(obj) ?: continue
                        add(op)
                    }
                }
            }
            statusMap to queueList
        }.getOrDefault(emptyMap<String, KnowledgeItemSyncRecord>() to emptyList())
    }

    private fun persistLocked(
        statuses: Map<String, KnowledgeItemSyncRecord>,
        pendingOps: List<PendingKnowledgeSyncOp>
    ) {
        _statuses.value = statuses
        _pendingOps.value = pendingOps
        runCatching {
            storageFile.parentFile?.mkdirs()
            val root = JSONObject().apply {
                val statusArr = JSONArray()
                statuses.values.forEach { statusArr.put(it.toJson()) }
                put("statuses", statusArr)

                val queueArr = JSONArray()
                pendingOps.forEach { queueArr.put(it.toJson()) }
                put("pendingOps", queueArr)
            }
            val tmp = File(storageFile.parentFile, "${storageFile.name}.tmp")
            tmp.writeText(root.toString(), Charsets.UTF_8)
            if (!tmp.renameTo(storageFile)) {
                storageFile.writeText(root.toString(), Charsets.UTF_8)
                tmp.delete()
            }
        }
    }

    companion object {
        private const val FILE_NAME = "knowledge_server_sync.json"
        const val MAX_QUEUE_SIZE = 500
    }
}
