package com.example.data.remote

import com.example.data.network.WebsiteCatalogSyncService
import com.example.util.SecretMasker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.URI
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.TimeUnit

data class KnowledgeSyncPayload(
    val id: String,
    val type: String, // "product" | "faq" | "rule"
    val title: String,
    val content: String,
    val price: Long? = null,
    val active: Boolean = true,
    val updatedAt: String
) {
    fun toJsonObject(): JSONObject = JSONObject().apply {
        put("type", type)
        put("title", title)
        put("content", content)
        put("price", price ?: JSONObject.NULL)
        put("active", active)
        put("updatedAt", updatedAt)
    }

    companion object {
        fun formatIso8601Utc(epochMs: Long): String {
            val fmt = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US)
            fmt.timeZone = TimeZone.getTimeZone("UTC")
            return fmt.format(Date(epochMs))
        }

        fun parseIso8601ToEpochMs(raw: String?): Long? {
            val s = raw?.trim().orEmpty()
            if (s.isBlank()) return null
            val patterns = listOf(
                "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'",
                "yyyy-MM-dd'T'HH:mm:ss'Z'",
                "yyyy-MM-dd'T'HH:mm:ssXXX"
            )
            for (p in patterns) {
                val parsed = runCatching {
                    SimpleDateFormat(p, Locale.US).apply {
                        timeZone = TimeZone.getTimeZone("UTC")
                    }.parse(s)?.time
                }.getOrNull()
                if (parsed != null) return parsed
            }
            return null
        }
    }
}

data class ServerHealthResult(
    val ok: Boolean,
    val statusText: String,
    val detailFa: String,
    val version: String = "",
    val features: Set<String> = emptySet(),
    val botRunning: Boolean? = null
) {
    fun hasFeature(name: String): Boolean = name.trim().lowercase() in features
}

data class ServerKnowledgeDto(
    val id: String,
    val type: String,
    val title: String,
    val content: String,
    val price: Long?,
    val active: Boolean,
    val updatedAt: String
)

data class ServerOrderDto(
    val id: String,
    val orderCode: String,
    val customerLabel: String,
    val productTitle: String,
    val quantity: Int,
    val totalPriceToman: Long,
    val status: String,
    val createdAt: String,
    val note: String
)

data class ServerTopProductDto(
    val title: String,
    val count: Long
)

data class ServerStatsDto(
    val totalOrders: Long? = null,
    val paidOrders: Long? = null,
    val pendingOrders: Long? = null,
    val totalRevenueToman: Long? = null,
    val totalMessages: Long? = null,
    val totalCustomers: Long? = null,
    val totalKnowledge: Long? = null,
    val totalProducts: Long? = null,
    val botRunning: Boolean? = null,
    val topProducts: List<ServerTopProductDto> = emptyList(),
    val extraMetrics: Map<String, String> = emptyMap(),
    val fetchedAtEpochMs: Long = System.currentTimeMillis()
)

data class SyncChangeDto(
    val collection: String,
    val id: String,
    val deleted: Boolean,
    val updatedAt: String,
    val data: JSONObject
)

data class SyncPullResponse(
    val cursor: String,
    val hasMore: Boolean,
    val changes: List<SyncChangeDto>
)

data class SyncPushOpDto(
    val opId: String,
    val collection: String,
    val id: String,
    val op: String, // "put" | "delete"
    val baseUpdatedAt: String,
    val data: JSONObject
) {
    fun toJsonObject(): JSONObject = JSONObject().apply {
        put("opId", opId)
        put("collection", collection)
        put("id", id)
        put("op", op)
        put("baseUpdatedAt", baseUpdatedAt)
        put("data", data)
    }
}

data class SyncPushResultDto(
    val opId: String,
    val status: String, // "applied" | "conflict" | "rejected"
    val updatedAt: String,
    val data: JSONObject,
    val error: String
)

data class SyncPushResponse(
    val results: List<SyncPushResultDto>
)

data class MediaUploadResult(
    val mediaId: String
)

data class ServerMessageSendRequest(
    val opId: String,
    val chatId: String,
    val text: String,
    val mediaId: String? = null,
    val asVoice: Boolean = false
) {
    fun toJsonObject(): JSONObject = JSONObject().apply {
        put("opId", opId)
        put("chatId", chatId)
        put("text", text)
        put("mediaId", mediaId ?: JSONObject.NULL)
        put("asVoice", asVoice)
    }
}

data class ServerMessageSendResult(
    val messageId: Long,
    val sentAt: String
)

data class ServerBroadcastCreateRequest(
    val opId: String,
    val id: String,
    val title: String,
    val messageText: String,
    val category: String,
    val mediaId: String? = null,
    val paymentUrl: String = "",
    val rateLimitMs: Long = 500L
) {
    fun toJsonObject(): JSONObject = JSONObject().apply {
        put("opId", opId)
        put("id", id)
        put("title", title)
        put("messageText", messageText)
        put("category", category)
        put("mediaId", mediaId ?: JSONObject.NULL)
        put("paymentUrl", paymentUrl)
        put("rateLimitMs", rateLimitMs)
    }
}

data class ServerBroadcastStatusDto(
    val id: String,
    val status: String,
    val recipientCount: Long,
    val deliveredCount: Long,
    val failedCount: Long,
    val error: String = ""
)

class BotServerApiException(
    val httpCode: Int?,
    val isTransient: Boolean,
    val userMessageFa: String,
    cause: Throwable? = null
) : Exception(userMessageFa, cause)

sealed interface ServerUrlValidation {
    data class Valid(val normalizedBaseUrl: String) : ServerUrlValidation
    data class Invalid(val reasonFa: String) : ServerUrlValidation
}

/**
 * HTTPS-only REST client for the external Bale bot Node.js backend.
 *
 * Security & Contract:
 * - Strictly requires `https://` URLs (rejects `http://`, embedded credentials, query strings,
 *   and private/loopback/metadata hosts unless explicitly relaxed in unit tests).
 * - Sends `Authorization: Bearer <adminKey>` on every endpoint.
 * - Strict JSON contract: endpoints require valid JSON with `"ok": true`. Anything else fails and
 *   leaves queued mutations safely in `sync_outbox`.
 * - Masks all secrets/Bearer headers from any surfaced error message via [SecretMasker].
 */
class BotServerApiClient(
    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .writeTimeout(25, TimeUnit.SECONDS)
        .followRedirects(false)
        .followSslRedirects(false)
        .build(),
    private val enforcePublicHttpsHost: Boolean = true
) {

    suspend fun testHealth(baseUrl: String, adminKey: String): Result<ServerHealthResult> =
        withContext(Dispatchers.IO) {
            runCatching {
                val url = buildEndpointUrl(baseUrl, listOf("api", "health")).getOrThrow()
                val req = authorizedRequestBuilder(url, adminKey).get().build()
                val bodyStr = executeForBody(req).getOrThrow()
                val obj = requireOkJson(bodyStr)
                val statusVal = obj.optString("status").orEmpty().ifBlank { "ok" }
                val version = obj.optString("version").orEmpty().trim()
                val uptime = obj.optString("uptime").orEmpty().trim()
                val featuresArr = obj.optJSONArray("features")
                val features = buildSet {
                    if (featuresArr != null) {
                        for (i in 0 until featuresArr.length()) {
                            val f = featuresArr.optString(i, "").trim().lowercase()
                            if (f.isNotEmpty()) add(f)
                        }
                    }
                }
                val botRunning = if (obj.has("botRunning") && !obj.isNull("botRunning")) {
                    obj.optBoolean("botRunning")
                } else null

                val detail = buildString {
                    append("اتصال امن HTTPS به سرور برقرار شد (وضعیت: $statusVal)")
                    if (version.isNotBlank()) append(" • نسخه $version")
                    if (botRunning != null) {
                        append(if (botRunning) " • ربات سرور روشن" else " • ربات سرور خاموش")
                    }
                    if (uptime.isNotBlank()) append(" • آپتایم $uptime")
                }
                ServerHealthResult(
                    ok = true,
                    statusText = statusVal,
                    detailFa = detail,
                    version = version,
                    features = features,
                    botRunning = botRunning
                )
            }
        }

    suspend fun pullSync(
        baseUrl: String,
        adminKey: String,
        cursor: String = ""
    ): Result<SyncPullResponse> = withContext(Dispatchers.IO) {
        runCatching {
            val baseEndpoint = buildEndpointUrl(baseUrl, listOf("api", "sync")).getOrThrow()
            val urlWithCursor = baseEndpoint.toHttpUrlOrNull()!!.newBuilder().apply {
                if (cursor.isNotBlank()) addQueryParameter("cursor", cursor)
            }.build().toString()
            val req = authorizedRequestBuilder(urlWithCursor, adminKey).get().build()
            val bodyStr = executeForBody(req).getOrThrow()
            val obj = requireOkJson(bodyStr)
            val nextCursor = obj.optString("cursor", cursor)
            val hasMore = obj.optBoolean("hasMore", false)
            val arr = obj.optJSONArray("changes") ?: JSONArray()
            val changes = buildList {
                for (i in 0 until arr.length()) {
                    val item = arr.optJSONObject(i) ?: continue
                    val col = item.optString("collection", "").trim()
                    val id = item.optString("id", "").trim()
                    if (col.isBlank() || id.isBlank()) continue
                    add(
                        SyncChangeDto(
                            collection = col,
                            id = id,
                            deleted = item.optBoolean("deleted", false),
                            updatedAt = item.optString("updatedAt", ""),
                            data = item.optJSONObject("data") ?: JSONObject()
                        )
                    )
                }
            }
            SyncPullResponse(
                cursor = nextCursor,
                hasMore = hasMore,
                changes = changes
            )
        }
    }

    suspend fun pushSync(
        baseUrl: String,
        adminKey: String,
        ops: List<SyncPushOpDto>
    ): Result<SyncPushResponse> = withContext(Dispatchers.IO) {
        runCatching {
            if (ops.isEmpty()) return@runCatching SyncPushResponse(emptyList())
            val url = buildEndpointUrl(baseUrl, listOf("api", "sync")).getOrThrow()
            val opsArray = JSONArray().apply {
                ops.forEach { put(it.toJsonObject()) }
            }
            val payload = JSONObject().put("ops", opsArray)
            val body = payload.toString().toRequestBody(JSON_MEDIA)
            val req = authorizedRequestBuilder(url, adminKey).post(body).build()
            val bodyStr = executeForBody(req).getOrThrow()
            val obj = requireOkJson(bodyStr)
            val arr = obj.optJSONArray("results") ?: JSONArray()
            val results = buildList {
                for (i in 0 until arr.length()) {
                    val r = arr.optJSONObject(i) ?: continue
                    val opId = r.optString("opId", "").trim()
                    if (opId.isBlank()) continue
                    add(
                        SyncPushResultDto(
                            opId = opId,
                            status = r.optString("status", "rejected").trim().lowercase(),
                            updatedAt = r.optString("updatedAt", ""),
                            data = r.optJSONObject("data") ?: JSONObject(),
                            error = SecretMasker.sanitizeForLog(r.optString("error", ""))
                        )
                    )
                }
            }
            SyncPushResponse(results = results)
        }
    }

    suspend fun uploadMedia(
        baseUrl: String,
        adminKey: String,
        bytes: ByteArray,
        fileName: String,
        mimeType: String = "image/jpeg"
    ): Result<MediaUploadResult> = withContext(Dispatchers.IO) {
        runCatching {
            if (bytes.isEmpty()) {
                throw BotServerApiException(null, isTransient = false, userMessageFa = "فایل رسانه خالی است.")
            }
            if (bytes.size > MAX_MEDIA_BYTES) {
                throw BotServerApiException(
                    httpCode = null,
                    isTransient = false,
                    userMessageFa = "حجم فایل بیش از سقف مجاز ۱۰ مگابایت است و آپلود نشد."
                )
            }
            val url = buildEndpointUrl(baseUrl, listOf("api", "media")).getOrThrow()
            val safeFileName = fileName.trim().ifBlank { "media.bin" }.replace(Regex("[^a-zA-Z0-9._-]"), "_")
            val mediaType = runCatching { mimeType.toMediaType() }.getOrElse { "application/octet-stream".toMediaType() }
            val multipart = MultipartBody.Builder()
                .setType(MultipartBody.FORM)
                .addFormDataPart("file", safeFileName, bytes.toRequestBody(mediaType))
                .build()
            val req = authorizedRequestBuilder(url, adminKey).post(multipart).build()
            val bodyStr = executeForBody(req).getOrThrow()
            val obj = requireOkJson(bodyStr)
            val mediaId = obj.optString("mediaId", "").trim()
            if (mediaId.isBlank()) {
                throw BotServerApiException(null, isTransient = true, userMessageFa = "سرور شناسه mediaId برنگرداند.")
            }
            MediaUploadResult(mediaId = mediaId)
        }
    }

    suspend fun downloadMedia(
        baseUrl: String,
        adminKey: String,
        mediaId: String
    ): Result<ByteArray> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanId = mediaId.trim()
            if (cleanId.isBlank()) {
                throw BotServerApiException(null, isTransient = false, userMessageFa = "شناسه فایل رسانه خالی است.")
            }
            val url = buildEndpointUrl(baseUrl, listOf("api", "media", cleanId)).getOrThrow()
            val req = authorizedRequestBuilder(url, adminKey, acceptHeader = "*/*").get().build()
            executeForBytes(req).getOrThrow()
        }
    }

    suspend fun sendServerMessage(
        baseUrl: String,
        adminKey: String,
        requestPayload: ServerMessageSendRequest
    ): Result<ServerMessageSendResult> = withContext(Dispatchers.IO) {
        runCatching {
            val url = buildEndpointUrl(baseUrl, listOf("api", "messages", "send")).getOrThrow()
            val body = requestPayload.toJsonObject().toString().toRequestBody(JSON_MEDIA)
            val req = authorizedRequestBuilder(url, adminKey).post(body).build()
            val bodyStr = executeForBody(req).getOrThrow()
            val obj = requireOkJson(bodyStr)
            ServerMessageSendResult(
                messageId = obj.optLong("messageId", 0L),
                sentAt = obj.optString("sentAt", "")
            )
        }
    }

    suspend fun createServerBroadcast(
        baseUrl: String,
        adminKey: String,
        requestPayload: ServerBroadcastCreateRequest
    ): Result<ServerBroadcastStatusDto> = withContext(Dispatchers.IO) {
        runCatching {
            val url = buildEndpointUrl(baseUrl, listOf("api", "broadcasts")).getOrThrow()
            val body = requestPayload.toJsonObject().toString().toRequestBody(JSON_MEDIA)
            val req = authorizedRequestBuilder(url, adminKey).post(body).build()
            val bodyStr = executeForBody(req).getOrThrow()
            parseBroadcastStatus(requireOkJson(bodyStr), requestPayload.id)
        }
    }

    suspend fun getBroadcastStatus(
        baseUrl: String,
        adminKey: String,
        broadcastId: String
    ): Result<ServerBroadcastStatusDto> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanId = broadcastId.trim()
            if (cleanId.isBlank()) {
                throw BotServerApiException(null, isTransient = false, userMessageFa = "شناسه ارسال گروهی خالی است.")
            }
            val url = buildEndpointUrl(baseUrl, listOf("api", "broadcasts", cleanId)).getOrThrow()
            val req = authorizedRequestBuilder(url, adminKey).get().build()
            val bodyStr = executeForBody(req).getOrThrow()
            parseBroadcastStatus(requireOkJson(bodyStr), cleanId)
        }
    }

    suspend fun fetchKnowledge(baseUrl: String, adminKey: String): Result<List<ServerKnowledgeDto>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val url = buildEndpointUrl(baseUrl, listOf("api", "knowledge")).getOrThrow()
                val req = authorizedRequestBuilder(url, adminKey).get().build()
                val bodyStr = executeForBody(req).getOrThrow()
                rejectExplicitNotOk(bodyStr)
                parseKnowledgeList(bodyStr)
            }
        }

    suspend fun upsertKnowledge(
        baseUrl: String,
        adminKey: String,
        payload: KnowledgeSyncPayload
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanId = payload.id.trim()
            if (cleanId.isBlank()) {
                throw BotServerApiException(null, isTransient = false, userMessageFa = "شناسه مورد آموزشی معتبر نیست.")
            }
            val url = buildEndpointUrl(baseUrl, listOf("api", "knowledge", cleanId)).getOrThrow()
            val body = payload.toJsonObject().toString().toRequestBody(JSON_MEDIA)
            val req = authorizedRequestBuilder(url, adminKey).put(body).build()
            val bodyStr = executeForBody(req).getOrThrow()
            requireOkJson(bodyStr)
            Unit
        }
    }

    suspend fun deleteKnowledge(
        baseUrl: String,
        adminKey: String,
        knowledgeId: String
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanId = knowledgeId.trim()
            if (cleanId.isBlank()) {
                throw BotServerApiException(null, isTransient = false, userMessageFa = "شناسه مورد آموزشی برای حذف خالی است.")
            }
            val url = buildEndpointUrl(baseUrl, listOf("api", "knowledge", cleanId)).getOrThrow()
            val req = authorizedRequestBuilder(url, adminKey).delete().build()
            val bodyStr = executeForBody(req).getOrThrow()
            requireOkJson(bodyStr)
            Unit
        }
    }

    suspend fun fetchOrders(baseUrl: String, adminKey: String): Result<List<ServerOrderDto>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val url = buildEndpointUrl(baseUrl, listOf("api", "orders")).getOrThrow()
                val req = authorizedRequestBuilder(url, adminKey).get().build()
                val bodyStr = executeForBody(req).getOrThrow()
                rejectExplicitNotOk(bodyStr)
                parseOrdersList(bodyStr)
            }
        }

    suspend fun fetchStats(baseUrl: String, adminKey: String): Result<ServerStatsDto> =
        withContext(Dispatchers.IO) {
            runCatching {
                val url = buildEndpointUrl(baseUrl, listOf("api", "stats")).getOrThrow()
                val req = authorizedRequestBuilder(url, adminKey).get().build()
                val bodyStr = executeForBody(req).getOrThrow()
                rejectExplicitNotOk(bodyStr)
                parseStats(bodyStr)
            }
        }

    private fun buildEndpointUrl(rawBaseUrl: String, segments: List<String>): Result<String> {
        val validBase = when (val check = validateServerUrl(rawBaseUrl, enforcePublicHttpsHost)) {
            is ServerUrlValidation.Valid -> check.normalizedBaseUrl
            is ServerUrlValidation.Invalid -> {
                return Result.failure(
                    BotServerApiException(httpCode = null, isTransient = false, userMessageFa = check.reasonFa)
                )
            }
        }
        val httpUrlBuilder = validBase.toHttpUrlOrNull()?.newBuilder()
            ?: return Result.failure(
                BotServerApiException(httpCode = null, isTransient = false, userMessageFa = "فرمت آدرس سرور معتبر نیست.")
            )
        for (segment in segments) {
            httpUrlBuilder.addPathSegment(segment)
        }
        return Result.success(httpUrlBuilder.build().toString())
    }

    private fun authorizedRequestBuilder(
        url: String,
        adminKey: String,
        acceptHeader: String = "application/json"
    ): Request.Builder {
        val cleanKey = adminKey.trim()
        if (cleanKey.isBlank()) {
            throw BotServerApiException(
                httpCode = null,
                isTransient = false,
                userMessageFa = "کلید مدیر وارد نشده است. لطفاً کلید مدیر را در تنظیمات «اتصال به سرور» ذخیره کنید."
            )
        }
        return Request.Builder()
            .url(url)
            .header("Authorization", "Bearer $cleanKey")
            .header("Accept", acceptHeader)
            .header("User-Agent", "Bazoyar-Android/17.0")
    }

    private fun executeForBody(request: Request): Result<String> {
        return try {
            httpClient.newCall(request).execute().use { response ->
                val rawBody = readLimitedString(response)
                if (!response.isSuccessful) {
                    return Result.failure(buildHttpException(response.code, rawBody))
                }
                Result.success(rawBody)
            }
        } catch (e: IOException) {
            Result.failure(
                BotServerApiException(
                    httpCode = null,
                    isTransient = true,
                    userMessageFa = "عدم دسترسی موقت به سرور: ${SecretMasker.safeMessage(e, "اینترنت قطع یا سرور در دسترس نیست.")}",
                    cause = e
                )
            )
        } catch (e: Exception) {
            if (e is BotServerApiException) return Result.failure(e)
            Result.failure(
                BotServerApiException(
                    httpCode = null,
                    isTransient = false,
                    userMessageFa = SecretMasker.safeMessage(e, "خطا در پردازش ارتباط سرور."),
                    cause = e
                )
            )
        }
    }

    private fun executeForBytes(request: Request): Result<ByteArray> {
        return try {
            httpClient.newCall(request).execute().use { response ->
                val bytes = readLimitedBytes(response, MAX_MEDIA_BYTES)
                if (!response.isSuccessful) {
                    val bodyPreview = String(bytes, Charsets.UTF_8).trim()
                    return Result.failure(buildHttpException(response.code, bodyPreview))
                }
                val contentType = response.header("Content-Type").orEmpty().lowercase()
                if (contentType.contains("application/json")) {
                    val text = String(bytes, Charsets.UTF_8).trim()
                    val obj = runCatching { JSONObject(text) }.getOrNull()
                    if (obj != null && obj.has("ok") && !obj.optBoolean("ok", true)) {
                        val err = SecretMasker.sanitizeForLog(obj.optString("error", "خطا در دریافت فایل از سرور"))
                        return Result.failure(BotServerApiException(response.code, isTransient = false, userMessageFa = err))
                    }
                }
                Result.success(bytes)
            }
        } catch (e: IOException) {
            Result.failure(
                BotServerApiException(
                    httpCode = null,
                    isTransient = true,
                    userMessageFa = "عدم دسترسی موقت برای دانلود فایل: ${SecretMasker.safeMessage(e, "اینترنت قطع یا سرور در دسترس نیست.")}",
                    cause = e
                )
            )
        } catch (e: Exception) {
            if (e is BotServerApiException) return Result.failure(e)
            Result.failure(
                BotServerApiException(
                    httpCode = null,
                    isTransient = false,
                    userMessageFa = SecretMasker.safeMessage(e, "خطا در دریافت فایل رسانه."),
                    cause = e
                )
            )
        }
    }

    private fun buildHttpException(code: Int, rawBody: String): BotServerApiException {
        val isTransient = code == 408 || code == 429 || code in 500..599
        val serverErr = runCatching {
            val o = JSONObject(rawBody)
            SecretMasker.sanitizeForLog(o.optString("error", "").trim())
        }.getOrNull().orEmpty().takeIf { it.isNotBlank() }

        val msg = when (code) {
            400 -> serverErr?.let { "درخواست نامعتبر (۴۰۰): $it" } ?: "درخواست نامعتبر به سرور (۴۰۰)."
            401 -> "کلید مدیر سرور نادرست است (۴۰۱). کلید را در بخش اتصالات تنظیمات بررسی کنید."
            403 -> "دسترسی کلید مدیر به سرور رد شد (۴۰۳)."
            404 -> "مسیر API در سرور پیدا نشد (۴۰۴). نسخه سرور را به‌روزرسانی کنید."
            413 -> "حجم فایل ارسالی بیش از سقف ۱۰ مگابایت است (۴۱۳)."
            408, 429 -> "سرور موقتاً شلوغ است ($code)؛ درخواست در صف ماند و دوباره ارسال می‌شود."
            in 500..599 -> "خطای داخلی سرور ($code)؛ تغییرات در صف ماندند تا دوباره ارسال شوند."
            else -> serverErr?.let { "خطای سرور ($code): $it" } ?: "خطای سرور (کد $code)."
        }
        return BotServerApiException(httpCode = code, isTransient = isTransient, userMessageFa = msg)
    }

    private fun readLimitedString(response: okhttp3.Response): String {
        val bytes = readLimitedBytes(response, MAX_RESPONSE_BYTES)
        return String(bytes, Charsets.UTF_8).trim()
    }

    private fun readLimitedBytes(response: okhttp3.Response, maxBytes: Int): ByteArray {
        val body = response.body ?: return ByteArray(0)
        return body.byteStream().use { stream ->
            val out = ByteArrayOutputStream()
            val buf = ByteArray(8192)
            var total = 0
            while (true) {
                val read = stream.read(buf)
                if (read == -1) break
                total += read
                if (total > maxBytes) {
                    throw BotServerApiException(
                        httpCode = response.code,
                        isTransient = false,
                        userMessageFa = "حجم پاسخ سرور از حد مجاز بیشتر است."
                    )
                }
                out.write(buf, 0, read)
            }
            out.toByteArray()
        }
    }

    companion object {
        private val JSON_MEDIA = "application/json; charset=utf-8".toMediaType()
        private const val MAX_RESPONSE_BYTES = 4 * 1024 * 1024
        const val MAX_MEDIA_BYTES = 10 * 1024 * 1024

        /**
         * Strict contract enforcement:
         * A response succeeds ONLY if it parses as a JSON object AND has `"ok": true`.
         */
        internal fun requireOkJson(rawBody: String): JSONObject {
            val trimmed = rawBody.trim()
            if (trimmed.isBlank()) {
                throw BotServerApiException(
                    httpCode = null,
                    isTransient = true,
                    userMessageFa = "پاسخ سرور خالی بود (JSON معتبر دریافت نشد)."
                )
            }
            val obj = runCatching { JSONObject(trimmed) }.getOrElse {
                throw BotServerApiException(
                    httpCode = null,
                    isTransient = true,
                    userMessageFa = "پاسخ سرور JSON معتبر نیست؛ مورد در صف باقی ماند."
                )
            }
            if (!obj.has("ok") || !obj.optBoolean("ok", false)) {
                val errDetail = SecretMasker.sanitizeForLog(obj.optString("error", "").trim())
                val msg = if (errDetail.isNotBlank()) {
                    "سرور عملیات را رد کرد: $errDetail"
                } else {
                    "پاسخ سرور فیلد \"ok\": true نداشت؛ برای اطمینان از عدم اتلاف داده در صف ماند."
                }
                throw BotServerApiException(
                    httpCode = null,
                    isTransient = true,
                    userMessageFa = msg
                )
            }
            return obj
        }

        internal fun rejectExplicitNotOk(rawBody: String) {
            val trimmed = rawBody.trim()
            if (trimmed.isBlank()) {
                throw BotServerApiException(null, isTransient = true, userMessageFa = "پاسخ سرور خالی بود.")
            }
            if (trimmed.startsWith("{")) {
                val obj = runCatching { JSONObject(trimmed) }.getOrElse {
                    throw BotServerApiException(null, isTransient = true, userMessageFa = "پاسخ سرور JSON معتبر نیست.")
                }
                if (obj.has("ok") && !obj.optBoolean("ok", false)) {
                    val err = SecretMasker.sanitizeForLog(obj.optString("error", "سرور وضعیت خطا برگرداند."))
                    throw BotServerApiException(null, isTransient = true, userMessageFa = err)
                }
            } else if (!trimmed.startsWith("[")) {
                throw BotServerApiException(null, isTransient = true, userMessageFa = "پاسخ سرور JSON معتبر نیست.")
            }
        }

        internal fun parseBroadcastStatus(obj: JSONObject, fallbackId: String): ServerBroadcastStatusDto {
            val id = obj.optString("id", fallbackId).ifBlank { fallbackId }
            val status = obj.optString("status", "SENT").ifBlank { "SENT" }
            return ServerBroadcastStatusDto(
                id = id,
                status = status,
                recipientCount = obj.optLong("recipientCount", 0L),
                deliveredCount = obj.optLong("deliveredCount", 0L),
                failedCount = obj.optLong("failedCount", 0L),
                error = SecretMasker.sanitizeForLog(obj.optString("error", ""))
            )
        }

        fun validateServerUrl(rawUrl: String, enforcePublicHttpsHost: Boolean = true): ServerUrlValidation {
            val cleaned = rawUrl.trim().trimEnd('/')
            if (cleaned.isBlank()) {
                return ServerUrlValidation.Invalid("آدرس سرور را وارد کنید.")
            }
            val uri = runCatching { URI(cleaned) }.getOrNull()
                ?: return ServerUrlValidation.Invalid("ساختار آدرس سرور معتبر نیست.")

            if (!uri.userInfo.isNullOrBlank()) {
                return ServerUrlValidation.Invalid("نام کاربری یا رمز داخل آدرس سرور مجاز نیست.")
            }
            if (!uri.query.isNullOrBlank() || !uri.fragment.isNullOrBlank()) {
                return ServerUrlValidation.Invalid("فقط آدرس پایه سرور (بدون Query یا Fragment) را وارد کنید.")
            }

            if (enforcePublicHttpsHost) {
                if (!uri.scheme.equals("https", ignoreCase = true)) {
                    return ServerUrlValidation.Invalid("آدرس سرور باید حتماً با https:// شروع شود (http مجاز نیست).")
                }
                val validated = WebsiteCatalogSyncService.validateExternalHttpsUrl(cleaned, resolveDns = false)
                    ?: return ServerUrlValidation.Invalid(
                        "آدرس سرور باید یک دامنه یا IP عمومی معتبر با پیشوند https:// باشد (آدرس داخلی و http مسدود است)."
                    )
                return ServerUrlValidation.Valid(validated.trimEnd('/'))
            }

            val scheme = uri.scheme?.lowercase().orEmpty()
            if (scheme != "https" && scheme != "http") {
                return ServerUrlValidation.Invalid("آدرس سرور باید با https:// شروع شود.")
            }
            return ServerUrlValidation.Valid(cleaned)
        }

        internal fun parseKnowledgeList(rawJson: String): List<ServerKnowledgeDto> {
            val trimmed = rawJson.trim()
            if (trimmed.isBlank()) return emptyList()
            val arr: JSONArray = when {
                trimmed.startsWith("[") -> JSONArray(trimmed)
                trimmed.startsWith("{") -> {
                    val root = JSONObject(trimmed)
                    root.optJSONArray("items")
                        ?: root.optJSONArray("knowledge")
                        ?: root.optJSONArray("data")
                        ?: root.optJSONArray("results")
                        ?: return emptyList()
                }
                else -> return emptyList()
            }
            return buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val id = obj.optString("id").ifBlank { obj.optString("_id") }.trim()
                    if (id.isBlank()) continue
                    val price = if (obj.has("price") && !obj.isNull("price")) {
                        obj.optLong("price", -1L).takeIf { it >= 0L }
                            ?: SecretMasker.toAsciiDigits(obj.optString("price")).filter { it.isDigit() }.toLongOrNull()
                    } else null
                    add(
                        ServerKnowledgeDto(
                            id = id,
                            type = obj.optString("type", "faq").ifBlank { "faq" },
                            title = obj.optString("title").ifBlank { obj.optString("name") },
                            content = obj.optString("content").ifBlank { obj.optString("text") },
                            price = price,
                            active = obj.optBoolean("active", obj.optBoolean("enabled", true)),
                            updatedAt = obj.optString("updatedAt").ifBlank { obj.optString("updated_at") }
                        )
                    )
                }
            }
        }

        internal fun parseOrdersList(rawJson: String): List<ServerOrderDto> {
            val trimmed = rawJson.trim()
            if (trimmed.isBlank()) return emptyList()
            val arr: JSONArray = when {
                trimmed.startsWith("[") -> JSONArray(trimmed)
                trimmed.startsWith("{") -> {
                    val root = JSONObject(trimmed)
                    root.optJSONArray("orders")
                        ?: root.optJSONArray("data")
                        ?: root.optJSONArray("items")
                        ?: root.optJSONArray("results")
                        ?: return emptyList()
                }
                else -> return emptyList()
            }
            return buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val id = obj.optString("id").ifBlank { obj.optString("_id") }.ifBlank { "srv_ord_$i" }
                    val orderCode = firstNonBlank(obj, "orderCode", "order_code", "code", "trackingCode", "tracking_code", "ref")
                        .ifBlank { id.takeLast(8) }
                    val rawCustomer = firstNonBlank(obj, "customerName", "customer_name", "customerLabel", "name", "username", "chatId", "chat_id")
                    val safeCustomer = SecretMasker.sanitizeForLog(rawCustomer).ifBlank { "مشتری" }
                    val productTitle = firstNonBlank(obj, "productTitle", "product_title", "productName", "product_name", "product", "title", "item")
                        .ifBlank { "سفارش" }
                    val quantity = obj.optInt("quantity", obj.optInt("qty", obj.optInt("count", 1))).coerceAtLeast(1)
                    val totalPrice = firstLong(obj, "totalPriceToman", "totalPrice", "total_price", "amountToman", "amount", "price", "total") ?: 0L
                    val status = firstNonBlank(obj, "status", "state", "orderStatus").ifBlank { "نامشخص" }
                    val createdAt = firstNonBlank(obj, "createdAt", "created_at", "updatedAt", "updated_at", "date")
                    val note = SecretMasker.sanitizeForLog(firstNonBlank(obj, "note", "notes", "description", "deliveryNote"))
                    add(
                        ServerOrderDto(
                            id = id,
                            orderCode = orderCode,
                            customerLabel = safeCustomer,
                            productTitle = productTitle,
                            quantity = quantity,
                            totalPriceToman = totalPrice.coerceAtLeast(0L),
                            status = status,
                            createdAt = createdAt,
                            note = note
                        )
                    )
                }
            }
        }

        internal fun parseStats(rawJson: String): ServerStatsDto {
            val trimmed = rawJson.trim()
            if (trimmed.isBlank()) return ServerStatsDto()
            val root = JSONObject(trimmed)
            val obj = root.optJSONObject("stats")
                ?: root.optJSONObject("data")
                ?: root.optJSONObject("summary")
                ?: root

            val totalOrders = firstLong(obj, "totalOrders", "total_orders", "ordersCount", "orders_count", "orders")
            val paidOrders = firstLong(obj, "paidOrders", "paid_orders", "completedOrders", "completed_orders", "paidCount")
            val pendingOrders = firstLong(obj, "pendingOrders", "pending_orders", "openOrders", "pendingCount")
            val totalRevenue = firstLong(obj, "totalRevenueToman", "totalRevenue", "total_revenue", "revenue", "totalSales", "total_sales", "sales")
            val totalMessages = firstLong(obj, "totalMessages", "total_messages", "messagesCount", "messages_count", "messages")
            val totalCustomers = firstLong(obj, "totalCustomers", "total_customers", "customersCount", "usersCount", "chatsCount", "users")
            val totalKnowledge = firstLong(obj, "totalKnowledge", "knowledgeCount", "knowledge_count", "knowledge")
            val totalProducts = firstLong(obj, "totalProducts", "productsCount", "products_count", "products")
            val botRunning = when {
                obj.has("botRunning") && !obj.isNull("botRunning") -> obj.optBoolean("botRunning")
                obj.has("running") && !obj.isNull("running") -> obj.optBoolean("running")
                obj.has("isRunning") && !obj.isNull("isRunning") -> obj.optBoolean("isRunning")
                else -> null
            }

            val topProductsArr = obj.optJSONArray("topProducts")
                ?: obj.optJSONArray("top_products")
                ?: obj.optJSONArray("bestSellers")
            val topProducts = buildList {
                if (topProductsArr != null) {
                    for (i in 0 until topProductsArr.length()) {
                        val p = topProductsArr.optJSONObject(i) ?: continue
                        val title = firstNonBlank(p, "title", "name", "productTitle", "product")
                        if (title.isBlank()) continue
                        val count = firstLong(p, "count", "quantity", "qty", "sales", "orders") ?: 0L
                        add(ServerTopProductDto(title = title, count = count))
                    }
                }
            }

            val knownKeys = setOf(
                "totalOrders", "total_orders", "ordersCount", "orders_count", "orders",
                "paidOrders", "paid_orders", "completedOrders", "completed_orders", "paidCount",
                "pendingOrders", "pending_orders", "openOrders", "pendingCount",
                "totalRevenueToman", "totalRevenue", "total_revenue", "revenue", "totalSales", "total_sales", "sales",
                "totalMessages", "total_messages", "messagesCount", "messages_count", "messages",
                "totalCustomers", "total_customers", "customersCount", "usersCount", "chatsCount", "users",
                "totalKnowledge", "knowledgeCount", "knowledge_count", "knowledge",
                "totalProducts", "productsCount", "products_count", "products",
                "botRunning", "running", "isRunning", "topProducts", "top_products", "bestSellers",
                "ok", "status"
            )
            val extras = linkedMapOf<String, String>()
            val iter = obj.keys()
            while (iter.hasNext()) {
                val key = iter.next()
                if (key in knownKeys) continue
                val value = obj.opt(key)
                if (value is Number || value is String || value is Boolean) {
                    val strVal = value.toString().trim()
                    if (strVal.isNotEmpty() && strVal.length <= 64) {
                        extras[key] = SecretMasker.sanitizeForLog(strVal)
                    }
                }
            }

            return ServerStatsDto(
                totalOrders = totalOrders,
                paidOrders = paidOrders,
                pendingOrders = pendingOrders,
                totalRevenueToman = totalRevenue,
                totalMessages = totalMessages,
                totalCustomers = totalCustomers,
                totalKnowledge = totalKnowledge,
                totalProducts = totalProducts,
                botRunning = botRunning,
                topProducts = topProducts,
                extraMetrics = extras,
                fetchedAtEpochMs = System.currentTimeMillis()
            )
        }

        private fun firstNonBlank(obj: JSONObject, vararg keys: String): String {
            for (k in keys) {
                if (obj.has(k) && !obj.isNull(k)) {
                    val v = obj.optString(k, "").trim()
                    if (v.isNotEmpty() && !v.equals("null", ignoreCase = true)) return v
                }
            }
            return ""
        }

        private fun firstLong(obj: JSONObject, vararg keys: String): Long? {
            for (k in keys) {
                if (obj.has(k) && !obj.isNull(k)) {
                    val raw = obj.opt(k)
                    when (raw) {
                        is Number -> return raw.toLong()
                        is String -> {
                            val parsed = SecretMasker.toAsciiDigits(raw).filter { it.isDigit() || it == '-' }.toLongOrNull()
                            if (parsed != null) return parsed
                        }
                    }
                }
            }
            return null
        }
    }
}
