package com.example.util

import android.content.Context
import android.net.Uri
import com.example.data.local.BotPreferencesRepository
import com.example.data.local.database.CharmYarDatabase
import com.example.data.local.database.entities.AiKnowledgeEntity
import com.example.data.local.database.entities.AutoReplyRuleEntity
import com.example.data.local.database.entities.BotMessageEntity
import com.example.data.local.database.entities.BroadcastLogEntity
import com.example.data.local.database.entities.ContentDraftEntity
import com.example.data.local.database.entities.LeatherProductEntity
import com.example.data.local.database.entities.MessageTemplateEntity
import com.example.data.local.database.entities.PaymentLinkEntity
import com.example.data.local.database.entities.SavedChatEntity
import com.example.data.model.BotSettings
import com.example.data.remote.BaleFileReference
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import org.json.JSONTokener

/**
 * Storage Access Framework (SAF) JSON backup & restore utility.
 * Requires ZERO storage permissions and STRICTLY excludes all sensitive tokens/API keys.
 */
class BackupManager(
    private val db: CharmYarDatabase,
    private val preferencesRepository: BotPreferencesRepository
) {
    companion object {
        const val CURRENT_SCHEMA_VERSION = 2
        val SUPPORTED_SCHEMA_VERSIONS: Set<Int> = setOf(1, 2)
        private const val EXPECTED_APP_ID = "charmyar_bale"
    }

    suspend fun exportToJson(): String = withContext(Dispatchers.IO) {
        val settings = preferencesRepository.settingsFlow.firstOrNull() ?: BotSettings()
        val root = JSONObject().apply {
            put("app", EXPECTED_APP_ID)
            put("schemaVersion", CURRENT_SCHEMA_VERSION)
            put("exportedAtEpochMs", System.currentTimeMillis())

            // Non-sensitive shop settings ONLY — NEVER export tokens, API keys, card numbers, or merchant IDs
            put("settings", JSONObject().apply {
                put("shopName", SecretMasker.sanitizeText(settings.shopName))
                put("welcomeMessage", SecretMasker.sanitizeText(settings.welcomeMessage))
                put("defaultCardOrGateway", SecretMasker.sanitizeText(settings.defaultCardOrGateway))
                put("snappPayUrl", SecretMasker.sanitizeText(settings.snappPayUrl))
                put("torobPayUrl", SecretMasker.sanitizeText(settings.torobPayUrl))
                put("digiPayUrl", SecretMasker.sanitizeText(settings.digiPayUrl))
                put("aiAutoAssistEnabled", settings.aiAutoAssistEnabled)
                put("autoVoiceReplyEnabled", settings.autoVoiceReplyEnabled)
            })

            put("bot_messages", JSONArray().apply {
                db.botMessageDao().getAllMessagesOnce().forEach { m ->
                    put(JSONObject().apply {
                        put("messageKey", m.messageKey)
                        put("updateId", m.updateId)
                        put("messageId", m.messageId)
                        put("chatId", m.chatId)
                        put("senderName", SecretMasker.sanitizeText(m.senderName))
                        put("senderUsername", SecretMasker.sanitizeText(m.senderUsername))
                        put("text", SecretMasker.sanitizeText(m.text))
                        put("photoFileId", m.photoFileId.orEmpty())
                        put("photoDownloadUrl", BaleFileReference.stripTokenToFilePath(m.photoDownloadUrl).orEmpty())
                        put("voiceFileId", m.voiceFileId.orEmpty())
                        put("voiceDownloadUrl", BaleFileReference.stripTokenToFilePath(m.voiceDownloadUrl).orEmpty())
                        put("voiceDurationSec", m.voiceDurationSec)
                        put("dateEpochSeconds", m.dateEpochSeconds)
                        put("matchedRuleTitle", SecretMasker.sanitizeText(m.matchedRuleTitle))
                        put("autoReplied", m.autoReplied)
                        put("fromSeller", m.fromSeller)
                        put("replySource", m.replySource)
                    })
                }
            })

            put("saved_chats", JSONArray().apply {
                db.savedChatDao().getAllOnce().forEach { c ->
                    put(JSONObject().apply {
                        put("id", c.id)
                        put("userId", c.userId)
                        put("chatId", c.chatId)
                        put("displayName", SecretMasker.sanitizeText(c.displayName))
                        put("username", SecretMasker.sanitizeText(c.username))
                        put("segment", c.segment)
                        put("notes", SecretMasker.sanitizeText(c.notes))
                        put("createdAt", c.createdAt)
                        put("updatedAt", c.updatedAt)
                    })
                }
            })

            put("auto_reply_rules", JSONArray().apply {
                db.autoReplyRuleDao().getAllOnce().forEach { r ->
                    put(JSONObject().apply {
                        put("id", r.id)
                        put("userId", r.userId)
                        put("title", SecretMasker.sanitizeText(r.title))
                        put("keywords", SecretMasker.sanitizeText(r.keywords))
                        put("matchType", r.matchType)
                        put("category", r.category)
                        put("replyText", SecretMasker.sanitizeText(r.replyText))
                        put("paymentLink", r.paymentLink?.takeIf { !BaleFileReference.containsBotToken(it) }.orEmpty())
                        put("photoUrl", BaleFileReference.stripTokenToFilePath(r.photoUrl).orEmpty())
                        put("active", r.active)
                        put("triggerCount", r.triggerCount)
                        put("createdAt", r.createdAt)
                        put("updatedAt", r.updatedAt)
                    })
                }
            })

            put("leather_products", JSONArray().apply {
                db.leatherProductDao().getAllOnce().forEach { p ->
                    put(JSONObject().apply {
                        put("id", p.id)
                        put("userId", p.userId)
                        put("title", SecretMasker.sanitizeText(p.title))
                        put("category", p.category)
                        put("leatherType", p.leatherType)
                        put("priceToman", p.priceToman)
                        put("stockCount", p.stockCount)
                        put("sizes", p.sizes)
                        put("colors", p.colors)
                        put("description", SecretMasker.sanitizeText(p.description))
                        put("imageUrl", BaleFileReference.stripTokenToFilePath(p.imageUrl).orEmpty())
                        put("paymentUrl", p.paymentUrl?.takeIf { !BaleFileReference.containsBotToken(it) }.orEmpty())
                        put("featured", p.featured)
                        put("createdAt", p.createdAt)
                        put("updatedAt", p.updatedAt)
                    })
                }
            })

            put("payment_links", JSONArray().apply {
                db.paymentLinkDao().getAllOnce().forEach { l ->
                    put(JSONObject().apply {
                        put("id", l.id)
                        put("userId", l.userId)
                        put("title", SecretMasker.sanitizeText(l.title))
                        put("customerName", SecretMasker.sanitizeText(l.customerName))
                        put("customerChatId", l.customerChatId)
                        put("productName", SecretMasker.sanitizeText(l.productName))
                        put("amountToman", l.amountToman)
                        put("gatewayType", l.gatewayType)
                        put("url", SecretMasker.sanitizeText(l.url))
                        put("trackingCode", l.trackingCode)
                        put("status", l.status)
                        put("createdAt", l.createdAt)
                        put("updatedAt", l.updatedAt)
                    })
                }
            })

            put("broadcast_logs", JSONArray().apply {
                db.broadcastLogDao().getAllOnce().forEach { b ->
                    put(JSONObject().apply {
                        put("id", b.id)
                        put("userId", b.userId)
                        put("title", SecretMasker.sanitizeText(b.title))
                        put("messageText", SecretMasker.sanitizeText(b.messageText))
                        put("category", b.category)
                        put("hasPhoto", b.hasPhoto)
                        put("photoLabel", SecretMasker.sanitizeText(b.photoLabel))
                        put("paymentUrl", SecretMasker.sanitizeText(b.paymentUrl))
                        put("recipientCount", b.recipientCount)
                        put("deliveredCount", b.deliveredCount)
                        put("failedCount", b.failedCount)
                        put("status", b.status)
                        put("createdAt", b.createdAt)
                        put("updatedAt", b.updatedAt)
                    })
                }
            })

            put("message_templates", JSONArray().apply {
                db.messageTemplateDao().getAllOnce().forEach { t ->
                    put(JSONObject().apply {
                        put("id", t.id)
                        put("title", SecretMasker.sanitizeText(t.title))
                        put("category", t.category)
                        put("body", SecretMasker.sanitizeText(t.body))
                        put("updatedAt", t.updatedAt)
                    })
                }
            })

            put("ai_knowledge", JSONArray().apply {
                db.aiKnowledgeDao().getAllOnce().forEach { k ->
                    put(JSONObject().apply {
                        put("id", k.id)
                        put("title", SecretMasker.sanitizeText(k.title))
                        put("category", k.category)
                        put("content", SecretMasker.sanitizeText(k.content))
                        put("enabled", k.enabled)
                        put("updatedAt", k.updatedAt)
                    })
                }
            })

            put("content_drafts", JSONArray().apply {
                db.contentDraftDao().getAllOnce().forEach { d ->
                    put(JSONObject().apply {
                        put("id", d.id)
                        put("title", SecretMasker.sanitizeText(d.title))
                        put("channel", d.channel)
                        put("body", SecretMasker.sanitizeText(d.body))
                        put("status", d.status)
                        put("updatedAt", d.updatedAt)
                    })
                }
            })
        }
        root.toString(2)
    }

    suspend fun exportToUri(context: Context, uri: Uri): Result<Int> = withContext(Dispatchers.IO) {
        runCatching {
            val json = exportToJson()
            val out = context.contentResolver.openOutputStream(uri)
                ?: throw IllegalStateException("دسترسی به فایل انتخاب‌شده ممکن نشد.")
            out.use { stream ->
                stream.write(json.toByteArray(Charsets.UTF_8))
                stream.flush()
            }
            json.length
        }
    }

    /**
     * Parses, validates (JSON syntax, supported `schemaVersion`, and strict HTTPS payment links),
     * and returns a manager preview WITHOUT modifying DataStore or Room.
     */
    suspend fun previewFromJson(rawJson: String): Result<BackupRestorePreview> = withContext(Dispatchers.IO) {
        runCatching {
            val root = parseRootObjectStrictly(rawJson)
            val appId = root.optStrictString("app")
            if (appId != EXPECTED_APP_ID) {
                throw BackupValidationException("فایل انتخاب‌شده نسخه پشتیبان معتبر چرم‌یار بله نیست.")
            }
            val schemaVersion = parseSupportedSchemaVersion(root)
            val exportedAtEpochMs = if (root.has("exportedAtEpochMs") && !root.isNull("exportedAtEpochMs")) {
                root.optLong("exportedAtEpochMs", 0L).takeIf { it > 0L }
            } else {
                null
            }

            val currentSettings = preferencesRepository.settingsFlow.firstOrNull() ?: BotSettings()
            val now = System.currentTimeMillis()
            val tablePaymentPreviews = mutableListOf<BackupPaymentLinkPreviewItem>()

            val validatedSettings = if (root.has("settings") && !root.isNull("settings")) {
                val s = root.get("settings") as? JSONObject
                    ?: throw BackupValidationException("بخش تنظیمات در فایل پشتیبان ساختار معتبری ندارد.")
                val rawShopName = s.optStrictString("shopName")
                val rawWelcome = s.optStrictString("welcomeMessage")
                val validDefaultGateway = BackupPaymentUrlValidator.requireValidOptional(
                    s.optStrictString("defaultCardOrGateway"),
                    "لینک درگاه پیش‌فرض"
                )
                val validSnappPay = BackupPaymentUrlValidator.requireValidOptional(
                    s.optStrictString("snappPayUrl"),
                    "لینک پرداخت اسنپ‌پی"
                )
                val validTorobPay = BackupPaymentUrlValidator.requireValidOptional(
                    s.optStrictString("torobPayUrl"),
                    "لینک پرداخت ترب‌پی"
                )
                val validDigiPay = BackupPaymentUrlValidator.requireValidOptional(
                    s.optStrictString("digiPayUrl"),
                    "لینک پرداخت دیجی‌پی"
                )
                ValidatedBackupSettings(
                    shopName = rawShopName,
                    welcomeMessage = rawWelcome,
                    defaultGateway = validDefaultGateway,
                    snappPayUrl = validSnappPay,
                    torobPayUrl = validTorobPay,
                    digiPayUrl = validDigiPay,
                    aiAutoAssist = s.optBoolean("aiAutoAssistEnabled", true),
                    autoVoiceReply = s.optBoolean("autoVoiceReplyEnabled", true)
                )
            } else {
                null
            }

            val botMessages = root.optValidatedArray("bot_messages") { o, idx ->
                val messageKey = o.requireNonBlankString("messageKey", "پیام‌های ربات", idx)
                BotMessageEntity(
                    messageKey = messageKey,
                    updateId = o.optLong("updateId"),
                    messageId = o.optLong("messageId"),
                    chatId = o.optStrictString("chatId"),
                    senderName = o.optStrictString("senderName"),
                    senderUsername = o.optStrictString("senderUsername"),
                    text = SecretMasker.sanitizeText(o.optStrictString("text")),
                    photoFileId = o.optStrictString("photoFileId").ifBlank { null },
                    photoDownloadUrl = BaleFileReference.stripTokenToFilePath(o.optStrictString("photoDownloadUrl")),
                    voiceFileId = o.optStrictString("voiceFileId").ifBlank { null },
                    voiceDownloadUrl = BaleFileReference.stripTokenToFilePath(o.optStrictString("voiceDownloadUrl")),
                    voiceDurationSec = o.optInt("voiceDurationSec"),
                    dateEpochSeconds = o.optLong("dateEpochSeconds"),
                    matchedRuleTitle = o.optStrictString("matchedRuleTitle").ifBlank { null },
                    autoReplied = o.optBoolean("autoReplied"),
                    fromSeller = o.optBoolean("fromSeller"),
                    replySource = o.optStrictString("replySource")
                )
            }

            val savedChats = root.optValidatedArray("saved_chats") { o, idx ->
                SavedChatEntity(
                    id = o.requireNonBlankString("id", "مخاطبان ذخیره‌شده", idx),
                    userId = o.optStrictString("userId", "local_device_user"),
                    chatId = o.optStrictString("chatId"),
                    displayName = o.optStrictString("displayName"),
                    username = o.optStrictString("username"),
                    segment = o.optStrictString("segment", "GENERAL"),
                    notes = o.optStrictString("notes"),
                    createdAt = o.optLong("createdAt", now),
                    updatedAt = o.optLong("updatedAt", now)
                )
            }

            val autoReplyRules = root.optValidatedArray("auto_reply_rules") { o, idx ->
                val title = o.optStrictString("title")
                val rawLink = o.optStrictString("paymentLink")
                val validatedLink = validateTablePaymentLinkOrStripBotToken(
                    rawUrl = rawLink,
                    fieldLabelFa = "لینک پرداخت قانون «${title.ifBlank { "#${idx + 1}" }}»"
                )
                if (!validatedLink.isNullOrEmpty()) {
                    tablePaymentPreviews += BackupPaymentLinkPreviewItem(
                        labelFa = "قانون: ${title.ifBlank { "#${idx + 1}" }}",
                        currentUrl = "",
                        incomingUrl = validatedLink,
                        isFromSettings = false
                    )
                }
                AutoReplyRuleEntity(
                    id = o.requireNonBlankString("id", "قوانین پاسخ خودکار", idx),
                    userId = o.optStrictString("userId", "local_device_user"),
                    title = title,
                    keywords = o.optStrictString("keywords"),
                    matchType = o.optStrictString("matchType", "CONTAINS"),
                    category = o.optStrictString("category", "SALES"),
                    replyText = SecretMasker.sanitizeText(o.optStrictString("replyText")),
                    paymentLink = validatedLink,
                    photoUrl = BaleFileReference.stripTokenToFilePath(o.optStrictString("photoUrl")),
                    active = o.optBoolean("active", true),
                    triggerCount = o.optLong("triggerCount", 0L),
                    createdAt = o.optLong("createdAt", now),
                    updatedAt = o.optLong("updatedAt", now)
                )
            }

            val leatherProducts = root.optValidatedArray("leather_products") { o, idx ->
                val title = o.optStrictString("title")
                val rawPayUrl = o.optStrictString("paymentUrl")
                val validatedPayUrl = validateTablePaymentLinkOrStripBotToken(
                    rawUrl = rawPayUrl,
                    fieldLabelFa = "لینک پرداخت محصول «${title.ifBlank { "#${idx + 1}" }}»"
                )
                if (!validatedPayUrl.isNullOrEmpty()) {
                    tablePaymentPreviews += BackupPaymentLinkPreviewItem(
                        labelFa = "محصول: ${title.ifBlank { "#${idx + 1}" }}",
                        currentUrl = "",
                        incomingUrl = validatedPayUrl,
                        isFromSettings = false
                    )
                }
                LeatherProductEntity(
                    id = o.requireNonBlankString("id", "محصولات چرم", idx),
                    userId = o.optStrictString("userId", "local_device_user"),
                    title = title,
                    category = o.optStrictString("category", "BAGS_MEN"),
                    leatherType = o.optStrictString("leatherType", "COWHIDE"),
                    priceToman = o.optLong("priceToman", 0L),
                    stockCount = o.optLong("stockCount", 0L),
                    sizes = o.optStrictString("sizes"),
                    colors = o.optStrictString("colors"),
                    description = SecretMasker.sanitizeText(o.optStrictString("description")),
                    imageUrl = BaleFileReference.stripTokenToFilePath(o.optStrictString("imageUrl")),
                    paymentUrl = validatedPayUrl,
                    featured = o.optBoolean("featured", false),
                    createdAt = o.optLong("createdAt", now),
                    updatedAt = o.optLong("updatedAt", now)
                )
            }

            val paymentLinks = root.optValidatedArray("payment_links") { o, idx ->
                val title = o.optStrictString("title")
                val rawUrl = o.optStrictString("url")
                val validatedUrl = BackupPaymentUrlValidator.requireValidOptional(
                    rawUrl = rawUrl,
                    fieldLabelFa = "لینک پرداخت «${title.ifBlank { "#${idx + 1}" }}»"
                )
                if (validatedUrl.isNotEmpty()) {
                    tablePaymentPreviews += BackupPaymentLinkPreviewItem(
                        labelFa = "فاکتور: ${title.ifBlank { "#${idx + 1}" }}",
                        currentUrl = "",
                        incomingUrl = validatedUrl,
                        isFromSettings = false
                    )
                }
                PaymentLinkEntity(
                    id = o.requireNonBlankString("id", "لینک‌های پرداخت", idx),
                    userId = o.optStrictString("userId", "local_device_user"),
                    title = title,
                    customerName = o.optStrictString("customerName"),
                    customerChatId = o.optStrictString("customerChatId"),
                    productName = o.optStrictString("productName"),
                    amountToman = o.optLong("amountToman", 0L),
                    gatewayType = o.optStrictString("gatewayType", "BALE_WALLET"),
                    url = validatedUrl,
                    trackingCode = o.optStrictString("trackingCode"),
                    status = o.optStrictString("status", "PENDING"),
                    createdAt = o.optLong("createdAt", now),
                    updatedAt = o.optLong("updatedAt", now)
                )
            }

            val broadcastLogs = root.optValidatedArray("broadcast_logs") { o, idx ->
                val title = o.optStrictString("title")
                val rawUrl = o.optStrictString("paymentUrl")
                val validatedUrl = validateTablePaymentLinkOrStripBotToken(
                    rawUrl = rawUrl,
                    fieldLabelFa = "لینک پرداخت ارسال گروهی «${title.ifBlank { "#${idx + 1}" }}»"
                ).orEmpty()
                if (validatedUrl.isNotEmpty()) {
                    tablePaymentPreviews += BackupPaymentLinkPreviewItem(
                        labelFa = "ارسال گروهی: ${title.ifBlank { "#${idx + 1}" }}",
                        currentUrl = "",
                        incomingUrl = validatedUrl,
                        isFromSettings = false
                    )
                }
                BroadcastLogEntity(
                    id = o.requireNonBlankString("id", "گزارش‌های ارسال گروهی", idx),
                    userId = o.optStrictString("userId", "local_device_user"),
                    title = title,
                    messageText = o.optStrictString("messageText"),
                    category = o.optStrictString("category", "ALL"),
                    hasPhoto = o.optBoolean("hasPhoto", false),
                    photoLabel = o.optStrictString("photoLabel"),
                    paymentUrl = validatedUrl,
                    recipientCount = o.optLong("recipientCount", 0L),
                    deliveredCount = o.optLong("deliveredCount", 0L),
                    failedCount = o.optLong("failedCount", 0L),
                    status = o.optStrictString("status", "SENT"),
                    createdAt = o.optLong("createdAt", now),
                    updatedAt = o.optLong("updatedAt", now)
                )
            }

            val messageTemplates = root.optValidatedArray("message_templates") { o, idx ->
                MessageTemplateEntity(
                    id = o.requireNonBlankString("id", "قالب‌های پیام", idx),
                    title = o.optStrictString("title"),
                    category = o.optStrictString("category"),
                    body = o.optStrictString("body"),
                    updatedAt = o.optLong("updatedAt", now)
                )
            }

            val aiKnowledge = root.optValidatedArray("ai_knowledge") { o, idx ->
                AiKnowledgeEntity(
                    id = o.requireNonBlankString("id", "پایگاه دانش AI", idx),
                    title = o.optStrictString("title"),
                    category = o.optStrictString("category"),
                    content = o.optStrictString("content"),
                    enabled = o.optBoolean("enabled", true),
                    updatedAt = o.optLong("updatedAt", now)
                )
            }

            val contentDrafts = root.optValidatedArray("content_drafts") { o, idx ->
                ContentDraftEntity(
                    id = o.requireNonBlankString("id", "پیش‌نویس‌های محتوا", idx),
                    title = o.optStrictString("title"),
                    channel = o.optStrictString("channel"),
                    body = o.optStrictString("body"),
                    status = o.optStrictString("status"),
                    updatedAt = o.optLong("updatedAt", now)
                )
            }

            val payload = ValidatedBackupPayload(
                schemaVersion = schemaVersion,
                settings = validatedSettings,
                botMessages = botMessages,
                savedChats = savedChats,
                autoReplyRules = autoReplyRules,
                leatherProducts = leatherProducts,
                paymentLinks = paymentLinks,
                broadcastLogs = broadcastLogs,
                messageTemplates = messageTemplates,
                aiKnowledge = aiKnowledge,
                contentDrafts = contentDrafts
            )

            val settingsPaymentLinks = if (validatedSettings != null) {
                listOf(
                    BackupPaymentLinkPreviewItem(
                        labelFa = "لینک درگاه پیش‌فرض",
                        currentUrl = currentSettings.defaultCardOrGateway,
                        incomingUrl = validatedSettings.defaultGateway,
                        isFromSettings = true
                    ),
                    BackupPaymentLinkPreviewItem(
                        labelFa = "اسنپ‌پی",
                        currentUrl = currentSettings.snappPayUrl,
                        incomingUrl = validatedSettings.snappPayUrl,
                        isFromSettings = true
                    ),
                    BackupPaymentLinkPreviewItem(
                        labelFa = "ترب‌پی",
                        currentUrl = currentSettings.torobPayUrl,
                        incomingUrl = validatedSettings.torobPayUrl,
                        isFromSettings = true
                    ),
                    BackupPaymentLinkPreviewItem(
                        labelFa = "دیجی‌پی",
                        currentUrl = currentSettings.digiPayUrl,
                        incomingUrl = validatedSettings.digiPayUrl,
                        isFromSettings = true
                    )
                )
            } else {
                emptyList()
            }

            val counts = linkedMapOf<String, Int>().apply {
                if (leatherProducts.isNotEmpty()) put("محصولات", leatherProducts.size)
                if (savedChats.isNotEmpty()) put("مخاطبان", savedChats.size)
                if (autoReplyRules.isNotEmpty()) put("قوانین پاسخ خودکار", autoReplyRules.size)
                if (paymentLinks.isNotEmpty()) put("لینک‌های پرداخت", paymentLinks.size)
                if (botMessages.isNotEmpty()) put("پیام‌های ربات", botMessages.size)
                if (broadcastLogs.isNotEmpty()) put("ارسال‌های گروهی", broadcastLogs.size)
                if (messageTemplates.isNotEmpty()) put("قالب‌های پیام", messageTemplates.size)
                if (aiKnowledge.isNotEmpty()) put("دانش هوش مصنوعی", aiKnowledge.size)
                if (contentDrafts.isNotEmpty()) put("پیش‌نویس محتوا", contentDrafts.size)
            }

            BackupRestorePreview(
                schemaVersion = schemaVersion,
                exportedAtEpochMs = exportedAtEpochMs,
                currentShopName = currentSettings.shopName,
                incomingShopName = validatedSettings?.shopName?.takeIf { it.isNotBlank() },
                settingsPaymentLinks = settingsPaymentLinks,
                tablePaymentLinks = tablePaymentPreviews,
                recordCountsBySection = counts,
                totalRecords = payload.totalRecords,
                payload = payload
            )
        }
    }

    suspend fun previewFromUri(context: Context, uri: Uri): Result<BackupRestorePreview> = withContext(Dispatchers.IO) {
        runCatching {
            val input = context.contentResolver.openInputStream(uri)
                ?: throw BackupValidationException("خواندن فایل پشتیبان ممکن نشد.")
            val raw = input.bufferedReader(Charsets.UTF_8).use { it.readText() }
            previewFromJson(raw).getOrThrow()
        }
    }

    /**
     * Applies a previously parsed and manager-confirmed [BackupRestorePreview] to DataStore and Room.
     */
    suspend fun applyPreview(preview: BackupRestorePreview): Result<BackupRestoreSummary> = withContext(Dispatchers.IO) {
        runCatching {
            val payload = preview.payload
            payload.settings?.let { s ->
                preferencesRepository.restoreNonSensitiveSettings(
                    shopName = s.shopName,
                    welcomeMessage = s.welcomeMessage,
                    defaultGateway = s.defaultGateway,
                    snappPayUrl = s.snappPayUrl,
                    torobPayUrl = s.torobPayUrl,
                    digiPayUrl = s.digiPayUrl,
                    aiAutoAssist = s.aiAutoAssist,
                    autoVoiceReply = s.autoVoiceReply
                )
            }

            if (payload.botMessages.isNotEmpty()) db.botMessageDao().upsertAll(payload.botMessages)
            if (payload.savedChats.isNotEmpty()) db.savedChatDao().upsertAll(payload.savedChats)
            if (payload.autoReplyRules.isNotEmpty()) db.autoReplyRuleDao().upsertAll(payload.autoReplyRules)
            if (payload.leatherProducts.isNotEmpty()) db.leatherProductDao().upsertAll(payload.leatherProducts)
            if (payload.paymentLinks.isNotEmpty()) db.paymentLinkDao().upsertAll(payload.paymentLinks)
            if (payload.broadcastLogs.isNotEmpty()) db.broadcastLogDao().upsertAll(payload.broadcastLogs)
            if (payload.messageTemplates.isNotEmpty()) db.messageTemplateDao().upsertAll(payload.messageTemplates)
            if (payload.aiKnowledge.isNotEmpty()) db.aiKnowledgeDao().upsertAll(payload.aiKnowledge)
            if (payload.contentDrafts.isNotEmpty()) db.contentDraftDao().upsertAll(payload.contentDrafts)

            BackupRestoreSummary(
                restoredRecords = payload.totalRecords,
                schemaVersion = payload.schemaVersion
            )
        }
    }

    /**
     * Direct validate-then-restore convenience method for programmatic callers and tests.
     * Enforces identical strict JSON, `schemaVersion`, and payment URL validation before any write.
     */
    suspend fun restoreFromJson(rawJson: String): Result<BackupRestoreSummary> = withContext(Dispatchers.IO) {
        runCatching {
            val preview = previewFromJson(rawJson).getOrThrow()
            applyPreview(preview).getOrThrow()
        }
    }

    suspend fun restoreFromUri(context: Context, uri: Uri): Result<BackupRestoreSummary> = withContext(Dispatchers.IO) {
        runCatching {
            val preview = previewFromUri(context, uri).getOrThrow()
            applyPreview(preview).getOrThrow()
        }
    }

    private fun parseRootObjectStrictly(rawJson: String): JSONObject {
        val trimmed = rawJson.trim()
        if (trimmed.isEmpty()) {
            throw BackupValidationException("فایل پشتیبان خالی است یا ساختار JSON معتبری ندارد.")
        }
        return try {
            val tokener = JSONTokener(trimmed)
            val parsed = tokener.nextValue()
            if (parsed !is JSONObject) {
                throw BackupValidationException("فایل پشتیبان خراب است یا ساختار JSON معتبری ندارد.")
            }
            if (tokener.nextClean() != '\u0000') {
                throw BackupValidationException("فایل پشتیبان خراب است و داده‌های اضافی نامعتبر در انتهای JSON دارد.")
            }
            parsed
        } catch (e: BackupValidationException) {
            throw e
        } catch (e: JSONException) {
            throw BackupValidationException("فایل پشتیبان خراب است یا ساختار JSON معتبری ندارد.", e)
        }
    }

    private fun parseSupportedSchemaVersion(root: JSONObject): Int {
        if (!root.has("schemaVersion") || root.isNull("schemaVersion")) {
            throw BackupValidationException("نسخه فایل پشتیبان (schemaVersion) مشخص نشده است و قابل بازیابی نیست.")
        }
        val raw = root.get("schemaVersion")
        val version = when (raw) {
            is Int -> raw
            is Long -> {
                if (raw in Int.MIN_VALUE..Int.MAX_VALUE) raw.toInt()
                else throw BackupValidationException("نسخه فایل پشتیبان (schemaVersion) نامعتبر است.")
            }
            else -> throw BackupValidationException("نسخه فایل پشتیبان (schemaVersion) نامعتبر است.")
        }
        if (version !in SUPPORTED_SCHEMA_VERSIONS) {
            throw BackupValidationException(
                "نسخه فایل پشتیبان (نسخه $version) ناشناخته یا پشتیبانی‌نشده است. نسخه‌های مجاز: ۱ و ۲."
            )
        }
        return version
    }

    private fun validateTablePaymentLinkOrStripBotToken(rawUrl: String, fieldLabelFa: String): String? {
        if (rawUrl.isEmpty()) return null
        // Preserve legacy bot-token stripping for historical table rows that stored a Bale file URL in paymentUrl
        if (BaleFileReference.containsBotToken(rawUrl)) return null
        return BackupPaymentUrlValidator.requireValidOptional(rawUrl, fieldLabelFa).ifEmpty { null }
    }

    private fun JSONObject.optStrictString(key: String, defaultValue: String = ""): String {
        if (!has(key) || isNull(key)) return defaultValue
        val value = get(key)
        if (value is String) return value
        throw BackupValidationException("مقدار فیلد «$key» در فایل پشتیبان خراب یا نامعتبر است.")
    }

    private fun JSONObject.requireNonBlankString(key: String, sectionFa: String, index: Int): String {
        val value = optStrictString(key)
        if (value.isBlank()) {
            throw BackupValidationException("شناسه «$key» در رکورد شماره ${index + 1} از بخش «$sectionFa» نامعتبر است.")
        }
        return value
    }

    private inline fun <T> JSONObject.optValidatedArray(
        key: String,
        mapper: (JSONObject, Int) -> T
    ): List<T> {
        if (!has(key) || isNull(key)) return emptyList()
        val arr = get(key) as? JSONArray
            ?: throw BackupValidationException("ساختار بخش «$key» در فایل پشتیبان خراب است.")
        return List(arr.length()) { index ->
            val obj = arr.optJSONObject(index)
                ?: throw BackupValidationException("رکورد شماره ${index + 1} در بخش «$key» ساختار JSON معتبری ندارد.")
            mapper(obj, index)
        }
    }
}
