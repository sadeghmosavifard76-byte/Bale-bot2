package com.example.service

import android.content.Context
import android.net.Uri
import android.util.Log
import com.example.BuildConfig
import com.example.ai.TtsCatalog
import com.example.ai.TtsConfig
import com.example.ai.TtsProvider
import com.example.data.local.BotPreferencesRepository
import com.example.data.local.GroupAdminEntry
import com.example.data.local.GroupBotMode
import com.example.data.local.GroupManagementStore
import com.example.data.local.KnowledgeBaseStore
import com.example.data.local.database.CharmYarDatabase
import com.example.data.local.database.entities.AutoReplyRuleEntity
import com.example.data.local.database.entities.BotMessageEntity
import com.example.data.local.database.entities.BroadcastLogEntity
import com.example.data.local.database.entities.CrmCustomerMetaEntity
import com.example.data.local.database.entities.CustomerEntity
import com.example.data.local.database.entities.FollowUpScheduleEntity
import com.example.data.local.database.entities.KnowledgeFolderEntity
import com.example.data.local.database.entities.KnowledgeItemEntity
import com.example.data.local.database.entities.LeatherProductEntity
import com.example.data.local.database.entities.MessageTemplateEntity
import com.example.data.local.database.entities.OrderEntity
import com.example.data.local.database.entities.PaymentLinkEntity
import com.example.data.local.database.entities.SavedChatEntity
import com.example.data.local.database.entities.SyncConflictEntity
import com.example.data.local.database.entities.SyncIdMapEntity
import com.example.data.local.database.entities.SyncOutboxEntity
import com.example.data.local.database.entities.SyncStateEntity
import com.example.data.model.AutoReplyRule
import com.example.data.model.BotSettings
import com.example.data.model.BroadcastCampaign
import com.example.data.model.GatewayType
import com.example.data.model.IncomingBaleMessage
import com.example.data.model.LeatherProduct
import com.example.data.model.MessageTemplate
import com.example.data.model.PaymentLink
import com.example.data.model.PaymentStatus
import com.example.data.model.ResponderMode
import com.example.data.remote.BaleFileReference
import com.example.data.remote.BotServerApiClient
import com.example.data.remote.BotServerApiException
import com.example.data.remote.KnowledgeSyncPayload
import com.example.data.remote.ServerBroadcastCreateRequest
import com.example.data.remote.ServerBroadcastStatusDto
import com.example.data.remote.ServerHealthResult
import com.example.data.remote.ServerMessageSendRequest
import com.example.data.remote.ServerMessageSendResult
import com.example.data.remote.SyncChangeDto
import com.example.data.remote.SyncPushOpDto
import com.example.util.SecretMasker
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

private const val TAG = "ServerSyncCoordinator"

object SyncCollection {
    const val PRODUCTS = "products"
    const val KNOWLEDGE = "knowledge"
    const val SALES_SETTINGS = "sales_settings"
    const val VOICE_SETTINGS = "voice_settings"
    const val PAYMENT_METHODS = "payment_methods"
    const val TEMPLATES = "templates"
    const val AUTO_RULES = "auto_rules"
    const val CUSTOMERS = "customers"
    const val MESSAGES = "messages"
    const val ORDERS = "orders"
    const val FOLLOWUPS = "followups"
    const val BROADCASTS = "broadcasts"
    const val CHANNELS = "channels"

    fun faLabel(collection: String): String = when (collection) {
        PRODUCTS -> "محصولات"
        KNOWLEDGE -> "دانش و پوشه‌ها"
        SALES_SETTINGS -> "تنظیمات فروش"
        VOICE_SETTINGS -> "تنظیمات صدا"
        PAYMENT_METHODS -> "روش‌های پرداخت"
        TEMPLATES -> "قالب‌های پیام"
        AUTO_RULES -> "قوانین پاسخ خودکار"
        CUSTOMERS -> "مشتریان (CRM)"
        MESSAGES -> "پیام‌ها"
        ORDERS -> "سفارش‌ها"
        FOLLOWUPS -> "پیگیری‌ها"
        BROADCASTS -> "ارسال گروهی"
        CHANNELS -> "کانال‌ها و گروه‌ها"
        else -> collection
    }
}

data class SyncRunSummary(
    val ok: Boolean,
    val pushedCount: Int = 0,
    val pulledCount: Int = 0,
    val conflictCount: Int = 0,
    val errorCount: Int = 0,
    val legacyFallbackUsed: Boolean = false,
    val missingFeatures: List<String> = emptyList(),
    val summaryFa: String
)

sealed interface ServerMessageDispatchOutcome {
    data class Sent(val result: ServerMessageSendResult) : ServerMessageDispatchOutcome
    data class FeatureUnsupported(val feature: String, val messageFa: String) : ServerMessageDispatchOutcome
    data class Failed(val messageFa: String) : ServerMessageDispatchOutcome
}

sealed interface ServerBroadcastDispatchOutcome {
    data class Dispatched(val status: ServerBroadcastStatusDto) : ServerBroadcastDispatchOutcome
    data class FeatureUnsupported(val feature: String, val messageFa: String) : ServerBroadcastDispatchOutcome
    data class Failed(val messageFa: String) : ServerBroadcastDispatchOutcome
}

/**
 * Orchestrates durable Room-backed two-way cursor sync, media upload/download, health/feature detection,
 * conflict tracking (zero silent overwrites), and emergency 3-minute responder failover coordination.
 */
class ServerSyncCoordinator(
    private val appContext: Context,
    private val database: CharmYarDatabase,
    private val apiClient: BotServerApiClient,
    private val preferencesRepository: BotPreferencesRepository,
    private val knowledgeBaseStore: KnowledgeBaseStore,
    private val groupManagementStore: GroupManagementStore,
    private val legacyKnowledgeCoordinator: KnowledgeServerSyncCoordinator? = null,
    private val isOnlineProvider: () -> Boolean = { true },
    private val clockMs: () -> Long = { System.currentTimeMillis() }
) {
    private val syncMutex = Mutex()
    private val outboxDao = database.syncOutboxDao()
    private val stateDao = database.syncStateDao()
    private val conflictDao = database.syncConflictDao()
    private val idMapDao = database.syncIdMapDao()

    private val _isSyncing = MutableStateFlow(false)
    val isSyncing: StateFlow<Boolean> = _isSyncing.asStateFlow()

    fun observeSyncState(): Flow<SyncStateEntity?> = stateDao.observeSingleton()
    fun observePendingCount(): Flow<Int> = outboxDao.observePendingCount()
    fun observeOutbox(): Flow<List<SyncOutboxEntity>> = outboxDao.observeAll()
    fun observeUnresolvedConflicts(): Flow<List<SyncConflictEntity>> = conflictDao.observeUnresolved()
    fun observeUnresolvedConflictCount(): Flow<Int> = conflictDao.observeUnresolvedCount()

    suspend fun currentState(): SyncStateEntity = stateDao.getSingleton() ?: SyncStateEntity()

    suspend fun refreshHealth(
        settingsOverride: BotSettings? = null
    ): Result<ServerHealthResult> {
        val settings = settingsOverride
            ?: preferencesRepository.settingsFlow.firstOrNull()
            ?: BotSettings()
        val now = clockMs()
        val current = currentState()

        if (!settings.isServerConfigured) {
            val updated = current.copy(
                lastHealthCheckEpochMs = now,
                serverReachable = false,
                botRunning = null,
                phoneFailoverActive = false,
                lastSyncErrorFa = "آدرس HTTPS سرور و کلید مدیر در تنظیمات وارد نشده است."
            )
            stateDao.upsert(updated)
            return Result.failure(
                BotServerApiException(null, false, "آدرس سرور یا کلید مدیر وارد نشده است.")
            )
        }

        if (!isOnlineProvider()) {
            // Do NOT count offline phone state as server outage for AUTO_FAILOVER.
            val updated = current.copy(
                lastHealthCheckEpochMs = now,
                serverReachable = false,
                phoneFailoverActive = false,
                lastSyncErrorFa = "اینترنت گوشی قطع است؛ تغییرات در صف ماندند و پس از اتصال ارسال می‌شوند."
            )
            stateDao.upsert(updated)
            return Result.failure(
                BotServerApiException(null, true, "اینترنت گوشی قطع است.")
            )
        }

        val healthRes = apiClient.testHealth(settings.botServerUrl, settings.serverAdminKey)
        return healthRes.fold(
            onSuccess = { health ->
                val featuresCsv = health.features.sorted().joinToString(",")
                stateDao.upsert(
                    current.copy(
                        lastHealthCheckEpochMs = now,
                        serverVersion = health.version,
                        healthFeaturesCsv = featuresCsv,
                        botRunning = health.botRunning,
                        serverReachable = true,
                        consecutiveHealthFailures = 0,
                        firstHealthFailureEpochMs = 0L,
                        phoneFailoverActive = false,
                        lastSyncErrorFa = if (health.hasFeature("sync")) "" else current.lastSyncErrorFa
                    )
                )
                Result.success(health)
            },
            onFailure = { err ->
                val safeMsg = SecretMasker.safeMessage(err, "سرور پاسخ نداد.")
                val newFailCount = current.consecutiveHealthFailures + 1
                val firstFail = if (current.firstHealthFailureEpochMs > 0L) {
                    current.firstHealthFailureEpochMs
                } else {
                    now
                }
                val elapsedMs = now - firstFail
                val failoverAllowed = settings.responderModeEnum() == ResponderMode.AUTO_FAILOVER &&
                    isOnlineProvider() &&
                    settings.botToken.isNotBlank() &&
                    elapsedMs >= FAILOVER_CONTINUOUS_OUTAGE_MS
                stateDao.upsert(
                    current.copy(
                        lastHealthCheckEpochMs = now,
                        serverReachable = false,
                        botRunning = null,
                        consecutiveHealthFailures = newFailCount,
                        firstHealthFailureEpochMs = firstFail,
                        phoneFailoverActive = failoverAllowed,
                        lastSyncErrorFa = "$safeMsg راه‌حل: اتصال سرور و وضعیت سرویس را بررسی کنید."
                    )
                )
                Result.failure(err)
            }
        )
    }

    suspend fun getOrCreateUuid(collection: String, localId: String): String {
        val cleanCol = collection.trim()
        val cleanLocal = localId.trim()
        require(cleanCol.isNotBlank() && cleanLocal.isNotBlank())
        val composite = SyncIdMapEntity.key(cleanCol, cleanLocal)
        idMapDao.getByCompositeKey(composite)?.let { return it.uuid }

        val canonicalUuid = parseUuidOrNull(cleanLocal) ?: UUID.randomUUID().toString().lowercase()
        idMapDao.upsert(
            SyncIdMapEntity(
                compositeKey = composite,
                collection = cleanCol,
                localId = cleanLocal,
                uuid = canonicalUuid,
                serverUpdatedAt = "",
                createdAtEpochMs = clockMs()
            )
        )
        return canonicalUuid
    }

    // ── Outbox Enqueue Helpers (All 13 Collections) ────────────────────────────────────────────

    suspend fun enqueueProductUpsert(product: LeatherProduct) {
        if (product.id.isBlank()) return
        val json = JSONObject().apply {
            put("title", product.title.trim())
            put("category", product.categoryEnum().name)
            put("leatherType", product.leatherTypeEnum().name)
            put("priceToman", product.priceToman.coerceAtLeast(0L))
            put("stockCount", product.stockCount.coerceAtLeast(0L))
            put("sizes", product.sizes.trim())
            put("colors", product.colors.trim())
            put("description", product.description.trim())
            val safeImg = BaleFileReference.stripTokenToFilePath(product.imageUrl)
            val isLocalFile = safeImg != null && (safeImg.startsWith("file://") || safeImg.startsWith("content://") || File(safeImg).exists())
            put("imageUrl", if (isLocalFile) JSONObject.NULL else (safeImg ?: JSONObject.NULL))
            put("paymentUrl", product.paymentUrl?.trim()?.takeIf { it.isNotBlank() && !BaleFileReference.containsBotToken(it) } ?: JSONObject.NULL)
            put("featured", product.featured)
            put("createdAt", KnowledgeSyncPayload.formatIso8601Utc(product.createdAt?.toDate()?.time ?: clockMs()))
        }
        val localMedia = product.imageUrl?.trim().orEmpty().takeIf {
            it.startsWith("file://") || it.startsWith("content://") || (it.isNotBlank() && File(it).exists())
        }.orEmpty()
        enqueuePut(SyncCollection.PRODUCTS, product.id, json, localMediaPath = localMedia)
    }

    suspend fun enqueueProductDelete(productId: String) {
        if (productId.isBlank()) return
        enqueueDelete(SyncCollection.PRODUCTS, productId)
    }

    suspend fun enqueueKnowledgeFolderUpsert(folder: KnowledgeFolderEntity) {
        val json = JSONObject().apply {
            put("kind", "folder")
            put("name", folder.name.trim())
            put("slug", folder.slug.trim())
            put("description", folder.description.trim())
            put("isSystem", folder.isSystem)
            put("sortOrder", folder.sortOrder)
        }
        enqueuePut(SyncCollection.KNOWLEDGE, folder.id, json)
    }

    suspend fun enqueueKnowledgeItemUpsert(item: KnowledgeItemEntity, folderSlug: String = "") {
        val resolvedSlug = folderSlug.ifBlank {
            knowledgeBaseStore.getAllFoldersOnce().firstOrNull { it.id == item.folderId }?.slug.orEmpty()
        }
        val json = JSONObject().apply {
            put("kind", "item")
            put("folderId", item.folderId)
            put("folderSlug", resolvedSlug)
            put("title", item.title.trim())
            put("content", item.content.trim())
            put("keywords", item.keywords.trim())
            put("sourceType", item.sourceType)
            put("version", item.version)
            put("enabled", item.enabled)
            put("createdAt", KnowledgeSyncPayload.formatIso8601Utc(item.createdAtEpochMs))
        }
        enqueuePut(SyncCollection.KNOWLEDGE, item.id, json)
    }

    suspend fun enqueueKnowledgeItemDelete(itemId: String) {
        if (itemId.isBlank()) return
        enqueueDelete(SyncCollection.KNOWLEDGE, itemId)
    }

    /** Enqueues non-secret sales, voice, payment, and channel singletons whenever settings change. */
    suspend fun enqueueSettingsCollections(settings: BotSettings) {
        val salesJson = JSONObject().apply {
            put("shopName", settings.shopName.trim())
            put("welcomeMessage", settings.welcomeMessage.trim())
            put("botUsername", settings.botUsername.trim())
            put("botDisplayName", settings.botDisplayName.trim())
            put("responderMode", settings.responderModeEnum().name)
            put("aiAutoAssistEnabled", settings.aiAutoAssistEnabled)
            put("customRulesEnabled", settings.customRulesEnabled)
            put("smartCatalogPhotoReplyEnabled", settings.smartCatalogPhotoReplyEnabled)
            put("inlineButtonsEnabled", settings.inlineButtonsEnabled)
            put("autoSendPaymentInfoEnabled", settings.autoSendPaymentInfoEnabled)
            put("needsDiscoveryEnabled", settings.needsDiscoveryEnabled)
            put("needsDiscoveryMaxQuestions", settings.needsDiscoveryMaxQuestions)
            put("needsDiscoveryQuestionsJson", settings.needsDiscoveryQuestionsJson)
            put("persistentKeyboardJson", settings.persistentKeyboardJson)
            put("followUpEnabled", settings.followUpEnabled)
            put("followUpMaxCount", settings.followUpMaxCount)
            put("followUpIntervalsMinutesCsv", settings.followUpIntervalsMinutesCsv)
            put("birthdayReminderEnabled", settings.birthdayReminderEnabled)
            put("birthdayReminderDaysBefore", settings.birthdayReminderDaysBefore)
        }
        enqueuePut(SyncCollection.SALES_SETTINGS, "default", salesJson)

        val voiceJson = JSONObject().apply {
            put("autoVoiceReplyEnabled", settings.autoVoiceReplyEnabled)
            put("ttsProvider", settings.ttsProviderEnum().name)
            put("ttsModel", settings.ttsModel.trim())
            put("ttsVoiceName", settings.ttsVoiceName.trim())
            put("ttsStyleInstruction", settings.ttsStyleInstruction.trim())
            put("ttsSpeed", settings.ttsSpeed.toDouble())
            put("ttsAllowFallback", settings.ttsAllowFallback)
        }
        enqueuePut(SyncCollection.VOICE_SETTINGS, "default", voiceJson)

        // Card-to-card display fields (cardNumber, cardOwnerName) sync optionally as strings.
        // Zero secrets: NEVER include botToken, serverAdminKey, geminiApiKey, gapGptApiKey,
        // websiteApiKey, websiteApiSecret, paymentProviderToken, zarinpalMerchantId, idpayApiKey!
        val paymentConfigJson = JSONObject().apply {
            put("kind", "config")
            put("cardNumber", settings.cardNumber.trim())
            put("cardOwnerName", settings.cardOwnerName.trim())
            put("defaultCardOrGateway", SecretMasker.sanitizeText(settings.defaultCardOrGateway.trim()))
            put("baleWalletEnabled", settings.baleWalletEnabled)
            put("snappPayEnabled", settings.snappPayEnabled)
            put("torobPayEnabled", settings.torobPayEnabled)
            put("digiPayEnabled", settings.digiPayEnabled)
            put("zarinpalEnabled", settings.zarinpalEnabled)
            put("idpayEnabled", settings.idpayEnabled)
            put("customLinkEnabled", settings.customLinkEnabled)
            put("cardToCardEnabled", settings.cardToCardEnabled)
            put("snappPayUrl", settings.snappPayUrl.trim())
            put("torobPayUrl", settings.torobPayUrl.trim())
            put("digiPayUrl", settings.digiPayUrl.trim())
            put("zarinpalManualUrl", settings.zarinpalManualUrl.trim())
            put("idpayManualUrl", settings.idpayManualUrl.trim())
        }
        enqueuePut(SyncCollection.PAYMENT_METHODS, "payment_config_default", paymentConfigJson)

        val channelConfigJson = JSONObject().apply {
            put("kind", "channel_config")
            put("productSourceChannels", settings.productSourceChannels.trim())
            put("autoImportChannelProductsEnabled", settings.autoImportChannelProductsEnabled)
            put("publishTargetChannel", settings.publishTargetChannel.trim())
            put("autoPublishChannelProductsEnabled", settings.autoPublishChannelProductsEnabled)
            put("channelPostButtonsJson", settings.channelPostButtonsJson.trim())
        }
        enqueuePut(SyncCollection.CHANNELS, "channel_config_default", channelConfigJson)
    }

    suspend fun enqueuePaymentLinkUpsert(link: PaymentLink) {
        if (link.id.isBlank()) return
        val json = JSONObject().apply {
            put("kind", "payment_link")
            put("title", link.title.trim())
            put("customerName", link.customerName.trim())
            put("customerChatId", link.customerChatId.trim())
            put("productName", link.productName.trim())
            put("amountToman", link.amountToman.coerceAtLeast(0L))
            put("gatewayType", link.gatewayEnum().name)
            put("url", SecretMasker.sanitizeText(link.url.trim()))
            put("trackingCode", link.trackingCode.trim())
            put("status", link.statusEnum().name)
        }
        enqueuePut(SyncCollection.PAYMENT_METHODS, link.id, json)
    }

    suspend fun enqueuePaymentLinkDelete(linkId: String) {
        if (linkId.isBlank()) return
        enqueueDelete(SyncCollection.PAYMENT_METHODS, linkId)
    }

    suspend fun enqueueTemplateUpsert(template: MessageTemplate) {
        if (template.id.isBlank()) return
        val json = JSONObject().apply {
            put("title", template.title.trim())
            put("category", template.category.trim())
            put("body", template.body.trim())
        }
        enqueuePut(SyncCollection.TEMPLATES, template.id, json)
    }

    suspend fun enqueueTemplateDelete(templateId: String) {
        if (templateId.isBlank()) return
        enqueueDelete(SyncCollection.TEMPLATES, templateId)
    }

    suspend fun enqueueAutoRuleUpsert(rule: AutoReplyRule) {
        if (rule.id.isBlank()) return
        val safePhoto = BaleFileReference.stripTokenToFilePath(rule.photoUrl)
        val isLocalMedia = safePhoto != null && (safePhoto.startsWith("file://") || safePhoto.startsWith("content://") || File(safePhoto).exists())
        val json = JSONObject().apply {
            put("title", rule.title.trim())
            put("keywords", rule.keywords.trim())
            put("matchType", rule.matchTypeEnum().name)
            put("category", rule.categoryEnum().name)
            put("replyText", rule.replyText.trim())
            put("paymentLink", rule.paymentLink?.trim()?.takeIf { it.isNotBlank() && !BaleFileReference.containsBotToken(it) } ?: JSONObject.NULL)
            put("photoUrl", if (isLocalMedia) JSONObject.NULL else (safePhoto ?: JSONObject.NULL))
            put("active", rule.active)
            put("triggerCount", rule.triggerCount)
        }
        enqueuePut(
            collection = SyncCollection.AUTO_RULES,
            localId = rule.id,
            payload = json,
            localMediaPath = if (isLocalMedia) safePhoto.orEmpty() else ""
        )
    }

    suspend fun enqueueAutoRuleDelete(ruleId: String) {
        if (ruleId.isBlank()) return
        enqueueDelete(SyncCollection.AUTO_RULES, ruleId)
    }

    suspend fun enqueueCustomerUpsert(
        customer: CustomerEntity,
        meta: CrmCustomerMetaEntity? = null,
        segment: String = "GENERAL"
    ) {
        if (customer.chatId.isBlank()) return
        // NEVER include mobileEncrypted, landlineEncrypted, primaryAddressEncrypted, or savedAddressesEncrypted
        val json = JSONObject().apply {
            put("chatId", customer.chatId)
            put("customerCode", customer.customerCode)
            put("fullName", customer.fullName)
            put("baleUsername", customer.baleUsername)
            put("segment", segment)
            put("funnelStage", meta?.funnelStage ?: CrmCustomerMetaEntity.STAGE_NEW_LEAD)
            put("hotnessScore", meta?.hotnessScore ?: 10)
            put("viewedProductsJson", meta?.viewedProductsJson ?: "[]")
            put("managerNotes", meta?.managerNotes ?: "")
            put("birthdayOptIn", meta?.birthdayOptIn ?: false)
            put("birthDateJalali", customer.birthDateJalali)
            put("leatherPreference", customer.leatherPreference)
        }
        enqueuePut(SyncCollection.CUSTOMERS, customer.chatId, json)
    }

    suspend fun enqueueMessageUpsert(msg: IncomingBaleMessage) {
        val msgEntity = BotMessageEntity.fromDomain(msg)
        val json = JSONObject().apply {
            put("messageKey", msgEntity.messageKey)
            put("updateId", msgEntity.updateId)
            put("messageId", msgEntity.messageId)
            put("chatId", msgEntity.chatId)
            put("senderName", msgEntity.senderName)
            put("senderUsername", msgEntity.senderUsername)
            put("text", msgEntity.text)
            put("photoFileId", msgEntity.photoFileId ?: JSONObject.NULL)
            put("voiceFileId", msgEntity.voiceFileId ?: JSONObject.NULL)
            put("voiceDurationSec", msgEntity.voiceDurationSec)
            put("dateEpochSeconds", msgEntity.dateEpochSeconds)
            put("matchedRuleTitle", msgEntity.matchedRuleTitle ?: JSONObject.NULL)
            put("autoReplied", msgEntity.autoReplied)
            put("fromSeller", msgEntity.fromSeller)
            put("replySource", msgEntity.replySource)
        }
        enqueuePut(SyncCollection.MESSAGES, msgEntity.messageKey, json)
    }

    suspend fun enqueueOrderUpsert(order: OrderEntity) {
        if (order.id.isBlank()) return
        // NEVER include encrypted Keystore blobs over sync
        val json = JSONObject().apply {
            put("orderCode", order.orderCode)
            put("chatId", order.chatId)
            put("customerCode", order.customerCode)
            put("customerName", order.customerName)
            put("productId", order.productId)
            put("productTitle", order.productTitle)
            put("selectedColor", order.selectedColor)
            put("selectedSize", order.selectedSize)
            put("quantity", order.quantity)
            put("unitPriceToman", order.unitPriceToman)
            put("totalPriceToman", order.totalPriceToman)
            put("paymentGateway", order.paymentGateway)
            put("trackingCode", order.trackingCode)
            put("status", order.status)
            put("deliveryNote", SecretMasker.sanitizeForLog(order.deliveryNote))
            put("createdAt", KnowledgeSyncPayload.formatIso8601Utc(order.createdAtEpochMs))
        }
        enqueuePut(SyncCollection.ORDERS, order.id, json)
    }

    suspend fun enqueueFollowUpUpsert(schedule: FollowUpScheduleEntity) {
        if (schedule.chatId.isBlank()) return
        val json = JSONObject().apply {
            put("chatId", schedule.chatId)
            put("customerCode", schedule.customerCode)
            put("customerName", schedule.customerName)
            put("status", schedule.status)
            put("stepIndex", schedule.stepIndex)
            put("sentCount", schedule.sentCount)
            put("lastBotReplyEpochMs", schedule.lastBotReplyEpochMs)
            put("nextDueEpochMs", schedule.nextDueEpochMs)
            put("lastSentText", schedule.lastSentText)
            put("previousMessagesJson", schedule.previousMessagesJson)
            put("productContext", schedule.productContext)
        }
        enqueuePut(SyncCollection.FOLLOWUPS, schedule.chatId, json)
    }

    suspend fun enqueueBroadcastUpsert(campaign: BroadcastCampaign) {
        if (campaign.id.isBlank()) return
        val json = JSONObject().apply {
            put("title", campaign.title.trim())
            put("messageText", campaign.messageText.trim())
            put("category", campaign.category.trim())
            put("hasPhoto", campaign.hasPhoto)
            put("photoLabel", campaign.photoLabel.trim())
            put("paymentUrl", campaign.paymentUrl.trim())
            put("recipientCount", campaign.recipientCount)
            put("deliveredCount", campaign.deliveredCount)
            put("failedCount", campaign.failedCount)
            put("status", campaign.statusEnum().name)
            put("createdAt", KnowledgeSyncPayload.formatIso8601Utc(campaign.createdAt?.toDate()?.time ?: clockMs()))
        }
        enqueuePut(SyncCollection.BROADCASTS, campaign.id, json)
    }

    suspend fun enqueueGroupConfigsSync() {
        val adminsArr = JSONArray().apply {
            groupManagementStore.admins.value.forEach { a ->
                put(
                    JSONObject()
                        .put("id", a.id)
                        .put("identifier", a.identifier)
                        .put("displayName", a.displayName)
                )
            }
        }
        for (g in groupManagementStore.groups.value) {
            val json = JSONObject().apply {
                put("kind", "group_config")
                put("chatId", g.chatId)
                put("chatTitle", g.chatTitle)
                put("chatType", g.chatType)
                put("mode", g.mode.name)
                put("isAuthorizedTeamGroup", g.isAuthorizedTeamGroup)
                put("conversationLearningEnabled", g.conversationLearningEnabled)
                put("admins", adminsArr)
            }
            enqueuePut(SyncCollection.CHANNELS, "group_${g.chatId}", json)
        }
    }

    suspend fun enqueuePut(
        collection: String,
        localId: String,
        payload: JSONObject,
        baseUpdatedAtOverride: String? = null,
        localMediaPath: String = ""
    ): SyncOutboxEntity {
        val now = clockMs()
        val uuid = getOrCreateUuid(collection, localId)
        val composite = SyncIdMapEntity.key(collection, localId)
        val baseUpdatedAt = baseUpdatedAtOverride
            ?: idMapDao.getByCompositeKey(composite)?.serverUpdatedAt.orEmpty()

        // Collapse older un-sent ops for the same record so we send the latest state with a fresh opId
        outboxDao.deleteByRecord(collection, localId)

        val entity = SyncOutboxEntity(
            opId = UUID.randomUUID().toString().lowercase(),
            collection = collection,
            recordUuid = uuid,
            localId = localId,
            op = SyncOutboxEntity.OP_PUT,
            baseUpdatedAt = baseUpdatedAt,
            payloadJson = payload.toString(),
            localMediaPath = localMediaPath,
            status = SyncOutboxEntity.STATUS_PENDING,
            attempts = 0,
            lastErrorFa = "",
            createdAtEpochMs = now,
            updatedAtEpochMs = now
        )
        outboxDao.upsert(entity)
        return entity
    }

    suspend fun enqueueDelete(collection: String, localId: String): SyncOutboxEntity {
        val now = clockMs()
        val uuid = getOrCreateUuid(collection, localId)
        val composite = SyncIdMapEntity.key(collection, localId)
        val baseUpdatedAt = idMapDao.getByCompositeKey(composite)?.serverUpdatedAt.orEmpty()

        outboxDao.deleteByRecord(collection, localId)

        val entity = SyncOutboxEntity(
            opId = UUID.randomUUID().toString().lowercase(),
            collection = collection,
            recordUuid = uuid,
            localId = localId,
            op = SyncOutboxEntity.OP_DELETE,
            baseUpdatedAt = baseUpdatedAt,
            payloadJson = "{}",
            status = SyncOutboxEntity.STATUS_PENDING,
            attempts = 0,
            lastErrorFa = "",
            createdAtEpochMs = now,
            updatedAtEpochMs = now
        )
        outboxDao.upsert(entity)
        return entity
    }

    /** Enqueues a complete snapshot of all 13 collections from Room/DataStore into sync_outbox, then syncs. */
    suspend fun enqueueFullSnapshotAndSync(settingsOverride: BotSettings? = null): SyncRunSummary {
        val settings = settingsOverride ?: preferencesRepository.settingsFlow.firstOrNull() ?: BotSettings()
        database.leatherProductDao().getAllOnce().forEach { enqueueProductUpsert(it.toDomain()) }
        knowledgeBaseStore.getAllFoldersOnce().forEach { enqueueKnowledgeFolderUpsert(it) }
        val folderSlugs = knowledgeBaseStore.getAllFoldersOnce().associateBy { it.id }
        knowledgeBaseStore.getAllItemsOnce().forEach { item ->
            enqueueKnowledgeItemUpsert(item, folderSlugs[item.folderId]?.slug.orEmpty())
        }
        enqueueSettingsCollections(settings)
        database.paymentLinkDao().getAllOnce().forEach { enqueuePaymentLinkUpsert(it.toDomain()) }
        database.messageTemplateDao().getAllOnce().forEach { enqueueTemplateUpsert(it.toDomain()) }
        database.autoReplyRuleDao().getAllOnce().forEach { enqueueAutoRuleUpsert(it.toDomain()) }

        val crmMeta = database.crmCustomerMetaDao().getAllOnce().associateBy { it.chatId }
        val savedChats = database.savedChatDao().getAllOnce().associateBy { it.chatId }
        database.customerDao().getAllOnce().forEach { cust ->
            enqueueCustomerUpsert(
                customer = cust,
                meta = crmMeta[cust.chatId],
                segment = savedChats[cust.chatId]?.segment ?: "GENERAL"
            )
        }
        database.botMessageDao().getAllMessagesOnce().take(200).forEach { enqueueMessageUpsert(it.toDomain()) }
        database.orderDao().getAllOnce().forEach { enqueueOrderUpsert(it) }
        database.followUpScheduleDao().getAllOnce().forEach { enqueueFollowUpUpsert(it) }
        database.broadcastLogDao().getAllOnce().forEach { enqueueBroadcastUpsert(it.toDomain()) }
        enqueueGroupConfigsSync()

        return syncNow(settingsOverride = settings)
    }

    /**
     * Full two-way sync pass:
     * 1. Check `/api/health` + feature flags (`sync`, `media`, `send`, `voice`, `broadcast`).
     * 2. If `"sync"` is NOT supported by server -> leave outbox safely queued, mark feature note,
     *    and run legacy `/api/knowledge` flush if available.
     * 3. Otherwise upload any pending local media (`POST /api/media`), push outbox (`POST /api/sync`),
     *    create `SyncConflictEntity` on conflicts without silent overwrite, then pull delta (`GET /api/sync`).
     */
    suspend fun syncNow(settingsOverride: BotSettings? = null): SyncRunSummary = syncMutex.withLock {
        val settings = settingsOverride ?: preferencesRepository.settingsFlow.firstOrNull() ?: BotSettings()
        if (!settings.isServerConfigured) {
            return@withLock SyncRunSummary(
                ok = false,
                summaryFa = "اتصال به سرور تنظیم نشده است. آدرس https سرور و کلید مدیر را در تنظیمات وارد کنید."
            )
        }
        if (!isOnlineProvider()) {
            val pending = outboxDao.getAllOnce().size
            stateDao.upsert(
                currentState().copy(
                    serverReachable = false,
                    lastSyncErrorFa = "اینترنت گوشی قطع است؛ $pending تغییر در صف ذخیره شد و بعد از اتصال ارسال می‌شود."
                )
            )
            return@withLock SyncRunSummary(
                ok = false,
                summaryFa = "اینترنت قطع است؛ $pending مورد در صف ماند."
            )
        }

        _isSyncing.value = true
        try {
            val health = refreshHealth(settings).getOrElse { err ->
                val msg = SecretMasker.safeMessage(err, "خطا در برقراری ارتباط با سرور.")
                return@withLock SyncRunSummary(ok = false, summaryFa = "$msg راه‌حل: آدرس سرور و کلید مدیر را بررسی کنید.")
            }

            val missing = REQUIRED_HEALTH_FEATURES.filterNot { health.hasFeature(it) }

            if (!health.hasFeature("sync")) {
                // Keep legacy /api/knowledge active until server implements "sync"
                val legacyRes = legacyKnowledgeCoordinator?.flushPendingQueue()
                val pending = outboxDao.getAllOnce()
                for (op in pending) {
                    outboxDao.upsert(
                        op.copy(
                            status = SyncOutboxEntity.STATUS_FEATURE_UNSUPPORTED,
                            lastErrorFa = "امکان sync هنوز روی سرور فعال نیست؛ در صف ماند.",
                            updatedAtEpochMs = clockMs()
                        )
                    )
                }
                val note = "همگام‌سازی کامل (sync) هنوز روی سرور فعال نیست" +
                    if (legacyRes != null && legacyRes.sentCount > 0) " • ${legacyRes.sentCount} دانش با API قدیمی ارسال شد" else ""
                stateDao.upsert(currentState().copy(lastSyncErrorFa = note))
                return@withLock SyncRunSummary(
                    ok = false,
                    pushedCount = legacyRes?.sentCount ?: 0,
                    legacyFallbackUsed = true,
                    missingFeatures = missing,
                    summaryFa = "$note. راه‌حل: سرور را با قرارداد API_CONTRACT.md به‌روز کنید."
                )
            }

            var totalPushed = 0
            var totalConflicts = 0
            var totalErrors = 0
            var totalPulled = 0

            // 1. Push outbox batches (with media pre-upload when needed)
            val allPending = outboxDao.getAllOnce()
            val preparedOps = mutableListOf<Pair<SyncOutboxEntity, SyncPushOpDto>>()
            for (entry in allPending) {
                if (entry.op == SyncOutboxEntity.OP_PUT && entry.localMediaPath.isNotBlank()) {
                    if (!health.hasFeature("media")) {
                        outboxDao.upsert(
                            entry.copy(
                                status = SyncOutboxEntity.STATUS_FEATURE_UNSUPPORTED,
                                lastErrorFa = "امکان رسانه (media) هنوز روی سرور فعال نیست؛ عکس در صف ماند.",
                                updatedAtEpochMs = clockMs()
                            )
                        )
                        totalErrors++
                        continue
                    }
                    val uploadOutcome = uploadLocalMediaIfNeeded(settings, entry)
                    if (uploadOutcome.isFailure) {
                        val errMsg = SecretMasker.safeMessage(uploadOutcome.exceptionOrNull(), "خطا در آپلود رسانه")
                        outboxDao.upsert(
                            entry.copy(
                                status = SyncOutboxEntity.STATUS_ERROR,
                                attempts = entry.attempts + 1,
                                lastErrorFa = errMsg,
                                updatedAtEpochMs = clockMs()
                            )
                        )
                        totalErrors++
                        continue
                    }
                    val uploadedId = uploadOutcome.getOrNull()
                    val jsonObj = runCatching { JSONObject(entry.payloadJson) }.getOrElse { JSONObject() }
                    if (!uploadedId.isNullOrBlank()) {
                        jsonObj.put("mediaId", uploadedId)
                        val updatedEntry = entry.copy(
                            payloadJson = jsonObj.toString(),
                            localMediaPath = "",
                            updatedAtEpochMs = clockMs()
                        )
                        outboxDao.upsert(updatedEntry)
                        preparedOps.add(
                            updatedEntry to SyncPushOpDto(
                                opId = updatedEntry.opId,
                                collection = updatedEntry.collection,
                                id = updatedEntry.recordUuid,
                                op = updatedEntry.op,
                                baseUpdatedAt = updatedEntry.baseUpdatedAt,
                                data = jsonObj
                            )
                        )
                        continue
                    }
                }
                val jsonObj = runCatching { JSONObject(entry.payloadJson) }.getOrElse { JSONObject() }
                preparedOps.add(
                    entry to SyncPushOpDto(
                        opId = entry.opId,
                        collection = entry.collection,
                        id = entry.recordUuid,
                        op = entry.op,
                        baseUpdatedAt = entry.baseUpdatedAt,
                        data = jsonObj
                    )
                )
            }

            for (chunk in preparedOps.chunked(25)) {
                val pushRes = apiClient.pushSync(
                    baseUrl = settings.botServerUrl,
                    adminKey = settings.serverAdminKey,
                    ops = chunk.map { it.second }
                )
                if (pushRes.isFailure) {
                    val errMsg = SecretMasker.safeMessage(pushRes.exceptionOrNull(), "خطا در ارسال تغییرات به سرور")
                    for ((entry, _) in chunk) {
                        outboxDao.upsert(
                            entry.copy(
                                status = SyncOutboxEntity.STATUS_ERROR,
                                attempts = entry.attempts + 1,
                                lastErrorFa = errMsg,
                                updatedAtEpochMs = clockMs()
                            )
                        )
                    }
                    stateDao.upsert(currentState().copy(lastSyncErrorFa = "$errMsg راه‌حل: اینترنت و دسترسی سرور را بررسی کنید."))
                    return@withLock SyncRunSummary(
                        ok = false,
                        pushedCount = totalPushed,
                        errorCount = chunk.size + totalErrors,
                        missingFeatures = missing,
                        summaryFa = errMsg
                    )
                }

                val resultByOpId = pushRes.getOrThrow().results.associateBy { it.opId }
                for ((entry, _) in chunk) {
                    val res = resultByOpId[entry.opId]
                    if (res == null) {
                        outboxDao.upsert(
                            entry.copy(
                                status = SyncOutboxEntity.STATUS_ERROR,
                                attempts = entry.attempts + 1,
                                lastErrorFa = "سرور نتیجه این عملیات را برنگرداند؛ در صف ماند.",
                                updatedAtEpochMs = clockMs()
                            )
                        )
                        totalErrors++
                        continue
                    }
                    when (res.status) {
                        "applied" -> {
                            outboxDao.deleteByOpId(entry.opId)
                            if (res.updatedAt.isNotBlank()) {
                                idMapDao.updateServerUpdatedAt(
                                    SyncIdMapEntity.key(entry.collection, entry.localId),
                                    res.updatedAt
                                )
                            }
                            totalPushed++
                        }
                        "conflict" -> {
                            outboxDao.deleteByOpId(entry.opId)
                            recordConflictFromPush(entry, res.updatedAt, res.data)
                            totalConflicts++
                        }
                        else -> {
                            val errMsg = res.error.ifBlank { "سرور این تغییر را نپذیرفت." }
                            outboxDao.upsert(
                                entry.copy(
                                    status = SyncOutboxEntity.STATUS_ERROR,
                                    attempts = entry.attempts + 1,
                                    lastErrorFa = errMsg,
                                    updatedAtEpochMs = clockMs()
                                )
                            )
                            totalErrors++
                        }
                    }
                }
            }

            // 2. Pull incremental deltas from server using cursor loop
            var cursor = currentState().cursor
            var loopSafety = 0
            var keepPulling = true
            while (keepPulling && loopSafety < 25) {
                loopSafety++
                val pullRes = apiClient.pullSync(
                    baseUrl = settings.botServerUrl,
                    adminKey = settings.serverAdminKey,
                    cursor = cursor
                )
                if (pullRes.isFailure) {
                    val errMsg = SecretMasker.safeMessage(pullRes.exceptionOrNull(), "خطا در دریافت تغییرات از سرور")
                    stateDao.upsert(currentState().copy(lastSyncErrorFa = "$errMsg راه‌حل: دکمه همگام‌سازی را دوباره بزنید."))
                    return@withLock SyncRunSummary(
                        ok = false,
                        pushedCount = totalPushed,
                        pulledCount = totalPulled,
                        conflictCount = totalConflicts,
                        errorCount = totalErrors + 1,
                        missingFeatures = missing,
                        summaryFa = errMsg
                    )
                }
                val batch = pullRes.getOrThrow()
                for (change in batch.changes) {
                    val appliedOrConflict = applyIncomingServerChange(settings, health, change)
                    if (appliedOrConflict == PullApplyOutcome.CONFLICT) {
                        totalConflicts++
                    } else if (appliedOrConflict == PullApplyOutcome.APPLIED) {
                        totalPulled++
                    }
                }
                cursor = batch.cursor
                stateDao.upsert(
                    currentState().copy(
                        cursor = cursor,
                        lastSyncEpochMs = clockMs(),
                        lastSyncErrorFa = ""
                    )
                )
                keepPulling = batch.hasMore
            }

            val summaryText = buildString {
                append("همگام‌سازی کامل شد: $totalPushed ارسال، $totalPulled دریافت")
                if (totalConflicts > 0) append(" • $totalConflicts تعارض نیازمند تصمیم مدیر")
                if (totalErrors > 0) append(" • $totalErrors مورد در صف با خطا")
                if (missing.isNotEmpty()) append(" • امکانات غیرفعال سرور: ${missing.joinToString("، ")}")
            }
            SyncRunSummary(
                ok = totalErrors == 0,
                pushedCount = totalPushed,
                pulledCount = totalPulled,
                conflictCount = totalConflicts,
                errorCount = totalErrors,
                missingFeatures = missing,
                summaryFa = summaryText
            )
        } finally {
            _isSyncing.value = false
        }
    }

    suspend fun resolveConflictKeepPhone(conflictId: String): Result<Unit> = runCatching {
        val conflict = conflictDao.getById(conflictId)
            ?: error("مورد تعارض پیدا نشد.")
        val json = runCatching { JSONObject(conflict.localJson) }.getOrElse { JSONObject() }
        enqueuePut(
            collection = conflict.collection,
            localId = conflict.localId,
            payload = json,
            baseUpdatedAtOverride = conflict.serverUpdatedAt
        )
        conflictDao.markResolved(conflictId)
    }

    suspend fun resolveConflictUseServer(conflictId: String): Result<Unit> = runCatching {
        val conflict = conflictDao.getById(conflictId)
            ?: error("مورد تعارض پیدا نشد.")
        val settings = preferencesRepository.settingsFlow.firstOrNull() ?: BotSettings()
        val serverData = runCatching { JSONObject(conflict.serverJson) }.getOrElse { JSONObject() }
        outboxDao.deleteByRecord(conflict.collection, conflict.localId)
        val health = ServerHealthResult(
            ok = true,
            statusText = "ok",
            detailFa = "",
            features = currentState().featuresSet()
        )
        applyChangeDataUnchecked(
            settings = settings,
            health = health,
            collection = conflict.collection,
            recordUuid = conflict.recordUuid,
            deleted = serverData.length() == 0,
            updatedAt = conflict.serverUpdatedAt,
            data = serverData
        )
        conflictDao.markResolved(conflictId)
    }

    private suspend fun recordConflictFromPush(
        entry: SyncOutboxEntity,
        serverUpdatedAt: String,
        serverData: JSONObject
    ) {
        val title = runCatching { JSONObject(entry.payloadJson) }.getOrNull()
            ?.let { it.optString("title").ifBlank { it.optString("name") }.ifBlank { it.optString("orderCode") } }
            .orEmpty()
            .ifBlank { SyncCollection.faLabel(entry.collection) }
        conflictDao.upsert(
            SyncConflictEntity(
                id = UUID.randomUUID().toString().lowercase(),
                collection = entry.collection,
                recordUuid = entry.recordUuid,
                localId = entry.localId,
                recordTitle = title,
                localUpdatedAt = KnowledgeSyncPayload.formatIso8601Utc(entry.updatedAtEpochMs),
                serverUpdatedAt = serverUpdatedAt,
                localJson = entry.payloadJson,
                serverJson = serverData.toString(),
                summaryFa = "نسخه «$title» در گوشی و سرور همزمان تغییر کرده است. لطفاً انتخاب کنید کدام نسخه بماند.",
                resolved = false,
                createdAtEpochMs = clockMs()
            )
        )
    }

    private enum class PullApplyOutcome { APPLIED, CONFLICT, SKIPPED }

    private suspend fun applyIncomingServerChange(
        settings: BotSettings,
        health: ServerHealthResult,
        change: SyncChangeDto
    ): PullApplyOutcome {
        val existingMap = idMapDao.getByUuid(change.collection, change.id)
        val localId = existingMap?.localId ?: change.id
        val pendingLocalOps = outboxDao.findByRecord(change.collection, localId)
        if (pendingLocalOps.isNotEmpty()) {
            // Never overwrite unsent phone edits silently! Create conflict record.
            val latestLocal = pendingLocalOps.last()
            val title = change.data.optString("title")
                .ifBlank { change.data.optString("name") }
                .ifBlank { SyncCollection.faLabel(change.collection) }
            outboxDao.deleteByRecord(change.collection, localId)
            conflictDao.upsert(
                SyncConflictEntity(
                    id = UUID.randomUUID().toString().lowercase(),
                    collection = change.collection,
                    recordUuid = change.id,
                    localId = localId,
                    recordTitle = title,
                    localUpdatedAt = KnowledgeSyncPayload.formatIso8601Utc(latestLocal.updatedAtEpochMs),
                    serverUpdatedAt = change.updatedAt,
                    localJson = latestLocal.payloadJson,
                    serverJson = if (change.deleted) "{}" else change.data.toString(),
                    summaryFa = "تغییر هم‌زمان سرور و گوشی برای «$title» (هر دو نسخه حفظ شد).",
                    resolved = false,
                    createdAtEpochMs = clockMs()
                )
            )
            return PullApplyOutcome.CONFLICT
        }

        applyChangeDataUnchecked(
            settings = settings,
            health = health,
            collection = change.collection,
            recordUuid = change.id,
            deleted = change.deleted,
            updatedAt = change.updatedAt,
            data = change.data
        )
        return PullApplyOutcome.APPLIED
    }

    private suspend fun applyChangeDataUnchecked(
        settings: BotSettings,
        health: ServerHealthResult,
        collection: String,
        recordUuid: String,
        deleted: Boolean,
        updatedAt: String,
        data: JSONObject
    ) {
        val existingMap = idMapDao.getByUuid(collection, recordUuid)
        val localId = existingMap?.localId ?: recordUuid
        val updatedEpochMs = KnowledgeSyncPayload.parseIso8601ToEpochMs(updatedAt) ?: clockMs()

        when (collection) {
            SyncCollection.PRODUCTS -> {
                val dao = database.leatherProductDao()
                if (deleted) {
                    dao.deleteById(localId)
                } else {
                    val mediaId = data.optString("mediaId", "").trim()
                    val downloadedLocalUri = if (mediaId.isNotBlank() && health.hasFeature("media")) {
                        downloadMediaToLocalFile(settings, mediaId, "prod_${localId.take(8)}.jpg")
                    } else null
                    val existing = dao.findById(localId)
                    val safeRemoteImg = BaleFileReference.stripTokenToFilePath(
                        data.optString("imageUrl", "").takeIf { it.isNotBlank() }
                    )
                    dao.upsert(
                        LeatherProductEntity(
                            id = localId,
                            userId = existing?.userId ?: "server",
                            title = data.optString("title", existing?.title ?: "محصول"),
                            category = data.optString("category", existing?.category ?: "BAGS_MEN"),
                            leatherType = data.optString("leatherType", existing?.leatherType ?: "COWHIDE"),
                            priceToman = data.optLong("priceToman", existing?.priceToman ?: 0L).coerceAtLeast(0L),
                            stockCount = data.optLong("stockCount", existing?.stockCount ?: 0L).coerceAtLeast(0L),
                            sizes = data.optString("sizes", existing?.sizes ?: ""),
                            colors = data.optString("colors", existing?.colors ?: ""),
                            description = data.optString("description", existing?.description ?: ""),
                            imageUrl = downloadedLocalUri ?: safeRemoteImg ?: existing?.imageUrl,
                            paymentUrl = data.optString("paymentUrl", "").takeIf { it.isNotBlank() && !BaleFileReference.containsBotToken(it) }
                                ?: existing?.paymentUrl,
                            featured = data.optBoolean("featured", existing?.featured ?: false),
                            createdAt = KnowledgeSyncPayload.parseIso8601ToEpochMs(data.optString("createdAt"))
                                ?: existing?.createdAt ?: updatedEpochMs,
                            updatedAt = updatedEpochMs
                        )
                    )
                }
            }

            SyncCollection.KNOWLEDGE -> {
                val kind = data.optString("kind", "").trim().lowercase()
                if (kind == "folder") {
                    if (!deleted) {
                        knowledgeBaseStore.ensureDefaultFolders()
                        val folder = KnowledgeFolderEntity(
                            id = localId,
                            name = data.optString("name", "پوشه").ifBlank { "پوشه" },
                            slug = data.optString("slug", localId.take(12)).ifBlank { localId.take(12) },
                            description = data.optString("description", ""),
                            isSystem = data.optBoolean("isSystem", false),
                            sortOrder = data.optInt("sortOrder", 50),
                            createdAtEpochMs = updatedEpochMs
                        )
                        database.knowledgeFolderDao().upsert(folder)
                    }
                } else {
                    if (deleted) {
                        knowledgeBaseStore.deleteItem(localId)
                    } else {
                        val folders = knowledgeBaseStore.getAllFoldersOnce()
                        val folderSlug = data.optString("folderSlug", "").trim()
                        val rawFolderId = data.optString("folderId", "").trim()
                        val targetFolderId = folders.firstOrNull {
                            it.id == rawFolderId || (folderSlug.isNotBlank() && it.slug.equals(folderSlug, ignoreCase = true))
                        }?.id ?: KnowledgeFolderEntity.mapCategoryToDefaultFolderId(
                            "$folderSlug ${data.optString("title")} ${data.optString("content")}"
                        )
                        val existing = knowledgeBaseStore.getItemById(localId)
                        knowledgeBaseStore.upsertItem(
                            KnowledgeItemEntity(
                                id = localId,
                                folderId = targetFolderId,
                                title = data.optString("title", existing?.title ?: "دانش"),
                                content = data.optString("content", existing?.content ?: ""),
                                keywords = data.optString("keywords", existing?.keywords ?: ""),
                                sourceType = data.optString("sourceType", existing?.sourceType ?: KnowledgeItemEntity.SOURCE_TEXT),
                                version = data.optInt("version", (existing?.version ?: 0) + 1),
                                enabled = data.optBoolean("enabled", existing?.enabled ?: true),
                                createdAtEpochMs = existing?.createdAtEpochMs ?: updatedEpochMs,
                                updatedAtEpochMs = updatedEpochMs
                            )
                        )
                    }
                }
            }

            SyncCollection.SALES_SETTINGS -> if (!deleted) {
                val cur = preferencesRepository.settingsFlow.firstOrNull() ?: BotSettings()
                val updated = cur.copy(
                    shopName = data.optString("shopName", cur.shopName).ifBlank { cur.shopName },
                    welcomeMessage = data.optString("welcomeMessage", cur.welcomeMessage).ifBlank { cur.welcomeMessage },
                    botUsername = data.optString("botUsername", cur.botUsername),
                    botDisplayName = data.optString("botDisplayName", cur.botDisplayName),
                    responderMode = ResponderMode.fromRaw(data.optString("responderMode", cur.responderMode)).name,
                    aiAutoAssistEnabled = data.optBoolean("aiAutoAssistEnabled", cur.aiAutoAssistEnabled),
                    customRulesEnabled = data.optBoolean("customRulesEnabled", cur.customRulesEnabled),
                    smartCatalogPhotoReplyEnabled = data.optBoolean("smartCatalogPhotoReplyEnabled", cur.smartCatalogPhotoReplyEnabled),
                    inlineButtonsEnabled = data.optBoolean("inlineButtonsEnabled", cur.inlineButtonsEnabled),
                    autoSendPaymentInfoEnabled = data.optBoolean("autoSendPaymentInfoEnabled", cur.autoSendPaymentInfoEnabled),
                    needsDiscoveryEnabled = data.optBoolean("needsDiscoveryEnabled", cur.needsDiscoveryEnabled),
                    needsDiscoveryMaxQuestions = data.optInt("needsDiscoveryMaxQuestions", cur.needsDiscoveryMaxQuestions),
                    needsDiscoveryQuestionsJson = data.optString("needsDiscoveryQuestionsJson", cur.needsDiscoveryQuestionsJson),
                    persistentKeyboardJson = data.optString("persistentKeyboardJson", cur.persistentKeyboardJson),
                    followUpEnabled = data.optBoolean("followUpEnabled", cur.followUpEnabled),
                    followUpMaxCount = data.optInt("followUpMaxCount", cur.followUpMaxCount),
                    followUpIntervalsMinutesCsv = data.optString("followUpIntervalsMinutesCsv", cur.followUpIntervalsMinutesCsv),
                    birthdayReminderEnabled = data.optBoolean("birthdayReminderEnabled", cur.birthdayReminderEnabled),
                    birthdayReminderDaysBefore = data.optInt("birthdayReminderDaysBefore", cur.birthdayReminderDaysBefore)
                )
                preferencesRepository.saveSettings(updated)
            }

            SyncCollection.VOICE_SETTINGS -> if (!deleted) {
                val cur = preferencesRepository.settingsFlow.firstOrNull() ?: BotSettings()
                val prov = TtsProvider.fromRaw(data.optString("ttsProvider", cur.ttsProvider))
                val ttsConfig = TtsConfig(
                    provider = prov,
                    model = data.optString("ttsModel", cur.ttsModel),
                    voiceName = data.optString("ttsVoiceName", cur.ttsVoiceName),
                    styleInstruction = data.optString("ttsStyleInstruction", cur.ttsStyleInstruction),
                    speed = data.optDouble("ttsSpeed", cur.ttsSpeed.toDouble()).toFloat()
                        .coerceIn(TtsCatalog.MIN_SPEED, TtsCatalog.MAX_SPEED),
                    allowFallback = data.optBoolean("ttsAllowFallback", cur.ttsAllowFallback)
                )
                preferencesRepository.saveTtsConfig(ttsConfig)
                if (data.has("autoVoiceReplyEnabled")) {
                    preferencesRepository.saveSettings(
                        cur.copy(autoVoiceReplyEnabled = data.optBoolean("autoVoiceReplyEnabled", cur.autoVoiceReplyEnabled))
                    )
                }
            }

            SyncCollection.PAYMENT_METHODS -> {
                val kind = data.optString("kind", "")
                if (kind == "config" || localId == "payment_config_default") {
                    if (!deleted) {
                        val cur = preferencesRepository.settingsFlow.firstOrNull() ?: BotSettings()
                        fun optStrSafe(key: String, fallback: String): String =
                            if (data.has(key) && !data.isNull(key)) data.optString(key, fallback) else fallback
                        val pulledCardNumber = if (data.has("cardNumber") && !data.isNull("cardNumber")) {
                            data.optString("cardNumber", "").trim().ifBlank { cur.cardNumber }
                        } else {
                            cur.cardNumber
                        }
                        val pulledCardOwnerName = if (data.has("cardOwnerName") && !data.isNull("cardOwnerName")) {
                            data.optString("cardOwnerName", "").trim().ifBlank { cur.cardOwnerName }
                        } else {
                            cur.cardOwnerName
                        }
                        preferencesRepository.saveSettings(
                            cur.copy(
                                cardNumber = pulledCardNumber,
                                cardOwnerName = pulledCardOwnerName,
                                defaultCardOrGateway = optStrSafe("defaultCardOrGateway", cur.defaultCardOrGateway),
                                baleWalletEnabled = data.optBoolean("baleWalletEnabled", cur.baleWalletEnabled),
                                snappPayEnabled = data.optBoolean("snappPayEnabled", cur.snappPayEnabled),
                                torobPayEnabled = data.optBoolean("torobPayEnabled", cur.torobPayEnabled),
                                digiPayEnabled = data.optBoolean("digiPayEnabled", cur.digiPayEnabled),
                                zarinpalEnabled = data.optBoolean("zarinpalEnabled", cur.zarinpalEnabled),
                                idpayEnabled = data.optBoolean("idpayEnabled", cur.idpayEnabled),
                                customLinkEnabled = data.optBoolean("customLinkEnabled", cur.customLinkEnabled),
                                cardToCardEnabled = data.optBoolean("cardToCardEnabled", cur.cardToCardEnabled),
                                snappPayUrl = optStrSafe("snappPayUrl", cur.snappPayUrl),
                                torobPayUrl = optStrSafe("torobPayUrl", cur.torobPayUrl),
                                digiPayUrl = optStrSafe("digiPayUrl", cur.digiPayUrl),
                                zarinpalManualUrl = optStrSafe("zarinpalManualUrl", cur.zarinpalManualUrl),
                                idpayManualUrl = optStrSafe("idpayManualUrl", cur.idpayManualUrl)
                            )
                        )
                    }
                } else {
                    val dao = database.paymentLinkDao()
                    if (deleted) {
                        dao.deleteById(localId)
                    } else {
                        val existing = dao.findById(localId)
                        dao.upsert(
                            PaymentLinkEntity(
                                id = localId,
                                userId = existing?.userId ?: "server",
                                title = data.optString("title", existing?.title ?: "لینک پرداخت"),
                                customerName = data.optString("customerName", existing?.customerName ?: ""),
                                customerChatId = data.optString("customerChatId", existing?.customerChatId ?: ""),
                                productName = data.optString("productName", existing?.productName ?: ""),
                                amountToman = data.optLong("amountToman", existing?.amountToman ?: 0L).coerceAtLeast(0L),
                                gatewayType = GatewayType.fromRaw(data.optString("gatewayType", existing?.gatewayType ?: "ZARINPAL")).name,
                                url = data.optString("url", existing?.url ?: ""),
                                trackingCode = data.optString("trackingCode", existing?.trackingCode ?: ""),
                                status = PaymentStatus.fromRaw(data.optString("status", existing?.status ?: "PENDING")).name,
                                createdAt = existing?.createdAt ?: updatedEpochMs,
                                updatedAt = updatedEpochMs
                            )
                        )
                    }
                }
            }

            SyncCollection.TEMPLATES -> {
                val dao = database.messageTemplateDao()
                if (deleted) {
                    dao.deleteById(localId)
                } else {
                    dao.upsert(
                        MessageTemplateEntity(
                            id = localId,
                            title = data.optString("title", "قالب"),
                            category = data.optString("category", "فروش و پیگیری"),
                            body = data.optString("body", ""),
                            updatedAt = updatedEpochMs
                        )
                    )
                }
            }

            SyncCollection.AUTO_RULES -> {
                val dao = database.autoReplyRuleDao()
                if (deleted) {
                    dao.deleteById(localId)
                } else {
                    val mediaId = data.optString("mediaId", "").trim()
                    val downloadedLocalUri = if (mediaId.isNotBlank() && health.hasFeature("media")) {
                        downloadMediaToLocalFile(settings, mediaId, "rule_${localId.take(8)}.jpg")
                    } else null
                    val existing = dao.findById(localId)
                    dao.upsert(
                        AutoReplyRuleEntity(
                            id = localId,
                            userId = existing?.userId ?: "server",
                            title = data.optString("title", existing?.title ?: "قانون"),
                            keywords = data.optString("keywords", existing?.keywords ?: ""),
                            matchType = data.optString("matchType", existing?.matchType ?: "CONTAINS"),
                            category = data.optString("category", existing?.category ?: "SALES"),
                            replyText = data.optString("replyText", existing?.replyText ?: ""),
                            paymentLink = data.optString("paymentLink", "").takeIf { it.isNotBlank() } ?: existing?.paymentLink,
                            photoUrl = downloadedLocalUri
                                ?: BaleFileReference.stripTokenToFilePath(data.optString("photoUrl", "").takeIf { it.isNotBlank() })
                                ?: existing?.photoUrl,
                            active = data.optBoolean("active", existing?.active ?: true),
                            triggerCount = data.optLong("triggerCount", existing?.triggerCount ?: 0L),
                            createdAt = existing?.createdAt ?: updatedEpochMs,
                            updatedAt = updatedEpochMs
                        )
                    )
                }
            }

            SyncCollection.CUSTOMERS -> if (!deleted) {
                val chatId = data.optString("chatId", localId).ifBlank { localId }
                val cDao = database.customerDao()
                val existingCust = cDao.getByChatId(chatId)
                // Preserve local AES-GCM encrypted PII columns when updating CRM fields from server
                cDao.upsert(
                    CustomerEntity(
                        chatId = chatId,
                        customerCode = data.optString("customerCode", existingCust?.customerCode ?: "EC-${chatId.takeLast(4)}"),
                        fullName = data.optString("fullName", existingCust?.fullName ?: ""),
                        baleUsername = data.optString("baleUsername", existingCust?.baleUsername ?: ""),
                        mobileEncrypted = existingCust?.mobileEncrypted ?: "",
                        landlineEncrypted = existingCust?.landlineEncrypted ?: "",
                        primaryAddressEncrypted = existingCust?.primaryAddressEncrypted ?: "",
                        savedAddressesEncrypted = existingCust?.savedAddressesEncrypted ?: "",
                        birthDateJalali = data.optString("birthDateJalali", existingCust?.birthDateJalali ?: ""),
                        leatherPreference = data.optString("leatherPreference", existingCust?.leatherPreference ?: ""),
                        createdAtEpochMs = existingCust?.createdAtEpochMs ?: updatedEpochMs,
                        updatedAtEpochMs = updatedEpochMs
                    )
                )
                val metaDao = database.crmCustomerMetaDao()
                val existingMeta = metaDao.getByChatId(chatId)
                metaDao.upsert(
                    CrmCustomerMetaEntity(
                        chatId = chatId,
                        funnelStage = data.optString("funnelStage", existingMeta?.funnelStage ?: CrmCustomerMetaEntity.STAGE_NEW_LEAD),
                        hotnessScore = data.optInt("hotnessScore", existingMeta?.hotnessScore ?: 10),
                        viewedProductsJson = data.optString("viewedProductsJson", existingMeta?.viewedProductsJson ?: "[]"),
                        managerNotes = data.optString("managerNotes", existingMeta?.managerNotes ?: ""),
                        birthdayOptIn = data.optBoolean("birthdayOptIn", existingMeta?.birthdayOptIn ?: false),
                        lastBirthdayWishJalaliYear = existingMeta?.lastBirthdayWishJalaliYear ?: 0,
                        updatedAtEpochMs = updatedEpochMs
                    )
                )
                val savedChatDao = database.savedChatDao()
                val existingChat = savedChatDao.findByChatId(chatId)
                savedChatDao.upsert(
                    SavedChatEntity(
                        id = existingChat?.id ?: chatId,
                        userId = existingChat?.userId ?: "server",
                        chatId = chatId,
                        displayName = data.optString("fullName", existingChat?.displayName ?: ""),
                        username = data.optString("baleUsername", existingChat?.username ?: ""),
                        segment = data.optString("segment", existingChat?.segment ?: "GENERAL"),
                        notes = data.optString("managerNotes", existingChat?.notes ?: ""),
                        createdAt = existingChat?.createdAt ?: updatedEpochMs,
                        updatedAt = updatedEpochMs
                    )
                )
            }

            SyncCollection.MESSAGES -> if (!deleted) {
                val messageKey = data.optString("messageKey", localId).ifBlank { localId }
                database.botMessageDao().upsertAll(
                    listOf(
                        BotMessageEntity(
                            messageKey = messageKey,
                            updateId = data.optLong("updateId", 0L),
                            messageId = data.optLong("messageId", 0L),
                            chatId = data.optString("chatId", ""),
                            senderName = data.optString("senderName", ""),
                            senderUsername = data.optString("senderUsername", ""),
                            text = data.optString("text", ""),
                            photoFileId = data.optString("photoFileId", "").takeIf { it.isNotBlank() },
                            photoDownloadUrl = null,
                            voiceFileId = data.optString("voiceFileId", "").takeIf { it.isNotBlank() },
                            voiceDownloadUrl = null,
                            voiceDurationSec = data.optInt("voiceDurationSec", 0),
                            dateEpochSeconds = data.optLong("dateEpochSeconds", updatedEpochMs / 1000L),
                            matchedRuleTitle = data.optString("matchedRuleTitle", "").takeIf { it.isNotBlank() },
                            autoReplied = data.optBoolean("autoReplied", false),
                            fromSeller = data.optBoolean("fromSeller", false),
                            replySource = data.optString("replySource", "SERVER")
                        )
                    )
                )
            }

            SyncCollection.ORDERS -> {
                val dao = database.orderDao()
                if (deleted) {
                    dao.deleteById(localId)
                } else {
                    val existing = dao.getById(localId)
                    dao.upsert(
                        OrderEntity(
                            id = localId,
                            orderCode = data.optString("orderCode", existing?.orderCode ?: "ORD-${localId.take(6)}"),
                            chatId = data.optString("chatId", existing?.chatId ?: ""),
                            customerCode = data.optString("customerCode", existing?.customerCode ?: ""),
                            customerName = data.optString("customerName", existing?.customerName ?: ""),
                            mobileEncrypted = existing?.mobileEncrypted ?: "",
                            landlineEncrypted = existing?.landlineEncrypted ?: "",
                            shippingAddressEncrypted = existing?.shippingAddressEncrypted ?: "",
                            productId = data.optString("productId", existing?.productId ?: ""),
                            productTitle = data.optString("productTitle", existing?.productTitle ?: ""),
                            selectedColor = data.optString("selectedColor", existing?.selectedColor ?: ""),
                            selectedSize = data.optString("selectedSize", existing?.selectedSize ?: ""),
                            quantity = data.optInt("quantity", existing?.quantity ?: 1).coerceAtLeast(1),
                            unitPriceToman = data.optLong("unitPriceToman", existing?.unitPriceToman ?: 0L).coerceAtLeast(0L),
                            totalPriceToman = data.optLong("totalPriceToman", existing?.totalPriceToman ?: 0L).coerceAtLeast(0L),
                            paymentGateway = data.optString("paymentGateway", existing?.paymentGateway ?: ""),
                            trackingCode = data.optString("trackingCode", existing?.trackingCode ?: ""),
                            status = data.optString("status", existing?.status ?: OrderEntity.STATUS_CONFIRMED_AWAITING_PAYMENT),
                            deliveryNote = data.optString("deliveryNote", existing?.deliveryNote ?: ""),
                            createdAtEpochMs = KnowledgeSyncPayload.parseIso8601ToEpochMs(data.optString("createdAt"))
                                ?: existing?.createdAtEpochMs ?: updatedEpochMs,
                            updatedAtEpochMs = updatedEpochMs
                        )
                    )
                }
            }

            SyncCollection.FOLLOWUPS -> if (!deleted) {
                val chatId = data.optString("chatId", localId).ifBlank { localId }
                database.followUpScheduleDao().upsert(
                    FollowUpScheduleEntity(
                        chatId = chatId,
                        customerCode = data.optString("customerCode", ""),
                        customerName = data.optString("customerName", ""),
                        status = data.optString("status", FollowUpScheduleEntity.STATUS_ACTIVE),
                        stepIndex = data.optInt("stepIndex", 0),
                        sentCount = data.optInt("sentCount", 0),
                        lastBotReplyEpochMs = data.optLong("lastBotReplyEpochMs", 0L),
                        nextDueEpochMs = data.optLong("nextDueEpochMs", 0L),
                        lastSentText = data.optString("lastSentText", ""),
                        previousMessagesJson = data.optString("previousMessagesJson", "[]"),
                        productContext = data.optString("productContext", ""),
                        updatedAtEpochMs = updatedEpochMs
                    )
                )
            }

            SyncCollection.BROADCASTS -> {
                val dao = database.broadcastLogDao()
                if (deleted) {
                    dao.deleteById(localId)
                } else {
                    dao.upsert(
                        BroadcastLogEntity(
                            id = localId,
                            userId = "server",
                            title = data.optString("title", "ارسال گروهی"),
                            messageText = data.optString("messageText", ""),
                            category = data.optString("category", "ALL"),
                            hasPhoto = data.optBoolean("hasPhoto", false),
                            photoLabel = data.optString("photoLabel", ""),
                            paymentUrl = data.optString("paymentUrl", ""),
                            recipientCount = data.optLong("recipientCount", 0L),
                            deliveredCount = data.optLong("deliveredCount", 0L),
                            failedCount = data.optLong("failedCount", 0L),
                            status = data.optString("status", "SENT"),
                            createdAt = KnowledgeSyncPayload.parseIso8601ToEpochMs(data.optString("createdAt")) ?: updatedEpochMs,
                            updatedAt = updatedEpochMs
                        )
                    )
                }
            }

            SyncCollection.CHANNELS -> if (!deleted) {
                val kind = data.optString("kind", "")
                if (kind == "group_config") {
                    val chatId = data.optString("chatId", "").trim()
                    if (chatId.isNotBlank()) {
                        groupManagementStore.addOrUpdateGroupConfig(
                            chatId = chatId,
                            chatTitle = data.optString("chatTitle", ""),
                            mode = GroupBotMode.fromRaw(data.optString("mode")),
                            isAuthorizedTeamGroup = data.optBoolean("isAuthorizedTeamGroup", false),
                            conversationLearningEnabled = data.optBoolean("conversationLearningEnabled", false)
                        )
                    }
                    val adminsArr = data.optJSONArray("admins")
                    if (adminsArr != null) {
                        for (i in 0 until adminsArr.length()) {
                            val a = adminsArr.optJSONObject(i) ?: continue
                            val ident = a.optString("identifier", "").trim()
                            if (ident.isNotBlank()) {
                                groupManagementStore.addAdmin(ident, a.optString("displayName", ident))
                            }
                        }
                    }
                } else {
                    val cur = preferencesRepository.settingsFlow.firstOrNull() ?: BotSettings()
                    preferencesRepository.saveSettings(
                        cur.copy(
                            productSourceChannels = data.optString("productSourceChannels", cur.productSourceChannels),
                            autoImportChannelProductsEnabled = data.optBoolean(
                                "autoImportChannelProductsEnabled",
                                cur.autoImportChannelProductsEnabled
                            ),
                            publishTargetChannel = data.optString("publishTargetChannel", cur.publishTargetChannel),
                            autoPublishChannelProductsEnabled = data.optBoolean(
                                "autoPublishChannelProductsEnabled",
                                cur.autoPublishChannelProductsEnabled
                            ),
                            channelPostButtonsJson = data.optString("channelPostButtonsJson", cur.channelPostButtonsJson)
                        )
                    )
                }
            }
        }

        // Persist ID mapping + latest serverUpdatedAt
        val finalLocalId = when (collection) {
            SyncCollection.CUSTOMERS, SyncCollection.FOLLOWUPS -> data.optString("chatId", localId).ifBlank { localId }
            SyncCollection.MESSAGES -> data.optString("messageKey", localId).ifBlank { localId }
            else -> localId
        }
        idMapDao.upsert(
            SyncIdMapEntity(
                compositeKey = SyncIdMapEntity.key(collection, finalLocalId),
                collection = collection,
                localId = finalLocalId,
                uuid = recordUuid,
                serverUpdatedAt = updatedAt,
                createdAtEpochMs = existingMap?.createdAtEpochMs ?: clockMs()
            )
        )
    }

    /**
     * Dispatches a single outgoing message or voice note through the external bot server
     * (`POST /api/messages/send` + optional `POST /api/media`), strictly respecting `/api/health`
     * feature flags and `"ok": true` JSON verification.
     */
    suspend fun dispatchMessageViaServer(
        settings: BotSettings,
        chatId: String,
        text: String,
        localMediaPath: String = "",
        asVoice: Boolean = false,
        opId: String = UUID.randomUUID().toString().lowercase()
    ): ServerMessageDispatchOutcome {
        if (!settings.isServerConfigured) {
            return ServerMessageDispatchOutcome.Failed("اتصال به سرور تنظیم نشده است.")
        }
        if (!isOnlineProvider()) {
            return ServerMessageDispatchOutcome.Failed("اینترنت گوشی قطع است.")
        }
        val health = refreshHealth(settings).getOrElse { err ->
            return ServerMessageDispatchOutcome.Failed(
                SecretMasker.safeMessage(err, "سرور در دسترس نیست.")
            )
        }
        if (!health.hasFeature("send")) {
            return ServerMessageDispatchOutcome.FeatureUnsupported(
                feature = "send",
                messageFa = "امکان ارسال پیام از طریق سرور (send) هنوز روی سرور فعال نیست."
            )
        }
        var mediaId: String? = null
        if (localMediaPath.isNotBlank()) {
            if (!health.hasFeature("media")) {
                return ServerMessageDispatchOutcome.FeatureUnsupported(
                    feature = "media",
                    messageFa = "امکان ارسال رسانه از طریق سرور (media) هنوز روی سرور فعال نیست."
                )
            }
            val bytes = readLocalBytes(localMediaPath)
                ?: return ServerMessageDispatchOutcome.Failed("فایل رسانه محلی قابل خواندن نیست.")
            val fileName = localMediaPath.substringAfterLast('/').ifBlank { if (asVoice) "voice.m4a" else "photo.jpg" }
            val mime = when {
                asVoice && fileName.endsWith(".ogg", ignoreCase = true) -> "audio/ogg"
                asVoice && fileName.endsWith(".wav", ignoreCase = true) -> "audio/wav"
                asVoice && fileName.endsWith(".mp3", ignoreCase = true) -> "audio/mpeg"
                asVoice -> "audio/mp4"
                fileName.endsWith(".png", ignoreCase = true) -> "image/png"
                else -> "image/jpeg"
            }
            mediaId = apiClient.uploadMedia(
                baseUrl = settings.botServerUrl,
                adminKey = settings.serverAdminKey,
                bytes = bytes,
                fileName = fileName,
                mimeType = mime
            ).getOrElse { err ->
                return ServerMessageDispatchOutcome.Failed(
                    SecretMasker.safeMessage(err, "خطا در آپلود رسانه به سرور.")
                )
            }.mediaId
        }
        return apiClient.sendServerMessage(
            baseUrl = settings.botServerUrl,
            adminKey = settings.serverAdminKey,
            requestPayload = ServerMessageSendRequest(
                opId = opId,
                chatId = chatId.trim(),
                text = text,
                mediaId = mediaId,
                asVoice = asVoice
            )
        ).fold(
            onSuccess = { ServerMessageDispatchOutcome.Sent(it) },
            onFailure = { err ->
                ServerMessageDispatchOutcome.Failed(
                    SecretMasker.safeMessage(err, "ارسال پیام از طریق سرور ناموفق بود.")
                )
            }
        )
    }

    /**
     * Dispatches a broadcast campaign through `POST /api/broadcasts`, checking `"broadcast"`
     * (and `"media"` when an image/voice attachment is included) in `/api/health`.
     */
    suspend fun dispatchBroadcastViaServer(
        settings: BotSettings,
        campaignId: String = UUID.randomUUID().toString().lowercase(),
        title: String,
        messageText: String,
        category: String,
        localMediaPath: String = "",
        paymentUrl: String = "",
        rateLimitMs: Long = 500L,
        opId: String = UUID.randomUUID().toString().lowercase()
    ): ServerBroadcastDispatchOutcome {
        if (!settings.isServerConfigured) {
            return ServerBroadcastDispatchOutcome.Failed("اتصال به سرور تنظیم نشده است.")
        }
        if (!isOnlineProvider()) {
            return ServerBroadcastDispatchOutcome.Failed("اینترنت گوشی قطع است.")
        }
        val health = refreshHealth(settings).getOrElse { err ->
            return ServerBroadcastDispatchOutcome.Failed(
                SecretMasker.safeMessage(err, "سرور در دسترس نیست.")
            )
        }
        if (!health.hasFeature("broadcast")) {
            return ServerBroadcastDispatchOutcome.FeatureUnsupported(
                feature = "broadcast",
                messageFa = "امکان ارسال گروهی از سرور (broadcast) هنوز روی سرور فعال نیست."
            )
        }
        var mediaId: String? = null
        if (localMediaPath.isNotBlank()) {
            if (!health.hasFeature("media")) {
                return ServerBroadcastDispatchOutcome.FeatureUnsupported(
                    feature = "media",
                    messageFa = "امکان ارسال رسانه از سرور (media) هنوز روی سرور فعال نیست."
                )
            }
            val bytes = readLocalBytes(localMediaPath)
                ?: return ServerBroadcastDispatchOutcome.Failed("فایل رسانه کمپین قابل خواندن نیست.")
            val fileName = localMediaPath.substringAfterLast('/').ifBlank { "broadcast.bin" }
            val mime = when {
                fileName.endsWith(".png", ignoreCase = true) -> "image/png"
                fileName.endsWith(".ogg", ignoreCase = true) -> "audio/ogg"
                fileName.endsWith(".wav", ignoreCase = true) -> "audio/wav"
                fileName.endsWith(".mp3", ignoreCase = true) -> "audio/mpeg"
                else -> "image/jpeg"
            }
            mediaId = apiClient.uploadMedia(
                baseUrl = settings.botServerUrl,
                adminKey = settings.serverAdminKey,
                bytes = bytes,
                fileName = fileName,
                mimeType = mime
            ).getOrElse { err ->
                return ServerBroadcastDispatchOutcome.Failed(
                    SecretMasker.safeMessage(err, "خطا در آپلود رسانه کمپین.")
                )
            }.mediaId
        }
        return apiClient.createServerBroadcast(
            baseUrl = settings.botServerUrl,
            adminKey = settings.serverAdminKey,
            requestPayload = ServerBroadcastCreateRequest(
                opId = opId,
                id = campaignId,
                title = title,
                messageText = messageText,
                category = category,
                mediaId = mediaId,
                paymentUrl = paymentUrl,
                rateLimitMs = rateLimitMs
            )
        ).fold(
            onSuccess = { created ->
                val polled = apiClient.getBroadcastStatus(
                    baseUrl = settings.botServerUrl,
                    adminKey = settings.serverAdminKey,
                    broadcastId = created.id
                ).getOrNull()
                ServerBroadcastDispatchOutcome.Dispatched(polled ?: created)
            },
            onFailure = { err ->
                ServerBroadcastDispatchOutcome.Failed(
                    SecretMasker.safeMessage(err, "شروع ارسال گروهی روی سرور ناموفق بود.")
                )
            }
        )
    }

    private suspend fun uploadLocalMediaIfNeeded(
        settings: BotSettings,
        entry: SyncOutboxEntity
    ): Result<String?> {
        val rawPath = entry.localMediaPath.trim()
        if (rawPath.isBlank()) return Result.success(null)
        val bytes = readLocalBytes(rawPath) ?: return Result.failure(
            BotServerApiException(null, false, "فایل عکس محلی پیدا نشد یا قابل خواندن نیست.")
        )
        if (bytes.size > BotServerApiClient.MAX_MEDIA_BYTES) {
            return Result.failure(
                BotServerApiException(null, false, "حجم فایل بیش از سقف ۱۰ مگابایت است.")
            )
        }
        val fileName = rawPath.substringAfterLast('/').ifBlank { "${entry.localId}.jpg" }
        val mime = when {
            fileName.endsWith(".png", ignoreCase = true) -> "image/png"
            fileName.endsWith(".ogg", ignoreCase = true) -> "audio/ogg"
            fileName.endsWith(".wav", ignoreCase = true) -> "audio/wav"
            fileName.endsWith(".mp3", ignoreCase = true) -> "audio/mpeg"
            else -> "image/jpeg"
        }
        return apiClient.uploadMedia(
            baseUrl = settings.botServerUrl,
            adminKey = settings.serverAdminKey,
            bytes = bytes,
            fileName = fileName,
            mimeType = mime
        ).map { it.mediaId }
    }

    private fun readLocalBytes(rawUriOrPath: String): ByteArray? = runCatching {
        when {
            rawUriOrPath.startsWith("content://") -> {
                val uri = Uri.parse(rawUriOrPath)
                appContext.contentResolver.openInputStream(uri)?.use { it.readBytes() }
            }
            rawUriOrPath.startsWith("file://") -> {
                val path = Uri.parse(rawUriOrPath).path ?: return@runCatching null
                File(path).takeIf { it.exists() }?.readBytes()
            }
            else -> {
                File(rawUriOrPath).takeIf { it.exists() }?.readBytes()
            }
        }
    }.onFailure { err ->
        if (BuildConfig.DEBUG) Log.w(TAG, "Failed reading media: ${SecretMasker.safeMessage(err)}")
    }.getOrNull()

    private suspend fun downloadMediaToLocalFile(
        settings: BotSettings,
        mediaId: String,
        targetName: String
    ): String? {
        val dir = File(appContext.filesDir, "synced_media").apply { mkdirs() }
        val targetFile = File(dir, targetName.replace(Regex("[^a-zA-Z0-9._-]"), "_"))
        if (targetFile.exists() && targetFile.length() > 0L) {
            return Uri.fromFile(targetFile).toString()
        }
        val bytes = apiClient.downloadMedia(settings.botServerUrl, settings.serverAdminKey, mediaId).getOrNull()
            ?: return null
        if (bytes.isEmpty()) return null
        return runCatching {
            targetFile.writeBytes(bytes)
            Uri.fromFile(targetFile).toString()
        }.getOrNull()
    }

    companion object {
        const val FAILOVER_CONTINUOUS_OUTAGE_MS = 3L * 60_000L // 3 minutes
        val REQUIRED_HEALTH_FEATURES = listOf("sync", "media", "send", "voice", "broadcast")

        fun parseUuidOrNull(raw: String): String? = runCatching {
            val trimmed = raw.trim()
            if (trimmed.length != 36) return@runCatching null
            UUID.fromString(trimmed).toString().lowercase()
        }.getOrNull()
    }
}
