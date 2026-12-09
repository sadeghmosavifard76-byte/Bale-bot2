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
    val replySource: String = "" // "", "AUTO_RULE", "AI_AUTO", "SELLER_MANUAL", "VOICE"
)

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
    val messageId: Long
)

data class BaleUpdatesBatch(
    val messages: List<IncomingBaleMessage>,
    val callbackQueries: List<BaleCallbackQuery>,
    val nextOffset: Long?
)

data class BotSettings(
    val botToken: String = "",
    val botUsername: String = "",
    val botDisplayName: String = "",
    val shopName: String = "چرم‌سرای اصیل",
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
    val welcomeMessage: String = "سلام! به فروشگاه کیف، کفش و محصولات چرم طبیعی خوش آمدید. برای دریافت کاتالوگ، مشاوره سایز یا لینک پرداخت پیام بدهید.",
    val aiAutoAssistEnabled: Boolean = true,
    val autoVoiceReplyEnabled: Boolean = false,
    val liveAutoPollingEnabled: Boolean = false,
    val geminiApiKey: String = "",
    val aiPrimaryModel: String = "gemini-4-hydrogen",
    val broadcastRateLimitMs: Long = 500L
) {
    val isConfigured: Boolean
        get() = botToken.isNotBlank()
}
