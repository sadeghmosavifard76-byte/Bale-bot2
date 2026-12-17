package com.example.service

import com.example.data.local.KnowledgeBaseStore
import com.example.data.local.KnowledgeItemSyncRecord
import com.example.data.local.KnowledgeServerSyncStore
import com.example.data.local.KnowledgeSyncOpType
import com.example.data.local.KnowledgeSyncStatus
import com.example.data.local.PendingKnowledgeSyncOp
import com.example.data.local.database.entities.KnowledgeFolderEntity
import com.example.data.local.database.entities.KnowledgeItemEntity
import com.example.data.model.AiTrainingItem
import com.example.data.model.BotSettings
import com.example.data.remote.BotServerApiClient
import com.example.data.remote.BotServerApiException
import com.example.data.remote.KnowledgeSyncPayload
import com.example.util.SecretMasker
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

data class KnowledgeSyncBatchResult(
    val sentCount: Int,
    val pendingCount: Int,
    val errorCount: Int,
    val summaryFa: String
)

/**
 * Coordinates synchronizing knowledge items (both foldered Room `KnowledgeItemEntity` and
 * legacy `AiTrainingItem`) with the remote Bale bot server (`PUT/DELETE /api/knowledge/{id}`),
 * keeping failed/offline operations in [KnowledgeServerSyncStore] and flushing automatically
 * once connectivity returns.
 */
class KnowledgeServerSyncCoordinator(
    private val syncStore: KnowledgeServerSyncStore,
    private val apiClient: BotServerApiClient,
    private val knowledgeBaseStore: KnowledgeBaseStore,
    private val legacyItemsProvider: suspend () -> List<AiTrainingItem> = { emptyList() },
    private val settingsProvider: suspend () -> BotSettings,
    private val isOnlineProvider: () -> Boolean = { true }
) {
    private val flushMutex = Mutex()

    val statuses: StateFlow<Map<String, KnowledgeItemSyncRecord>> = syncStore.statuses
    val pendingOps: StateFlow<List<PendingKnowledgeSyncOp>> = syncStore.pendingOps

    suspend fun syncFolderedItemUpsert(item: KnowledgeItemEntity, folderSlug: String? = null) {
        val resolvedSlug = folderSlug ?: knowledgeBaseStore.getAllFoldersOnce()
            .firstOrNull { it.id == item.folderId }
            ?.slug
            .orEmpty()
        val payload = toPayload(item, resolvedSlug)
        enqueueAndAttemptUpsert(payload)
    }

    suspend fun syncLegacyItemUpsert(item: AiTrainingItem, nowMs: Long = System.currentTimeMillis()) {
        val payload = toPayload(item, nowMs)
        enqueueAndAttemptUpsert(payload)
    }

    suspend fun syncItemDelete(itemId: String) {
        val cleanId = itemId.trim()
        if (cleanId.isBlank()) return
        val settings = settingsProvider()
        syncStore.enqueueDelete(
            itemId = cleanId,
            status = KnowledgeSyncStatus.PENDING
        )
        if (!settings.isServerConfigured) {
            syncStore.markPendingRetry(
                itemId = cleanId,
                errorFa = "آدرس سرور یا کلید مدیر هنوز در تنظیمات ذخیره نشده است."
            )
            return
        }
        if (!isOnlineProvider()) {
            syncStore.markPendingRetry(
                itemId = cleanId,
                errorFa = "اینترنت قطع است؛ حذف در صف ماند و بعداً به سرور ارسال می‌شود."
            )
            return
        }
        attemptSingleDelete(cleanId, settings)
    }

    suspend fun syncAllExisting(): KnowledgeSyncBatchResult = flushMutex.withLock {
        val settings = settingsProvider()
        val folders = knowledgeBaseStore.getAllFoldersOnce().associateBy { it.id }
        val folderedItems = knowledgeBaseStore.getAllItemsOnce()
        val legacyItems = runCatching { legacyItemsProvider() }.getOrDefault(emptyList())

        // Enqueue every existing foldered & legacy item if not superseded by a pending DELETE
        val pendingDeletes = syncStore.pendingSnapshot()
            .filter { it.opType == KnowledgeSyncOpType.DELETE }
            .map { it.itemId }
            .toSet()

        for (item in folderedItems) {
            if (item.id in pendingDeletes) continue
            val slug = folders[item.folderId]?.slug.orEmpty()
            val payload = toPayload(item, slug)
            syncStore.enqueueUpsert(payload, status = KnowledgeSyncStatus.PENDING)
        }
        val nowMs = System.currentTimeMillis()
        for (item in legacyItems) {
            if (item.id in pendingDeletes) continue
            val payload = toPayload(item, nowMs)
            syncStore.enqueueUpsert(payload, status = KnowledgeSyncStatus.PENDING)
        }

        if (!settings.isServerConfigured) {
            val totalPending = syncStore.pendingSnapshot().size
            return@withLock KnowledgeSyncBatchResult(
                sentCount = 0,
                pendingCount = totalPending,
                errorCount = 0,
                summaryFa = "برای ارسال به سرور، ابتدا آدرس HTTPS سرور و کلید مدیر را در تنظیمات «اتصال به سرور» ذخیره کنید ($totalPending مورد در صف ماند)."
            )
        }
        if (!isOnlineProvider()) {
            val totalPending = syncStore.pendingSnapshot().size
            return@withLock KnowledgeSyncBatchResult(
                sentCount = 0,
                pendingCount = totalPending,
                errorCount = 0,
                summaryFa = "اینترنت قطع است؛ $totalPending مورد در صف انتظار ماند و بعد از اتصال خودکار ارسال می‌شود."
            )
        }

        return@withLock executeFlushLocked(settings)
    }

    suspend fun flushPendingQueue(): KnowledgeSyncBatchResult = flushMutex.withLock {
        val pending = syncStore.pendingSnapshot()
        if (pending.isEmpty()) {
            return@withLock KnowledgeSyncBatchResult(0, 0, 0, "")
        }
        val settings = settingsProvider()
        if (!settings.isServerConfigured || !isOnlineProvider()) {
            return@withLock KnowledgeSyncBatchResult(
                sentCount = 0,
                pendingCount = pending.size,
                errorCount = 0,
                summaryFa = ""
            )
        }
        executeFlushLocked(settings)
    }

    private suspend fun enqueueAndAttemptUpsert(payload: KnowledgeSyncPayload) {
        syncStore.enqueueUpsert(payload, status = KnowledgeSyncStatus.PENDING)
        val settings = settingsProvider()
        if (!settings.isServerConfigured) {
            syncStore.markPendingRetry(
                itemId = payload.id,
                errorFa = "آدرس سرور یا کلید مدیر در تنظیمات وارد نشده است."
            )
            return
        }
        if (!isOnlineProvider()) {
            syncStore.markPendingRetry(
                itemId = payload.id,
                errorFa = "اینترنت قطع است؛ در صف ارسال به سرور قرار گرفت."
            )
            return
        }
        flushMutex.withLock {
            attemptSingleUpsert(payload, settings)
        }
    }

    private suspend fun executeFlushLocked(settings: BotSettings): KnowledgeSyncBatchResult {
        val ops = syncStore.pendingSnapshot()
        if (ops.isEmpty()) {
            return KnowledgeSyncBatchResult(0, 0, 0, "همه آموزش‌ها همگام‌سازی شده‌اند.")
        }

        var sent = 0
        var pending = 0
        var errors = 0

        for (op in ops) {
            val outcome = when (op.opType) {
                KnowledgeSyncOpType.UPSERT -> attemptSingleUpsert(op.toPayload(), settings)
                KnowledgeSyncOpType.DELETE -> attemptSingleDelete(op.itemId, settings)
            }
            when (outcome) {
                KnowledgeSyncStatus.SENT -> sent++
                KnowledgeSyncStatus.PENDING -> pending++
                KnowledgeSyncStatus.ERROR -> errors++
            }
        }

        val summary = buildString {
            append("همگام‌سازی آموزش‌ها: $sent مورد ارسال شد")
            if (pending > 0) append(" • $pending در انتظار")
            if (errors > 0) append(" • $errors خطا")
        }
        return KnowledgeSyncBatchResult(
            sentCount = sent,
            pendingCount = pending,
            errorCount = errors,
            summaryFa = summary
        )
    }

    private suspend fun attemptSingleUpsert(
        payload: KnowledgeSyncPayload,
        settings: BotSettings
    ): KnowledgeSyncStatus {
        val res = apiClient.upsertKnowledge(
            baseUrl = settings.botServerUrl,
            adminKey = settings.serverAdminKey,
            payload = payload
        )
        return if (res.isSuccess) {
            syncStore.markSent(payload.id, KnowledgeSyncOpType.UPSERT)
            KnowledgeSyncStatus.SENT
        } else {
            val err = res.exceptionOrNull()
            val apiErr = err as? BotServerApiException
            val isNetworkDrop = apiErr?.isTransient == true && apiErr.httpCode == null
            val safeMsg = SecretMasker.safeMessage(err, "خطا در ارسال به سرور")
            if (isNetworkDrop) {
                syncStore.markPendingRetry(payload.id, safeMsg)
                KnowledgeSyncStatus.PENDING
            } else {
                // Keep HTTP 5xx/429/408 in queue so manual "ارسال همه" / reconnect can still retry
                val retryableHttp = apiErr?.isTransient == true
                syncStore.markError(payload.id, safeMsg, keepInQueue = retryableHttp)
                KnowledgeSyncStatus.ERROR
            }
        }
    }

    private suspend fun attemptSingleDelete(
        itemId: String,
        settings: BotSettings
    ): KnowledgeSyncStatus {
        val res = apiClient.deleteKnowledge(
            baseUrl = settings.botServerUrl,
            adminKey = settings.serverAdminKey,
            knowledgeId = itemId
        )
        return if (res.isSuccess) {
            syncStore.markSent(itemId, KnowledgeSyncOpType.DELETE)
            KnowledgeSyncStatus.SENT
        } else {
            val err = res.exceptionOrNull()
            val apiErr = err as? BotServerApiException
            val isNetworkDrop = apiErr?.isTransient == true && apiErr.httpCode == null
            val safeMsg = SecretMasker.safeMessage(err, "خطا در حذف از سرور")
            if (isNetworkDrop) {
                syncStore.markPendingRetry(itemId, safeMsg)
                KnowledgeSyncStatus.PENDING
            } else {
                val retryableHttp = apiErr?.isTransient == true
                syncStore.markError(itemId, safeMsg, keepInQueue = retryableHttp)
                KnowledgeSyncStatus.ERROR
            }
        }
    }

    companion object {
        fun resolveContractType(
            folderId: String,
            folderSlug: String,
            title: String,
            content: String
        ): String {
            val slug = folderSlug.trim().lowercase()
            if (folderId == KnowledgeFolderEntity.ID_PRODUCTS || slug == "products" || slug == "product") {
                return "product"
            }
            if (folderId in setOf(
                    KnowledgeFolderEntity.ID_PRICING,
                    KnowledgeFolderEntity.ID_SHIPPING,
                    KnowledgeFolderEntity.ID_PAYMENT,
                    KnowledgeFolderEntity.ID_WARRANTY,
                    KnowledgeFolderEntity.ID_POLICIES
                ) || slug in setOf("pricing", "shipping", "payment", "warranty", "policies", "policy", "rule", "rules")
            ) {
                return "rule"
            }
            if (folderId in setOf(
                    KnowledgeFolderEntity.ID_FAQ,
                    KnowledgeFolderEntity.ID_SIZING,
                    KnowledgeFolderEntity.ID_CARE
                ) || slug in setOf("faq", "sizing", "care")
            ) {
                return "faq"
            }
            val combined = "$title $content".lowercase()
            return when {
                listOf("قانون", "سیاست", "ضمانت", "گارانتی", "ممنوع", "مرجوع").any { it in combined } -> "rule"
                listOf("مدل", "محصول", "موجودی", "قیمت").any { it in combined } -> "product"
                else -> "faq"
            }
        }

        fun extractOptionalPriceToman(type: String, title: String, content: String): Long? {
            if (type != "product") return null
            val ascii = SecretMasker.toAsciiDigits("$title\n$content")
            val match = Regex("(\\d[\\d,،\\.]{2,})\\s*(میلیون\\s*تومان|هزار\\s*تومان|تومان|ریال)")
                .find(ascii) ?: return null
            val digits = match.groupValues[1].replace(Regex("[,،.]"), "").toLongOrNull() ?: return null
            val unit = match.groupValues[2].replace(Regex("\\s+"), " ").trim()
            return when {
                "میلیون" in unit -> digits * 1_000_000L
                "هزار" in unit -> digits * 1_000L
                "ریال" in unit -> (digits / 10L).takeIf { it > 0L }
                else -> digits
            }
        }

        fun toPayload(item: KnowledgeItemEntity, folderSlug: String): KnowledgeSyncPayload {
            val type = resolveContractType(
                folderId = item.folderId,
                folderSlug = folderSlug,
                title = item.title,
                content = item.content
            )
            return KnowledgeSyncPayload(
                id = item.id,
                type = type,
                title = item.title.trim(),
                content = item.content.trim(),
                price = extractOptionalPriceToman(type, item.title, item.content),
                active = item.enabled,
                updatedAt = KnowledgeSyncPayload.formatIso8601Utc(item.updatedAtEpochMs)
            )
        }

        fun toPayload(item: AiTrainingItem, nowMs: Long = System.currentTimeMillis()): KnowledgeSyncPayload {
            val cat = item.category.trim().lowercase()
            val type = when {
                "محصول" in cat -> "product"
                listOf("قوانین", "قانون", "ارسال", "پرداخت", "قیمت").any { it in cat } -> "rule"
                else -> "faq"
            }
            return KnowledgeSyncPayload(
                id = item.id,
                type = type,
                title = item.title.trim(),
                content = item.content.trim(),
                price = extractOptionalPriceToman(type, item.title, item.content),
                active = item.enabled,
                updatedAt = KnowledgeSyncPayload.formatIso8601Utc(nowMs)
            )
        }
    }
}
