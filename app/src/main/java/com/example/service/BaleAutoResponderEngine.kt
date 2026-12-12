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
    private val knowledgeBaseStore: KnowledgeBaseStore? = null
) {
    private data class VoiceDeliveryResult(
        val sentFilePath: String? = null,
        val errorNote: String? = null,
        val retryScript: String? = null
    )

    private fun logVoiceDispatch(
        provider: String,
        model: String,
        voiceName: String,
        format: String,
        success: Boolean,
        detailFa: String
    ) {
        val safeDetail = SecretMasker.sanitizeText(detailFa)
        if (success) {
            Log.i("VoiceDispatch", "provider=$provider | model=$model | voiceName=$voiceName | format=$format | status=OK | $safeDetail")
        } else {
            Log.w("VoiceDispatch", "provider=$provider | model=$model | voiceName=$voiceName | format=$format | status=ERROR | $safeDetail")
        }
        onVoiceLog(
            VoiceDispatchLogEntry(
                provider = provider,
                model = model,
                voiceName = voiceName,
                format = format,
                success = success,
                detailFa = safeDetail
            )
        )
    }

    private val voiceReplyLock = Any()
    private val recentVoiceReplies = object : LinkedHashMap<String, String>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String>?): Boolean = size > 60
    }
    private val synthesizedVoiceCache = object : LinkedHashMap<String, VoiceSynthesisFileResult>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, VoiceSynthesisFileResult>?): Boolean = size > 60
    }
    private val cachedVoiceByReplyKey = object : LinkedHashMap<String, VoiceSynthesisFileResult>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, VoiceSynthesisFileResult>?): Boolean = size > 60
    }
    private val dispatchedReplyKeys = object : LinkedHashMap<String, Boolean>(128, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Boolean>?): Boolean = size > 120
    }

    private fun buildVoiceCacheKey(text: String, ttsCfg: TtsConfig): String {
        val normalized = PersianTtsTextNormalizer.normalizeForTts(text)
        return "${ttsCfg.provider.name}|${ttsCfg.effectiveModel()}|${ttsCfg.effectiveVoiceName()}|${ttsCfg.speed}|$normalized"
    }

    private fun lookupCachedVoice(cacheKey: String, replyKey: String? = null): VoiceSynthesisFileResult? =
        synchronized(voiceReplyLock) {
            val byReply = replyKey?.let { cachedVoiceByReplyKey[it] }
                ?.takeIf { it.file.exists() && it.file.length() > 128L }
            if (byReply != null) return@synchronized byReply
            synthesizedVoiceCache[cacheKey]?.takeIf { it.file.exists() && it.file.length() > 128L }
        }

    private fun cacheVoiceResult(cacheKey: String, replyKey: String?, result: VoiceSynthesisFileResult) {
        synchronized(voiceReplyLock) {
            synthesizedVoiceCache[cacheKey] = result
            if (!replyKey.isNullOrBlank()) {
                cachedVoiceByReplyKey[replyKey] = result
            }
        }
    }

    private fun isReplyVoiceAlreadyDispatched(chatId: String, replyKey: String): Boolean =
        synchronized(voiceReplyLock) {
            dispatchedReplyKeys["${chatId.trim()}|$replyKey"] == true
        }

    private fun markReplyVoiceDispatched(chatId: String, replyKey: String?) {
        if (replyKey.isNullOrBlank()) return
        synchronized(voiceReplyLock) {
            dispatchedReplyKeys["${chatId.trim()}|$replyKey"] = true
        }
    }

    private fun rememberVoiceScript(chatId: String, text: String): String {
        val clean = text.trim()
        val suffix = (System.currentTimeMillis() and 0xFFFFFFL).toString(36)
        val chatHash = (chatId.hashCode() and 0xFFFF).toString(36)
        val key = "${chatHash}_$suffix".take(18)
        if (clean.isNotBlank()) {
            synchronized(voiceReplyLock) {
                recentVoiceReplies[key] = clean
            }
        }
        return key
    }

    private fun lookupVoiceScript(replyKey: String): String? =
        synchronized(voiceReplyLock) { recentVoiceReplies[replyKey] }

    private suspend fun sendVoiceToggleConfirmation(
        token: String,
        chatId: String,
        senderName: String,
        senderUsername: String,
        newVoiceEnabled: Boolean
    ): Result<Long> {
        val confirmText = if (newVoiceEnabled) {
            "🔊 ارسال پیام صوتی برای شما فعال شد. از این پس پاسخ‌ها به‌صورت متن همراه با پیام صوتی ارسال می‌شوند."
        } else {
            "🔇 ارسال پیام صوتی برای شما لغو شد. از این پس پاسخ‌ها فقط به‌صورت متنی ارسال می‌شوند."
        }
        val res = baleService.sendMessage(
            token = token,
            chatId = chatId,
            text = confirmText,
            replyMarkup = BaleInlineKeyboards.voiceToggleReplyKeyboard(newVoiceEnabled),
            bypassDedupe = true
        )
        if (res.isSuccess) {
            crmStore.appendOutgoing(
                chatId = chatId,
                customerName = senderName,
                customerUsername = senderUsername,
                text = confirmText,
                replySource = "AUTO_RULE"
            )
        }
        return res
    }

    /**
     * Synthesizes (reusing cached file when available) and sends EXACTLY ONE voice reply
     * with the persistent bottom ReplyKeyboard toggle button.
     * Enforces Stage 3 strict no-fallback rule: on TTS error, returns errorNote without falling back to device TTS.
     */
    private suspend fun deliverSingleVoiceReply(
        token: String,
        chatId: String,
        voiceScript: String,
        settings: BotSettings,
        caption: String,
        voiceEnabled: Boolean,
        replyKey: String? = null,
        contextLabelFa: String = "ویس خودکار"
    ): VoiceDeliveryResult {
        if (!voiceEnabled || voiceScript.isBlank()) return VoiceDeliveryResult()

        val aiConfig = com.example.ai.AiRequestConfig.fromSettings(settings)
        val ttsCfg = TtsConfig.fromSettings(settings)
        val cacheKey = buildVoiceCacheKey(voiceScript, ttsCfg)
        val cached = lookupCachedVoice(cacheKey, replyKey)

        val synthFile: VoiceSynthesisFileResult = if (cached != null) {
            cached
        } else {
            val synthRes = voiceAudioHelper.synthesizePersianSpeechToFile(
                text = voiceScript,
                cloudSynthesizer = { cleanText ->
                    aiRepository.synthesizePersianSpeech(cleanText, aiConfig)
                },
                allowDeviceTtsFallback = false
            )
            val created = synthRes.getOrNull()
            if (created == null) {
                val ttsErr = SecretMasker.safeMessage(synthRes.exceptionOrNull(), "خطا در تبدیل متن به ویس")
                logVoiceDispatch(
                    provider = ttsCfg.provider.name,
                    model = ttsCfg.effectiveModel(),
                    voiceName = ttsCfg.effectiveVoiceName(),
                    format = "none",
                    success = false,
                    detailFa = "تولید صوت ناموفق بود (فقط متن ارسال شد): $ttsErr"
                )
                return VoiceDeliveryResult(
                    sentFilePath = null,
                    errorNote = ttsErr,
                    retryScript = if (settings.ttsAllowFallback) voiceScript else null
                )
            }
            cacheVoiceResult(cacheKey, replyKey, created)
            created
        }

        val voiceRes = baleService.sendVoiceFile(
            token = token,
            chatId = chatId,
            audioFile = synthFile.file,
            caption = caption,
            replyMarkup = BaleInlineKeyboards.voiceToggleReplyKeyboard(true)
        )
        return if (voiceRes.isSuccess) {
            markReplyVoiceDispatched(chatId, replyKey)
            val cacheNote = if (cached != null) "از کش، " else ""
            logVoiceDispatch(
                provider = synthFile.provider.name,
                model = synthFile.model,
                voiceName = synthFile.voiceName,
                format = synthFile.format,
                success = true,
                detailFa = "ارسال موفق $contextLabelFa ($cacheNote${synthFile.chunkCount} بخش)"
            )
            VoiceDeliveryResult(sentFilePath = synthFile.file.absolutePath)
        } else {
            val sendErr = SecretMasker.safeMessage(voiceRes.exceptionOrNull(), "خطا در ارسال ویس")
            logVoiceDispatch(
                provider = synthFile.provider.name,
                model = synthFile.model,
                voiceName = synthFile.voiceName,
                format = synthFile.format,
                success = false,
                detailFa = "خطا در ارسال فایل ویس به بله: $sendErr"
            )
            VoiceDeliveryResult(
                sentFilePath = null,
                errorNote = sendErr,
                retryScript = voiceScript
            )
        }
    }

    private fun buildGatewayVoiceSummary(gateway: GatewayType, shopName: String): String = when (gateway) {
        GatewayType.CARD_TO_CARD ->
            "اطلاعات کارت‌به‌کارت فروشگاه $shopName در پیام بالا ارسال شد. لطفاً پس از واریز، عکس رسید را همین‌جا بفرستید تا سفارشتان ثبت شود."
        GatewayType.BALE_WALLET ->
            "اطلاعات پرداخت با کیف پول بله برای فروشگاه $shopName در پیام بالا ارسال شد. برای تکمیل سفارش روی دکمه پرداخت بزنید."
        else ->
            "لینک پرداخت ${gateway.faLabel} فروشگاه $shopName در پیام بالا ارسال شد. برای تکمیل خرید روی دکمه پرداخت بزنید."
    }

    private fun isVoicePlaceholderText(raw: String): Boolean {
        val trimmed = raw.trim()
        return trimmed.isEmpty() || trimmed.startsWith("[پیام صوتی مشتری")
    }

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
                    newVoiceEnabled = newState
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
                        voiceEnabled
                    ),
                    menuTag = "PAYMENT_MENU",
                    editMessageId = callbackMessageId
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
                val finalPayMarkup = BaleInlineKeyboards.attachVoiceToggleMarkup(basePayBtn, voiceEnabled)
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

        // Stage 7 & 8: Ensure customer has a readable EC-XXXX code and immediately stop active follow-ups on reply
        val customerRecord = runCatching {
            customerOrderStore?.getOrCreateCustomer(
                chatId = incoming.chatId,
                displayName = incoming.senderName,
                username = incoming.senderUsername
            )
        }.getOrNull()
        runCatching { followUpEngine?.stopOnCustomerReply(incoming.chatId) }

        // Stage 8: Detect bank transfer receipt photo submission and log RECEIPT_SUBMITTED for Finance review & approval
        if (!incoming.photoFileId.isNullOrBlank()) {
            val crmMeta = runCatching { financeCrmFollowUpStore?.getCrmMeta(incoming.chatId) }.getOrNull()
            val textNorm = incoming.text.lowercase()
            val looksLikeReceipt = crmMeta?.funnelStage == CrmCustomerMetaEntity.STAGE_AWAITING_PAYMENT ||
                listOf("رسید", "فیش", "واریز", "پرداخت کردم", "کارت به کارت", "کارت‌به‌کارت", "تراکنش", "شماره پیگیری", "انتقال دادم")
                    .any { it in textNorm }
            if (looksLikeReceipt) {
                val localReceiptUri = runCatching {
                    val dl = baleService.downloadFileBytes(token, incoming.photoFileId)
                    if (dl is BaleApiResult.Success && dl.data.isNotEmpty()) {
                        val saved = voiceAudioHelper.saveDownloadedMedia(
                            prefix = "rcpt_${incoming.chatId.take(10)}",
                            extension = "jpg",
                            bytes = dl.data
                        )
                        saved?.let { Uri.fromFile(it).toString() }
                    } else null
                }.getOrNull() ?: incoming.photoDownloadUrl

                val latestOrder = runCatching { customerOrderStore?.getLatestOrderForChat(incoming.chatId) }.getOrNull()
                val recorded = runCatching {
                    financeCrmFollowUpStore?.recordFinancialEvent(
                        chatId = incoming.chatId,
                        customerCode = customerRecord?.customerCode.orEmpty(),
                        customerName = customerRecord?.fullName?.ifBlank { incoming.senderName } ?: incoming.senderName,
                        orderCode = latestOrder?.orderCode.orEmpty(),
                        productTitle = latestOrder?.productTitle.orEmpty(),
                        amountToman = latestOrder?.totalPriceToman ?: 0L,
                        gatewayType = "کارت‌به‌کارت / رسید بانکی",
                        eventType = FinancialEventEntity.EVENT_RECEIPT_SUBMITTED,
                        financeStatus = FinancialEventEntity.STATUS_NEEDS_FOLLOW_UP,
                        receiptPhotoUrl = localReceiptUri,
                        receiptFileId = incoming.photoFileId,
                        receiptApproved = false,
                        note = incoming.text.ifBlank { "تصویر رسید واریز ارسال شد" }
                    )
                }.getOrNull()

                val codeLine = customerRecord?.customerCode?.takeIf { it.isNotBlank() }?.let { "\n🔖 کد مشتری: $it" }.orEmpty()
                val trackLine = recorded?.trackingCode?.takeIf { it.isNotBlank() }?.let { "\n🧾 کد ثبت رسید: $it" }.orEmpty()
                val ackText = "✅ تصویر رسید شما با موفقیت دریافت و در بخش مالی فروشگاه ${settings.shopName} ثبت شد.$codeLine$trackLine\nهمکاران ما به‌زودی واریزی را بررسی و تأییدیه نهایی ارسال را برای شما می‌فرستند 🌿"
                val voiceEnabled = chatVoicePreferenceStore.isVoiceEnabled(incoming.chatId)
                val ackRes = baleService.sendMessage(
                    token = token,
                    chatId = incoming.chatId,
                    text = ackText,
                    replyMarkup = BaleInlineKeyboards.voiceToggleReplyKeyboard(voiceEnabled)
                )
                if (ackRes.isSuccess) {
                    crmStore.appendOutgoing(
                        chatId = incoming.chatId,
                        customerName = incoming.senderName,
                        customerUsername = incoming.senderUsername,
                        text = ackText,
                        replySource = "AUTO_RULE"
                    )
                    return AutoRespondOutcome(
                        updatedMessage = incoming.copy(
                            matchedRuleTitle = "ثبت رسید پرداخت مشتری",
                            autoReplied = true,
                            replySource = "AUTO_RULE"
                        ),
                        repliedByRule = true,
                        textSent = true
                    )
                }
            }
        }

        // 0. Handle persistent ReplyKeyboard voice preference toggle button ("🔇 لغو پیام صوتی" / "🔊 فعال‌سازی پیام صوتی")
        val requestedVoiceState = BaleInlineKeyboards.detectVoiceToggleTextCommand(incoming.text)
        if (requestedVoiceState != null) {
            val newState = chatVoicePreferenceStore.setVoiceEnabled(incoming.chatId, requestedVoiceState)
            val confirmRes = sendVoiceToggleConfirmation(
                token = token,
                chatId = incoming.chatId,
                senderName = incoming.senderName,
                senderUsername = incoming.senderUsername,
                newVoiceEnabled = newState
            )
            return if (confirmRes.isSuccess) {
                AutoRespondOutcome(
                    updatedMessage = incoming.copy(
                        matchedRuleTitle = if (newState) "فعال‌سازی پیام صوتی" else "لغو پیام صوتی",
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
                    errorNote = SecretMasker.safeMessage(confirmRes.exceptionOrNull())
                )
            }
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

        // 1. Handle /start welcome message with Main Menu InlineKeyboard + persistent voice toggle + default 1 voice
        if (matchedRule == null && effectiveIncoming.text.trim().equals("/start", ignoreCase = true)) {
            val welcome = settings.welcomeMessage.ifBlank {
                "سلام! به فروشگاه ${settings.shopName} خوش آمدید. از دکمه‌های زیر استفاده کنید یا سؤال خود را بنویسید."
            }
            val baseStartMarkup = if (settings.inlineButtonsEnabled) BaleInlineKeyboards.mainMenuKeyboard() else null
            val startMarkup = BaleInlineKeyboards.attachVoiceToggleMarkup(baseStartMarkup, voiceEnabled)
            val res = baleService.sendMessage(
                token = token,
                chatId = effectiveIncoming.chatId,
                text = welcome,
                replyMarkup = startMarkup,
                menuTag = if (settings.inlineButtonsEnabled) "MAIN_MENU" else null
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
                    val baseDirectMarkup = if (settings.inlineButtonsEnabled) {
                        resolution.targetUrl?.let { url ->
                            BaleInlineKeyboards.singleUrlButton(
                                buttonText = gwStatus.buttonLabelFa,
                                buttonUrl = url
                            )
                        }
                    } else null
                    val directMarkup = BaleInlineKeyboards.attachVoiceToggleMarkup(baseDirectMarkup, voiceEnabled)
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
                when {
                    directGatewayResolution?.targetUrl != null && directGatewayStatus != null ->
                        BaleInlineKeyboards.singleUrlButton(
                            buttonText = directGatewayStatus.buttonLabelFa,
                            buttonUrl = directGatewayResolution.targetUrl
                        )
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
    ): Result<String> {
        val token = settings.botToken
        if (token.isBlank()) {
            return Result.failure(IllegalStateException("توکن ربات بله تنظیم نشده است."))
        }
        val cleanScript = voiceScript.trim()
        if (cleanScript.isBlank()) {
            return Result.failure(IllegalArgumentException("متن ویس خالی است."))
        }
        if (!chatVoicePreferenceStore.isVoiceEnabled(chatId)) {
            return Result.success("")
        }
        val delivery = deliverSingleVoiceReply(
            token = token,
            chatId = chatId,
            voiceScript = cleanScript,
            settings = settings,
            caption = "🎙 مشاوره صوتی ${settings.shopName}",
            voiceEnabled = true,
            contextLabelFa = "تلاش مجدد ویس"
        )
        return if (delivery.sentFilePath != null) {
            crmStore.appendOutgoing(
                chatId = chatId,
                customerName = senderName,
                customerUsername = senderUsername,
                text = "🎙 مشاوره صوتی: ${cleanScript.take(160)}",
                replySource = "VOICE",
                voiceFilePath = delivery.sentFilePath
            )
            Result.success(delivery.sentFilePath)
        } else {
            Result.failure(IllegalStateException(delivery.errorNote ?: "خطا در ارسال ویس"))
        }
    }

    suspend fun dispatchPaymentToBale(
        link: PaymentLink,
        settings: BotSettings
    ): Result<Long> {
        val gateway = link.gatewayEnum()
        val strategy = com.example.finance.PaymentStrategyRegistry.forGateway(gateway)
        val resolution = strategy.resolve(link, settings)
        val voiceEnabled = chatVoicePreferenceStore.isVoiceEnabled(link.customerChatId)

        if (resolution.mode == com.example.finance.PaymentExecutionMode.NATIVE_BALE_INVOICE &&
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

        val keyboard = BaleInlineKeyboards.attachVoiceToggleMarkup(
            BaleInlineKeyboards.multiGatewayPaymentKeyboard(
                settings = settings,
                trackingCode = link.trackingCode.ifBlank { link.id },
                directGatewayUrl = resolution.targetUrl
            ),
            voiceEnabled = voiceEnabled
        )

        val res = baleService.sendMessage(
            token = settings.botToken,
            chatId = link.customerChatId,
            text = resolution.customerMessageFa,
            replyMarkup = keyboard
        )
        if (res.isSuccess) {
            val voiceDelivery = deliverSingleVoiceReply(
                token = settings.botToken,
                chatId = link.customerChatId,
                voiceScript = buildGatewayVoiceSummary(gateway, settings.shopName),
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
        newStatus: com.example.data.model.PaymentStatus,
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
        val notice = com.example.finance.OrderLifecycleManager.buildCustomerTrackingNotice(
            order = order,
            newStatus = newStatus,
            shopName = settings.shopName,
            postalTrackingCode = postalTrackingCode
        )
        val res = baleService.sendMessage(
            token = settings.botToken,
            chatId = order.customerChatId,
            text = notice,
            replyMarkup = BaleInlineKeyboards.voiceToggleReplyKeyboard(voiceEnabled)
        )
        if (res.isSuccess) {
            val voiceDelivery = deliverSingleVoiceReply(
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
