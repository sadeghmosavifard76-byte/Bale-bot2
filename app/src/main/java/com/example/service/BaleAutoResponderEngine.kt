package com.example.service

import android.content.Context
import android.net.Uri
import android.util.Log
import com.example.BuildConfig
import com.example.ai.CustomerIntentAnalyzer
import com.example.ai.LeatherAiRepository
import com.example.ai.NeedsDiscoveryDecision
import com.example.ai.NeedsDiscoveryEngine
import com.example.ai.NeedsDiscoveryStep
import com.example.ai.PersianTtsTextNormalizer
import com.example.ai.SafeRuleFallbackResponder
import com.example.ai.SmartCustomerResponder
import com.example.ai.SuggestedActionButton
import com.example.ai.TtsConfig
import com.example.ai.VoiceDispatchLogEntry
import com.example.data.local.ChatOrderStateStore
import com.example.data.local.ChatVoicePreferenceStore
import com.example.data.local.CrmStore
import com.example.data.local.CustomerNeedProfileStore
import com.example.data.local.VoiceAudioHelper
import com.example.data.local.VoiceSynthesisFileResult
import com.example.data.local.database.entities.CustomerNeedProfileEntity
import com.example.data.remote.BaleInlineButton
import com.example.data.model.AiTrainingItem
import com.example.data.model.AutoReplyRule
import com.example.data.model.BaleCallbackQuery
import com.example.data.model.BotSettings
import com.example.data.model.GatewayType
import com.example.data.model.IncomingBaleMessage
import com.example.data.model.LeatherProduct
import com.example.data.model.PaymentLink
import com.example.data.model.formatToman
import com.example.data.remote.BaleApiResult
import com.example.data.remote.BaleBotService
import com.example.data.remote.BaleCallbackAction
import com.example.data.remote.BaleInlineKeyboards
import com.example.crm.CrmIntelligence
import com.example.crm.FollowUpEngine
import com.example.data.local.CustomerOrderStore
import com.example.data.local.FinanceCrmFollowUpStore
import com.example.data.local.KnowledgeBaseStore
import com.example.data.local.database.entities.CrmCustomerMetaEntity
import com.example.data.local.database.entities.FinancialEventEntity
import com.example.data.remote.PersistentKeyboardCommand
import com.example.data.remote.PersistentKeyboardCommandMatcher
import com.example.data.repository.ShopDataSource
import com.example.finance.PaymentExecutionMode
import com.example.finance.PaymentGatewayCatalog
import com.example.finance.PaymentGatewayRouter
import com.example.finance.PaymentUrlNormalizer
import com.example.util.SecretMasker
import kotlinx.coroutines.CancellationException

private const val TAG = "BaleAutoResponder"

data class AutoRespondOutcome(
    val updatedMessage: IncomingBaleMessage,
    val repliedByRule: Boolean = false,
    val repliedByAi: Boolean = false,
    val textSent: Boolean = repliedByRule || repliedByAi,
    val extractedInsight: String? = null,
    val errorNote: String? = null,
    val voiceErrorNote: String? = null,
    val pendingVoiceScript: String? = null
)

class BaleAutoResponderEngine(
    private val baleService: BaleBotService,
    private val aiRepository: LeatherAiRepository,
    private val shopRepositoryProvider: () -> ShopDataSource,
    private val crmStore: CrmStore,
    private val voiceAudioHelper: VoiceAudioHelper,
    private val smartResponder: SmartCustomerResponder = SmartCustomerResponder(aiRepository),
    private val appContext: Context? = null,
    private val onVoiceLog: (VoiceDispatchLogEntry) -> Unit = {},
    private val chatVoicePreferenceStore: ChatVoicePreferenceStore = ChatVoicePreferenceStore(),
    private val chatOrderStateStore: ChatOrderStateStore = ChatOrderStateStore(),
    private val customerNeedProfileStore: CustomerNeedProfileStore = CustomerNeedProfileStore(),
    private val customerOrderStore: CustomerOrderStore? = null,
    private val financeCrmFollowUpStore: FinanceCrmFollowUpStore? = null,
    private val followUpEngine: FollowUpEngine? = null,
    private val knowledgeBaseStore: KnowledgeBaseStore? = null,
    private val groupAssistantEngine: BaleGroupAssistantEngine? = null,
    private val onReceiptSubmitted: (FinancialEventEntity) -> Unit = { event ->
        appContext?.let { ManagerReceiptNotifier.notifyReceiptSubmitted(it, event) }
    }
) {
    private val voiceDispatcher = BaleVoiceReplyDispatcher(
        baleService = baleService,
        aiRepository = aiRepository,
        crmStore = crmStore,
        voiceAudioHelper = voiceAudioHelper,
        chatVoicePreferenceStore = chatVoicePreferenceStore,
        onVoiceLog = onVoiceLog
    )

    private val paymentOrderDispatcher = BalePaymentOrderDispatcher(
        baleService = baleService,
        crmStore = crmStore,
        chatVoicePreferenceStore = chatVoicePreferenceStore,
        voiceDispatcher = voiceDispatcher,
        customerOrderStore = customerOrderStore,
        financeCrmFollowUpStore = financeCrmFollowUpStore
    )

    private fun isReplyVoiceAlreadyDispatched(chatId: String, replyKey: String): Boolean =
        voiceDispatcher.isReplyVoiceAlreadyDispatched(chatId, replyKey)

    private fun rememberVoiceScript(chatId: String, text: String): String =
        voiceDispatcher.rememberVoiceScript(chatId, text)

    private fun lookupVoiceScript(replyKey: String): String? =
        voiceDispatcher.lookupVoiceScript(replyKey)

    private suspend fun sendVoiceToggleConfirmation(
        token: String,
        chatId: String,
        senderName: String,
        senderUsername: String,
        newVoiceEnabled: Boolean,
        settings: BotSettings = BotSettings()
    ): Result<Long> = voiceDispatcher.sendVoiceToggleConfirmation(
        token = token,
        chatId = chatId,
        senderName = senderName,
        senderUsername = senderUsername,
        newVoiceEnabled = newVoiceEnabled,
        settings = settings
    )

    private suspend fun deliverSingleVoiceReply(
        token: String,
        chatId: String,
        voiceScript: String,
        settings: BotSettings,
        caption: String,
        voiceEnabled: Boolean,
        replyKey: String? = null,
        contextLabelFa: String = "ویس خودکار"
    ): VoiceDeliveryResult = voiceDispatcher.deliverSingleVoiceReply(
        token = token,
        chatId = chatId,
        voiceScript = voiceScript,
        settings = settings,
        caption = caption,
        voiceEnabled = voiceEnabled,
        replyKey = replyKey,
        contextLabelFa = contextLabelFa
    )

    private fun buildGatewayVoiceSummary(gateway: GatewayType, shopName: String): String =
        voiceDispatcher.buildGatewayVoiceSummary(gateway, shopName)

    private fun isVoicePlaceholderText(raw: String): Boolean =
        voiceDispatcher.isVoicePlaceholderText(raw)

    suspend fun handleCallbackQuery(
        callback: BaleCallbackQuery,
        settings: BotSettings,
        products: List<LeatherProduct>,
        paymentLinks: List<PaymentLink> = emptyList()
    ): Boolean {
        val token = settings.botToken
        if (token.isBlank()) return false

        // Stage 8: Customer clicked an interactive button -> immediately stop any active automated follow-up
        runCatching { followUpEngine?.stopOnCustomerReply(callback.chatId) }

        val action = BaleInlineKeyboards.parseCallbackData(callback.data)
        val matchedProduct = when (action) {
            is BaleCallbackAction.ViewProduct ->
                products.firstOrNull { it.id.take(18).equals(action.productShortId, ignoreCase = true) }
            is BaleCallbackAction.OrderProduct ->
                products.firstOrNull { it.id.take(18).equals(action.productShortId, ignoreCase = true) }
            is BaleCallbackAction.ProductSizeGuide ->
                products.firstOrNull { it.id.take(18).equals(action.productShortId, ignoreCase = true) }
            is BaleCallbackAction.SelectGateway ->
                products.firstOrNull { it.id.take(18).equals(action.trackingCode, ignoreCase = true) }
            else -> null
        }

        // Stage 8: Track viewed product, funnel progression, and gateway selection financial event
        runCatching {
            val cust = customerOrderStore?.getOrCreateCustomer(
                chatId = callback.chatId,
                displayName = callback.senderName,
                username = callback.senderUsername
            )
            if (matchedProduct != null) {
                financeCrmFollowUpStore?.recordViewedProduct(callback.chatId, matchedProduct.title)
            }
            when (action) {
                is BaleCallbackAction.OrderProduct -> {
                    financeCrmFollowUpStore?.updateFunnelStage(callback.chatId, CrmCustomerMetaEntity.STAGE_ORDER_INTAKE, hotnessScore = 75)
                    financeCrmFollowUpStore?.recordFinancialEvent(
                        chatId = callback.chatId,
                        customerCode = cust?.customerCode.orEmpty(),
                        customerName = cust?.fullName?.ifBlank { callback.senderName } ?: callback.senderName,
                        productTitle = matchedProduct?.title.orEmpty(),
                        amountToman = matchedProduct?.priceToman ?: 0L,
                        eventType = FinancialEventEntity.EVENT_PAYMENT_REQUESTED,
                        financeStatus = FinancialEventEntity.STATUS_INCOMPLETE_INFO,
                        note = "کلیک روی دکمه سفارش محصول"
                    )
                }
                is BaleCallbackAction.SelectGateway -> {
                    val gw = PaymentGatewayRouter.gatewayFromCallbackCode(action.gatewayCode)
                    financeCrmFollowUpStore?.updateFunnelStage(callback.chatId, CrmCustomerMetaEntity.STAGE_AWAITING_PAYMENT, hotnessScore = 90)
                    financeCrmFollowUpStore?.recordFinancialEvent(
                        chatId = callback.chatId,
                        customerCode = cust?.customerCode.orEmpty(),
                        customerName = cust?.fullName?.ifBlank { callback.senderName } ?: callback.senderName,
                        productTitle = matchedProduct?.title.orEmpty(),
                        amountToman = matchedProduct?.priceToman ?: 0L,
                        gatewayType = gw.faLabel,
                        trackingCode = action.trackingCode,
                        eventType = FinancialEventEntity.EVENT_LINK_OR_CARD_SENT,
                        financeStatus = FinancialEventEntity.STATUS_AWAITING_PAYMENT,
                        note = "ارسال اطلاعات درگاه ${gw.faLabel}"
                    )
                }
                else -> Unit
            }
        }

        val voiceEnabled = chatVoicePreferenceStore.isVoiceEnabled(callback.chatId)
        val (toastText, showAlert) = when (action) {
            is BaleCallbackAction.Invalid -> action.reason to false
            BaleCallbackAction.OpenMainMenu -> "منوی اصلی فروشگاه" to false
            is BaleCallbackAction.OpenCatalogPage -> "نمایش کاتالوگ محصولات" to false
            is BaleCallbackAction.ViewProduct -> {
                if (matchedProduct == null) "این محصول دیگر در کاتالوگ نیست." to true
                else matchedProduct.title.take(40) to false
            }
            is BaleCallbackAction.OrderProduct -> "راهنمای ثبت سفارش ارسال شد" to false
            is BaleCallbackAction.ProductSizeGuide -> "سایز و رنگ محصول" to false
            BaleCallbackAction.OpenSizeGuide -> "راهنمای سایز" to false
            BaleCallbackAction.OpenShippingWarranty -> "اصالت و ارسال" to false
            BaleCallbackAction.OpenConsultant -> "مشاور هوشمند آماده است" to false
            BaleCallbackAction.OpenPayments -> "روش‌های پرداخت" to false
            is BaleCallbackAction.SelectGateway -> {
                val gw = PaymentGatewayRouter.gatewayFromCallbackCode(action.gatewayCode)
                "در حال ارسال اطلاعات ${gw.faLabel}" to false
            }
            is BaleCallbackAction.RequestVoiceReply -> {
                if (isReplyVoiceAlreadyDispatched(callback.chatId, action.replyKey)) {
                    "پاسخ صوتی این پیام قبلاً ارسال شده است." to false
                } else {
                    "در حال ارسال پاسخ صوتی…" to false
                }
            }
            BaleCallbackAction.ToggleVoicePreference -> {
                if (voiceEnabled) "پیام صوتی لغو شد" to false else "پیام صوتی فعال شد" to false
            }
            is BaleCallbackAction.NeedsAnswer -> "انتخاب شما ثبت شد" to false
            is BaleCallbackAction.NeedsOther -> "لطفاً نظر خود را بنویسید یا ویس بفرستید" to false
            BaleCallbackAction.NeedsBestsellers -> "مدل‌های پرفروش ارسال شد" to false
            is BaleCallbackAction.PayOrder -> "در حال باز کردن درگاه‌های پرداخت…" to false
            is BaleCallbackAction.PaidSendReceipt -> "حالت ارسال رسید فعال شد؛ لطفاً عکس رسید را بفرستید" to false
            is BaleCallbackAction.CancelReceipt -> "ارسال رسید لغو شد" to false
        }

        // Always acknowledge the callback query FIRST and ONLY ONCE per callback.
        baleService.answerCallbackQuery(
            token = token,
            callbackQueryId = callback.id,
            text = toastText,
            showAlert = showAlert
        )

        val callbackMessageId = callback.messageId.takeIf { it > 0L }

        return when (action) {
            is BaleCallbackAction.Invalid -> false
            BaleCallbackAction.ToggleVoicePreference -> {
                val newState = chatVoicePreferenceStore.toggleVoiceEnabled(callback.chatId)
                sendVoiceToggleConfirmation(
                    token = token,
                    chatId = callback.chatId,
                    senderName = callback.senderName,
                    senderUsername = callback.senderUsername,
                    newVoiceEnabled = newState,
                    settings = settings
                ).isSuccess
            }
            BaleCallbackAction.OpenMainMenu -> {
                val welcome = settings.welcomeMessage.ifBlank {
                    "خوش آمدید به فروشگاه ${settings.shopName}! گزینه مورد نظر را انتخاب کنید:"
                }
                val sent = baleService.sendMessage(
                    token = token,
                    chatId = callback.chatId,
                    text = welcome,
                    replyMarkup = BaleInlineKeyboards.appendVoiceToggleButton(BaleInlineKeyboards.mainMenuKeyboard(), voiceEnabled),
                    menuTag = "MAIN_MENU",
                    editMessageId = callbackMessageId
                )
                sent.isSuccess
            }
            is BaleCallbackAction.OpenCatalogPage -> {
                if (products.isEmpty()) {
                    val emptyText = "در حال حاضر محصولی در کاتالوگ ثبت نشده است."
                    val sent = baleService.sendMessage(
                        token = token,
                        chatId = callback.chatId,
                        text = emptyText,
                        replyMarkup = BaleInlineKeyboards.voiceToggleReplyKeyboard(voiceEnabled)
                    )
                    if (sent.isSuccess && voiceEnabled) {
                        deliverSingleVoiceReply(token, callback.chatId, emptyText, settings, "🎙 ${settings.shopName}", true)
                    }
                    sent.isSuccess
                } else {
                    baleService.sendMessage(
                        token = token,
                        chatId = callback.chatId,
                        text = "👜 کاتالوگ چرم طبیعی ${settings.shopName} (صفحه ${action.page + 1}):\nروی هر مدل لمس کنید تا مشخصات و قیمت دقیق را ببینید:",
                        replyMarkup = BaleInlineKeyboards.appendVoiceToggleButton(
                            BaleInlineKeyboards.catalogListKeyboard(products, page = action.page),
                            voiceEnabled
                        ),
                        menuTag = "CATALOG_MENU",
                        editMessageId = callbackMessageId
                    ).isSuccess
                }
            }
            is BaleCallbackAction.ViewProduct -> {
                val product = matchedProduct ?: return false
                chatOrderStateStore.mergeAndSave(
                    chatId = callback.chatId,
                    senderName = callback.senderName,
                    matchedProduct = product,
                    lastIntent = "VIEW_PRODUCT"
                )
                val text = buildString {
                    append("👜 ${product.title}\n")
                    append("نوع چرم: ${product.leatherTypeEnum().faLabel}\n")
                    append("قیمت دقیق: ${formatToman(product.priceToman)}\n")
                    append("موجودی: ${product.stockCount} عدد\n")
                    if (product.sizes.isNotBlank()) append("سایز: ${product.sizes}\n")
                    if (product.colors.isNotBlank()) append("رنگ: ${product.colors}\n")
                    if (product.description.isNotBlank()) append("\n${product.description}")
                }
                val kb = BaleInlineKeyboards.appendVoiceToggleButton(
                    BaleInlineKeyboards.productActionKeyboard(product),
                    voiceEnabled
                )
                val rawImg = product.imageUrl?.trim().orEmpty()
                val sent = when {
                    appContext != null && (rawImg.startsWith("file://", ignoreCase = true) || rawImg.startsWith("content://", ignoreCase = true)) ->
                        baleService.sendPhotoByUri(appContext, token, callback.chatId, Uri.parse(rawImg), caption = text, replyMarkup = kb)
                    rawImg.startsWith("https://", ignoreCase = true) || rawImg.startsWith("http://", ignoreCase = true) ->
                        baleService.sendPhotoByUrl(token, callback.chatId, rawImg, caption = text, replyMarkup = kb)
                    else ->
                        baleService.sendMessage(token, callback.chatId, text = text, replyMarkup = kb)
                }
                if (sent.isSuccess && voiceEnabled) {
                    deliverSingleVoiceReply(token, callback.chatId, text, settings, "🎙 معرفی ${product.title.take(40)}", true)
                }
                sent.isSuccess
            }
            is BaleCallbackAction.OrderProduct -> {
                val product = matchedProduct
                if (product != null) {
                    chatOrderStateStore.mergeAndSave(
                        chatId = callback.chatId,
                        senderName = callback.senderName,
                        matchedProduct = product,
                        lastIntent = "ORDER_PRODUCT"
                    )
                }
                val name = product?.title ?: "محصول انتخابی"
                val priceLine = product?.let { "\nقیمت دقیق: ${formatToman(it.priceToman)}" }.orEmpty()
                val kb = BaleInlineKeyboards.appendVoiceToggleButton(
                    BaleInlineKeyboards.multiGatewayPaymentKeyboard(
                        settings = settings,
                        trackingCode = action.productShortId,
                        directGatewayUrl = product?.paymentUrl,
                        paymentLinks = paymentLinks
                    ),
                    voiceEnabled
                )
                val orderText = "🛒 برای نهایی کردن سفارش «$name»$priceLine، لطفاً رنگ/سایز و آدرس کامل را بنویسید یا روش پرداخت را انتخاب کنید:"
                val sent = baleService.sendMessage(
                    token = token,
                    chatId = callback.chatId,
                    text = orderText,
                    replyMarkup = kb,
                    menuTag = "PAYMENT_MENU"
                )
                if (sent.isSuccess && voiceEnabled) {
                    deliverSingleVoiceReply(token, callback.chatId, orderText, settings, "🎙 راهنمای سفارش ${settings.shopName}", true)
                }
                sent.isSuccess
            }
            is BaleCallbackAction.ProductSizeGuide -> {
                val product = matchedProduct
                val details = if (product != null) {
                    "📏 مشخصات سایز و رنگ «${product.title}»:\nسایزها: ${product.sizes.ifBlank { "استاندارد" }}\nرنگ‌ها: ${product.colors.ifBlank { "طبق کاتالوگ" }}\nموجودی فعلی: ${product.stockCount} عدد"
                } else {
                    "برای راهنمای دقیق سایز کفش، طول کف پا را به سانتی‌متر ارسال کنید."
                }
                val sent = baleService.sendMessage(
                    token = token,
                    chatId = callback.chatId,
                    text = details,
                    replyMarkup = BaleInlineKeyboards.voiceToggleReplyKeyboard(voiceEnabled)
                )
                if (sent.isSuccess && voiceEnabled) {
                    deliverSingleVoiceReply(token, callback.chatId, details, settings, "🎙 راهنمای سایز و رنگ", true)
                }
                sent.isSuccess
            }
            BaleCallbackAction.OpenSizeGuide -> {
                val guideText = "📏 راهنمای سریع انتخاب سایز:\nکف پا را روی کاغذ بگذارید و فاصله پاشنه تا بلندترین انگشت را به سانتی‌متر برایمان بنویسید تا سایز دقیق را اعلام کنیم."
                val sent = baleService.sendMessage(
                    token = token,
                    chatId = callback.chatId,
                    text = guideText,
                    replyMarkup = BaleInlineKeyboards.voiceToggleReplyKeyboard(voiceEnabled)
                )
                if (sent.isSuccess && voiceEnabled) {
                    deliverSingleVoiceReply(token, callback.chatId, guideText, settings, "🎙 راهنمای سایز ${settings.shopName}", true)
                }
                sent.isSuccess
            }
            BaleCallbackAction.OpenShippingWarranty -> {
                val shipText = "🛡 محصولات چرم طبیعی ${settings.shopName} با تضمین اصالت چرم، بسته‌بندی ایمن و ارسال پیشتاز/تیپاکس به سراسر ایران ارائه می‌شوند."
                val sent = baleService.sendMessage(
                    token = token,
                    chatId = callback.chatId,
                    text = shipText,
                    replyMarkup = BaleInlineKeyboards.voiceToggleReplyKeyboard(voiceEnabled)
                )
                if (sent.isSuccess && voiceEnabled) {
                    deliverSingleVoiceReply(token, callback.chatId, shipText, settings, "🎙 اصالت و ارسال ${settings.shopName}", true)
                }
                sent.isSuccess
            }
            BaleCallbackAction.OpenConsultant -> {
                val consultText = "🤖 سؤال خود را درباره مدل کیف، کفش، سایز، ست رنگی یا نگهداری چرم طبیعی بنویسید یا ویس بفرستید تا سریع راهنمایی‌تان کنم."
                val sent = baleService.sendMessage(
                    token = token,
                    chatId = callback.chatId,
                    text = consultText,
                    replyMarkup = BaleInlineKeyboards.voiceToggleReplyKeyboard(voiceEnabled)
                )
                if (sent.isSuccess && voiceEnabled) {
                    deliverSingleVoiceReply(token, callback.chatId, consultText, settings, "🎙 مشاور هوشمند ${settings.shopName}", true)
                }
                sent.isSuccess
            }
            BaleCallbackAction.OpenPayments -> {
                baleService.sendMessage(
                    token = token,
                    chatId = callback.chatId,
                    text = "💳 روش‌های پرداخت فعال فروشگاه ${settings.shopName}:\nلطفاً روش پرداخت مورد نظرتان را انتخاب کنید:",
                    replyMarkup = BaleInlineKeyboards.appendVoiceToggleButton(
                        BaleInlineKeyboards.multiGatewayPaymentKeyboard(
                            settings = settings,
                            trackingCode = "pay",
                            paymentLinks = paymentLinks
                        ),
                        voiceEnabled,
                        settings.persistentKeyboardConfig()
                    ),
                    menuTag = "PAYMENT_MENU",
                    editMessageId = callbackMessageId
                ).isSuccess
            }
            is BaleCallbackAction.PayOrder -> {
                val orders = runCatching { customerOrderStore?.getOrdersForChat(callback.chatId).orEmpty() }.getOrDefault(emptyList())
                val targetOrder = orders.firstOrNull {
                    it.orderCode.equals(action.orderCode, ignoreCase = true) ||
                        it.orderCode.replace("-", "").equals(action.orderCode.replace("-", ""), ignoreCase = true)
                } ?: PersistentKeyboardCommandHelper.findOpenUnpaidOrder(orders)
                val prod = targetOrder?.productId?.takeIf { it.isNotBlank() }?.let { pid ->
                    products.firstOrNull { it.id == pid }
                }
                val orderLabel = targetOrder?.let {
                    "سفارش ${it.orderCode} (${it.productTitle.ifBlank { "محصول چرمی" }}) به مبلغ ${formatToman(it.totalPriceToman)}"
                } ?: "سفارش ${action.orderCode}"
                baleService.sendMessage(
                    token = token,
                    chatId = callback.chatId,
                    text = "💳 روش پرداخت برای $orderLabel را انتخاب کنید:",
                    replyMarkup = BaleInlineKeyboards.appendVoiceToggleButton(
                        BaleInlineKeyboards.multiGatewayPaymentKeyboard(
                            settings = settings,
                            trackingCode = targetOrder?.orderCode ?: action.orderCode,
                            directGatewayUrl = prod?.paymentUrl,
                            paymentLinks = paymentLinks
                        ),
                        voiceEnabled,
                        settings.persistentKeyboardConfig()
                    ),
                    menuTag = "PAYMENT_MENU"
                ).isSuccess
            }
            is BaleCallbackAction.SelectGateway -> {
                val resolution = PaymentGatewayRouter.resolve(
                    gatewayCode = action.gatewayCode,
                    trackingCode = action.trackingCode,
                    settings = settings,
                    product = matchedProduct,
                    paymentLinks = paymentLinks
                )

                if (resolution.mode == PaymentExecutionMode.NATIVE_BALE_INVOICE &&
                    settings.paymentProviderToken.isNotBlank() &&
                    matchedProduct != null &&
                    matchedProduct.priceToman > 0L
                ) {
                    val invoiceRes = baleService.sendInvoice(
                        token = token,
                        chatId = callback.chatId,
                        title = matchedProduct.title,
                        description = "سفارش ${matchedProduct.title} | ${resolution.gateway.faLabel}",
                        payload = action.trackingCode.ifBlank { matchedProduct.id },
                        providerToken = settings.paymentProviderToken,
                        amountToman = matchedProduct.priceToman
                    )
                    if (invoiceRes.isSuccess) {
                        crmStore.appendOutgoing(
                            chatId = callback.chatId,
                            customerName = callback.senderName,
                            customerUsername = callback.senderUsername,
                            text = SecretMasker.sanitizeText(resolution.customerMessageFa),
                            replySource = "AUTO_RULE"
                        )
                        return true
                    }
                }

                val basePayBtn = resolution.targetUrl?.let { url ->
                    BaleInlineKeyboards.singleUrlButton(
                        buttonText = "💳 ورود به ${resolution.gateway.faLabel}",
                        buttonUrl = url
                    )
                }
                val orderCodeForReceipt = action.trackingCode.trim().ifBlank {
                    runCatching { customerOrderStore?.getLatestOrderForChat(callback.chatId)?.orderCode }.getOrNull().orEmpty()
                }.ifBlank { "order" }
                val payWithReceiptBtns = BaleInlineKeyboards.appendReceiptActionButtons(
                    existingMarkup = basePayBtn,
                    orderCode = orderCodeForReceipt
                )
                val finalPayMarkup = BaleInlineKeyboards.attachVoiceToggleMarkup(
                    payWithReceiptBtns,
                    voiceEnabled,
                    settings.persistentKeyboardConfig()
                )
                val sent = baleService.sendMessage(
                    token = token,
                    chatId = callback.chatId,
                    text = resolution.customerMessageFa,
                    replyMarkup = finalPayMarkup
                )
                if (sent.isSuccess) {
                    var sentVoicePath: String? = null
                    if (voiceEnabled) {
                        val voiceDelivery = deliverSingleVoiceReply(
                            token = token,
                            chatId = callback.chatId,
                            voiceScript = buildGatewayVoiceSummary(resolution.gateway, settings.shopName),
                            settings = settings,
                            caption = "🎙 راهنمای پرداخت ${settings.shopName}",
                            voiceEnabled = true,
                            contextLabelFa = "ویس راهنمای پرداخت"
                        )
                        sentVoicePath = voiceDelivery.sentFilePath
                    }
                    crmStore.appendOutgoing(
                        chatId = callback.chatId,
                        customerName = callback.senderName,
                        customerUsername = callback.senderUsername,
                        text = SecretMasker.sanitizeText(resolution.customerMessageFa),
                        replySource = "AUTO_RULE",
                        voiceFilePath = sentVoicePath
                    )
                }
                sent.isSuccess
            }
            is BaleCallbackAction.RequestVoiceReply -> {
                // Stage 4: If voice for this replyKey was already sent (auto or previous tap), NEVER re-synthesize or re-send.
                if (isReplyVoiceAlreadyDispatched(callback.chatId, action.replyKey)) {
                    return true
                }

                val sourceText = lookupVoiceScript(action.replyKey)
                    ?.takeIf { it.isNotBlank() }
                    ?: callback.messageText.takeIf { it.isNotBlank() }
                    ?: crmStore.threads.value
                        .firstOrNull { it.chatId == callback.chatId }
                        ?.messages
                        ?.lastOrNull { it.fromSeller && it.text.isNotBlank() }
                        ?.text
                        .orEmpty()

                if (sourceText.isBlank()) {
                    baleService.sendMessage(
                        token = token,
                        chatId = callback.chatId,
                        text = "متن این پیام برای تبدیل به صوت یافت نشد. لطفاً سؤال خود را دوباره ارسال کنید.",
                        replyMarkup = BaleInlineKeyboards.voiceToggleReplyKeyboard(voiceEnabled)
                    )
                    return false
                }

                val delivery = deliverSingleVoiceReply(
                    token = token,
                    chatId = callback.chatId,
                    voiceScript = sourceText,
                    settings = settings,
                    caption = "🎙 پاسخ صوتی ${settings.shopName}",
                    voiceEnabled = true,
                    replyKey = action.replyKey,
                    contextLabelFa = "ویس درخواستی"
                )
                if (delivery.sentFilePath != null) {
                    crmStore.appendOutgoing(
                        chatId = callback.chatId,
                        customerName = callback.senderName,
                        customerUsername = callback.senderUsername,
                        text = "🎙 پاسخ صوتی (درخواست مشتری): ${sourceText.take(160)}",
                        replySource = "VOICE",
                        voiceFilePath = delivery.sentFilePath
                    )
                    true
                } else {
                    baleService.sendMessage(
                        token = token,
                        chatId = callback.chatId,
                        text = "در حال حاضر سرویس تبدیل متن به صوت در دسترس نیست؛ لطفاً متن پاسخ بالا را مطالعه بفرمایید.",
                        replyMarkup = BaleInlineKeyboards.voiceToggleReplyKeyboard(voiceEnabled)
                    )
                    false
                }
            }
            is BaleCallbackAction.NeedsAnswer -> {
                val step = NeedsDiscoveryStep.fromCode(action.stepCode) ?: return false
                val ndSettings = settings.needsDiscoverySettings()
                val tpl = ndSettings.templateFor(step)
                val selectedOption = tpl.normalizedOptions().getOrNull(action.optionIndex) ?: return false
                val existingProfile = customerNeedProfileStore.get(callback.chatId)
                val updatedProfile = NeedsDiscoveryEngine.applyButtonSelection(
                    existing = existingProfile,
                    step = step,
                    optionLabel = selectedOption,
                    catalogProducts = products
                )
                customerNeedProfileStore.save(updatedProfile)

                val analysis = CustomerIntentAnalyzer.analyze(selectedOption)
                val decision = NeedsDiscoveryEngine.decideNextStep(
                    profile = updatedProfile,
                    settings = ndSettings,
                    customerMessage = selectedOption,
                    analysis = analysis,
                    catalogProducts = products,
                    triggeredByDiscoveryButton = true
                )
                dispatchNeedsDiscoveryCallbackResult(
                    token = token,
                    chatId = callback.chatId,
                    senderName = callback.senderName,
                    senderUsername = callback.senderUsername,
                    profile = updatedProfile,
                    decision = decision,
                    settings = settings,
                    products = products,
                    voiceEnabled = voiceEnabled
                )
            }
            is BaleCallbackAction.NeedsOther -> {
                val step = NeedsDiscoveryStep.fromCode(action.stepCode) ?: return false
                val existingProfile = customerNeedProfileStore.get(callback.chatId)
                customerNeedProfileStore.save(
                    existingProfile.copy(
                        awaitingOtherStep = step.code,
                        updatedAtEpochMs = System.currentTimeMillis()
                    )
                )
                val promptText = "حتماً! لطفاً درباره «${step.titleFa}» هر مدل، رنگ، سایز یا توضیحی که مدنظرتان است را بنویسید یا ویس بفرستید تا دقیقاً مطابق خواسته‌تان راهنماییتان کنم."
                val sent = baleService.sendMessage(
                    token = token,
                    chatId = callback.chatId,
                    text = promptText,
                    replyMarkup = BaleInlineKeyboards.voiceToggleReplyKeyboard(voiceEnabled),
                    bypassDedupe = true
                )
                if (sent.isSuccess) {
                    val voiceDelivery = deliverSingleVoiceReply(
                        token = token,
                        chatId = callback.chatId,
                        voiceScript = promptText,
                        settings = settings,
                        caption = "🎙 راهنمای نیازسنجی ${settings.shopName}",
                        voiceEnabled = voiceEnabled,
                        contextLabelFa = "ویس نیازسنجی"
                    )
                    crmStore.appendOutgoing(
                        chatId = callback.chatId,
                        customerName = callback.senderName,
                        customerUsername = callback.senderUsername,
                        text = promptText,
                        replySource = "AI_AUTO",
                        voiceFilePath = voiceDelivery.sentFilePath
                    )
                }
                sent.isSuccess
            }
            BaleCallbackAction.NeedsBestsellers -> {
                val existingProfile = customerNeedProfileStore.get(callback.chatId)
                val bestsellers = NeedsDiscoveryEngine.pickBestsellers(products)
                val decision = NeedsDiscoveryDecision.ShowBestsellers(
                    bestsellers = bestsellers,
                    complement = NeedsDiscoveryEngine.buildTailoredRecommendations(existingProfile, products).second
                )
                dispatchNeedsDiscoveryCallbackResult(
                    token = token,
                    chatId = callback.chatId,
                    senderName = callback.senderName,
                    senderUsername = callback.senderUsername,
                    profile = existingProfile,
                    decision = decision,
                    settings = settings,
                    products = products,
                    voiceEnabled = voiceEnabled
                )
            }
            is BaleCallbackAction.PaidSendReceipt -> {
                val latestOrder = runCatching {
                    val orders = customerOrderStore?.getOrdersForChat(callback.chatId).orEmpty()
                    orders.firstOrNull {
                        it.orderCode.equals(action.orderCode, ignoreCase = true) ||
                            it.orderCode.replace("-", "").equals(action.orderCode.replace("-", ""), ignoreCase = true)
                    } ?: PersistentKeyboardCommandHelper.findOpenUnpaidOrder(orders)
                }.getOrNull()
                val resolvedOrderCode = latestOrder?.orderCode?.takeIf { it.isNotBlank() }
                    ?: action.orderCode.takeIf { it.isNotBlank() && !it.equals("order", ignoreCase = true) }
                    ?: "order"
                chatOrderStateStore.enterAwaitingReceipt(
                    chatId = callback.chatId,
                    orderCode = resolvedOrderCode,
                    gatewayLabel = latestOrder?.paymentGateway.orEmpty()
                )
                val orderHint = if (resolvedOrderCode != "order") " برای سفارش $resolvedOrderCode" else ""
                val promptText = "📸 لطفاً تصویر رسید واریز خود را$orderHint همین‌جا ارسال بفرمایید.\nبه‌محض دریافت عکس رسید، برای بررسی و تأیید به بخش مالی ارسال می‌شود."
                val cancelMarkup = BaleInlineKeyboards.attachVoiceToggleMarkup(
                    BaleInlineKeyboards.cancelReceiptOnlyKeyboard(resolvedOrderCode),
                    voiceEnabled,
                    settings.persistentKeyboardConfig()
                )
                val sent = baleService.sendMessage(
                    token = token,
                    chatId = callback.chatId,
                    text = promptText,
                    replyMarkup = cancelMarkup,
                    bypassDedupe = true
                )
                if (sent.isSuccess) {
                    crmStore.appendOutgoing(
                        chatId = callback.chatId,
                        customerName = callback.senderName,
                        customerUsername = callback.senderUsername,
                        text = promptText,
                        replySource = "AUTO_RULE"
                    )
                }
                sent.isSuccess
            }
            is BaleCallbackAction.CancelReceipt -> {
                chatOrderStateStore.clearAwaitingReceipt(
                    chatId = callback.chatId,
                    nextStage = com.example.data.local.database.entities.ChatOrderStateEntity.STAGE_PAYMENT_READY
                )
                val cancelText = "❌ ارسال رسید لغو شد. هر زمان مایل بودید می‌توانید دوباره از بخش پرداخت اقدام کنید یا سؤال خود را بپرسید."
                val sent = baleService.sendMessage(
                    token = token,
                    chatId = callback.chatId,
                    text = cancelText,
                    replyMarkup = BaleInlineKeyboards.voiceToggleReplyKeyboard(voiceEnabled, settings.persistentKeyboardConfig()),
                    bypassDedupe = true
                )
                if (sent.isSuccess) {
                    crmStore.appendOutgoing(
                        chatId = callback.chatId,
                        customerName = callback.senderName,
                        customerUsername = callback.senderUsername,
                        text = cancelText,
                        replySource = "AUTO_RULE"
                    )
                }
                sent.isSuccess
            }
        }
    }

    private suspend fun dispatchNeedsDiscoveryCallbackResult(
        token: String,
        chatId: String,
        senderName: String,
        senderUsername: String,
        profile: CustomerNeedProfileEntity,
        decision: NeedsDiscoveryDecision,
        settings: BotSettings,
        products: List<LeatherProduct>,
        voiceEnabled: Boolean
    ): Boolean {
        return when (decision) {
            is NeedsDiscoveryDecision.AskSingleQuestion -> {
                val nextProfile = profile.copy(
                    questionsAskedCount = profile.questionsAskedCount + 1,
                    lastAskedStep = decision.step.code,
                    updatedAtEpochMs = System.currentTimeMillis()
                )
                customerNeedProfileStore.save(nextProfile)
                val questionBody = buildString {
                    if (decision.acknowledgmentPrefixFa.isNotBlank()) {
                        appendLine(decision.acknowledgmentPrefixFa)
                        appendLine()
                    }
                    append(decision.questionTextFa)
                }.trim()
                val baseMarkup = if (settings.inlineButtonsEnabled) {
                    BaleInlineKeyboards.needsQuestionKeyboard(decision.step, decision.quickOptions)
                } else null
                val finalMarkup = BaleInlineKeyboards.attachVoiceToggleMarkup(baseMarkup, voiceEnabled)
                val sent = baleService.sendMessage(
                    token = token,
                    chatId = chatId,
                    text = questionBody,
                    replyMarkup = finalMarkup,
                    bypassDedupe = true
                )
                if (sent.isSuccess) {
                    val voiceDelivery = deliverSingleVoiceReply(
                        token = token,
                        chatId = chatId,
                        voiceScript = questionBody,
                        settings = settings,
                        caption = "🎙 مشاوره خرید ${settings.shopName}",
                        voiceEnabled = voiceEnabled,
                        contextLabelFa = "ویس سؤال نیازسنجی"
                    )
                    crmStore.appendOutgoing(
                        chatId = chatId,
                        customerName = senderName,
                        customerUsername = senderUsername,
                        text = questionBody,
                        replySource = "AI_AUTO",
                        voiceFilePath = voiceDelivery.sentFilePath
                    )
                }
                sent.isSuccess
            }
            is NeedsDiscoveryDecision.RecommendProducts -> {
                sendTailoredRecommendationsMessage(
                    token = token,
                    chatId = chatId,
                    senderName = senderName,
                    senderUsername = senderUsername,
                    profile = profile,
                    primary = decision.primaryProducts,
                    complement = decision.complement,
                    isBestsellersMode = false,
                    settings = settings,
                    voiceEnabled = voiceEnabled
                ).first
            }
            is NeedsDiscoveryDecision.ShowBestsellers -> {
                sendTailoredRecommendationsMessage(
                    token = token,
                    chatId = chatId,
                    senderName = senderName,
                    senderUsername = senderUsername,
                    profile = profile,
                    primary = decision.bestsellers,
                    complement = decision.complement,
                    isBestsellersMode = true,
                    settings = settings,
                    voiceEnabled = voiceEnabled
                ).first
            }
            else -> {
                val (primary, complement) = NeedsDiscoveryEngine.buildTailoredRecommendations(profile, products)
                if (primary.isEmpty()) return false
                sendTailoredRecommendationsMessage(
                    token = token,
                    chatId = chatId,
                    senderName = senderName,
                    senderUsername = senderUsername,
                    profile = profile,
                    primary = primary,
                    complement = complement,
                    isBestsellersMode = false,
                    settings = settings,
                    voiceEnabled = voiceEnabled
                ).first
            }
        }
    }

    private suspend fun sendTailoredRecommendationsMessage(
        token: String,
        chatId: String,
        senderName: String,
        senderUsername: String,
        profile: CustomerNeedProfileEntity,
        primary: List<com.example.ai.RecommendedLeatherItem>,
        complement: com.example.ai.ComplementaryLeatherItem?,
        isBestsellersMode: Boolean,
        settings: BotSettings,
        voiceEnabled: Boolean
    ): Triple<Boolean, String?, String?> {
        val updatedProfile = profile.copy(
            firstRecommendationSent = true,
            browsingOnly = profile.browsingOnly || isBestsellersMode,
            awaitingOtherStep = "",
            updatedAtEpochMs = System.currentTimeMillis()
        )
        customerNeedProfileStore.save(updatedProfile)

        val text = NeedsDiscoveryEngine.formatRecommendationMessage(
            shopName = settings.shopName,
            profile = updatedProfile,
            primaryProducts = primary,
            complement = complement,
            isBestsellersMode = isBestsellersMode
        )
        val voiceScript = NeedsDiscoveryEngine.formatRecommendationVoiceScript(
            shopName = settings.shopName,
            primaryProducts = primary,
            complement = complement,
            isBestsellersMode = isBestsellersMode
        )
        val baseMarkup = if (settings.inlineButtonsEnabled) {
            BaleInlineKeyboards.recommendedProductsKeyboard(primary, complement)
        } else null
        val finalMarkup = BaleInlineKeyboards.attachVoiceToggleMarkup(baseMarkup, voiceEnabled)

        val sent = baleService.sendMessage(
            token = token,
            chatId = chatId,
            text = text,
            replyMarkup = finalMarkup,
            bypassDedupe = true
        )
        if (sent.isSuccess) {
            val voiceDelivery = deliverSingleVoiceReply(
                token = token,
                chatId = chatId,
                voiceScript = voiceScript,
                settings = settings,
                caption = if (isBestsellersMode) "🎙 پرفروش‌های ${settings.shopName}" else "🎙 پیشنهاد ویژه ${settings.shopName}",
                voiceEnabled = voiceEnabled,
                contextLabelFa = if (isBestsellersMode) "ویس پرفروش‌ها" else "ویس پیشنهاد نیازسنجی"
            )
            crmStore.appendOutgoing(
                chatId = chatId,
                customerName = senderName,
                customerUsername = senderUsername,
                text = text,
                replySource = "AI_AUTO",
                voiceFilePath = voiceDelivery.sentFilePath
            )
            return Triple(true, voiceDelivery.errorNote, voiceDelivery.retryScript)
        }
        return Triple(false, SecretMasker.safeMessage(sent.exceptionOrNull()), null)
    }

    suspend fun handleIncomingMessage(
        incoming: IncomingBaleMessage,
        settings: BotSettings,
        rules: List<AutoReplyRule>,
        products: List<LeatherProduct>,
        trainingItems: List<AiTrainingItem>,
        autoRespondEnabled: Boolean,
        paymentLinks: List<PaymentLink> = emptyList()
    ): AutoRespondOutcome {
        val token = settings.botToken
        if (!autoRespondEnabled || token.isBlank()) {
            val matchedRule = rules.firstOrNull { it.matchesInput(incoming.text) }
            return AutoRespondOutcome(incoming.copy(matchedRuleTitle = matchedRule?.title))
        }

        // Bale Group / Supergroup routing: per-group SELLER vs authorized TEAM_ASSISTANT mode,
        // strict internal-data guard in unauthorized groups, admin-only KnowledgeItem teaching,
        // and opt-in PII-scrubbed group learning.
        if (incoming.isGroupChat() && groupAssistantEngine != null) {
            when (
                val decision = groupAssistantEngine.handleGroupMessage(
                    incoming = incoming,
                    settings = settings,
                    products = products,
                    paymentLinks = paymentLinks
                )
            ) {
                is GroupMessageDecision.Handled -> return decision.outcome
                GroupMessageDecision.ContinueAsSellerMode -> { /* Fall through to default SELLER flow */ }
            }
        }

        // Stage 7 & 8: Ensure customer has a readable EC-XXXX code and immediately stop active follow-ups on reply
        val customerRecord = runCatching {
            customerOrderStore?.getOrCreateCustomer(
                chatId = incoming.chatId,
                displayName = incoming.senderName,
                username = incoming.senderUsername
            )
        }.getOrNull()
        runCatching { followUpEngine?.stopOnCustomerReply(incoming.chatId) }

        // Deterministic receipt capture: ONLY when this chat explicitly entered AWAITING_RECEIPT
        // via the «✅ واریز کردم، ارسال رسید» button (stored in ChatOrderState). Never relies on keywords,
        // never forwarded to AI, and never lost in CRM.
        val initialOrderState = chatOrderStateStore.getState(incoming.chatId)
        val hasIncomingPhoto = !incoming.photoFileId.isNullOrBlank() || !incoming.photoDownloadUrl.isNullOrBlank()
        if (initialOrderState.isAwaitingReceipt() && hasIncomingPhoto) {
            val localReceiptUri = runCatching {
                val photoId = incoming.photoFileId
                if (!photoId.isNullOrBlank()) {
                    val dl = baleService.downloadFileBytes(token, photoId)
                    if (dl is BaleApiResult.Success && dl.data.isNotEmpty()) {
                        val saved = voiceAudioHelper.saveDownloadedMedia(
                            prefix = "rcpt_${incoming.chatId.take(10)}",
                            extension = "jpg",
                            bytes = dl.data
                        )
                        saved?.let { Uri.fromFile(it).toString() }
                    } else null
                } else null
            }.getOrNull() ?: com.example.data.remote.BaleFileReference.stripTokenToFilePath(incoming.photoDownloadUrl)

            val pendingCode = initialOrderState.pendingReceiptOrderCode()
            val chatOrders = runCatching { customerOrderStore?.getOrdersForChat(incoming.chatId).orEmpty() }
                .getOrDefault(emptyList())
            val linkedOrder = chatOrders.firstOrNull { ord ->
                pendingCode.isNotBlank() && (
                    ord.orderCode.equals(pendingCode, ignoreCase = true) ||
                        ord.orderCode.replace("-", "").equals(pendingCode.replace("-", ""), ignoreCase = true)
                    )
            } ?: PersistentKeyboardCommandHelper.findOpenUnpaidOrder(chatOrders)
                ?: chatOrders.firstOrNull()

            val resolvedOrderCode = linkedOrder?.orderCode?.takeIf { it.isNotBlank() }
                ?: pendingCode.takeIf { it.isNotBlank() && !it.equals("order", ignoreCase = true) }
                ?: ""
            val resolvedProductTitle = linkedOrder?.productTitle?.takeIf { it.isNotBlank() }
                ?: initialOrderState.selectedProductTitle
            val resolvedAmount = linkedOrder?.totalPriceToman?.takeIf { it > 0L }
                ?: initialOrderState.budgetToman
            val resolvedGateway = linkedOrder?.paymentGateway?.takeIf { it.isNotBlank() }
                ?: initialOrderState.paymentGateway.ifBlank { "کارت‌به‌کارت / درگاه پرداخت" }
            val resolvedCustomerCode = customerRecord?.customerCode.orEmpty()
                .ifBlank { linkedOrder?.customerCode.orEmpty() }
            val resolvedCustomerName = customerRecord?.fullName?.ifBlank { incoming.senderName }
                ?: linkedOrder?.customerName?.ifBlank { incoming.senderName }
                ?: incoming.senderName

            val recorded = runCatching {
                financeCrmFollowUpStore?.recordFinancialEvent(
                    chatId = incoming.chatId,
                    customerCode = resolvedCustomerCode,
                    customerName = resolvedCustomerName,
                    orderCode = resolvedOrderCode,
                    productTitle = resolvedProductTitle,
                    amountToman = resolvedAmount,
                    gatewayType = resolvedGateway,
                    trackingCode = resolvedOrderCode,
                    eventType = FinancialEventEntity.EVENT_RECEIPT_SUBMITTED,
                    financeStatus = FinancialEventEntity.STATUS_AWAITING_RECEIPT_APPROVAL,
                    receiptPhotoUrl = localReceiptUri,
                    receiptFileId = incoming.photoFileId,
                    receiptApproved = false,
                    note = incoming.text.ifBlank { "تصویر رسید واریز ارسال شد" }
                )
            }.getOrNull()

            chatOrderStateStore.clearAwaitingReceipt(
                chatId = incoming.chatId,
                nextStage = com.example.data.local.database.entities.ChatOrderStateEntity.STAGE_ORDER_CONFIRMED
            )

            val eventForAlert = recorded ?: FinancialEventEntity(
                id = "rcpt_${incoming.chatId}_${System.currentTimeMillis()}",
                timestampEpochMs = System.currentTimeMillis(),
                chatId = incoming.chatId,
                customerCode = resolvedCustomerCode,
                customerName = resolvedCustomerName,
                orderCode = resolvedOrderCode,
                productTitle = resolvedProductTitle,
                amountToman = resolvedAmount,
                gatewayType = resolvedGateway,
                trackingCode = resolvedOrderCode,
                eventType = FinancialEventEntity.EVENT_RECEIPT_SUBMITTED,
                financeStatus = FinancialEventEntity.STATUS_AWAITING_RECEIPT_APPROVAL,
                receiptPhotoUrl = localReceiptUri,
                receiptFileId = incoming.photoFileId,
                receiptApproved = false
            )
            runCatching { onReceiptSubmitted(eventForAlert) }

            val codeLine = resolvedCustomerCode.takeIf { it.isNotBlank() }?.let { "\n🔖 کد مشتری: $it" }.orEmpty()
            val trackCode = recorded?.trackingCode?.takeIf { it.isNotBlank() } ?: resolvedOrderCode
            val trackLine = trackCode.takeIf { it.isNotBlank() }?.let { "\n🧾 کد پیگیری: $it" }.orEmpty()
            val ackText = "✅ رسید دریافت شد و در حال بررسی است.$codeLine$trackLine\nپس از بررسی در بخش مالی فروشگاه ${settings.shopName}، نتیجه تأیید واریزی برای شما ارسال می‌شود 🌿"
            val voiceEnabled = chatVoicePreferenceStore.isVoiceEnabled(incoming.chatId)
            val ackRes = baleService.sendMessage(
                token = token,
                chatId = incoming.chatId,
                text = ackText,
                replyMarkup = BaleInlineKeyboards.voiceToggleReplyKeyboard(voiceEnabled, settings.persistentKeyboardConfig()),
                bypassDedupe = true
            )
            if (ackRes.isSuccess) {
                crmStore.appendOutgoing(
                    chatId = incoming.chatId,
                    customerName = incoming.senderName,
                    customerUsername = incoming.senderUsername,
                    text = ackText,
                    replySource = "AUTO_RULE"
                )
            }
            return AutoRespondOutcome(
                updatedMessage = incoming.copy(
                    matchedRuleTitle = "ثبت رسید پرداخت مشتری",
                    autoReplied = ackRes.isSuccess,
                    replySource = "AUTO_RULE"
                ),
                repliedByRule = true,
                textSent = ackRes.isSuccess,
                errorNote = if (ackRes.isFailure) SecretMasker.safeMessage(ackRes.exceptionOrNull()) else null
            )
        }

        // 0. Stage 11: Intercept ALL persistent bottom ReplyKeyboard buttons BEFORE AI (never sent to LLM!)
        val kbConfig = settings.persistentKeyboardConfig()
        val matchedKbCommand = PersistentKeyboardCommandMatcher.match(incoming.text, kbConfig)
        if (matchedKbCommand != null) {
            return handlePersistentKeyboardCommand(
                command = matchedKbCommand,
                incoming = incoming,
                settings = settings,
                products = products,
                paymentLinks = paymentLinks
            )
        }

        // 0.5. Stage 4: ALWAYS download & transcribe incoming customer voice messages to Persian text
        // so rules, gateway routing, intent analysis, knowledge matching, AI, and CRM ALL understand what was spoken.
        var audioBytes: ByteArray? = null
        var effectiveIncoming = incoming
        if (!incoming.voiceFileId.isNullOrBlank()) {
            when (val dl = baleService.downloadFileBytes(token, incoming.voiceFileId)) {
                is BaleApiResult.Success -> {
                    audioBytes = dl.data
                    runCatching {
                        voiceAudioHelper.saveDownloadedMedia(
                            prefix = "in_${incoming.chatId.take(10)}",
                            extension = "ogg",
                            bytes = dl.data
                        )
                    }
                    val aiConfig = com.example.ai.AiRequestConfig.fromSettings(settings)
                    val transcript = aiRepository.transcribeCustomerVoice(
                        audioBytes = dl.data,
                        mimeType = "audio/ogg",
                        aiConfig = aiConfig
                    ).getOrNull()?.trim().orEmpty()
                    if (transcript.isNotBlank()) {
                        val mergedText = if (isVoicePlaceholderText(incoming.text)) {
                            transcript
                        } else {
                            "${incoming.text.trim()}\n$transcript"
                        }
                        effectiveIncoming = incoming.copy(text = mergedText)
                    }
                }
                is BaleApiResult.Error -> {
                    if (BuildConfig.DEBUG) Log.w(TAG, "Voice download skipped: ${dl.userMessageFa}")
                }
            }
        }

        val voiceEnabled = chatVoicePreferenceStore.isVoiceEnabled(effectiveIncoming.chatId)
        val matchedRule = rules.firstOrNull { it.matchesInput(effectiveIncoming.text) }

        // 1. Handle /start welcome message with persistent 4-row bottom ReplyKeyboardMarkup (Stage 11)
        if (matchedRule == null && effectiveIncoming.text.trim().equals("/start", ignoreCase = true)) {
            val welcome = settings.welcomeMessage.ifBlank {
                "سلام! به فروشگاه ${settings.shopName} خوش آمدید. از منوی پایین انتخاب کنید یا سؤال خود را بنویسید."
            }
            baleService.invalidateReplyKeyboard(effectiveIncoming.chatId)
            val persistentKb = BaleInlineKeyboards.persistentMainReplyKeyboard(voiceEnabled, kbConfig)
                ?: BaleInlineKeyboards.voiceToggleReplyKeyboard(voiceEnabled, kbConfig)
            val res = baleService.sendMessage(
                token = token,
                chatId = effectiveIncoming.chatId,
                text = welcome,
                replyMarkup = persistentKb,
                bypassDedupe = true,
                forceReplyKeyboard = true
            )
            if (res.isSuccess) {
                val voiceDelivery = deliverSingleVoiceReply(
                    token = token,
                    chatId = effectiveIncoming.chatId,
                    voiceScript = welcome,
                    settings = settings,
                    caption = "🎙 خوش‌آمدگویی ${settings.shopName}",
                    voiceEnabled = voiceEnabled,
                    contextLabelFa = "ویس خوش‌آمدگویی"
                )
                crmStore.appendOutgoing(
                    chatId = effectiveIncoming.chatId,
                    customerName = effectiveIncoming.senderName,
                    customerUsername = effectiveIncoming.senderUsername,
                    text = welcome,
                    replySource = "AUTO_RULE",
                    voiceFilePath = voiceDelivery.sentFilePath
                )
                return AutoRespondOutcome(
                    updatedMessage = effectiveIncoming.copy(
                        matchedRuleTitle = "منوی خوش‌آمدگویی /start",
                        autoReplied = true,
                        replySource = "AUTO_RULE"
                    ),
                    repliedByRule = true,
                    textSent = true,
                    voiceErrorNote = voiceDelivery.errorNote,
                    pendingVoiceScript = voiceDelivery.retryScript
                )
            }
        }

        // 2. Try static AutoReplyRule first (when custom rules switch is enabled)
        if (settings.customRulesEnabled && matchedRule != null) {
            val payUrl = if (settings.autoSendPaymentInfoEnabled) {
                PaymentUrlNormalizer.normalize(matchedRule.paymentLink)
            } else null
            val baseRuleMarkup = if (settings.inlineButtonsEnabled) {
                BaleInlineKeyboards.singleUrlButton(
                    buttonText = if (payUrl != null) "💳 لینک پرداخت" else null,
                    buttonUrl = payUrl
                )
            } else null
            // Stage 4: Never attach "دریافت پاسخ صوتی" under auto-voiced replies; always attach voice toggle button.
            val ruleReplyMarkup = BaleInlineKeyboards.attachVoiceToggleMarkup(baseRuleMarkup, voiceEnabled)
            val sendRes = if (!matchedRule.photoUrl.isNullOrBlank()) {
                baleService.sendPhotoByUrl(
                    token = token,
                    chatId = effectiveIncoming.chatId,
                    photoUrl = matchedRule.photoUrl,
                    caption = matchedRule.replyText,
                    replyMarkup = ruleReplyMarkup
                )
            } else {
                baleService.sendMessage(
                    token = token,
                    chatId = effectiveIncoming.chatId,
                    text = matchedRule.replyText,
                    replyMarkup = ruleReplyMarkup
                )
            }
            if (sendRes.isSuccess) {
                val ruleVoiceKey = rememberVoiceScript(effectiveIncoming.chatId, matchedRule.replyText)
                val voiceDelivery = deliverSingleVoiceReply(
                    token = token,
                    chatId = effectiveIncoming.chatId,
                    voiceScript = matchedRule.replyText,
                    settings = settings,
                    caption = "🎙 پاسخ صوتی ${settings.shopName}",
                    voiceEnabled = voiceEnabled,
                    replyKey = ruleVoiceKey,
                    contextLabelFa = "ویس قانون خودکار"
                )
                shopRepositoryProvider().incrementAutoReplyCount(matchedRule.id)
                crmStore.appendOutgoing(
                    chatId = effectiveIncoming.chatId,
                    customerName = effectiveIncoming.senderName,
                    customerUsername = effectiveIncoming.senderUsername,
                    text = matchedRule.replyText,
                    replySource = "AUTO_RULE",
                    photoUrl = matchedRule.photoUrl,
                    voiceFilePath = voiceDelivery.sentFilePath
                )
                return AutoRespondOutcome(
                    updatedMessage = effectiveIncoming.copy(
                        matchedRuleTitle = matchedRule.title,
                        autoReplied = true,
                        replySource = "AUTO_RULE"
                    ),
                    repliedByRule = true,
                    textSent = true,
                    voiceErrorNote = voiceDelivery.errorNote,
                    pendingVoiceScript = voiceDelivery.retryScript
                )
            }
            return AutoRespondOutcome(
                updatedMessage = effectiveIncoming.copy(matchedRuleTitle = matchedRule.title),
                textSent = false,
                errorNote = SecretMasker.safeMessage(sendRes.exceptionOrNull())
            )
        }

        // 2.5. Direct payment gateway intent routing from CrmIntelligence (works for BOTH text & transcribed voice!)
        if (settings.autoSendPaymentInfoEnabled && effectiveIncoming.text.isNotBlank()) {
            val requestedGw = CrmIntelligence.detectRequestedGateway(effectiveIncoming.text)
            if (requestedGw != null) {
                val gwStatus = PaymentGatewayCatalog.resolveSingle(requestedGw, settings, paymentLinks)
                if (gwStatus.shownInBot) {
                    val resolution = PaymentGatewayRouter.resolve(
                        gatewayCode = gwStatus.callbackCode,
                        trackingCode = "",
                        settings = settings,
                        product = null,
                        paymentLinks = paymentLinks
                    )
                    val latestOrderCode = runCatching {
                        customerOrderStore?.getLatestOrderForChat(effectiveIncoming.chatId)?.orderCode
                    }.getOrNull().orEmpty().ifBlank { "order" }
                    val baseDirectMarkup = if (settings.inlineButtonsEnabled) {
                        val urlBtn = resolution.targetUrl?.let { url ->
                            BaleInlineKeyboards.singleUrlButton(
                                buttonText = gwStatus.buttonLabelFa,
                                buttonUrl = url
                            )
                        }
                        BaleInlineKeyboards.appendReceiptActionButtons(urlBtn, latestOrderCode)
                    } else null
                    val directMarkup = BaleInlineKeyboards.attachVoiceToggleMarkup(
                        baseDirectMarkup,
                        voiceEnabled,
                        kbConfig
                    )
                    val sendRes = baleService.sendMessage(
                        token = token,
                        chatId = effectiveIncoming.chatId,
                        text = resolution.customerMessageFa,
                        replyMarkup = directMarkup
                    )
                    if (sendRes.isSuccess) {
                        val voiceDelivery = deliverSingleVoiceReply(
                            token = token,
                            chatId = effectiveIncoming.chatId,
                            voiceScript = buildGatewayVoiceSummary(requestedGw, settings.shopName),
                            settings = settings,
                            caption = "🎙 راهنمای پرداخت ${settings.shopName}",
                            voiceEnabled = voiceEnabled,
                            contextLabelFa = "ویس راهنمای پرداخت"
                        )
                        crmStore.appendOutgoing(
                            chatId = effectiveIncoming.chatId,
                            customerName = effectiveIncoming.senderName,
                            customerUsername = effectiveIncoming.senderUsername,
                            text = SecretMasker.sanitizeText(resolution.customerMessageFa),
                            replySource = "AUTO_RULE",
                            voiceFilePath = voiceDelivery.sentFilePath
                        )
                        runCatching {
                            financeCrmFollowUpStore?.updateFunnelStage(
                                effectiveIncoming.chatId,
                                CrmCustomerMetaEntity.STAGE_AWAITING_PAYMENT,
                                hotnessScore = 90
                            )
                            financeCrmFollowUpStore?.recordFinancialEvent(
                                chatId = effectiveIncoming.chatId,
                                customerCode = customerRecord?.customerCode.orEmpty(),
                                customerName = customerRecord?.fullName?.ifBlank { effectiveIncoming.senderName } ?: effectiveIncoming.senderName,
                                gatewayType = requestedGw.faLabel,
                                eventType = FinancialEventEntity.EVENT_LINK_OR_CARD_SENT,
                                financeStatus = FinancialEventEntity.STATUS_AWAITING_PAYMENT,
                                note = "ارسال مستقیم درگاه ${requestedGw.faLabel} بر اساس درخواست مشتری"
                            )
                            followUpEngine?.scheduleAfterBotReply(
                                chatId = effectiveIncoming.chatId,
                                customerCode = customerRecord?.customerCode.orEmpty(),
                                customerName = customerRecord?.fullName?.ifBlank { effectiveIncoming.senderName } ?: effectiveIncoming.senderName,
                                productContext = "",
                                settings = settings
                            )
                        }
                        return AutoRespondOutcome(
                            updatedMessage = effectiveIncoming.copy(
                                matchedRuleTitle = "ارسال مستقیم درگاه (${requestedGw.faLabel})",
                                autoReplied = true,
                                replySource = "AUTO_RULE"
                            ),
                            repliedByRule = true,
                            textSent = true,
                            voiceErrorNote = voiceDelivery.errorNote,
                            pendingVoiceScript = voiceDelivery.retryScript
                        )
                    }
                    return AutoRespondOutcome(
                        updatedMessage = effectiveIncoming,
                        textSent = false,
                        errorNote = SecretMasker.safeMessage(sendRes.exceptionOrNull())
                    )
                }
            }
        }

        // 3. Structured AI Salesperson Responder (Full History + Profile + Order State + Catalog + Gateways + Knowledge + 1 JSON Repair Retry + Non-Repeating Safe Fallback)
        if (!settings.aiAutoAssistEnabled) {
            return AutoRespondOutcome(effectiveIncoming)
        }
        if (effectiveIncoming.text.isBlank() && effectiveIncoming.voiceFileId.isNullOrBlank() && effectiveIncoming.photoFileId.isNullOrBlank()) {
            return AutoRespondOutcome(effectiveIncoming)
        }

        // Isolated FULL conversation history strictly for THIS chatId only (up to 30 messages, NEVER leaking another customer)
        val customerThread = crmStore.threads.value.firstOrNull { it.chatId == effectiveIncoming.chatId }
        val fullCustomerHistory = customerThread
            ?.messages
            ?.takeLast(30)
            ?.joinToString("\n") { m ->
                "${if (m.fromSeller) "فروشگاه" else "مشتری"}: ${SecretMasker.sanitizeText(m.text).take(320)}"
            }
            .orEmpty()

        val deterministicAnalysis = CustomerIntentAnalyzer.analyze(effectiveIncoming.text)
        val customerIncomingOnly = customerThread?.messages?.filter { !it.fromSeller }.orEmpty() + effectiveIncoming
        val crmProfile = CrmIntelligence.extractProfile(
            incomingMessages = customerIncomingOnly,
            existingAiNotes = customerThread?.aiNotes.orEmpty(),
            catalogTitles = products.map { it.title }
        )
        // Persist deterministic facts extracted from the customer's latest message before calling AI
        val currentOrderState = chatOrderStateStore.mergeAndSave(
            chatId = effectiveIncoming.chatId,
            senderName = effectiveIncoming.senderName,
            analysis = deterministicAnalysis,
            crmProfile = crmProfile,
            detectedGateway = CrmIntelligence.detectRequestedGateway(effectiveIncoming.text)
        )
        val customerProfileSummary = ChatOrderStateStore.buildCustomerProfilePrompt(
            state = currentOrderState,
            thread = customerThread,
            crmProfile = crmProfile
        )
        val orderStateSummary = ChatOrderStateStore.buildOrderStatePrompt(currentOrderState)
        val activeGatewaysSummary = buildActiveGatewaysSummary(settings, paymentLinks)

        // Stage 6: Always extract & persist implicit/explicit customer needs (with source & timestamp) from text or transcribed voice
        val existingNeedProfile = customerNeedProfileStore.get(effectiveIncoming.chatId)
        val updatedNeedProfile = NeedsDiscoveryEngine.extractFromMessage(
            rawText = effectiveIncoming.text,
            existing = existingNeedProfile,
            catalogProducts = products,
            nowMs = System.currentTimeMillis(),
            source = CustomerNeedProfileEntity.SOURCE_CUSTOMER_TEXT
        )
        if (updatedNeedProfile != existingNeedProfile) {
            customerNeedProfileStore.save(updatedNeedProfile)
        }
        val customerNeedProfileSummary = CustomerNeedProfileStore.formatForPrompt(updatedNeedProfile)

        // Stage 6 Needs Discovery State Machine
        val needsSettings = settings.needsDiscoverySettings()
        val needsDecision = NeedsDiscoveryEngine.decideNextStep(
            profile = updatedNeedProfile,
            settings = needsSettings,
            customerMessage = effectiveIncoming.text,
            analysis = deterministicAnalysis,
            catalogProducts = products,
            triggeredByDiscoveryButton = false
        )

        when (needsDecision) {
            is NeedsDiscoveryDecision.ShowBestsellers -> {
                val (ok, voiceErr, retryScript) = sendTailoredRecommendationsMessage(
                    token = token,
                    chatId = effectiveIncoming.chatId,
                    senderName = effectiveIncoming.senderName,
                    senderUsername = effectiveIncoming.senderUsername,
                    profile = updatedNeedProfile,
                    primary = needsDecision.bestsellers,
                    complement = needsDecision.complement,
                    isBestsellersMode = true,
                    settings = settings,
                    voiceEnabled = voiceEnabled
                )
                return AutoRespondOutcome(
                    updatedMessage = effectiveIncoming.copy(
                        matchedRuleTitle = "نمایش فوری پرفروش‌ها (نیازسنجی)",
                        autoReplied = ok,
                        replySource = if (ok) "AI_AUTO" else ""
                    ),
                    repliedByAi = ok,
                    textSent = ok,
                    extractedInsight = "مشتری عجله دارد / فقط مشاهده — ارسال پرفروش‌ها",
                    errorNote = if (!ok) voiceErr else null,
                    voiceErrorNote = if (ok) voiceErr else null,
                    pendingVoiceScript = retryScript
                )
            }
            is NeedsDiscoveryDecision.AskSingleQuestion -> {
                val savedProfile = updatedNeedProfile.copy(
                    questionsAskedCount = updatedNeedProfile.questionsAskedCount + 1,
                    lastAskedStep = needsDecision.step.code,
                    updatedAtEpochMs = System.currentTimeMillis()
                )
                customerNeedProfileStore.save(savedProfile)
                val questionText = buildString {
                    if (needsDecision.acknowledgmentPrefixFa.isNotBlank()) {
                        appendLine(needsDecision.acknowledgmentPrefixFa)
                        appendLine()
                    }
                    append(needsDecision.questionTextFa)
                }.trim()
                val baseMarkup = if (settings.inlineButtonsEnabled) {
                    BaleInlineKeyboards.needsQuestionKeyboard(needsDecision.step, needsDecision.quickOptions)
                } else null
                val finalMarkup = BaleInlineKeyboards.attachVoiceToggleMarkup(baseMarkup, voiceEnabled)
                val sendQ = baleService.sendMessage(
                    token = token,
                    chatId = effectiveIncoming.chatId,
                    text = questionText,
                    replyMarkup = finalMarkup,
                    bypassDedupe = true
                )
                return if (sendQ.isSuccess) {
                    val voiceDelivery = deliverSingleVoiceReply(
                        token = token,
                        chatId = effectiveIncoming.chatId,
                        voiceScript = questionText,
                        settings = settings,
                        caption = "🎙 مشاوره نیازسنجی ${settings.shopName}",
                        voiceEnabled = voiceEnabled,
                        contextLabelFa = "ویس سؤال نیازسنجی"
                    )
                    crmStore.appendOutgoing(
                        chatId = effectiveIncoming.chatId,
                        customerName = effectiveIncoming.senderName,
                        customerUsername = effectiveIncoming.senderUsername,
                        text = questionText,
                        replySource = "AI_AUTO",
                        voiceFilePath = voiceDelivery.sentFilePath
                    )
                    AutoRespondOutcome(
                        updatedMessage = effectiveIncoming.copy(
                            matchedRuleTitle = "نیازسنجی (${needsDecision.step.titleFa})",
                            autoReplied = true,
                            replySource = "AI_AUTO"
                        ),
                        repliedByAi = true,
                        textSent = true,
                        extractedInsight = "نیازسنجی گام ${needsDecision.step.titleFa}",
                        voiceErrorNote = voiceDelivery.errorNote,
                        pendingVoiceScript = voiceDelivery.retryScript
                    )
                } else {
                    AutoRespondOutcome(
                        updatedMessage = effectiveIncoming,
                        textSent = false,
                        errorNote = SecretMasker.safeMessage(sendQ.exceptionOrNull())
                    )
                }
            }
            is NeedsDiscoveryDecision.RecommendProducts -> {
                val (ok, voiceErr, retryScript) = sendTailoredRecommendationsMessage(
                    token = token,
                    chatId = effectiveIncoming.chatId,
                    senderName = effectiveIncoming.senderName,
                    senderUsername = effectiveIncoming.senderUsername,
                    profile = updatedNeedProfile,
                    primary = needsDecision.primaryProducts,
                    complement = needsDecision.complement,
                    isBestsellersMode = false,
                    settings = settings,
                    voiceEnabled = voiceEnabled
                )
                return AutoRespondOutcome(
                    updatedMessage = effectiveIncoming.copy(
                        matchedRuleTitle = "پیشنهاد هوشمند نیازسنجی",
                        autoReplied = ok,
                        replySource = if (ok) "AI_AUTO" else ""
                    ),
                    repliedByAi = ok,
                    textSent = ok,
                    extractedInsight = "پیشنهاد ${needsDecision.primaryProducts.size} محصول منطبق با نیاز مشتری",
                    errorNote = if (!ok) voiceErr else null,
                    voiceErrorNote = if (ok) voiceErr else null,
                    pendingVoiceScript = retryScript
                )
            }
            else -> {
                // Disabled, DelegateToSalesAi, or AnswerInquiryThenAsk -> continue to Stage 5 AI salesperson responder
            }
        }
        val followUpNeedQuestion = needsDecision as? NeedsDiscoveryDecision.AnswerInquiryThenAsk

        // If we already transcribed the voice into Persian text, avoid double-transcribing on external APIs;
        // still pass raw audioBytes when transcription was unavailable so Gemini multimodal can listen directly.
        val audioBytesForResponder = if (!incoming.voiceFileId.isNullOrBlank() && isVoicePlaceholderText(effectiveIncoming.text)) {
            audioBytes
        } else {
            null
        }

        val folderedKnowledgeEntries = runCatching {
            knowledgeBaseStore?.getEnabledEntriesOnce().orEmpty()
        }.getOrDefault(emptyList())

        return try {
            val smartResult = smartResponder.generateSmartReply(
                shopName = settings.shopName,
                customerMessage = effectiveIncoming.text,
                products = products,
                trainingItems = trainingItems,
                singleCustomerHistory = fullCustomerHistory,
                primaryModelName = settings.aiPrimaryModel,
                customApiKey = settings.geminiApiKey,
                aiConfig = com.example.ai.AiRequestConfig.fromSettings(settings),
                incomingAudioBytes = audioBytesForResponder,
                incomingAudioMimeType = "audio/ogg",
                customerProfileSummary = customerProfileSummary,
                orderStateSummary = orderStateSummary,
                activeGatewaysSummary = activeGatewaysSummary,
                customerNeedProfileSummary = customerNeedProfileSummary,
                folderedKnowledgeEntries = folderedKnowledgeEntries
            ).getOrElse { err ->
                return dispatchNonRepeatingSafeFallback(
                    token = token,
                    incoming = effectiveIncoming,
                    settings = settings,
                    rules = rules,
                    products = products,
                    paymentLinks = paymentLinks,
                    analysis = deterministicAnalysis,
                    voiceEnabled = voiceEnabled,
                    aiError = err,
                    followUpNeedQuestion = followUpNeedQuestion,
                    currentNeedProfile = updatedNeedProfile
                )
            }

            val payload = smartResult.payload
            val matchedProduct = payload.matchedProductId?.let { id ->
                products.firstOrNull { it.id == id }
            } ?: payload.suggestedProductIds.firstNotNullOfOrNull { id ->
                products.firstOrNull { it.id == id }
            }
            val rawProductPhoto = matchedProduct?.imageUrl?.trim().orEmpty()
            val productPhotoUrl = rawProductPhoto.takeIf { it.isNotBlank() }
            val aiDetectedGateway = if (settings.autoSendPaymentInfoEnabled) {
                CrmIntelligence.detectRequestedGateway(effectiveIncoming.text)
                    ?: payload.requestedGatewayCode?.let { PaymentGatewayRouter.gatewayFromCallbackCode(it) }
                    ?: CrmIntelligence.detectRequestedGateway(payload.extractedInsight)
            } else null

            // Persist AI-extracted order state & profile updates into Room so next turn NEVER re-asks!
            chatOrderStateStore.mergeAndSave(
                chatId = effectiveIncoming.chatId,
                senderName = effectiveIncoming.senderName,
                orderUpdate = payload.orderStateUpdate,
                profileUpdate = payload.profileUpdate,
                analysis = smartResult.analysis,
                crmProfile = crmProfile,
                matchedProduct = matchedProduct,
                detectedGateway = aiDetectedGateway,
                lastIntent = payload.intent
            )

            val directGatewayStatus = aiDetectedGateway?.let { gw ->
                PaymentGatewayCatalog.resolveSingle(gw, settings, paymentLinks).takeIf { it.shownInBot }
            }
            val directGatewayResolution = directGatewayStatus?.let { st ->
                PaymentGatewayRouter.resolve(
                    gatewayCode = st.callbackCode,
                    trackingCode = matchedProduct?.id?.take(18).orEmpty(),
                    settings = settings,
                    product = matchedProduct,
                    paymentLinks = paymentLinks
                )
            }

            val baseReplyText = if (directGatewayResolution != null) {
                buildString {
                    append(payload.replyText.trim())
                    append("\n\n")
                    append(directGatewayResolution.customerMessageFa)
                }
            } else {
                payload.replyText
            }
            val finalReplyText = if (followUpNeedQuestion != null && directGatewayResolution == null) {
                buildString {
                    append(baseReplyText.trim())
                    append("\n\n💬 ")
                    append(followUpNeedQuestion.questionTextFa)
                }
            } else {
                baseReplyText
            }

            val baseVoiceScript = payload.voiceScript?.ifBlank { payload.replyText } ?: payload.replyText
            val voiceScript = if (followUpNeedQuestion != null && directGatewayResolution == null) {
                "${baseVoiceScript.trim()} ${followUpNeedQuestion.questionTextFa}"
            } else {
                baseVoiceScript
            }
            val voiceReplyKey = rememberVoiceScript(effectiveIncoming.chatId, voiceScript)
            val baseReplyMarkup = if (settings.inlineButtonsEnabled) {
                val aiOrderCode = runCatching {
                    customerOrderStore?.getLatestOrderForChat(effectiveIncoming.chatId)?.orderCode
                }.getOrNull().orEmpty().ifBlank { "order" }
                when {
                    directGatewayResolution != null -> {
                        val urlBtn = if (directGatewayResolution.targetUrl != null && directGatewayStatus != null) {
                            BaleInlineKeyboards.singleUrlButton(
                                buttonText = directGatewayStatus.buttonLabelFa,
                                buttonUrl = directGatewayResolution.targetUrl
                            )
                        } else null
                        BaleInlineKeyboards.appendReceiptActionButtons(urlBtn, aiOrderCode)
                    }
                    followUpNeedQuestion != null ->
                        BaleInlineKeyboards.needsQuestionKeyboard(
                            step = followUpNeedQuestion.step,
                            quickOptions = followUpNeedQuestion.quickOptions
                        )
                    matchedProduct != null -> BaleInlineKeyboards.productActionKeyboard(matchedProduct)
                    (payload.suggestPayment || aiDetectedGateway != null) && settings.autoSendPaymentInfoEnabled ->
                        BaleInlineKeyboards.multiGatewayPaymentKeyboard(
                            settings = settings,
                            trackingCode = effectiveIncoming.chatId.take(12),
                            paymentLinks = paymentLinks
                        )
                    else -> buildVerifiedAiButtonsMarkup(
                        buttons = payload.buttons,
                        suggestedProductIds = payload.suggestedProductIds,
                        products = products,
                        settings = settings,
                        paymentLinks = paymentLinks,
                        trackingCode = effectiveIncoming.chatId.take(12)
                    )
                }
            } else null

            // Stage 4:
            // - Remove "دریافت پاسخ صوتی" under auto-voiced replies.
            // - Always attach the persistent voice toggle button ("🔇 لغو پیام صوتی" / "🔊 فعال‌سازی پیام صوتی")
            //   either as bottom ReplyKeyboard or last row of the inline keyboard.
            val replyMarkup = BaleInlineKeyboards.attachVoiceToggleMarkup(baseReplyMarkup, voiceEnabled)

            val sendRes = when {
                settings.smartCatalogPhotoReplyEnabled && payload.sendProductPhoto &&
                    appContext != null &&
                    (rawProductPhoto.startsWith("file://", ignoreCase = true) || rawProductPhoto.startsWith("content://", ignoreCase = true)) -> {
                    baleService.sendPhotoByUri(
                        context = appContext,
                        token = token,
                        chatId = effectiveIncoming.chatId,
                        photoUri = Uri.parse(rawProductPhoto),
                        caption = finalReplyText,
                        replyMarkup = replyMarkup
                    )
                }
                settings.smartCatalogPhotoReplyEnabled && payload.sendProductPhoto &&
                    (rawProductPhoto.startsWith("https://", ignoreCase = true) || rawProductPhoto.startsWith("http://", ignoreCase = true)) -> {
                    baleService.sendPhotoByUrl(
                        token = token,
                        chatId = effectiveIncoming.chatId,
                        photoUrl = rawProductPhoto,
                        caption = finalReplyText,
                        replyMarkup = replyMarkup
                    )
                }
                else -> {
                    baleService.sendMessage(
                        token = token,
                        chatId = effectiveIncoming.chatId,
                        text = finalReplyText,
                        replyMarkup = replyMarkup
                    )
                }
            }

            if (sendRes.isSuccess) {
                if (followUpNeedQuestion != null && directGatewayResolution == null) {
                    customerNeedProfileStore.save(
                        updatedNeedProfile.copy(
                            questionsAskedCount = updatedNeedProfile.questionsAskedCount + 1,
                            lastAskedStep = followUpNeedQuestion.step.code,
                            updatedAtEpochMs = System.currentTimeMillis()
                        )
                    )
                }
                // Stage 4: Default is text + EXACTLY ONE voice unless THIS chatId explicitly disabled voice.
                val voiceDelivery = deliverSingleVoiceReply(
                    token = token,
                    chatId = effectiveIncoming.chatId,
                    voiceScript = voiceScript,
                    settings = settings,
                    caption = "🎙 مشاوره صوتی ${settings.shopName}",
                    voiceEnabled = voiceEnabled,
                    replyKey = voiceReplyKey,
                    contextLabelFa = "ویس خودکار"
                )
                crmStore.appendOutgoing(
                    chatId = effectiveIncoming.chatId,
                    customerName = effectiveIncoming.senderName,
                    customerUsername = effectiveIncoming.senderUsername,
                    text = SecretMasker.sanitizeText(finalReplyText),
                    replySource = "AI_AUTO",
                    photoUrl = if (payload.sendProductPhoto) productPhotoUrl else null,
                    voiceFilePath = voiceDelivery.sentFilePath
                )
                crmStore.appendAiNote(effectiveIncoming.chatId, payload.extractedInsight)
                runCatching {
                    val mentionedTitle = matchedProduct?.title.orEmpty()
                    if (mentionedTitle.isNotBlank()) {
                        financeCrmFollowUpStore?.recordViewedProduct(effectiveIncoming.chatId, mentionedTitle)
                    }
                    if (directGatewayResolution != null) {
                        financeCrmFollowUpStore?.updateFunnelStage(
                            effectiveIncoming.chatId,
                            CrmCustomerMetaEntity.STAGE_AWAITING_PAYMENT,
                            hotnessScore = 88
                        )
                        financeCrmFollowUpStore?.recordFinancialEvent(
                            chatId = effectiveIncoming.chatId,
                            customerCode = customerRecord?.customerCode.orEmpty(),
                            customerName = customerRecord?.fullName?.ifBlank { effectiveIncoming.senderName } ?: effectiveIncoming.senderName,
                            productTitle = mentionedTitle,
                            amountToman = matchedProduct?.priceToman ?: 0L,
                            gatewayType = directGatewayResolution.gateway.faLabel,
                            eventType = FinancialEventEntity.EVENT_LINK_OR_CARD_SENT,
                            financeStatus = FinancialEventEntity.STATUS_AWAITING_PAYMENT,
                            note = "ارسال درگاه در پاسخ هوشمند"
                        )
                    } else if (payload.suggestPayment) {
                        financeCrmFollowUpStore?.updateFunnelStage(
                            effectiveIncoming.chatId,
                            CrmCustomerMetaEntity.STAGE_AWAITING_PAYMENT,
                            hotnessScore = 82
                        )
                        financeCrmFollowUpStore?.recordFinancialEvent(
                            chatId = effectiveIncoming.chatId,
                            customerCode = customerRecord?.customerCode.orEmpty(),
                            customerName = customerRecord?.fullName?.ifBlank { effectiveIncoming.senderName } ?: effectiveIncoming.senderName,
                            productTitle = mentionedTitle,
                            amountToman = matchedProduct?.priceToman ?: 0L,
                            eventType = FinancialEventEntity.EVENT_PAYMENT_REQUESTED,
                            financeStatus = FinancialEventEntity.STATUS_AWAITING_PAYMENT,
                            note = "درخواست پرداخت مشتری در گفتگو"
                        )
                    }
                    followUpEngine?.scheduleAfterBotReply(
                        chatId = effectiveIncoming.chatId,
                        customerCode = customerRecord?.customerCode.orEmpty(),
                        customerName = customerRecord?.fullName?.ifBlank { effectiveIncoming.senderName } ?: effectiveIncoming.senderName,
                        productContext = mentionedTitle,
                        settings = settings
                    )
                }
                AutoRespondOutcome(
                    updatedMessage = effectiveIncoming.copy(
                        matchedRuleTitle = "مشاور هوشمند AI (${smartResult.analysis.primaryIntent.faLabel})",
                        autoReplied = true,
                        replySource = "AI_AUTO"
                    ),
                    repliedByAi = true,
                    textSent = true,
                    extractedInsight = payload.extractedInsight,
                    errorNote = null,
                    voiceErrorNote = voiceDelivery.errorNote,
                    pendingVoiceScript = voiceDelivery.retryScript
                )
            } else {
                AutoRespondOutcome(
                    updatedMessage = effectiveIncoming,
                    textSent = false,
                    errorNote = SecretMasker.safeMessage(sendRes.exceptionOrNull())
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val safeErr = SecretMasker.safeMessage(e)
            if (BuildConfig.DEBUG) Log.w(TAG, "Auto AI reply failed: $safeErr")
            dispatchNonRepeatingSafeFallback(
                token = token,
                incoming = effectiveIncoming,
                settings = settings,
                rules = rules,
                products = products,
                paymentLinks = paymentLinks,
                analysis = deterministicAnalysis,
                voiceEnabled = voiceEnabled,
                aiError = e,
                followUpNeedQuestion = followUpNeedQuestion,
                currentNeedProfile = updatedNeedProfile
            )
        }
    }

    private fun buildActiveGatewaysSummary(
        settings: BotSettings,
        paymentLinks: List<PaymentLink>
    ): String = paymentOrderDispatcher.buildActiveGatewaysSummary(settings, paymentLinks)

    private fun buildVerifiedAiButtonsMarkup(
        buttons: List<SuggestedActionButton>,
        suggestedProductIds: List<String>,
        products: List<LeatherProduct>,
        settings: BotSettings,
        paymentLinks: List<PaymentLink>,
        trackingCode: String
    ): org.json.JSONObject? {
        val rows = mutableListOf<List<BaleInlineButton>>()
        val prodById = products.associateBy { it.id }

        for (btn in buttons.take(3)) {
            when (btn.actionType) {
                "VIEW_PRODUCT" -> {
                    val prod = btn.targetId?.let { prodById[it] } ?: continue
                    rows.add(
                        listOf(
                            BaleInlineButton(
                                text = btn.label.ifBlank { "👜 ${prod.title.take(26)}" },
                                callbackData = BaleInlineKeyboards.buildValidCallbackData("prd", prod.id.take(18))
                            )
                        )
                    )
                }
                "ORDER_PRODUCT" -> {
                    val prod = btn.targetId?.let { prodById[it] } ?: continue
                    rows.add(
                        listOf(
                            BaleInlineButton(
                                text = btn.label.ifBlank { "🛒 ثبت سفارش ${prod.title.take(20)}" },
                                callbackData = BaleInlineKeyboards.buildValidCallbackData("ord", prod.id.take(18))
                            )
                        )
                    )
                }
                "SIZE_GUIDE" -> {
                    val cb = btn.targetId?.let { prodById[it] }?.let {
                        BaleInlineKeyboards.buildValidCallbackData("psz", it.id.take(18))
                    } ?: BaleInlineKeyboards.buildValidCallbackData("menu", "size")
                    rows.add(listOf(BaleInlineButton(text = btn.label.ifBlank { "📏 راهنمای سایز" }, callbackData = cb)))
                }
                "PAYMENT_MENU" -> {
                    if (settings.autoSendPaymentInfoEnabled) {
                        rows.add(
                            listOf(
                                BaleInlineButton(
                                    text = btn.label.ifBlank { "💳 روش‌های پرداخت" },
                                    callbackData = BaleInlineKeyboards.buildValidCallbackData("menu", "pay")
                                )
                            )
                        )
                    }
                }
                "GATEWAY" -> {
                    val gwCode = btn.targetId ?: continue
                    val gw = PaymentGatewayRouter.gatewayFromCallbackCode(gwCode)
                    val st = PaymentGatewayCatalog.resolveSingle(gw, settings, paymentLinks)
                    if (st.shownInBot) {
                        if (st.isCallbackButton) {
                            rows.add(
                                listOf(
                                    BaleInlineButton(
                                        text = btn.label.ifBlank { st.buttonLabelFa },
                                        callbackData = BaleInlineKeyboards.buildValidCallbackData("pay", st.callbackCode, trackingCode)
                                    )
                                )
                            )
                        } else if (!st.effectiveUrl.isNullOrBlank()) {
                            rows.add(listOf(BaleInlineButton(text = btn.label.ifBlank { st.buttonLabelFa }, url = st.effectiveUrl)))
                        }
                    }
                }
                "CATALOG" -> {
                    rows.add(
                        listOf(
                            BaleInlineButton(
                                text = btn.label.ifBlank { "👜 کاتالوگ محصولات" },
                                callbackData = BaleInlineKeyboards.buildValidCallbackData("cat", "0")
                            )
                        )
                    )
                }
            }
        }

        if (rows.isEmpty() && suggestedProductIds.isNotEmpty()) {
            suggestedProductIds.take(2).mapNotNull { prodById[it] }.forEach { prod ->
                rows.add(
                    listOf(
                        BaleInlineButton(
                            text = "👜 ${prod.title.take(24)} • ${formatToman(prod.priceToman)}",
                            callbackData = BaleInlineKeyboards.buildValidCallbackData("prd", prod.id.take(18))
                        )
                    )
                )
            }
        }

        return BaleInlineKeyboards.toReplyMarkupJson(rows)
    }

    /**
     * Stage 5: When AI fails (network/quota/invalid JSON after 1 repair retry), sends a safe,
     * grounded, non-repeating fallback from active rules/catalog/intent templates so the customer
     * never gets stuck and never sees the same fallback reply repeated back-to-back.
     */
    private suspend fun dispatchNonRepeatingSafeFallback(
        token: String,
        incoming: IncomingBaleMessage,
        settings: BotSettings,
        rules: List<AutoReplyRule>,
        products: List<LeatherProduct>,
        paymentLinks: List<PaymentLink>,
        analysis: com.example.ai.CustomerIntentAnalysis,
        voiceEnabled: Boolean,
        aiError: Throwable,
        followUpNeedQuestion: NeedsDiscoveryDecision.AnswerInquiryThenAsk? = null,
        currentNeedProfile: CustomerNeedProfileEntity? = null
    ): AutoRespondOutcome {
        val safeErr = SecretMasker.safeMessage(aiError, "خطا در پاسخ هوش مصنوعی")
        val lastFallbackKey = chatOrderStateStore.getLastFallbackKey(incoming.chatId)
        val fallback = SafeRuleFallbackResponder.pickSafeFallback(
            customerMessage = incoming.text,
            analysis = analysis,
            rules = rules,
            products = products,
            shopName = settings.shopName,
            lastFallbackKey = lastFallbackKey
        )

        val finalFallbackText = if (followUpNeedQuestion != null) {
            "${fallback.replyText.trim()}\n\n💬 ${followUpNeedQuestion.questionTextFa}"
        } else {
            fallback.replyText
        }
        val finalVoiceScript = if (followUpNeedQuestion != null) {
            "${fallback.voiceScript.trim()} ${followUpNeedQuestion.questionTextFa}"
        } else {
            fallback.voiceScript
        }

        val baseMarkup = if (settings.inlineButtonsEnabled) {
            when {
                followUpNeedQuestion != null ->
                    BaleInlineKeyboards.needsQuestionKeyboard(
                        step = followUpNeedQuestion.step,
                        quickOptions = followUpNeedQuestion.quickOptions
                    )
                fallback.matchedProduct != null -> BaleInlineKeyboards.productActionKeyboard(fallback.matchedProduct)
                fallback.suggestPayment && settings.autoSendPaymentInfoEnabled ->
                    BaleInlineKeyboards.multiGatewayPaymentKeyboard(
                        settings = settings,
                        trackingCode = incoming.chatId.take(12),
                        paymentLinks = paymentLinks
                    )
                fallback.suggestCatalog -> BaleInlineKeyboards.toReplyMarkupJson(
                    listOf(
                        listOf(
                            BaleInlineButton("👜 کاتالوگ محصولات", callbackData = BaleInlineKeyboards.buildValidCallbackData("cat", "0")),
                            BaleInlineButton("💳 روش‌های پرداخت", callbackData = BaleInlineKeyboards.buildValidCallbackData("menu", "pay"))
                        )
                    )
                )
                else -> null
            }
        } else null

        val finalMarkup = BaleInlineKeyboards.attachVoiceToggleMarkup(baseMarkup, voiceEnabled)
        val sendRes = baleService.sendMessage(
            token = token,
            chatId = incoming.chatId,
            text = finalFallbackText,
            replyMarkup = finalMarkup,
            bypassDedupe = true
        )
        return if (sendRes.isSuccess) {
            chatOrderStateStore.recordFallbackKey(incoming.chatId, fallback.fallbackKey)
            if (followUpNeedQuestion != null && currentNeedProfile != null) {
                customerNeedProfileStore.save(
                    currentNeedProfile.copy(
                        questionsAskedCount = currentNeedProfile.questionsAskedCount + 1,
                        lastAskedStep = followUpNeedQuestion.step.code,
                        updatedAtEpochMs = System.currentTimeMillis()
                    )
                )
            }
            val voiceDelivery = deliverSingleVoiceReply(
                token = token,
                chatId = incoming.chatId,
                voiceScript = finalVoiceScript,
                settings = settings,
                caption = "🎙 پاسخ ${settings.shopName}",
                voiceEnabled = voiceEnabled,
                contextLabelFa = "ویس پاسخ امن"
            )
            crmStore.appendOutgoing(
                chatId = incoming.chatId,
                customerName = incoming.senderName,
                customerUsername = incoming.senderUsername,
                text = SecretMasker.sanitizeText(finalFallbackText),
                replySource = "AUTO_RULE",
                voiceFilePath = voiceDelivery.sentFilePath
            )
            AutoRespondOutcome(
                updatedMessage = incoming.copy(
                    matchedRuleTitle = fallback.matchedRuleTitle,
                    autoReplied = true,
                    replySource = "AUTO_RULE"
                ),
                repliedByRule = true,
                repliedByAi = false,
                textSent = true,
                errorNote = safeErr,
                voiceErrorNote = voiceDelivery.errorNote,
                pendingVoiceScript = voiceDelivery.retryScript
            )
        } else {
            AutoRespondOutcome(
                updatedMessage = incoming,
                textSent = false,
                errorNote = safeErr
            )
        }
    }

    /**
     * Retries ONLY the voice note when the text reply was already delivered to the customer.
     * Never re-sends the text message.
     */
    suspend fun retryPendingVoiceReply(
        chatId: String,
        senderName: String,
        senderUsername: String,
        voiceScript: String,
        settings: BotSettings
    ): Result<String> = voiceDispatcher.retryPendingVoiceReply(
        chatId = chatId,
        senderName = senderName,
        senderUsername = senderUsername,
        voiceScript = voiceScript,
        settings = settings
    )

    suspend fun dispatchPaymentToBale(
        link: PaymentLink,
        settings: BotSettings
    ): Result<Long> = paymentOrderDispatcher.dispatchPaymentToBale(
        link = link,
        settings = settings
    )

    suspend fun dispatchOrderTrackingUpdate(
        order: PaymentLink,
        newStatus: com.example.data.model.PaymentStatus,
        settings: BotSettings,
        postalTrackingCode: String = ""
    ): Result<Long> = paymentOrderDispatcher.dispatchOrderTrackingUpdate(
        order = order,
        newStatus = newStatus,
        settings = settings,
        postalTrackingCode = postalTrackingCode
    )

    /**
     * Stage 11: Handles all 9 persistent bottom ReplyKeyboard buttons deterministically
     * BEFORE any AI call. Inline buttons under messages remain intact.
     */
    private suspend fun handlePersistentKeyboardCommand(
        command: PersistentKeyboardCommand,
        incoming: IncomingBaleMessage,
        settings: BotSettings,
        products: List<LeatherProduct>,
        paymentLinks: List<PaymentLink>
    ): AutoRespondOutcome {
        val token = settings.botToken
        val chatId = incoming.chatId
        val kbConfig = settings.persistentKeyboardConfig()
        val voiceEnabled = chatVoicePreferenceStore.isVoiceEnabled(chatId)
        val nowMs = System.currentTimeMillis()

        fun outcome(ruleTitle: String, sentOk: Boolean, err: Throwable? = null): AutoRespondOutcome =
            if (sentOk) {
                AutoRespondOutcome(
                    updatedMessage = incoming.copy(
                        matchedRuleTitle = ruleTitle,
                        autoReplied = true,
                        replySource = "AUTO_RULE"
                    ),
                    repliedByRule = true,
                    textSent = true
                )
            } else {
                AutoRespondOutcome(
                    updatedMessage = incoming,
                    textSent = false,
                    errorNote = SecretMasker.safeMessage(err)
                )
            }

        return when (command) {
            is PersistentKeyboardCommand.VoiceToggle -> {
                val targetState = command.explicitTarget ?: !voiceEnabled
                val newState = chatVoicePreferenceStore.setVoiceEnabled(chatId, targetState)
                val confirmRes = sendVoiceToggleConfirmation(
                    token = token,
                    chatId = chatId,
                    senderName = incoming.senderName,
                    senderUsername = incoming.senderUsername,
                    newVoiceEnabled = newState,
                    settings = settings
                )
                outcome(
                    ruleTitle = if (newState) "فعال‌سازی پیام صوتی" else "لغو پیام صوتی",
                    sentOk = confirmRes.isSuccess,
                    err = confirmRes.exceptionOrNull()
                )
            }

            PersistentKeyboardCommand.Catalog -> {
                val replyText: String
                val markup: org.json.JSONObject?
                if (products.isEmpty()) {
                    replyText = "📋 در حال حاضر محصولی در کاتالوگ فروشگاه ${settings.shopName} ثبت نشده است."
                    markup = null
                } else {
                    replyText = "📋 کاتالوگ چرم طبیعی ${settings.shopName} (${products.size} مدل):\nروی هر محصول بزنید تا جزئیات، قیمت دقیق و دکمه ثبت سفارش را ببینید:"
                    markup = if (settings.inlineButtonsEnabled) {
                        BaleInlineKeyboards.catalogListKeyboard(products, page = 0)
                    } else null
                }
                val sent = baleService.sendMessage(
                    token = token,
                    chatId = chatId,
                    text = replyText,
                    replyMarkup = markup,
                    bypassDedupe = true
                )
                if (sent.isSuccess) {
                    crmStore.appendOutgoing(chatId, incoming.senderName, incoming.senderUsername, replyText, "AUTO_RULE")
                }
                outcome("منوی پایین: کاتالوگ", sent.isSuccess, sent.exceptionOrNull())
            }

            PersistentKeyboardCommand.GiftAndSet -> {
                val existing = customerNeedProfileStore.get(chatId)
                val updated = existing.copy(
                    recipient = "هدیه",
                    recipientSource = CustomerNeedProfileEntity.SOURCE_CUSTOMER_BUTTON,
                    recipientUpdatedAt = nowMs,
                    firstRecommendationSent = false,
                    questionsAskedCount = 0,
                    lastAskedStep = "",
                    awaitingOtherStep = "",
                    browsingOnly = false,
                    updatedAtEpochMs = nowMs
                )
                customerNeedProfileStore.save(updated)
                val decision = NeedsDiscoveryEngine.decideNextStep(
                    profile = updated,
                    settings = settings.needsDiscoverySettings().copy(enabled = true),
                    customerMessage = "هدیه و ست",
                    analysis = CustomerIntentAnalyzer.analyze("هدیه و ست"),
                    catalogProducts = products,
                    triggeredByDiscoveryButton = true
                )
                val giftDecision = if (decision is NeedsDiscoveryDecision.AskSingleQuestion) {
                    decision.copy(
                        acknowledgmentPrefixFa = "🎁 عالیه! برای انتخاب یک هدیه و ست چرم طبیعی شیک و ماندگار همراهتان هستم."
                    )
                } else {
                    decision
                }
                val ok = if (products.isEmpty()) {
                    val fallback = "🎁 برای خرید هدیه چرم طبیعی، بفرمایید هدیه برای آقا است یا خانم و چه محصولی مدنظرتان است؟"
                    baleService.sendMessage(token, chatId, fallback, bypassDedupe = true).isSuccess
                } else {
                    dispatchNeedsDiscoveryCallbackResult(
                        token = token,
                        chatId = chatId,
                        senderName = incoming.senderName,
                        senderUsername = incoming.senderUsername,
                        profile = updated,
                        decision = giftDecision,
                        settings = settings,
                        products = products,
                        voiceEnabled = voiceEnabled
                    )
                }
                outcome("منوی پایین: هدیه و ست", ok)
            }

            PersistentKeyboardCommand.CategoryBags,
            PersistentKeyboardCommand.CategoryShoes,
            PersistentKeyboardCommand.CategoryBelts -> {
                val meta = PersistentKeyboardCommandHelper.categoryMeta(command)!!
                val (productTypeFa, headerTitle, shortLabel) = meta
                val filtered = PersistentKeyboardCommandHelper.filterCatalogForCategoryCommand(command, products)

                // 1) Show matching category catalog with inline product buttons
                val catalogText = if (filtered.isEmpty()) {
                    "$headerTitle:\nفعلاً مدلی در این دسته در کاتالوگ ثبت نشده، اما می‌توانید نیازتان را بفرمایید تا بهترین گزینه را معرفی کنم."
                } else {
                    buildString {
                        append("$headerTitle (${filtered.size} مدل موجود):\n")
                        filtered.take(6).forEachIndexed { idx, p ->
                            append("${idx + 1}. ${p.title}")
                            if (p.priceToman > 0L) append(" — ${com.example.data.model.formatToman(p.priceToman)}")
                            append("\n")
                        }
                        append("\nبرای دیدن جزئیات و ثبت سفارش روی هر مدل بزنید:")
                    }.trim()
                }
                val catalogMarkup = if (filtered.isNotEmpty() && settings.inlineButtonsEnabled) {
                    BaleInlineKeyboards.catalogListKeyboard(filtered, page = 0)
                } else null
                val catalogSent = baleService.sendMessage(
                    token = token,
                    chatId = chatId,
                    text = catalogText,
                    replyMarkup = catalogMarkup,
                    bypassDedupe = true
                )
                if (catalogSent.isSuccess) {
                    crmStore.appendOutgoing(chatId, incoming.senderName, incoming.senderUsername, catalogText, "AUTO_RULE")
                }

                // 2) Pre-fill productType and launch Stage 6 Needs Discovery WITHOUT asking product type again
                val existing = customerNeedProfileStore.get(chatId)
                val updated = existing.copy(
                    productType = productTypeFa,
                    productTypeSource = CustomerNeedProfileEntity.SOURCE_CUSTOMER_BUTTON,
                    productTypeUpdatedAt = nowMs,
                    firstRecommendationSent = false,
                    questionsAskedCount = 0,
                    lastAskedStep = "",
                    awaitingOtherStep = "",
                    browsingOnly = false,
                    updatedAtEpochMs = nowMs
                )
                customerNeedProfileStore.save(updated)

                val poolForNeeds = filtered.ifEmpty { products }
                var needsOk = catalogSent.isSuccess
                if (poolForNeeds.isNotEmpty()) {
                    val decision = NeedsDiscoveryEngine.decideNextStep(
                        profile = updated,
                        settings = settings.needsDiscoverySettings().copy(enabled = true),
                        customerMessage = productTypeFa,
                        analysis = CustomerIntentAnalyzer.analyze(productTypeFa),
                        catalogProducts = poolForNeeds,
                        triggeredByDiscoveryButton = true
                    )
                    val dispatched = dispatchNeedsDiscoveryCallbackResult(
                        token = token,
                        chatId = chatId,
                        senderName = incoming.senderName,
                        senderUsername = incoming.senderUsername,
                        profile = updated,
                        decision = decision,
                        settings = settings,
                        products = poolForNeeds,
                        voiceEnabled = voiceEnabled
                    )
                    needsOk = catalogSent.isSuccess || dispatched
                }
                outcome("منوی پایین: دسته $shortLabel", needsOk, catalogSent.exceptionOrNull())
            }

            PersistentKeyboardCommand.MyOrders -> {
                val orders = runCatching { customerOrderStore?.getOrdersForChat(chatId).orEmpty() }
                    .getOrDefault(emptyList())
                val summaryText = PersistentKeyboardCommandHelper.formatMyOrdersSummary(orders, settings.shopName)
                val unpaid = orders.filter { PersistentKeyboardCommandHelper.isUnpaidOrder(it) }
                val inlineMarkup = when {
                    !settings.inlineButtonsEnabled -> null
                    unpaid.isNotEmpty() -> BaleInlineKeyboards.unpaidOrdersPaymentKeyboard(unpaid)
                    orders.isEmpty() -> BaleInlineKeyboards.openCatalogQuickKeyboard()
                    else -> null
                }
                val sent = baleService.sendMessage(
                    token = token,
                    chatId = chatId,
                    text = summaryText,
                    replyMarkup = inlineMarkup,
                    bypassDedupe = true
                )
                if (sent.isSuccess) {
                    crmStore.appendOutgoing(chatId, incoming.senderName, incoming.senderUsername, summaryText, "AUTO_RULE")
                }
                outcome("منوی پایین: سفارش‌های من", sent.isSuccess, sent.exceptionOrNull())
            }

            PersistentKeyboardCommand.Payment -> {
                val orders = runCatching { customerOrderStore?.getOrdersForChat(chatId).orEmpty() }
                    .getOrDefault(emptyList())
                val openOrder = PersistentKeyboardCommandHelper.findOpenUnpaidOrder(orders)
                if (openOrder != null) {
                    val prod = openOrder.productId.takeIf { it.isNotBlank() }?.let { pid ->
                        products.firstOrNull { it.id == pid }
                    }
                    val amountPart = if (openOrder.totalPriceToman > 0L) {
                        "\nمبلغ قابل پرداخت: ${formatToman(openOrder.totalPriceToman)}"
                    } else ""
                    val payText = "💳 پرداخت سفارش باز شما:\nکد سفارش: ${openOrder.orderCode}" +
                        (openOrder.productTitle.takeIf { it.isNotBlank() }?.let { "\nمحصول: $it" }.orEmpty()) +
                        amountPart +
                        "\n\nلطفاً روش پرداخت مورد نظرتان را انتخاب کنید:"
                    val payMarkup = if (settings.inlineButtonsEnabled) {
                        BaleInlineKeyboards.multiGatewayPaymentKeyboard(
                            settings = settings,
                            trackingCode = openOrder.orderCode,
                            directGatewayUrl = prod?.paymentUrl,
                            paymentLinks = paymentLinks
                        )
                    } else null
                    val sent = baleService.sendMessage(
                        token = token,
                        chatId = chatId,
                        text = payText,
                        replyMarkup = payMarkup,
                        bypassDedupe = true
                    )
                    if (sent.isSuccess) {
                        crmStore.appendOutgoing(chatId, incoming.senderName, incoming.senderUsername, payText, "AUTO_RULE")
                    }
                    outcome("منوی پایین: پرداخت سفارش باز", sent.isSuccess, sent.exceptionOrNull())
                } else {
                    val noOrderText = "💳 در حال حاضر سفارش بازی در انتظار پرداخت ندارید.\nلطفاً ابتدا محصول مورد نظرتان را از کاتالوگ انتخاب و ثبت سفارش کنید تا درگاه پرداخت برای شما فعال شود."
                    val markup = if (settings.inlineButtonsEnabled) {
                        BaleInlineKeyboards.openCatalogQuickKeyboard()
                    } else null
                    val sent = baleService.sendMessage(
                        token = token,
                        chatId = chatId,
                        text = noOrderText,
                        replyMarkup = markup,
                        bypassDedupe = true
                    )
                    if (sent.isSuccess) {
                        crmStore.appendOutgoing(chatId, incoming.senderName, incoming.senderUsername, noOrderText, "AUTO_RULE")
                    }
                    outcome("منوی پایین: پرداخت (بدون سفارش باز)", sent.isSuccess, sent.exceptionOrNull())
                }
            }

            PersistentKeyboardCommand.MainMenu -> {
                val menuText = settings.welcomeMessage.ifBlank {
                    "🏠 منوی اصلی فروشگاه ${settings.shopName}:\nاز دکمه‌های زیر یا کیبورد پایین بخش مورد نظرتان را انتخاب کنید."
                }
                val persistentKb = BaleInlineKeyboards.persistentMainReplyKeyboard(voiceEnabled, kbConfig)
                val needsKeyboardRefresh = baleService.shouldAttachReplyKeyboard(chatId, persistentKb)
                val markup = when {
                    needsKeyboardRefresh && persistentKb != null -> persistentKb
                    settings.inlineButtonsEnabled -> BaleInlineKeyboards.mainMenuKeyboard()
                    else -> null
                }
                val sent = baleService.sendMessage(
                    token = token,
                    chatId = chatId,
                    text = menuText,
                    replyMarkup = markup,
                    bypassDedupe = true
                )
                if (sent.isSuccess) {
                    crmStore.appendOutgoing(chatId, incoming.senderName, incoming.senderUsername, menuText, "AUTO_RULE")
                }
                outcome("منوی پایین: منوی اصلی", sent.isSuccess, sent.exceptionOrNull())
            }
        }
    }
}
