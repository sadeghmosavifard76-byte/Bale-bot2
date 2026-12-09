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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

data class BackupRestoreSummary(
    val restoredRecords: Int,
    val schemaVersion: Int
)

/**
 * Storage Access Framework (SAF) JSON backup & restore utility.
 * Requires ZERO storage permissions and STRICTLY excludes all sensitive tokens/API keys.
 */
class BackupManager(
    private val db: CharmYarDatabase,
    private val preferencesRepository: BotPreferencesRepository
) {
    suspend fun exportToJson(): String = withContext(Dispatchers.IO) {
        val settings = preferencesRepository.settingsFlow.firstOrNull() ?: BotSettings()
        val root = JSONObject().apply {
            put("app", "charmyar_bale")
            put("schemaVersion", 2)
            put("exportedAtEpochMs", System.currentTimeMillis())

            // Non-sensitive shop settings ONLY — NEVER export tokens, API keys, card numbers, or merchant IDs
            put("settings", JSONObject().apply {
                put("shopName", settings.shopName)
                put("welcomeMessage", settings.welcomeMessage)
                put("defaultCardOrGateway", SecretMasker.sanitizeText(settings.defaultCardOrGateway))
                put("snappPayUrl", settings.snappPayUrl)
                put("torobPayUrl", settings.torobPayUrl)
                put("digiPayUrl", settings.digiPayUrl)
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
                        put("senderName", m.senderName)
                        put("senderUsername", m.senderUsername)
                        put("text", SecretMasker.sanitizeText(m.text))
                        put("photoFileId", m.photoFileId.orEmpty())
                        put("photoDownloadUrl", SecretMasker.sanitizeText(m.photoDownloadUrl))
                        put("voiceFileId", m.voiceFileId.orEmpty())
                        put("voiceDownloadUrl", SecretMasker.sanitizeText(m.voiceDownloadUrl))
                        put("voiceDurationSec", m.voiceDurationSec)
                        put("dateEpochSeconds", m.dateEpochSeconds)
                        put("matchedRuleTitle", m.matchedRuleTitle.orEmpty())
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
                        put("displayName", c.displayName)
                        put("username", c.username)
                        put("segment", c.segment)
                        put("notes", c.notes)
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
                        put("title", r.title)
                        put("keywords", r.keywords)
                        put("matchType", r.matchType)
                        put("category", r.category)
                        put("replyText", r.replyText)
                        put("paymentLink", r.paymentLink.orEmpty())
                        put("photoUrl", r.photoUrl.orEmpty())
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
                        put("title", p.title)
                        put("category", p.category)
                        put("leatherType", p.leatherType)
                        put("priceToman", p.priceToman)
                        put("stockCount", p.stockCount)
                        put("sizes", p.sizes)
                        put("colors", p.colors)
                        put("description", p.description)
                        put("imageUrl", p.imageUrl.orEmpty())
                        put("paymentUrl", p.paymentUrl.orEmpty())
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
                        put("title", l.title)
                        put("customerName", l.customerName)
                        put("customerChatId", l.customerChatId)
                        put("productName", l.productName)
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
                        put("title", b.title)
                        put("messageText", b.messageText)
                        put("category", b.category)
                        put("hasPhoto", b.hasPhoto)
                        put("photoLabel", b.photoLabel)
                        put("paymentUrl", b.paymentUrl)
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
                        put("title", t.title)
                        put("category", t.category)
                        put("body", t.body)
                        put("updatedAt", t.updatedAt)
                    })
                }
            })

            put("ai_knowledge", JSONArray().apply {
                db.aiKnowledgeDao().getAllOnce().forEach { k ->
                    put(JSONObject().apply {
                        put("id", k.id)
                        put("title", k.title)
                        put("category", k.category)
                        put("content", k.content)
                        put("enabled", k.enabled)
                        put("updatedAt", k.updatedAt)
                    })
                }
            })

            put("content_drafts", JSONArray().apply {
                db.contentDraftDao().getAllOnce().forEach { d ->
                    put(JSONObject().apply {
                        put("id", d.id)
                        put("title", d.title)
                        put("channel", d.channel)
                        put("body", d.body)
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

    suspend fun restoreFromJson(rawJson: String): Result<BackupRestoreSummary> = withContext(Dispatchers.IO) {
        runCatching {
            val root = JSONObject(rawJson)
            require(root.optString("app") == "charmyar_bale") {
                "فایل انتخاب‌شده نسخه پشتیبان معتبر چرم‌یار بله نیست."
            }
            val schemaVersion = root.optInt("schemaVersion", 1)
            val now = System.currentTimeMillis()
            var count = 0

            root.optJSONObject("settings")?.let { s ->
                preferencesRepository.restoreNonSensitiveSettings(
                    shopName = s.optString("shopName"),
                    welcomeMessage = s.optString("welcomeMessage"),
                    defaultGateway = s.optString("defaultCardOrGateway"),
                    cardNumber = s.optString("cardNumber"),
                    cardOwnerName = s.optString("cardOwnerName"),
                    snappPayUrl = s.optString("snappPayUrl"),
                    torobPayUrl = s.optString("torobPayUrl"),
                    digiPayUrl = s.optString("digiPayUrl"),
                    aiAutoAssist = s.optBoolean("aiAutoAssistEnabled", true),
                    autoVoiceReply = s.optBoolean("autoVoiceReplyEnabled", false)
                )
            }

            root.optJSONArray("bot_messages")?.let { arr ->
                val list = List(arr.length()) { i ->
                    val o = arr.getJSONObject(i)
                    BotMessageEntity(
                        messageKey = o.getString("messageKey"),
                        updateId = o.optLong("updateId"),
                        messageId = o.optLong("messageId"),
                        chatId = o.optString("chatId"),
                        senderName = o.optString("senderName"),
                        senderUsername = o.optString("senderUsername"),
                        text = o.optString("text"),
                        photoFileId = o.optString("photoFileId").ifBlank { null },
                        photoDownloadUrl = o.optString("photoDownloadUrl").ifBlank { null },
                        voiceFileId = o.optString("voiceFileId").ifBlank { null },
                        voiceDownloadUrl = o.optString("voiceDownloadUrl").ifBlank { null },
                        voiceDurationSec = o.optInt("voiceDurationSec"),
                        dateEpochSeconds = o.optLong("dateEpochSeconds"),
                        matchedRuleTitle = o.optString("matchedRuleTitle").ifBlank { null },
                        autoReplied = o.optBoolean("autoReplied"),
                        fromSeller = o.optBoolean("fromSeller"),
                        replySource = o.optString("replySource")
                    )
                }
                if (list.isNotEmpty()) {
                    db.botMessageDao().upsertAll(list)
                    count += list.size
                }
            }

            root.optJSONArray("saved_chats")?.let { arr ->
                val list = List(arr.length()) { i ->
                    val o = arr.getJSONObject(i)
                    SavedChatEntity(
                        id = o.getString("id"),
                        userId = o.optString("userId", "local_device_user"),
                        chatId = o.optString("chatId"),
                        displayName = o.optString("displayName"),
                        username = o.optString("username"),
                        segment = o.optString("segment", "GENERAL"),
                        notes = o.optString("notes"),
                        createdAt = o.optLong("createdAt", now),
                        updatedAt = o.optLong("updatedAt", now)
                    )
                }
                if (list.isNotEmpty()) {
                    db.savedChatDao().upsertAll(list)
                    count += list.size
                }
            }

            root.optJSONArray("auto_reply_rules")?.let { arr ->
                val list = List(arr.length()) { i ->
                    val o = arr.getJSONObject(i)
                    AutoReplyRuleEntity(
                        id = o.getString("id"),
                        userId = o.optString("userId", "local_device_user"),
                        title = o.optString("title"),
                        keywords = o.optString("keywords"),
                        matchType = o.optString("matchType", "CONTAINS"),
                        category = o.optString("category", "SALES"),
                        replyText = o.optString("replyText"),
                        paymentLink = o.optString("paymentLink").ifBlank { null },
                        photoUrl = o.optString("photoUrl").ifBlank { null },
                        active = o.optBoolean("active", true),
                        triggerCount = o.optLong("triggerCount", 0L),
                        createdAt = o.optLong("createdAt", now),
                        updatedAt = o.optLong("updatedAt", now)
                    )
                }
                if (list.isNotEmpty()) {
                    db.autoReplyRuleDao().upsertAll(list)
                    count += list.size
                }
            }

            root.optJSONArray("leather_products")?.let { arr ->
                val list = List(arr.length()) { i ->
                    val o = arr.getJSONObject(i)
                    LeatherProductEntity(
                        id = o.getString("id"),
                        userId = o.optString("userId", "local_device_user"),
                        title = o.optString("title"),
                        category = o.optString("category", "BAGS_MEN"),
                        leatherType = o.optString("leatherType", "COWHIDE"),
                        priceToman = o.optLong("priceToman", 0L),
                        stockCount = o.optLong("stockCount", 0L),
                        sizes = o.optString("sizes"),
                        colors = o.optString("colors"),
                        description = o.optString("description"),
                        imageUrl = o.optString("imageUrl").ifBlank { null },
                        paymentUrl = o.optString("paymentUrl").ifBlank { null },
                        featured = o.optBoolean("featured", false),
                        createdAt = o.optLong("createdAt", now),
                        updatedAt = o.optLong("updatedAt", now)
                    )
                }
                if (list.isNotEmpty()) {
                    db.leatherProductDao().upsertAll(list)
                    count += list.size
                }
            }

            root.optJSONArray("payment_links")?.let { arr ->
                val list = List(arr.length()) { i ->
                    val o = arr.getJSONObject(i)
                    PaymentLinkEntity(
                        id = o.getString("id"),
                        userId = o.optString("userId", "local_device_user"),
                        title = o.optString("title"),
                        customerName = o.optString("customerName"),
                        customerChatId = o.optString("customerChatId"),
                        productName = o.optString("productName"),
                        amountToman = o.optLong("amountToman", 0L),
                        gatewayType = o.optString("gatewayType", "BALE_WALLET"),
                        url = o.optString("url"),
                        trackingCode = o.optString("trackingCode"),
                        status = o.optString("status", "PENDING"),
                        createdAt = o.optLong("createdAt", now),
                        updatedAt = o.optLong("updatedAt", now)
                    )
                }
                if (list.isNotEmpty()) {
                    db.paymentLinkDao().upsertAll(list)
                    count += list.size
                }
            }

            root.optJSONArray("broadcast_logs")?.let { arr ->
                val list = List(arr.length()) { i ->
                    val o = arr.getJSONObject(i)
                    BroadcastLogEntity(
                        id = o.getString("id"),
                        userId = o.optString("userId", "local_device_user"),
                        title = o.optString("title"),
                        messageText = o.optString("messageText"),
                        category = o.optString("category", "ALL"),
                        hasPhoto = o.optBoolean("hasPhoto", false),
                        photoLabel = o.optString("photoLabel"),
                        paymentUrl = o.optString("paymentUrl"),
                        recipientCount = o.optLong("recipientCount", 0L),
                        deliveredCount = o.optLong("deliveredCount", 0L),
                        failedCount = o.optLong("failedCount", 0L),
                        status = o.optString("status", "SENT"),
                        createdAt = o.optLong("createdAt", now),
                        updatedAt = o.optLong("updatedAt", now)
                    )
                }
                if (list.isNotEmpty()) {
                    db.broadcastLogDao().upsertAll(list)
                    count += list.size
                }
            }

            root.optJSONArray("message_templates")?.let { arr ->
                val list = List(arr.length()) { i ->
                    val o = arr.getJSONObject(i)
                    MessageTemplateEntity(
                        id = o.getString("id"),
                        title = o.optString("title"),
                        category = o.optString("category"),
                        body = o.optString("body"),
                        updatedAt = o.optLong("updatedAt", now)
                    )
                }
                if (list.isNotEmpty()) {
                    db.messageTemplateDao().upsertAll(list)
                    count += list.size
                }
            }

            root.optJSONArray("ai_knowledge")?.let { arr ->
                val list = List(arr.length()) { i ->
                    val o = arr.getJSONObject(i)
                    AiKnowledgeEntity(
                        id = o.getString("id"),
                        title = o.optString("title"),
                        category = o.optString("category"),
                        content = o.optString("content"),
                        enabled = o.optBoolean("enabled", true),
                        updatedAt = o.optLong("updatedAt", now)
                    )
                }
                if (list.isNotEmpty()) {
                    db.aiKnowledgeDao().upsertAll(list)
                    count += list.size
                }
            }

            root.optJSONArray("content_drafts")?.let { arr ->
                val list = List(arr.length()) { i ->
                    val o = arr.getJSONObject(i)
                    ContentDraftEntity(
                        id = o.getString("id"),
                        title = o.optString("title"),
                        channel = o.optString("channel"),
                        body = o.optString("body"),
                        status = o.optString("status"),
                        updatedAt = o.optLong("updatedAt", now)
                    )
                }
                if (list.isNotEmpty()) {
                    db.contentDraftDao().upsertAll(list)
                    count += list.size
                }
            }

            BackupRestoreSummary(restoredRecords = count, schemaVersion = schemaVersion)
        }
    }

    suspend fun restoreFromUri(context: Context, uri: Uri): Result<BackupRestoreSummary> = withContext(Dispatchers.IO) {
        runCatching {
            val input = context.contentResolver.openInputStream(uri)
                ?: throw IllegalStateException("خواندن فایل پشتیبان ممکن نشد.")
            val raw = input.bufferedReader(Charsets.UTF_8).use { it.readText() }
            restoreFromJson(raw).getOrThrow()
        }
    }
}
