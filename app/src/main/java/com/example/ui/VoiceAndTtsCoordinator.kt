package com.example.ui

import android.util.Log
import com.example.ai.AiRequestConfig
import com.example.ai.LeatherAiRepository
import com.example.ai.TtsCatalog
import com.example.ai.TtsConfig
import com.example.ai.VoiceDispatchLogEntry
import com.example.data.local.BotPreferencesRepository
import com.example.data.local.CrmStore
import com.example.data.local.VoiceAudioHelper
import com.example.data.model.BotSettings
import com.example.data.model.IncomingBaleMessage
import com.example.data.model.ResponderMode
import com.example.data.remote.BaleApiResult
import com.example.data.remote.BaleBotService
import com.example.data.remote.BaleFileReference
import com.example.service.ServerMessageDispatchOutcome
import com.example.util.SecretMasker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.File

/**
 * Self-contained voice recording, audio playback, and TTS voice management coordinator
 * extracted from [CharmYarViewModel] without changing behavior.
 */
internal class VoiceAndTtsCoordinator(
    private val scope: CoroutineScope,
    private val botSettingsProvider: () -> BotSettings,
    private val voiceAudioHelper: VoiceAudioHelper,
    private val aiRepository: LeatherAiRepository,
    private val baleService: BaleBotService,
    private val preferencesRepository: BotPreferencesRepository,
    private val crmStore: CrmStore,
    private val recordVoiceDispatch: (VoiceDispatchLogEntry) -> Unit,
    private val setBusy: (Boolean) -> Unit,
    private val showNotice: (String) -> Unit,
    private val dispatchViaServer: (suspend (chatId: String, text: String, localMediaPath: String, asVoice: Boolean) -> ServerMessageDispatchOutcome)? = null,
    private val onOutgoingMessageRecorded: suspend (IncomingBaleMessage) -> Unit = {}
) {
    private val _recordedVoicePreviewPath = MutableStateFlow<String?>(null)
    val recordedVoicePreviewPath: StateFlow<String?> = _recordedVoicePreviewPath.asStateFlow()

    private val _isRecordingVoice = MutableStateFlow(false)
    val isRecordingVoice: StateFlow<Boolean> = _isRecordingVoice.asStateFlow()

    private val _playingAudioKey = MutableStateFlow<String?>(null)
    val playingAudioKey: StateFlow<String?> = _playingAudioKey.asStateFlow()

    private val _dynamicGeminiTtsModels = MutableStateFlow<List<String>>(emptyList())
    val dynamicGeminiTtsModels: StateFlow<List<String>> = _dynamicGeminiTtsModels.asStateFlow()

    private val _isLoadingGeminiTtsModels = MutableStateFlow(false)
    val isLoadingGeminiTtsModels: StateFlow<Boolean> = _isLoadingGeminiTtsModels.asStateFlow()

    fun onCleared() {
        voiceAudioHelper.stopPlayback()
        if (_isRecordingVoice.value) {
            voiceAudioHelper.stopRecording(discard = true)
            _isRecordingVoice.value = false
        }
    }

    fun consumePreviewIfMatches(voiceFile: File?) {
        if (voiceFile != null && voiceFile.absolutePath == _recordedVoicePreviewPath.value) {
            _recordedVoicePreviewPath.value = null
            voiceAudioHelper.consumePendingPreviewFile()
        }
    }

    fun stopRecordingForExternalUse(): File? {
        val audioFile = voiceAudioHelper.stopRecording(discard = false)
        _isRecordingVoice.value = false
        _recordedVoicePreviewPath.value = null
        return audioFile
    }

    fun startVoiceRecording() {
        voiceAudioHelper.startRecording()
            .onSuccess {
                _recordedVoicePreviewPath.value = null
                _isRecordingVoice.value = true
                showNotice("ضبط صدا (AAC/M4A) شروع شد… برای توقف و پیش‌شنود دکمه توقف را بزنید.")
            }
            .onFailure {
                _isRecordingVoice.value = false
                showNotice("امکان ضبط صدا نیست: ${SecretMasker.safeMessage(it, "دسترسی میکروفون را بررسی کنید.")}")
            }
    }

    fun stopVoiceRecordingForPreview() {
        val file = voiceAudioHelper.stopRecordingForPreview()
        _isRecordingVoice.value = false
        if (file == null) {
            _recordedVoicePreviewPath.value = null
            showNotice("صدای ضبط‌شده خیلی کوتاه بود؛ لطفاً دوباره ضبط کنید.")
        } else {
            _recordedVoicePreviewPath.value = file.absolutePath
            showNotice("ویس ضبط شد! می‌توانید پیش‌شنود بگیرید و سپس ارسال کنید.")
        }
    }

    fun discardVoicePreview() {
        voiceAudioHelper.discardRecordedPreview()
        if (_playingAudioKey.value == "voice_preview") {
            _playingAudioKey.value = null
        }
        _recordedVoicePreviewPath.value = null
    }

    fun cancelVoiceRecording() {
        voiceAudioHelper.stopRecording(discard = true)
        _isRecordingVoice.value = false
        _recordedVoicePreviewPath.value = null
    }

    fun sendRecordedVoicePreviewToBale(
        chatId: String,
        customerName: String,
        customerUsername: String,
        caption: String = ""
    ) {
        val audioFile = voiceAudioHelper.consumePendingPreviewFile()
        _recordedVoicePreviewPath.value = null
        if (audioFile == null) {
            showNotice("فایل صوتی آماده ارسال وجود ندارد.")
            return
        }
        dispatchVoiceFileToBale(chatId, customerName, customerUsername, audioFile, caption)
    }

    fun stopAndSendVoiceToBale(
        chatId: String,
        customerName: String,
        customerUsername: String,
        caption: String = ""
    ) {
        val audioFile = voiceAudioHelper.stopRecording(discard = false)
        _isRecordingVoice.value = false
        _recordedVoicePreviewPath.value = null
        if (audioFile == null) {
            showNotice("صدای ضبط‌شده خیلی کوتاه بود؛ لطفاً دوباره ضبط کنید.")
            return
        }
        dispatchVoiceFileToBale(chatId, customerName, customerUsername, audioFile, caption)
    }

    private fun dispatchVoiceFileToBale(
        chatId: String,
        customerName: String,
        customerUsername: String,
        audioFile: File,
        caption: String
    ) {
        scope.launch {
            val settings = botSettingsProvider()
            val token = settings.botToken
            val serverDispatcher = dispatchViaServer
            val useServer = settings.responderModeEnum() == ResponderMode.SERVER &&
                settings.isServerConfigured &&
                serverDispatcher != null
            if (!useServer && token.isBlank()) {
                showNotice("ابتدا توکن ربات بله یا سرور را در تنظیمات وارد کنید.")
                return@launch
            }
            setBusy(true)
            if (useServer && serverDispatcher != null) {
                when (val srvOut = serverDispatcher.invoke(chatId, caption.trim(), audioFile.absolutePath, true)) {
                    is ServerMessageDispatchOutcome.Sent -> {
                        setBusy(false)
                        val msg = crmStore.appendOutgoing(
                            chatId = chatId,
                            customerName = customerName,
                            customerUsername = customerUsername,
                            text = caption.ifBlank { "🎤 پیام صوتی ارسال‌شده توسط فروشنده" },
                            replySource = "VOICE",
                            voiceFilePath = audioFile.absolutePath
                        )
                        onOutgoingMessageRecorded(msg)
                        showNotice("پیام صوتی از طریق سرور در بله ارسال شد.")
                        return@launch
                    }
                    is ServerMessageDispatchOutcome.FeatureUnsupported -> {
                        if (token.isBlank()) {
                            setBusy(false)
                            showNotice(srvOut.messageFa)
                            return@launch
                        }
                        showNotice("${srvOut.messageFa} ارسال مستقیم از گوشی انجام می‌شود…")
                    }
                    is ServerMessageDispatchOutcome.Failed -> {
                        setBusy(false)
                        showNotice(srvOut.messageFa)
                        return@launch
                    }
                }
            }
            val res = baleService.sendVoiceFile(
                token = token,
                chatId = chatId,
                audioFile = audioFile,
                caption = caption.trim()
            )
            setBusy(false)
            res.onSuccess {
                val msg = crmStore.appendOutgoing(
                    chatId = chatId,
                    customerName = customerName,
                    customerUsername = customerUsername,
                    text = caption.ifBlank { "🎤 پیام صوتی ارسال‌شده توسط فروشنده" },
                    replySource = "VOICE",
                    voiceFilePath = audioFile.absolutePath
                )
                onOutgoingMessageRecorded(msg)
                showNotice("پیام صوتی با موفقیت در بله ارسال شد.")
            }.onFailure {
                showNotice("خطا در ارسال صوت به بله: ${SecretMasker.safeMessage(it)}")
            }
        }
    }

    fun togglePlayAudio(key: String, source: String) {
        if (_playingAudioKey.value == key) {
            voiceAudioHelper.stopPlayback()
            _playingAudioKey.value = null
            return
        }
        _playingAudioKey.value = key
        if (!BaleFileReference.isBaleFileReference(source)) {
            voiceAudioHelper.playUrlOrFile(
                source = source,
                onComplete = { _playingAudioKey.value = null },
                onError = { err ->
                    _playingAudioKey.value = null
                    showNotice(err)
                }
            )
            return
        }
        scope.launch {
            val token = botSettingsProvider().botToken.trim()
            if (token.isBlank()) {
                _playingAudioKey.value = null
                showNotice("برای پخش پیام صوتی بله، ابتدا توکن ربات را تنظیم کنید.")
                return@launch
            }
            val directPath = BaleFileReference.extractFilePath(source)
            val fileId = BaleFileReference.extractFileIdFromUri(source)
            val downloadResult = when {
                directPath != null -> baleService.downloadFileByPath(token, directPath)
                fileId != null -> baleService.downloadFileBytes(token, fileId)
                else -> BaleApiResult.Error(userMessageFa = "مسیر فایل صوتی معتبر نیست.")
            }
            when (downloadResult) {
                is BaleApiResult.Success -> {
                    val ext = directPath?.substringAfterLast('.', "")
                        ?.takeIf { it.length in 2..5 && it.all(Char::isLetterOrDigit) }
                        ?: "ogg"
                    val localFile = voiceAudioHelper.saveDownloadedMedia(
                        prefix = "bale_voice_${key.hashCode().toUInt()}",
                        extension = ext,
                        bytes = downloadResult.data
                    )
                    if (localFile == null) {
                        _playingAudioKey.value = null
                        showNotice("ذخیره موقت فایل صوتی برای پخش ممکن نشد.")
                        return@launch
                    }
                    if (_playingAudioKey.value != key) return@launch
                    voiceAudioHelper.playUrlOrFile(
                        source = localFile.absolutePath,
                        onComplete = { _playingAudioKey.value = null },
                        onError = { err ->
                            _playingAudioKey.value = null
                            showNotice(err)
                        }
                    )
                }
                is BaleApiResult.Error -> {
                    _playingAudioKey.value = null
                    showNotice(downloadResult.userMessageFa)
                }
            }
        }
    }

    fun refreshGeminiTtsModels(apiKeyOverride: String? = null) {
        scope.launch {
            val effectiveKey = apiKeyOverride?.trim().takeIf { !it.isNullOrBlank() }
                ?: botSettingsProvider().geminiApiKey
            if (effectiveKey.isBlank()) {
                showNotice("برای دریافت پویا از ListModels، کلید اختصاصی Gemini را در تنظیمات وارد کنید.")
                return@launch
            }
            _isLoadingGeminiTtsModels.value = true
            val res = aiRepository.fetchAvailableGeminiTtsModels(
                apiKey = effectiveKey,
                baseUrlOverride = botSettingsProvider().geminiApiBaseUrl
            )
            _isLoadingGeminiTtsModels.value = false
            res.onSuccess { models ->
                _dynamicGeminiTtsModels.value = models
                if (models.isNotEmpty()) {
                    showNotice("${models.size} مدل صوتی Gemini از ListModels دریافت شد.")
                } else {
                    showNotice("مدل صوتی جدیدی غیر از فهرست پیش‌فرض در ListModels یافت نشد.")
                }
            }.onFailure { err ->
                showNotice(SecretMasker.safeMessage(err, "خطا در دریافت مدل‌های صوتی Gemini"))
            }
        }
    }

    fun previewTtsVoice(
        draftTts: TtsConfig,
        geminiKeyOverride: String = "",
        gapGptKeyOverride: String = "",
        gapGptBaseUrlOverride: String = "",
        onStatus: (Boolean, String) -> Unit
    ) {
        scope.launch {
            val previewKey = "tts_preview"
            if (_playingAudioKey.value == previewKey) {
                voiceAudioHelper.stopPlayback()
                _playingAudioKey.value = null
            }
            val currentSettings = botSettingsProvider()
            val strictDraft = draftTts.copy(allowFallback = false)
            val previewAiConfig = AiRequestConfig.fromSettings(currentSettings).copy(
                customGeminiApiKey = geminiKeyOverride.trim().ifBlank { currentSettings.geminiApiKey },
                gapGptApiKey = gapGptKeyOverride.trim().ifBlank { currentSettings.gapGptApiKey },
                gapGptBaseUrl = gapGptBaseUrlOverride.trim().ifBlank { currentSettings.gapGptBaseUrl },
                ttsConfig = strictDraft
            )

            onStatus(false, "در حال تولید پیش‌نمایش با گوینده ${strictDraft.effectiveVoiceName()}…")
            val synthRes = voiceAudioHelper.synthesizePersianSpeechToFile(
                text = TtsCatalog.PREVIEW_SENTENCE_FA,
                cloudSynthesizer = { cleanText ->
                    aiRepository.synthesizePersianSpeech(
                        text = cleanText,
                        aiConfig = previewAiConfig,
                        ttsOverride = strictDraft
                    )
                },
                allowDeviceTtsFallback = false
            )
            val synthFile = synthRes.getOrNull()
            if (synthFile == null) {
                val errMsg = SecretMasker.safeMessage(
                    synthRes.exceptionOrNull(),
                    "تولید پیش‌نمایش صوتی ناموفق بود."
                )
                recordVoiceDispatch(
                    VoiceDispatchLogEntry(
                        provider = strictDraft.provider.name,
                        model = strictDraft.effectiveModel(),
                        voiceName = strictDraft.effectiveVoiceName(),
                        format = "none",
                        success = false,
                        detailFa = "خطا در پیش‌نمایش صدا: $errMsg"
                    )
                )
                onStatus(false, errMsg)
                return@launch
            }

            Log.i(
                "VoiceDispatch",
                "preview | provider=${synthFile.provider.name} | model=${synthFile.model} | voiceName=${synthFile.voiceName} | format=${synthFile.format}"
            )
            recordVoiceDispatch(
                VoiceDispatchLogEntry(
                    provider = synthFile.provider.name,
                    model = synthFile.model,
                    voiceName = synthFile.voiceName,
                    format = synthFile.format,
                    success = true,
                    detailFa = "پیش‌نمایش موفق صدا (${synthFile.format})"
                )
            )
            _playingAudioKey.value = previewKey
            onStatus(true, "در حال پخش: ${synthFile.voiceName} (${synthFile.model} • ${synthFile.format})")
            voiceAudioHelper.playUrlOrFile(
                source = synthFile.file.absolutePath,
                onComplete = {
                    if (_playingAudioKey.value == previewKey) _playingAudioKey.value = null
                    onStatus(true, "پخش پیش‌نمایش با گوینده ${synthFile.voiceName} کامل شد.")
                },
                onError = { err ->
                    if (_playingAudioKey.value == previewKey) _playingAudioKey.value = null
                    onStatus(false, err)
                }
            )
        }
    }

    fun saveDefaultTtsConfig(config: TtsConfig) {
        scope.launch {
            preferencesRepository.saveTtsConfig(config)
            showNotice("گوینده «${config.effectiveVoiceName()}» (${config.effectiveModel()}) به‌عنوان گوینده پیش‌فرض ذخیره شد.")
        }
    }

    fun speakAiText(text: String) {
        scope.launch {
            val key = "tts_${text.hashCode()}"
            if (_playingAudioKey.value == key) {
                voiceAudioHelper.stopPlayback()
                _playingAudioKey.value = null
                return@launch
            }
            _playingAudioKey.value = key
            val settings = botSettingsProvider()
            val aiConfig = AiRequestConfig.fromSettings(settings)
            val synthRes = voiceAudioHelper.synthesizePersianSpeechToFile(
                text = text,
                cloudSynthesizer = { cleanText ->
                    aiRepository.synthesizePersianSpeech(cleanText, aiConfig)
                },
                allowDeviceTtsFallback = false
            )
            val synthFile = synthRes.getOrNull()
            if (synthFile != null) {
                voiceAudioHelper.playUrlOrFile(
                    source = synthFile.file.absolutePath,
                    onComplete = {
                        if (_playingAudioKey.value == key) _playingAudioKey.value = null
                    },
                    onError = { err ->
                        if (_playingAudioKey.value == key) _playingAudioKey.value = null
                        showNotice(err)
                    }
                )
                return@launch
            }

            if (settings.ttsAllowFallback) {
                val ok = voiceAudioHelper.speakShortAdvice(text) {
                    if (_playingAudioKey.value == key) {
                        _playingAudioKey.value = null
                    }
                }
                if (ok) return@launch
            }

            _playingAudioKey.value = null
            val reason = SecretMasker.safeMessage(
                synthRes.exceptionOrNull(),
                "تبدیل متن فارسی به صوت ناموفق بود. تنظیمات بخش «صدا و گوینده» را بررسی کنید."
            )
            showNotice(reason)
        }
    }

    fun sendAiTextAsVoiceToBale(
        chatId: String,
        customerName: String,
        customerUsername: String,
        text: String
    ) {
        scope.launch {
            val settings = botSettingsProvider()
            val token = settings.botToken
            val serverDispatcher = dispatchViaServer
            val useServer = settings.responderModeEnum() == ResponderMode.SERVER &&
                settings.isServerConfigured &&
                serverDispatcher != null
            if (!useServer && token.isBlank()) {
                showNotice("ابتدا توکن ربات بله یا سرور را تنظیم کنید.")
                return@launch
            }
            setBusy(true)
            val aiConfig = AiRequestConfig.fromSettings(settings)
            val ttsCfg = TtsConfig.fromSettings(settings)
            val synthRes = voiceAudioHelper.synthesizePersianSpeechToFile(
                text = text,
                cloudSynthesizer = { cleanText ->
                    aiRepository.synthesizePersianSpeech(cleanText, aiConfig)
                },
                allowDeviceTtsFallback = false
            )
            val synthFile = synthRes.getOrNull()
            if (synthFile == null) {
                setBusy(false)
                val errMsg = SecretMasker.safeMessage(
                    synthRes.exceptionOrNull(),
                    "تبدیل متن فارسی به فایل صوتی ناموفق بود؛ تنظیمات بخش «صدا و گوینده» را بررسی کنید."
                )
                Log.w(
                    "VoiceDispatch",
                    "manual_send | provider=${ttsCfg.provider.name} | model=${ttsCfg.effectiveModel()} | voiceName=${ttsCfg.effectiveVoiceName()} | status=ERROR | $errMsg"
                )
                recordVoiceDispatch(
                    VoiceDispatchLogEntry(
                        provider = ttsCfg.provider.name,
                        model = ttsCfg.effectiveModel(),
                        voiceName = ttsCfg.effectiveVoiceName(),
                        format = "none",
                        success = false,
                        detailFa = "خطا در ارسال دستی ویس: $errMsg"
                    )
                )
                showNotice(errMsg)
                return@launch
            }

            if (useServer && serverDispatcher != null) {
                when (val srvOut = serverDispatcher.invoke(chatId, text.take(280), synthFile.file.absolutePath, true)) {
                    is ServerMessageDispatchOutcome.Sent -> {
                        setBusy(false)
                        recordVoiceDispatch(
                            VoiceDispatchLogEntry(
                                provider = synthFile.provider.name,
                                model = synthFile.model,
                                voiceName = synthFile.voiceName,
                                format = synthFile.format,
                                success = true,
                                detailFa = "ارسال ویس از طریق سرور (${synthFile.chunkCount} بخش)"
                            )
                        )
                        val msg = crmStore.appendOutgoing(
                            chatId = chatId,
                            customerName = customerName,
                            customerUsername = customerUsername,
                            text = "🎙 $text",
                            replySource = "VOICE",
                            voiceFilePath = synthFile.file.absolutePath
                        )
                        onOutgoingMessageRecorded(msg)
                        showNotice("مشاوره صوتی فارسی با گوینده ${synthFile.voiceName} از طریق سرور ارسال شد.")
                        return@launch
                    }
                    is ServerMessageDispatchOutcome.FeatureUnsupported -> {
                        if (token.isBlank()) {
                            setBusy(false)
                            showNotice(srvOut.messageFa)
                            return@launch
                        }
                        showNotice("${srvOut.messageFa} ارسال مستقیم از گوشی انجام می‌شود…")
                    }
                    is ServerMessageDispatchOutcome.Failed -> {
                        setBusy(false)
                        showNotice(srvOut.messageFa)
                        return@launch
                    }
                }
            }

            val res = baleService.sendVoiceFile(
                token = token,
                chatId = chatId,
                audioFile = synthFile.file,
                caption = text.take(280)
            )
            setBusy(false)
            res.onSuccess {
                Log.i(
                    "VoiceDispatch",
                    "manual_send | provider=${synthFile.provider.name} | model=${synthFile.model} | voiceName=${synthFile.voiceName} | format=${synthFile.format} | chunks=${synthFile.chunkCount}"
                )
                recordVoiceDispatch(
                    VoiceDispatchLogEntry(
                        provider = synthFile.provider.name,
                        model = synthFile.model,
                        voiceName = synthFile.voiceName,
                        format = synthFile.format,
                        success = true,
                        detailFa = "ارسال دستی موفق ویس (${synthFile.chunkCount} بخش)"
                    )
                )
                val msg = crmStore.appendOutgoing(
                    chatId = chatId,
                    customerName = customerName,
                    customerUsername = customerUsername,
                    text = "🎙 $text",
                    replySource = "VOICE",
                    voiceFilePath = synthFile.file.absolutePath
                )
                onOutgoingMessageRecorded(msg)
                showNotice("مشاوره صوتی فارسی با گوینده ${synthFile.voiceName} در بله ارسال شد.")
            }.onFailure { err ->
                val sendErr = SecretMasker.safeMessage(err)
                recordVoiceDispatch(
                    VoiceDispatchLogEntry(
                        provider = synthFile.provider.name,
                        model = synthFile.model,
                        voiceName = synthFile.voiceName,
                        format = synthFile.format,
                        success = false,
                        detailFa = "خطا در ارسال ویس به بله: $sendErr"
                    )
                )
                showNotice("خطا در ارسال صوت به بله: $sendErr")
            }
        }
    }
}
