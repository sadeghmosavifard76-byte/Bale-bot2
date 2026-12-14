package com.example.data.local

import com.example.data.local.database.dao.CrmCustomerMetaDao
import com.example.data.local.database.dao.FinancialEventDao
import com.example.data.local.database.dao.FollowUpScheduleDao
import com.example.data.local.database.entities.CrmCustomerMetaEntity
import com.example.data.local.database.entities.FinancialEventEntity
import com.example.data.local.database.entities.FollowUpScheduleEntity
import com.example.data.remote.BaleFileReference
import com.example.util.SecretMasker
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import java.util.UUID

/**
 * Room-backed store for Stage 8:
 * - Financial events ledger (PAYMENT_REQUESTED, LINK_OR_CARD_SENT, RECEIPT_SUBMITTED, PAYMENT_SUCCEEDED)
 * - Enriched CRM metadata (funnel stage, lead hotness, viewed products, manager notes, birthday opt-in)
 * - Automated WorkManager follow-up schedules
 */
class FinanceCrmFollowUpStore(
    private val financialEventDao: FinancialEventDao,
    private val crmMetaDao: CrmCustomerMetaDao,
    private val followUpDao: FollowUpScheduleDao
) {
    // ── Financial Events Ledger ───────────────────────────────────────────────────────────────

    fun observeFinancialEvents(): Flow<List<FinancialEventEntity>> = financialEventDao.observeAll()

    fun observeFinancialEventsForChat(chatId: String): Flow<List<FinancialEventEntity>> =
        financialEventDao.observeByChatId(chatId)

    suspend fun getAllFinancialEventsOnce(): List<FinancialEventEntity> = financialEventDao.getAllOnce()

    suspend fun getLatestFinancialEventForChat(chatId: String): FinancialEventEntity? =
        financialEventDao.getLatestForChat(chatId)

    suspend fun recordFinancialEvent(
        chatId: String,
        customerCode: String,
        customerName: String = "",
        orderCode: String = "",
        productTitle: String = "",
        amountToman: Long = 0L,
        gatewayType: String = "",
        trackingCode: String = "",
        eventType: String,
        financeStatus: String,
        receiptPhotoUrl: String? = null,
        receiptFileId: String? = null,
        receiptApproved: Boolean = false,
        note: String = "",
        timestampEpochMs: Long = System.currentTimeMillis()
    ): FinancialEventEntity {
        val safeNote = SecretMasker.sanitizeForLog(note.trim()).take(320)
        val safeTracking = trackingCode.trim().ifBlank { generateTrackingCode(eventType) }
        val entity = FinancialEventEntity(
            id = UUID.randomUUID().toString(),
            timestampEpochMs = timestampEpochMs,
            chatId = chatId.trim(),
            customerCode = customerCode.trim(),
            customerName = customerName.trim(),
            orderCode = orderCode.trim(),
            productTitle = productTitle.trim(),
            amountToman = amountToman.coerceAtLeast(0L),
            gatewayType = gatewayType.trim(),
            trackingCode = safeTracking,
            eventType = eventType,
            financeStatus = financeStatus,
            receiptPhotoUrl = BaleFileReference.stripTokenToFilePath(receiptPhotoUrl),
            receiptFileId = receiptFileId?.takeIf { it.isNotBlank() },
            receiptApproved = receiptApproved,
            note = safeNote,
            updatedAtEpochMs = timestampEpochMs
        )
        financialEventDao.upsert(entity)
        return entity
    }

    suspend fun updateFinancialStatus(eventId: String, newStatus: String) {
        if (eventId.isBlank()) return
        val normalized = if (newStatus in FinancialEventEntity.ALL_STATUSES) {
            newStatus
        } else {
            FinancialEventEntity.STATUS_AWAITING_PAYMENT
        }
        financialEventDao.updateStatus(
            id = eventId,
            status = normalized,
            updatedAt = System.currentTimeMillis()
        )
    }

    /**
     * Marks the receipt event as approved + PAID and logs a corresponding PAYMENT_SUCCEEDED ledger entry.
     */
    suspend fun approveReceiptAndMarkPaid(eventId: String): FinancialEventEntity? {
        val existing = financialEventDao.getById(eventId) ?: return null
        val now = System.currentTimeMillis()
        financialEventDao.approveReceiptAndMarkPaid(eventId, now)
        // Record the explicit PAYMENT_SUCCEEDED event so the ledger has a full audit trail
        val succeededEvent = if (existing.eventType != FinancialEventEntity.EVENT_PAYMENT_SUCCEEDED) {
            recordFinancialEvent(
                chatId = existing.chatId,
                customerCode = existing.customerCode,
                customerName = existing.customerName,
                orderCode = existing.orderCode,
                productTitle = existing.productTitle,
                amountToman = existing.amountToman,
                gatewayType = existing.gatewayType.ifBlank { "کارت‌به‌کارت / رسید" },
                trackingCode = existing.trackingCode,
                eventType = FinancialEventEntity.EVENT_PAYMENT_SUCCEEDED,
                financeStatus = FinancialEventEntity.STATUS_PAID,
                receiptPhotoUrl = existing.receiptPhotoUrl,
                receiptFileId = existing.receiptFileId,
                receiptApproved = true,
                note = "تأیید رسید توسط مدیر فروشگاه",
                timestampEpochMs = now
            )
        } else {
            existing.copy(
                receiptApproved = true,
                financeStatus = FinancialEventEntity.STATUS_PAID,
                updatedAtEpochMs = now
            )
        }
        // Promote CRM funnel to PAID_CUSTOMER
        updateFunnelStage(
            chatId = existing.chatId,
            stage = CrmCustomerMetaEntity.STAGE_PAID_CUSTOMER,
            hotnessScore = 100,
            forceStage = true
        )
        return succeededEvent
    }

    /**
     * Rejects a submitted receipt with a manager-provided reason, updating its status to RECEIPT_REJECTED
     * and keeping the customer in AWAITING_PAYMENT so they can resubmit a valid receipt.
     */
    suspend fun rejectReceipt(eventId: String, reason: String): FinancialEventEntity? {
        val existing = financialEventDao.getById(eventId) ?: return null
        val cleanReason = SecretMasker.sanitizeForLog(reason.trim()).ifBlank { "رسید ارسالی تأیید نشد" }.take(280)
        val noteWithReason = "دلیل رد رسید: $cleanReason"
        val now = System.currentTimeMillis()
        financialEventDao.rejectReceipt(eventId, noteWithReason, now)
        updateFunnelStage(
            chatId = existing.chatId,
            stage = CrmCustomerMetaEntity.STAGE_AWAITING_PAYMENT,
            hotnessScore = 80,
            forceStage = true
        )
        return existing.copy(
            receiptApproved = false,
            financeStatus = FinancialEventEntity.STATUS_RECEIPT_REJECTED,
            note = noteWithReason,
            updatedAtEpochMs = now
        )
    }

    // ── Enriched CRM Customer Meta ────────────────────────────────────────────────────────────

    fun observeCrmMetaMap(): Flow<Map<String, CrmCustomerMetaEntity>> =
        crmMetaDao.observeAll().map { list -> list.associateBy { it.chatId } }

    suspend fun getCrmMeta(chatId: String): CrmCustomerMetaEntity =
        crmMetaDao.getByChatId(chatId) ?: CrmCustomerMetaEntity(chatId = chatId)

    suspend fun getAllCrmMetaOnce(): List<CrmCustomerMetaEntity> = crmMetaDao.getAllOnce()

    suspend fun recordViewedProduct(chatId: String, productTitle: String) {
        val clean = productTitle.trim()
        if (chatId.isBlank() || clean.isBlank()) return
        val current = getCrmMeta(chatId)
        val existing = parseStringListJson(current.viewedProductsJson)
        val updated = (listOf(clean) + existing.filterNot { it.equals(clean, ignoreCase = true) }).take(20)
        val newStage = if (CrmCustomerMetaEntity.stageRank(current.funnelStage) <
            CrmCustomerMetaEntity.stageRank(CrmCustomerMetaEntity.STAGE_PRODUCT_INTEREST) &&
            current.funnelStage != CrmCustomerMetaEntity.STAGE_LOST_OR_COLD
        ) {
            CrmCustomerMetaEntity.STAGE_PRODUCT_INTEREST
        } else {
            current.funnelStage
        }
        val boostedHotness = maxOf(current.hotnessScore, (35 + updated.size * 5).coerceAtMost(85))
        crmMetaDao.upsert(
            current.copy(
                funnelStage = newStage,
                hotnessScore = boostedHotness,
                viewedProductsJson = encodeStringListJson(updated),
                updatedAtEpochMs = System.currentTimeMillis()
            )
        )
    }

    suspend fun updateFunnelStage(
        chatId: String,
        stage: String,
        hotnessScore: Int? = null,
        forceStage: Boolean = false
    ) {
        if (chatId.isBlank() || stage !in CrmCustomerMetaEntity.ALL_STAGES) return
        val current = getCrmMeta(chatId)
        val finalStage = if (forceStage ||
            CrmCustomerMetaEntity.stageRank(stage) >= CrmCustomerMetaEntity.stageRank(current.funnelStage)
        ) {
            stage
        } else {
            current.funnelStage
        }
        val finalHotness = (hotnessScore ?: current.hotnessScore).coerceIn(0, 100)
        crmMetaDao.upsert(
            current.copy(
                funnelStage = finalStage,
                hotnessScore = finalHotness,
                updatedAtEpochMs = System.currentTimeMillis()
            )
        )
    }

    suspend fun saveManagerNoteAndMeta(
        chatId: String,
        funnelStage: String? = null,
        hotnessScore: Int? = null,
        managerNotes: String? = null,
        birthdayOptIn: Boolean? = null
    ) {
        if (chatId.isBlank()) return
        val current = getCrmMeta(chatId)
        val nextStage = funnelStage?.takeIf { it in CrmCustomerMetaEntity.ALL_STAGES } ?: current.funnelStage
        val nextScore = (hotnessScore ?: current.hotnessScore).coerceIn(0, 100)
        val nextNotes = managerNotes?.let { SecretMasker.sanitizeForLog(it.trim()).take(1000) } ?: current.managerNotes
        val nextOptIn = birthdayOptIn ?: current.birthdayOptIn
        crmMetaDao.upsert(
            current.copy(
                funnelStage = nextStage,
                hotnessScore = nextScore,
                managerNotes = nextNotes,
                birthdayOptIn = nextOptIn,
                updatedAtEpochMs = System.currentTimeMillis()
            )
        )
    }

    suspend fun setBirthdayOptIn(chatId: String, optIn: Boolean) {
        if (chatId.isBlank()) return
        val current = getCrmMeta(chatId)
        crmMetaDao.upsert(
            current.copy(
                birthdayOptIn = optIn,
                updatedAtEpochMs = System.currentTimeMillis()
            )
        )
    }

    suspend fun markBirthdayWished(chatId: String, jalaliYear: Int) {
        if (chatId.isBlank() || jalaliYear <= 0) return
        val current = getCrmMeta(chatId)
        crmMetaDao.upsert(
            current.copy(
                lastBirthdayWishJalaliYear = jalaliYear,
                updatedAtEpochMs = System.currentTimeMillis()
            )
        )
    }

    // ── Follow-Up Schedules ───────────────────────────────────────────────────────────────────

    fun observeFollowUpSchedulesMap(): Flow<Map<String, FollowUpScheduleEntity>> =
        followUpDao.observeAll().map { list -> list.associateBy { it.chatId } }

    suspend fun getFollowUpSchedule(chatId: String): FollowUpScheduleEntity? =
        followUpDao.getByChatId(chatId)

    suspend fun upsertFollowUpSchedule(entity: FollowUpScheduleEntity) {
        followUpDao.upsert(entity)
    }

    suspend fun stopFollowUp(chatId: String, reasonStatus: String) {
        if (chatId.isBlank()) return
        val existing = followUpDao.getByChatId(chatId) ?: return
        if (existing.status != FollowUpScheduleEntity.STATUS_ACTIVE &&
            reasonStatus == FollowUpScheduleEntity.STATUS_STOPPED_BY_CUSTOMER_REPLY
        ) {
            return
        }
        followUpDao.updateStatus(
            chatId = chatId,
            status = reasonStatus,
            updatedAt = System.currentTimeMillis()
        )
    }

    suspend fun getDueFollowUps(nowEpochMs: Long = System.currentTimeMillis()): List<FollowUpScheduleEntity> =
        followUpDao.getDueActiveSchedules(nowEpochMs)

    suspend fun getEarliestActiveFollowUp(): FollowUpScheduleEntity? =
        followUpDao.getEarliestActiveSchedule()

    companion object {
        fun parseStringListJson(raw: String?): List<String> {
            if (raw.isNullOrBlank()) return emptyList()
            return runCatching {
                val arr = JSONArray(raw)
                buildList {
                    for (i in 0 until arr.length()) {
                        val v = arr.optString(i).trim()
                        if (v.isNotBlank()) add(v)
                    }
                }
            }.getOrDefault(emptyList())
        }

        fun encodeStringListJson(items: List<String>): String {
            val arr = JSONArray()
            items.forEach { if (it.isNotBlank()) arr.put(it.trim()) }
            return arr.toString()
        }

        private fun generateTrackingCode(eventType: String): String {
            val prefix = when (eventType) {
                FinancialEventEntity.EVENT_PAYMENT_REQUESTED -> "REQ"
                FinancialEventEntity.EVENT_LINK_OR_CARD_SENT -> "LNK"
                FinancialEventEntity.EVENT_RECEIPT_SUBMITTED -> "RCP"
                FinancialEventEntity.EVENT_PAYMENT_SUCCEEDED -> "PAY"
                else -> "FIN"
            }
            val suffix = (100000 + (System.currentTimeMillis() % 899999)).toString()
            return "$prefix-$suffix"
        }
    }
}
