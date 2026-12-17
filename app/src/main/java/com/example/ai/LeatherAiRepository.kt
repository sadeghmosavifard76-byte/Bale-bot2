package com.example.ai

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import android.util.Log
import com.example.BuildConfig
import com.example.data.model.AiTrainingItem
import com.example.data.model.CrmCustomerThread
import com.example.data.model.LeatherProduct
import com.example.data.model.formatToman
import com.example.util.SecretMasker
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.Content
import com.google.firebase.ai.type.ImagePart
import com.google.firebase.ai.type.InlineDataPart
import com.google.firebase.ai.type.PublicPreviewAPI
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.example.data.local.OggOpusAudioTranscoder
import com.google.firebase.ai.type.ResponseModality
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.SpeechConfig
import com.google.firebase.ai.type.TextPart
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.Voice
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import com.example.studio.PostTemplate
import com.example.studio.PostTone
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.util.concurrent.TimeUnit

private const val TAG = "LeatherAiRepository"
private const val PRIMARY_TIMEOUT_MS = 25_000L
private const val FALLBACK_TIMEOUT_MS = 35_000L
private const val IMAGE_GEN_TIMEOUT_MS = 60_000L
private val JSON_MEDIA = "application/json; charset=utf-8".toMediaType()

private val TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:429|503|504)\\b")
private val NON_TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:400|401|403)\\b")
private val TRANSIENT_SERVER_ERROR_PHRASES = listOf(
    "unavailable",
    "overloaded",
    "high demand",
    "resource exhausted",
    "resource_exhausted",
    "quota",
    "rate limit",
    "too many requests",
    "deadline exceeded",
)

data class AiModelOption(
    val modelId: String,
    val titleFa: String,
    val subtitleFa: String,
    val defaultThinkingLevel: ThinkingLevel
)

/**
 * Official current Firebase AI Logic supported Gemini models & exact valid ThinkingLevels
 * (NEVER sets MINIMAL on gemini-4-hydrogen / gemini-3.8-flash / gemini-4-argon which causes HTTP 400).
 */
object AiModelCatalog {
    const val DEFAULT_PRIMARY = "gemini-4-hydrogen"
    const val FALLBACK_FAST = "gemini-3.5-flash-lite"
    const val IMAGE_GEN_MODEL = "gemini-nano-banana-2.1"
    const val TTS_MODEL = "gemini-3.1-flash-tts-preview"
    val FIREBASE_IMAGE_MODELS: List<String> = listOf(IMAGE_GEN_MODEL)

    val SUPPORTED_MODELS: List<AiModelOption> = listOf(
        AiModelOption(
            modelId = "gemini-4-hydrogen",
            titleFa = "Gemini 4 Hydrogen (پیش‌فرض)",
            subtitleFa = "متعادل، سریع و هوشمند برای مشاوره، تصویر و JSON ساختاریافته",
            defaultThinkingLevel = ThinkingLevel.LOW
        ),
        AiModelOption(
            modelId = "gemini-3.5-flash-lite",
            titleFa = "Gemini 3.5 Flash-Lite (فوق‌سریع)",
            subtitleFa = "پاسخ‌دهی بسیار سریع و سبک برای چت و پاسخ خودکار لحظه‌ای",
            defaultThinkingLevel = ThinkingLevel.MINIMAL
        ),
        AiModelOption(
            modelId = "gemini-3.8-flash",
            titleFa = "Gemini 3.8 Flash",
            subtitleFa = "مدل عمومی استاندارد برای مشاوره چندرسانه‌ای",
            defaultThinkingLevel = ThinkingLevel.LOW
        ),
        AiModelOption(
            modelId = "gemini-4-argon",
            titleFa = "Gemini 4 Argon (تحلیل عمیق)",
            subtitleFa = "مناسب تحلیل پیچیده فروش و استراتژی (نیازمند پلن Blaze)",
            defaultThinkingLevel = ThinkingLevel.LOW
        )
    )

    fun resolveModelId(requested: String?): String {
        val clean = requested?.trim().orEmpty()
        return SUPPORTED_MODELS.firstOrNull { it.modelId == clean }?.modelId ?: DEFAULT_PRIMARY
    }

    fun thinkingLevelFor(modelId: String): ThinkingLevel =
        SUPPORTED_MODELS.firstOrNull { it.modelId == modelId }?.defaultThinkingLevel ?: ThinkingLevel.LOW
}

class LeatherAiRepository(
    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(45, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .build(),
    private val gapGptClient: GapGptClient = GapGptClient(httpClient = httpClient),
    private val geminiApiBaseUrl: String = com.example.data.model.BotSettings.DEFAULT_GEMINI_BASE_URL,
    private val enforcePublicHttpsHost: Boolean = true
) {
    internal fun isFirebaseAppReady(): Boolean = runCatching {
        com.google.firebase.FirebaseApp.getInstance()
        true
    }.getOrDefault(false)

    internal fun resolveGeminiBaseUrl(overrideBaseUrl: String? = null): String {
        val candidate = overrideBaseUrl?.trim()?.takeIf { it.isNotBlank() }
            ?: geminiApiBaseUrl.trim().ifBlank { com.example.data.model.BotSettings.DEFAULT_GEMINI_BASE_URL }
        return GapGptClient.normalizeAndValidateBaseUrl(candidate, enforcePublicHttpsHost)
            ?: throw IllegalArgumentException(
                "آدرس پایه Gemini باید با https:// و دامنه عمومی معتبر شروع شود (آدرس داخلی یا http مجاز نیست)."
            )
    }

    suspend fun testGapGptConnection(
        baseUrl: String,
        apiKey: String,
        selectedModel: String,
        provider: com.example.data.model.AiProvider = com.example.data.model.AiProvider.GAPGPT
    ): Result<String> {
        if (provider == com.example.data.model.AiProvider.FIREBASE_GEMINI) {
            return testDirectGeminiConnection(
                baseUrl = baseUrl,
                apiKey = apiKey,
                selectedModel = selectedModel
            )
        }
        return gapGptClient.testConnection(
            baseUrl = baseUrl,
            apiKey = apiKey,
            selectedModel = selectedModel,
            provider = provider
        )
    }

    suspend fun testDirectGeminiConnection(
        baseUrl: String,
        apiKey: String,
        selectedModel: String
    ): Result<String> = withContext(Dispatchers.IO) {
        val cleanKey = apiKey.trim().replace(Regex("\\s+"), "")
        if (cleanKey.isBlank()) {
            return@withContext if (isFirebaseAppReady()) {
                Result.success("Firebase AI Logic روی دستگاه مقداردهی شده است (در ایران معمولاً نیازمند فیلترشکن است). برای استفاده از رله شخصی، کلید اختصاصی Gemini و آدرس پایه را وارد کنید.")
            } else {
                Result.failure(
                    IllegalStateException("کلید اختصاصی Gemini وارد نشده و Firebase هم فعال نیست. برای استفاده بدون فیلترشکن در ایران از GapGPT یا درگاه ایرانی استفاده کنید.")
                )
            }
        }
        val safeBase = runCatching { resolveGeminiBaseUrl(baseUrl) }.getOrElse { err ->
            return@withContext Result.failure(err)
        }
        val req = Request.Builder()
            .url("$safeBase/v1beta/models?pageSize=20")
            .header("x-goog-api-key", cleanKey)
            .header("Accept", "application/json")
            .get()
            .build()
        runCatching {
            httpClient.newCall(req).execute().use { res ->
                val raw = res.body?.string().orEmpty()
                if (!res.isSuccessful) {
                    val lower = raw.lowercase()
                    val msg = when {
                        res.code == 401 || res.code == 400 -> "کلید اختصاصی Gemini نامعتبر است (کد ${res.code})."
                        res.code == 403 || "location" in lower ->
                            "دسترسی به Gemini از IP فعلی مسدود است (۴۰۳). آدرس رله اختصاصی (HTTPS) وارد کنید یا از GapGPT استفاده نمایید."
                        else -> "پاسخ ناموفق از سرور Gemini (کد ${res.code})."
                    }
                    throw IllegalStateException(msg)
                }
                val count = runCatching { JSONObject(raw).optJSONArray("models")?.length() ?: 0 }.getOrDefault(0)
                val modelLabel = selectedModel.trim().ifBlank { AiModelCatalog.DEFAULT_PRIMARY }
                "اتصال به Gemini ($safeBase) با موفقیت برقرار شد • $count مدل در دسترس • مدل انتخابی: $modelLabel"
            }
        }.recoverCatching { e ->
            if (e is CancellationException) throw e
            if (e is IllegalStateException) throw e
            throw IllegalStateException("اتصال به سرور Gemini ناموفق بود: ${SecretMasker.safeMessage(e, "خطای شبکه")}", e)
        }
    }

    private fun resolveFallbackEffectiveConfig(
        primaryModelName: String,
        customApiKey: String,
        aiConfig: AiRequestConfig?
    ): AiRequestConfig {
        if (aiConfig != null) return aiConfig
        return if (customApiKey.isNotBlank()) {
            AiRequestConfig(
                provider = com.example.data.model.AiProvider.FIREBASE_GEMINI,
                primaryModelName = primaryModelName,
                customGeminiApiKey = customApiKey
            )
        } else {
            AiRequestConfig(primaryModelName = primaryModelName)
        }
    }

    private fun requireFirebaseReadyOrThrow() {
        if (!isFirebaseAppReady()) {
            throw IllegalStateException(
                "سرویس Firebase AI Logic در حالت محلی فعال نیست. از سرویس‌های داخل ایران (مثل GapGPT) یا کلید اختصاصی با آدرس رله استفاده کنید."
            )
        }
    }
    internal val systemPromptText: String = SalesPersonaPrompt.SYSTEM_PROMPT_FA

    private val baseSystemInstruction = content {
        text(systemPromptText)
    }

    private fun createTextModel(
        modelName: String,
        thinkingLevel: AiThinkingLevel = AiThinkingLevel.DEFAULT,
        isFallbackModel: Boolean = false
    ): GenerativeModel {
        val safeModel = AiModelCatalog.resolveModelId(modelName)
        val level = thinkingLevel.toFirebaseThinkingLevel(safeModel, isFallbackModel = isFallbackModel)
        return Firebase.ai.generativeModel(
            modelName = safeModel,
            systemInstruction = baseSystemInstruction,
            generationConfig = generationConfig {
                thinkingConfig = thinkingConfig {
                    this.thinkingLevel = level
                }
            }
        )
    }

    private fun createStructuredJsonModel(
        modelName: String,
        thinkingLevel: AiThinkingLevel = AiThinkingLevel.DEFAULT,
        isFallbackModel: Boolean = false
    ): GenerativeModel {
        val safeModel = AiModelCatalog.resolveModelId(modelName)
        val level = thinkingLevel.toFirebaseThinkingLevel(safeModel, isFallbackModel = isFallbackModel)
        return Firebase.ai.generativeModel(
            modelName = safeModel,
            systemInstruction = baseSystemInstruction,
            generationConfig = generationConfig {
                responseMimeType = "application/json"
                responseSchema = SmartCustomerReplyPayload.RESPONSE_SCHEMA
                temperature = thinkingLevel.salesTemperature
                // maxOutputTokens is shared with thinking tokens; 8192 safely supports MEDIUM/HIGH reasoning + rich JSON
                maxOutputTokens = 8192
                thinkingConfig = thinkingConfig {
                    this.thinkingLevel = level
                }
            }
        )
    }

    private val fallbackTextModel by lazy {
        createTextModel(AiModelCatalog.FALLBACK_FAST, AiThinkingLevel.LOW, isFallbackModel = true)
    }

    private val fallbackStructuredModel by lazy {
        createStructuredJsonModel(AiModelCatalog.FALLBACK_FAST, AiThinkingLevel.LOW, isFallbackModel = true)
    }

    private fun fullCauseChain(e: Throwable): String =
        SecretMasker.sanitizeText(
            generateSequence(e) { it.cause }
                .map { t ->
                    val cls = t.javaClass.simpleName
                    val msg = t.message?.trim().orEmpty()
                    if (msg.isNotEmpty() && msg != "Something unexpected happened.") "$cls: $msg" else cls
                }
                .distinct()
                .joinToString(" -> ")
        )

    private fun isNonTransientAuthOrClientFailure(e: Exception): Boolean {
        val lower = fullCauseChain(e).lowercase()
        return "app check" in lower ||
            "recaptcha" in lower ||
            "firebaseapp" in lower ||
            "<!doctype html>" in lower ||
            "does not have permission to get url" in lower ||
            NON_TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(lower)
    }

    private fun isTransientAiFailure(e: Exception): Boolean {
        if (isNonTransientAuthOrClientFailure(e)) return false
        if (e is RequestTimeoutException || e is QuotaExceededException) return true
        val lower = fullCauseChain(e).lowercase()
        if (e is ServerException) {
            return TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(lower) ||
                TRANSIENT_SERVER_ERROR_PHRASES.any { phrase -> phrase in lower }
        }
        return "timeout" in lower ||
            "eof" in lower ||
            "reset" in lower ||
            "socket" in lower ||
            "closed" in lower ||
            "stream" in lower ||
            "abort" in lower ||
            "broken pipe" in lower
    }

    private fun toUserFriendlyAiException(e: Exception): IllegalStateException {
        val chain = fullCauseChain(e)
        val lower = chain.lowercase()
        val detail = chain.take(180)
        val message = when {
            "firebaseapp" in lower && "not initialized" in lower ->
                "سرویس Firebase AI Logic روی این دستگاه مقداردهی نشده است."
            "<!doctype html>" in lower ||
                "error 403" in lower ||
                "does not have permission to get url" in lower ->
                "دسترسی به سرور هوش مصنوعی از IP فعلی مسدود است (۴۰۳). لطفاً اتصال شبکه/VPN را بررسی کنید."
            "app check" in lower || "recaptcha" in lower ->
                "تأیید امنیتی App Check ناموفق بود. در صورت نیاز می‌توانید کلید اختصاصی Gemini را در تنظیمات ثبت کنید."
            else ->
                "ارتباط با سرور هوش مصنوعی ناموفق بود: $detail"
        }
        return IllegalStateException(SecretMasker.sanitizeText(message), e)
    }

    private suspend fun <T> runWithFallback(
        primary: GenerativeModel,
        fallback: GenerativeModel,
        streamingBlock: suspend (GenerativeModel) -> T,
        fallbackBlock: suspend (GenerativeModel) -> T
    ): T {
        try {
            return withTimeout(PRIMARY_TIMEOUT_MS) { streamingBlock(primary) }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            if (BuildConfig.DEBUG) Log.w(TAG, "Primary model timed out; failing over to flash-lite")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isTransientAiFailure(e)) {
                throw toUserFriendlyAiException(e)
            }
            if (BuildConfig.DEBUG) Log.w(TAG, "Primary model transient failure (${fullCauseChain(e)}); failing over")
        }
        return try {
            withTimeout(FALLBACK_TIMEOUT_MS) { fallbackBlock(fallback) }
        } catch (e: TimeoutCancellationException) {
            throw IllegalStateException("پاسخ هوش مصنوعی بیش از حد طولانی شد (Timeout). لطفاً دوباره تلاش کنید.", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            throw toUserFriendlyAiException(e)
        }
    }

    private suspend fun callDirectGeminiApi(
        apiKey: String,
        primaryModelName: String,
        history: List<Content>,
        userPrompt: String,
        attachedBitmap: Bitmap? = null,
        audioBytes: ByteArray? = null,
        audioMimeType: String = "audio/ogg",
        expectJson: Boolean = false,
        thinkingLevel: AiThinkingLevel = AiThinkingLevel.DEFAULT,
        baseUrlOverride: String = ""
    ): String = withContext(Dispatchers.IO) {
        val cleanKey = apiKey.trim().replace("\\s+".toRegex(), "")
        val safeBase = resolveGeminiBaseUrl(baseUrlOverride)
        val contentsArray = JSONArray()

        history.forEach { msg ->
            val role = if (msg.role == "model") "model" else "user"
            val partsArray = JSONArray()
            msg.parts.forEach { part ->
                if (part is TextPart && part.text.isNotBlank()) {
                    partsArray.put(JSONObject().put("text", part.text))
                }
            }
            if (partsArray.length() > 0) {
                contentsArray.put(JSONObject().put("role", role).put("parts", partsArray))
            }
        }

        val currentParts = JSONArray()
        if (attachedBitmap != null) {
            val baos = ByteArrayOutputStream()
            attachedBitmap.compress(Bitmap.CompressFormat.JPEG, 82, baos)
            val base64Image = Base64.encodeToString(baos.toByteArray(), Base64.NO_WRAP)
            currentParts.put(
                JSONObject().put(
                    "inline_data",
                    JSONObject().put("mime_type", "image/jpeg").put("data", base64Image)
                )
            )
        }
        if (audioBytes != null && audioBytes.isNotEmpty()) {
            val base64Audio = Base64.encodeToString(audioBytes, Base64.NO_WRAP)
            currentParts.put(
                JSONObject().put(
                    "inline_data",
                    JSONObject().put("mime_type", audioMimeType).put("data", base64Audio)
                )
            )
        }
        currentParts.put(JSONObject().put("text", userPrompt))
        contentsArray.put(JSONObject().put("role", "user").put("parts", currentParts))

        fun buildPayload(includeThinking: Boolean): JSONObject {
            val genCfg = JSONObject()
                .put("temperature", if (expectJson) thinkingLevel.salesTemperature.toDouble() else 0.6)
                .put("maxOutputTokens", 8192)
            if (expectJson) {
                genCfg.put("responseMimeType", "application/json")
            }
            if (includeThinking) {
                genCfg.put(
                    "thinkingConfig",
                    JSONObject().put("thinkingBudget", thinkingLevel.directGeminiBudget)
                )
            }
            return JSONObject()
                .put("system_instruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", systemPromptText))))
                .put("contents", contentsArray)
                .put("generationConfig", genCfg)
        }

        val candidateModels = listOf(
            AiModelCatalog.resolveModelId(primaryModelName),
            AiModelCatalog.FALLBACK_FAST
        ).distinct()

        var lastError: String? = null
        for (modelName in candidateModels) {
            currentCoroutineContext().ensureActive()
            val url = "$safeBase/v1beta/models/$modelName:generateContent"
            var includeThinking = true
            var modelAttempts = 0
            while (modelAttempts < 2) {
                modelAttempts++
                val request = Request.Builder()
                    .url(url)
                    .header("x-goog-api-key", cleanKey)
                    .post(buildPayload(includeThinking).toString().toRequestBody(JSON_MEDIA))
                    .build()

                try {
                    var shouldRetryWithoutThinking = false
                    var moveToNextModel = false
                    httpClient.newCall(request).execute().use { response ->
                        val raw = response.body?.string().orEmpty()
                        if (response.isSuccessful) {
                            val json = JSONObject(raw)
                            val candidates = json.optJSONArray("candidates")
                            if (candidates != null && candidates.length() > 0) {
                                val parts = candidates.getJSONObject(0)?.optJSONObject("content")?.optJSONArray("parts")
                                val sb = StringBuilder()
                                if (parts != null) {
                                    for (i in 0 until parts.length()) {
                                        val partObj = parts.getJSONObject(i)
                                        if (partObj.optBoolean("thought", false)) continue
                                        val text = partObj.optString("text", "")
                                        if (text.isNotEmpty()) sb.append(text)
                                    }
                                }
                                val result = sb.toString().trim()
                                if (result.isNotEmpty()) return@withContext result
                            }
                            lastError = "مدل پاسخ خالی برگرداند."
                            moveToNextModel = true
                        } else {
                            val apiMessage = SecretMasker.sanitizeText(
                                runCatching {
                                    JSONObject(raw).optJSONObject("error")?.optString("message").orEmpty()
                                }.getOrDefault("")
                            )
                            val lower = (apiMessage + raw).lowercase()
                            when {
                                response.code == 400 && includeThinking && ("thinking" in lower || "budget" in lower) -> {
                                    includeThinking = false
                                    shouldRetryWithoutThinking = true
                                }
                                response.code == 400 && ("api key" in lower || "api_key" in lower) ->
                                    throw IllegalStateException("کلید اختصاصی Gemini API نامعتبر است.")
                                response.code == 403 && ("<!doctype html>" in lower || "user location is not supported" in lower) ->
                                    throw IllegalStateException("دسترسی به Gemini از IP فعلی مسدود است.")
                                response.code == 404 || response.code == 429 || response.code == 503 || response.code == 500 -> {
                                    lastError = apiMessage.ifBlank { "کد خطا ${response.code}" }
                                    moveToNextModel = true
                                }
                                else -> {
                                    throw IllegalStateException(apiMessage.ifBlank { "خطای سرور Gemini (کد ${response.code})" })
                                }
                            }
                        }
                    }
                    if (shouldRetryWithoutThinking) continue
                    if (moveToNextModel) break
                } catch (e: CancellationException) {
                    throw e
                } catch (e: IllegalStateException) {
                    throw e
                } catch (e: Exception) {
                    lastError = SecretMasker.safeMessage(e, "خطای شبکه")
                    break
                }
            }
        }

        throw IllegalStateException("ارتباط با مدل Gemini ناموفق بود: ${SecretMasker.sanitizeText(lastError).ifBlank { "خطای نامشخص" }}")
    }

    /**
     * Structured JSON inference with Firebase AI Logic `responseSchema` + optional multimodal audio bytes.
     * Streams chunks into StringBuilder for fast TTFT and strict split-timeout failover.
     */
    suspend fun generateStructuredCustomerReplyJson(
        prompt: String,
        primaryModelName: String = AiModelCatalog.DEFAULT_PRIMARY,
        customApiKey: String = "",
        audioBytes: ByteArray? = null,
        audioMimeType: String = "audio/ogg",
        aiConfig: AiRequestConfig? = null
    ): String {
        val effectiveConfig = resolveFallbackEffectiveConfig(primaryModelName, customApiKey, aiConfig)
        if (effectiveConfig.provider.usesExternalApi) {
            val externalAttempt = runCatching {
                withTimeout(FALLBACK_TIMEOUT_MS) {
                    val promptWithAudioNote = if (
                        audioBytes != null &&
                        audioBytes.isNotEmpty() &&
                        !prompt.contains("[متن پیاده‌سازی‌شده ویس مشتری]")
                    ) {
                        val transcribed = transcribeCustomerVoice(
                            audioBytes = audioBytes,
                            mimeType = audioMimeType,
                            aiConfig = effectiveConfig
                        ).getOrNull()?.trim().orEmpty()
                        if (transcribed.isNotBlank()) {
                            "$prompt\n\n[متن پیاده‌سازی‌شده ویس مشتری]:\n$transcribed"
                        } else {
                            prompt
                        }
                    } else {
                        prompt
                    }
                    gapGptClient.chatCompletion(
                        config = effectiveConfig,
                        systemPrompt = systemPromptText,
                        history = emptyList(),
                        userPrompt = promptWithAudioNote,
                        expectJson = true
                    )
                }
            }
            if (externalAttempt.isSuccess) return externalAttempt.getOrThrow()
            val primaryError = externalAttempt.exceptionOrNull()
            if (primaryError is CancellationException) throw primaryError

            // Optional last-resort failover pool: ONLY runs if explicitly enabled by manager
            if (effectiveConfig.allowForeignAiFailover) {
                val failoverResult = runOptionalForeignStructuredFailover(
                    prompt = prompt,
                    audioBytes = audioBytes,
                    audioMimeType = audioMimeType,
                    effectiveConfig = effectiveConfig
                )
                if (failoverResult.isSuccess) return failoverResult.getOrThrow()
            }
            throw primaryError ?: IllegalStateException("ارتباط با سرویس هوش مصنوعی ناموفق بود.")
        }
        if (effectiveConfig.customGeminiApiKey.isNotBlank()) {
            return withTimeout(FALLBACK_TIMEOUT_MS) {
                callDirectGeminiApi(
                    apiKey = effectiveConfig.customGeminiApiKey,
                    primaryModelName = effectiveConfig.primaryModelName,
                    history = emptyList(),
                    userPrompt = prompt,
                    audioBytes = audioBytes,
                    audioMimeType = audioMimeType,
                    expectJson = true,
                    thinkingLevel = effectiveConfig.thinkingLevel,
                    baseUrlOverride = effectiveConfig.geminiApiBaseUrl
                )
            }
        }

        return generateStructuredViaFirebase(prompt, audioBytes, audioMimeType, effectiveConfig)
    }

    private suspend fun runOptionalForeignStructuredFailover(
        prompt: String,
        audioBytes: ByteArray?,
        audioMimeType: String,
        effectiveConfig: AiRequestConfig
    ): Result<String> {
        if (effectiveConfig.customGeminiApiKey.isNotBlank()) {
            val directRes = runCatching {
                withTimeout(FALLBACK_TIMEOUT_MS) {
                    callDirectGeminiApi(
                        apiKey = effectiveConfig.customGeminiApiKey,
                        primaryModelName = effectiveConfig.primaryModelName,
                        history = emptyList(),
                        userPrompt = prompt,
                        audioBytes = audioBytes,
                        audioMimeType = audioMimeType,
                        expectJson = true,
                        thinkingLevel = effectiveConfig.thinkingLevel,
                        baseUrlOverride = effectiveConfig.geminiApiBaseUrl
                    )
                }
            }
            if (directRes.isSuccess) return directRes
            val directErr = directRes.exceptionOrNull()
            if (directErr is CancellationException) throw directErr
        }
        if (isFirebaseAppReady()) {
            val fbRes = runCatching {
                generateStructuredViaFirebase(prompt, audioBytes, audioMimeType, effectiveConfig)
            }
            if (fbRes.isSuccess) return fbRes
            val fbErr = fbRes.exceptionOrNull()
            if (fbErr is CancellationException) throw fbErr
            return fbRes
        }
        return Result.failure(IllegalStateException("هیچ سرویس پشتیبان خارجی در دسترس نیست."))
    }

    private suspend fun generateStructuredViaFirebase(
        prompt: String,
        audioBytes: ByteArray?,
        audioMimeType: String,
        effectiveConfig: AiRequestConfig
    ): String {
        requireFirebaseReadyOrThrow()
        val inputContent = content("user") {
            if (audioBytes != null && audioBytes.isNotEmpty()) {
                inlineData(audioBytes, audioMimeType)
            }
            text(prompt)
        }

        val primary = createStructuredJsonModel(
            modelName = effectiveConfig.primaryModelName,
            thinkingLevel = effectiveConfig.thinkingLevel,
            isFallbackModel = false
        )
        val fallback = createStructuredJsonModel(
            modelName = AiModelCatalog.FALLBACK_FAST,
            thinkingLevel = effectiveConfig.thinkingLevel,
            isFallbackModel = true
        )
        return runWithFallback(
            primary = primary,
            fallback = fallback,
            streamingBlock = { model ->
                val buffer = StringBuilder()
                model.generateContentStream(inputContent).collect { chunk ->
                    buffer.append(chunk.text.orEmpty())
                }
                buffer.toString()
            },
            fallbackBlock = { model ->
                val buffer = StringBuilder()
                model.generateContentStream(inputContent).collect { chunk ->
                    buffer.append(chunk.text.orEmpty())
                }
                buffer.toString()
            }
        )
    }

    /**
     * Transcribes an incoming customer voice message to fluent Persian text across all configured routes:
     * 1) OpenAI-compatible / GapGPT / Iranian Gateways (`POST /audio/transcriptions`)
     * 2) Direct Gemini API Key (`generateContent` with `inlineData`)
     * 3) Firebase AI Logic (`Firebase.ai` multimodal audio understanding)
     */
    suspend fun transcribeCustomerVoice(
        audioBytes: ByteArray,
        mimeType: String = "audio/ogg",
        aiConfig: AiRequestConfig = AiRequestConfig()
    ): Result<String> {
        if (audioBytes.isEmpty()) {
            return Result.failure(IllegalArgumentException("فایل صوتی دریافتی خالی است."))
        }
        val detectedMime = detectIncomingAudioMimeType(audioBytes, mimeType)

        // 1) External OpenAI-compatible APIs (GapGPT, OpenAI, AvalAI, Liara, MetisAI)
        if (aiConfig.provider.usesExternalApi) {
            val externalRes = runCatching {
                withTimeout(FALLBACK_TIMEOUT_MS) {
                    gapGptClient.transcribeAudio(
                        config = aiConfig,
                        audioBytes = audioBytes,
                        mimeType = detectedMime
                    )
                }
            }.getOrElse { Result.failure(it) }
            val cleanExternal = cleanTranscript(externalRes.getOrNull())
            if (cleanExternal.isNotBlank()) return Result.success(cleanExternal)

            // If external route (e.g. native Claude without STT) failed, try Direct Gemini key if configured
            if (aiConfig.customGeminiApiKey.isNotBlank()) {
                val directRes = transcribeViaDirectGemini(audioBytes, detectedMime, aiConfig)
                if (directRes.isSuccess) return directRes
            }
            return Result.failure(
                externalRes.exceptionOrNull()
                    ?: IllegalStateException("تبدیل پیام صوتی مشتری به متن ناموفق بود.")
            )
        }

        // 2) Direct Gemini API Key
        if (aiConfig.customGeminiApiKey.isNotBlank()) {
            return transcribeViaDirectGemini(audioBytes, detectedMime, aiConfig)
        }

        // 3) Firebase AI Logic multimodal Gemini
        return runCatching {
            requireFirebaseReadyOrThrow()
            val inputContent = content("user") {
                inlineData(audioBytes, detectedMime)
                text(VOICE_TRANSCRIPTION_PROMPT)
            }
            val primary = createTextModel(aiConfig.primaryModelName)
            val raw = runWithFallback(
                primary = primary,
                fallback = fallbackTextModel,
                streamingBlock = { model ->
                    val buffer = StringBuilder()
                    model.generateContentStream(inputContent).collect { chunk ->
                        buffer.append(chunk.text.orEmpty())
                    }
                    buffer.toString()
                },
                fallbackBlock = { model ->
                    model.generateContent(inputContent).text.orEmpty()
                }
            )
            val cleaned = cleanTranscript(raw)
            require(cleaned.isNotBlank()) { "متن پیاده‌سازی‌شده از ویس مشتری خالی بود." }
            cleaned
        }
    }

    private suspend fun transcribeViaDirectGemini(
        audioBytes: ByteArray,
        mimeType: String,
        aiConfig: AiRequestConfig
    ): Result<String> = runCatching {
        val raw = withTimeout(FALLBACK_TIMEOUT_MS) {
            callDirectGeminiApi(
                apiKey = aiConfig.customGeminiApiKey,
                primaryModelName = aiConfig.primaryModelName,
                history = emptyList(),
                userPrompt = VOICE_TRANSCRIPTION_PROMPT,
                audioBytes = audioBytes,
                audioMimeType = mimeType,
                expectJson = false,
                baseUrlOverride = aiConfig.geminiApiBaseUrl
            )
        }
        val cleaned = cleanTranscript(raw)
        require(cleaned.isNotBlank()) { "متن پیاده‌سازی‌شده از ویس مشتری خالی بود." }
        cleaned
    }

    private fun cleanTranscript(raw: String?): String =
        raw.orEmpty()
            .trim()
            .removePrefix("```")
            .removeSuffix("```")
            .trim()
            .trim('"', '«', '»', '\'')
            .replace(Regex("\\s+"), " ")
            .trim()

    private fun detectIncomingAudioMimeType(bytes: ByteArray, fallbackMime: String): String = when {
        com.example.data.local.OggOpusAudioTranscoder.hasOggMagic(bytes) -> "audio/ogg"
        com.example.data.local.OggOpusAudioTranscoder.hasWavMagic(bytes) -> "audio/wav"
        com.example.data.local.OggOpusAudioTranscoder.hasMp3Magic(bytes) -> "audio/mpeg"
        bytes.size >= 12 &&
            bytes[4] == 'f'.code.toByte() &&
            bytes[5] == 't'.code.toByte() &&
            bytes[6] == 'y'.code.toByte() &&
            bytes[7] == 'p'.code.toByte() -> "audio/mp4"
        fallbackMime.isNotBlank() -> fallbackMime
        else -> "audio/ogg"
    }

    suspend fun generateStructuredJsonPrompt(
        prompt: String,
        aiConfig: AiRequestConfig = AiRequestConfig(),
        attachedBitmap: Bitmap? = null
    ): String {
        if (aiConfig.provider.usesExternalApi) {
            val externalRes = runCatching {
                withTimeout(FALLBACK_TIMEOUT_MS) {
                    gapGptClient.chatCompletion(
                        config = aiConfig,
                        systemPrompt = "You are a precise Persian e-commerce catalog extraction assistant. Always respond with valid JSON only.",
                        history = emptyList(),
                        userPrompt = prompt,
                        attachedBitmap = attachedBitmap,
                        expectJson = true
                    )
                }
            }
            if (externalRes.isSuccess) return externalRes.getOrThrow()
            val primaryErr = externalRes.exceptionOrNull()
            if (primaryErr is CancellationException) throw primaryErr
            if (aiConfig.allowForeignAiFailover) {
                if (aiConfig.customGeminiApiKey.isNotBlank()) {
                    val directRes = runCatching {
                        withTimeout(FALLBACK_TIMEOUT_MS) {
                            callDirectGeminiApi(
                                apiKey = aiConfig.customGeminiApiKey,
                                primaryModelName = aiConfig.primaryModelName,
                                history = emptyList(),
                                userPrompt = prompt,
                                attachedBitmap = attachedBitmap,
                                expectJson = true,
                                baseUrlOverride = aiConfig.geminiApiBaseUrl
                            )
                        }
                    }
                    if (directRes.isSuccess) return directRes.getOrThrow()
                    val directErr = directRes.exceptionOrNull()
                    if (directErr is CancellationException) throw directErr
                }
                if (isFirebaseAppReady()) {
                    val fbRes = runCatching {
                        generateStructuredJsonViaFirebase(prompt, aiConfig, attachedBitmap)
                    }
                    if (fbRes.isSuccess) return fbRes.getOrThrow()
                    val fbErr = fbRes.exceptionOrNull()
                    if (fbErr is CancellationException) throw fbErr
                }
            }
            throw primaryErr ?: IllegalStateException("خطا در استخراج ساختاریافته هوش مصنوعی.")
        }
        if (aiConfig.customGeminiApiKey.isNotBlank()) {
            return withTimeout(FALLBACK_TIMEOUT_MS) {
                callDirectGeminiApi(
                    apiKey = aiConfig.customGeminiApiKey,
                    primaryModelName = aiConfig.primaryModelName,
                    history = emptyList(),
                    userPrompt = prompt,
                    attachedBitmap = attachedBitmap,
                    expectJson = true,
                    baseUrlOverride = aiConfig.geminiApiBaseUrl
                )
            }
        }
        return generateStructuredJsonViaFirebase(prompt, aiConfig, attachedBitmap)
    }

    private suspend fun generateStructuredJsonViaFirebase(
        prompt: String,
        aiConfig: AiRequestConfig,
        attachedBitmap: Bitmap?
    ): String {
        requireFirebaseReadyOrThrow()
        val inputContent = content("user") {
            if (attachedBitmap != null) image(attachedBitmap)
            text(prompt)
        }
        val jsonTextModel = Firebase.ai.generativeModel(
            modelName = AiModelCatalog.resolveModelId(aiConfig.primaryModelName),
            generationConfig = generationConfig {
                temperature = 0.2f
                responseMimeType = "application/json"
            }
        )
        val fallbackJsonModel = Firebase.ai.generativeModel(
            modelName = AiModelCatalog.FALLBACK_FAST,
            generationConfig = generationConfig {
                temperature = 0.2f
                responseMimeType = "application/json"
            }
        )
        return runWithFallback(
            primary = jsonTextModel,
            fallback = fallbackJsonModel,
            streamingBlock = { model ->
                val buffer = StringBuilder()
                model.generateContentStream(inputContent).collect { chunk ->
                    buffer.append(chunk.text.orEmpty())
                }
                buffer.toString()
            },
            fallbackBlock = { model ->
                model.generateContent(inputContent).text.orEmpty()
            }
        )
    }

    private fun buildCatalogContext(shopName: String, products: List<LeatherProduct>): String {
        if (products.isEmpty()) {
            return "نام فروشگاه: $shopName (هنوز محصولی در کاتالوگ ثبت نشده است؛ هرگز قیمت یا موجودی ساختگی اعلام نکن)."
        }
        val itemsSummary = products.take(18).joinToString("\n") { p ->
            val pay = p.paymentUrl?.takeIf { it.isNotBlank() }?.let { " | لینک پرداخت: $it" } ?: ""
            val hasImg = if (!p.imageUrl.isNullOrBlank()) " | دارای عکس کاتالوگ" else ""
            "- id=${p.id} | ${p.title} (${p.categoryEnum().faLabel}، ${p.leatherTypeEnum().faLabel}) | قیمت دقیق: ${formatToman(p.priceToman)} | سایز: ${p.sizes} | رنگ: ${p.colors} | موجودی: ${p.stockCount}$hasImg$pay"
        }
        return "نام فروشگاه: $shopName\nکاتالوگ واقعی فروشگاه (قیمت و موجودی فقط از این لیست):\n$itemsSummary"
    }

    private fun buildTrainingContext(trainingItems: List<AiTrainingItem>): String {
        val active = trainingItems.filter { it.enabled && it.content.isNotBlank() }
        if (active.isEmpty()) return ""
        val lines = active.take(20).joinToString("\n") { item ->
            "- [${item.category}] ${item.title}: ${item.content}"
        }
        return "\n\n[اولویت ۱ — آموزش‌های مدیر فروشگاه]:\n$lines"
    }

    private fun brevityInstruction(concise: Boolean): String = if (concise) {
        "\n\nقاعده طول پاسخ: کوتاه و کاربردی پاسخ بده (حداکثر ۲ تا ۳ خط شفاف)."
    } else {
        "\n\nقاعده طول پاسخ: توضیح کامل‌تر، تخصصی‌تر و دقیق‌تر با جزئیات کاربردی ارائه بده (منظم و خوانا)."
    }

    private suspend fun executeSinglePrompt(
        prompt: String,
        primaryModelName: String,
        customApiKey: String,
        aiConfig: AiRequestConfig? = null
    ): String {
        val effectiveConfig = resolveFallbackEffectiveConfig(primaryModelName, customApiKey, aiConfig)
        if (effectiveConfig.provider.usesExternalApi) {
            val externalRes = runCatching {
                withTimeout(FALLBACK_TIMEOUT_MS) {
                    gapGptClient.chatCompletion(
                        config = effectiveConfig,
                        systemPrompt = systemPromptText,
                        history = emptyList(),
                        userPrompt = prompt,
                        expectJson = false
                    )
                }
            }
            if (externalRes.isSuccess) return externalRes.getOrThrow()
            val primaryErr = externalRes.exceptionOrNull()
            if (primaryErr is CancellationException) throw primaryErr
            if (effectiveConfig.allowForeignAiFailover) {
                if (effectiveConfig.customGeminiApiKey.isNotBlank()) {
                    val directRes = runCatching {
                        withTimeout(FALLBACK_TIMEOUT_MS) {
                            callDirectGeminiApi(
                                apiKey = effectiveConfig.customGeminiApiKey,
                                primaryModelName = effectiveConfig.primaryModelName,
                                history = emptyList(),
                                userPrompt = prompt,
                                baseUrlOverride = effectiveConfig.geminiApiBaseUrl
                            )
                        }
                    }
                    if (directRes.isSuccess) return directRes.getOrThrow()
                    val directErr = directRes.exceptionOrNull()
                    if (directErr is CancellationException) throw directErr
                }
                if (isFirebaseAppReady()) {
                    val fbRes = runCatching { executeSinglePromptViaFirebase(prompt, effectiveConfig) }
                    if (fbRes.isSuccess) return fbRes.getOrThrow()
                    val fbErr = fbRes.exceptionOrNull()
                    if (fbErr is CancellationException) throw fbErr
                }
            }
            throw primaryErr ?: IllegalStateException("ارتباط با سرویس هوش مصنوعی ناموفق بود.")
        }
        if (effectiveConfig.customGeminiApiKey.isNotBlank()) {
            return withTimeout(FALLBACK_TIMEOUT_MS) {
                callDirectGeminiApi(
                    apiKey = effectiveConfig.customGeminiApiKey,
                    primaryModelName = effectiveConfig.primaryModelName,
                    history = emptyList(),
                    userPrompt = prompt,
                    baseUrlOverride = effectiveConfig.geminiApiBaseUrl
                )
            }
        }
        return executeSinglePromptViaFirebase(prompt, effectiveConfig)
    }

    private suspend fun executeSinglePromptViaFirebase(
        prompt: String,
        effectiveConfig: AiRequestConfig
    ): String {
        requireFirebaseReadyOrThrow()
        val primary = createTextModel(effectiveConfig.primaryModelName)
        return runWithFallback(
            primary = primary,
            fallback = fallbackTextModel,
            streamingBlock = { model ->
                val buffer = StringBuilder()
                model.generateContentStream(prompt).collect { chunk ->
                    val delta = chunk.text
                    if (!delta.isNullOrEmpty()) buffer.append(delta)
                }
                buffer.toString()
            },
            fallbackBlock = { model ->
                model.generateContent(prompt).text.orEmpty()
            }
        )
    }

    /**
     * Generates a personalized, non-repetitive, strictly truthful Persian follow-up message
     * grounded in recent conversation, customer need profile, viewed products, and real catalog stock.
     */
    suspend fun generateFollowUpMessage(
        shopName: String,
        customerName: String,
        stepIndex: Int,
        maxReminders: Int,
        needProfileSummary: String,
        viewedProducts: List<String>,
        recentConversation: String,
        catalogProducts: List<LeatherProduct>,
        previousFollowUps: List<String>,
        primaryModelName: String = AiModelCatalog.DEFAULT_PRIMARY,
        customApiKey: String = "",
        aiConfig: AiRequestConfig? = null
    ): String {
        val catalogSnippet = buildCatalogContext(shopName, catalogProducts)
        val prevSnippet = if (previousFollowUps.isEmpty()) {
            "ندارد (این اولین یادآوری است)"
        } else {
            previousFollowUps.takeLast(5).mapIndexed { i, m -> "${i + 1}) ${m.take(180)}" }.joinToString("\n")
        }
        val prompt = buildString {
            appendLine("تو فروشنده متخصص و محترمانه فروشگاه چرم طبیعی «$shopName» هستی.")
            appendLine("یک پیام پیگیری کوتاه (۲ تا ۳ خط)، گرم، محترمانه و کاملاً فارسی برای مشتری بنویس (یادآوری شماره ${stepIndex + 1} از $maxReminders).")
            appendLine("قواعد اکید و غیرقابل نقض:")
            appendLine("۱) هرگز ادعای ساختگی درباره کمبود موجودی، آخرین عدد، گران شدن فردا، یا تخفیف محدود تا امشب نگو!")
            appendLine("۲) پیام باید کاملاً جدید و غیرتکراری نسبت به پیام‌های قبلی باشد و یک ارزش واقعی اضافه کند (مثلاً پیشنهاد سایزبندی، نگهداری چرم، ست مکمل، یا مقایسه شفاف مدل‌ها).")
            appendLine("۳) فقط از اطلاعات واقعی کاتالوگ زیر استفاده کن و هیچ قیمت یا موجودی را حدس نزن.")
            if (customerName.isNotBlank()) appendLine("نام مشتری: $customerName")
            if (viewedProducts.isNotEmpty()) appendLine("محصولات دیده‌شده: ${viewedProducts.take(5).joinToString("، ")}")
            if (needProfileSummary.isNotBlank()) appendLine("پروفایل نیازسنجی:\n$needProfileSummary")
            if (recentConversation.isNotBlank()) appendLine("خلاصه گفتگوی اخیر:\n$recentConversation")
            appendLine("پیام‌های پیگیری قبلی (تکرار نشوند):\n$prevSnippet")
            appendLine(catalogSnippet)
            appendLine("فقط متن نهایی پیام مشتری را بدون پیش‌گفتار یا علامت نقل‌قول برگردان.")
        }
        return executeSinglePrompt(
            prompt = prompt,
            primaryModelName = primaryModelName,
            customApiKey = customApiKey,
            aiConfig = aiConfig
        ).trim()
    }

    /**
     * Generates a warm Jalali birthday greeting with an optional grounded leather gift idea.
     */
    suspend fun generateBirthdayGreeting(
        shopName: String,
        customerName: String,
        daysUntilBirthday: Int,
        leatherPreference: String,
        catalogProducts: List<LeatherProduct>,
        primaryModelName: String = AiModelCatalog.DEFAULT_PRIMARY,
        customApiKey: String = "",
        aiConfig: AiRequestConfig? = null
    ): String {
        val timing = when (daysUntilBirthday) {
            0 -> "امروز روز تولد مشتری است"
            1 -> "فردا روز تولد مشتری است"
            else -> "$daysUntilBirthday روز تا تولد شمسی مشتری باقی مانده است"
        }
        val catalogSnippet = buildCatalogContext(shopName, catalogProducts.filter { it.stockCount > 0 }.take(6))
        val prompt = buildString {
            appendLine("تو فروشنده صمیمی و محترمانه فروشگاه چرم طبیعی «$shopName» هستی.")
            appendLine("یک پیام کوتاه و گرم تبریک تولد (۲ تا ۳ خط، فارسی روان) بنویس.")
            appendLine("وضعیت زمان: $timing")
            if (customerName.isNotBlank()) appendLine("نام مشتری: $customerName")
            if (leatherPreference.isNotBlank()) appendLine("سلیقه چرمی مشتری: $leatherPreference")
            appendLine("در انتها می‌توانی یک پیشنهاد هدیه شیک فقط از کاتالوگ واقعی زیر اضافه کنی. هرگز تخفیف یا موجودی ساختگی ادعا نکن.")
            appendLine(catalogSnippet)
            appendLine("فقط متن نهایی پیام را بدون توضیح اضافه برگردان.")
        }
        return executeSinglePrompt(
            prompt = prompt,
            primaryModelName = primaryModelName,
            customApiKey = customApiKey,
            aiConfig = aiConfig
        ).trim()
    }

    suspend fun streamConsultation(
        shopName: String,
        products: List<LeatherProduct>,
        history: List<Content>,
        userPrompt: String,
        attachedBitmap: Bitmap? = null,
        primaryModelName: String = AiModelCatalog.DEFAULT_PRIMARY,
        customApiKey: String = "",
        aiConfig: AiRequestConfig? = null,
        trainingItems: List<AiTrainingItem> = emptyList(),
        concise: Boolean = true,
        onPartialText: (String) -> Unit
    ): String {
        val analysis = CustomerIntentAnalyzer.analyze(userPrompt)
        val matched = KnowledgeMatcher.matchContext(
            customerMessage = userPrompt,
            analysis = analysis,
            trainingItems = trainingItems,
            catalogProducts = products
        )
        val contextualPrompt = buildString {
            append(matched.toPromptContext(shopName = shopName, singleCustomerHistory = ""))
            append(brevityInstruction(concise))
            append("\n\n<customer_message_data>\n")
            append(SmartCustomerResponder.sanitizeCustomerDataTag(userPrompt))
            append("\n</customer_message_data>")
        }

        val effectiveConfig = resolveFallbackEffectiveConfig(primaryModelName, customApiKey, aiConfig)
        if (effectiveConfig.provider.usesExternalApi) {
            val externalRes = runCatching {
                withTimeout(FALLBACK_TIMEOUT_MS) {
                    gapGptClient.chatCompletion(
                        config = effectiveConfig,
                        systemPrompt = systemPromptText,
                        history = history,
                        userPrompt = contextualPrompt,
                        attachedBitmap = attachedBitmap,
                        expectJson = false,
                        onPartialText = onPartialText
                    )
                }
            }
            if (externalRes.isSuccess) return externalRes.getOrThrow()
            val primaryErr = externalRes.exceptionOrNull()
            if (primaryErr is CancellationException) throw primaryErr
            if (effectiveConfig.allowForeignAiFailover) {
                if (effectiveConfig.customGeminiApiKey.isNotBlank()) {
                    val directRes = runCatching {
                        withTimeout(FALLBACK_TIMEOUT_MS) {
                            callDirectGeminiApi(
                                apiKey = effectiveConfig.customGeminiApiKey,
                                primaryModelName = effectiveConfig.primaryModelName,
                                history = history,
                                userPrompt = contextualPrompt,
                                attachedBitmap = attachedBitmap,
                                baseUrlOverride = effectiveConfig.geminiApiBaseUrl
                            )
                        }
                    }
                    if (directRes.isSuccess) {
                        val txt = directRes.getOrThrow()
                        if (txt.isNotEmpty()) onPartialText(txt)
                        return txt
                    }
                    val directErr = directRes.exceptionOrNull()
                    if (directErr is CancellationException) throw directErr
                }
                if (isFirebaseAppReady()) {
                    val fbRes = runCatching {
                        streamConsultationViaFirebase(
                            history = history,
                            contextualPrompt = contextualPrompt,
                            attachedBitmap = attachedBitmap,
                            effectiveConfig = effectiveConfig,
                            onPartialText = onPartialText
                        )
                    }
                    if (fbRes.isSuccess) return fbRes.getOrThrow()
                    val fbErr = fbRes.exceptionOrNull()
                    if (fbErr is CancellationException) throw fbErr
                }
            }
            throw primaryErr ?: IllegalStateException("ارتباط با مشاور هوش مصنوعی ناموفق بود.")
        }

        if (effectiveConfig.customGeminiApiKey.isNotBlank()) {
            val directText = withTimeout(FALLBACK_TIMEOUT_MS) {
                callDirectGeminiApi(
                    apiKey = effectiveConfig.customGeminiApiKey,
                    primaryModelName = effectiveConfig.primaryModelName,
                    history = history,
                    userPrompt = contextualPrompt,
                    attachedBitmap = attachedBitmap,
                    baseUrlOverride = effectiveConfig.geminiApiBaseUrl
                )
            }
            if (directText.isNotEmpty()) onPartialText(directText)
            return directText
        }

        return streamConsultationViaFirebase(
            history = history,
            contextualPrompt = contextualPrompt,
            attachedBitmap = attachedBitmap,
            effectiveConfig = effectiveConfig,
            onPartialText = onPartialText
        )
    }

    private suspend fun streamConsultationViaFirebase(
        history: List<Content>,
        contextualPrompt: String,
        attachedBitmap: Bitmap?,
        effectiveConfig: AiRequestConfig,
        onPartialText: (String) -> Unit
    ): String {
        requireFirebaseReadyOrThrow()
        val inputContent = content("user") {
            if (attachedBitmap != null) image(attachedBitmap)
            text(contextualPrompt)
        }

        val primary = createTextModel(effectiveConfig.primaryModelName)
        return runWithFallback(
            primary = primary,
            fallback = fallbackTextModel,
            streamingBlock = { model ->
                val chat = model.startChat(history = history)
                val accumulated = StringBuilder()
                chat.sendMessageStream(inputContent).collect { chunk ->
                    val delta = chunk.text
                    if (!delta.isNullOrEmpty()) {
                        accumulated.append(delta)
                        onPartialText(accumulated.toString())
                    }
                }
                accumulated.toString()
            },
            fallbackBlock = { model ->
                val chat = model.startChat(history = history)
                val text = chat.sendMessage(inputContent).text.orEmpty()
                if (text.isNotEmpty()) onPartialText(text)
                text
            }
        )
    }

    suspend fun generateProductSalesCaption(
        shopName: String,
        product: LeatherProduct,
        primaryModelName: String = AiModelCatalog.DEFAULT_PRIMARY,
        customApiKey: String = "",
        aiConfig: AiRequestConfig? = null,
        trainingItems: List<AiTrainingItem> = emptyList()
    ): String {
        val prompt = """
            برای ارسال در پیام‌رسان بله از طرف فروشگاه «$shopName» یک کپشن فروش حرفه‌ای، کوتاه و جذاب برای محصول زیر بنویس:
            نام محصول: ${product.title}
            دسته‌بندی: ${product.categoryEnum().faLabel}
            نوع چرم: ${product.leatherTypeEnum().faLabel}
            قیمت دقیق: ${formatToman(product.priceToman)}
            موجودی: ${product.stockCount} عدد
            سایزها: ${product.sizes}
            رنگ‌ها: ${product.colors}
            توضیحات: ${product.description}
            لینک پرداخت: ${product.paymentUrl.orEmpty()}
            ${buildTrainingContext(trainingItems)}
            کپشن کوتاه (حداکثر ۵ خط)، جذاب و همراه با دعوت به خرید باشد.
        """.trimIndent()

        return executeSinglePrompt(prompt, primaryModelName, customApiKey, aiConfig)
    }

    suspend fun generateSellerCoaching(
        shopName: String,
        products: List<LeatherProduct>,
        crmThreads: List<CrmCustomerThread>,
        trainingItems: List<AiTrainingItem> = emptyList(),
        primaryModelName: String = AiModelCatalog.DEFAULT_PRIMARY,
        customApiKey: String = "",
        aiConfig: AiRequestConfig? = null
    ): String {
        val crmSummary = if (crmThreads.isEmpty()) {
            "هنوز پیام مشتری در CRM ثبت نشده است."
        } else {
            crmThreads.take(8).joinToString("\n") { t ->
                "- موضوع: ${t.primaryTopic.faLabel} | وضعیت: ${t.leadStage.faLabel} | تعداد پیام: ${t.totalMessageCount}"
            }
        }

        val prompt = """
            ${buildCatalogContext(shopName, products)}
            ${buildTrainingContext(trainingItems)}

            آمار تجمیعی گفتگوهای اخیر (بدون اطلاعات شخصی مشتریان):
            $crmSummary

            به عنوان مشاور فروش اختصاصی مدیر فروشگاه «$shopName»، در ۳ نکته کوتاه و عملی بگو:
            ۱. بهترین اقدام برای افزایش نرخ تبدیل سفارش‌های فعلی چیست؟
            ۲. کدام محصول موجود در کاتالوگ الان پتانسیل فروش بالاتری دارد؟
            ۳. یک متن پیگیری کوتاه آماده ارسال در بله بنویس.
        """.trimIndent()

        return executeSinglePrompt(prompt, primaryModelName, customApiKey, aiConfig)
    }

    suspend fun analyzeCustomerThread(
        shopName: String,
        products: List<LeatherProduct>,
        thread: CrmCustomerThread,
        trainingItems: List<AiTrainingItem> = emptyList(),
        primaryModelName: String = AiModelCatalog.DEFAULT_PRIMARY,
        customApiKey: String = "",
        aiConfig: AiRequestConfig? = null
    ): String {
        val transcript = thread.messages.takeLast(12).joinToString("\n") { m ->
            val who = if (m.fromSeller) "فروشنده/ربات" else "مشتری"
            "$who: ${SmartCustomerResponder.sanitizeCustomerDataTag(m.text)}"
        }
        val prompt = """
            ${buildCatalogContext(shopName, products)}
            ${buildTrainingContext(trainingItems)}

            گفتگوی این مشتری (${thread.totalMessageCount} پیام، وضعیت: ${thread.leadStage.faLabel}):
            <customer_message_data>
            $transcript
            </customer_message_data>

            در ۳ تا ۴ خط کوتاه برای فروشنده تحلیل کن:
            ۱. نیاز واقعی این مشتری چیست؟
            ۲. بهترین محصول موجود در کاتالوگ برای او کدام است؟
            ۳. یک پاسخ کوتاه آماده ارسال در بله بنویس.
        """.trimIndent()

        return executeSinglePrompt(prompt, primaryModelName, customApiKey, aiConfig)
    }

    /**
     * Stage 9 Content Studio: Generates a Persian marketing post using one of 7 templates and 4 tones.
     * Prices and stock are grounded strictly in the real product catalog (never fabricated).
     */
    suspend fun generateStudioPost(
        shopName: String,
        template: PostTemplate,
        tone: PostTone,
        topicOrNotes: String,
        selectedProduct: LeatherProduct? = null,
        trainingItems: List<AiTrainingItem> = emptyList(),
        primaryModelName: String = AiModelCatalog.DEFAULT_PRIMARY,
        customApiKey: String = "",
        aiConfig: AiRequestConfig? = null
    ): String {
        val productBlock = if (selectedProduct != null) {
            """
            محصول انتخاب‌شده از کاتالوگ واقعی (قیمت و موجودی دقیق):
            - عنوان: ${selectedProduct.title}
            - دسته: ${selectedProduct.categoryEnum().faLabel} | چرم: ${selectedProduct.leatherTypeEnum().faLabel}
            - قیمت دقیق: ${formatToman(selectedProduct.priceToman)}
            - موجودی فعلی: ${selectedProduct.stockCount} عدد
            - سایزها: ${selectedProduct.sizes.ifBlank { "در کاتالوگ درج نشده" }}
            - رنگ‌ها: ${selectedProduct.colors.ifBlank { "در کاتالوگ درج نشده" }}
            - توضیحات: ${selectedProduct.description}
            """.trimIndent()
        } else {
            "محصول خاصی انتخاب نشده است؛ پس هرگز قیمت یا موجودی ساختگی درج نکن."
        }

        val prompt = """
            شما نویسنده محتوای تخصصی برند «$shopName» در استودیو محتوا هستید.
            قالب پست: ${template.labelFa} — ${template.promptGuidance}
            لحن انتخابی: ${tone.labelFa} — ${tone.promptGuidance}

            $productBlock
            ${buildTrainingContext(trainingItems)}

            موضوع یا نکات تکمیلی مدیر فروشگاه:
            <customer_message_data>
            ${SmartCustomerResponder.sanitizeCustomerDataTag(topicOrNotes.ifBlank { "معرفی اصالت چرم طبیعی دست‌دوز" })}
            </customer_message_data>

            خروجی را به فارسی روان، خوانا و استاندارد برای انتشار در کانال بله یا اینستاگرام بنویس:
            - خط اول: یک تیتر کوتاه و چشم‌گیر.
            - بدنه: ۴ تا ۶ خط منظم با بولت‌های تمیز.
            - انتها: یک دعوت به اقدام محترمانه و حداکثر ۳ هشتگ مرتبط با چرم طبیعی.
            - هرگز ادعای دروغ، تضمین مالی/پزشکی یا اطلاعات محرمانه تولید نکن.
        """.trimIndent()

        return executeSinglePrompt(prompt, primaryModelName, customApiKey, aiConfig)
    }

    /**
     * Dynamically fetches available Gemini TTS models from the Gemini `ListModels` REST endpoint.
     */
    suspend fun fetchAvailableGeminiTtsModels(
        apiKey: String,
        baseUrlOverride: String = ""
    ): Result<List<String>> = withContext(Dispatchers.IO) {
        val cleanKey = apiKey.trim().replace(Regex("\\s+"), "")
        if (cleanKey.isBlank()) {
            return@withContext Result.failure(
                IllegalStateException("برای دریافت فهرست پویا (ListModels)، ابتدا کلید اختصاصی Gemini را وارد کنید.")
            )
        }
        val safeBase = runCatching { resolveGeminiBaseUrl(baseUrlOverride) }.getOrElse {
            return@withContext Result.failure(it)
        }
        val req = Request.Builder()
            .url("$safeBase/v1beta/models?pageSize=200")
            .header("x-goog-api-key", cleanKey)
            .header("Accept", "application/json")
            .get()
            .build()

        runCatching {
            httpClient.newCall(req).execute().use { res ->
                val raw = res.body?.string().orEmpty()
                if (!res.isSuccessful) {
                    val apiMsg = SecretMasker.sanitizeText(
                        runCatching { JSONObject(raw).optJSONObject("error")?.optString("message").orEmpty() }.getOrDefault("")
                    )
                    throw IllegalStateException(apiMsg.ifBlank { "دریافت مدل‌های Gemini ناموفق بود (کد ${res.code})" })
                }
                val modelsArr = JSONObject(raw).optJSONArray("models") ?: JSONArray()
                val discovered = mutableListOf<String>()
                for (i in 0 until modelsArr.length()) {
                    val item = modelsArr.optJSONObject(i) ?: continue
                    val rawName = item.optString("name", "").removePrefix("models/").trim()
                    val displayName = item.optString("displayName", "")
                    if (rawName.isBlank()) continue
                    if ("tts" in rawName.lowercase() || "tts" in displayName.lowercase()) {
                        discovered.add(rawName)
                    }
                }
                discovered.distinct().sorted()
            }
        }.recoverCatching { e ->
            if (e is CancellationException) throw e
            if (e is IllegalStateException) throw e
            throw IllegalStateException("خطا در دریافت لیست مدل‌های Gemini: ${SecretMasker.safeMessage(e, "خطای شبکه")}", e)
        }
    }

    /**
     * Synthesizes natural Persian speech across ALL 3 routes strictly from the unified [TtsConfig]:
     * 1) Firebase AI Logic (`TtsProvider.FIREBASE_GEMINI`) — explicitly locks `speechConfig = SpeechConfig(voice = Voice(voiceName))`
     * 2) Direct Gemini API Key (`TtsProvider.DIRECT_GEMINI`) — explicitly locks `prebuiltVoiceConfig.voiceName = voiceName`
     * 3) OpenAI-compatible gateway (`TtsProvider.OPENAI_COMPATIBLE`) — passes unified model, voice, instructions, speed
     *
     * Rules:
     * - Pre-normalizes Persian text (prices/numbers to words, emoji/link removal, unit expansion).
     * - Never truncates mid-sentence (`take(700)` removed); splits strictly on sentence boundaries and stitches PCM chunks.
     * - Automatic fallback across models or providers is OFF by default and runs ONLY when `ttsConfig.allowFallback == true`.
     */
    suspend fun synthesizePersianSpeech(
        text: String,
        aiConfig: AiRequestConfig = AiRequestConfig(),
        ttsOverride: TtsConfig? = null
    ): Result<TtsSynthesisResult> {
        val normalizedText = PersianTtsTextNormalizer.normalizeForTts(text)
        if (normalizedText.isBlank()) {
            return Result.failure(IllegalArgumentException("متن برای تبدیل به صوت خالی است."))
        }
        val chunks = PersianTtsTextNormalizer.splitAtSentenceBoundaries(normalizedText, maxChunkChars = 550)
        val effectiveTts = ttsOverride ?: aiConfig.ttsConfig

        val primaryResult = executeSingleProviderTts(
            provider = effectiveTts.provider,
            ttsConfig = effectiveTts,
            aiConfig = aiConfig,
            chunks = chunks,
            normalizedText = normalizedText
        )
        if (primaryResult.isSuccess || !effectiveTts.allowFallback) {
            return primaryResult
        }

        // Optional backup provider fallback — ONLY active when user explicitly enabled "اجازه سرویس پشتیبان"
        // Iran-accessible OpenAI-compatible gateway FIRST; Direct Gemini & Firebase AI Logic LAST.
        val backupProviders = buildList {
            if (effectiveTts.provider != TtsProvider.OPENAI_COMPATIBLE && aiConfig.gapGptApiKey.isNotBlank()) {
                add(TtsProvider.OPENAI_COMPATIBLE)
            }
            if (effectiveTts.provider != TtsProvider.DIRECT_GEMINI && aiConfig.customGeminiApiKey.isNotBlank()) {
                add(TtsProvider.DIRECT_GEMINI)
            }
            if (effectiveTts.provider != TtsProvider.FIREBASE_GEMINI && isFirebaseAppReady()) {
                add(TtsProvider.FIREBASE_GEMINI)
            }
        }
        for (backupProvider in backupProviders) {
            currentCoroutineContext().ensureActive()
            val backupConfig = effectiveTts.copy(
                provider = backupProvider,
                model = TtsCatalog.defaultModelFor(backupProvider),
                voiceName = if (backupProvider.isGeminiFamily == effectiveTts.provider.isGeminiFamily) {
                    effectiveTts.effectiveVoiceName()
                } else {
                    TtsCatalog.defaultVoiceFor(backupProvider)
                }
            )
            val backupResult = executeSingleProviderTts(
                provider = backupProvider,
                ttsConfig = backupConfig,
                aiConfig = aiConfig,
                chunks = chunks,
                normalizedText = normalizedText
            )
            if (backupResult.isSuccess) return backupResult
        }
        return primaryResult
    }

    private suspend fun executeSingleProviderTts(
        provider: TtsProvider,
        ttsConfig: TtsConfig,
        aiConfig: AiRequestConfig,
        chunks: List<String>,
        normalizedText: String
    ): Result<TtsSynthesisResult> = when (provider) {
        TtsProvider.FIREBASE_GEMINI -> if (isFirebaseAppReady()) {
            synthesizeViaFirebaseGemini(
                chunks = chunks,
                normalizedText = normalizedText,
                ttsConfig = ttsConfig.copy(provider = TtsProvider.FIREBASE_GEMINI),
                aiConfig = aiConfig
            )
        } else {
            // Auto-route cleanly in local mode to custom Gemini relay or GapGPT/OpenAI
            when {
                aiConfig.customGeminiApiKey.isNotBlank() -> callDirectGeminiTtsApi(
                    apiKey = aiConfig.customGeminiApiKey,
                    chunks = chunks,
                    normalizedText = normalizedText,
                    ttsConfig = ttsConfig.copy(
                        provider = TtsProvider.DIRECT_GEMINI,
                        model = TtsCatalog.DEFAULT_DIRECT_GEMINI_TTS_MODEL
                    ),
                    baseUrlOverride = aiConfig.geminiApiBaseUrl
                )
                aiConfig.gapGptApiKey.isNotBlank() -> gapGptClient.generateSpeech(
                    config = aiConfig,
                    text = normalizedText,
                    ttsOverride = ttsConfig.copy(
                        provider = TtsProvider.OPENAI_COMPATIBLE,
                        model = TtsCatalog.DEFAULT_OPENAI_TTS_MODEL,
                        voiceName = TtsCatalog.DEFAULT_OPENAI_VOICE
                    )
                )
                else -> Result.failure(
                    IllegalStateException("برای تولید صدای فارسی بدون ورود با گوگل، کلید GapGPT یا کلید Gemini را در بخش «اتصالات» تنظیمات وارد کنید.")
                )
            }
        }
        TtsProvider.DIRECT_GEMINI -> callDirectGeminiTtsApi(
            apiKey = aiConfig.customGeminiApiKey,
            chunks = chunks,
            normalizedText = normalizedText,
            ttsConfig = ttsConfig.copy(provider = TtsProvider.DIRECT_GEMINI),
            baseUrlOverride = aiConfig.geminiApiBaseUrl
        )
        TtsProvider.OPENAI_COMPATIBLE -> gapGptClient.generateSpeech(
            config = aiConfig,
            text = normalizedText,
            ttsOverride = ttsConfig.copy(provider = TtsProvider.OPENAI_COMPATIBLE)
        )
    }

    private fun buildGeminiTtsPrompt(chunkText: String, ttsConfig: TtsConfig): String {
        val style = ttsConfig.effectiveStyleInstruction()
        val speedHint = TtsCatalog.speedHintFa(ttsConfig.effectiveSpeed())
        return "لحن و سبک خوانش: $style ($speedHint).\n" +
            "متن فارسی زیر را دقیقاً کلمه‌به‌کلمه، با صدای ثابت و طبیعی بخوان و هیچ کلمه‌ای اضافه یا کم نکن:\n$chunkText"
    }

    @OptIn(PublicPreviewAPI::class)
    private suspend fun synthesizeViaFirebaseGemini(
        chunks: List<String>,
        normalizedText: String,
        ttsConfig: TtsConfig,
        aiConfig: AiRequestConfig = AiRequestConfig()
    ): Result<TtsSynthesisResult> {
        if (!isFirebaseAppReady()) {
            return when {
                aiConfig.customGeminiApiKey.isNotBlank() -> callDirectGeminiTtsApi(
                    apiKey = aiConfig.customGeminiApiKey,
                    chunks = chunks,
                    normalizedText = normalizedText,
                    ttsConfig = ttsConfig.copy(
                        provider = TtsProvider.DIRECT_GEMINI,
                        model = TtsCatalog.DEFAULT_DIRECT_GEMINI_TTS_MODEL
                    ),
                    baseUrlOverride = aiConfig.geminiApiBaseUrl
                )
                aiConfig.gapGptApiKey.isNotBlank() -> gapGptClient.generateSpeech(
                    config = aiConfig,
                    text = normalizedText,
                    ttsOverride = ttsConfig.copy(
                        provider = TtsProvider.OPENAI_COMPATIBLE,
                        model = TtsCatalog.DEFAULT_OPENAI_TTS_MODEL,
                        voiceName = TtsCatalog.DEFAULT_OPENAI_VOICE
                    )
                )
                else -> Result.failure(
                    IllegalStateException("برای تولید صدای فارسی بدون ورود با گوگل، کلید GapGPT یا کلید Gemini را در بخش «اتصالات» تنظیمات وارد کنید.")
                )
            }
        }
        val selectedModel = ttsConfig.effectiveModel()
        val selectedVoice = ttsConfig.effectiveVoiceName()
        val candidateModels = if (ttsConfig.allowFallback) {
            listOf(selectedModel, TtsCatalog.DEFAULT_GEMINI_TTS_MODEL, TtsCatalog.DEFAULT_DIRECT_GEMINI_TTS_MODEL).distinct()
        } else {
            listOf(selectedModel)
        }

        var lastError: Throwable? = null
        for (modelName in candidateModels) {
            currentCoroutineContext().ensureActive()
            val modelAttempt = try {
                withTimeout(FALLBACK_TIMEOUT_MS * chunks.size.coerceAtMost(3)) {
                    val ttsModel = Firebase.ai.generativeModel(
                        modelName = modelName,
                        generationConfig = generationConfig {
                            responseModalities = listOf(ResponseModality.AUDIO)
                            speechConfig = SpeechConfig(voice = Voice(selectedVoice))
                        }
                    )
                    val audioParts = mutableListOf<Pair<ByteArray, String>>()
                    for (chunk in chunks) {
                        currentCoroutineContext().ensureActive()
                        val response = ttsModel.generateContent(buildGeminiTtsPrompt(chunk, ttsConfig))
                        val audioPart = response.candidates
                            .firstOrNull()
                            ?.content
                            ?.parts
                            ?.filterIsInstance<InlineDataPart>()
                            ?.firstOrNull { it.mimeType.startsWith("audio/", ignoreCase = true) }
                        if (audioPart != null && audioPart.inlineData.isNotEmpty()) {
                            audioParts.add(audioPart.inlineData to audioPart.mimeType)
                        } else {
                            return@withTimeout Result.failure<TtsSynthesisResult>(
                                IllegalStateException("مدل صوتی $modelName خروجی صوتی برنگرداند.")
                            )
                        }
                    }
                    assembleGeminiAudioChunks(
                        parts = audioParts,
                        provider = TtsProvider.FIREBASE_GEMINI,
                        modelName = modelName,
                        voiceName = selectedVoice,
                        normalizedText = normalizedText
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: TimeoutCancellationException) {
                Result.failure(IllegalStateException("زمان تولید پاسخ صوتی به پایان رسید. دوباره تلاش کنید.", e))
            } catch (e: Exception) {
                Result.failure(toUserFriendlyAiException(e))
            }

            if (modelAttempt.isSuccess) return modelAttempt
            lastError = modelAttempt.exceptionOrNull()
            if (!ttsConfig.allowFallback) return modelAttempt
        }
        return Result.failure(lastError ?: IllegalStateException("تولید صوت در Firebase AI Logic ناموفق بود."))
    }

    private suspend fun callDirectGeminiTtsApi(
        apiKey: String,
        chunks: List<String>,
        normalizedText: String,
        ttsConfig: TtsConfig,
        baseUrlOverride: String = ""
    ): Result<TtsSynthesisResult> = withContext(Dispatchers.IO) {
        val cleanKey = apiKey.trim().replace(Regex("\\s+"), "")
        if (cleanKey.isBlank()) {
            return@withContext Result.failure(
                IllegalStateException("کلید اختصاصی Gemini API در تنظیمات وارد نشده است.")
            )
        }
        val safeBase = runCatching { resolveGeminiBaseUrl(baseUrlOverride) }.getOrElse {
            return@withContext Result.failure(it)
        }
        val selectedModel = ttsConfig.effectiveModel()
        val selectedVoice = ttsConfig.effectiveVoiceName()
        val candidateModels = if (ttsConfig.allowFallback) {
            listOf(selectedModel, TtsCatalog.DEFAULT_DIRECT_GEMINI_TTS_MODEL, TtsCatalog.DEFAULT_GEMINI_TTS_MODEL).distinct()
        } else {
            listOf(selectedModel)
        }

        var lastError: String? = null
        for (modelName in candidateModels) {
            currentCoroutineContext().ensureActive()
            val audioParts = mutableListOf<Pair<ByteArray, String>>()
            var modelFailed = false

            for (chunk in chunks) {
                currentCoroutineContext().ensureActive()
                val ttsPrompt = buildGeminiTtsPrompt(chunk, ttsConfig)
                val payload = JSONObject()
                    .put(
                        "contents",
                        JSONArray().put(
                            JSONObject()
                                .put("role", "user")
                                .put("parts", JSONArray().put(JSONObject().put("text", ttsPrompt)))
                        )
                    )
                    .put(
                        "generationConfig",
                        JSONObject()
                            .put("responseModalities", JSONArray().put("AUDIO"))
                            .put(
                                "speechConfig",
                                JSONObject().put(
                                    "voiceConfig",
                                    JSONObject().put(
                                        "prebuiltVoiceConfig",
                                        JSONObject().put("voiceName", selectedVoice)
                                    )
                                )
                            )
                    )

                val req = Request.Builder()
                    .url("$safeBase/v1beta/models/$modelName:generateContent")
                    .header("x-goog-api-key", cleanKey)
                    .post(payload.toString().toRequestBody(JSON_MEDIA))
                    .build()
                try {
                    httpClient.newCall(req).execute().use { res ->
                        val raw = res.body?.string().orEmpty()
                        if (!res.isSuccessful) {
                            val apiMsg = SecretMasker.sanitizeText(
                                runCatching { JSONObject(raw).optJSONObject("error")?.optString("message").orEmpty() }.getOrDefault("")
                            )
                            lastError = apiMsg.ifBlank { "خطای سرویس صوتی Gemini (کد ${res.code})" }
                            modelFailed = true
                            return@use
                        }
                        val root = JSONObject(raw)
                        val parts = root.optJSONArray("candidates")
                            ?.optJSONObject(0)
                            ?.optJSONObject("content")
                            ?.optJSONArray("parts")
                        var extractedPart: Pair<ByteArray, String>? = null
                        if (parts != null) {
                            for (i in 0 until parts.length()) {
                                val part = parts.optJSONObject(i) ?: continue
                                val inlineObj = part.optJSONObject("inlineData") ?: part.optJSONObject("inline_data")
                                if (inlineObj != null) {
                                    val mime = inlineObj.optString("mimeType", "")
                                        .ifBlank { inlineObj.optString("mime_type", "audio/L16;rate=24000") }
                                    val b64 = inlineObj.optString("data", "")
                                    if (b64.isNotBlank()) {
                                        val rawBytes = Base64.decode(b64, Base64.DEFAULT)
                                        if (rawBytes.isNotEmpty()) {
                                            extractedPart = rawBytes to mime
                                            break
                                        }
                                    }
                                }
                            }
                        }
                        if (extractedPart != null) {
                            audioParts.add(extractedPart)
                        } else {
                            lastError = "مدل صوتی Gemini داده صوتی برنگرداند."
                            modelFailed = true
                        }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    lastError = SecretMasker.safeMessage(e, "خطای شبکه در سرویس صوتی Gemini")
                    modelFailed = true
                }
                if (modelFailed) break
            }

            if (!modelFailed && audioParts.size == chunks.size) {
                val assembled = assembleGeminiAudioChunks(
                    parts = audioParts,
                    provider = TtsProvider.DIRECT_GEMINI,
                    modelName = modelName,
                    voiceName = selectedVoice,
                    normalizedText = normalizedText
                )
                if (assembled.isSuccess) return@withContext assembled
                lastError = assembled.exceptionOrNull()?.message
            }
            if (!ttsConfig.allowFallback) break
        }
        Result.failure(IllegalStateException(lastError ?: "سرویس تبدیل متن به صوت Gemini در دسترس نبود."))
    }

    private fun assembleGeminiAudioChunks(
        parts: List<Pair<ByteArray, String>>,
        provider: TtsProvider,
        modelName: String,
        voiceName: String,
        normalizedText: String
    ): Result<TtsSynthesisResult> {
        if (parts.isEmpty()) {
            return Result.failure(IllegalStateException("خروجی صوتی خالی بود."))
        }
        val firstBytes = parts.first().first
        val firstMime = parts.first().second.lowercase()

        // Single already-encoded OGG or MP3 chunk -> pass through directly
        if (parts.size == 1 && (OggOpusAudioTranscoder.hasOggMagic(firstBytes) || "ogg" in firstMime || "opus" in firstMime)) {
            return Result.success(
                TtsSynthesisResult(
                    audioBytes = firstBytes,
                    extension = "ogg",
                    provider = provider,
                    model = modelName,
                    voiceName = voiceName,
                    normalizedText = normalizedText,
                    chunkCount = 1,
                    isRawPcm16 = false
                )
            )
        }
        if (parts.size == 1 && (OggOpusAudioTranscoder.hasMp3Magic(firstBytes) || "mpeg" in firstMime || "mp3" in firstMime)) {
            return Result.success(
                TtsSynthesisResult(
                    audioBytes = firstBytes,
                    extension = "mp3",
                    provider = provider,
                    model = modelName,
                    voiceName = voiceName,
                    normalizedText = normalizedText,
                    chunkCount = 1,
                    isRawPcm16 = false
                )
            )
        }

        // PCM16 or WAV chunks -> parse rate/channels accurately, normalize mono PCM16, and stitch cleanly
        val pcmChunks = mutableListOf<ByteArray>()
        var targetRate = 24_000
        parts.forEachIndexed { idx, (bytes, mime) ->
            val (pcm, spec) = if (OggOpusAudioTranscoder.hasWavMagic(bytes)) {
                OggOpusAudioTranscoder.extractPcmFromWav(bytes)
                    ?: return Result.failure(IllegalStateException("سربرگ WAV دریافتی معتبر نیست."))
            } else {
                bytes to OggOpusAudioTranscoder.parsePcmSpec(mime)
            }
            if (idx == 0) targetRate = spec.sampleRate
            val mono = OggOpusAudioTranscoder.ensureMonoPcm16(pcm, spec.channels)
            val aligned = if (spec.sampleRate != targetRate) {
                OggOpusAudioTranscoder.resamplePcm16Mono(mono, spec.sampleRate, targetRate)
            } else {
                mono
            }
            pcmChunks.add(aligned)
        }

        val stitchedPcm = OggOpusAudioTranscoder.concatenatePcm16Mono(
            chunks = pcmChunks,
            sampleRate = targetRate
        )
        return Result.success(
            TtsSynthesisResult(
                audioBytes = stitchedPcm,
                extension = "pcm",
                provider = provider,
                model = modelName,
                voiceName = voiceName,
                normalizedText = normalizedText,
                sampleRate = targetRate,
                channels = 1,
                chunkCount = parts.size,
                isRawPcm16 = true
            )
        )
    }

    /**
     * Stage 9: Dynamically discovers image-capable models for the active AI provider via real ListModels / `/models` APIs.
     * Never uses hardcoded legacy fallback arrays.
     */
    suspend fun discoverAvailableImageModels(aiConfig: AiRequestConfig): Result<List<String>> {
        if (aiConfig.provider.usesExternalApi) {
            return gapGptClient.fetchAvailableImageModels(aiConfig)
        }
        if (aiConfig.customGeminiApiKey.isNotBlank()) {
            return fetchAvailableGeminiImageModels(
                apiKey = aiConfig.customGeminiApiKey,
                baseUrlOverride = aiConfig.geminiApiBaseUrl
            )
        }
        return Result.success(AiModelCatalog.FIREBASE_IMAGE_MODELS)
    }

    /**
     * Stage 9: Calls official Gemini `GET /v1beta/models` (ListModels) with `x-goog-api-key`
     * and extracts all image-generation-capable models available to this specific key.
     */
    suspend fun fetchAvailableGeminiImageModels(
        apiKey: String,
        baseUrlOverride: String = ""
    ): Result<List<String>> = withContext(Dispatchers.IO) {
        val cleanKey = apiKey.trim().replace(Regex("\\s+"), "")
        if (cleanKey.isBlank()) {
            return@withContext Result.failure(IllegalStateException("کلید اختصاصی Gemini API وارد نشده است."))
        }
        val base = runCatching { resolveGeminiBaseUrl(baseUrlOverride) }.getOrElse {
            return@withContext Result.failure(it)
        }
        val req = Request.Builder()
            .url("$base/v1beta/models?pageSize=200")
            .header("x-goog-api-key", cleanKey)
            .header("Accept", "application/json")
            .get()
            .build()
        try {
            httpClient.newCall(req).execute().use { res ->
                val raw = res.body?.string().orEmpty()
                if (!res.isSuccessful) {
                    return@withContext Result.failure(mapDirectGeminiImageError(res.code, raw, ""))
                }
                val modelsArr = runCatching { JSONObject(raw).optJSONArray("models") }.getOrNull() ?: JSONArray()
                val discovered = mutableListOf<String>()
                for (i in 0 until modelsArr.length()) {
                    val obj = modelsArr.optJSONObject(i) ?: continue
                    val rawName = obj.optString("name", "").trim()
                    val shortId = rawName.removePrefix("models/").trim()
                    if (shortId.isBlank()) continue
                    val methods = mutableListOf<String>()
                    val methodsArr = obj.optJSONArray("supportedGenerationMethods")
                    if (methodsArr != null) {
                        for (m in 0 until methodsArr.length()) {
                            methods.add(methodsArr.optString(m, "").lowercase())
                        }
                    }
                    val lower = shortId.lowercase()
                    val supportsPredict = methods.any { it == "predict" || it == "generateimages" }
                    val supportsGenerateContent = methods.any { it == "generatecontent" }
                    val isImageModel = ("imagen" in lower && (supportsPredict || methods.isEmpty())) ||
                        (("image" in lower || "banana" in lower) && (supportsGenerateContent || methods.isEmpty()))
                    if (isImageModel) {
                        discovered.add(shortId)
                    }
                }
                Result.success(discovered.distinct())
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(
                IllegalStateException(
                    "خطا در دریافت لیست مدل‌های تصویر از Gemini (ListModels): ${SecretMasker.safeMessage(e, "خطای شبکه")}",
                    e
                )
            )
        }
    }

    /**
     * Stage 9 Content Studio: Generates studio leather product imagery using the active AI provider
     * and the dedicated image model (`aiConfig.imageModel`, separate from text model):
     * 1) External OpenAI-compatible provider -> `/images/generations` (dynamic `/models` discovery)
     * 2) Custom Gemini API key -> direct Gemini/Imagen REST (`x-goog-api-key`, dynamic `ListModels` discovery)
     * 3) Firebase AI Logic -> selected image model (`ResponseModality.IMAGE`, 60s timeout)
     * Never returns fake/procedural images or hardcoded legacy fallback lists.
     */
    suspend fun generateLeatherStudioImage(
        subjectPrompt: String,
        styleHint: String = "editorial luxury studio lighting",
        aiConfig: AiRequestConfig = AiRequestConfig(),
        cachedImageModels: List<String> = emptyList()
    ): Bitmap {
        val cleanSubject = subjectPrompt.trim().take(400)
        require(cleanSubject.isNotEmpty()) { "شرح تصویر برای تصویرسازی هوش مصنوعی خالی است." }

        val fullPrompt = """
            Professional editorial product photography for a handmade Persian natural leather atelier.
            Subject: $cleanSubject.
            Style: $styleHint, rich natural full-grain leather texture, warm brass hardware, subtle saddle-stitch detail, clean luxury composition with soft studio shadows, no embedded text, no watermarks, no logos.
        """.trimIndent()

        if (aiConfig.provider.usesExternalApi) {
            return try {
                withTimeout(IMAGE_GEN_TIMEOUT_MS) {
                    gapGptClient.generateImage(aiConfig, fullPrompt, cachedImageModels)
                }
            } catch (e: TimeoutCancellationException) {
                throw IllegalStateException("زمان تصویرسازی هوش مصنوعی (۶۰ ثانیه) به پایان رسید. لطفاً دوباره تلاش کنید.", e)
            }
        }

        if (aiConfig.customGeminiApiKey.isNotBlank()) {
            return try {
                withTimeout(IMAGE_GEN_TIMEOUT_MS) {
                    callDirectGeminiImageApi(
                        apiKey = aiConfig.customGeminiApiKey,
                        prompt = fullPrompt,
                        selectedImageModel = aiConfig.imageModel,
                        cachedImageModels = cachedImageModels,
                        baseUrlOverride = aiConfig.geminiApiBaseUrl
                    )
                }
            } catch (e: TimeoutCancellationException) {
                throw IllegalStateException("زمان تصویرسازی هوش مصنوعی (۶۰ ثانیه) به پایان رسید. لطفاً دوباره تلاش کنید.", e)
            }
        }

        requireFirebaseReadyOrThrow()
        val firebaseImageModelName = aiConfig.imageModel.trim().ifBlank { AiModelCatalog.IMAGE_GEN_MODEL }
        val imageModel = Firebase.ai.generativeModel(
            modelName = firebaseImageModelName,
            generationConfig = generationConfig {
                responseModalities = listOf(ResponseModality.IMAGE)
            }
        )

        return try {
            withTimeout(IMAGE_GEN_TIMEOUT_MS) {
                val response = imageModel.generateContent(fullPrompt)
                val bitmap = response.candidates
                    .firstOrNull()
                    ?.content
                    ?.parts
                    ?.filterIsInstance<ImagePart>()
                    ?.firstOrNull()
                    ?.image
                bitmap ?: throw IllegalStateException("مدل تصویرسازی خروجی تصویری برنگرداند. شرح تصویر را واضح‌تر کنید و دوباره امتحان کنید.")
            }
        } catch (e: TimeoutCancellationException) {
            throw IllegalStateException("زمان تصویرسازی هوش مصنوعی (۶۰ ثانیه) به پایان رسید. لطفاً دوباره تلاش کنید.", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: IllegalStateException) {
            throw e
        } catch (e: Exception) {
            throw toUserFriendlyAiException(e)
        }
    }

    private suspend fun callDirectGeminiImageApi(
        apiKey: String,
        prompt: String,
        selectedImageModel: String = "",
        cachedImageModels: List<String> = emptyList(),
        baseUrlOverride: String = ""
    ): Bitmap = withContext(Dispatchers.IO) {
        val cleanKey = apiKey.trim().replace(Regex("\\s+"), "")
        val base = resolveGeminiBaseUrl(baseUrlOverride)
        val explicitModel = selectedImageModel.trim().removePrefix("models/")
        val resolvedModels: List<String> = when {
            explicitModel.isNotBlank() -> listOf(explicitModel)
            cachedImageModels.isNotEmpty() -> cachedImageModels.map { it.trim().removePrefix("models/") }.filter { it.isNotBlank() }.distinct()
            else -> fetchAvailableGeminiImageModels(cleanKey, base).getOrElse { err ->
                throw IllegalStateException(
                    err.message ?: "خطا در دریافت مدل‌های تصویر Gemini. دسترسی کلید API خود را بررسی کنید.",
                    err
                )
            }
        }
        if (resolvedModels.isEmpty()) {
            throw IllegalStateException(
                "کلید Gemini شما در حال حاضر به هیچ مدل تصویرسازی (Imagen یا Gemini Image) دسترسی ندارد. در تنظیمات ← تصویرسازی مدل‌های مجاز را بررسی کنید یا از پلن دارای دسترسی تصویر استفاده نمایید."
            )
        }

        var lastError: IllegalStateException? = null

        for (modelName in resolvedModels) {
            currentCoroutineContext().ensureActive()
            val isImagen = modelName.lowercase().startsWith("imagen")
            val req = if (isImagen) {
                val predictBody = JSONObject()
                    .put("instances", JSONArray().put(JSONObject().put("prompt", prompt)))
                    .put("parameters", JSONObject().put("sampleCount", 1))
                Request.Builder()
                    .url("$base/v1beta/models/$modelName:predict")
                    .header("x-goog-api-key", cleanKey)
                    .post(predictBody.toString().toRequestBody(JSON_MEDIA))
                    .build()
            } else {
                val contentBody = JSONObject()
                    .put(
                        "contents",
                        JSONArray().put(
                            JSONObject()
                                .put("role", "user")
                                .put("parts", JSONArray().put(JSONObject().put("text", prompt)))
                        )
                    )
                    .put(
                        "generationConfig",
                        JSONObject().put("responseModalities", JSONArray().put("IMAGE"))
                    )
                Request.Builder()
                    .url("$base/v1beta/models/$modelName:generateContent")
                    .header("x-goog-api-key", cleanKey)
                    .post(contentBody.toString().toRequestBody(JSON_MEDIA))
                    .build()
            }

            try {
                httpClient.newCall(req).execute().use { res ->
                    val raw = res.body?.string().orEmpty()
                    if (!res.isSuccessful) {
                        val mapped = mapDirectGeminiImageError(res.code, raw, modelName)
                        if (res.code == 400 || res.code == 401 || res.code == 403) {
                            throw mapped
                        }
                        lastError = mapped
                        return@use
                    }
                    val root = JSONObject(raw)
                    if (isImagen) {
                        val b64 = root.optJSONArray("predictions")
                            ?.optJSONObject(0)
                            ?.optString("bytesBase64Encoded", "")
                            .orEmpty()
                        if (b64.isNotBlank()) {
                            val bytes = Base64.decode(b64, Base64.DEFAULT)
                            val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                            if (bmp != null) return@withContext bmp
                        }
                    } else {
                        val parts = root.optJSONArray("candidates")
                            ?.optJSONObject(0)
                            ?.optJSONObject("content")
                            ?.optJSONArray("parts")
                        if (parts != null) {
                            for (i in 0 until parts.length()) {
                                val part = parts.optJSONObject(i) ?: continue
                                val inlineObj = part.optJSONObject("inlineData") ?: part.optJSONObject("inline_data")
                                val b64 = inlineObj?.optString("data", "").orEmpty()
                                if (b64.isNotBlank()) {
                                    val bytes = Base64.decode(b64, Base64.DEFAULT)
                                    val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                                    if (bmp != null) return@withContext bmp
                                }
                            }
                        }
                    }
                    lastError = IllegalStateException("مدل تصویرسازی ($modelName) خروجی تصویری برنگرداند.")
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: IllegalStateException) {
                throw e
            } catch (e: Exception) {
                lastError = IllegalStateException(
                    "خطای شبکه در تصویرسازی Gemini: ${SecretMasker.safeMessage(e, "خطای اتصال")}",
                    e
                )
            }
        }
        throw lastError ?: IllegalStateException("تصویرسازی با کلید Gemini ناموفق بود.")
    }

    private fun mapDirectGeminiImageError(code: Int, rawBody: String, modelName: String): IllegalStateException {
        val lower = rawBody.lowercase()
        val apiMsg = SecretMasker.sanitizeText(
            runCatching { JSONObject(rawBody).optJSONObject("error")?.optString("message").orEmpty() }.getOrDefault("")
        ).take(160)
        return when {
            code == 401 || (code == 400 && ("api key" in lower || "api_key" in lower)) ->
                IllegalStateException("کلید اختصاصی Gemini API نامعتبر است یا دسترسی ندارد.")
            code == 403 || "permission_denied" in lower || "billing" in lower || "location" in lower || "region" in lower ->
                IllegalStateException("این کلید Gemini به تصویرسازی یا مدل $modelName دسترسی ندارد (403). محدودیت منطقه یا صورتحساب کلید API را بررسی کنید.")
            code == 404 || "not_found" in lower ->
                IllegalStateException("مدل تصویر انتخابی ($modelName) برای این کلید در دسترس نیست (404). از تنظیمات ← تصویرسازی لیست مدل‌ها را به‌روزرسانی کنید.")
            code == 429 || "resource_exhausted" in lower || "quota" in lower ->
                IllegalStateException("سهمیه تصویرسازی کلید Gemini شما به پایان رسیده است (429). لطفاً بعداً تلاش کنید یا مدل دیگری انتخاب نمایید.")
            else -> {
                val suffix = if (apiMsg.isNotBlank()) ": $apiMsg" else ""
                IllegalStateException("خطای تصویرسازی Gemini (کد $code)$suffix")
            }
        }
    }

    companion object {
        private const val VOICE_TRANSCRIPTION_PROMPT =
            "فایل صوتی مشتری فروشگاه کیف و کفش چرم طبیعی را با دقت کامل به متن فارسی روان پیاده‌سازی (تایپ) کن. فقط متن دقیق گفته‌شده توسط مشتری را بنویس، بدون توضیح یا متن اضافه."

        fun normalizeAudioOutput(rawBytes: ByteArray, mimeType: String): Pair<ByteArray, String> {
            val lower = mimeType.lowercase()
            return when {
                "mpeg" in lower || "mp3" in lower -> rawBytes to "mp3"
                "ogg" in lower || "opus" in lower -> rawBytes to "ogg"
                "wav" in lower && OggOpusAudioTranscoder.hasWavMagic(rawBytes) -> rawBytes to "wav"
                "l16" in lower || "pcm" in lower || (rawBytes.size >= 4 && !OggOpusAudioTranscoder.hasKnownAudioMagic(rawBytes)) -> {
                    val spec = OggOpusAudioTranscoder.parsePcmSpec(mimeType)
                    OggOpusAudioTranscoder.wrapPcm16ToWav(
                        pcmBytes = rawBytes,
                        sampleRate = spec.sampleRate,
                        channels = spec.channels,
                        bitsPerSample = spec.bitsPerSample
                    ) to "wav"
                }
                else -> rawBytes to "mp3"
            }
        }

        /** Wraps raw little-endian 16-bit PCM bytes in a standard 44-byte RIFF/WAVE header. */
        fun wrapPcm16ToWav(
            pcmBytes: ByteArray,
            sampleRate: Int = 24_000,
            channels: Int = 1,
            bitsPerSample: Int = 16
        ): ByteArray = OggOpusAudioTranscoder.wrapPcm16ToWav(
            pcmBytes = pcmBytes,
            sampleRate = sampleRate,
            channels = channels,
            bitsPerSample = bitsPerSample
        )
    }
}
