package com.example.data.model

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
    val dateEpochSeconds: Long = 0L,
    val matchedRuleTitle: String? = null,
    val autoReplied: Boolean = false
)

data class BaleBotCommandSpec(
    val command: String,
    val description: String
)

data class BotSettings(
    val botToken: String = "",
    val botUsername: String = "",
    val botDisplayName: String = "",
    val shopName: String = "چرم‌سرای اصیل",
    val paymentProviderToken: String = "",
    val defaultCardOrGateway: String = "",
    val welcomeMessage: String = "سلام! به فروشگاه کیف، کفش و محصولات چرم طبیعی خوش آمدید. برای دریافت کاتالوگ، مشاوره سایز یا لینک پرداخت پیام بدهید.",
    val aiAutoAssistEnabled: Boolean = true
) {
    val isConfigured: Boolean
        get() = botToken.isNotBlank()
}
