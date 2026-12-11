package com.example.crm

import android.content.Context
import android.util.Log
import com.example.BuildConfig
import com.example.ai.AiRequestConfig
import com.example.ai.LeatherAiRepository
import com.example.data.local.CrmStore
import com.example.data.local.CustomerNeedProfileStore
import com.example.data.local.FinanceCrmFollowUpStore
import com.example.data.local.database.entities.CrmCustomerMetaEntity
import com.example.data.local.database.entities.FollowUpScheduleEntity
import com.example.data.model.BotSettings
import com.example.data.model.LeatherProduct
import com.example.data.remote.BaleBotService
import com.example.service.FollowUpWorker
import com.example.util.SecretMasker
import kotlinx.coroutines.flow.firstOrNull

private const val TAG = "FollowUpEngine"

data class FollowUpRunSummary(
    val dueChecked: Int = 0,
    val sentCount: Int = 0,
    val skippedCount: Int = 0,
    val completedCount: Int = 0
)

/**
 * Stage 8 Automated Multi-Step Follow-Up Engine.
 *
 * Lifecycle:
 * - After a bot reply to a non-paid customer, [scheduleAfterBotReply] resets/starts step 0 with the configured first interval (default 5 min).
 * - Immediately stops on customer reply ([stopOnCustomerReply]), purchase completion ([stopOnPurchaseCompleted]), or manager manual stop ([stopManually]).
 * - When [processDueFollowUps] executes (from [FollowUpWorker] or periodic check), generates a fresh, non-repetitive,
 *   fact-grounded Persian follow-up using AI + [FollowUpClaimGuard], and dispatches strictly through [BaleBotService.sendMessage]
 *   with `bypassDedupe = false` so every outbound message passes through `OutboundGuard`.
 */
class FollowUpEngine(
    private val store: FinanceCrmFollowUpStore,
    private val baleService: BaleBotService,
    private val aiRepository: LeatherAiRepository,
    private val crmStore: CrmStore? = null,
    private val needProfileStore: CustomerNeedProfileStore? = null,
    private val appContext: Context? = null,
    private val customMessageGenerator: (suspend (FollowUpGenerationRequest) -> String?)? = null
) {
    data class FollowUpGenerationRequest(
        val shopName: String,
        val customerName: String,
        val stepIndex: Int,
        val maxReminders: Int,
        val needProfileSummary: String,
        val viewedProducts: List<String>,
        val recentConversation: String,
        val catalogProducts: List<LeatherProduct>,
        val previousMessages: List<String>,
        val settings: BotSettings
    )

    /**
     * Starts or resets the automated follow-up schedule for [chatId] after the bot sends a reply.
     * Skips customers whose funnel stage is already `PAID_CUSTOMER` or when follow-ups are disabled.
     */
    suspend fun scheduleAfterBotReply(
        chatId: String,
        customerCode: String,
        customerName: String,
        productContext: String,
        settings: BotSettings,
        nowEpochMs: Long = System.currentTimeMillis()
    ) {
        val cleanChat = chatId.trim()
        if (cleanChat.isBlank()) return

        val config = settings.followUpSettings()
        if (!config.enabled) return

        val meta = store.getCrmMeta(cleanChat)
        if (meta.funnelStage == CrmCustomerMetaEntity.STAGE_PAID_CUSTOMER) {
            store.stopFollowUp(cleanChat, FollowUpScheduleEntity.STATUS_STOPPED_BY_PURCHASE)
            return
        }

        val existing = store.getFollowUpSchedule(cleanChat)
        // Respect manual manager stop until the customer actively engages again (which clears manual stop via stopOnCustomerReply)
        if (existing?.status == FollowUpScheduleEntity.STATUS_STOPPED_MANUALLY) return

        val firstDelayMin = config.delayMinutesForStep(0) ?: return
        val nextDue = nowEpochMs + firstDelayMin * 60_000L

        val preservedPrevious = existing?.previousMessagesJson ?: "[]"
        val updated = FollowUpScheduleEntity(
            chatId = cleanChat,
            customerCode = customerCode.ifBlank { existing?.customerCode.orEmpty() },
            customerName = customerName.ifBlank { existing?.customerName.orEmpty() },
            status = FollowUpScheduleEntity.STATUS_ACTIVE,
            stepIndex = 0,
            sentCount = 0,
            lastBotReplyEpochMs = nowEpochMs,
            nextDueEpochMs = nextDue,
            lastSentText = existing?.lastSentText.orEmpty(),
            previousMessagesJson = preservedPrevious,
            productContext = productContext.ifBlank { existing?.productContext.orEmpty() },
            updatedAtEpochMs = nowEpochMs
        )
        store.upsertFollowUpSchedule(updated)
        scheduleNextWorkerIfPossible(nowEpochMs)
    }

    /** Immediately stops any active follow-up chain when the customer replies. */
    suspend fun stopOnCustomerReply(chatId: String) {
        val cleanChat = chatId.trim()
        if (cleanChat.isBlank()) return
        val existing = store.getFollowUpSchedule(cleanChat) ?: return
        if (existing.status == FollowUpScheduleEntity.STATUS_ACTIVE ||
            existing.status == FollowUpScheduleEntity.STATUS_STOPPED_MANUALLY
        ) {
            store.stopFollowUp(cleanChat, FollowUpScheduleEntity.STATUS_STOPPED_BY_CUSTOMER_REPLY)
            scheduleNextWorkerIfPossible()
        }
    }

    /** Immediately stops any follow-up chain when the customer completes a purchase / payment is approved. */
    suspend fun stopOnPurchaseCompleted(chatId: String) {
        val cleanChat = chatId.trim()
        if (cleanChat.isBlank()) return
        store.stopFollowUp(cleanChat, FollowUpScheduleEntity.STATUS_STOPPED_BY_PURCHASE)
        scheduleNextWorkerIfPossible()
    }

    /** Stops the follow-up chain manually from the CRM panel. */
    suspend fun stopManually(chatId: String) {
        val cleanChat = chatId.trim()
        if (cleanChat.isBlank()) return
        val existing = store.getFollowUpSchedule(cleanChat)
        if (existing != null) {
            store.stopFollowUp(cleanChat, FollowUpScheduleEntity.STATUS_STOPPED_MANUALLY)
        } else {
            store.upsertFollowUpSchedule(
                FollowUpScheduleEntity(
                    chatId = cleanChat,
                    status = FollowUpScheduleEntity.STATUS_STOPPED_MANUALLY,
                    nextDueEpochMs = 0L,
                    updatedAtEpochMs = System.currentTimeMillis()
                )
            )
        }
        scheduleNextWorkerIfPossible()
    }

    /**
     * Processes all currently due follow-up reminders.
     * Every message goes through [FollowUpClaimGuard] and [BaleBotService.sendMessage] (`bypassDedupe = false` -> `OutboundGuard`).
     */
    suspend fun processDueFollowUps(
        settings: BotSettings,
        catalogProducts: List<LeatherProduct>,
        nowEpochMs: Long = System.currentTimeMillis()
    ): FollowUpRunSummary {
        val config = settings.followUpSettings()
        if (!config.enabled || settings.botToken.isBlank()) {
            return FollowUpRunSummary()
        }

        val dueList = store.getDueFollowUps(nowEpochMs)
        if (dueList.isEmpty()) {
            scheduleNextWorkerIfPossible(nowEpochMs)
            return FollowUpRunSummary()
        }

        var sent = 0
        var skipped = 0
        var completed = 0
        val maxReminders = config.effectiveMaxReminders()

        for (schedule in dueList) {
            val chatId = schedule.chatId
            val meta = store.getCrmMeta(chatId)
            if (meta.funnelStage == CrmCustomerMetaEntity.STAGE_PAID_CUSTOMER) {
                store.stopFollowUp(chatId, FollowUpScheduleEntity.STATUS_STOPPED_BY_PURCHASE)
                skipped++
                continue
            }

            if (schedule.sentCount >= maxReminders || schedule.stepIndex >= maxReminders) {
                store.stopFollowUp(chatId, FollowUpScheduleEntity.STATUS_COMPLETED)
                completed++
                continue
            }

            val previousMessages = FinanceCrmFollowUpStore.parseStringListJson(schedule.previousMessagesJson)
            val viewedProducts = FinanceCrmFollowUpStore.parseStringListJson(meta.viewedProductsJson)
            val needProfile = needProfileStore?.get(chatId)
            val needSummary = CustomerNeedProfileStore.formatForPrompt(needProfile)
            val recentConversation = buildRecentConversationSnippet(chatId)

            val matchingProduct = findBestMatchingProduct(
                productContext = schedule.productContext,
                viewedProducts = viewedProducts,
                catalogProducts = catalogProducts
            )

            val genReq = FollowUpGenerationRequest(
                shopName = settings.shopName.ifBlank { "امپراطور چرم" },
                customerName = schedule.customerName,
                stepIndex = schedule.stepIndex,
                maxReminders = maxReminders,
                needProfileSummary = needSummary,
                viewedProducts = viewedProducts,
                recentConversation = recentConversation,
                catalogProducts = catalogProducts,
                previousMessages = previousMessages,
                settings = settings
            )

            val rawGenerated = runCatching {
                customMessageGenerator?.invoke(genReq) ?: aiRepository.generateFollowUpMessage(
                    shopName = genReq.shopName,
                    customerName = genReq.customerName,
                    stepIndex = genReq.stepIndex,
                    maxReminders = genReq.maxReminders,
                    needProfileSummary = genReq.needProfileSummary,
                    viewedProducts = genReq.viewedProducts,
                    recentConversation = genReq.recentConversation,
                    catalogProducts = genReq.catalogProducts,
                    previousFollowUps = genReq.previousMessages,
                    primaryModelName = settings.aiPrimaryModel,
                    customApiKey = settings.geminiApiKey,
                    aiConfig = AiRequestConfig.fromSettings(settings)
                )
            }.onFailure { err ->
                if (BuildConfig.DEBUG) {
                    Log.w(TAG, "AI follow-up generation failed, using grounded fallback: ${SecretMasker.safeMessage(err)}")
                }
            }.getOrNull()

            val finalText = FollowUpClaimGuard.sanitizeOrFallback(
                candidate = rawGenerated,
                stepIndex = schedule.stepIndex,
                customerName = schedule.customerName,
                productContext = schedule.productContext.ifBlank { viewedProducts.firstOrNull().orEmpty() },
                matchingProduct = matchingProduct,
                shopName = settings.shopName.ifBlank { "امپراطور چرم" },
                previousMessages = previousMessages
            )

            // CRITICAL: bypassDedupe = false forces every follow-up through OutboundGuard!
            val sendRes = baleService.sendMessage(
                token = settings.botToken,
                chatId = chatId,
                text = finalText,
                bypassDedupe = false
            )

            if (sendRes.isSuccess) {
                sent++
                runCatching {
                    crmStore?.appendOutgoing(
                        chatId = chatId,
                        customerName = schedule.customerName.ifBlank { "مشتری بله" },
                        customerUsername = "",
                        text = finalText,
                        replySource = "FOLLOW_UP_AUTO"
                    )
                }

                val updatedHistory = (previousMessages + finalText).takeLast(12)
                val nextStep = schedule.stepIndex + 1
                val nextSentCount = schedule.sentCount + 1
                val nextDelayMin = config.delayMinutesForStep(nextStep)

                val nextEntity = if (nextDelayMin == null || nextSentCount >= maxReminders) {
                    completed++
                    schedule.copy(
                        status = FollowUpScheduleEntity.STATUS_COMPLETED,
                        stepIndex = nextStep,
                        sentCount = nextSentCount,
                        nextDueEpochMs = 0L,
                        lastSentText = finalText,
                        previousMessagesJson = FinanceCrmFollowUpStore.encodeStringListJson(updatedHistory),
                        updatedAtEpochMs = nowEpochMs
                    )
                } else {
                    schedule.copy(
                        status = FollowUpScheduleEntity.STATUS_ACTIVE,
                        stepIndex = nextStep,
                        sentCount = nextSentCount,
                        nextDueEpochMs = nowEpochMs + nextDelayMin * 60_000L,
                        lastSentText = finalText,
                        previousMessagesJson = FinanceCrmFollowUpStore.encodeStringListJson(updatedHistory),
                        updatedAtEpochMs = nowEpochMs
                    )
                }
                store.upsertFollowUpSchedule(nextEntity)
            } else {
                skipped++
                if (BuildConfig.DEBUG) {
                    Log.w(TAG, "Follow-up send failed: ${SecretMasker.safeMessage(sendRes.exceptionOrNull())}")
                }
            }
        }

        scheduleNextWorkerIfPossible(nowEpochMs)
        return FollowUpRunSummary(
            dueChecked = dueList.size,
            sentCount = sent,
            skippedCount = skipped,
            completedCount = completed
        )
    }

    suspend fun scheduleNextWorkerIfPossible(nowEpochMs: Long = System.currentTimeMillis()) {
        val ctx = appContext ?: return
        val earliest = store.getEarliestActiveFollowUp()
        if (earliest == null || earliest.nextDueEpochMs <= 0L) {
            FollowUpWorker.cancelPending(ctx)
            return
        }
        val delayMs = (earliest.nextDueEpochMs - nowEpochMs).coerceAtLeast(15_000L)
        FollowUpWorker.scheduleNext(ctx, delayMs)
    }

    private suspend fun buildRecentConversationSnippet(chatId: String): String {
        val messages = crmStore?.allMessages?.value
            ?.filter { it.chatId == chatId }
            ?.sortedBy { it.dateEpochSeconds }
            ?.takeLast(8)
            .orEmpty()
        if (messages.isEmpty()) return ""
        return messages.joinToString("\n") { m ->
            val who = if (m.fromSeller) "فروشنده" else "مشتری"
            "$who: ${SecretMasker.sanitizeForLog(m.text).take(220)}"
        }
    }

    private fun findBestMatchingProduct(
        productContext: String,
        viewedProducts: List<String>,
        catalogProducts: List<LeatherProduct>
    ): LeatherProduct? {
        if (catalogProducts.isEmpty()) return null
        val targetTitles = (listOf(productContext) + viewedProducts).filter { it.isNotBlank() }
        for (target in targetTitles) {
            val exact = catalogProducts.firstOrNull {
                it.title.equals(target, ignoreCase = true) || target.contains(it.title, ignoreCase = true)
            }
            if (exact != null) return exact
        }
        return catalogProducts.firstOrNull { it.stockCount > 0 }
    }
}
