package com.example.data.local

import android.content.Context
import com.example.crm.CrmIntelligence
import com.example.data.local.database.CharmYarDatabase
import com.example.data.local.database.dao.BotMessageDao
import com.example.data.local.database.entities.BotMessageEntity
import com.example.data.model.CrmCustomerThread
import com.example.data.model.CrmTopic
import com.example.data.model.IncomingBaleMessage
import com.example.data.remote.BaleFileReference
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

private data class ThreadMetadata(
    val starred: Boolean = false,
    val lastReadEpoch: Long = 0L,
    val aiNotes: List<String> = emptyList()
)

/**
 * Room-backed CRM conversation store backed by the bot_messages table.
 * Aggregates per-customer threads with Star/Read flags, extracted Persian profile fields,
 * deduplicated AI notes, and documented Lead Score (5..100).
 */
class CrmStore(
    context: Context,
    private val dao: BotMessageDao = CharmYarDatabase.getInstance(context).botMessageDao()
) {
    private val appContext = context.applicationContext
    private val legacyFile = File(appContext.filesDir, "charmyar_crm_v2.json")
    private val metaPrefs = appContext.getSharedPreferences(META_PREFS_NAME, Context.MODE_PRIVATE)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val threadMetaFlow = MutableStateFlow(loadMetadataMap())

    val allMessages: StateFlow<List<IncomingBaleMessage>> = dao.observeAllMessages()
        .map { entities -> entities.map { it.toDomain() } }
        .stateIn(
            scope = scope,
            started = SharingStarted.Eagerly,
            initialValue = emptyList()
        )

    val threads: StateFlow<List<CrmCustomerThread>> = combine(allMessages, threadMetaFlow) { msgs, metaMap ->
        buildThreads(msgs, metaMap)
    }.stateIn(
        scope = scope,
        started = SharingStarted.Eagerly,
        initialValue = emptyList()
    )

    init {
        scope.launch {
            migrateLegacyJsonIfPresent()
        }
    }

    suspend fun getMaxIncomingUpdateId(): Long? = withContext(Dispatchers.IO) {
        dao.getMaxIncomingUpdateId()
    }

    suspend fun upsertMessages(newItems: List<IncomingBaleMessage>) = withContext(Dispatchers.IO) {
        if (newItems.isEmpty()) return@withContext
        dao.upsertAll(newItems.map { BotMessageEntity.fromDomain(it) })
    }

    fun toggleStar(chatId: String) {
        updateThreadMeta(chatId) { current ->
            current.copy(starred = !current.starred)
        }
    }

    fun markThreadRead(chatId: String, latestEpoch: Long = System.currentTimeMillis() / 1000L) {
        updateThreadMeta(chatId) { current ->
            current.copy(lastReadEpoch = maxOf(current.lastReadEpoch, latestEpoch))
        }
    }

    fun markThreadUnread(chatId: String) {
        updateThreadMeta(chatId) { current ->
            current.copy(lastReadEpoch = 0L)
        }
    }

    fun appendAiNote(chatId: String, note: String?) {
        val clean = note?.trim().orEmpty()
        if (clean.isBlank()) return
        updateThreadMeta(chatId) { current ->
            val merged = CrmIntelligence.mergeDeduplicatedAiNotes(current.aiNotes, clean)
            current.copy(aiNotes = merged)
        }
    }

    private fun updateThreadMeta(chatId: String, transform: (ThreadMetadata) -> ThreadMetadata) {
        val currentMap = threadMetaFlow.value.toMutableMap()
        val updated = transform(currentMap[chatId] ?: ThreadMetadata())
        currentMap[chatId] = updated
        threadMetaFlow.value = currentMap
        persistMetadataMap(currentMap)
    }

    suspend fun appendOutgoing(
        chatId: String,
        customerName: String,
        customerUsername: String,
        text: String,
        replySource: String,
        photoUrl: String? = null,
        voiceFilePath: String? = null
    ): IncomingBaleMessage {
        val nowSec = System.currentTimeMillis() / 1000L
        val msg = IncomingBaleMessage(
            updateId = -System.currentTimeMillis(),
            messageId = System.currentTimeMillis(),
            chatId = chatId,
            senderName = customerName.ifBlank { "مشتری بله" },
            senderUsername = customerUsername,
            text = text,
            photoDownloadUrl = BaleFileReference.stripTokenToFilePath(photoUrl),
            voiceDownloadUrl = BaleFileReference.stripTokenToFilePath(voiceFilePath),
            dateEpochSeconds = nowSec,
            autoReplied = replySource == "AUTO_RULE" || replySource == "AI_AUTO",
            fromSeller = true,
            replySource = replySource
        )
        upsertMessages(listOf(msg))
        if (replySource == "SELLER_MANUAL" || replySource == "VOICE") {
            markThreadRead(chatId, nowSec)
        }
        return msg
    }

    suspend fun clearAll() = withContext(Dispatchers.IO) {
        dao.clearAll()
        metaPrefs.edit().clear().apply()
        threadMetaFlow.value = emptyMap()
        runCatching { legacyFile.delete() }
    }

    private fun loadMetadataMap(): Map<String, ThreadMetadata> {
        val raw = metaPrefs.getString(KEY_META_JSON, null) ?: return emptyMap()
        return runCatching {
            val root = JSONObject(raw)
            val result = mutableMapOf<String, ThreadMetadata>()
            val keys = root.keys()
            while (keys.hasNext()) {
                val chatId = keys.next()
                val obj = root.optJSONObject(chatId) ?: continue
                val notesArr = obj.optJSONArray("aiNotes") ?: JSONArray()
                val notes = List(notesArr.length()) { notesArr.optString(it) }.filter { it.isNotBlank() }
                result[chatId] = ThreadMetadata(
                    starred = obj.optBoolean("starred", false),
                    lastReadEpoch = obj.optLong("lastReadEpoch", 0L),
                    aiNotes = CrmIntelligence.mergeDeduplicatedAiNotes(notes, null)
                )
            }
            result
        }.getOrDefault(emptyMap())
    }

    private fun persistMetadataMap(map: Map<String, ThreadMetadata>) {
        val root = JSONObject()
        map.forEach { (chatId, meta) ->
            val notesArr = JSONArray()
            meta.aiNotes.forEach { notesArr.put(it) }
            root.put(
                chatId,
                JSONObject()
                    .put("starred", meta.starred)
                    .put("lastReadEpoch", meta.lastReadEpoch)
                    .put("aiNotes", notesArr)
            )
        }
        metaPrefs.edit().putString(KEY_META_JSON, root.toString()).apply()
    }

    private suspend fun migrateLegacyJsonIfPresent() {
        runCatching {
            if (!legacyFile.exists()) return
            if (dao.count() == 0) {
                val arr = JSONArray(legacyFile.readText())
                val migrated = List(arr.length()) { idx ->
                    val o = arr.getJSONObject(idx)
                    IncomingBaleMessage(
                        updateId = o.optLong("updateId", 0L),
                        messageId = o.optLong("messageId", 0L),
                        chatId = o.optString("chatId"),
                        senderName = o.optString("senderName"),
                        senderUsername = o.optString("senderUsername"),
                        text = o.optString("text"),
                        photoFileId = o.optString("photoFileId").ifBlank { null },
                        photoDownloadUrl = BaleFileReference.stripTokenToFilePath(o.optString("photoDownloadUrl")),
                        voiceFileId = o.optString("voiceFileId").ifBlank { null },
                        voiceDownloadUrl = BaleFileReference.stripTokenToFilePath(o.optString("voiceDownloadUrl")),
                        voiceDurationSec = o.optInt("voiceDurationSec", 0),
                        dateEpochSeconds = o.optLong("dateEpochSeconds", 0L),
                        matchedRuleTitle = o.optString("matchedRuleTitle").ifBlank { null },
                        autoReplied = o.optBoolean("autoReplied", false),
                        fromSeller = o.optBoolean("fromSeller", false),
                        replySource = o.optString("replySource")
                    )
                }
                if (migrated.isNotEmpty()) {
                    dao.upsertAll(migrated.map { BotMessageEntity.fromDomain(it) })
                }
            }
            legacyFile.delete()
        }
    }

    private fun buildThreads(
        messages: List<IncomingBaleMessage>,
        metaMap: Map<String, ThreadMetadata>
    ): List<CrmCustomerThread> {
        val grouped = messages.groupBy { it.chatId }
        return grouped.map { (chatId, msgs) ->
            val sorted = msgs.sortedBy { it.dateEpochSeconds }
            val incoming = sorted.filterNot { it.fromSeller }
            val outgoing = sorted.filter { it.fromSeller }
            val latest = sorted.last()
            val meta = metaMap[chatId] ?: ThreadMetadata()

            val bestName = incoming.lastOrNull { it.senderName.isNotBlank() }?.senderName
                ?: latest.senderName.ifBlank { "مشتری $chatId" }
            val bestUsername = incoming.lastOrNull { it.senderUsername.isNotBlank() }?.senderUsername
                ?: latest.senderUsername

            val combinedIncomingText = CrmIntelligence.normalizePersianAndDigits(
                incoming.joinToString(" ") { it.text }
            )
            val topic = detectTopic(combinedIncomingText)
            val profile = CrmIntelligence.extractProfile(
                incomingMessages = incoming,
                existingAiNotes = meta.aiNotes
            )
            val scoreBreakdown = CrmIntelligence.calculateLeadScore(
                incomingMessages = incoming,
                outgoingCount = outgoing.size,
                profile = profile,
                isStarred = meta.starred
            )
            val stage = CrmIntelligence.stageForScore(scoreBreakdown.totalScore, incoming.size)
            val unreadCount = incoming.count { it.dateEpochSeconds > meta.lastReadEpoch }
            val insights = buildHumanInsights(incoming, topic, profile, scoreBreakdown.totalScore)

            CrmCustomerThread(
                chatId = chatId,
                displayName = bestName,
                username = bestUsername,
                totalMessageCount = sorted.size,
                incomingCount = incoming.size,
                outgoingCount = outgoing.size,
                photoCount = sorted.count { it.photoFileId != null || !it.photoDownloadUrl.isNullOrBlank() },
                voiceCount = sorted.count { it.voiceFileId != null || !it.voiceDownloadUrl.isNullOrBlank() },
                autoRepliedCount = sorted.count { it.autoReplied || it.replySource == "AI_AUTO" || it.replySource == "AUTO_RULE" },
                lastMessageText = latest.text.ifBlank {
                    when {
                        latest.voiceFileId != null || !latest.voiceDownloadUrl.isNullOrBlank() -> "🎤 پیام صوتی"
                        latest.photoFileId != null || !latest.photoDownloadUrl.isNullOrBlank() -> "📷 تصویر ارسال‌شده"
                        else -> "پیام"
                    }
                },
                lastMessageEpoch = latest.dateEpochSeconds,
                primaryTopic = topic,
                leadStage = stage,
                extractedInsights = insights,
                messages = sorted,
                leadScore = scoreBreakdown.totalScore,
                isStarred = meta.starred,
                isUnread = unreadCount > 0,
                unreadCount = unreadCount,
                extractedProfile = profile,
                aiNotes = profile.aiNotes
            )
        }.sortedWith(
            compareByDescending<CrmCustomerThread> { it.isStarred }
                .thenByDescending { it.lastMessageEpoch }
        )
    }

    private fun detectTopic(text: String): CrmTopic = when {
        listOf("پرداخت", "کارت", "لینک", "اسنپ", "ترب", "دیجی", "فاکتور", "واریز", "شبا", "قسط").any { it in text } ->
            CrmTopic.PAYMENT
        listOf("کفش", "سایز", "پا", "بوت", "نیم بوت", "مجلسی", "کژوال", "قالب", "کفی").any { it in text } ->
            CrmTopic.SHOES_SIZING
        listOf("کیف", "اداری", "دوشی", "لپ تاپ", "لپتاپ", "کیف پول", "کوله", "کمربند").any { it in text } ->
            CrmTopic.BAGS
        listOf("قیمت", "چند", "تومان", "تخفیف", "ارزون", "مناسب", "بودجه", "هزینه").any { it in text } ->
            CrmTopic.PRICING
        listOf("اصل", "طبیعی", "گاوی", "بزی", "واکس", "مراقبت", "پوست", "ضمانت").any { it in text } ->
            CrmTopic.LEATHER_CARE
        else -> CrmTopic.GENERAL
    }

    private fun buildHumanInsights(
        incoming: List<IncomingBaleMessage>,
        topic: CrmTopic,
        profile: com.example.crm.ExtractedCustomerProfile,
        leadScore: Int
    ): List<String> {
        val insights = mutableListOf<String>()
        insights.add("امتیاز سرنخ (Lead Score): $leadScore از ۱۰۰ • موضوع: ${topic.faLabel}")
        if (profile.phones.isNotEmpty()) {
            insights.add("شماره موبایل استخراج‌شده: ${profile.phones.joinToString("، ")}")
        }
        if (profile.products.isNotEmpty()) {
            insights.add("محصول مدنظر: ${profile.products.joinToString("، ")}")
        }
        if (profile.sizes.isNotEmpty()) {
            insights.add("سایز اشاره‌شده: ${profile.sizes.joinToString("، ")}")
        }
        if (profile.colors.isNotEmpty()) {
            insights.add("رنگ مدنظر: ${profile.colors.joinToString("، ")}")
        }
        if (profile.paymentMethods.isNotEmpty()) {
            insights.add("روش پرداخت مدنظر: ${profile.paymentMethods.joinToString("، ")}")
        }
        if (incoming.any { it.voiceFileId != null }) {
            insights.add("پیام صوتی ارسال کرده است")
        }
        if (incoming.any { it.photoFileId != null }) {
            insights.add("تصویر محصول/رسید ارسال کرده است")
        }
        return insights
    }

    companion object {
        private const val META_PREFS_NAME = "charmyar_crm_thread_meta"
        private const val KEY_META_JSON = "thread_meta_map_v1"
    }
}
