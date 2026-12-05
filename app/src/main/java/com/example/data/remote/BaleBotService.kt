package com.example.data.remote

import android.content.Context
import android.net.Uri
import android.util.Log
import com.example.data.model.BaleBotCommandSpec
import com.example.data.model.BaleBotProfile
import com.example.data.model.BaleWebhookStatus
import com.example.data.model.IncomingBaleMessage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

private const val TAG = "BaleBotService"
private const val BALE_BASE_URL = "https://tapi.bale.ai"
private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()

class BaleBotService(
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .build()
) {
    private fun apiUrl(token: String, method: String): String =
        "$BALE_BASE_URL/bot${token.trim()}/$method"

    private fun fileUrl(token: String, filePath: String): String =
        "$BALE_BASE_URL/file/bot${token.trim()}/$filePath"

    private fun postJson(token: String, method: String, body: JSONObject): JSONObject {
        val reqBody = body.toString().toRequestBody(JSON_MEDIA_TYPE)
        val request = Request.Builder()
            .url(apiUrl(token, method))
            .post(reqBody)
            .build()
        client.newCall(request).execute().use { response ->
            val raw = response.body?.string().orEmpty()
            if (raw.isBlank()) {
                throw IllegalStateException("پاسخ خالی از سرور بله (کد ${response.code})")
            }
            val json = JSONObject(raw)
            if (!json.optBoolean("ok", false)) {
                val desc = json.optString("description", "خطای ناشناخته API بله (${response.code})")
                throw IllegalStateException(desc)
            }
            return json
        }
    }

    private fun getJson(token: String, method: String): JSONObject {
        val request = Request.Builder()
            .url(apiUrl(token, method))
            .get()
            .build()
        client.newCall(request).execute().use { response ->
            val raw = response.body?.string().orEmpty()
            if (raw.isBlank()) {
                throw IllegalStateException("پاسخ خالی از سرور بله (کد ${response.code})")
            }
            val json = JSONObject(raw)
            if (!json.optBoolean("ok", false)) {
                val desc = json.optString("description", "خطای ناشناخته API بله (${response.code})")
                throw IllegalStateException(desc)
            }
            return json
        }
    }

    suspend fun getMe(token: String): Result<BaleBotProfile> = withContext(Dispatchers.IO) {
        try {
            require(token.isNotBlank()) { "ابتدا توکن ربات بله را وارد کنید." }
            val json = getJson(token, "getMe")
            val result = json.getJSONObject("result")
            Result.success(
                BaleBotProfile(
                    id = result.optLong("id", 0L),
                    firstName = result.optString("first_name", "ربات بله"),
                    username = result.optString("username", "")
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "getMe failed", e)
            Result.failure(e)
        }
    }

    suspend fun getFileDownloadUrl(token: String, fileId: String): String? = withContext(Dispatchers.IO) {
        try {
            val payload = JSONObject().put("file_id", fileId)
            val json = postJson(token, "getFile", payload)
            val path = json.optJSONObject("result")?.optString("file_path", "").orEmpty()
            if (path.isNotBlank()) fileUrl(token, path) else null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "getFile failed for $fileId: ${e.message}")
            null
        }
    }

    suspend fun getUpdates(
        token: String,
        offset: Long? = null,
        limit: Int = 25
    ): Result<List<IncomingBaleMessage>> = withContext(Dispatchers.IO) {
        try {
            require(token.isNotBlank()) { "ابتدا توکن ربات بله را در تنظیمات وارد کنید." }
            val body = JSONObject().apply {
                if (offset != null) put("offset", offset)
                put("limit", limit)
            }
            val json = postJson(token, "getUpdates", body)
            val array = json.optJSONArray("result") ?: JSONArray()
            val messages = mutableListOf<IncomingBaleMessage>()

            for (i in 0 until array.length()) {
                val update = array.optJSONObject(i) ?: continue
                val updateId = update.optLong("update_id", 0L)
                val msg = update.optJSONObject("message")
                    ?: update.optJSONObject("edited_message")
                    ?: continue
                val chat = msg.optJSONObject("chat") ?: continue
                val from = msg.optJSONObject("from")
                val chatId = chat.opt("id")?.toString().orEmpty()
                if (chatId.isBlank()) continue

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
                    getFileDownloadUrl(token, bestPhotoFileId)
                } else {
                    null
                }

                messages.add(
                    IncomingBaleMessage(
                        updateId = updateId,
                        messageId = msg.optLong("message_id", 0L),
                        chatId = chatId,
                        senderName = senderName,
                        senderUsername = username,
                        text = text.ifBlank { if (bestPhotoFileId != null) "[تصویر ارسال‌شده توسط مشتری]" else "" },
                        photoFileId = bestPhotoFileId,
                        photoDownloadUrl = resolvedPhotoUrl,
                        dateEpochSeconds = msg.optLong("date", 0L)
                    )
                )
            }
            Result.success(messages.sortedByDescending { it.updateId })
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "getUpdates failed", e)
            Result.failure(e)
        }
    }

    private fun buildInlineKeyboard(buttonText: String?, buttonUrl: String?): JSONObject? {
        val text = buttonText?.trim().orEmpty()
        val url = buttonUrl?.trim().orEmpty()
        if (text.isBlank() || url.isBlank()) return null
        val button = JSONObject()
            .put("text", text)
            .put("url", url)
        val row = JSONArray().put(button)
        val keyboard = JSONArray().put(row)
        return JSONObject().put("inline_keyboard", keyboard)
    }

    suspend fun sendMessage(
        token: String,
        chatId: String,
        text: String,
        inlineButtonText: String? = null,
        inlineButtonUrl: String? = null
    ): Result<Long> = withContext(Dispatchers.IO) {
        try {
            require(token.isNotBlank()) { "توکن ربات بله ثبت نشده است." }
            require(chatId.isNotBlank()) { "شناسه چت (chat_id) خالی است." }
            val body = JSONObject().apply {
                put("chat_id", chatId.trim())
                put("text", text)
                buildInlineKeyboard(inlineButtonText, inlineButtonUrl)?.let {
                    put("reply_markup", it)
                }
            }
            val json = postJson(token, "sendMessage", body)
            val msgId = json.optJSONObject("result")?.optLong("message_id", 0L) ?: 0L
            Result.success(msgId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "sendMessage failed", e)
            Result.failure(e)
        }
    }

    suspend fun sendPhotoByUrl(
        token: String,
        chatId: String,
        photoUrl: String,
        caption: String = "",
        inlineButtonText: String? = null,
        inlineButtonUrl: String? = null
    ): Result<Long> = withContext(Dispatchers.IO) {
        try {
            require(token.isNotBlank()) { "توکن ربات بله ثبت نشده است." }
            require(chatId.isNotBlank()) { "شناسه چت خالی است." }
            val body = JSONObject().apply {
                put("chat_id", chatId.trim())
                put("photo", photoUrl.trim())
                if (caption.isNotBlank()) put("caption", caption.take(1024))
                buildInlineKeyboard(inlineButtonText, inlineButtonUrl)?.let {
                    put("reply_markup", it)
                }
            }
            val json = postJson(token, "sendPhoto", body)
            val msgId = json.optJSONObject("result")?.optLong("message_id", 0L) ?: 0L
            Result.success(msgId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "sendPhotoByUrl failed", e)
            Result.failure(e)
        }
    }

    suspend fun sendPhotoByUri(
        context: Context,
        token: String,
        chatId: String,
        photoUri: Uri,
        caption: String = "",
        inlineButtonText: String? = null,
        inlineButtonUrl: String? = null
    ): Result<Long> = withContext(Dispatchers.IO) {
        try {
            require(token.isNotBlank()) { "توکن ربات بله ثبت نشده است." }
            require(chatId.isNotBlank()) { "شناسه چت خالی است." }

            val bytes = context.contentResolver.openInputStream(photoUri)?.use { it.readBytes() }
                ?: throw IllegalStateException("خطا در خواندن فایل تصویر انتخاب‌شده")
            val mimeType = context.contentResolver.getType(photoUri) ?: "image/jpeg"
            val ext = if (mimeType.contains("png")) "png" else "jpg"

            val multipartBuilder = MultipartBody.Builder()
                .setType(MultipartBody.FORM)
                .addFormDataPart("chat_id", chatId.trim())
                .addFormDataPart(
                    "photo",
                    "leather_photo.$ext",
                    bytes.toRequestBody(mimeType.toMediaType())
                )
            if (caption.isNotBlank()) {
                multipartBuilder.addFormDataPart("caption", caption.take(1024))
            }
            buildInlineKeyboard(inlineButtonText, inlineButtonUrl)?.let { markup ->
                multipartBuilder.addFormDataPart("reply_markup", markup.toString())
            }

            val request = Request.Builder()
                .url(apiUrl(token, "sendPhoto"))
                .post(multipartBuilder.build())
                .build()

            client.newCall(request).execute().use { response ->
                val raw = response.body?.string().orEmpty()
                if (raw.isBlank()) throw IllegalStateException("پاسخ خالی هنگام ارسال عکس (${response.code})")
                val json = JSONObject(raw)
                if (!json.optBoolean("ok", false)) {
                    throw IllegalStateException(json.optString("description", "خطا در ارسال عکس در بله"))
                }
                val msgId = json.optJSONObject("result")?.optLong("message_id", 0L) ?: 0L
                Result.success(msgId)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "sendPhotoByUri failed", e)
            Result.failure(e)
        }
    }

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
            require(token.isNotBlank()) { "توکن ربات بله ثبت نشده است." }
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
            val json = postJson(token, "sendInvoice", body)
            val msgId = json.optJSONObject("result")?.optLong("message_id", 0L) ?: 0L
            Result.success(msgId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "sendInvoice failed", e)
            Result.failure(e)
        }
    }

    suspend fun getChatMembersCount(token: String, chatId: String): Result<Int> = withContext(Dispatchers.IO) {
        try {
            require(token.isNotBlank()) { "توکن ربات بله ثبت نشده است." }
            val body = JSONObject().put("chat_id", chatId.trim())
            val json = postJson(token, "getChatMembersCount", body)
            Result.success(json.optInt("result", 0))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "getChatMembersCount failed", e)
            Result.failure(e)
        }
    }

    suspend fun setMyCommands(
        token: String,
        commands: List<BaleBotCommandSpec>
    ): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            require(token.isNotBlank()) { "توکن ربات بله ثبت نشده است." }
            val arr = JSONArray()
            commands.forEach { cmd ->
                arr.put(
                    JSONObject()
                        .put("command", cmd.command)
                        .put("description", cmd.description)
                )
            }
            postJson(token, "setMyCommands", JSONObject().put("commands", arr))
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "setMyCommands failed", e)
            Result.failure(e)
        }
    }

    suspend fun getWebhookInfo(token: String): Result<BaleWebhookStatus> = withContext(Dispatchers.IO) {
        try {
            require(token.isNotBlank()) { "توکن ربات بله ثبت نشده است." }
            val json = getJson(token, "getWebhookInfo")
            val result = json.optJSONObject("result")
            Result.success(
                BaleWebhookStatus(
                    url = result?.optString("url", "").orEmpty(),
                    pendingUpdateCount = result?.optInt("pending_update_count", 0) ?: 0
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "getWebhookInfo failed", e)
            Result.failure(e)
        }
    }

    suspend fun setWebhook(token: String, url: String): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            require(token.isNotBlank()) { "توکن ربات بله ثبت نشده است." }
            postJson(token, "setWebhook", JSONObject().put("url", url.trim()))
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "setWebhook failed", e)
            Result.failure(e)
        }
    }

    suspend fun deleteWebhook(token: String): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            require(token.isNotBlank()) { "توکن ربات بله ثبت نشده است." }
            postJson(token, "deleteWebhook", JSONObject())
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "deleteWebhook failed", e)
            Result.failure(e)
        }
    }
}
