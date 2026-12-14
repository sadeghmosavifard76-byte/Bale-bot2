package com.example.ai

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import com.example.data.model.AiProvider
import com.example.data.model.BotSettings
import com.example.data.network.WebsiteCatalogSyncService
import com.example.util.SecretMasker
import com.google.firebase.ai.type.Content
import com.google.firebase.ai.type.TextPart
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.URI
import java.util.concurrent.TimeUnit

data class AiRequestConfig(
    val provider: AiProvider = AiProvider.GAPGPT,
    val primaryModelName: String = AiModelCatalog.DEFAULT_PRIMARY,
    val imageModel: String = "",
    val thinkingLevel: AiThinkingLevel = AiThinkingLevel.DEFAULT,
    val customGeminiApiKey: String = "",
    val geminiApiBaseUrl: String = BotSettings.DEFAULT_GEMINI_BASE_URL,
    val allowForeignAiFailover: Boolean = false,
    val gapGptApiKey: String = "",
    val gapGptBaseUrl: String = BotSettings.DEFAULT_GAPGPT_BASE_URL,
    val gapGptModel: String = BotSettings.DEFAULT_GAPGPT_MODEL,
    val ttsConfig: TtsConfig = TtsConfig()
) {
    companion object {
        fun fromSettings(settings: BotSettings): AiRequestConfig {
            val prov = settings.aiProviderEnum()
            return AiRequestConfig(
                provider = prov,
                primaryModelName = settings.aiPrimaryModel,
                imageModel = settings.aiImageModel.trim(),
                thinkingLevel = settings.aiThinkingLevelEnum(),
                customGeminiApiKey = settings.geminiApiKey,
                geminiApiBaseUrl = settings.geminiApiBaseUrl.trim().trimEnd('/')
                    .ifBlank { BotSettings.DEFAULT_GEMINI_BASE_URL },
                allowForeignAiFailover = settings.allowForeignAiFailover,
                gapGptApiKey = settings.gapGptApiKey,
                gapGptBaseUrl = settings.gapGptBaseUrl.ifBlank {
                    prov.defaultBaseUrl.ifBlank { BotSettings.DEFAULT_GAPGPT_BASE_URL }
                },
                gapGptModel = settings.gapGptModel.ifBlank {
                    prov.defaultModel.ifBlank { BotSettings.DEFAULT_GAPGPT_MODEL }
                },
                ttsConfig = TtsConfig.fromSettings(settings)
            )
        }
    }
}

data class GapGptModelOption(
    val modelId: String,
    val titleFa: String
)

data class AiGatewayPreset(
    val titleFa: String,
    val baseUrl: String,
    val defaultModel: String
)

object GapGptModelCatalog {
    val GAPGPT_BASE_URL_PRESETS: List<AiGatewayPreset> = listOf(
        AiGatewayPreset("GapGPT (.app) پیش‌فرض", "https://api.gapgpt.app/v1", "gpt-4o"),
        AiGatewayPreset("GapGPT (.ir)", "https://api.gapgpt.ir/v1", "gpt-4o")
    )

    val IRANIAN_GATEWAY_PRESETS: List<AiGatewayPreset> = listOf(
        AiGatewayPreset("آوال‌ای‌آی (AvalAI)", "https://api.avalai.ir/v1", "gpt-4o-mini"),
        AiGatewayPreset("گپ جی پی تی (.app)", "https://api.gapgpt.app/v1", "gpt-4o"),
        AiGatewayPreset("گپ جی پی تی (.ir)", "https://api.gapgpt.ir/v1", "gpt-4o"),
        AiGatewayPreset("لیارا (Liara AI)", "https://ai.liara.ir/api/v1", "openai/gpt-4o-mini"),
        AiGatewayPreset("متیس (MetisAI)", "https://api.metisai.ir/openai/v1", "gpt-4o-mini")
    )

    val PRESET_MODELS: List<GapGptModelOption> = listOf(
        GapGptModelOption("gpt-4o", "GPT-4o (پیش‌فرض دقیق و چندرسانه‌ای)"),
        GapGptModelOption("gpt-4o-mini", "GPT-4o Mini (سریع و اقتصادی)"),
        GapGptModelOption("gemini-2.5-flash", "Gemini 2.5 Flash (سریع)"),
        GapGptModelOption("claude-3-5-sonnet-20241022", "Claude 3.5 Sonnet (نگارش فارسی قوی)"),
        GapGptModelOption("deepseek-chat", "DeepSeek Chat (اقتصادی)")
    )

    val OPENAI_MODELS: List<GapGptModelOption> = listOf(
        GapGptModelOption("gpt-4o", "GPT-4o (استاندارد)"),
        GapGptModelOption("gpt-4o-mini", "GPT-4o Mini (سریع و به‌صرفه)"),
        GapGptModelOption("gpt-4.1", "GPT-4.1"),
        GapGptModelOption("gpt-4.1-mini", "GPT-4.1 Mini"),
        GapGptModelOption("o4-mini", "o4-mini (تحلیل عمیق)")
    )

    val CLAUDE_MODELS: List<GapGptModelOption> = listOf(
        GapGptModelOption("claude-sonnet-4-20250514", "Claude Sonnet 4 (پیش‌فرض)"),
        GapGptModelOption("claude-3-7-sonnet-20250219", "Claude 3.7 Sonnet"),
        GapGptModelOption("claude-3-5-sonnet-20241022", "Claude 3.5 Sonnet"),
        GapGptModelOption("claude-3-5-haiku-20241022", "Claude 3.5 Haiku (سریع)")
    )

    fun modelsFor(provider: AiProvider): List<GapGptModelOption> = when (provider) {
        AiProvider.OPENAI_CHATGPT -> OPENAI_MODELS
        AiProvider.ANTHROPIC_CLAUDE -> CLAUDE_MODELS
        else -> PRESET_MODELS
    }
}

/**
 * Multi-provider HTTP client supporting:
 * - OpenAI-compatible APIs (GapGPT `https://api.gapgpt.app/v1`, OpenAI ChatGPT, AvalAI, Liara, MetisAI, custom HTTPS gateways)
 *   via `/chat/completions` with `Authorization: Bearer <key>` and reading `choices[0].message.content` (or SSE `delta.content`).
 * - Native Anthropic Claude API (`https://api.anthropic.com/v1/messages`) via `x-api-key` + `anthropic-version: 2023-06-01`,
 *   reading `content[0].text` (or SSE `content_block_delta`), while transparently supporting OpenAI-compatible Claude proxies.
 */
class GapGptClient(
    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(45, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .followRedirects(false)
        .followSslRedirects(false)
        .build(),
    private val enforcePublicHttpsHost: Boolean = true
) {
    companion object {
        private val JSON_MEDIA = "application/json; charset=utf-8".toMediaType()
        private const val ANTHROPIC_API_VERSION = "2023-06-01"
        private const val STRUCTURED_JSON_REMINDER =
            "\n\nخروجی باید دقیقاً یک آبجکت JSON معتبر (بدون متن اضافه بیرون JSON) باشد."

        fun usesNativeAnthropicProtocol(provider: AiProvider, baseUrl: String): Boolean {
            val host = runCatching { URI(baseUrl.trim()).host?.lowercase().orEmpty() }.getOrDefault("")
            if (host == "api.anthropic.com" || host.endsWith(".anthropic.com")) return true
            return provider == AiProvider.ANTHROPIC_CLAUDE && host.isBlank()
        }

        fun normalizeAndValidateBaseUrl(rawUrl: String, enforcePublicHttps: Boolean = true): String? {
            val cleaned = rawUrl.trim().trimEnd('/')
            if (cleaned.isBlank()) return null
            if (!enforcePublicHttps) {
                return cleaned.takeIf {
                    it.startsWith("http://", ignoreCase = true) || it.startsWith("https://", ignoreCase = true)
                }
            }
            return WebsiteCatalogSyncService.validateExternalHttpsUrl(cleaned, resolveDns = false)
        }

        fun stripMarkdownJsonFence(raw: String): String {
            val trimmed = raw.trim()
            if (!trimmed.startsWith("```")) return trimmed
            val firstNewline = trimmed.indexOf('\n')
            val lastFence = trimmed.lastIndexOf("```")
            if (firstNewline in 0 until lastFence) {
                return trimmed.substring(firstNewline + 1, lastFence).trim()
            }
            return trimmed
        }
    }

    suspend fun testConnection(
        baseUrl: String,
        apiKey: String,
        selectedModel: String,
        provider: AiProvider = AiProvider.GAPGPT
    ): Result<String> = withContext(Dispatchers.IO) {
        val cleanKey = apiKey.trim().replace(Regex("\\s+"), "")
        val label = provider.faLabel
        if (cleanKey.isBlank()) {
            return@withContext Result.failure(
                IllegalStateException("کلید API برای $label خالی است. ابتدا کلید معتبر را وارد کنید.")
            )
        }
        val effectiveUrl = baseUrl.trim().ifBlank { provider.defaultBaseUrl.ifBlank { BotSettings.DEFAULT_GAPGPT_BASE_URL } }
        val validBase = normalizeAndValidateBaseUrl(effectiveUrl, enforcePublicHttpsHost)
            ?: return@withContext Result.failure(
                IllegalStateException("آدرس پایه API معتبر نیست. باید با https:// و دامنه عمومی معتبر شروع شود.")
            )
        val modelLabel = selectedModel.trim().ifBlank { provider.defaultModel.ifBlank { BotSettings.DEFAULT_GAPGPT_MODEL } }

        val nativeAnthropic = usesNativeAnthropicProtocol(provider, validBase)
        val modelsRequest = Request.Builder()
            .url("$validBase/models")
            .apply {
                if (nativeAnthropic) {
                    header("x-api-key", cleanKey)
                    header("anthropic-version", ANTHROPIC_API_VERSION)
                } else {
                    header("Authorization", "Bearer $cleanKey")
                }
            }
            .header("Accept", "application/json")
            .get()
            .build()

        runCatching {
            httpClient.newCall(modelsRequest).execute().use { response ->
                val raw = response.body?.string().orEmpty()
                if (response.isSuccessful) {
                    val count = runCatching {
                        JSONObject(raw).optJSONArray("data")?.length() ?: 0
                    }.getOrDefault(0)
                    if (count > 0) {
                        "اتصال به $label برقرار شد ($count مدل در دسترس • مدل فعال: $modelLabel)."
                    } else {
                        "اتصال به $label برقرار شد (مدل فعال: $modelLabel)."
                    }
                } else if (response.code == 404 || response.code == 405) {
                    // Some domestic OpenAI-compatible gateways do not expose GET /models -> verify with minimal chat ping
                    val pingConfig = AiRequestConfig(
                        provider = provider,
                        gapGptApiKey = cleanKey,
                        gapGptBaseUrl = validBase,
                        gapGptModel = modelLabel
                    )
                    val pingReply = chatCompletion(
                        config = pingConfig,
                        systemPrompt = "Reply with OK.",
                        history = emptyList(),
                        userPrompt = "OK",
                        expectJson = false
                    )
                    if (pingReply.isNotBlank()) {
                        "اتصال به $label برقرار شد (تایید مستقیم پاسخ مدل $modelLabel)."
                    } else {
                        throw mapHttpError(response.code, raw, label, validBase)
                    }
                } else {
                    throw mapHttpError(response.code, raw, label, validBase)
                }
            }
        }.recoverCatching { e ->
            if (e is CancellationException) throw e
            if (e is IllegalStateException) throw e
            throw IllegalStateException(
                "خطا در اتصال به $label: ${SecretMasker.safeMessage(e, "خطای شبکه")}",
                e
            )
        }
    }

    suspend fun chatCompletion(
        config: AiRequestConfig,
        systemPrompt: String,
        history: List<Content>,
        userPrompt: String,
        attachedBitmap: Bitmap? = null,
        expectJson: Boolean = false,
        onPartialText: ((String) -> Unit)? = null
    ): String = withContext(Dispatchers.IO) {
        val label = config.provider.faLabel
        val cleanKey = config.gapGptApiKey.trim().replace(Regex("\\s+"), "")
        if (cleanKey.isBlank()) {
            throw IllegalStateException("کلید API برای $label تنظیم نشده است. در تنظیمات ربات کلید خود را وارد کنید.")
        }
        val effectiveBase = config.gapGptBaseUrl.trim().ifBlank {
            config.provider.defaultBaseUrl.ifBlank { BotSettings.DEFAULT_GAPGPT_BASE_URL }
        }
        val validBase = normalizeAndValidateBaseUrl(effectiveBase, enforcePublicHttpsHost)
            ?: throw IllegalStateException("آدرس پایه API برای $label نامعتبر است. باید با https:// شروع شود.")

        val modelId = config.gapGptModel.trim().ifBlank {
            config.provider.defaultModel.ifBlank { BotSettings.DEFAULT_GAPGPT_MODEL }
        }
        val finalSystem = if (expectJson) systemPrompt + STRUCTURED_JSON_REMINDER else systemPrompt

        if (usesNativeAnthropicProtocol(config.provider, validBase)) {
            return@withContext executeAnthropicMessages(
                validBase = validBase,
                apiKey = cleanKey,
                modelId = modelId,
                systemPrompt = finalSystem,
                history = history,
                userPrompt = userPrompt,
                attachedBitmap = attachedBitmap,
                expectJson = expectJson,
                providerLabel = label,
                onPartialText = onPartialText
            )
        }

        executeOpenAiChatCompletions(
            validBase = validBase,
            apiKey = cleanKey,
            modelId = modelId,
            systemPrompt = finalSystem,
            history = history,
            userPrompt = userPrompt,
            attachedBitmap = attachedBitmap,
            expectJson = expectJson,
            thinkingLevel = config.thinkingLevel,
            providerLabel = label,
            onPartialText = onPartialText
        )
    }

    private fun isOpenAiReasoningModel(modelId: String): Boolean {
        val m = modelId.trim().lowercase()
        return m.startsWith("o1") || m.startsWith("o3") || m.startsWith("o4") ||
            m.contains("/o1") || m.contains("/o3") || m.contains("/o4") ||
            m.startsWith("gpt-5") || m.contains("/gpt-5")
    }

    private suspend fun executeOpenAiChatCompletions(
        validBase: String,
        apiKey: String,
        modelId: String,
        systemPrompt: String,
        history: List<Content>,
        userPrompt: String,
        attachedBitmap: Bitmap?,
        expectJson: Boolean,
        thinkingLevel: AiThinkingLevel,
        providerLabel: String,
        onPartialText: ((String) -> Unit)?
    ): String {
        val messagesArray = JSONArray()
        messagesArray.put(
            JSONObject()
                .put("role", "system")
                .put("content", systemPrompt)
        )

        history.forEach { msg ->
            val role = if (msg.role == "model") "assistant" else "user"
            val text = msg.parts
                .filterIsInstance<TextPart>()
                .joinToString("\n") { it.text }
                .trim()
            if (text.isNotEmpty()) {
                messagesArray.put(
                    JSONObject()
                        .put("role", role)
                        .put("content", text)
                )
            }
        }

        if (attachedBitmap != null) {
            val baos = ByteArrayOutputStream()
            attachedBitmap.compress(Bitmap.CompressFormat.JPEG, 82, baos)
            val base64Image = Base64.encodeToString(baos.toByteArray(), Base64.NO_WRAP)
            val contentParts = JSONArray()
                .put(JSONObject().put("type", "text").put("text", userPrompt))
                .put(
                    JSONObject()
                        .put("type", "image_url")
                        .put("image_url", JSONObject().put("url", "data:image/jpeg;base64,$base64Image"))
                )
            messagesArray.put(
                JSONObject()
                    .put("role", "user")
                    .put("content", contentParts)
            )
        } else {
            messagesArray.put(
                JSONObject()
                    .put("role", "user")
                    .put("content", userPrompt)
            )
        }

        val shouldStream = onPartialText != null && !expectJson
        var includeResponseFormat = expectJson
        var includeReasoningEffort = isOpenAiReasoningModel(modelId)
        val omitTemperature = isOpenAiReasoningModel(modelId)
        var attempt = 0
        val maxAttempts = 2

        while (attempt < maxAttempts) {
            currentCoroutineContext().ensureActive()
            val payload = JSONObject()
                .put("model", modelId)
                .put("messages", messagesArray)
                .put("stream", shouldStream)

            if (!omitTemperature) {
                payload.put("temperature", if (expectJson) thinkingLevel.salesTemperature.toDouble() else 0.6)
            }
            if (includeReasoningEffort) {
                payload.put("reasoning_effort", thinkingLevel.openAiReasoningEffort)
            }
            if (includeResponseFormat) {
                payload.put("response_format", JSONObject().put("type", "json_object"))
            }

            val request = Request.Builder()
                .url("$validBase/chat/completions")
                .header("Authorization", "Bearer $apiKey")
                .header("Accept", if (shouldStream) "text/event-stream" else "application/json")
                .post(payload.toString().toRequestBody(JSON_MEDIA))
                .build()

            try {
                httpClient.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) {
                        val errBody = response.body?.string().orEmpty()
                        // Some gateways/models reject response_format or reasoning_effort with HTTP 400 -> retry once without them
                        if (response.code == 400 && (includeResponseFormat || includeReasoningEffort) && attempt + 1 < maxAttempts) {
                            includeResponseFormat = false
                            includeReasoningEffort = false
                            attempt++
                            return@use
                        }
                        if ((response.code == 429 || response.code in 500..599) && attempt + 1 < maxAttempts) {
                            attempt++
                            kotlinx.coroutines.delay(900L)
                            return@use
                        }
                        throw mapHttpError(response.code, errBody, providerLabel, validBase)
                    }

                    val body = response.body
                        ?: throw IllegalStateException("پاسخ سرور $providerLabel خالی بود.")
                    val contentType = response.header("Content-Type").orEmpty().lowercase()

                    if (shouldStream && ("text/event-stream" in contentType || "event-stream" in contentType)) {
                        val accumulated = StringBuilder()
                        body.charStream().buffered().use { reader ->
                            while (true) {
                                currentCoroutineContext().ensureActive()
                                val line = reader.readLine() ?: break
                                val trimmed = line.trim()
                                if (!trimmed.startsWith("data:")) continue
                                val dataPayload = trimmed.removePrefix("data:").trim()
                                if (dataPayload == "[DONE]") break
                                if (dataPayload.isEmpty()) continue
                                val deltaText = extractStreamDelta(dataPayload)
                                if (deltaText.isNotEmpty()) {
                                    accumulated.append(deltaText)
                                    onPartialText?.invoke(accumulated.toString())
                                }
                            }
                        }
                        val finalText = accumulated.toString().trim()
                        if (finalText.isEmpty()) {
                            throw IllegalStateException("مدل $providerLabel پاسخ خالی برگرداند.")
                        }
                        return finalText
                    }

                    val rawBody = body.string()
                    val text = extractChatCompletionText(rawBody)
                        ?: throw IllegalStateException("پاسخ دریافتی از $providerLabel خالی یا نامعتبر بود.")
                    val result = if (expectJson) stripMarkdownJsonFence(text) else text
                    if (onPartialText != null && result.isNotEmpty()) {
                        onPartialText(result)
                    }
                    return result
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: IllegalStateException) {
                throw e
            } catch (e: Exception) {
                if (attempt + 1 < maxAttempts) {
                    attempt++
                    kotlinx.coroutines.delay(900L)
                    continue
                }
                throw IllegalStateException(
                    "خطا در ارتباط با $providerLabel: ${SecretMasker.safeMessage(e, "خطای شبکه")}",
                    e
                )
            }
        }
        throw IllegalStateException("خطا در ارتباط با $providerLabel. لطفاً دوباره تلاش کنید.")
    }

    private suspend fun executeAnthropicMessages(
        validBase: String,
        apiKey: String,
        modelId: String,
        systemPrompt: String,
        history: List<Content>,
        userPrompt: String,
        attachedBitmap: Bitmap?,
        expectJson: Boolean,
        providerLabel: String,
        onPartialText: ((String) -> Unit)?
    ): String {
        val messagesArray = JSONArray()
        history.forEach { msg ->
            val role = if (msg.role == "model") "assistant" else "user"
            val text = msg.parts
                .filterIsInstance<TextPart>()
                .joinToString("\n") { it.text }
                .trim()
            if (text.isNotEmpty()) {
                messagesArray.put(
                    JSONObject()
                        .put("role", role)
                        .put("content", text)
                )
            }
        }

        if (attachedBitmap != null) {
            val baos = ByteArrayOutputStream()
            attachedBitmap.compress(Bitmap.CompressFormat.JPEG, 82, baos)
            val base64Image = Base64.encodeToString(baos.toByteArray(), Base64.NO_WRAP)
            val parts = JSONArray()
                .put(
                    JSONObject()
                        .put("type", "image")
                        .put(
                            "source",
                            JSONObject()
                                .put("type", "base64")
                                .put("media_type", "image/jpeg")
                                .put("data", base64Image)
                        )
                )
                .put(JSONObject().put("type", "text").put("text", userPrompt))
            messagesArray.put(
                JSONObject()
                    .put("role", "user")
                    .put("content", parts)
            )
        } else {
            messagesArray.put(
                JSONObject()
                    .put("role", "user")
                    .put("content", userPrompt)
            )
        }

        val shouldStream = onPartialText != null && !expectJson
        val payload = JSONObject()
            .put("model", modelId)
            .put("max_tokens", 1400)
            .put("system", systemPrompt)
            .put("messages", messagesArray)
            .put("temperature", if (expectJson) 0.25 else 0.6)
            .put("stream", shouldStream)

        val request = Request.Builder()
            .url("$validBase/messages")
            .header("x-api-key", apiKey)
            .header("anthropic-version", ANTHROPIC_API_VERSION)
            .header("Accept", if (shouldStream) "text/event-stream" else "application/json")
            .post(payload.toString().toRequestBody(JSON_MEDIA))
            .build()

        return try {
            httpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    val errBody = response.body?.string().orEmpty()
                    throw mapHttpError(response.code, errBody, providerLabel, validBase)
                }

                val body = response.body
                    ?: throw IllegalStateException("پاسخ سرور $providerLabel خالی بود.")
                val contentType = response.header("Content-Type").orEmpty().lowercase()

                if (shouldStream && ("text/event-stream" in contentType || "event-stream" in contentType)) {
                    val accumulated = StringBuilder()
                    body.charStream().buffered().use { reader ->
                        while (true) {
                            currentCoroutineContext().ensureActive()
                            val line = reader.readLine() ?: break
                            val trimmed = line.trim()
                            if (!trimmed.startsWith("data:")) continue
                            val dataPayload = trimmed.removePrefix("data:").trim()
                            if (dataPayload.isEmpty()) continue
                            val delta = extractAnthropicStreamDelta(dataPayload)
                            if (delta.isNotEmpty()) {
                                accumulated.append(delta)
                                onPartialText?.invoke(accumulated.toString())
                            }
                        }
                    }
                    val finalText = accumulated.toString().trim()
                    if (finalText.isEmpty()) {
                        throw IllegalStateException("مدل $providerLabel پاسخ خالی برگرداند.")
                    }
                    return finalText
                }

                val rawBody = body.string()
                val text = extractAnthropicText(rawBody)
                    ?: throw IllegalStateException("پاسخ دریافتی از $providerLabel خالی یا نامعتبر بود.")
                val result = if (expectJson) stripMarkdownJsonFence(text) else text
                if (onPartialText != null && result.isNotEmpty()) {
                    onPartialText(result)
                }
                result
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: IllegalStateException) {
            throw e
        } catch (e: Exception) {
            throw IllegalStateException(
                "خطا در ارتباط با $providerLabel: ${SecretMasker.safeMessage(e, "خطای شبکه")}",
                e
            )
        }
    }

    private fun extractStreamDelta(jsonLine: String): String {
        val obj = runCatching { JSONObject(jsonLine) }.getOrNull() ?: return ""
        val choices = obj.optJSONArray("choices") ?: return ""
        if (choices.length() == 0) return ""
        val delta = choices.optJSONObject(0)?.optJSONObject("delta") ?: return ""
        return delta.optString("content", "")
    }

    private fun extractChatCompletionText(rawJson: String): String? {
        val root = runCatching { JSONObject(rawJson) }.getOrNull() ?: return null
        val choices = root.optJSONArray("choices") ?: return null
        if (choices.length() == 0) return null
        val message = choices.optJSONObject(0)?.optJSONObject("message") ?: return null
        val content = message.opt("content")
        val text = when (content) {
            is String -> content
            is JSONArray -> buildString {
                for (i in 0 until content.length()) {
                    val part = content.optJSONObject(i)
                    val partText = part?.optString("text", "").orEmpty()
                    if (partText.isNotEmpty()) append(partText)
                }
            }
            else -> ""
        }.trim()
        return text.ifBlank { null }
    }

    private fun extractAnthropicStreamDelta(jsonLine: String): String {
        val obj = runCatching { JSONObject(jsonLine) }.getOrNull() ?: return ""
        if (obj.optString("type") != "content_block_delta") return ""
        return obj.optJSONObject("delta")?.optString("text", "").orEmpty()
    }

    private fun extractAnthropicText(rawJson: String): String? {
        val root = runCatching { JSONObject(rawJson) }.getOrNull() ?: return null
        val content = root.optJSONArray("content") ?: return null
        val text = buildString {
            for (i in 0 until content.length()) {
                val block = content.optJSONObject(i)
                if (block?.optString("type") == "text") {
                    append(block.optString("text", ""))
                }
            }
        }.trim()
        return text.ifBlank { null }
    }

    /**
     * Synthesizes natural Persian speech via OpenAI-compatible `POST {baseUrl}/audio/speech`
     * strictly honoring the unified [TtsConfig] (model, voiceName, styleInstruction, speed, allowFallback).
     * - Requests native OGG/Opus (`response_format: "opus"`) for single-chunk output, or stitches PCM16 chunks
     *   for multi-sentence scripts (zero mid-sentence truncation).
     * - Never automatically switches models unless `allowFallback == true`.
     */
    suspend fun generateSpeech(
        config: AiRequestConfig,
        text: String,
        ttsOverride: TtsConfig? = null
    ): Result<TtsSynthesisResult> = withContext(Dispatchers.IO) {
        val label = config.provider.faLabel
        val cleanKey = config.gapGptApiKey.trim().replace(Regex("\\s+"), "")
        if (cleanKey.isBlank()) {
            return@withContext Result.failure(
                IllegalStateException("کلید API برای $label تنظیم نشده است.")
            )
        }
        val effectiveBase = config.gapGptBaseUrl.trim().ifBlank {
            config.provider.defaultBaseUrl.ifBlank { BotSettings.DEFAULT_GAPGPT_BASE_URL }
        }
        val validBase = normalizeAndValidateBaseUrl(effectiveBase, enforcePublicHttpsHost)
            ?: return@withContext Result.failure(
                IllegalStateException("آدرس پایه API برای $label نامعتبر است.")
            )

        if (usesNativeAnthropicProtocol(config.provider, validBase)) {
            return@withContext Result.failure(
                IllegalStateException("سرویس مستقیم Claude از تبدیل متن به صوت پشتیبانی نمی‌کند؛ برای ویس هوشمند از GapGPT، ChatGPT یا درگاه ایرانی OpenAI استفاده کنید.")
            )
        }

        val effectiveTts = (ttsOverride ?: config.ttsConfig).copy(provider = TtsProvider.OPENAI_COMPATIBLE)
        val selectedModel = effectiveTts.effectiveModel()
        val selectedVoice = effectiveTts.effectiveVoiceName()
        val styleInstruction = effectiveTts.effectiveStyleInstruction()
        val speed = effectiveTts.effectiveSpeed()
        val allowFallback = effectiveTts.allowFallback

        val normalizedText = PersianTtsTextNormalizer.normalizeForTts(text)
        if (normalizedText.isBlank()) {
            return@withContext Result.failure(IllegalArgumentException("متن برای تبدیل به صوت خالی است."))
        }
        val chunks = PersianTtsTextNormalizer.splitAtSentenceBoundaries(normalizedText, maxChunkChars = 550)

        val candidateModels = if (allowFallback) {
            buildList {
                add(selectedModel)
                if (!selectedModel.equals("tts-1", ignoreCase = true)) add("tts-1")
                if (!selectedModel.equals("gpt-4o-mini-tts", ignoreCase = true)) add("gpt-4o-mini-tts")
            }.distinct()
        } else {
            listOf(selectedModel)
        }

        var lastError: IllegalStateException? = null

        for (ttsModel in candidateModels) {
            currentCoroutineContext().ensureActive()
            val modelResult = synthesizeOpenAiChunks(
                validBase = validBase,
                apiKey = cleanKey,
                providerLabel = label,
                ttsModel = ttsModel,
                voiceName = selectedVoice,
                styleInstruction = styleInstruction,
                speed = speed,
                chunks = chunks,
                normalizedText = normalizedText
            )
            if (modelResult.isSuccess) {
                return@withContext modelResult
            }
            val err = modelResult.exceptionOrNull()
            if (err is CancellationException) throw err
            lastError = (err as? IllegalStateException)
                ?: IllegalStateException(SecretMasker.safeMessage(err, "خطا در تبدیل متن به صوت در $label"), err)
            if (!allowFallback) {
                return@withContext Result.failure(lastError)
            }
        }

        Result.failure(
            lastError ?: IllegalStateException("سرویس تبدیل متن به صوت روی $label در دسترس نبود.")
        )
    }

    private suspend fun synthesizeOpenAiChunks(
        validBase: String,
        apiKey: String,
        providerLabel: String,
        ttsModel: String,
        voiceName: String,
        styleInstruction: String,
        speed: Float,
        chunks: List<String>,
        normalizedText: String
    ): Result<TtsSynthesisResult> {
        if (chunks.size == 1) {
            val singleRes = requestOpenAiSpeechBytes(
                validBase = validBase,
                apiKey = apiKey,
                providerLabel = providerLabel,
                ttsModel = ttsModel,
                voiceName = voiceName,
                styleInstruction = styleInstruction,
                speed = speed,
                chunkText = chunks.first(),
                preferredFormats = listOf("opus", "mp3")
            )
            return singleRes.map { (bytes, ext) ->
                TtsSynthesisResult(
                    audioBytes = bytes,
                    extension = ext,
                    provider = TtsProvider.OPENAI_COMPATIBLE,
                    model = ttsModel,
                    voiceName = voiceName,
                    normalizedText = normalizedText,
                    sampleRate = 24_000,
                    channels = 1,
                    chunkCount = 1,
                    isRawPcm16 = false
                )
            }
        }

        // Multiple sentence-boundary chunks -> fetch lossless PCM16/WAV and stitch seamlessly without cutting any sentence
        val pcmChunks = mutableListOf<ByteArray>()
        var sampleRate = 24_000
        for (chunk in chunks) {
            currentCoroutineContext().ensureActive()
            val chunkRes = requestOpenAiSpeechBytes(
                validBase = validBase,
                apiKey = apiKey,
                providerLabel = providerLabel,
                ttsModel = ttsModel,
                voiceName = voiceName,
                styleInstruction = styleInstruction,
                speed = speed,
                chunkText = chunk,
                preferredFormats = listOf("pcm", "wav")
            ).getOrElse { return Result.failure(it) }

            val (rawBytes, fmt) = chunkRes
            if (fmt == "wav" || com.example.data.local.OggOpusAudioTranscoder.hasWavMagic(rawBytes)) {
                val extracted = com.example.data.local.OggOpusAudioTranscoder.extractPcmFromWav(rawBytes)
                if (extracted != null) {
                    sampleRate = extracted.second.sampleRate
                    pcmChunks.add(
                        com.example.data.local.OggOpusAudioTranscoder.ensureMonoPcm16(
                            extracted.first,
                            extracted.second.channels
                        )
                    )
                } else {
                    return Result.failure(IllegalStateException("داده WAV دریافتی از $providerLabel قابل پردازش نبود."))
                }
            } else {
                pcmChunks.add(rawBytes)
            }
        }

        val mergedPcm = com.example.data.local.OggOpusAudioTranscoder.concatenatePcm16Mono(
            chunks = pcmChunks,
            sampleRate = sampleRate
        )
        return Result.success(
            TtsSynthesisResult(
                audioBytes = mergedPcm,
                extension = "pcm",
                provider = TtsProvider.OPENAI_COMPATIBLE,
                model = ttsModel,
                voiceName = voiceName,
                normalizedText = normalizedText,
                sampleRate = sampleRate,
                channels = 1,
                chunkCount = chunks.size,
                isRawPcm16 = true
            )
        )
    }

    private suspend fun requestOpenAiSpeechBytes(
        validBase: String,
        apiKey: String,
        providerLabel: String,
        ttsModel: String,
        voiceName: String,
        styleInstruction: String,
        speed: Float,
        chunkText: String,
        preferredFormats: List<String>
    ): Result<Pair<ByteArray, String>> {
        var lastError: IllegalStateException? = null
        for ((index, format) in preferredFormats.withIndex()) {
            currentCoroutineContext().ensureActive()
            val payload = JSONObject()
                .put("model", ttsModel)
                .put("voice", voiceName)
                .put("input", chunkText)
                .put("response_format", format)
                .put("speed", speed.toDouble())

            if (ttsModel.startsWith("gpt-4o-mini-tts", ignoreCase = true) && styleInstruction.isNotBlank()) {
                payload.put("instructions", styleInstruction)
            }

            val acceptHeader = when (format) {
                "opus" -> "audio/ogg, audio/opus, application/octet-stream"
                "wav" -> "audio/wav, application/octet-stream"
                "pcm" -> "audio/pcm, application/octet-stream"
                else -> "audio/mpeg, application/octet-stream"
            }

            val request = Request.Builder()
                .url("$validBase/audio/speech")
                .header("Authorization", "Bearer $apiKey")
                .header("Accept", acceptHeader)
                .post(payload.toString().toRequestBody(JSON_MEDIA))
                .build()

            try {
                httpClient.newCall(request).execute().use { response ->
                    val bytes = response.body?.bytes() ?: ByteArray(0)
                    if (response.isSuccessful) {
                        val contentType = response.header("Content-Type").orEmpty().lowercase()
                        if (bytes.size > 256 && "application/json" !in contentType) {
                            val detectedExt = when {
                                com.example.data.local.OggOpusAudioTranscoder.hasOggMagic(bytes) -> "ogg"
                                com.example.data.local.OggOpusAudioTranscoder.hasWavMagic(bytes) -> "wav"
                                com.example.data.local.OggOpusAudioTranscoder.hasMp3Magic(bytes) -> "mp3"
                                format == "pcm" -> "pcm"
                                format == "opus" -> "ogg"
                                else -> format
                            }
                            return Result.success(bytes to detectedExt)
                        }
                        val errSnippet = bytes.decodeToString().take(180)
                        val invalidErr = IllegalStateException(
                            "پاسخ صوتی سرور $providerLabel نامعتبر بود: ${SecretMasker.sanitizeText(errSnippet)}"
                        )
                        return Result.failure(invalidErr)
                    } else {
                        val errBody = bytes.decodeToString()
                        val mapped = mapHttpError(response.code, errBody, providerLabel, validBase)
                        val lowerErr = errBody.lowercase()
                        val isFormatUnsupported = response.code == 400 &&
                            index < preferredFormats.lastIndex &&
                            ("format" in lowerErr || "opus" in lowerErr || "pcm" in lowerErr || "response_format" in lowerErr)
                        if (isFormatUnsupported) {
                            lastError = mapped
                        } else {
                            return Result.failure(mapped)
                        }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                return Result.failure(
                    IllegalStateException(
                        "خطا در تبدیل متن به صوت در $providerLabel: ${SecretMasker.safeMessage(e, "خطای شبکه")}",
                        e
                    )
                )
            }
        }
        return Result.failure(
            lastError ?: IllegalStateException("سرویس تبدیل متن به صوت روی $providerLabel در دسترس نبود.")
        )
    }

    /** Legacy convenience wrapper kept for backward compatibility with existing callers/tests. */
    suspend fun generateSpeechMp3(
        config: AiRequestConfig,
        text: String,
        voice: String? = null
    ): Result<ByteArray> {
        val override = if (!voice.isNullOrBlank()) {
            config.ttsConfig.copy(provider = TtsProvider.OPENAI_COMPATIBLE, voiceName = voice)
        } else {
            null
        }
        return generateSpeech(config = config, text = text, ttsOverride = override).map { it.audioBytes }
    }

    /**
     * Transcribes an incoming customer voice note to Persian text via OpenAI-compatible
     * `POST {baseUrl}/audio/transcriptions` (supports GapGPT, OpenAI, AvalAI, Liara, MetisAI, etc.).
     */
    suspend fun transcribeAudio(
        config: AiRequestConfig,
        audioBytes: ByteArray,
        mimeType: String = "audio/ogg"
    ): Result<String> = withContext(Dispatchers.IO) {
        if (audioBytes.isEmpty()) {
            return@withContext Result.failure(IllegalArgumentException("فایل صوتی ورودی خالی است."))
        }
        val label = config.provider.faLabel
        val cleanKey = config.gapGptApiKey.trim().replace(Regex("\\s+"), "")
        if (cleanKey.isBlank()) {
            return@withContext Result.failure(IllegalStateException("کلید API برای $label تنظیم نشده است."))
        }
        val effectiveBase = config.gapGptBaseUrl.trim().ifBlank {
            config.provider.defaultBaseUrl.ifBlank { BotSettings.DEFAULT_GAPGPT_BASE_URL }
        }
        val validBase = normalizeAndValidateBaseUrl(effectiveBase, enforcePublicHttpsHost)
            ?: return@withContext Result.failure(IllegalStateException("آدرس پایه API برای $label نامعتبر است."))

        if (usesNativeAnthropicProtocol(config.provider, validBase)) {
            return@withContext Result.failure(
                IllegalStateException("سرویس مستقیم Claude از تبدیل صوت به متن پشتیبانی نمی‌کند.")
            )
        }

        val ext = when {
            "wav" in mimeType.lowercase() -> "wav"
            "mpeg" in mimeType.lowercase() || "mp3" in mimeType.lowercase() -> "mp3"
            "mp4" in mimeType.lowercase() || "m4a" in mimeType.lowercase() || "aac" in mimeType.lowercase() -> "m4a"
            else -> "ogg"
        }
        val safeMediaType = runCatching { mimeType.toMediaType() }.getOrElse { "audio/ogg".toMediaType() }
        val candidateModels = listOf("gpt-4o-mini-transcribe", "whisper-1")
        var lastError: IllegalStateException? = null

        for (sttModel in candidateModels) {
            currentCoroutineContext().ensureActive()
            val body = MultipartBody.Builder()
                .setType(MultipartBody.FORM)
                .addFormDataPart("file", "customer_voice.$ext", audioBytes.toRequestBody(safeMediaType))
                .addFormDataPart("model", sttModel)
                .addFormDataPart("language", "fa")
                .addFormDataPart("response_format", "json")
                .addFormDataPart("prompt", "پیام صوتی فارسی مشتری فروشگاه کیف و کفش چرم طبیعی")
                .build()

            val request = Request.Builder()
                .url("$validBase/audio/transcriptions")
                .header("Authorization", "Bearer $cleanKey")
                .header("Accept", "application/json")
                .post(body)
                .build()

            try {
                httpClient.newCall(request).execute().use { response ->
                    val raw = response.body?.string().orEmpty()
                    if (response.isSuccessful) {
                        val parsedText = runCatching {
                            JSONObject(raw).optString("text", "").trim()
                        }.getOrElse { raw.trim() }
                        if (parsedText.isNotBlank()) {
                            return@withContext Result.success(parsedText)
                        }
                        lastError = IllegalStateException("متن پیاده‌سازی‌شده از ویس خالی بود.")
                    } else {
                        val mapped = mapHttpError(response.code, raw, label, validBase)
                        if (response.code == 400 || response.code == 404) {
                            lastError = mapped
                        } else {
                            return@withContext Result.failure(mapped)
                        }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                lastError = IllegalStateException(
                    "خطا در تبدیل ویس مشتری به متن در $label: ${SecretMasker.safeMessage(e, "خطای شبکه")}",
                    e
                )
            }
        }

        Result.failure(lastError ?: IllegalStateException("تبدیل پیام صوتی مشتری به متن در $label ناموفق بود."))
    }

    /**
     * Stage 9: Dynamically discovers image-capable models exposed by an OpenAI-compatible gateway
     * via `GET {baseUrl}/models` (zero hardcoded fallback model list).
     */
    suspend fun fetchAvailableImageModels(
        config: AiRequestConfig
    ): Result<List<String>> = withContext(Dispatchers.IO) {
        val label = config.provider.faLabel
        val cleanKey = config.gapGptApiKey.trim().replace(Regex("\\s+"), "")
        if (cleanKey.isBlank()) {
            return@withContext Result.failure(IllegalStateException("کلید API برای $label تنظیم نشده است."))
        }
        val effectiveBase = config.gapGptBaseUrl.trim().ifBlank {
            config.provider.defaultBaseUrl.ifBlank { BotSettings.DEFAULT_GAPGPT_BASE_URL }
        }
        val validBase = normalizeAndValidateBaseUrl(effectiveBase, enforcePublicHttpsHost)
            ?: return@withContext Result.failure(IllegalStateException("آدرس پایه API برای $label نامعتبر است."))
        if (usesNativeAnthropicProtocol(config.provider, validBase)) {
            return@withContext Result.failure(IllegalStateException("سرویس مستقیم Claude از تصویرسازی پشتیبانی نمی‌کند."))
        }
        try {
            val req = Request.Builder()
                .url("$validBase/models")
                .header("Authorization", "Bearer $cleanKey")
                .header("Accept", "application/json")
                .get()
                .build()
            httpClient.newCall(req).execute().use { res ->
                val raw = res.body?.string().orEmpty()
                if (!res.isSuccessful) {
                    return@withContext Result.failure(mapImageHttpError(res.code, raw, label, validBase))
                }
                val arr = runCatching { JSONObject(raw).optJSONArray("data") }.getOrNull() ?: JSONArray()
                val discovered = mutableListOf<String>()
                for (i in 0 until arr.length()) {
                    val id = arr.optJSONObject(i)?.optString("id", "").orEmpty().trim()
                    if (id.isNotBlank() && isLikelyImageModelId(id)) {
                        discovered.add(id)
                    }
                }
                Result.success(discovered.distinct())
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(
                IllegalStateException(
                    "خطا در دریافت لیست مدل‌های تصویر از $label: ${SecretMasker.safeMessage(e, "خطای شبکه")}",
                    e
                )
            )
        }
    }

    private fun isLikelyImageModelId(modelId: String): Boolean {
        val m = modelId.lowercase()
        return "image" in m || "imagen" in m || "dall-e" in m || "flux" in m || "ideogram" in m || "midjourney" in m || "stable-diffusion" in m || "banana" in m
    }

    /**
     * Stage 9: Generates a studio product image via OpenAI-compatible `POST {baseUrl}/images/generations`.
     * Uses the dedicated `config.imageModel` (separate from text model), or discovers available models
     * dynamically from `/models` (never relies on hardcoded legacy candidate arrays).
     */
    suspend fun generateImage(
        config: AiRequestConfig,
        prompt: String,
        cachedImageModels: List<String> = emptyList()
    ): Bitmap = withContext(Dispatchers.IO) {
        val label = config.provider.faLabel
        val cleanKey = config.gapGptApiKey.trim().replace(Regex("\\s+"), "")
        if (cleanKey.isBlank()) {
            throw IllegalStateException("کلید API برای $label تنظیم نشده است. ابتدا در تنظیمات کلید خود را وارد کنید.")
        }
        val effectiveBase = config.gapGptBaseUrl.trim().ifBlank {
            config.provider.defaultBaseUrl.ifBlank { BotSettings.DEFAULT_GAPGPT_BASE_URL }
        }
        val validBase = normalizeAndValidateBaseUrl(effectiveBase, enforcePublicHttpsHost)
            ?: throw IllegalStateException("آدرس پایه API برای $label نامعتبر است.")

        if (usesNativeAnthropicProtocol(config.provider, validBase)) {
            throw IllegalStateException("سرویس مستقیم Claude از تصویرسازی پشتیبانی نمی‌کند. برای ساخت تصویر AI، در تنظیمات GapGPT، ChatGPT، درگاه ایرانی یا Gemini را انتخاب کنید.")
        }

        val explicitModel = config.imageModel.trim()
        val candidateModels: List<String> = when {
            explicitModel.isNotBlank() -> listOf(explicitModel)
            cachedImageModels.isNotEmpty() -> cachedImageModels.distinct()
            else -> fetchAvailableImageModels(config).getOrElse { emptyList() }
        }
        if (candidateModels.isEmpty()) {
            throw IllegalStateException(
                "هیچ مدل تصویرسازی فعالی در حساب $label یافت نشد. از بخش «تنظیمات ← تصویرسازی» دکمه دریافت لیست مدل‌ها (models) را بزنید یا نام دقیق مدل تصویر مجاز خود را وارد کنید."
            )
        }

        var lastError: IllegalStateException? = null

        for (imageModel in candidateModels) {
            currentCoroutineContext().ensureActive()
            val payload = JSONObject()
                .put("model", imageModel)
                .put("prompt", prompt.take(1000))
                .put("n", 1)
                .put("size", "1024x1024")
            if (!imageModel.lowercase().startsWith("gpt-image")) {
                payload.put("response_format", "b64_json")
            }

            val request = Request.Builder()
                .url("$validBase/images/generations")
                .header("Authorization", "Bearer $cleanKey")
                .header("Accept", "application/json")
                .post(payload.toString().toRequestBody(JSON_MEDIA))
                .build()

            try {
                httpClient.newCall(request).execute().use { response ->
                    val raw = response.body?.string().orEmpty()
                    if (!response.isSuccessful) {
                        val mapped = mapImageHttpError(response.code, raw, label, validBase)
                        if ((response.code == 400 || response.code == 404) && explicitModel.isBlank()) {
                            lastError = mapped
                            return@use
                        }
                        throw mapped
                    }

                    val root = runCatching { JSONObject(raw) }.getOrNull()
                    val first = root?.optJSONArray("data")?.optJSONObject(0)
                    val b64 = first?.optString("b64_json", "").orEmpty()
                    val imageBytes: ByteArray? = when {
                        b64.isNotBlank() -> runCatching { Base64.decode(b64, Base64.DEFAULT) }.getOrNull()
                        else -> {
                            val imageUrl = first?.optString("url", "").orEmpty()
                            val validImageUrl = normalizeAndValidateBaseUrl(imageUrl, enforcePublicHttpsHost)
                            if (validImageUrl != null) {
                                val dlReq = Request.Builder().url(validImageUrl).get().build()
                                httpClient.newCall(dlReq).execute().use { dlRes ->
                                    if (dlRes.isSuccessful) dlRes.body?.bytes() else null
                                }
                            } else null
                        }
                    }

                    if (imageBytes != null && imageBytes.isNotEmpty()) {
                        val bmp = BitmapFactory.decodeByteArray(imageBytes, 0, imageBytes.size)
                        if (bmp != null) return@withContext bmp
                    }
                    lastError = IllegalStateException("خروجی تصویر از $label قابل خواندن نبود.")
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: IllegalStateException) {
                throw e
            } catch (e: Exception) {
                lastError = IllegalStateException(
                    "خطا در تصویرسازی با $label: ${SecretMasker.safeMessage(e, "خطای شبکه")}",
                    e
                )
            }
        }

        throw lastError ?: IllegalStateException("مدل تصویرسازی در $label در دسترس نبود.")
    }

    private fun mapImageHttpError(
        code: Int,
        rawBody: String,
        providerLabel: String,
        baseUrl: String
    ): IllegalStateException {
        val lower = rawBody.lowercase()
        val apiMsg = SecretMasker.sanitizeText(
            runCatching { JSONObject(rawBody).optJSONObject("error")?.optString("message").orEmpty() }.getOrDefault("")
        ).take(160)
        return when {
            code == 401 -> IllegalStateException("کلید API برای $providerLabel نامعتبر یا منقضی است (401).")
            code == 402 || "billing" in lower || "insufficient" in lower || "credit" in lower ->
                IllegalStateException("حساب $providerLabel اعتبار یا دسترسی تصویرسازی ندارد (کد $code). موجودی یا پلن حساب را بررسی کنید.")
            code == 403 || "region" in lower || "country" in lower || "permission" in lower ->
                IllegalStateException("دسترسی تصویرسازی برای این کلید یا منطقه در $providerLabel مجاز نیست (403).")
            code == 404 || "not found" in lower || "does not exist" in lower ->
                IllegalStateException("مدل تصویر انتخابی در $providerLabel وجود ندارد (404). از بخش تنظیمات ← تصویرسازی لیست مدل‌های مجاز را دریافت کنید.")
            code == 429 ->
                IllegalStateException("سهمیه یا محدودیت سرعت تصویرسازی در $providerLabel پر شده است (429). کمی بعد دوباره امتحان کنید.")
            else -> {
                val suffix = if (apiMsg.isNotBlank()) ": $apiMsg" else ""
                IllegalStateException("خطای تصویرسازی $providerLabel (کد $code)$suffix")
            }
        }
    }

    private fun mapHttpError(
        code: Int,
        rawBody: String,
        providerLabel: String,
        baseUrl: String
    ): IllegalStateException {
        val apiMsg = SecretMasker.sanitizeText(
            runCatching {
                JSONObject(rawBody).optJSONObject("error")?.optString("message").orEmpty()
            }.getOrDefault("")
        ).take(160)

        val messageFa = when (code) {
            401 -> "کلید API برای $providerLabel نامعتبر است (۴۰۱). کلید را دقیقاً بررسی کنید."
            402 -> "اعتبار حساب $providerLabel کافی نیست (۴۰۲). لطفاً حساب خود را شارژ کنید."
            403 -> "دسترسی به این مدل یا کلید در $providerLabel مجاز نیست (۴۰۳)."
            404 -> "مدل انتخابی یا آدرس $baseUrl یافت نشد (۴۰۴). نام مدل و آدرس پایه را بررسی کنید."
            429 -> "تعداد درخواست‌ها به $providerLabel بیش از حد مجاز است (۴۲۹). چند لحظه بعد دوباره امتحان کنید."
            in 500..599 -> "سرور $providerLabel موقتاً در دسترس نیست (کد $code). کمی بعد دوباره تلاش کنید."
            else -> buildString {
                append("خطای سرور $providerLabel (کد $code)")
                if (apiMsg.isNotBlank()) append(": ").append(apiMsg)
            }
        }
        return IllegalStateException(SecretMasker.sanitizeText(messageFa))
    }
}
