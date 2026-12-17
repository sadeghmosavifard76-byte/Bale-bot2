package com.example.data.model

import com.example.crm.ExtractedCustomerProfile

data class BaleBotProfile(
    val id: Long,
    val firstName: String,
    val username: String
)

data class BaleWebhookStatus(
    val url: String,
    val pendingUpdateCount: Int
)

data class IncomingBaleMessage(
    val updateId: Long,
    val messageId: Long,
    val chatId: String,
    val senderName: String,
    val senderUsername: String,
    val text: String,
    val photoFileId: String? = null,
    val photoDownloadUrl: String? = null,
    val voiceFileId: String? = null,
    val voiceDownloadUrl: String? = null,
    val voiceDurationSec: Int = 0,
    val dateEpochSeconds: Long = 0L,
    val matchedRuleTitle: String? = null,
    val autoReplied: Boolean = false,
    val fromSeller: Boolean = false,
    val replySource: String = "", // "", "AUTO_RULE", "AI_AUTO", "SELLER_MANUAL", "VOICE", "GROUP_TEAM_ASSISTANT"
    val chatType: String = "private", // "private", "group", "supergroup", "channel"
    val chatTitle: String = "",
    val senderUserId: String = "",
    val mentions: List<String> = emptyList(),
    val isReplyToBot: Boolean = false
) {
    fun isGroupChat(): Boolean =
        chatType.equals("group", ignoreCase = true) ||
            chatType.equals("supergroup", ignoreCase = true)
}

enum class CrmTopic(val faLabel: String) {
    BAGS("خرید کیف چرم"),
    SHOES_SIZING("کفش و راهنمای سایز"),
    PRICING("استعلام قیمت"),
    PAYMENT("پرداخت و سفارش"),
    LEATHER_CARE("اصالت و مراقبت چرم"),
    GENERAL("گفتگوی عمومی");

    companion object {
        fun fromRaw(raw: String): CrmTopic =
            entries.firstOrNull { it.name == raw } ?: GENERAL
    }
}

enum class CrmLeadStage(val faLabel: String) {
    HOT_LEAD("مشتری داغ آماده خرید"),
    INTERESTED("علاقه‌مند و پیگیر"),
    REPEAT_VIP("مشتری پرتعامل"),
    NEW_INQUIRY("مخاطب جدید");

    companion object {
        fun fromRaw(raw: String): CrmLeadStage =
            entries.firstOrNull { it.name == raw } ?: NEW_INQUIRY
    }
}

data class CrmCustomerThread(
    val chatId: String,
    val displayName: String,
    val username: String,
    val totalMessageCount: Int,
    val incomingCount: Int,
    val outgoingCount: Int,
    val photoCount: Int,
    val voiceCount: Int,
    val autoRepliedCount: Int,
    val lastMessageText: String,
    val lastMessageEpoch: Long,
    val primaryTopic: CrmTopic,
    val leadStage: CrmLeadStage,
    val extractedInsights: List<String>,
    val messages: List<IncomingBaleMessage>,
    val leadScore: Int = 10,
    val isStarred: Boolean = false,
    val isUnread: Boolean = false,
    val unreadCount: Int = 0,
    val extractedProfile: ExtractedCustomerProfile = ExtractedCustomerProfile(),
    val aiNotes: List<String> = emptyList()
)

data class AiTrainingItem(
    val id: String,
    val title: String,
    val category: String,
    val content: String,
    val enabled: Boolean = true
)

data class BaleBotCommandSpec(
    val command: String,
    val description: String
)

data class BaleChatInfo(
    val id: String,
    val type: String,
    val title: String,
    val username: String,
    val firstName: String,
    val lastName: String,
    val description: String
)

data class BaleCallbackQuery(
    val id: String,
    val updateId: Long,
    val chatId: String,
    val senderName: String,
    val senderUsername: String,
    val data: String,
    val messageId: Long,
    val messageText: String = ""
)

data class BaleChannelPost(
    val updateId: Long,
    val messageId: Long,
    val chatId: String,
    val channelUsername: String = "",
    val channelTitle: String = "",
    val text: String = "",
    val photoFileId: String? = null,
    val photoDownloadUrl: String? = null,
    val dateEpochSeconds: Long = 0L,
    val isEdited: Boolean = false,
    val isForwarded: Boolean = false,
    val forwardedByChatId: String = "",
    val forwardedByName: String = ""
)

/** Stage 9: Result of verifying whether the bot is an administrator in a Bale channel. */
data class ChannelAdminCheckResult(
    val channelQuery: String,
    val chatId: String = "",
    val channelTitle: String = "",
    val channelUsername: String = "",
    val isBotAdmin: Boolean? = null,
    val memberStatus: String = "",
    val canPostMessages: Boolean? = null,
    val detailFa: String = "",
    val checkedAtEpochMs: Long = System.currentTimeMillis()
)

/** Stage 9: Persisted per-channel status shown in the Bale Channel Extraction panel. */
data class ChannelMonitorStatus(
    val channelKey: String,
    val resolvedChatId: String = "",
    val channelTitle: String = "",
    val channelUsername: String = "",
    val isBotAdmin: Boolean? = null,
    val adminDetailFa: String = "",
    val lastAdminCheckEpochMs: Long = 0L,
    val lastPostEpochMs: Long = 0L,
    val lastPostMessageId: Long = 0L,
    val lastPostPreview: String = "",
    val lastPostWasEdited: Boolean = false,
    val lastPostHadPhoto: Boolean = false,
    val receivedPostCount: Int = 0,
    val lastErrorFa: String = "",
    val lastErrorEpochMs: Long = 0L
)

/** Stage 9: Sanitized event/error log entry for Bale channel product extraction. */
data class ChannelExtractionLogEntry(
    val id: String,
    val timestampEpochMs: Long = System.currentTimeMillis(),
    val channelLabel: String,
    val isError: Boolean,
    val messageFa: String
)

data class PendingChannelProduct(
    val id: String,
    val sourceChannelId: String = "",
    val sourceChannelUsername: String = "",
    val sourceChannelTitle: String = "",
    val sourceMessageId: Long = 0L,
    val rawPostText: String = "",
    val title: String = "",
    val category: String = ProductCategory.BAGS_MEN.name,
    val leatherType: String = LeatherType.COWHIDE.name,
    val priceToman: Long = 0L,
    val stockCount: Long = 5L,
    val sizes: String = "",
    val colors: String = "",
    val description: String = "",
    val imageUrl: String? = null,
    val paymentUrl: String? = null,
    val aiCompleted: Boolean = false,
    val aiConfidence: Int = 70,
    val aiNote: String = "",
    val capturedAtEpochMs: Long = System.currentTimeMillis()
) {
    fun categoryEnum(): ProductCategory = ProductCategory.fromRaw(category)
    fun leatherTypeEnum(): LeatherType = LeatherType.fromRaw(leatherType)

    fun toLeatherProduct(): LeatherProduct = LeatherProduct(
        id = "",
        title = title.trim().ifBlank { "محصول واردشده از کانال بله" },
        category = categoryEnum().name,
        leatherType = leatherTypeEnum().name,
        priceToman = priceToman.coerceAtLeast(0L),
        stockCount = stockCount.coerceAtLeast(0L),
        sizes = sizes.trim(),
        colors = colors.trim(),
        description = description.trim(),
        imageUrl = imageUrl?.takeIf { it.isNotBlank() },
        paymentUrl = paymentUrl?.takeIf { it.isNotBlank() },
        featured = false
    )
}

data class BaleMyChatMemberUpdate(
    val updateId: Long,
    val chatId: String,
    val chatType: String = "",
    val chatTitle: String = "",
    val chatUsername: String = "",
    val actorUserId: String = "",
    val actorName: String = "",
    val oldStatus: String = "",
    val newStatus: String = "",
    val dateEpochSeconds: Long = 0L
) {
    fun isGroupChat(): Boolean =
        chatType.equals("group", ignoreCase = true) ||
            chatType.equals("supergroup", ignoreCase = true)
}

data class BaleUpdatesBatch(
    val messages: List<IncomingBaleMessage>,
    val callbackQueries: List<BaleCallbackQuery>,
    val channelPosts: List<BaleChannelPost> = emptyList(),
    val myChatMemberUpdates: List<BaleMyChatMemberUpdate> = emptyList(),
    val nextOffset: Long?
)

enum class AiProvider(
    val faLabel: String,
    val defaultBaseUrl: String,
    val defaultModel: String,
    val iranAccessibleWithoutVpn: Boolean
) {
    GAPGPT(
        faLabel = "GapGPT (پیشنهادی ایران)",
        defaultBaseUrl = "https://api.gapgpt.app/v1",
        defaultModel = "gpt-4o",
        iranAccessibleWithoutVpn = true
    ),
    IRANIAN_OPENAI(
        faLabel = "درگاه ایرانی / رله دلخواه",
        defaultBaseUrl = "https://api.avalai.ir/v1",
        defaultModel = "gpt-4o-mini",
        iranAccessibleWithoutVpn = true
    ),
    OPENAI_CHATGPT(
        faLabel = "ChatGPT (OpenAI / رله)",
        defaultBaseUrl = "https://api.openai.com/v1",
        defaultModel = "gpt-4o",
        iranAccessibleWithoutVpn = false
    ),
    ANTHROPIC_CLAUDE(
        faLabel = "Claude (Anthropic / رله)",
        defaultBaseUrl = "https://api.anthropic.com/v1",
        defaultModel = "claude-sonnet-4-20250514",
        iranAccessibleWithoutVpn = false
    ),
    FIREBASE_GEMINI(
        faLabel = "Gemini مستقیم / Firebase (اختیاری)",
        defaultBaseUrl = "https://generativelanguage.googleapis.com",
        defaultModel = "gemini-4-hydrogen",
        iranAccessibleWithoutVpn = false
    );

    val usesExternalApi: Boolean
        get() = this != FIREBASE_GEMINI

    companion object {
        fun fromRaw(raw: String?): AiProvider =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: GAPGPT
    }
}

enum class ResponderMode(
    val faLabel: String,
    val shortFa: String,
    val descriptionFa: String
) {
    SERVER(
        faLabel = "سرور (پیش‌فرض)",
        shortFa = "سرور",
        descriptionFa = "سرور اصلی ربات بله پاسخ می‌دهد؛ Polling و پاسخ خودکار گوشی کاملاً خاموش می‌ماند."
    ),
    PHONE(
        faLabel = "گوشی (دستی)",
        shortFa = "گوشی",
        descriptionFa = "گوشی مستقیماً پیام‌های بله را دریافت و پاسخ می‌دهد. فقط زمانی روشن کنید که سرور خاموش باشد."
    ),
    AUTO_FAILOVER(
        faLabel = "خودکار (اضطراری ۳ دقیقه‌ای)",
        shortFa = "خودکار",
        descriptionFa = "در حالت عادی سرور پاسخ می‌دهد؛ فقط اگر اینترنت گوشی وصل باشد و سرور ۳ دقیقه پیاپی قطع بماند، گوشی موقتاً پاسخ می‌دهد."
    );

    companion object {
        fun fromRaw(raw: String?): ResponderMode =
            entries.firstOrNull { it.name.equals(raw?.trim(), ignoreCase = true) } ?: SERVER
    }
}

enum class ActiveResponderStatus {
    SERVER_ACTIVE,
    PHONE_MANUAL,
    PHONE_AUTO_FAILOVER,
    UNCONFIGURED
}

data class ActiveResponderBannerInfo(
    val status: ActiveResponderStatus,
    val titleFa: String,
    val subtitleFa: String
)

data class BotSettings(
    val botToken: String = "",
    val botUsername: String = "",
    val botDisplayName: String = "",
    val shopName: String = "بازویار",
    val paymentProviderToken: String = "",
    val defaultCardOrGateway: String = "",
    val cardNumber: String = "",
    val cardOwnerName: String = "",
    val snappPayUrl: String = "",
    val torobPayUrl: String = "",
    val digiPayUrl: String = "",
    val zarinpalMerchantId: String = "",
    val idpayApiKey: String = "",
    val zarinpalManualUrl: String = "",
    val idpayManualUrl: String = "",
    val baleWalletEnabled: Boolean = true,
    val snappPayEnabled: Boolean = true,
    val torobPayEnabled: Boolean = true,
    val digiPayEnabled: Boolean = true,
    val zarinpalEnabled: Boolean = true,
    val idpayEnabled: Boolean = true,
    val customLinkEnabled: Boolean = true,
    val cardToCardEnabled: Boolean = true,
    val welcomeMessage: String = "سلام! به فروشگاه محصولات چرم طبیعی خوش آمدید. برای دریافت کاتالوگ، مشاوره سایز یا لینک پرداخت پیام بدهید.",
    val aiAutoAssistEnabled: Boolean = true,
    val autoVoiceReplyEnabled: Boolean = true,
    val liveAutoPollingEnabled: Boolean = false,
    val customRulesEnabled: Boolean = true,
    val smartCatalogPhotoReplyEnabled: Boolean = true,
    val inlineButtonsEnabled: Boolean = true,
    val autoSendPaymentInfoEnabled: Boolean = true,
    val websiteApiUrl: String = "",
    val websiteApiKey: String = "",
    val websiteApiSecret: String = "",
    val productSourceChannels: String = "",
    val autoImportChannelProductsEnabled: Boolean = true,
    val geminiApiKey: String = "",
    val geminiApiBaseUrl: String = DEFAULT_GEMINI_BASE_URL,
    val aiPrimaryModel: String = "gemini-4-hydrogen",
    val aiImageModel: String = "",
    val aiThinkingLevel: String = com.example.ai.AiThinkingLevel.MEDIUM.name,
    val aiProvider: String = AiProvider.GAPGPT.name,
    val allowForeignAiFailover: Boolean = false,
    val gapGptApiKey: String = "",
    val gapGptBaseUrl: String = DEFAULT_GAPGPT_BASE_URL,
    val gapGptModel: String = DEFAULT_GAPGPT_MODEL,
    val ttsProvider: String = com.example.ai.TtsProvider.OPENAI_COMPATIBLE.name,
    val ttsModel: String = com.example.ai.TtsCatalog.DEFAULT_OPENAI_TTS_MODEL,
    val ttsVoiceName: String = com.example.ai.TtsCatalog.DEFAULT_OPENAI_VOICE,
    val ttsStyleInstruction: String = com.example.ai.TtsCatalog.DEFAULT_STYLE_INSTRUCTION,
    val ttsSpeed: Float = com.example.ai.TtsCatalog.DEFAULT_SPEED,
    val ttsAllowFallback: Boolean = false,
    val needsDiscoveryEnabled: Boolean = true,
    val needsDiscoveryMaxQuestions: Int = com.example.ai.NeedsDiscoverySettings.DEFAULT_MAX_QUESTIONS,
    val needsDiscoveryQuestionsJson: String = "",
    val followUpEnabled: Boolean = true,
    val followUpMaxCount: Int = com.example.crm.FollowUpSettings.DEFAULT_MAX_REMINDERS,
    val followUpIntervalsMinutesCsv: String = com.example.crm.FollowUpSettings.DEFAULT_INTERVALS_CSV,
    val birthdayReminderEnabled: Boolean = true,
    val birthdayReminderDaysBefore: Int = com.example.crm.FollowUpSettings.DEFAULT_BIRTHDAY_DAYS_BEFORE,
    val persistentKeyboardJson: String = "",
    val miniAppUrl: String = "",
    val broadcastRateLimitMs: Long = 500L,
    val channelPostButtonsJson: String = "",
    val autoPublishChannelProductsEnabled: Boolean = false,
    val publishTargetChannel: String = "",
    val botServerUrl: String = "",
    val serverAdminKey: String = "",
    val responderMode: String = ResponderMode.SERVER.name
) {
    val isConfigured: Boolean
        get() = botToken.isNotBlank()

    val isServerConfigured: Boolean
        get() = botServerUrl.isNotBlank() && serverAdminKey.isNotBlank()

    fun responderModeEnum(): ResponderMode = ResponderMode.fromRaw(responderMode)

    fun isPhonePollingPermitted(failoverActive: Boolean = false): Boolean {
        if (botToken.isBlank()) return false
        return when (responderModeEnum()) {
            ResponderMode.SERVER -> false
            ResponderMode.PHONE -> true
            ResponderMode.AUTO_FAILOVER -> failoverActive
        }
    }

    fun resolveActiveResponderBanner(failoverActive: Boolean = false): ActiveResponderBannerInfo {
        return when (responderModeEnum()) {
            ResponderMode.SERVER -> if (isServerConfigured) {
                ActiveResponderBannerInfo(
                    status = ActiveResponderStatus.SERVER_ACTIVE,
                    titleFa = "الان چه کسی پاسخ می‌دهد: سرور (پاسخ‌گوی اصلی)",
                    subtitleFa = "پاسخ‌گویی در بله با سرور است و گوشی مستقیم پیام‌های بله را نمی‌خواند."
                )
            } else {
                ActiveResponderBannerInfo(
                    status = ActiveResponderStatus.UNCONFIGURED,
                    titleFa = "پاسخ‌گو: حالت سرور (آدرس سرور تنظیم نشده)",
                    subtitleFa = "برای همگام‌سازی و پاسخ‌گویی سرور، آدرس https سرور و کلید مدیر را در تنظیمات وارد کنید."
                )
            }
            ResponderMode.PHONE -> ActiveResponderBannerInfo(
                status = ActiveResponderStatus.PHONE_MANUAL,
                titleFa = "الان چه کسی پاسخ می‌دهد: گوشی (دستی)",
                subtitleFa = "گوشی مستقیم پیام‌ها را پاسخ می‌دهد. اگر سرور هم روشن باشد احتمال پاسخ تکراری وجود دارد."
            )
            ResponderMode.AUTO_FAILOVER -> if (failoverActive && botToken.isNotBlank()) {
                ActiveResponderBannerInfo(
                    status = ActiveResponderStatus.PHONE_AUTO_FAILOVER,
                    titleFa = "الان چه کسی پاسخ می‌دهد: گوشی (پشتیبانی موقت قطع ۳ دقیقه‌ای سرور)",
                    subtitleFa = "سرور بیش از ۳ دقیقه در دسترس نبود؛ به محض وصل شدن سرور، گوشی متوقف و داده‌ها همگام می‌شوند."
                )
            } else {
                ActiveResponderBannerInfo(
                    status = ActiveResponderStatus.SERVER_ACTIVE,
                    titleFa = "الان چه کسی پاسخ می‌دهد: سرور (پشتیبانی خودکار ۳ دقیقه‌ای آماده)",
                    subtitleFa = "در حال عادی سرور پاسخ می‌دهد و گوشی فقط در قطع بیش از ۳ دقیقه سرور کمک می‌کند."
                )
            }
        }
    }

    fun aiProviderEnum(): AiProvider = AiProvider.fromRaw(aiProvider)

    fun aiThinkingLevelEnum(): com.example.ai.AiThinkingLevel =
        com.example.ai.AiThinkingLevel.fromRaw(aiThinkingLevel)

    fun ttsProviderEnum(): com.example.ai.TtsProvider = com.example.ai.TtsProvider.fromRaw(ttsProvider)

    fun ttsConfig(): com.example.ai.TtsConfig = com.example.ai.TtsConfig.fromSettings(this)

    fun needsDiscoverySettings(): com.example.ai.NeedsDiscoverySettings =
        com.example.ai.NeedsDiscoverySettings.fromSettings(this)

    fun followUpSettings(): com.example.crm.FollowUpSettings =
        com.example.crm.FollowUpSettings.fromSettings(this)

    fun persistentKeyboardConfig(): com.example.data.remote.PersistentKeyboardConfig =
        com.example.data.remote.PersistentKeyboardConfig.fromSettings(this)

    fun channelPostTemplateConfig(): com.example.data.remote.ChannelPostTemplateConfig =
        com.example.data.remote.ChannelPostTemplateConfig.fromSettings(this)

    fun activeAiModelLabel(): String = when (aiProviderEnum()) {
        AiProvider.FIREBASE_GEMINI -> aiPrimaryModel.ifBlank { AiProvider.FIREBASE_GEMINI.defaultModel }
        else -> gapGptModel.ifBlank { aiProviderEnum().defaultModel }
    }

    fun isAiReady(): Boolean = when (aiProviderEnum()) {
        AiProvider.FIREBASE_GEMINI -> true
        else -> gapGptApiKey.isNotBlank()
    }

    fun sourceChannelList(): List<String> = productSourceChannels
        .split(",", "،", "\n", " ")
        .map { raw ->
            raw.trim()
                .removePrefix("https://ble.ir/")
                .removePrefix("http://ble.ir/")
                .removePrefix("ble.ir/")
                .trimEnd('/')
        }
        .filter { it.isNotBlank() }
        .distinct()

    companion object {
        const val DEFAULT_GAPGPT_BASE_URL = "https://api.gapgpt.app/v1"
        const val DEFAULT_GAPGPT_MODEL = "gpt-4o"
        const val DEFAULT_GEMINI_BASE_URL = "https://generativelanguage.googleapis.com"
    }
}
