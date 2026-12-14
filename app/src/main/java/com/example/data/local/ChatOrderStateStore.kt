package com.example.data.local

import com.example.ai.CustomerIntentAnalysis
import com.example.ai.CustomerProfileUpdate
import com.example.ai.OrderStateUpdate
import com.example.crm.ExtractedCustomerProfile
import com.example.data.local.database.dao.ChatOrderStateDao
import com.example.data.local.database.entities.ChatOrderStateEntity
import com.example.data.model.CrmCustomerThread
import com.example.data.model.GatewayType
import com.example.data.model.LeatherProduct
import com.example.data.model.formatToman
import com.example.util.SecretMasker
import java.util.concurrent.ConcurrentHashMap

/**
 * Manages durable per-chatId conversation, customer profile, and order state.
 * Backed by Room (`chat_order_states` table) in production with an in-memory cache fallback
 * for isolated unit tests.
 *
 * Guarantees non-destructive merging: once a customer provides a field (product, color, size,
 * leather type, city, name, payment gateway, etc.), blank/null values in later turns NEVER erase it.
 */
class ChatOrderStateStore(
    private val dao: ChatOrderStateDao? = null
) {
    private val memoryCache = ConcurrentHashMap<String, ChatOrderStateEntity>()

    suspend fun getState(chatId: String): ChatOrderStateEntity {
        val clean = chatId.trim()
        if (clean.isEmpty()) return ChatOrderStateEntity(chatId = "")
        val persisted = dao?.getByChatId(clean)
        if (persisted != null) {
            memoryCache[clean] = persisted
            return persisted
        }
        return memoryCache[clean] ?: ChatOrderStateEntity(chatId = clean)
    }

    suspend fun saveState(state: ChatOrderStateEntity): ChatOrderStateEntity {
        val clean = state.chatId.trim()
        if (clean.isEmpty()) return state
        val normalized = state.copy(chatId = clean)
        memoryCache[clean] = normalized
        dao?.upsert(normalized)
        return normalized
    }

    suspend fun getLastFallbackKey(chatId: String): String =
        getState(chatId).lastFallbackKey

    suspend fun recordFallbackKey(
        chatId: String,
        fallbackKey: String,
        nowMs: Long = System.currentTimeMillis()
    ) {
        val clean = chatId.trim()
        if (clean.isEmpty() || fallbackKey.isBlank()) return
        val current = getState(clean)
        saveState(
            current.copy(
                lastFallbackKey = fallbackKey.trim(),
                updatedAtEpochMs = nowMs
            )
        )
    }

    /**
     * Explicitly transitions the chat into AWAITING_RECEIPT for a specific order code
     * so the customer's next photo is captured deterministically as that order's receipt.
     */
    suspend fun enterAwaitingReceipt(
        chatId: String,
        orderCode: String,
        gatewayLabel: String = "",
        nowMs: Long = System.currentTimeMillis()
    ): ChatOrderStateEntity {
        val cleanChatId = chatId.trim()
        if (cleanChatId.isEmpty()) return ChatOrderStateEntity(chatId = "")
        val existing = getState(cleanChatId)
        val cleanCode = orderCode.trim().ifBlank { "order" }
        val updated = existing.copy(
            stage = ChatOrderStateEntity.STAGE_AWAITING_RECEIPT,
            paymentGateway = gatewayLabel.trim().ifBlank { existing.paymentGateway },
            lastIntent = "${ChatOrderStateEntity.AWAITING_RECEIPT_ORDER_PREFIX}$cleanCode",
            updatedAtEpochMs = nowMs
        )
        return saveState(updated)
    }

    /**
     * Clears the AWAITING_RECEIPT state (after receipt capture or customer cancellation).
     */
    suspend fun clearAwaitingReceipt(
        chatId: String,
        nextStage: String = ChatOrderStateEntity.STAGE_PAYMENT_READY,
        nowMs: Long = System.currentTimeMillis()
    ): ChatOrderStateEntity {
        val cleanChatId = chatId.trim()
        if (cleanChatId.isEmpty()) return ChatOrderStateEntity(chatId = "")
        val existing = getState(cleanChatId)
        val clearedIntent = if (existing.lastIntent.startsWith(ChatOrderStateEntity.AWAITING_RECEIPT_ORDER_PREFIX)) {
            ""
        } else {
            existing.lastIntent
        }
        val updated = existing.copy(
            stage = nextStage,
            lastIntent = clearedIntent,
            updatedAtEpochMs = nowMs
        )
        return saveState(updated)
    }

    /**
     * Merges deterministic extractions + structured AI updates into the durable chat order state
     * without ever erasing previously known values with blanks.
     */
    suspend fun mergeAndSave(
        chatId: String,
        senderName: String = "",
        orderUpdate: OrderStateUpdate? = null,
        profileUpdate: CustomerProfileUpdate? = null,
        analysis: CustomerIntentAnalysis? = null,
        crmProfile: ExtractedCustomerProfile? = null,
        matchedProduct: LeatherProduct? = null,
        detectedGateway: GatewayType? = null,
        lastIntent: String? = null,
        nowMs: Long = System.currentTimeMillis()
    ): ChatOrderStateEntity {
        val cleanChatId = chatId.trim()
        if (cleanChatId.isEmpty()) return ChatOrderStateEntity(chatId = "")

        val existing = getState(cleanChatId)

        fun pick(newVal: String?, fallbackVal: String?, currentVal: String): String {
            val a = SecretMasker.sanitizeText(newVal.orEmpty()).trim().take(120)
            if (a.isNotBlank() && !a.equals("null", ignoreCase = true)) return a
            val b = SecretMasker.sanitizeText(fallbackVal.orEmpty()).trim().take(120)
            if (b.isNotBlank() && !b.equals("null", ignoreCase = true)) return b
            return currentVal
        }

        val updateProdId = orderUpdate?.productId?.trim().orEmpty()
        val updateProdTitle = orderUpdate?.productTitle?.trim().orEmpty()
        val resolvedProductId = when {
            updateProdId.isNotEmpty() -> updateProdId
            matchedProduct != null -> matchedProduct.id
            else -> existing.selectedProductId
        }
        val resolvedProductTitle = when {
            matchedProduct != null && (matchedProduct.id == resolvedProductId || resolvedProductId.isBlank()) -> matchedProduct.title
            updateProdTitle.isNotEmpty() -> SecretMasker.sanitizeText(updateProdTitle).trim().take(120)
            else -> existing.selectedProductTitle
        }

        val resolvedColor = pick(
            orderUpdate?.color,
            analysis?.detectedColor ?: crmProfile?.colors?.lastOrNull(),
            existing.selectedColor
        )
        val resolvedSize = pick(
            orderUpdate?.size,
            analysis?.detectedSize ?: crmProfile?.sizes?.lastOrNull(),
            existing.selectedSize
        )
        val resolvedLeather = pick(
            orderUpdate?.leatherType,
            analysis?.detectedLeatherType?.faLabel ?: matchedProduct?.leatherTypeEnum()?.faLabel,
            existing.selectedLeatherType
        )
        val resolvedQuantity = orderUpdate?.quantity?.takeIf { it in 1..50 } ?: existing.quantity.coerceAtLeast(1)
        val resolvedBudget = orderUpdate?.budgetToman?.takeIf { it > 0L } ?: existing.budgetToman
        val resolvedCity = pick(orderUpdate?.city, null, existing.city)
        val resolvedDelivery = pick(orderUpdate?.deliveryMethod, null, existing.deliveryMethod)
        val resolvedGateway = pick(
            orderUpdate?.paymentGateway,
            detectedGateway?.faLabel ?: crmProfile?.paymentMethods?.lastOrNull(),
            existing.paymentGateway
        )

        val safeSenderName = senderName.trim().takeIf {
            it.isNotBlank() && !it.equals("مشتری بله", ignoreCase = true) && !it.equals("مشتری", ignoreCase = true)
        }
        val resolvedName = pick(profileUpdate?.name, safeSenderName, existing.customerName)
        val resolvedGender = pick(profileUpdate?.gender, null, existing.customerGender)
        val resolvedStyle = pick(profileUpdate?.stylePreference, null, existing.customerStylePreference)

        val mergedNotes = mergeNotes(existing.customerNotes, profileUpdate?.note)

        val validStages = setOf(
            ChatOrderStateEntity.STAGE_DISCOVERY,
            ChatOrderStateEntity.STAGE_PRODUCT_SELECTED,
            ChatOrderStateEntity.STAGE_COLLECTING_SPECS,
            ChatOrderStateEntity.STAGE_PAYMENT_READY,
            ChatOrderStateEntity.STAGE_AWAITING_RECEIPT,
            ChatOrderStateEntity.STAGE_ORDER_CONFIRMED
        )
        val requestedStage = orderUpdate?.stage?.trim()?.uppercase()?.takeIf { it in validStages }
        val inferredStage = when {
            existing.isAwaitingReceipt() -> ChatOrderStateEntity.STAGE_AWAITING_RECEIPT
            requestedStage != null -> requestedStage
            resolvedGateway.isNotBlank() && resolvedProductTitle.isNotBlank() -> ChatOrderStateEntity.STAGE_PAYMENT_READY
            resolvedProductTitle.isNotBlank() && (resolvedColor.isNotBlank() || resolvedSize.isNotBlank()) -> ChatOrderStateEntity.STAGE_COLLECTING_SPECS
            resolvedProductTitle.isNotBlank() -> ChatOrderStateEntity.STAGE_PRODUCT_SELECTED
            else -> existing.stage
        }

        val resolvedIntent = if (existing.isAwaitingReceipt() &&
            existing.lastIntent.startsWith(ChatOrderStateEntity.AWAITING_RECEIPT_ORDER_PREFIX)
        ) {
            existing.lastIntent
        } else {
            lastIntent?.trim()?.takeIf { it.isNotBlank() } ?: existing.lastIntent
        }

        val updated = existing.copy(
            stage = inferredStage,
            selectedProductId = resolvedProductId,
            selectedProductTitle = resolvedProductTitle,
            selectedColor = resolvedColor,
            selectedSize = resolvedSize,
            selectedLeatherType = resolvedLeather,
            quantity = resolvedQuantity,
            budgetToman = resolvedBudget,
            city = resolvedCity,
            deliveryMethod = resolvedDelivery,
            paymentGateway = resolvedGateway,
            customerName = resolvedName,
            customerGender = resolvedGender,
            customerStylePreference = resolvedStyle,
            customerNotes = mergedNotes,
            lastIntent = resolvedIntent,
            updatedAtEpochMs = nowMs
        )
        return saveState(updated)
    }

    private fun mergeNotes(existing: String, newNote: String?): String {
        val cleanNew = SecretMasker.sanitizeText(newNote.orEmpty()).trim().take(180)
        if (cleanNew.isBlank() || cleanNew.equals("null", ignoreCase = true)) return existing
        if (existing.isBlank()) return cleanNew
        val parts = existing.split(" | ").map { it.trim() }.filter { it.isNotBlank() }.toMutableList()
        if (parts.none { it.equals(cleanNew, ignoreCase = true) }) {
            parts.add(cleanNew)
        }
        return parts.takeLast(4).joinToString(" | ").take(450)
    }

    companion object {
        /**
         * Builds the structured Customer Profile block sent to the AI on every turn.
         */
        fun buildCustomerProfilePrompt(
            state: ChatOrderStateEntity,
            thread: CrmCustomerThread? = null,
            crmProfile: ExtractedCustomerProfile? = null
        ): String = buildString {
            val name = state.customerName.ifBlank { thread?.displayName.orEmpty() }.trim()
            if (name.isNotBlank()) appendLine("- نام مشتری: $name")
            if (state.customerGender.isNotBlank()) appendLine("- مخاطب/جنسیت محصول: ${state.customerGender}")
            if (state.customerStylePreference.isNotBlank()) appendLine("- سبک/سلیقه: ${state.customerStylePreference}")
            if (thread != null) {
                appendLine("- مرحله سرنخ CRM: ${thread.leadStage.faLabel} (امتیاز ${thread.leadScore}/100 | تعداد پیام مشتری: ${thread.incomingCount})")
            }
            val knownProducts = crmProfile?.products.orEmpty().distinct()
            if (knownProducts.isNotEmpty()) {
                appendLine("- محصولات موردعلاقه قبلی: ${knownProducts.joinToString("، ")}")
            }
            val knownColors = crmProfile?.colors.orEmpty().distinct()
            if (knownColors.isNotEmpty()) {
                appendLine("- رنگ‌های مطرح‌شده قبلی: ${knownColors.joinToString("، ")}")
            }
            val knownSizes = crmProfile?.sizes.orEmpty().distinct()
            if (knownSizes.isNotEmpty()) {
                appendLine("- سایزهای مطرح‌شده قبلی: ${knownSizes.joinToString("، ")}")
            }
            if (state.customerNotes.isNotBlank()) {
                appendLine("- یادداشت‌های قبلی مشاوره: ${state.customerNotes}")
            }
        }.trim()

        /**
         * Builds the Order & Conversation State block sent to the AI on every turn,
         * explicitly marking already-collected facts so the model NEVER asks for them again.
         */
        fun buildOrderStatePrompt(state: ChatOrderStateEntity): String = buildString {
            appendLine("- مرحله فعلی فروش: ${ChatOrderStateEntity.stageLabelFa(state.stage)} (${state.stage})")
            val collected = mutableListOf<String>()
            if (state.selectedProductTitle.isNotBlank()) {
                val idTag = if (state.selectedProductId.isNotBlank()) " [id=${state.selectedProductId}]" else ""
                collected.add("محصول انتخابی: ${state.selectedProductTitle}$idTag")
            }
            if (state.selectedColor.isNotBlank()) collected.add("رنگ: ${state.selectedColor}")
            if (state.selectedSize.isNotBlank()) collected.add("سایز: ${state.selectedSize}")
            if (state.selectedLeatherType.isNotBlank()) collected.add("نوع چرم: ${state.selectedLeatherType}")
            if (state.quantity > 1) collected.add("تعداد: ${state.quantity} عدد")
            if (state.budgetToman > 0L) collected.add("بودجه تقریبی: ${formatToman(state.budgetToman)}")
            if (state.city.isNotBlank()) collected.add("شهر مقصد: ${state.city}")
            if (state.deliveryMethod.isNotBlank()) collected.add("روش ارسال: ${state.deliveryMethod}")
            if (state.paymentGateway.isNotBlank()) collected.add("روش/درگاه پرداخت انتخابی: ${state.paymentGateway}")
            if (state.lastIntent.isNotBlank()) collected.add("آخرین نیت تشخیص‌داده‌شده: ${state.lastIntent}")

            if (collected.isNotEmpty()) {
                appendLine("- اطلاعات قبلاً دریافت‌شده از مشتری (✅ هرگز دوباره نپرس!):")
                collected.forEach { appendLine("  • $it") }
            } else {
                appendLine("- هنوز محصول یا مشخصاتی انتخاب نشده است (در مرحله کشف نیاز هستیم).")
            }

            val missing = mutableListOf<String>()
            if (state.selectedProductTitle.isBlank()) missing.add("انتخاب مدل محصول")
            if (state.selectedColor.isBlank()) missing.add("رنگ دلخواه")
            if (state.selectedSize.isBlank()) missing.add("سایز (در صورت نیاز برای کفش/کمربند)")
            if (state.paymentGateway.isBlank()) missing.add("روش پرداخت")
            if (missing.isNotEmpty()) {
                appendLine("- موارد باقی‌مانده برای تکمیل سفارش (فقط در زمان مناسب و حداکثر ۱ تا ۲ سؤال کوتاه بپرس): ${missing.joinToString("، ")}")
            }
        }.trim()
    }
}
