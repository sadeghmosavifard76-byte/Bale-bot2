package com.example.util

import com.example.data.local.database.entities.AiKnowledgeEntity
import com.example.data.local.database.entities.AutoReplyRuleEntity
import com.example.data.local.database.entities.BotMessageEntity
import com.example.data.local.database.entities.BroadcastLogEntity
import com.example.data.local.database.entities.ContentDraftEntity
import com.example.data.local.database.entities.LeatherProductEntity
import com.example.data.local.database.entities.MessageTemplateEntity
import com.example.data.local.database.entities.PaymentLinkEntity
import com.example.data.local.database.entities.SavedChatEntity

data class BackupRestoreSummary(
    val restoredRecords: Int,
    val schemaVersion: Int
)

/**
 * Represents a single payment URL comparison shown to the manager before confirming a restore.
 */
data class BackupPaymentLinkPreviewItem(
    val labelFa: String,
    val currentUrl: String,
    val incomingUrl: String,
    val isFromSettings: Boolean = true
) {
    val hasChange: Boolean
        get() = currentUrl != incomingUrl
}

/**
 * Validated, immutable snapshot of changes that will be applied if the manager confirms restore.
 */
@ConsistentCopyVisibility
data class BackupRestorePreview internal constructor(
    val schemaVersion: Int,
    val exportedAtEpochMs: Long?,
    val currentShopName: String,
    val incomingShopName: String?,
    val settingsPaymentLinks: List<BackupPaymentLinkPreviewItem>,
    val tablePaymentLinks: List<BackupPaymentLinkPreviewItem>,
    val recordCountsBySection: Map<String, Int>,
    val totalRecords: Int,
    internal val payload: ValidatedBackupPayload
) {
    val effectiveShopNameAfterRestore: String
        get() = incomingShopName?.takeIf { it.isNotBlank() } ?: currentShopName

    val shopNameWillChange: Boolean
        get() = !incomingShopName.isNullOrBlank() && incomingShopName.trim() != currentShopName.trim()

    val allPaymentLinks: List<BackupPaymentLinkPreviewItem>
        get() = settingsPaymentLinks + tablePaymentLinks
}

internal data class ValidatedBackupSettings(
    val shopName: String,
    val welcomeMessage: String,
    val defaultGateway: String,
    val snappPayUrl: String,
    val torobPayUrl: String,
    val digiPayUrl: String,
    val aiAutoAssist: Boolean,
    val autoVoiceReply: Boolean
)

internal data class ValidatedBackupPayload(
    val schemaVersion: Int,
    val settings: ValidatedBackupSettings?,
    val botMessages: List<BotMessageEntity>,
    val savedChats: List<SavedChatEntity>,
    val autoReplyRules: List<AutoReplyRuleEntity>,
    val leatherProducts: List<LeatherProductEntity>,
    val paymentLinks: List<PaymentLinkEntity>,
    val broadcastLogs: List<BroadcastLogEntity>,
    val messageTemplates: List<MessageTemplateEntity>,
    val aiKnowledge: List<AiKnowledgeEntity>,
    val contentDrafts: List<ContentDraftEntity>
) {
    val totalRecords: Int
        get() = botMessages.size +
            savedChats.size +
            autoReplyRules.size +
            leatherProducts.size +
            paymentLinks.size +
            broadcastLogs.size +
            messageTemplates.size +
            aiKnowledge.size +
            contentDrafts.size
}
