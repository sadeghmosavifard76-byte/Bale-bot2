package com.example.service

import com.example.data.local.ChatVoicePreferenceStore
import com.example.data.local.CrmStore
import com.example.data.local.CustomerOrderStore
import com.example.data.local.FinanceCrmFollowUpStore
import com.example.data.local.database.entities.CrmCustomerMetaEntity
import com.example.data.local.database.entities.FinancialEventEntity
import com.example.data.model.BotSettings
import com.example.data.model.PaymentLink
import com.example.data.model.PaymentStatus
import com.example.data.remote.BaleBotService
import com.example.data.remote.BaleInlineKeyboards
import com.example.finance.OrderLifecycleManager
import com.example.finance.PaymentExecutionMode
import com.example.finance.PaymentGatewayCatalog
import com.example.finance.PaymentStrategyRegistry
import com.example.util.SecretMasker

/**
 * Self-contained payment link / gateway dispatch and order tracking update helper
 * extracted from [BaleAutoResponderEngine].
 */
internal class BalePaymentOrderDispatcher(
    private val baleService: BaleBotService,
    private val crmStore: CrmStore,
    private val chatVoicePreferenceStore: ChatVoicePreferenceStore,
    private val voiceDispatcher: BaleVoiceReplyDispatcher,
    private val customerOrderStore: CustomerOrderStore? = null,
    private val financeCrmFollowUpStore: FinanceCrmFollowUpStore? = null
) {
    fun buildActiveGatewaysSummary(
        settings: BotSettings,
        paymentLinks: List<PaymentLink>
    ): String {
        val active = PaymentGatewayCatalog.resolveAll(settings, paymentLinks)
            .filter { it.shownInBot }
        if (active.isEmpty()) {
            return "- هنوز درگاه پرداختی فعال نشده است؛ هرگز نام درگاه یا شماره کارت نساز."
        }
        return active.joinToString("\n") { st ->
            "- ${st.gateway.faLabel} (کد: ${st.callbackCode})"
        }
    }

    suspend fun dispatchPaymentToBale(
        link: PaymentLink,
        settings: BotSettings
    ): Result<Long> {
        val gateway = link.gatewayEnum()
        val strategy = PaymentStrategyRegistry.forGateway(gateway)
        val resolution = strategy.resolve(link, settings)
        val voiceEnabled = chatVoicePreferenceStore.isVoiceEnabled(link.customerChatId)

        if (resolution.mode == PaymentExecutionMode.NATIVE_BALE_INVOICE &&
            settings.paymentProviderToken.isNotBlank()
        ) {
            val invoiceRes = baleService.sendInvoice(
                token = settings.botToken,
                chatId = link.customerChatId,
                title = link.title,
                description = "محصول: ${link.productName.ifBlank { link.title }} | ${gateway.faLabel} | کد: ${link.trackingCode}",
                payload = link.trackingCode.ifBlank { link.id },
                providerToken = settings.paymentProviderToken,
                amountToman = link.amountToman
            )
            if (invoiceRes.isSuccess) return invoiceRes
        }

        val orderRef = link.trackingCode.ifBlank { link.id }
        val paymentWithReceiptButtons = BaleInlineKeyboards.appendReceiptActionButtons(
            existingMarkup = BaleInlineKeyboards.multiGatewayPaymentKeyboard(
                settings = settings,
                trackingCode = orderRef,
                directGatewayUrl = resolution.targetUrl
            ),
            orderCode = orderRef
        )
        val keyboard = BaleInlineKeyboards.attachVoiceToggleMarkup(
            paymentWithReceiptButtons,
            voiceEnabled = voiceEnabled
        )

        val res = baleService.sendMessage(
            token = settings.botToken,
            chatId = link.customerChatId,
            text = resolution.customerMessageFa,
            replyMarkup = keyboard
        )
        if (res.isSuccess) {
            val voiceDelivery = voiceDispatcher.deliverSingleVoiceReply(
                token = settings.botToken,
                chatId = link.customerChatId,
                voiceScript = voiceDispatcher.buildGatewayVoiceSummary(gateway, settings.shopName),
                settings = settings,
                caption = "🎙 راهنمای پرداخت ${settings.shopName}",
                voiceEnabled = voiceEnabled,
                contextLabelFa = "ویس لینک پرداخت"
            )
            // Store strictly sanitized text in CRM so raw bank card digits are never persisted in chat logs
            crmStore.appendOutgoing(
                chatId = link.customerChatId,
                customerName = link.customerName.ifBlank { "مشتری" },
                customerUsername = "",
                text = SecretMasker.sanitizeText(resolution.customerMessageFa),
                replySource = "SELLER_MANUAL",
                voiceFilePath = voiceDelivery.sentFilePath
            )
            runCatching {
                val cust = customerOrderStore?.getOrCreateCustomer(
                    chatId = link.customerChatId,
                    displayName = link.customerName
                )
                financeCrmFollowUpStore?.updateFunnelStage(
                    link.customerChatId,
                    CrmCustomerMetaEntity.STAGE_AWAITING_PAYMENT,
                    hotnessScore = 90
                )
                financeCrmFollowUpStore?.recordFinancialEvent(
                    chatId = link.customerChatId,
                    customerCode = cust?.customerCode.orEmpty(),
                    customerName = cust?.fullName?.ifBlank { link.customerName } ?: link.customerName,
                    orderCode = link.trackingCode,
                    productTitle = link.productName.ifBlank { link.title },
                    amountToman = link.amountToman,
                    gatewayType = gateway.faLabel,
                    trackingCode = link.trackingCode,
                    eventType = FinancialEventEntity.EVENT_LINK_OR_CARD_SENT,
                    financeStatus = FinancialEventEntity.STATUS_AWAITING_PAYMENT,
                    note = "ارسال دستی لینک پرداخت یا شماره کارت از پنل مالی"
                )
            }
        }
        return res
    }

    suspend fun dispatchOrderTrackingUpdate(
        order: PaymentLink,
        newStatus: PaymentStatus,
        settings: BotSettings,
        postalTrackingCode: String = ""
    ): Result<Long> {
        if (settings.botToken.isBlank()) {
            return Result.failure(IllegalStateException("توکن ربات بله تنظیم نشده است."))
        }
        if (order.customerChatId.isBlank()) {
            return Result.failure(IllegalStateException("شناسه چت بله مشتری برای ارسال خودکار کد رهگیری ثبت نشده است."))
        }
        val voiceEnabled = chatVoicePreferenceStore.isVoiceEnabled(order.customerChatId)
        val notice = OrderLifecycleManager.buildCustomerTrackingNotice(
            order = order,
            newStatus = newStatus,
            shopName = settings.shopName,
            postalTrackingCode = postalTrackingCode
        )
        val res = baleService.sendMessage(
            token = settings.botToken,
            chatId = order.customerChatId,
            text = notice,
            replyMarkup = BaleInlineKeyboards.voiceToggleReplyKeyboard(voiceEnabled, settings.persistentKeyboardConfig())
        )
        if (res.isSuccess) {
            val voiceDelivery = voiceDispatcher.deliverSingleVoiceReply(
                token = settings.botToken,
                chatId = order.customerChatId,
                voiceScript = notice,
                settings = settings,
                caption = "🎙 وضعیت سفارش ${settings.shopName}",
                voiceEnabled = voiceEnabled,
                contextLabelFa = "ویس وضعیت سفارش"
            )
            crmStore.appendOutgoing(
                chatId = order.customerChatId,
                customerName = order.customerName.ifBlank { "مشتری" },
                customerUsername = "",
                text = notice,
                replySource = "SELLER_MANUAL",
                voiceFilePath = voiceDelivery.sentFilePath
            )
        }
        return res
    }
}
