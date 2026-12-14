package com.example.data.remote

import coil.ImageLoader
import coil.decode.DataSource
import coil.decode.ImageSource
import coil.fetch.FetchResult
import coil.fetch.Fetcher
import coil.fetch.SourceResult
import coil.key.Keyer
import coil.request.Options
import com.example.util.SecretMasker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException

/**
 * Deterministic token-free Coil cache keyer for stored Bale media references (`file_path` or `bale-file://id/...`).
 * Ensures Coil's memory and disk cache keys NEVER include the Bale bot token.
 */
class BaleFileCoilKeyer : Keyer<String> {
    override fun key(data: String, options: Options): String? {
        if (!BaleFileReference.isBaleFileReference(data)) return null
        val path = BaleFileReference.extractFilePath(data)
        if (path != null) return "bale_path:$path"
        val fileId = BaleFileReference.extractFileIdFromUri(data)
        if (fileId != null) return "bale_id:$fileId"
        return null
    }
}

/**
 * On-demand Coil [Fetcher] for Bale media references.
 *
 * Accepts token-free relative `file_path` strings (e.g., `photos/bag_12.jpg`) or
 * `bale-file://id/<file_id>` URIs, builds the authenticated `/file/bot<token>/<file_path>`
 * URL strictly in memory at request time, and downloads image bytes via an [OkHttpClient]
 * equipped with [MaskedBaleLoggingInterceptor].
 */
class BaleFileCoilFetcher(
    private val data: String,
    private val options: Options,
    private val okHttpClient: OkHttpClient,
    private val tokenProvider: () -> String,
    private val baleService: BaleBotService,
    private val baseUrl: String = BaleFileReference.DEFAULT_BALE_BASE_URL
) : Fetcher {

    override suspend fun fetch(): FetchResult = withContext(Dispatchers.IO) {
        val token = tokenProvider().trim()
        if (token.isBlank()) {
            throw IOException("توکن ربات بله برای نمایش تصویر تنظیم نشده است.")
        }

        val resolvedPath = BaleFileReference.extractFilePath(data)
            ?: BaleFileReference.extractFileIdFromUri(data)?.let { fileId ->
                baleService.getFilePath(token, fileId)
            }
            ?: throw IOException("مسیر فایل تصویری بله یافت نشد.")

        val downloadUrl = BaleFileReference.buildDownloadUrl(
            token = token,
            filePath = resolvedPath,
            baseUrl = baseUrl
        ) ?: throw IOException("ساخت آدرس دانلود فایل بله نامعتبر بود.")

        val request = Request.Builder()
            .url(downloadUrl)
            .get()
            .build()

        val response = try {
            okHttpClient.newCall(request).execute()
        } catch (e: IOException) {
            throw IOException(SecretMasker.safeMessage(e, "خطا در دریافت تصویر از سرور بله"))
        }

        if (!response.isSuccessful) {
            val code = response.code
            response.close()
            throw IOException("دریافت تصویر از سرور بله ناموفق بود (HTTP $code)")
        }

        val body = response.body
        if (body == null) {
            response.close()
            throw IOException("محتوای تصویر دریافت‌شده خالی است.")
        }

        val mimeType = body.contentType()?.let { "${it.type}/${it.subtype}" }
        SourceResult(
            source = ImageSource(
                source = body.source(),
                context = options.context
            ),
            mimeType = mimeType,
            dataSource = DataSource.NETWORK
        )
    }

    class Factory(
        private val okHttpClient: OkHttpClient,
        private val tokenProvider: () -> String,
        private val baleService: BaleBotService,
        private val baseUrl: String = BaleFileReference.DEFAULT_BALE_BASE_URL
    ) : Fetcher.Factory<String> {

        override fun create(
            data: String,
            options: Options,
            imageLoader: ImageLoader
        ): Fetcher? {
            if (!BaleFileReference.isBaleFileReference(data)) return null
            return BaleFileCoilFetcher(
                data = data,
                options = options,
                okHttpClient = okHttpClient,
                tokenProvider = tokenProvider,
                baleService = baleService,
                baseUrl = baseUrl
            )
        }
    }
}
