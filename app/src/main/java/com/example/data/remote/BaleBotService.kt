package com.example.data.remote

import android.content.Context
import android.net.Uri
import android.util.Log
import com.example.BuildConfig
import com.example.data.model.BaleBotCommandSpec
import com.example.data.model.BaleBotProfile
import com.example.data.model.BaleCallbackQuery
import com.example.data.model.BaleChannelPost
import com.example.data.model.BaleChatInfo
import com.example.data.model.BaleUpdatesBatch
import com.example.data.model.BaleWebhookStatus
import com.example.data.model.ChannelAdminCheckResult
import com.example.data.model.IncomingBaleMessage
import com.example.util.BaleTokenValidator
import com.example.util.SecretMasker
import com.example.util.TokenValidationResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLException

private const val TAG = "BaleBotService"
private const val DEFAULT_BALE_BASE_URL = "https://tapi.bale.ai"
private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
private const val MAX_RETRY_ATTEMPTS = 2
private const val INITIAL_BACKOFF_MS = 400L

class BaleBotService(
    private val baseUrl: String = DEFAULT_BALE_BASE_URL,
    private val retryBackoffBaseMs: Long = INITIAL_BACKOFF_MS,
    private val client: OkHttpClient = defaultOkHttpClient(),
    val outboundGuard: OutboundGuard = OutboundGuard(),
    private val offlineQueueEnqueue: (suspend (
        chatId: String,
        text: String,
        replyMarkupJson: String?,
        menuTag: String?,
        errorFa: String
    ) -> Unit)? = null
) {
    private val normalizedBaseUrl = baseUrl.trimEnd('/')

    private fun requireValidToken(rawToken: String): String {
        return when (val check = BaleTokenValidator.validate(rawToken)) {
            is TokenValidationResult.Valid -> check.sanitizedToken
            is TokenValidationResult.Invalid -> throw IllegalArgumentException(check.reasonFa)
        }
    }

    private fun apiUrl(cleanToken: String, method: String): String =
        "$normalizedBaseUrl/bot$cleanToken/$method"

    private fun fileUrl(cleanToken: String, filePath: String): String =
        "$normalizedBaseUrl/file/bot$cleanToken/${filePath.trimStart('/')}"

    private fun mapHttpError(
        code: Int,
        rawDescription: String,
        retryAfterSeconds: Int? = null,
        fromStructuredRejection: Boolean = false
    ): BaleApiResult.Error {
        val safeDesc = SecretMasker.sanitizeText(rawDescription)
        val lower = safeDesc.lowercase()
        val message = when {
            code == 401 || "unauthorized" in lower ->
                "توکن ربات بله معتبر نیست (۴۰۱). لطفاً توکن را دقیقاً از @BotFather کپی کنید."
            code == 409 || "webhook" in lower ->
                "تداخل وبهوک در بله (۴۰۹): یک وبهوک قدیمی روی ربات فعال است و مانع دریافت پیام‌ها می‌شود. وبهوک باید حذف شود."
            code == 403 || "not enough rights" in lower || "have no rights" in lower || "forbidden" in lower ->
                "ربات مجوز ارسال به این کانال یا مخاطب را ندارد (۴۰۳). برای کانال در صفحه «مجوز مدیر» بله، گزینه‌های «ارسال پیام» و «ارسال رسانه» را روشن کرده و «تایید» را بزنید."
            code == 400 && ("chat not found" in lower || "peer" in lower || "not found" in lower || "invalid chat" in lower) ->
                "شناسه چت یا کانال در بله پیدا نشد (۴۰۰). برای کاربر شخصی باید شناسه عددی chat_id وارد شود (نه @آیدی)، و برای کانال باید ربات ادمین کانال باشد."
            code == 404 ->
                "متد یا شناسه درخواست‌شده در سرور بله یافت نشد (۴۰۴)."
            code == 429 -> {
                val waitHint = if (retryAfterSeconds != null && retryAfterSeconds > 0) {
                    " لطفاً $retryAfterSeconds ثانیه صبر کنید."
                } else {
                    " چند ثانیه بعد دوباره تلاش کنید."
                }
                "تعداد درخواست‌ها به سرور بله زیاد شده است (۴۲۹).$waitHint"
            }
            code in 500..599 ->
                "سرور بله موقتاً در دسترس نیست (کد $code). لطفاً لحظاتی دیگر تلاش کنید."
            else ->
                safeDesc.ifBlank { "خطای سرور بله (کد $code)" }
        }
        val retryable = code == 429 || code in 500..599
        val definitivelyNotSent = code == 429 || (fromStructuredRejection && (code in 400..499 || code == 503))
        return BaleApiResult.Error(
            httpCode = code,
            userMessageFa = message,
            isRetryable = retryable,
            retryAfterSeconds = retryAfterSeconds,
            definitivelyNotSent = definitivelyNotSent
        )
    }

    private fun extractRetryAfterSeconds(headerValue: String?, json: JSONObject?): Int? {
        val fromJson = json?.optJSONObject("parameters")?.optInt("retry_after", -1)
            ?.takeIf { it > 0 }
        if (fromJson != null) return fromJson
        return headerValue?.trim()?.toIntOrNull()?.takeIf { it > 0 }
    }

    private fun mapException(method: String, e: Exception): BaleApiResult.Error {
        val safeMessage = when (e) {
            is IllegalArgumentException -> SecretMasker.safeMessage(e, "ورودی نامعتبر است.")
            is SocketTimeoutException -> "پاسخ سرور بله طولانی شد (Timeout). لطفاً اتصال اینترنت را بررسی کنید."
            is UnknownHostException -> "اتصال به سرور بله برقرار نشد. اینترنت دستگاه را بررسی کنید."
            is ConnectException -> "امکان برقراری اتصال با سرور بله وجود نداشت. اینترنت را بررسی کنید."
            is IOException -> "خطای شبکه هنگام ارتباط با سرور بله: ${SecretMasker.safeMessage(e, "قطع ارتباط")}"
            else -> SecretMasker.safeMessage(e, "خطا در ارتباط با سرور بله")
        }
        if (BuildConfig.DEBUG) {
            Log.e(TAG, "$method failed: $safeMessage")
        }
        val retryable = e is IOException
        val definitivelyNotSent = e is IllegalArgumentException ||
            e is UnknownHostException ||
            e is ConnectException ||
            e is SSLException
        return BaleApiResult.Error(
            userMessageFa = safeMessage,
            isRetryable = retryable,
            definitivelyNotSent = definitivelyNotSent
        )
    }

    private suspend fun executeCallCancellable(
        httpClient: OkHttpClient,
        request: Request
    ): Response = suspendCancellableCoroutine { cont ->
        val call = httpClient.newCall(request)
        cont.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                if (cont.isActive) cont.resumeWithException(e)
            }

            override fun onResponse(call: Call, response: Response) {
                if (cont.isActive) {
                    cont.resume(response)
                } else {
                    response.close()
                }
            }
        })
    }

    private suspend fun executeJsonWithRetry(
        allowRetryOnAmbiguousError: Boolean = true,
        httpClient: OkHttpClient = client,
        maxRetryAttempts: Int = MAX_RETRY_ATTEMPTS,
        requestFactory: () -> Request
    ): BaleApiResult<JSONObject> {
        var attempt = 0
        var lastError: BaleApiResult.Error? = null

        while (attempt <= maxRetryAttempts) {
            var retryAfterOverrideMs: Long? = null
            try {
                val response = executeCallCancellable(httpClient, requestFactory())
                response.use { res ->
                    val raw = res.body?.string().orEmpty()
                    val headerRetryAfter = res.header("Retry-After")
                    if (raw.isBlank()) {
                        val retrySec = extractRetryAfterSeconds(headerRetryAfter, null)
                        val err = mapHttpError(res.code, "پاسخ خالی از سرور بله", retrySec, fromStructuredRejection = false)
                        val canRetry = err.isRetryable && (allowRetryOnAmbiguousError || err.definitivelyNotSent)
                        if (!canRetry || attempt == maxRetryAttempts) return err
                        retryAfterOverrideMs = retrySec?.let { it * 1000L }
                        lastError = err
                    } else {
                        val json = runCatching { JSONObject(raw) }.getOrNull()
                        if (json == null) {
                            val retrySec = extractRetryAfterSeconds(headerRetryAfter, null)
                            val err = mapHttpError(res.code, "ساختار پاسخ سرور بله نامعتبر است", retrySec, fromStructuredRejection = false)
                            val canRetry = err.isRetryable && (allowRetryOnAmbiguousError || err.definitivelyNotSent)
                            if (!canRetry || attempt == maxRetryAttempts) return err
                            retryAfterOverrideMs = retrySec?.let { it * 1000L }
                            lastError = err
                        } else if (!json.optBoolean("ok", false)) {
                            val desc = json.optString("description", "")
                            val retrySec = extractRetryAfterSeconds(headerRetryAfter, json)
                            val err = mapHttpError(res.code, desc, retrySec, fromStructuredRejection = true)
                            val canRetry = err.isRetryable && (allowRetryOnAmbiguousError || err.definitivelyNotSent)
                            if (!canRetry || attempt == maxRetryAttempts) return err
                            retryAfterOverrideMs = retrySec?.let { it * 1000L }
                            lastError = err
                        } else {
                            return BaleApiResult.Success(json)
                        }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val err = mapException("http", e)
                val canRetry = err.isRetryable && (allowRetryOnAmbiguousError || err.definitivelyNotSent)
                if (!canRetry || attempt == maxRetryAttempts) return err
                lastError = err
            }

            attempt++
            val expBackoff = retryBackoffBaseMs * (1L shl (attempt - 1))
            val waitMs = if (retryAfterOverrideMs != null && retryBackoffBaseMs > 10L) {
                maxOf(expBackoff, retryAfterOverrideMs.coerceAtMost(30_000L))
            } else {
                expBackoff
            }
            if (waitMs > 0L) delay(waitMs)
        }

        return lastError ?: BaleApiResult.Error(userMessageFa = "خطای نامشخص در ارتباط با سرور بله")
    }

    private suspend fun postJson(
        cleanToken: String,
        method: String,
        body: JSONObject,
        allowRetryOnAmbiguousError: Boolean = true,
        httpClient: OkHttpClient = client,
        maxRetryAttempts: Int = MAX_RETRY_ATTEMPTS
    ): BaleApiResult<JSONObject> =
        executeJsonWithRetry(
            allowRetryOnAmbiguousError = allowRetryOnAmbiguousError,
            httpClient = httpClient,
            maxRetryAttempts = maxRetryAttempts
        ) {
            Request.Builder()
                .url(apiUrl(cleanToken, method))
                .post(body.toString().toRequestBody(JSON_MEDIA_TYPE))
                .build()
        }

    private suspend fun getJson(cleanToken: String, method: String): BaleApiResult<JSONObject> =
        executeJsonWithRetry {
            Request.Builder()
                .url(apiUrl(cleanToken, method))
                .get()
                .build()
        }

    // --- 1. getMe ---
    suspend fun getMeTyped(token: String): BaleApiResult<BaleBotProfile> = withContext(Dispatchers.IO) {
        try {
            val cleanToken = requireValidToken(token)
            when (val res = getJson(cleanToken, "getMe")) {
                is BaleApiResult.Error -> res
                is BaleApiResult.Success -> {
                    val result = res.data.getJSONObject("result")
                    BaleApiResult.Success(
                        BaleBotProfile(
                            id = result.optLong("id", 0L),
                            firstName = result.optString("first_name", "ربات بله"),
                            username = result.optString("username", "")
                        )
                    )
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            mapException("getMe", e)
        }
    }

    suspend fun getMe(token: String): Result<BaleBotProfile> = getMeTyped(token).toKotlinResult()

    // --- 2. getFile (token-free file_path) & on-demand downloadFileBytes ---

    /**
     * Resolves a Bale `file_id` into ONLY its relative `file_path` (e.g. `photos/file_12.jpg`),
     * NEVER returning a full URL containing the bot token.
     */
    suspend fun getFilePath(token: String, fileId: String): String? = withContext(Dispatchers.IO) {
        try {
            val cleanToken = requireValidToken(token)
            val cleanFileId = fileId.trim()
            if (cleanFileId.isBlank()) return@withContext null
            val payload = JSONObject().put("file_id", cleanFileId)
            when (val res = postJson(cleanToken, "getFile", payload)) {
                is BaleApiResult.Success -> {
                    val path = res.data.optJSONObject("result")?.optString("file_path", "").orEmpty()
                    BaleFileReference.sanitizeFilePath(path)
                }
                is BaleApiResult.Error -> null
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (BuildConfig.DEBUG) Log.w(TAG, "getFile failed: ${SecretMasker.safeMessage(e)}")
            null
        }
    }

    /**
     * Kept for source compatibility; returns ONLY the token-free relative `file_path`
     * (never a full URL containing `/bot<token>/`). Full download URLs are built strictly
     * on-demand via [buildOnDemandFileUrl] or [resolveOnDemandDownloadUrl] at fetch time.
     */
    suspend fun getFileDownloadUrl(token: String, fileId: String): String? =
        getFilePath(token, fileId)

    /**
     * Constructs the full Bale file download URL in memory ONLY at the moment of download/display.
     * Callers MUST NEVER persist the returned URL.
     */
    fun buildOnDemandFileUrl(token: String, filePath: String): String? =
        BaleFileReference.buildDownloadUrl(
            token = token,
            filePath = filePath,
            baseUrl = normalizedBaseUrl
        )

    /**
     * Resolves a stored token-free reference (`file_path`, `bale-file://path/...`, `bale-file://id/...`,
     * or fallback `fileId`) into an ephemeral on-demand download URL right before network fetch.
     */
    suspend fun resolveOnDemandDownloadUrl(
        token: String,
        storedRef: String?,
        fallbackFileId: String? = null
    ): String? {
        val directPath = BaleFileReference.extractFilePath(storedRef)
        if (directPath != null) {
            return buildOnDemandFileUrl(token, directPath)
        }
        val fileId = BaleFileReference.extractFileIdFromUri(storedRef)
            ?: fallbackFileId?.trim()?.takeIf { it.isNotBlank() }
            ?: return null
        val fetchedPath = getFilePath(token, fileId) ?: return null
        return buildOnDemandFileUrl(token, fetchedPath)
    }

    suspend fun downloadFileByPath(
        token: String,
        filePath: String,
        maxBytes: Int = 12 * 1024 * 1024
    ): BaleApiResult<ByteArray> = withContext(Dispatchers.IO) {
        try {
            val cleanToken = requireValidToken(token)
            val cleanPath = BaleFileReference.sanitizeFilePath(filePath)
                ?: return@withContext BaleApiResult.Error(userMessageFa = "مسیر فایل در سرور بله نامعتبر است.")
            val url = fileUrl(cleanToken, cleanPath)
            val req = Request.Builder().url(url).get().build()
            client.newCall(req).execute().use { res ->
                if (!res.isSuccessful) {
                    return@withContext mapHttpError(res.code, "دانلود فایل از سرور بله ناموفق بود")
                }
                val bytes = res.body?.bytes()
                    ?: return@withContext BaleApiResult.Error(userMessageFa = "محتوای فایل دانلودشده خالی است.")
                if (bytes.size > maxBytes) {
                    return@withContext BaleApiResult.Error(userMessageFa = "حجم فایل صوتی/رسانه‌ای بیش از حد مجاز است.")
                }
                BaleApiResult.Success(bytes)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            mapException("downloadFileByPath", e)
        }
    }

    suspend fun downloadFileBytes(token: String, fileId: String, maxBytes: Int = 12 * 1024 * 1024): BaleApiResult<ByteArray> =
        withContext(Dispatchers.IO) {
            try {
                val filePath = getFilePath(token, fileId)
                    ?: return@withContext BaleApiResult.Error(userMessageFa = "مسیر فایل در سرور بله یافت نشد.")
                downloadFileByPath(token = token, filePath = filePath, maxBytes = maxBytes)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                mapException("downloadFileBytes", e)
            }
        }

    // --- 3. getUpdates (supports messages + callback_query + saved offset + long-polling timeout) ---
    internal fun buildLongPollClient(timeoutSeconds: Int): OkHttpClient {
        val requiredReadTimeoutMs = resolveLongPollReadTimeoutMs(
            timeoutSeconds = timeoutSeconds,
            baseReadTimeoutMs = client.readTimeoutMillis.toLong()
        )
        return if (requiredReadTimeoutMs > client.readTimeoutMillis.toLong()) {
            client.newBuilder()
                .readTimeout(requiredReadTimeoutMs, TimeUnit.MILLISECONDS)
                .build()
        } else {
            client
        }
    }

    suspend fun getUpdatesBatch(
        token: String,
        offset: Long? = null,
        limit: Int = 25,
        timeoutSeconds: Int = DEFAULT_LONG_POLL_TIMEOUT_SECONDS
    ): BaleApiResult<BaleUpdatesBatch> = withContext(Dispatchers.IO) {
        try {
            val cleanToken = requireValidToken(token)
            val safeTimeout = timeoutSeconds.coerceIn(0, MAX_LONG_POLL_TIMEOUT_SECONDS)
            val body = JSONObject().apply {
                if (offset != null && offset > 0L) put("offset", offset)
                put("limit", limit.coerceIn(1, 100))
                put("timeout", safeTimeout)
                put("allowed_updates", JSONArray(ALLOWED_UPDATES))
            }
            val pollClient = buildLongPollClient(safeTimeout)
            val retries = if (safeTimeout > 0) 0 else MAX_RETRY_ATTEMPTS
            when (
                val res = postJson(
                    cleanToken = cleanToken,
                    method = "getUpdates",
                    body = body,
                    httpClient = pollClient,
                    maxRetryAttempts = retries
                )
            ) {
                is BaleApiResult.Error -> res
                is BaleApiResult.Success -> {
                    val array = res.data.optJSONArray("result") ?: JSONArray()
                    val messages = mutableListOf<IncomingBaleMessage>()
                    val callbacks = mutableListOf<BaleCallbackQuery>()
                    val channelPosts = mutableListOf<BaleChannelPost>()
                    val myChatMemberUpdates = mutableListOf<com.example.data.model.BaleMyChatMemberUpdate>()
                    var maxUpdateId = 0L

                    for (i in 0 until array.length()) {
                        val update = array.optJSONObject(i) ?: continue
                        val updateId = update.optLong("update_id", 0L)
                        if (updateId > maxUpdateId) maxUpdateId = updateId

                        val myMemberObj = update.optJSONObject("my_chat_member")
                        if (myMemberObj != null) {
                            val memberChat = myMemberObj.optJSONObject("chat")
                            val memberChatId = memberChat?.opt("id")?.toString().orEmpty()
                            if (memberChatId.isNotBlank()) {
                                val actor = myMemberObj.optJSONObject("from")
                                val actorName = listOf(
                                    actor?.optString("first_name", "").orEmpty(),
                                    actor?.optString("last_name", "").orEmpty()
                                ).filter { it.isNotBlank() }.joinToString(" ")
                                myChatMemberUpdates.add(
                                    com.example.data.model.BaleMyChatMemberUpdate(
                                        updateId = updateId,
                                        chatId = memberChatId,
                                        chatType = memberChat?.optString("type", "").orEmpty(),
                                        chatTitle = memberChat?.optString("title", "").orEmpty(),
                                        chatUsername = memberChat?.optString("username", "").orEmpty(),
                                        actorUserId = actor?.opt("id")?.toString().orEmpty(),
                                        actorName = actorName,
                                        oldStatus = myMemberObj.optJSONObject("old_chat_member")?.optString("status", "").orEmpty(),
                                        newStatus = myMemberObj.optJSONObject("new_chat_member")?.optString("status", "").orEmpty(),
                                        dateEpochSeconds = myMemberObj.optLong("date", 0L)
                                    )
                                )
                            }
                            continue
                        }

                        val cbObj = update.optJSONObject("callback_query")
                        if (cbObj != null) {
                            val cbId = cbObj.optString("id", "")
                            val from = cbObj.optJSONObject("from")
                            val cbMsg = cbObj.optJSONObject("message")
                            val chatId = cbMsg?.optJSONObject("chat")?.opt("id")?.toString()
                                ?: from?.opt("id")?.toString().orEmpty()
                            val firstName = from?.optString("first_name", "").orEmpty()
                            val lastName = from?.optString("last_name", "").orEmpty()
                            val senderName = listOf(firstName, lastName).filter { it.isNotBlank() }.joinToString(" ")
                                .ifBlank { "کاربر بله $chatId" }
                            if (cbId.isNotBlank() && chatId.isNotBlank()) {
                                val cbMsgText = cbMsg?.optString("text", "").orEmpty()
                                    .ifBlank { cbMsg?.optString("caption", "").orEmpty() }
                                callbacks.add(
                                    BaleCallbackQuery(
                                        id = cbId,
                                        updateId = updateId,
                                        chatId = chatId,
                                        senderName = senderName,
                                        senderUsername = from?.optString("username", "").orEmpty(),
                                        data = cbObj.optString("data", ""),
                                        messageId = cbMsg?.optLong("message_id", 0L) ?: 0L,
                                        messageText = cbMsgText
                                    )
                                )
                            }
                            continue
                        }

                        val rawChannelPost = update.optJSONObject("channel_post")
                        val rawEditedChannelPost = update.optJSONObject("edited_channel_post")
                        val isEditedPost = rawChannelPost == null && rawEditedChannelPost != null
                        val channelPostObj = rawChannelPost ?: rawEditedChannelPost
                        if (channelPostObj != null) {
                            val postChat = channelPostObj.optJSONObject("chat")
                            val postChatId = postChat?.opt("id")?.toString().orEmpty()
                            if (postChatId.isNotBlank()) {
                                val postText = channelPostObj.optString("text", "")
                                    .ifBlank { channelPostObj.optString("caption", "") }
                                val postPhotos = channelPostObj.optJSONArray("photo")
                                var postPhotoFileId: String? = null
                                if (postPhotos != null && postPhotos.length() > 0) {
                                    postPhotoFileId = postPhotos.optJSONObject(postPhotos.length() - 1)
                                        ?.optString("file_id", "")
                                        ?.takeIf { it.isNotBlank() }
                                }
                                val postPhotoPath = if (postPhotoFileId != null) {
                                    getFilePath(cleanToken, postPhotoFileId)
                                } else {
                                    null
                                }
                                channelPosts.add(
                                    BaleChannelPost(
                                        updateId = updateId,
                                        messageId = channelPostObj.optLong("message_id", 0L),
                                        chatId = postChatId,
                                        channelUsername = postChat?.optString("username", "").orEmpty(),
                                        channelTitle = postChat?.optString("title", "").orEmpty(),
                                        text = postText,
                                        photoFileId = postPhotoFileId,
                                        photoDownloadUrl = postPhotoPath,
                                        dateEpochSeconds = channelPostObj.optLong("date", 0L),
                                        isEdited = isEditedPost
                                    )
                                )
                            }
                            continue
                        }

                        val msg = update.optJSONObject("message")
                            ?: update.optJSONObject("edited_message")
                            ?: continue
                        val chat = msg.optJSONObject("chat") ?: continue
                        val from = msg.optJSONObject("from")
                        val chatId = chat.opt("id")?.toString().orEmpty()
                        if (chatId.isBlank()) continue

                        // Bale may deliver channel posts inside `message` with chat.type == "channel"
                        val chatType = chat.optString("type", "")
                        if (chatType.equals("channel", ignoreCase = true)) {
                            val postText = msg.optString("text", "")
                                .ifBlank { msg.optString("caption", "") }
                            val postPhotos = msg.optJSONArray("photo")
                            var postPhotoFileId: String? = null
                            if (postPhotos != null && postPhotos.length() > 0) {
                                postPhotoFileId = postPhotos.optJSONObject(postPhotos.length() - 1)
                                    ?.optString("file_id", "")
                                    ?.takeIf { it.isNotBlank() }
                            }
                            val postPhotoPath = if (postPhotoFileId != null) {
                                getFilePath(cleanToken, postPhotoFileId)
                            } else {
                                null
                            }
                            channelPosts.add(
                                BaleChannelPost(
                                    updateId = updateId,
                                    messageId = msg.optLong("message_id", 0L),
                                    chatId = chatId,
                                    channelUsername = chat.optString("username", ""),
                                    channelTitle = chat.optString("title", ""),
                                    text = postText,
                                    photoFileId = postPhotoFileId,
                                    photoDownloadUrl = postPhotoPath,
                                    dateEpochSeconds = msg.optLong("date", 0L)
                                )
                            )
                            continue
                        }

                        // Skip bot-authored messages to avoid self-reply loops
                        if (from?.optBoolean("is_bot", false) == true) continue

                        // Forward-to-import: Manager forwards old/new channel posts to the bot
                        // (supports both `forward_from_chat` and Bot API 7 `forward_origin` with type="channel").
                        val forwardOrigin = msg.optJSONObject("forward_origin")
                        val forwardOriginChat = if (
                            forwardOrigin != null &&
                            forwardOrigin.optString("type", "").equals("channel", ignoreCase = true)
                        ) {
                            forwardOrigin.optJSONObject("chat")
                        } else {
                            null
                        }
                        val forwardFromChat = msg.optJSONObject("forward_from_chat") ?: forwardOriginChat
                        val fwdType = forwardFromChat?.optString("type", "").orEmpty()
                        val fwdChatId = forwardFromChat?.opt("id")?.toString().orEmpty()
                        val isForwardedChannel = forwardFromChat != null && fwdChatId.isNotBlank() && (
                            fwdType.equals("channel", ignoreCase = true) ||
                                (fwdType.isBlank() && fwdChatId.startsWith("-"))
                            )
                        if (isForwardedChannel && forwardFromChat != null) {
                            val fwdText = msg.optString("text", "")
                                .ifBlank { msg.optString("caption", "") }
                            val fwdPhotos = msg.optJSONArray("photo")
                            var fwdPhotoFileId: String? = null
                            if (fwdPhotos != null && fwdPhotos.length() > 0) {
                                fwdPhotoFileId = fwdPhotos.optJSONObject(fwdPhotos.length() - 1)
                                    ?.optString("file_id", "")
                                    ?.takeIf { it.isNotBlank() }
                            }
                            val fwdPhotoPath = if (fwdPhotoFileId != null) {
                                getFilePath(cleanToken, fwdPhotoFileId)
                            } else {
                                null
                            }
                            val origMsgId = msg.optLong("forward_from_message_id", 0L)
                                .takeIf { it > 0L }
                                ?: forwardOrigin?.optLong("message_id", 0L)?.takeIf { it > 0L }
                                ?: msg.optLong("message_id", 0L)
                            val fwdSenderName = listOf(
                                from?.optString("first_name", "").orEmpty(),
                                from?.optString("last_name", "").orEmpty()
                            ).filter { it.isNotBlank() }.joinToString(" ").ifBlank { "مدیر" }
                            val postDate = msg.optLong("date", 0L)
                                .takeIf { it > 0L }
                                ?: msg.optLong("forward_date", 0L)
                                    .takeIf { it > 0L }
                                ?: forwardOrigin?.optLong("date", 0L) ?: 0L

                            channelPosts.add(
                                BaleChannelPost(
                                    updateId = updateId,
                                    messageId = origMsgId,
                                    chatId = fwdChatId,
                                    channelUsername = forwardFromChat.optString("username", ""),
                                    channelTitle = forwardFromChat.optString("title", ""),
                                    text = fwdText,
                                    photoFileId = fwdPhotoFileId,
                                    photoDownloadUrl = fwdPhotoPath,
                                    dateEpochSeconds = postDate,
                                    isEdited = false,
                                    isForwarded = true,
                                    forwardedByChatId = chatId,
                                    forwardedByName = fwdSenderName
                                )
                            )
                            continue
                        }

                        val firstName = from?.optString("first_name", "").orEmpty()
                        val lastName = from?.optString("last_name", "").orEmpty()
                        val senderName = listOf(firstName, lastName)
                            .filter { it.isNotBlank() }
                            .joinToString(" ")
                            .ifBlank { chat.optString("title", "کاربر بله $chatId") }
                        val username = from?.optString("username", "").orEmpty()

                        val text = msg.optString("text", "")
                            .ifBlank { msg.optString("caption", "") }

                        val photos = msg.optJSONArray("photo")
                        var bestPhotoFileId: String? = null
                        if (photos != null && photos.length() > 0) {
                            val lastPhoto = photos.optJSONObject(photos.length() - 1)
                            bestPhotoFileId = lastPhoto?.optString("file_id", "")?.takeIf { it.isNotBlank() }
                        }

                        val resolvedPhotoPath = if (bestPhotoFileId != null) {
                            getFilePath(cleanToken, bestPhotoFileId)
                        } else {
                            null
                        }

                        val voiceObj = msg.optJSONObject("voice") ?: msg.optJSONObject("audio")
                        val voiceFileId = voiceObj?.optString("file_id", "")?.takeIf { it.isNotBlank() }
                        val voiceDuration = voiceObj?.optInt("duration", 0) ?: 0
                        val resolvedVoicePath = if (voiceFileId != null) {
                            getFilePath(cleanToken, voiceFileId)
                        } else {
                            null
                        }

                        val fallbackText = when {
                            text.isNotBlank() -> text
                            voiceFileId != null -> "[پیام صوتی مشتری${if (voiceDuration > 0) " (${voiceDuration} ثانیه)" else ""}]"
                            bestPhotoFileId != null -> "[تصویر ارسال‌شده توسط مشتری]"
                            else -> ""
                        }

                        val extractedMentions = extractMentionEntities(
                            rawText = text,
                            entities = msg.optJSONArray("entities") ?: msg.optJSONArray("caption_entities")
                        )
                        val replyToFrom = msg.optJSONObject("reply_to_message")?.optJSONObject("from")
                        val isReplyToBot = replyToFrom?.optBoolean("is_bot", false) == true

                        messages.add(
                            IncomingBaleMessage(
                                updateId = updateId,
                                messageId = msg.optLong("message_id", 0L),
                                chatId = chatId,
                                senderName = senderName,
                                senderUsername = username,
                                text = fallbackText,
                                photoFileId = bestPhotoFileId,
                                photoDownloadUrl = resolvedPhotoPath,
                                voiceFileId = voiceFileId,
                                voiceDownloadUrl = resolvedVoicePath,
                                voiceDurationSec = voiceDuration,
                                dateEpochSeconds = msg.optLong("date", 0L),
                                chatType = chatType.ifBlank { "private" },
                                chatTitle = chat.optString("title", ""),
                                senderUserId = from?.opt("id")?.toString().orEmpty(),
                                mentions = extractedMentions,
                                isReplyToBot = isReplyToBot
                            )
                        )
                    }

                    BaleApiResult.Success(
                        BaleUpdatesBatch(
                            messages = messages.sortedByDescending { it.updateId },
                            callbackQueries = callbacks,
                            channelPosts = channelPosts.sortedByDescending { it.updateId },
                            myChatMemberUpdates = myChatMemberUpdates.sortedByDescending { it.updateId },
                            nextOffset = if (maxUpdateId > 0L) maxUpdateId + 1L else null
                        )
                    )
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            mapException("getUpdates", e)
        }
    }

    suspend fun getUpdates(
        token: String,
        offset: Long? = null,
        limit: Int = 25
    ): Result<List<IncomingBaleMessage>> =
        when (val batch = getUpdatesBatch(token, offset, limit)) {
            is BaleApiResult.Success -> Result.success(batch.data.messages)
            is BaleApiResult.Error -> batch.toKotlinResult()
        }

    private fun isReplyKeyboardMarkup(markup: JSONObject?): Boolean =
        markup != null && markup.has("keyboard") && !markup.has("inline_keyboard")

    private fun resolveEffectiveMarkup(
        chatId: String,
        rawMarkup: JSONObject?,
        forceReplyKeyboard: Boolean = false
    ): Pair<JSONObject?, Boolean> {
        val sanitized = BaleInlineKeyboards.sanitizeMarkupForFeatureFlags(rawMarkup) ?: return null to false
        if (isReplyKeyboardMarkup(sanitized)) {
            val shouldSend = forceReplyKeyboard || outboundGuard.shouldAttachReplyKeyboard(chatId, sanitized.toString())
            return if (shouldSend) sanitized to true else null to false
        }
        return sanitized to false
    }

    fun shouldAttachReplyKeyboard(chatId: String, markup: JSONObject?): Boolean {
        val sanitized = BaleInlineKeyboards.sanitizeMarkupForFeatureFlags(markup) ?: return false
        if (!isReplyKeyboardMarkup(sanitized)) return false
        return outboundGuard.shouldAttachReplyKeyboard(chatId, sanitized.toString())
    }

    fun invalidateReplyKeyboard(chatId: String) {
        outboundGuard.invalidateReplyKeyboard(chatId)
    }

    // --- 4. sendMessage & editMessageText (guarded by OutboundGuard) ---
    suspend fun editMessageText(
        token: String,
        chatId: String,
        messageId: Long,
        text: String,
        replyMarkup: JSONObject? = null
    ): Result<Long> = withContext(Dispatchers.IO) {
        try {
            val cleanToken = requireValidToken(token)
            require(chatId.isNotBlank()) { "شناسه چت (chat_id) خالی است." }
            require(messageId > 0L) { "شناسه پیام (message_id) برای ویرایش معتبر نیست." }
            val safeMarkup = BaleInlineKeyboards.sanitizeMarkupForFeatureFlags(replyMarkup)
            val body = JSONObject().apply {
                put("chat_id", chatId.trim())
                put("message_id", messageId)
                put("text", text)
                if (safeMarkup != null) put("reply_markup", safeMarkup)
            }
            when (val res = postJson(cleanToken, "editMessageText", body, allowRetryOnAmbiguousError = true)) {
                is BaleApiResult.Success -> {
                    val editedId = res.data.optJSONObject("result")?.optLong("message_id", messageId) ?: messageId
                    Result.success(editedId)
                }
                is BaleApiResult.Error -> {
                    // Bale/Telegram returns HTTP 400 "message is not modified" if text & markup are already identical
                    if (res.httpCode == 400 && res.userMessageFa.contains("not modified", ignoreCase = true)) {
                        Result.success(messageId)
                    } else {
                        res.toKotlinResult()
                    }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            mapException("editMessageText", e).toKotlinResult()
        }
    }

    suspend fun sendMessage(
        token: String,
        chatId: String,
        text: String,
        inlineButtonText: String? = null,
        inlineButtonUrl: String? = null,
        replyMarkup: JSONObject? = null,
        menuTag: String? = null,
        editMessageId: Long? = null,
        bypassDedupe: Boolean = false,
        forceReplyKeyboard: Boolean = false,
        allowOfflineQueue: Boolean = true
    ): Result<Long> = withContext(Dispatchers.IO) {
        try {
            val cleanToken = requireValidToken(token)
            val cleanChat = chatId.trim()
            require(cleanChat.isNotBlank()) { "شناسه چت (chat_id) خالی است." }
            val rawMarkup = replyMarkup ?: BaleInlineKeyboards.singleUrlButton(inlineButtonText, inlineButtonUrl)
            val (effectiveMarkup, sendingReplyKeyboard) = resolveEffectiveMarkup(cleanChat, rawMarkup, forceReplyKeyboard)
            val chunks = BaleMessageSplitter.split(text, MAX_MESSAGE_LENGTH)

            var lastMessageId = 0L
            for (index in chunks.indices) {
                val isLastChunk = index == chunks.lastIndex
                val chunkResult = sendSingleMessageChunk(
                    cleanToken = cleanToken,
                    cleanChat = cleanChat,
                    chunkText = chunks[index],
                    markup = if (isLastChunk) effectiveMarkup else null,
                    sendingReplyKeyboard = isLastChunk && sendingReplyKeyboard,
                    menuTag = if (isLastChunk) menuTag else null,
                    editMessageId = if (isLastChunk) editMessageId else null,
                    bypassDedupe = bypassDedupe,
                    allowOfflineQueue = allowOfflineQueue
                )
                if (chunkResult.isFailure) {
                    return@withContext chunkResult
                }
                lastMessageId = chunkResult.getOrDefault(lastMessageId)
            }
            Result.success(lastMessageId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            mapException("sendMessage", e).toKotlinResult()
        }
    }

    private suspend fun sendSingleMessageChunk(
        cleanToken: String,
        cleanChat: String,
        chunkText: String,
        markup: JSONObject?,
        sendingReplyKeyboard: Boolean,
        menuTag: String?,
        editMessageId: Long?,
        bypassDedupe: Boolean,
        allowOfflineQueue: Boolean = true
    ): Result<Long> {
        var guardKey: String? = null
        var committed = false
        return try {
            val channel = if (!menuTag.isNullOrBlank()) OutboundChannel.MENU else OutboundChannel.TEXT
            val fingerprint = "$chunkText|${markup?.toString().orEmpty()}"

            if (!bypassDedupe) {
                when (
                    val decision = outboundGuard.evaluate(
                        chatId = cleanChat,
                        channel = channel,
                        contentFingerprint = fingerprint,
                        menuTag = menuTag,
                        targetMenuMessageId = editMessageId
                    )
                ) {
                    is OutboundDecision.SkipDuplicate -> {
                        if (BuildConfig.DEBUG) Log.d(TAG, "OutboundGuard skipped duplicate $channel message")
                        return Result.success(decision.existingMessageId)
                    }
                    is OutboundDecision.EditExistingMenu -> {
                        guardKey = decision.key
                        val editRes = editMessageText(
                            token = cleanToken,
                            chatId = cleanChat,
                            messageId = decision.messageId,
                            text = chunkText,
                            replyMarkup = markup
                        )
                        if (editRes.isSuccess) {
                            val editedId = editRes.getOrDefault(decision.messageId)
                            outboundGuard.commitSuccess(decision.key, cleanChat, editedId, decision.menuTag)
                            committed = true
                            return Result.success(editedId)
                        }
                        // If existing menu message cannot be edited (e.g. deleted), fall through once to sendMessage
                    }
                    is OutboundDecision.AllowSend -> {
                        guardKey = decision.key
                    }
                }
            }

            val body = JSONObject().apply {
                put("chat_id", cleanChat)
                put("text", chunkText)
                if (markup != null) put("reply_markup", markup)
            }
            when (val res = postJson(cleanToken, "sendMessage", body, allowRetryOnAmbiguousError = false)) {
                is BaleApiResult.Success -> {
                    val msgId = res.data.optJSONObject("result")?.optLong("message_id", 0L) ?: 0L
                    guardKey?.let { outboundGuard.commitSuccess(it, cleanChat, msgId, menuTag) }
                    if (sendingReplyKeyboard && markup != null) {
                        outboundGuard.commitReplyKeyboardSent(cleanChat, markup.toString())
                    }
                    committed = true
                    Result.success(msgId)
                }
                is BaleApiResult.Error -> {
                    guardKey?.let { key ->
                        if (res.definitivelyNotSent) outboundGuard.releaseOnDefinitiveFailure(key)
                        else outboundGuard.commitUncertainSend(key)
                    }
                    committed = true
                    val enqueue = offlineQueueEnqueue
                    if (allowOfflineQueue && res.isRetryable && res.definitivelyNotSent && enqueue != null) {
                        runCatching {
                            enqueue.invoke(
                                cleanChat,
                                chunkText,
                                markup?.toString(),
                                menuTag,
                                res.userMessageFa
                            )
                        }
                    }
                    res.toKotlinResult()
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val mapped = mapException("sendMessage", e)
            guardKey?.let { key ->
                if (mapped.definitivelyNotSent) outboundGuard.releaseOnDefinitiveFailure(key)
                else outboundGuard.commitUncertainSend(key)
            }
            committed = true
            val enqueue = offlineQueueEnqueue
            if (allowOfflineQueue && mapped.isRetryable && mapped.definitivelyNotSent && enqueue != null) {
                runCatching {
                    enqueue.invoke(
                        cleanChat,
                        chunkText,
                        markup?.toString(),
                        menuTag,
                        mapped.userMessageFa
                    )
                }
            }
            mapped.toKotlinResult()
        } finally {
            if (!committed) {
                guardKey?.let { outboundGuard.releaseOnDefinitiveFailure(it) }
            }
        }
    }

    // --- 5. sendPhoto (URL, URI, and File — all guarded by OutboundGuard) ---
    suspend fun sendPhotoByUrl(
        token: String,
        chatId: String,
        photoUrl: String,
        caption: String = "",
        inlineButtonText: String? = null,
        inlineButtonUrl: String? = null,
        replyMarkup: JSONObject? = null
    ): Result<Long> = withContext(Dispatchers.IO) {
        var guardKey: String? = null
        var committed = false
        try {
            val cleanToken = requireValidToken(token)
            val cleanChat = chatId.trim()
            require(cleanChat.isNotBlank()) { "شناسه چت خالی است." }
            val markup = BaleInlineKeyboards.sanitizeMarkupForFeatureFlags(
                replyMarkup ?: BaleInlineKeyboards.singleUrlButton(inlineButtonText, inlineButtonUrl)
            )
            val fingerprint = "url:${photoUrl.trim()}|${caption.take(1024)}|${markup?.toString().orEmpty()}"

            when (val decision = outboundGuard.evaluate(cleanChat, OutboundChannel.PHOTO, fingerprint)) {
                is OutboundDecision.SkipDuplicate -> {
                    if (BuildConfig.DEBUG) Log.d(TAG, "OutboundGuard skipped duplicate photo URL")
                    return@withContext Result.success(decision.existingMessageId)
                }
                is OutboundDecision.AllowSend -> guardKey = decision.key
                is OutboundDecision.EditExistingMenu -> guardKey = decision.key
            }

            val body = JSONObject().apply {
                put("chat_id", cleanChat)
                put("photo", photoUrl.trim())
                if (caption.isNotBlank()) put("caption", caption.take(1024))
                if (markup != null) put("reply_markup", markup)
            }
            when (val res = postJson(cleanToken, "sendPhoto", body, allowRetryOnAmbiguousError = false)) {
                is BaleApiResult.Success -> {
                    val msgId = res.data.optJSONObject("result")?.optLong("message_id", 0L) ?: 0L
                    guardKey?.let { outboundGuard.commitSuccess(it, cleanChat, msgId) }
                    committed = true
                    Result.success(msgId)
                }
                is BaleApiResult.Error -> {
                    guardKey?.let { key ->
                        if (res.definitivelyNotSent) outboundGuard.releaseOnDefinitiveFailure(key)
                        else outboundGuard.commitUncertainSend(key)
                    }
                    committed = true
                    res.toKotlinResult()
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val mapped = mapException("sendPhotoByUrl", e)
            guardKey?.let { key ->
                if (mapped.definitivelyNotSent) outboundGuard.releaseOnDefinitiveFailure(key)
                else outboundGuard.commitUncertainSend(key)
            }
            committed = true
            mapped.toKotlinResult()
        } finally {
            if (!committed) {
                guardKey?.let { outboundGuard.releaseOnDefinitiveFailure(it) }
            }
        }
    }

    suspend fun sendPhotoByUri(
        context: Context,
        token: String,
        chatId: String,
        photoUri: Uri,
        caption: String = "",
        inlineButtonText: String? = null,
        inlineButtonUrl: String? = null,
        replyMarkup: JSONObject? = null
    ): Result<Long> = withContext(Dispatchers.IO) {
        var guardKey: String? = null
        var committed = false
        try {
            val cleanToken = requireValidToken(token)
            val cleanChat = chatId.trim()
            require(cleanChat.isNotBlank()) { "شناسه چت خالی است." }

            val bytes = context.contentResolver.openInputStream(photoUri)?.use { it.readBytes() }
                ?: throw IllegalStateException("خطا در خواندن فایل تصویر انتخاب‌شده")
            val mimeType = context.contentResolver.getType(photoUri) ?: "image/jpeg"
            val ext = if (mimeType.contains("png")) "png" else "jpg"
            val markup = BaleInlineKeyboards.sanitizeMarkupForFeatureFlags(
                replyMarkup ?: BaleInlineKeyboards.singleUrlButton(inlineButtonText, inlineButtonUrl)
            )
            val fingerprint = "bytes:${OutboundGuard.sha256Hex(bytes)}|${caption.take(1024)}|${markup?.toString().orEmpty()}"

            when (val decision = outboundGuard.evaluate(cleanChat, OutboundChannel.PHOTO, fingerprint)) {
                is OutboundDecision.SkipDuplicate -> {
                    if (BuildConfig.DEBUG) Log.d(TAG, "OutboundGuard skipped duplicate photo URI")
                    return@withContext Result.success(decision.existingMessageId)
                }
                is OutboundDecision.AllowSend -> guardKey = decision.key
                is OutboundDecision.EditExistingMenu -> guardKey = decision.key
            }

            val res = executeJsonWithRetry(allowRetryOnAmbiguousError = false) {
                val multipartBuilder = MultipartBody.Builder()
                    .setType(MultipartBody.FORM)
                    .addFormDataPart("chat_id", cleanChat)
                    .addFormDataPart("photo", "leather_photo.$ext", bytes.toRequestBody(mimeType.toMediaType()))
                if (caption.isNotBlank()) multipartBuilder.addFormDataPart("caption", caption.take(1024))
                if (markup != null) multipartBuilder.addFormDataPart("reply_markup", markup.toString())
                Request.Builder()
                    .url(apiUrl(cleanToken, "sendPhoto"))
                    .post(multipartBuilder.build())
                    .build()
            }
            when (res) {
                is BaleApiResult.Success -> {
                    val msgId = res.data.optJSONObject("result")?.optLong("message_id", 0L) ?: 0L
                    guardKey?.let { outboundGuard.commitSuccess(it, cleanChat, msgId) }
                    committed = true
                    Result.success(msgId)
                }
                is BaleApiResult.Error -> {
                    guardKey?.let { key ->
                        if (res.definitivelyNotSent) outboundGuard.releaseOnDefinitiveFailure(key)
                        else outboundGuard.commitUncertainSend(key)
                    }
                    committed = true
                    res.toKotlinResult()
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val mapped = mapException("sendPhotoByUri", e)
            guardKey?.let { key ->
                if (mapped.definitivelyNotSent) outboundGuard.releaseOnDefinitiveFailure(key)
                else outboundGuard.commitUncertainSend(key)
            }
            committed = true
            mapped.toKotlinResult()
        } finally {
            if (!committed) {
                guardKey?.let { outboundGuard.releaseOnDefinitiveFailure(it) }
            }
        }
    }

    suspend fun sendPhotoFile(
        token: String,
        chatId: String,
        photoFile: File,
        caption: String = "",
        inlineButtonText: String? = null,
        inlineButtonUrl: String? = null,
        replyMarkup: JSONObject? = null
    ): Result<Long> = withContext(Dispatchers.IO) {
        var guardKey: String? = null
        var committed = false
        try {
            val cleanToken = requireValidToken(token)
            val cleanChat = chatId.trim()
            require(cleanChat.isNotBlank()) { "شناسه چت یا کانال خالی است." }
            require(photoFile.exists() && photoFile.length() > 0L) { "فایل تصویر پوستر یافت نشد." }

            val bytes = photoFile.readBytes()
            val ext = photoFile.extension.lowercase().ifBlank { "png" }
            val mimeType = if (ext == "jpg" || ext == "jpeg") "image/jpeg" else "image/png"
            val markup = BaleInlineKeyboards.sanitizeMarkupForFeatureFlags(
                replyMarkup ?: BaleInlineKeyboards.singleUrlButton(inlineButtonText, inlineButtonUrl)
            )
            val fingerprint = "bytes:${OutboundGuard.sha256Hex(bytes)}|${caption.take(1024)}|${markup?.toString().orEmpty()}"

            when (val decision = outboundGuard.evaluate(cleanChat, OutboundChannel.PHOTO, fingerprint)) {
                is OutboundDecision.SkipDuplicate -> {
                    if (BuildConfig.DEBUG) Log.d(TAG, "OutboundGuard skipped duplicate photo file")
                    return@withContext Result.success(decision.existingMessageId)
                }
                is OutboundDecision.AllowSend -> guardKey = decision.key
                is OutboundDecision.EditExistingMenu -> guardKey = decision.key
            }

            val res = executeJsonWithRetry(allowRetryOnAmbiguousError = false) {
                val multipartBuilder = MultipartBody.Builder()
                    .setType(MultipartBody.FORM)
                    .addFormDataPart("chat_id", cleanChat)
                    .addFormDataPart("photo", "charmyar_poster.$ext", bytes.toRequestBody(mimeType.toMediaType()))
                if (caption.isNotBlank()) multipartBuilder.addFormDataPart("caption", caption.take(1024))
                if (markup != null) multipartBuilder.addFormDataPart("reply_markup", markup.toString())
                Request.Builder()
                    .url(apiUrl(cleanToken, "sendPhoto"))
                    .post(multipartBuilder.build())
                    .build()
            }
            when (res) {
                is BaleApiResult.Success -> {
                    val msgId = res.data.optJSONObject("result")?.optLong("message_id", 0L) ?: 0L
                    guardKey?.let { outboundGuard.commitSuccess(it, cleanChat, msgId) }
                    committed = true
                    Result.success(msgId)
                }
                is BaleApiResult.Error -> {
                    guardKey?.let { key ->
                        if (res.definitivelyNotSent) outboundGuard.releaseOnDefinitiveFailure(key)
                        else outboundGuard.commitUncertainSend(key)
                    }
                    committed = true
                    res.toKotlinResult()
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val mapped = mapException("sendPhotoFile", e)
            guardKey?.let { key ->
                if (mapped.definitivelyNotSent) outboundGuard.releaseOnDefinitiveFailure(key)
                else outboundGuard.commitUncertainSend(key)
            }
            committed = true
            mapped.toKotlinResult()
        } finally {
            if (!committed) {
                guardKey?.let { outboundGuard.releaseOnDefinitiveFailure(it) }
            }
        }
    }

    // --- 6. sendVoice & sendAudio (all guarded by OutboundGuard; sendVoiceFile NEVER sends both) ---
    suspend fun sendVoice(
        token: String,
        chatId: String,
        audioFile: File,
        caption: String = "",
        inlineButtonText: String? = null,
        inlineButtonUrl: String? = null,
        replyMarkup: JSONObject? = null
    ): Result<Long> = uploadAudioMultipartTyped(
        token = token,
        chatId = chatId,
        audioFile = audioFile,
        method = "sendVoice",
        fieldName = "voice",
        channel = OutboundChannel.VOICE,
        caption = caption,
        replyMarkup = replyMarkup ?: BaleInlineKeyboards.singleUrlButton(inlineButtonText, inlineButtonUrl)
    ).toKotlinResult()

    suspend fun sendAudio(
        token: String,
        chatId: String,
        audioFile: File,
        caption: String = "",
        inlineButtonText: String? = null,
        inlineButtonUrl: String? = null,
        replyMarkup: JSONObject? = null
    ): Result<Long> = uploadAudioMultipartTyped(
        token = token,
        chatId = chatId,
        audioFile = audioFile,
        method = "sendAudio",
        fieldName = "audio",
        channel = OutboundChannel.AUDIO,
        caption = caption,
        replyMarkup = replyMarkup ?: BaleInlineKeyboards.singleUrlButton(inlineButtonText, inlineButtonUrl)
    ).toKotlinResult()

    /**
     * Sends a voice file using `sendVoice`.
     * ONLY falls back to `sendAudio` when Bale explicitly confirms `sendVoice` was NOT delivered
     * (structured HTTP 400/415 format rejection). On timeout, 5xx, network drop, 401/403/429,
     * never attempts `sendAudio` so BOTH voice and audio are NEVER sent to the customer.
     */
    suspend fun sendVoiceFile(
        token: String,
        chatId: String,
        audioFile: File,
        caption: String = "",
        inlineButtonText: String? = null,
        inlineButtonUrl: String? = null,
        replyMarkup: JSONObject? = null
    ): Result<Long> {
        val markup = replyMarkup ?: BaleInlineKeyboards.singleUrlButton(inlineButtonText, inlineButtonUrl)
        val voiceRes = uploadAudioMultipartTyped(
            token = token,
            chatId = chatId,
            audioFile = audioFile,
            method = "sendVoice",
            fieldName = "voice",
            channel = OutboundChannel.VOICE,
            caption = caption,
            replyMarkup = markup
        )
        return when (voiceRes) {
            is BaleApiResult.Success -> Result.success(voiceRes.data)
            is BaleApiResult.Error -> {
                val safeToFallback = voiceRes.definitivelyNotSent &&
                    (voiceRes.httpCode == 400 || voiceRes.httpCode == 415)
                if (!safeToFallback) {
                    if (BuildConfig.DEBUG) {
                        Log.w(
                            TAG,
                            "sendVoice failed (code=${voiceRes.httpCode}, notSent=${voiceRes.definitivelyNotSent}); skipping sendAudio to prevent duplicate"
                        )
                    }
                    voiceRes.toKotlinResult()
                } else {
                    if (BuildConfig.DEBUG) {
                        Log.w(TAG, "sendVoice definitively rejected (${voiceRes.httpCode}); trying sendAudio once")
                    }
                    uploadAudioMultipartTyped(
                        token = token,
                        chatId = chatId,
                        audioFile = audioFile,
                        method = "sendAudio",
                        fieldName = "audio",
                        channel = OutboundChannel.AUDIO,
                        caption = caption,
                        replyMarkup = markup
                    ).toKotlinResult()
                }
            }
        }
    }

    private suspend fun uploadAudioMultipartTyped(
        token: String,
        chatId: String,
        audioFile: File,
        method: String,
        fieldName: String,
        channel: OutboundChannel,
        caption: String,
        replyMarkup: JSONObject?
    ): BaleApiResult<Long> = withContext(Dispatchers.IO) {
        var guardKey: String? = null
        var committed = false
        try {
            val cleanToken = requireValidToken(token)
            val cleanChat = chatId.trim()
            require(cleanChat.isNotBlank()) { "شناسه چت خالی است." }
            require(audioFile.exists() && audioFile.length() > 0L) { "فایل صوتی یافت نشد یا خالی است." }

            val bytes = audioFile.readBytes()
            val ext = audioFile.extension.lowercase().ifBlank { "m4a" }
            val mimeType = when (ext) {
                "wav" -> "audio/wav"
                "ogg", "oga" -> "audio/ogg"
                "mp3" -> "audio/mpeg"
                else -> "audio/mp4"
            }

            val (effectiveMarkup, sendingReplyKeyboard) = resolveEffectiveMarkup(cleanChat, replyMarkup)
            val fingerprint = "bytes:${OutboundGuard.sha256Hex(bytes)}|${caption.take(1024)}|${effectiveMarkup?.toString().orEmpty()}"
            when (val decision = outboundGuard.evaluate(cleanChat, channel, fingerprint)) {
                is OutboundDecision.SkipDuplicate -> {
                    if (BuildConfig.DEBUG) Log.d(TAG, "OutboundGuard skipped duplicate $method")
                    return@withContext BaleApiResult.Success(decision.existingMessageId)
                }
                is OutboundDecision.AllowSend -> guardKey = decision.key
                is OutboundDecision.EditExistingMenu -> guardKey = decision.key
            }

            val res = executeJsonWithRetry(allowRetryOnAmbiguousError = false) {
                val multipart = MultipartBody.Builder()
                    .setType(MultipartBody.FORM)
                    .addFormDataPart("chat_id", cleanChat)
                    .addFormDataPart(fieldName, "charmyar_voice.$ext", bytes.toRequestBody(mimeType.toMediaType()))
                if (caption.isNotBlank()) multipart.addFormDataPart("caption", caption.take(1024))
                if (effectiveMarkup != null) multipart.addFormDataPart("reply_markup", effectiveMarkup.toString())
                Request.Builder()
                    .url(apiUrl(cleanToken, method))
                    .post(multipart.build())
                    .build()
            }
            when (res) {
                is BaleApiResult.Success -> {
                    val msgId = res.data.optJSONObject("result")?.optLong("message_id", 0L) ?: 0L
                    guardKey?.let { outboundGuard.commitSuccess(it, cleanChat, msgId) }
                    if (sendingReplyKeyboard && effectiveMarkup != null) {
                        outboundGuard.commitReplyKeyboardSent(cleanChat, effectiveMarkup.toString())
                    }
                    committed = true
                    BaleApiResult.Success(msgId)
                }
                is BaleApiResult.Error -> {
                    guardKey?.let { key ->
                        if (res.definitivelyNotSent) outboundGuard.releaseOnDefinitiveFailure(key)
                        else outboundGuard.commitUncertainSend(key)
                    }
                    committed = true
                    res
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val mapped = mapException(method, e)
            guardKey?.let { key ->
                if (mapped.definitivelyNotSent) outboundGuard.releaseOnDefinitiveFailure(key)
                else outboundGuard.commitUncertainSend(key)
            }
            committed = true
            mapped
        } finally {
            if (!committed) {
                guardKey?.let { outboundGuard.releaseOnDefinitiveFailure(it) }
            }
        }
    }

    // --- 7. sendInvoice ---
    suspend fun sendInvoice(
        token: String,
        chatId: String,
        title: String,
        description: String,
        payload: String,
        providerToken: String,
        amountToman: Long
    ): Result<Long> = withContext(Dispatchers.IO) {
        try {
            val cleanToken = requireValidToken(token)
            require(chatId.isNotBlank()) { "شناسه چت مشتری خالی است." }
            require(providerToken.isNotBlank()) { "توکن درگاه پرداخت بله (provider_token) در تنظیمات ثبت نشده است." }
            val amountRial = amountToman * 10L
            val prices = JSONArray().put(
                JSONObject()
                    .put("label", title.take(64))
                    .put("amount", amountRial)
            )
            val body = JSONObject().apply {
                put("chat_id", chatId.trim())
                put("title", title.take(64))
                put("description", description.ifBlank { "فاکتور خرید محصول چرم طبیعی" }.take(255))
                put("payload", payload.take(128))
                put("provider_token", providerToken.trim())
                put("prices", prices)
            }
            when (val res = postJson(cleanToken, "sendInvoice", body)) {
                is BaleApiResult.Success -> Result.success(res.data.optJSONObject("result")?.optLong("message_id", 0L) ?: 0L)
                is BaleApiResult.Error -> res.toKotlinResult()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            mapException("sendInvoice", e).toKotlinResult()
        }
    }

    // --- 8. answerCallbackQuery ---
    suspend fun answerCallbackQuery(
        token: String,
        callbackQueryId: String,
        text: String = "",
        showAlert: Boolean = false
    ): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            val cleanToken = requireValidToken(token)
            require(callbackQueryId.isNotBlank()) { "شناسه callback_query_id خالی است." }
            val body = JSONObject().apply {
                put("callback_query_id", callbackQueryId.trim())
                if (text.isNotBlank()) put("text", text.take(200))
                if (showAlert) put("show_alert", true)
            }
            when (val res = postJson(cleanToken, "answerCallbackQuery", body)) {
                is BaleApiResult.Success -> Result.success(Unit)
                is BaleApiResult.Error -> res.toKotlinResult()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            mapException("answerCallbackQuery", e).toKotlinResult()
        }
    }

    // --- 9. Bot Profile Management: setMyCommands / Name / Description / ShortDescription ---
    suspend fun setMyCommands(
        token: String,
        commands: List<BaleBotCommandSpec>
    ): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            val cleanToken = requireValidToken(token)
            val arr = JSONArray()
            commands.forEach { cmd ->
                arr.put(
                    JSONObject()
                        .put("command", cmd.command)
                        .put("description", cmd.description)
                )
            }
            when (val res = postJson(cleanToken, "setMyCommands", JSONObject().put("commands", arr))) {
                is BaleApiResult.Success -> Result.success(Unit)
                is BaleApiResult.Error -> res.toKotlinResult()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            mapException("setMyCommands", e).toKotlinResult()
        }
    }

    /**
     * Stage 11: Gated behind [com.example.util.FeatureFlags.MINI_APP_ENABLED].
     * When false, does NOT call `setChatMenuButton` or attach any Mini App `web_app` menu button.
     */
    suspend fun setChatMenuButton(
        token: String,
        chatId: String? = null,
        miniAppText: String = "فروشگاه",
        miniAppUrl: String = ""
    ): Result<Boolean> = withContext(Dispatchers.IO) {
        if (!com.example.util.FeatureFlags.MINI_APP_ENABLED) {
            return@withContext Result.success(false)
        }
        try {
            val cleanToken = requireValidToken(token)
            val cleanUrl = com.example.finance.PaymentUrlNormalizer.normalize(miniAppUrl)
                ?: return@withContext Result.success(false)
            val menuButton = JSONObject().apply {
                put("type", "web_app")
                put("text", miniAppText.trim().ifBlank { "فروشگاه" }.take(32))
                put("web_app", JSONObject().put("url", cleanUrl))
            }
            val body = JSONObject().apply {
                if (!chatId.isNullOrBlank()) put("chat_id", chatId.trim())
                put("menu_button", menuButton)
            }
            when (val res = postJson(cleanToken, "setChatMenuButton", body)) {
                is BaleApiResult.Success -> Result.success(true)
                is BaleApiResult.Error -> res.toKotlinResult()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            mapException("setChatMenuButton", e).toKotlinResult()
        }
    }

    suspend fun setMyName(token: String, name: String): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            val cleanToken = requireValidToken(token)
            val body = JSONObject().put("name", name.trim().take(64))
            when (val res = postJson(cleanToken, "setMyName", body)) {
                is BaleApiResult.Success -> Result.success(Unit)
                is BaleApiResult.Error -> res.toKotlinResult()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            mapException("setMyName", e).toKotlinResult()
        }
    }

    suspend fun setMyDescription(token: String, description: String): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            val cleanToken = requireValidToken(token)
            val body = JSONObject().put("description", description.trim().take(512))
            when (val res = postJson(cleanToken, "setMyDescription", body)) {
                is BaleApiResult.Success -> Result.success(Unit)
                is BaleApiResult.Error -> res.toKotlinResult()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            mapException("setMyDescription", e).toKotlinResult()
        }
    }

    suspend fun setMyShortDescription(token: String, shortDescription: String): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            val cleanToken = requireValidToken(token)
            val body = JSONObject().put("short_description", shortDescription.trim().take(120))
            when (val res = postJson(cleanToken, "setMyShortDescription", body)) {
                is BaleApiResult.Success -> Result.success(Unit)
                is BaleApiResult.Error -> res.toKotlinResult()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            mapException("setMyShortDescription", e).toKotlinResult()
        }
    }

    // --- 10. getChat & getChatMembersCount ---
    suspend fun getChat(token: String, chatId: String): Result<BaleChatInfo> = withContext(Dispatchers.IO) {
        try {
            val cleanToken = requireValidToken(token)
            require(chatId.isNotBlank()) { "شناسه چت یا کانال خالی است." }
            val body = JSONObject().put("chat_id", chatId.trim())
            when (val res = postJson(cleanToken, "getChat", body)) {
                is BaleApiResult.Success -> {
                    val obj = res.data.getJSONObject("result")
                    Result.success(
                        BaleChatInfo(
                            id = obj.opt("id")?.toString().orEmpty(),
                            type = obj.optString("type", ""),
                            title = obj.optString("title", ""),
                            username = obj.optString("username", ""),
                            firstName = obj.optString("first_name", ""),
                            lastName = obj.optString("last_name", ""),
                            description = obj.optString("description", "")
                        )
                    )
                }
                is BaleApiResult.Error -> res.toKotlinResult()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            mapException("getChat", e).toKotlinResult()
        }
    }

    suspend fun getChatMembersCount(token: String, chatId: String): Result<Int> = withContext(Dispatchers.IO) {
        try {
            val cleanToken = requireValidToken(token)
            require(chatId.isNotBlank()) { "شناسه چت یا کانال خالی است." }
            val body = JSONObject().put("chat_id", chatId.trim())
            when (val res = postJson(cleanToken, "getChatMembersCount", body)) {
                is BaleApiResult.Success -> Result.success(res.data.optInt("result", 0))
                is BaleApiResult.Error -> res.toKotlinResult()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            mapException("getChatMembersCount", e).toKotlinResult()
        }
    }

    // --- 11. Webhooks ---
    suspend fun getWebhookInfo(token: String): Result<BaleWebhookStatus> = withContext(Dispatchers.IO) {
        try {
            val cleanToken = requireValidToken(token)
            when (val res = getJson(cleanToken, "getWebhookInfo")) {
                is BaleApiResult.Success -> {
                    val result = res.data.optJSONObject("result")
                    Result.success(
                        BaleWebhookStatus(
                            url = result?.optString("url", "").orEmpty(),
                            pendingUpdateCount = result?.optInt("pending_update_count", 0) ?: 0
                        )
                    )
                }
                is BaleApiResult.Error -> res.toKotlinResult()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            mapException("getWebhookInfo", e).toKotlinResult()
        }
    }

    suspend fun setWebhook(token: String, url: String): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            val cleanToken = requireValidToken(token)
            val body = JSONObject()
                .put("url", url.trim())
                .put("allowed_updates", JSONArray(ALLOWED_UPDATES))
            when (val res = postJson(cleanToken, "setWebhook", body)) {
                is BaleApiResult.Success -> Result.success(Unit)
                is BaleApiResult.Error -> res.toKotlinResult()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            mapException("setWebhook", e).toKotlinResult()
        }
    }

    suspend fun deleteWebhook(token: String): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            val cleanToken = requireValidToken(token)
            when (val res = postJson(cleanToken, "deleteWebhook", JSONObject())) {
                is BaleApiResult.Success -> Result.success(Unit)
                is BaleApiResult.Error -> res.toKotlinResult()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            mapException("deleteWebhook", e).toKotlinResult()
        }
    }

    /** Stage 9: Checks the bot's membership status in a channel via `getChatMember`. */
    suspend fun getChatMemberStatus(
        token: String,
        chatId: String,
        userId: Long
    ): Result<Pair<String, Boolean?>> = withContext(Dispatchers.IO) {
        try {
            val cleanToken = requireValidToken(token)
            val body = JSONObject()
                .put("chat_id", chatId.trim())
                .put("user_id", userId)
            when (val res = postJson(cleanToken, "getChatMember", body)) {
                is BaleApiResult.Success -> {
                    val result = res.data.optJSONObject("result")
                    val status = result?.optString("status", "").orEmpty().lowercase()
                    val canPost = if (result != null && result.has("can_post_messages")) {
                        result.optBoolean("can_post_messages", false)
                    } else null
                    Result.success(status to canPost)
                }
                is BaleApiResult.Error -> res.toKotlinResult()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            mapException("getChatMember", e).toKotlinResult()
        }
    }

    /** Stage 9: Fallback admin check via `getChatAdministrators`. */
    suspend fun getChatAdministratorIds(token: String, chatId: String): Result<Set<Long>> = withContext(Dispatchers.IO) {
        try {
            val cleanToken = requireValidToken(token)
            val body = JSONObject().put("chat_id", chatId.trim())
            when (val res = postJson(cleanToken, "getChatAdministrators", body)) {
                is BaleApiResult.Success -> {
                    val arr = res.data.optJSONArray("result") ?: JSONArray()
                    val ids = LinkedHashSet<Long>()
                    for (i in 0 until arr.length()) {
                        val uid = arr.optJSONObject(i)?.optJSONObject("user")?.optLong("id", 0L) ?: 0L
                        if (uid > 0L) ids.add(uid)
                    }
                    Result.success(ids)
                }
                is BaleApiResult.Error -> res.toKotlinResult()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            mapException("getChatAdministrators", e).toKotlinResult()
        }
    }

    /**
     * Stage 9: Verifies whether the bot is an administrator in a Bale channel.
     * Combines `getMe`, `getChat`, `getChatMember`, and `getChatAdministrators` fallback.
     */
    suspend fun checkBotAdminInChannel(
        token: String,
        channelIdOrUsername: String
    ): Result<ChannelAdminCheckResult> = withContext(Dispatchers.IO) {
        val cleanQuery = com.example.ai.ChannelProductAiExtractor.normalizeChannelIdentifierForApi(channelIdOrUsername)
        if (cleanQuery.isBlank()) {
            return@withContext Result.failure(IllegalArgumentException("شناسه یا آیدی کانال خالی است."))
        }
        val botProfile = getMe(token).getOrElse { return@withContext Result.failure(it) }
        val chatInfo = getChat(token, cleanQuery).getOrElse { err ->
            return@withContext Result.success(
                ChannelAdminCheckResult(
                    channelQuery = cleanQuery,
                    isBotAdmin = false,
                    detailFa = "دسترسی به کانال «$cleanQuery» ممکن نیست: ${SecretMasker.safeMessage(err)}"
                )
            )
        }
        val resolvedId = chatInfo.id.ifBlank { cleanQuery }
        val memberCheck = getChatMemberStatus(token, resolvedId, botProfile.id).getOrNull()
        if (memberCheck != null && memberCheck.first.isNotBlank()) {
            val isAdmin = memberCheck.first == "administrator" || memberCheck.first == "creator"
            return@withContext Result.success(
                ChannelAdminCheckResult(
                    channelQuery = cleanQuery,
                    chatId = resolvedId,
                    channelTitle = chatInfo.title,
                    channelUsername = chatInfo.username,
                    isBotAdmin = isAdmin,
                    memberStatus = memberCheck.first,
                    canPostMessages = memberCheck.second,
                    detailFa = if (isAdmin) {
                        "ربات با نقش «${memberCheck.first}» ادمین کانال «${chatInfo.title.ifBlank { cleanQuery }}» است و پست‌ها دریافت می‌شوند."
                    } else {
                        "ربات در کانال «${chatInfo.title.ifBlank { cleanQuery }}» ادمین نیست (نقش فعلی: ${memberCheck.first}). لطفاً ربات را ادمین کانال کنید."
                    }
                )
            )
        }
        val admins = getChatAdministratorIds(token, resolvedId).getOrNull()
        if (admins != null) {
            val isAdmin = botProfile.id in admins
            return@withContext Result.success(
                ChannelAdminCheckResult(
                    channelQuery = cleanQuery,
                    chatId = resolvedId,
                    channelTitle = chatInfo.title,
                    channelUsername = chatInfo.username,
                    isBotAdmin = isAdmin,
                    memberStatus = if (isAdmin) "administrator" else "member",
                    detailFa = if (isAdmin) {
                        "ربات در لیست ادمین‌های کانال «${chatInfo.title.ifBlank { cleanQuery }}» تأیید شد."
                    } else {
                        "ربات در لیست ادمین‌های کانال «${chatInfo.title.ifBlank { cleanQuery }}» نبود؛ برای دریافت channel_post آن را ادمین کنید."
                    }
                )
            )
        }
        Result.success(
            ChannelAdminCheckResult(
                channelQuery = cleanQuery,
                chatId = resolvedId,
                channelTitle = chatInfo.title,
                channelUsername = chatInfo.username,
                isBotAdmin = null,
                detailFa = "کانال «${chatInfo.title.ifBlank { cleanQuery }}» پیدا شد، اما وضعیت ادمین بودن از API برنگشت. مطمئن شوید ربات ادمین کانال است."
            )
        )
    }

    companion object {
        const val MAX_MESSAGE_LENGTH: Int = BaleMessageSplitter.MAX_MESSAGE_LENGTH
        const val DEFAULT_LONG_POLL_TIMEOUT_SECONDS: Int = 20
        const val MAX_LONG_POLL_TIMEOUT_SECONDS: Int = 50
        const val LONG_POLL_READ_TIMEOUT_BUFFER_SECONDS: Int = 15

        val ALLOWED_UPDATES: List<String> = listOf(
            "message",
            "edited_message",
            "channel_post",
            "edited_channel_post",
            "callback_query",
            "my_chat_member"
        )

        internal fun extractMentionEntities(rawText: String, entities: JSONArray?): List<String> {
            val found = LinkedHashSet<String>()
            if (entities != null && rawText.isNotEmpty()) {
                for (i in 0 until entities.length()) {
                    val ent = entities.optJSONObject(i) ?: continue
                    val type = ent.optString("type", "")
                    if (type.equals("mention", ignoreCase = true) || type.equals("bot_command", ignoreCase = true)) {
                        val offset = ent.optInt("offset", -1)
                        val length = ent.optInt("length", 0)
                        if (offset >= 0 && length > 0 && offset + length <= rawText.length) {
                            val slice = rawText.substring(offset, offset + length).trim()
                            if (slice.startsWith("@")) {
                                found.add(slice)
                            } else if (slice.contains("@")) {
                                val afterAt = "@" + slice.substringAfter("@").trim()
                                if (afterAt.length > 1) found.add(afterAt)
                            }
                        }
                    }
                }
            }
            if (rawText.contains("@")) {
                Regex("@[A-Za-z0-9_]{3,64}").findAll(rawText).forEach { m ->
                    found.add(m.value)
                }
            }
            return found.toList()
        }

        fun resolveLongPollReadTimeoutMs(
            timeoutSeconds: Int,
            baseReadTimeoutMs: Long = 30_000L
        ): Long {
            val safeTimeout = timeoutSeconds.coerceIn(0, MAX_LONG_POLL_TIMEOUT_SECONDS)
            val neededMs = (safeTimeout.toLong() + LONG_POLL_READ_TIMEOUT_BUFFER_SECONDS) * 1_000L
            return maxOf(baseReadTimeoutMs, neededMs)
        }

        fun defaultOkHttpClient(
            loggingInterceptor: MaskedBaleLoggingInterceptor = MaskedBaleLoggingInterceptor()
        ): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .addInterceptor(loggingInterceptor)
            .build()
    }
}
