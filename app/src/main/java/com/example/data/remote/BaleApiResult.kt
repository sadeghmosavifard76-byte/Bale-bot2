package com.example.data.remote

import android.util.Log
import com.example.BuildConfig
import com.example.util.SecretMasker
import okhttp3.Interceptor
import okhttp3.Response

class BaleRateLimitException(
    val retryAfterSeconds: Int,
    message: String
) : IllegalStateException(message)

/**
 * Sealed API result with user-facing Persian messages, retryability metadata, and HTTP 429 retry_after.
 */
sealed class BaleApiResult<out T> {
    data class Success<T>(val data: T) : BaleApiResult<T>()

    data class Error(
        val httpCode: Int? = null,
        val userMessageFa: String,
        val isRetryable: Boolean = false,
        val retryAfterSeconds: Int? = null,
        val definitivelyNotSent: Boolean = false
    ) : BaleApiResult<Nothing>()

    fun toKotlinResult(): Result<T> = when (this) {
        is Success -> Result.success(data)
        is Error -> {
            val safeMsg = SecretMasker.sanitizeText(userMessageFa)
            if (httpCode == 429) {
                Result.failure(BaleRateLimitException(retryAfterSeconds ?: 2, safeMsg))
            } else {
                Result.failure(IllegalStateException(safeMsg))
            }
        }
    }
}

/**
 * Debug-only OkHttp interceptor that strictly masks bot tokens in URLs (`/bot<TOKEN>/`, `/file/bot<TOKEN>/`)
 * and secret fields so credentials NEVER appear in logcat or crash telemetry.
 */
class MaskedBaleLoggingInterceptor(
    private val enabled: Boolean = BuildConfig.DEBUG,
    private val logger: (String) -> Unit = { msg -> Log.d("BaleHttp", msg) }
) : Interceptor {

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val maskedUrl = SecretMasker.sanitizeText(request.url.toString())
        val startNs = System.nanoTime()

        if (enabled) {
            logger("--> ${request.method} $maskedUrl")
        }

        return try {
            val response = chain.proceed(request)
            val tookMs = (System.nanoTime() - startNs) / 1_000_000L
            if (enabled) {
                logger("<-- ${response.code} ${request.method} $maskedUrl (${tookMs}ms)")
            }
            response
        } catch (e: Exception) {
            val tookMs = (System.nanoTime() - startNs) / 1_000_000L
            if (enabled) {
                logger("<-- ERROR ${request.method} $maskedUrl (${tookMs}ms): ${SecretMasker.safeMessage(e)}")
            }
            throw e
        }
    }
}
