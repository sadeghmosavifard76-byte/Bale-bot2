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
import com.example.data.model.IncomingBaleMessage
import com.example.util.BaleTokenValidator
import com.example.util.SecretMasker
import com.example.util.TokenValidationResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit

private const val TAG = "BaleBotService"
private const val DEFAULT_BALE_BASE_URL = "https://tapi.bale.ai"
private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
private const val MAX_RETRY_ATTEMPTS = 2
private const val INITIAL_BACKOFF_MS = 400L

class BaleBotService(
    private val baseUrl: String = DEFAULT_BALE_BASE_URL,
    private val retryBackoffBaseMs: Long = INITIAL_BACKOFF_MS,
    private val client: OkHttpClient = defaultOkHttpClient()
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
        retryAfterSeconds: Int? = null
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
        return BaleApiResult.Error(
            httpCode = code,
            userMessageFa = message,
            isRetryable = retryable,
            retryAfterSeconds = retryAfterSeconds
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
            is IOException -> "خطای شبکه هنگام ارتباط با سرور بله: ${SecretMasker.safeMessage(e, "قطع ارتباط")}"
            else -> SecretMasker.safeMessage(e, "خطا در ارتباط با سرور بله")
        }
        if (BuildConfig.DEBUG) {
            Log.e(TAG, "$method failed: $safeMessage")
        }
        val retryable = e is IOException
        return BaleApiResult.Error(userMessageFa = safeMessage, isRetryable = retryable)
    }

    private suspend fun executeJsonWithRetry(
        requestFactory: () -> Request
    ): BaleApiResult<JSONObject> {
        var attempt = 0
        var lastError: BaleApiResult.Error? = null

        while (attempt <= MAX_RETRY_ATTEMPTS) {
            var retryAfterOverrideMs: Long? = null
            try {
                val response = client.newCall(requestFactory()).execute()
                response.use { res ->
                    val raw = res.body?.string().orEmpty()
                    val headerRetryAfter = res.header("Retry-After")
                    if (raw.isBlank()) {
                        val retrySec = extractRetryAfterSeconds(headerRetryAfter, null)
                        val err = mapHttpError(res.code, "پاسخ خالی از سرور بله", retrySec)
                        if (!err.isRetryable || attempt == MAX_RETRY_ATTEMPTS) return err
                        retryAfterOverrideMs = retrySec?.let { it * 1000L }
                        lastError = err
                    } else {
                        val json = runCatching { JSONObject(raw) }.getOrNull()
                        if (json == null) {
                            val retrySec = extractRetryAfterSeconds(headerRetryAfter, null)
                            val err = mapHttpError(res.code, "ساختار پاسخ سرور بله نامعتبر است", retrySec)
                            if (!err.isRetryable || attempt == MAX_RETRY_ATTEMPTS) return err
                            retryAfterOverrideMs = retrySec?.let { it * 1000L }
                            lastError = err
                        } else if (!json.optBoolean("ok", false)) {
                            val desc = json.optString("description", "")
                            val retrySec = extractRetryAfterSeconds(headerRetryAfter, json)
                            val err = mapHttpError(res.code, desc, retrySec)
                            if (!err.isRetryable || attempt == MAX_RETRY_ATTEMPTS) return err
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
                if (!err.isRetryable || attempt == MAX_RETRY_ATTEMPTS) return err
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

    private suspend fun postJson(cleanToken: String, method: String, body: JSONObject): BaleApiResult<JSONObject> =
        executeJsonWithRetry {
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

    // --- 2. getFile & downloadFileBytes ---
    suspend fun getFileDownloadUrl(token: String, fileId: String): String? = withContext(Dispatchers.IO) {
        try {
            val cleanToken = requireValidToken(token)
            val payload = JSONObject().put("file_id", fileId.trim())
            when (val res = postJson(cleanToken, "getFile", payload)) {
                is BaleApiResult.Success -> {
                    val path = res.data.optJSONObject("result")?.optString("file_path", "").orEmpty()
                    if (path.isNotBlank()) fileUrl(cleanToken, path) else null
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

    suspend fun downloadFileBytes(token: String, fileId: String, maxBytes: Int = 12 * 1024 * 1024): BaleApiResult<ByteArray> =
        withContext(Dispatchers.IO) {
            try {
                val url = getFileDownloadUrl(token, fileId)
                    ?: return@withContext BaleApiResult.Error(userMessageFa = "مسیر فایل در سرور بله یافت نشد.")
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
                mapException("downloadFileBytes", e)
            }
        }

    // --- 3. getUpdates (supports messages + callback_query + saved offset) ---
    suspend fun getUpdatesBatch(
        token: String,
        offset: Long? = null,
        limit: Int = 25
    ): BaleApiResult<BaleUpdatesBatch> = withContext(Dispatchers.IO) {
        try {
            val cleanToken = requireValidToken(token)
            val body = JSONObject().apply {
                if (offset != null && offset > 0L) put("offset", offset)
                put("limit", limit.coerceIn(1, 100))
            }
            when (val res = postJson(cleanToken, "getUpdates", body)) {
                is BaleApiResult.Error -> res
                is BaleApiResult.Success -> {
                    val array = res.data.optJSONArray("result") ?: JSONArray()
                    val messages = mutableListOf<IncomingBaleMessage>()
                    val callbacks = mutableListOf<BaleCallbackQuery>()
                    val channelPosts = mutableListOf<BaleChannelPost>()
                    var maxUpdateId = 0L

                    for (i in 0 until array.length()) {
                        val update = array.optJSONObject(i) ?: continue
                        val updateId = update.optLong("update_id", 0L)
                        if (updateId > maxUpdateId) maxUpdateId = updateId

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

                        val channelPostObj = update.optJSONObject("channel_post")
                            ?: update.optJSONObject("edited_channel_post")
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
                                val postPhotoUrl = if (postPhotoFileId != null) {
                                    getFileDownloadUrl(cleanToken, postPhotoFileId)
                                } else {
                                    null
                                }
                                if (postText.isNotBlank() || postPhotoFileId != null) {
                                    channelPosts.add(
                                        BaleChannelPost(
                                            updateId = updateId,
                                            messageId = channelPostObj.optLong("message_id", 0L),
                                            chatId = postChatId,
                                            channelUsername = postChat?.optString("username", "").orEmpty(),
                                            channelTitle = postChat?.optString("title", "").orEmpty(),
                                            text = postText,
                                            photoFileId = postPhotoFileId,
                                            photoDownloadUrl = postPhotoUrl,
                                            dateEpochSeconds = channelPostObj.optLong("date", 0L)
                                        )
                                    )
                                }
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
                            val postPhotoUrl = if (postPhotoFileId != null) {
                                getFileDownloadUrl(cleanToken, postPhotoFileId)
                            } else {
                                null
                            }
                            if (postText.isNotBlank() || postPhotoFileId != null) {
                                channelPosts.add(
                                    BaleChannelPost(
                                        updateId = updateId,
                                        messageId = msg.optLong("message_id", 0L),
                                        chatId = chatId,
                                        channelUsername = chat.optString("username", ""),
                                        channelTitle = chat.optString("title", ""),
                                        text = postText,
                                        photoFileId = postPhotoFileId,
                                        photoDownloadUrl = postPhotoUrl,
                                        dateEpochSeconds = msg.optLong("date", 0L)
                                    )
                                )
                            }
                            continue
                        }

                        // Skip bot-authored messages to avoid self-reply loops
                        if (from?.optBoolean("is_bot", false) == true) continue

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

                        val resolvedPhotoUrl = if (bestPhotoFileId != null) {
                            getFileDownloadUrl(cleanToken, bestPhotoFileId)
                        } else {
                            null
                        }

                        val voiceObj = msg.optJSONObject("voice") ?: msg.optJSONObject("audio")
                        val voiceFileId = voiceObj?.optString("file_id", "")?.takeIf { it.isNotBlank() }
                        val voiceDuration = voiceObj?.optInt("duration", 0) ?: 0
                        val resolvedVoiceUrl = if (voiceFileId != null) {
                            getFileDownloadUrl(cleanToken, voiceFileId)
                        } else {
                            null
                        }

                        val fallbackText = when {
                            text.isNotBlank() -> text
                            voiceFileId != null -> "[پیام صوتی مشتری${if (voiceDuration > 0) " (${voiceDuration} ثانیه)" else ""}]"
                            bestPhotoFileId != null -> "[تصویر ارسال‌شده توسط مشتری]"
                            else -> ""
                        }

                        messages.add(
                            IncomingBaleMessage(
                                updateId = updateId,
                                messageId = msg.optLong("message_id", 0L),
                                chatId = chatId,
                                senderName = senderName,
                                senderUsername = username,
                                text = fallbackText,
                                photoFileId = bestPhotoFileId,
                                photoDownloadUrl = resolvedPhotoUrl,
                                voiceFileId = voiceFileId,
                                voiceDownloadUrl = resolvedVoiceUrl,
                                voiceDurationSec = voiceDuration,
                                dateEpochSeconds = msg.optLong("date", 0L)
                            )
                        )
                    }

                    BaleApiResult.Success(
                        BaleUpdatesBatch(
                            messages = messages.sortedByDescending { it.updateId },
                            callbackQueries = callbacks,
                            channelPosts = channelPosts.sortedByDescending { it.updateId },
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

    // --- 4. sendMessage (supports rich InlineKeyboardMarkup or single URL button) ---
    suspend fun sendMessage(
        token: String,
        chatId: String,
        text: String,
        inlineButtonText: String? = null,
        inlineButtonUrl: String? = null,
        replyMarkup: JSONObject? = null
    ): Result<Long> = withContext(Dispatchers.IO) {
        try {
            val cleanToken = requireValidToken(token)
            require(chatId.isNotBlank()) { "شناسه چت (chat_id) خالی است." }
            val markup = replyMarkup ?: BaleInlineKeyboards.singleUrlButton(inlineButtonText, inlineButtonUrl)
            val body = JSONObject().apply {
                put("chat_id", chatId.trim())
                put("text", text)
                if (markup != null) put("reply_markup", markup)
            }
            when (val res = postJson(cleanToken, "sendMessage", body)) {
                is BaleApiResult.Success -> Result.success(res.data.optJSONObject("result")?.optLong("message_id", 0L) ?: 0L)
                is BaleApiResult.Error -> res.toKotlinResult()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            mapException("sendMessage", e).toKotlinResult()
        }
    }

    // --- 5. sendPhoto (URL and Multipart) ---
    suspend fun sendPhotoByUrl(
        token: String,
        chatId: String,
        photoUrl: String,
        caption: String = "",
        inlineButtonText: String? = null,
        inlineButtonUrl: String? = null,
        replyMarkup: JSONObject? = null
    ): Result<Long> = withContext(Dispatchers.IO) {
        try {
            val cleanToken = requireValidToken(token)
            require(chatId.isNotBlank()) { "شناسه چت خالی است." }
            val markup = replyMarkup ?: BaleInlineKeyboards.singleUrlButton(inlineButtonText, inlineButtonUrl)
            val body = JSONObject().apply {
                put("chat_id", chatId.trim())
                put("photo", photoUrl.trim())
                if (caption.isNotBlank()) put("caption", caption.take(1024))
                if (markup != null) put("reply_markup", markup)
            }
            when (val res = postJson(cleanToken, "sendPhoto", body)) {
                is BaleApiResult.Success -> Result.success(res.data.optJSONObject("result")?.optLong("message_id", 0L) ?: 0L)
                is BaleApiResult.Error -> res.toKotlinResult()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            mapException("sendPhotoByUrl", e).toKotlinResult()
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
        try {
            val cleanToken = requireValidToken(token)
            require(chatId.isNotBlank()) { "شناسه چت خالی است." }

            val bytes = context.contentResolver.openInputStream(photoUri)?.use { it.readBytes() }
                ?: throw IllegalStateException("خطا در خواندن فایل تصویر انتخاب‌شده")
            val mimeType = context.contentResolver.getType(photoUri) ?: "image/jpeg"
            val ext = if (mimeType.contains("png")) "png" else "jpg"
            val markup = replyMarkup ?: BaleInlineKeyboards.singleUrlButton(inlineButtonText, inlineButtonUrl)

            val res = executeJsonWithRetry {
                val multipartBuilder = MultipartBody.Builder()
                    .setType(MultipartBody.FORM)
                    .addFormDataPart("chat_id", chatId.trim())
                    .addFormDataPart("photo", "leather_photo.$ext", bytes.toRequestBody(mimeType.toMediaType()))
                if (caption.isNotBlank()) multipartBuilder.addFormDataPart("caption", caption.take(1024))
                if (markup != null) multipartBuilder.addFormDataPart("reply_markup", markup.toString())
                Request.Builder()
                    .url(apiUrl(cleanToken, "sendPhoto"))
                    .post(multipartBuilder.build())
                    .build()
            }
            when (res) {
                is BaleApiResult.Success -> Result.success(res.data.optJSONObject("result")?.optLong("message_id", 0L) ?: 0L)
                is BaleApiResult.Error -> res.toKotlinResult()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            mapException("sendPhotoByUri", e).toKotlinResult()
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
        try {
            val cleanToken = requireValidToken(token)
            require(chatId.isNotBlank()) { "شناسه چت یا کانال خالی است." }
            require(photoFile.exists() && photoFile.length() > 0L) { "فایل تصویر پوستر یافت نشد." }

            val bytes = photoFile.readBytes()
            val ext = photoFile.extension.lowercase().ifBlank { "png" }
            val mimeType = if (ext == "jpg" || ext == "jpeg") "image/jpeg" else "image/png"
            val markup = replyMarkup ?: BaleInlineKeyboards.singleUrlButton(inlineButtonText, inlineButtonUrl)

            val res = executeJsonWithRetry {
                val multipartBuilder = MultipartBody.Builder()
                    .setType(MultipartBody.FORM)
                    .addFormDataPart("chat_id", chatId.trim())
                    .addFormDataPart("photo", "charmyar_poster.$ext", bytes.toRequestBody(mimeType.toMediaType()))
                if (caption.isNotBlank()) multipartBuilder.addFormDataPart("caption", caption.take(1024))
                if (markup != null) multipartBuilder.addFormDataPart("reply_markup", markup.toString())
                Request.Builder()
                    .url(apiUrl(cleanToken, "sendPhoto"))
                    .post(multipartBuilder.build())
                    .build()
            }
            when (res) {
                is BaleApiResult.Success -> Result.success(res.data.optJSONObject("result")?.optLong("message_id", 0L) ?: 0L)
                is BaleApiResult.Error -> res.toKotlinResult()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            mapException("sendPhotoFile", e).toKotlinResult()
        }
    }

    // --- 6. sendVoice & sendAudio (explicit methods + smart fallback helper) ---
    suspend fun sendVoice(
        token: String,
        chatId: String,
        audioFile: File,
        caption: String = "",
        inlineButtonText: String? = null,
        inlineButtonUrl: String? = null,
        replyMarkup: JSONObject? = null
    ): Result<Long> = uploadAudioMultipart(
        token = token,
        chatId = chatId,
        audioFile = audioFile,
        method = "sendVoice",
        fieldName = "voice",
        caption = caption,
        replyMarkup = replyMarkup ?: BaleInlineKeyboards.singleUrlButton(inlineButtonText, inlineButtonUrl)
    )

    suspend fun sendAudio(
        token: String,
        chatId: String,
        audioFile: File,
        caption: String = "",
        inlineButtonText: String? = null,
        inlineButtonUrl: String? = null,
        replyMarkup: JSONObject? = null
    ): Result<Long> = uploadAudioMultipart(
        token = token,
        chatId = chatId,
        audioFile = audioFile,
        method = "sendAudio",
        fieldName = "audio",
        caption = caption,
        replyMarkup = replyMarkup ?: BaleInlineKeyboards.singleUrlButton(inlineButtonText, inlineButtonUrl)
    )

    suspend fun sendVoiceFile(
        token: String,
        chatId: String,
        audioFile: File,
        caption: String = "",
        inlineButtonText: String? = null,
        inlineButtonUrl: String? = null,
        replyMarkup: JSONObject? = null
    ): Result<Long> {
        val voiceRes = sendVoice(token, chatId, audioFile, caption, inlineButtonText, inlineButtonUrl, replyMarkup)
        if (voiceRes.isSuccess) return voiceRes
        if (BuildConfig.DEBUG) {
            Log.w(TAG, "sendVoice failed (${SecretMasker.safeMessage(voiceRes.exceptionOrNull())}); trying sendAudio")
        }
        return sendAudio(token, chatId, audioFile, caption, inlineButtonText, inlineButtonUrl, replyMarkup)
    }

    private suspend fun uploadAudioMultipart(
        token: String,
        chatId: String,
        audioFile: File,
        method: String,
        fieldName: String,
        caption: String,
        replyMarkup: JSONObject?
    ): Result<Long> = withContext(Dispatchers.IO) {
        try {
            val cleanToken = requireValidToken(token)
            require(chatId.isNotBlank()) { "شناسه چت خالی است." }
            require(audioFile.exists() && audioFile.length() > 0L) { "فایل صوتی یافت نشد یا خالی است." }

            val bytes = audioFile.readBytes()
            val ext = audioFile.extension.lowercase().ifBlank { "m4a" }
            val mimeType = when (ext) {
                "wav" -> "audio/wav"
                "ogg", "oga" -> "audio/ogg"
                "mp3" -> "audio/mpeg"
                else -> "audio/mp4"
            }

            val res = executeJsonWithRetry {
                val multipart = MultipartBody.Builder()
                    .setType(MultipartBody.FORM)
                    .addFormDataPart("chat_id", chatId.trim())
                    .addFormDataPart(fieldName, "charmyar_voice.$ext", bytes.toRequestBody(mimeType.toMediaType()))
                if (caption.isNotBlank()) multipart.addFormDataPart("caption", caption.take(1024))
                if (replyMarkup != null) multipart.addFormDataPart("reply_markup", replyMarkup.toString())
                Request.Builder()
                    .url(apiUrl(cleanToken, method))
                    .post(multipart.build())
                    .build()
            }
            when (res) {
                is BaleApiResult.Success -> Result.success(res.data.optJSONObject("result")?.optLong("message_id", 0L) ?: 0L)
                is BaleApiResult.Error -> res.toKotlinResult()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            mapException(method, e).toKotlinResult()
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
            when (val res = postJson(cleanToken, "setWebhook", JSONObject().put("url", url.trim()))) {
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

    companion object {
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
