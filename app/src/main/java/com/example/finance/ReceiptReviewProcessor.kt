package com.example.finance

import com.example.crm.FollowUpEngine
import com.example.data.local.CrmStore
import com.example.data.local.CustomerOrderStore
import com.example.data.local.FinanceCrmFollowUpStore
import com.example.data.local.OrderRecord
import com.example.data.local.database.entities.FinancialEventEntity
import com.example.data.local.database.entities.OrderEntity
import com.example.data.model.BotSettings
import com.example.data.model.PaymentLink
import com.example.data.model.PaymentStatus
import com.example.data.remote.BaleBotService
import com.example.data.remote.BaleInlineKeyboards
import com.example.data.repository.ShopDataSource
import com.example.util.SecretMasker

/**
 * Pure, unit-testable coordinator for approving or rejecting customer payment receipts
 * in the Finance module and notifying the customer in Bale.
 */
class ReceiptReviewProcessor(
    private val financeCrmFollowUpStore: FinanceCrmFollowUpStore,
    private val customerOrderStore: CustomerOrderStore? = null,
    private val followUpEngine: FollowUpEngine? = null,
    private val shopRepository: ShopDataSource? = null,
    private val baleService: BaleBotService,
    private val crmStore: CrmStore
) {
    suspend fun approveReceiptAndMarkPaid(
        event: FinancialEventEntity,
        settings: BotSettings,
        orders: List<OrderRecord> = emptyList(),
        paymentLinks: List<PaymentLink> = emptyList(),
        notifyCustomerInBale: Boolean = true
    ): Result<FinancialEventEntity?> = runCatching {
        val succeeded = financeCrmFollowUpStore.approveReceiptAndMarkPaid(event.id)
        followUpEngine?.stopOnPurchaseCompleted(event.chatId)

        val candidateOrders = orders.ifEmpty {
            runCatching { customerOrderStore?.getOrdersForChat(event.chatId).orEmpty() }.getOrDefault(emptyList())
        }
        val linkedOrder = candidateOrders.firstOrNull {
            (event.orderCode.isNotBlank() && it.orderCode.equals(event.orderCode, ignoreCase = true)) ||
                (it.chatId == event.chatId && it.status == OrderEntity.STATUS_CONFIRMED_AWAITING_PAYMENT)
        }
        if (linkedOrder != null) {
            customerOrderStore?.updateOrderStatus(linkedOrder.id, OrderEntity.STATUS_PAID)
        }

        val linkedPaymentLink = paymentLinks.firstOrNull { link ->
            (event.orderCode.isNotBlank() && link.trackingCode.equals(event.orderCode, ignoreCase = true)) ||
                (event.trackingCode.isNotBlank() && link.trackingCode.equals(event.trackingCode, ignoreCase = true)) ||
                (link.customerChatId == event.chatId && link.statusEnum() == PaymentStatus.PENDING)
        }
        if (linkedPaymentLink != null) {
            shopRepository?.updatePaymentStatus(linkedPaymentLink.id, PaymentStatus.PAID)
        }

        if (notifyCustomerInBale && settings.botToken.isNotBlank() && event.chatId.isNotBlank()) {
            val msg = buildString {
                append("✅ پرداخت شما توسط فروشگاه ${settings.shopName} تأیید شد!\n")
                if (event.customerCode.isNotBlank()) append("🔖 کد مشتری: ${event.customerCode}\n")
                if (event.orderCode.isNotBlank()) append("📦 کد سفارش: ${event.orderCode}\n")
                if (event.productTitle.isNotBlank()) append("👜 محصول: ${event.productTitle}\n")
                if (event.trackingCode.isNotBlank()) append("🧾 کد پیگیری: ${event.trackingCode}\n")
                append("سفارش شما وارد مرحله آماده‌سازی و ارسال شد. سپاس از خرید شما 🌿")
            }
            baleService.sendMessage(
                token = settings.botToken,
                chatId = event.chatId,
                text = msg,
                bypassDedupe = true
            ).onSuccess {
                crmStore.appendOutgoing(
                    chatId = event.chatId,
                    customerName = event.customerName.ifBlank { "مشتری بله" },
                    customerUsername = "",
                    text = msg,
                    replySource = "SELLER_MANUAL"
                )
            }
        }
        succeeded
    }

    suspend fun rejectReceiptWithReason(
        event: FinancialEventEntity,
        reason: String,
        settings: BotSettings,
        notifyCustomerInBale: Boolean = true
    ): Result<FinancialEventEntity?> = runCatching {
        val cleanReason = SecretMasker.sanitizeForLog(reason.trim())
        require(cleanReason.isNotBlank()) { "لطفاً دلیل رد رسید را وارد کنید." }

        val rejected = financeCrmFollowUpStore.rejectReceipt(event.id, cleanReason)

        if (notifyCustomerInBale && settings.botToken.isNotBlank() && event.chatId.isNotBlank()) {
            val orderRef = event.orderCode.ifBlank { event.trackingCode }.ifBlank { "order" }
            val msg = buildString {
                append("⚠️ رسید پرداخت ارسالی شما در فروشگاه ${settings.shopName} تأیید نشد.\n")
                if (event.customerCode.isNotBlank()) append("🔖 کد مشتری: ${event.customerCode}\n")
                if (event.orderCode.isNotBlank()) append("📦 کد سفارش: ${event.orderCode}\n")
                append("📌 دلیل: $cleanReason\n\n")
                append("لطفاً پس از بررسی، دکمه «${BaleInlineKeyboards.BTN_PAID_SEND_RECEIPT}» را بزنید و تصویر رسید معتبر را دوباره ارسال کنید.")
            }
            val retryMarkup = BaleInlineKeyboards.appendReceiptActionButtons(
                existingMarkup = null,
                orderCode = orderRef
            )
            baleService.sendMessage(
                token = settings.botToken,
                chatId = event.chatId,
                text = msg,
                replyMarkup = retryMarkup,
                bypassDedupe = true
            ).onSuccess {
                crmStore.appendOutgoing(
                    chatId = event.chatId,
                    customerName = event.customerName.ifBlank { "مشتری بله" },
                    customerUsername = "",
                    text = msg,
                    replySource = "SELLER_MANUAL"
                )
            }
        }
        rejected
    }
}
