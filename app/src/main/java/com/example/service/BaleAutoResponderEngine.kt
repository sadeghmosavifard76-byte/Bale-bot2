package com.example.service

import android.content.Context
import android.net.Uri
import android.util.Log
import com.example.BuildConfig
import com.example.ai.LeatherAiRepository
import com.example.ai.SmartCustomerResponder
import com.example.data.local.CrmStore
import com.example.data.local.VoiceAudioHelper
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
import com.example.data.repository.ShopDataSource
import com.example.util.SecretMasker
import kotlinx.coroutines.CancellationException

private const val TAG = "BaleAutoResponder"

data class AutoRespondOutcome(
    val updatedMessage: IncomingBaleMessage,
    val repliedByRule: Boolean = false,
    val repliedByAi: Boolean = false,
    val extractedInsight: String? = null,
    val errorNote: String? = null
)

class BaleAutoResponderEngine(
    private val baleService: BaleBotService,
    private val aiRepository: LeatherAiRepository,
    private val shopRepositoryProvider: () -> ShopDataSource,
    private val crmStore: CrmStore,
    private val voiceAudioHelper: VoiceAudioHelper,
    private val smartResponder: SmartCustomerResponder = SmartCustomerResponder(aiRepository),
    private val appContext: Context? = null
) {
    private val voiceReplyLock = Any()
    private val recentVoiceReplies = object : LinkedHashMap<String, String>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String>?): Boolean = size > 60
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

    suspend fun handleCallbackQuery(
        callback: BaleCallbackQuery,
        settings: BotSettings,
        products: List<LeatherProduct>
    ): Boolean {
        val token = settings.botToken
        if (token.isBlank()) return false

        val action = BaleInlineKeyboards.parseCallbackData(callback.data)
        return when (action) {
            is BaleCallbackAction.Invalid -> {
                baleService.answerCallbackQuery(token, callback.id, text = action.reason, showAlert = false)
                false
            }
            BaleCallbackAction.OpenMainMenu -> {
                baleService.answerCallbackQuery(token, callback.id, text = "منوی اصلی فروشگاه")
                val welcome = settings.welcomeMessage.ifBlank {
                    "خوش آمدید به فروشگاه ${settings.shopName}! گزینه مورد نظر را انتخاب کنید:"
                }
                baleService.sendMessage(
                    token = token,
                    chatId = callback.chatId,
                    text = welcome,
                    replyMarkup = BaleInlineKeyboards.mainMenuKeyboard()
                ).isSuccess
            }
            is BaleCallbackAction.OpenCatalogPage -> {
                baleService.answerCallbackQuery(token, callback.id, text = "نمایش کاتالوگ محصولات")
                if (products.isEmpty()) {
                    baleService.sendMessage(token, callback.chatId, "در حال حاضر محصولی در کاتالوگ ثبت نشده است.").isSuccess
                } else {
                    baleService.sendMessage(
                        token = token,
                        chatId = callback.chatId,
                        text = "👜 کاتالوگ چرم طبیعی ${settings.shopName} (صفحه ${action.page + 1}):\nروی هر مدل لمس کنید تا مشخصات و قیمت دقیق را ببینید:",
                        replyMarkup = BaleInlineKeyboards.catalogListKeyboard(products, page = action.page)
                    ).isSuccess
                }
            }
            is BaleCallbackAction.ViewProduct -> {
                val product = products.firstOrNull { it.id.take(18).equals(action.productShortId, ignoreCase = true) }
                if (product == null) {
                    baleService.answerCallbackQuery(token, callback.id, text = "این محصول دیگر در کاتالوگ نیست.", showAlert = true)
                    false
                } else {
                    baleService.answerCallbackQuery(token, callback.id, text = product.title.take(40))
                    val text = buildString {
                        append("👜 ${product.title}\n")
                        append("نوع چرم: ${product.leatherTypeEnum().faLabel}\n")
                        append("قیمت دقیق: ${formatToman(product.priceToman)}\n")
                        append("موجودی: ${product.stockCount} عدد\n")
                        if (product.sizes.isNotBlank()) append("سایز: ${product.sizes}\n")
                        if (product.colors.isNotBlank()) append("رنگ: ${product.colors}\n")
                        if (product.description.isNotBlank()) append("\n${product.description}")
                    }
                    val kb = BaleInlineKeyboards.productActionKeyboard(product)
                    val rawImg = product.imageUrl?.trim().orEmpty()
                    val sent = when {
                        appContext != null && (rawImg.startsWith("file://", ignoreCase = true) || rawImg.startsWith("content://", ignoreCase = true)) ->
                            baleService.sendPhotoByUri(appContext, token, callback.chatId, Uri.parse(rawImg), caption = text, replyMarkup = kb)
                        rawImg.startsWith("https://", ignoreCase = true) || rawImg.startsWith("http://", ignoreCase = true) ->
                            baleService.sendPhotoByUrl(token, callback.chatId, rawImg, caption = text, replyMarkup = kb)
                        else ->
                            baleService.sendMessage(token, callback.chatId, text = text, replyMarkup = kb)
                    }
                    sent.isSuccess
                }
            }
            is BaleCallbackAction.OrderProduct -> {
                val product = products.firstOrNull { it.id.take(18).equals(action.productShortId, ignoreCase = true) }
                baleService.answerCallbackQuery(token, callback.id, text = "راهنمای ثبت سفارش ارسال شد")
                val name = product?.title ?: "محصول انتخابی"
                val priceLine = product?.let { "\nقیمت دقیق: ${formatToman(it.priceToman)}" }.orEmpty()
                val kb = BaleInlineKeyboards.multiGatewayPaymentKeyboard(
                    settings = settings,
                    trackingCode = action.productShortId,
                    directGatewayUrl = product?.paymentUrl
                )
                baleService.sendMessage(
                    token = token,
                    chatId = callback.chatId,
                    text = "🛒 برای نهایی کردن سفارش «$name»$priceLine، لطفاً رنگ/سایز و آدرس کامل را بنویسید یا روش پرداخت را انتخاب کنید:",
                    replyMarkup = kb
                ).isSuccess
            }
            is BaleCallbackAction.ProductSizeGuide -> {
                val product = products.firstOrNull { it.id.take(18).equals(action.productShortId, ignoreCase = true) }
                baleService.answerCallbackQuery(token, callback.id, text = "سایز و رنگ محصول")
                val details = if (product != null) {
                    "📏 مشخصات سایز و رنگ «${product.title}»:\nسایزها: ${product.sizes.ifBlank { "استاندارد" }}\nرنگ‌ها: ${product.colors.ifBlank { "طبق کاتالوگ" }}\nموجودی فعلی: ${product.stockCount} عدد"
                } else {
                    "برای راهنمای دقیق سایز کفش، طول کف پا را به سانتی‌متر ارسال کنید."
                }
                baleService.sendMessage(token, callback.chatId, details).isSuccess
            }
            BaleCallbackAction.OpenSizeGuide -> {
                baleService.answerCallbackQuery(token, callback.id, text = "راهنمای سایز")
                baleService.sendMessage(
                    token,
                    callback.chatId,
                    "📏 راهنمای سریع انتخاب سایز:\nکف پا را روی کاغذ بگذارید و فاصله پاشنه تا بلندترین انگشت را به سانتی‌متر برایمان بنویسید تا سایز دقیق را اعلام کنیم."
                ).isSuccess
            }
            BaleCallbackAction.OpenShippingWarranty -> {
                baleService.answerCallbackQuery(token, callback.id, text = "اصالت و ارسال")
                baleService.sendMessage(
                    token,
                    callback.chatId,
                    "🛡 محصولات چرم طبیعی ${settings.shopName} با تضمین اصالت چرم، بسته‌بندی ایمن و ارسال پیشتاز/تیپاکس به سراسر ایران ارائه می‌شوند."
                ).isSuccess
            }
            BaleCallbackAction.OpenConsultant -> {
                baleService.answerCallbackQuery(token, callback.id, text = "مشاور هوشمند آماده است")
                baleService.sendMessage(
                    token,
                    callback.chatId,
                    "🤖 سؤال خود را درباره مدل کیف، کفش، سایز، ست رنگی یا نگهداری چرم طبیعی بنویسید یا ویس بفرستید تا سریع راهنمایی‌تان کنم."
                ).isSuccess
            }
            BaleCallbackAction.OpenPayments, is BaleCallbackAction.SelectGateway -> {
                baleService.answerCallbackQuery(token, callback.id, text = "روش‌های پرداخت")
                val cardText = if (settings.cardNumber.isNotBlank()) {
                    "\n🏦 کارت‌به‌کارت: ${settings.cardNumber} (${settings.cardOwnerName})"
                } else {
                    ""
                }
                baleService.sendMessage(
                    token = token,
                    chatId = callback.chatId,
                    text = "💳 روش‌های پرداخت فعال فروشگاه ${settings.shopName}:$cardText\nگزینه مورد نظرتان را انتخاب کنید:",
                    replyMarkup = BaleInlineKeyboards.multiGatewayPaymentKeyboard(
                        settings = settings,
                        trackingCode = (action as? BaleCallbackAction.SelectGateway)?.trackingCode ?: "pay"
                    )
                ).isSuccess
            }
            is BaleCallbackAction.RequestVoiceReply -> {
                baleService.answerCallbackQuery(
                    token = token,
                    callbackQueryId = callback.id,
                    text = "در حال تبدیل متن فارسی به پیام صوتی…"
                )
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
                        text = "متن این پیام برای تبدیل به صوت یافت نشد. لطفاً سؤال خود را دوباره ارسال کنید."
                    )
                    return false
                }

                val aiConfig = com.example.ai.AiRequestConfig.fromSettings(settings)
                val synthRes = voiceAudioHelper.synthesizePersianSpeechToFile(
                    text = sourceText,
                    cloudSynthesizer = { cleanText ->
                        aiRepository.synthesizePersianSpeech(cleanText, aiConfig)
                    }
                )
                val audioFile = synthRes.getOrNull()
                if (audioFile == null) {
                    val errText = SecretMasker.safeMessage(synthRes.exceptionOrNull(), "امکان تبدیل متن به صوت وجود نداشت")
                    if (BuildConfig.DEBUG) Log.w(TAG, "On-demand voice synthesis failed: $errText")
                    baleService.sendMessage(
                        token = token,
                        chatId = callback.chatId,
                        text = "در حال حاضر سرویس تبدیل متن به صوت در دسترس نیست؛ لطفاً متن پاسخ بالا را مطالعه بفرمایید."
                    )
                    return false
                }

                val sendVoiceRes = baleService.sendVoiceFile(
                    token = token,
                    chatId = callback.chatId,
                    audioFile = audioFile,
                    caption = "🎙 پاسخ صوتی ${settings.shopName}"
                )
                if (sendVoiceRes.isSuccess) {
                    crmStore.appendOutgoing(
                        chatId = callback.chatId,
                        customerName = callback.senderName,
                        customerUsername = callback.senderUsername,
                        text = "🎙 پاسخ صوتی (درخواست مشتری): ${sourceText.take(160)}",
                        replySource = "VOICE",
                        voiceFilePath = audioFile.absolutePath
                    )
                }
                sendVoiceRes.isSuccess
            }
        }
    }

    suspend fun handleIncomingMessage(
        incoming: IncomingBaleMessage,
        settings: BotSettings,
        rules: List<AutoReplyRule>,
        products: List<LeatherProduct>,
        trainingItems: List<AiTrainingItem>,
        autoRespondEnabled: Boolean
    ): AutoRespondOutcome {
        val token = settings.botToken
        val matchedRule = rules.firstOrNull { it.matchesInput(incoming.text) }

        if (!autoRespondEnabled || token.isBlank()) {
            return AutoRespondOutcome(incoming.copy(matchedRuleTitle = matchedRule?.title))
        }

        // 1. Handle /start welcome message with Main Menu InlineKeyboard
        if (matchedRule == null && incoming.text.trim().equals("/start", ignoreCase = true)) {
            val welcome = settings.welcomeMessage.ifBlank {
                "سلام! به فروشگاه ${settings.shopName} خوش آمدید. از دکمه‌های زیر استفاده کنید یا سؤال خود را بنویسید."
            }
            val res = baleService.sendMessage(
                token = token,
                chatId = incoming.chatId,
                text = welcome,
                replyMarkup = if (settings.inlineButtonsEnabled) BaleInlineKeyboards.mainMenuKeyboard() else null
            )
            if (res.isSuccess) {
                crmStore.appendOutgoing(
                    chatId = incoming.chatId,
                    customerName = incoming.senderName,
                    customerUsername = incoming.senderUsername,
                    text = welcome,
                    replySource = "AUTO_RULE"
                )
                return AutoRespondOutcome(
                    updatedMessage = incoming.copy(
                        matchedRuleTitle = "منوی خوش‌آمدگویی /start",
                        autoReplied = true,
                        replySource = "AUTO_RULE"
                    ),
                    repliedByRule = true
                )
            }
        }

        // 2. Try static AutoReplyRule first (when custom rules switch is enabled)
        if (settings.customRulesEnabled && matchedRule != null) {
            val payUrl = if (settings.autoSendPaymentInfoEnabled) {
                matchedRule.paymentLink?.takeIf { it.startsWith("https://") }
            } else null
            val baseRuleMarkup = BaleInlineKeyboards.singleUrlButton(
                buttonText = if (payUrl != null) "💳 لینک پرداخت" else null,
                buttonUrl = payUrl
            )
            val ruleReplyMarkup = if (settings.inlineButtonsEnabled && matchedRule.replyText.isNotBlank()) {
                val ruleVoiceKey = rememberVoiceScript(incoming.chatId, matchedRule.replyText)
                BaleInlineKeyboards.appendVoiceReplyButton(baseRuleMarkup, ruleVoiceKey)
            } else {
                baseRuleMarkup
            }
            val sendRes = if (!matchedRule.photoUrl.isNullOrBlank()) {
                baleService.sendPhotoByUrl(
                    token = token,
                    chatId = incoming.chatId,
                    photoUrl = matchedRule.photoUrl,
                    caption = matchedRule.replyText,
                    replyMarkup = ruleReplyMarkup
                )
            } else {
                baleService.sendMessage(
                    token = token,
                    chatId = incoming.chatId,
                    text = matchedRule.replyText,
                    replyMarkup = ruleReplyMarkup
                )
            }
            if (sendRes.isSuccess) {
                shopRepositoryProvider().incrementAutoReplyCount(matchedRule.id)
                crmStore.appendOutgoing(
                    chatId = incoming.chatId,
                    customerName = incoming.senderName,
                    customerUsername = incoming.senderUsername,
                    text = matchedRule.replyText,
                    replySource = "AUTO_RULE",
                    photoUrl = matchedRule.photoUrl
                )
                return AutoRespondOutcome(
                    updatedMessage = incoming.copy(
                        matchedRuleTitle = matchedRule.title,
                        autoReplied = true,
                        replySource = "AUTO_RULE"
                    ),
                    repliedByRule = true
                )
            }
            return AutoRespondOutcome(
                updatedMessage = incoming.copy(matchedRuleTitle = matchedRule.title),
                errorNote = SecretMasker.safeMessage(sendRes.exceptionOrNull())
            )
        }

        // 3. Structured AI Customer Responder (Priority 1..4 + Prompt Injection Defense + Multimodal Voice)
        if (!settings.aiAutoAssistEnabled) {
            return AutoRespondOutcome(incoming)
        }
        if (incoming.text.isBlank() && incoming.voiceFileId.isNullOrBlank() && incoming.photoFileId.isNullOrBlank()) {
            return AutoRespondOutcome(incoming)
        }

        // Isolated history strictly for THIS chatId only (NEVER leak another customer's messages)
        val recentContext = crmStore.threads.value
            .firstOrNull { it.chatId == incoming.chatId }
            ?.messages
            ?.takeLast(5)
            ?.joinToString("\n") { m ->
                "${if (m.fromSeller) "فروشگاه" else "مشتری"}: ${m.text.take(140)}"
            }
            .orEmpty()

        // Multimodal voice download when incoming message contains a voice/audio note
        var audioBytes: ByteArray? = null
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
                }
                is BaleApiResult.Error -> {
                    if (BuildConfig.DEBUG) Log.w(TAG, "Voice download skipped: ${dl.userMessageFa}")
                }
            }
        }

        return try {
            val smartResult = smartResponder.generateSmartReply(
                shopName = settings.shopName,
                customerMessage = incoming.text,
                products = products,
                trainingItems = trainingItems,
                singleCustomerHistory = recentContext,
                primaryModelName = settings.aiPrimaryModel,
                customApiKey = settings.geminiApiKey,
                aiConfig = com.example.ai.AiRequestConfig.fromSettings(settings),
                incomingAudioBytes = audioBytes,
                incomingAudioMimeType = "audio/ogg"
            ).getOrElse { err ->
                return AutoRespondOutcome(
                    updatedMessage = incoming,
                    errorNote = SecretMasker.safeMessage(err, "خطا در پاسخ هوش مصنوعی")
                )
            }

            val payload = smartResult.payload
            val matchedProduct = payload.matchedProductId?.let { id ->
                products.firstOrNull { it.id == id }
            }
            val rawProductPhoto = matchedProduct?.imageUrl?.trim().orEmpty()
            val productPhotoUrl = rawProductPhoto.takeIf { it.isNotBlank() }
            val aiConfig = com.example.ai.AiRequestConfig.fromSettings(settings)
            val voiceScript = payload.voiceScript?.ifBlank { payload.replyText } ?: payload.replyText
            val voiceReplyKey = rememberVoiceScript(incoming.chatId, voiceScript)
            val baseReplyMarkup = if (settings.inlineButtonsEnabled) {
                when {
                    matchedProduct != null -> BaleInlineKeyboards.productActionKeyboard(matchedProduct)
                    payload.suggestPayment && settings.autoSendPaymentInfoEnabled -> BaleInlineKeyboards.multiGatewayPaymentKeyboard(
                        settings = settings,
                        trackingCode = incoming.chatId.take(12)
                    )
                    else -> null
                }
            } else null
            val replyMarkup = if (payload.replyText.isNotBlank()) {
                BaleInlineKeyboards.appendVoiceReplyButton(baseReplyMarkup, voiceReplyKey)
            } else {
                baseReplyMarkup
            }

            val sendRes = when {
                settings.smartCatalogPhotoReplyEnabled && payload.sendProductPhoto &&
                    appContext != null &&
                    (rawProductPhoto.startsWith("file://", ignoreCase = true) || rawProductPhoto.startsWith("content://", ignoreCase = true)) -> {
                    baleService.sendPhotoByUri(
                        context = appContext,
                        token = token,
                        chatId = incoming.chatId,
                        photoUri = Uri.parse(rawProductPhoto),
                        caption = payload.replyText,
                        replyMarkup = replyMarkup
                    )
                }
                settings.smartCatalogPhotoReplyEnabled && payload.sendProductPhoto &&
                    (rawProductPhoto.startsWith("https://", ignoreCase = true) || rawProductPhoto.startsWith("http://", ignoreCase = true)) -> {
                    baleService.sendPhotoByUrl(
                        token = token,
                        chatId = incoming.chatId,
                        photoUrl = rawProductPhoto,
                        caption = payload.replyText,
                        replyMarkup = replyMarkup
                    )
                }
                else -> {
                    baleService.sendMessage(
                        token = token,
                        chatId = incoming.chatId,
                        text = payload.replyText,
                        replyMarkup = replyMarkup
                    )
                }
            }

            if (sendRes.isSuccess) {
                var sentVoicePath: String? = null
                val shouldSendAutoVoice = settings.autoVoiceReplyEnabled ||
                    smartResult.analysis.wantsVoice ||
                    payload.sendVoiceReply
                if (shouldSendAutoVoice) {
                    val voiceResFile = voiceAudioHelper.synthesizePersianSpeechToFile(
                        text = voiceScript,
                        cloudSynthesizer = { cleanText ->
                            aiRepository.synthesizePersianSpeech(cleanText, aiConfig)
                        }
                    ).getOrNull()
                    if (voiceResFile != null) {
                        val voiceRes = baleService.sendVoiceFile(
                            token = token,
                            chatId = incoming.chatId,
                            audioFile = voiceResFile,
                            caption = "🎙 مشاوره صوتی ${settings.shopName}"
                        )
                        if (voiceRes.isSuccess) {
                            sentVoicePath = voiceResFile.absolutePath
                        }
                    }
                }
                crmStore.appendOutgoing(
                    chatId = incoming.chatId,
                    customerName = incoming.senderName,
                    customerUsername = incoming.senderUsername,
                    text = payload.replyText,
                    replySource = "AI_AUTO",
                    photoUrl = if (payload.sendProductPhoto) productPhotoUrl else null,
                    voiceFilePath = sentVoicePath
                )
                crmStore.appendAiNote(incoming.chatId, payload.extractedInsight)
                AutoRespondOutcome(
                    updatedMessage = incoming.copy(
                        matchedRuleTitle = "مشاور هوشمند AI (${smartResult.analysis.primaryIntent.faLabel})",
                        autoReplied = true,
                        replySource = "AI_AUTO"
                    ),
                    repliedByAi = true,
                    extractedInsight = payload.extractedInsight
                )
            } else {
                AutoRespondOutcome(incoming, errorNote = SecretMasker.safeMessage(sendRes.exceptionOrNull()))
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val safeErr = SecretMasker.safeMessage(e)
            if (BuildConfig.DEBUG) Log.w(TAG, "Auto AI reply failed: $safeErr")
            AutoRespondOutcome(incoming, errorNote = safeErr)
        }
    }

    suspend fun dispatchPaymentToBale(
        link: PaymentLink,
        settings: BotSettings
    ): Result<Long> {
        val gateway = link.gatewayEnum()
        val strategy = com.example.finance.PaymentStrategyRegistry.forGateway(gateway)
        val resolution = strategy.resolve(link, settings)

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

        val keyboard = BaleInlineKeyboards.multiGatewayPaymentKeyboard(
            settings = settings,
            trackingCode = link.trackingCode.ifBlank { link.id },
            directGatewayUrl = resolution.targetUrl
        )

        val res = baleService.sendMessage(
            token = settings.botToken,
            chatId = link.customerChatId,
            text = resolution.customerMessageFa,
            replyMarkup = keyboard
        )
        if (res.isSuccess) {
            // Store strictly sanitized text in CRM so raw bank card digits are never persisted in chat logs
            crmStore.appendOutgoing(
                chatId = link.customerChatId,
                customerName = link.customerName.ifBlank { "مشتری" },
                customerUsername = "",
                text = SecretMasker.sanitizeText(resolution.customerMessageFa),
                replySource = "SELLER_MANUAL"
            )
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
        val notice = com.example.finance.OrderLifecycleManager.buildCustomerTrackingNotice(
            order = order,
            newStatus = newStatus,
            shopName = settings.shopName,
            postalTrackingCode = postalTrackingCode
        )
        val res = baleService.sendMessage(
            token = settings.botToken,
            chatId = order.customerChatId,
            text = notice
        )
        if (res.isSuccess) {
            crmStore.appendOutgoing(
                chatId = order.customerChatId,
                customerName = order.customerName.ifBlank { "مشتری" },
                customerUsername = "",
                text = notice,
                replySource = "SELLER_MANUAL"
            )
        }
        return res
    }
}
