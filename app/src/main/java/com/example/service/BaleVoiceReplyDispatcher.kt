package com.example.service

import android.util.Log
import com.example.ai.AiRequestConfig
import com.example.ai.LeatherAiRepository
import com.example.ai.PersianTtsTextNormalizer
import com.example.ai.TtsConfig
import com.example.ai.VoiceDispatchLogEntry
import com.example.data.local.ChatVoicePreferenceStore
import com.example.data.local.CrmStore
import com.example.data.local.VoiceAudioHelper
import com.example.data.local.VoiceSynthesisFileResult
import com.example.data.model.BotSettings
import com.example.data.model.GatewayType
import com.example.data.remote.BaleBotService
import com.example.data.remote.BaleInlineKeyboards
import com.example.util.SecretMasker

internal data class VoiceDeliveryResult(
    val sentFilePath: String? = null,
    val errorNote: String? = null,
    val retryScript: String? = null
)

/**
 * Self-contained voice reply synthesis, caching, deduplication, toggle confirmation,
 * and dispatch helper extracted from [BaleAutoResponderEngine].
 */
internal class BaleVoiceReplyDispatcher(
    private val baleService: BaleBotService,
    private val aiRepository: LeatherAiRepository,
    private val crmStore: CrmStore,
    private val voiceAudioHelper: VoiceAudioHelper,
    private val chatVoicePreferenceStore: ChatVoicePreferenceStore,
    private val onVoiceLog: (VoiceDispatchLogEntry) -> Unit = {}
) {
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

    fun logVoiceDispatch(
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

    fun isReplyVoiceAlreadyDispatched(chatId: String, replyKey: String): Boolean =
        synchronized(voiceReplyLock) {
            dispatchedReplyKeys["${chatId.trim()}|$replyKey"] == true
        }

    fun markReplyVoiceDispatched(chatId: String, replyKey: String?) {
        if (replyKey.isNullOrBlank()) return
        synchronized(voiceReplyLock) {
            dispatchedReplyKeys["${chatId.trim()}|$replyKey"] = true
        }
    }

    fun rememberVoiceScript(chatId: String, text: String): String {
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

    fun lookupVoiceScript(replyKey: String): String? =
        synchronized(voiceReplyLock) { recentVoiceReplies[replyKey] }

    suspend fun sendVoiceToggleConfirmation(
        token: String,
        chatId: String,
        senderName: String,
        senderUsername: String,
        newVoiceEnabled: Boolean,
        settings: BotSettings = BotSettings()
    ): Result<Long> {
        val confirmText = if (newVoiceEnabled) {
            "🔊 ارسال پیام صوتی برای شما فعال شد. از این پس پاسخ‌ها به‌صورت متن همراه با پیام صوتی ارسال می‌شوند."
        } else {
            "🔇 ارسال پیام صوتی برای شما لغو شد. از این پس پاسخ‌ها فقط به‌صورت متنی ارسال می‌شوند."
        }
        val kbConfig = settings.persistentKeyboardConfig()
        val res = baleService.sendMessage(
            token = token,
            chatId = chatId,
            text = confirmText,
            replyMarkup = BaleInlineKeyboards.voiceToggleReplyKeyboard(newVoiceEnabled, kbConfig),
            bypassDedupe = true,
            forceReplyKeyboard = true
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
    suspend fun deliverSingleVoiceReply(
        token: String,
        chatId: String,
        voiceScript: String,
        settings: BotSettings,
        caption: String,
        voiceEnabled: Boolean,
        replyKey: String? = null,
        contextLabelFa: String = "ویس خودکار"
    ): VoiceDeliveryResult {
        if (!settings.autoVoiceReplyEnabled || !voiceEnabled || voiceScript.isBlank()) return VoiceDeliveryResult()

        val aiConfig = AiRequestConfig.fromSettings(settings)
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
            replyMarkup = BaleInlineKeyboards.voiceToggleReplyKeyboard(true, settings.persistentKeyboardConfig())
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

    fun buildGatewayVoiceSummary(gateway: GatewayType, shopName: String): String = when (gateway) {
        GatewayType.CARD_TO_CARD ->
            "اطلاعات کارت‌به‌کارت فروشگاه $shopName در پیام بالا ارسال شد. لطفاً پس از واریز، عکس رسید را همین‌جا بفرستید تا سفارشتان ثبت شود."
        GatewayType.BALE_WALLET ->
            "اطلاعات پرداخت با کیف پول بله برای فروشگاه $shopName در پیام بالا ارسال شد. برای تکمیل سفارش روی دکمه پرداخت بزنید."
        else ->
            "لینک پرداخت ${gateway.faLabel} فروشگاه $shopName در پیام بالا ارسال شد. برای تکمیل خرید روی دکمه پرداخت بزنید."
    }

    fun isVoicePlaceholderText(raw: String): Boolean {
        val trimmed = raw.trim()
        return trimmed.isEmpty() || trimmed.startsWith("[پیام صوتی مشتری")
    }
}
