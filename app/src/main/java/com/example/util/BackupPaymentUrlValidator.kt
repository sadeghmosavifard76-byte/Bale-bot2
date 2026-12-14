package com.example.util

import com.example.data.remote.BaleFileReference
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * Thrown when a backup JSON file or restored payment link fails strict security/schema validation.
 * Always carries a user-facing Persian error message.
 */
class BackupValidationException(
    message: String,
    cause: Throwable? = null
) : IllegalArgumentException(message, cause)

sealed interface PaymentUrlValidationResult {
    data class Valid(val normalizedUrl: String) : PaymentUrlValidationResult
    data class Invalid(val reasonFa: String) : PaymentUrlValidationResult
}

/**
 * Strict payment URL validator used during backup restore and `restoreNonSensitiveSettings`.
 *
 * Enforces:
 * - HTTPS scheme ONLY (`https://`), rejecting `http://`, `javascript:`, `data:`, `file:`, and schemeless links.
 * - ZERO whitespace, control, or bidi characters anywhere in the URL.
 * - Reasonable length bound (`<= 512` characters).
 * - Valid public domain hostname (rejects `localhost`, private/loopback/link-local IPs, and embedded credentials).
 * - Never permits Bale bot tokens (`bot<token>`) inside payment URLs.
 */
object BackupPaymentUrlValidator {

    const val MAX_PAYMENT_URL_LENGTH = 512

    private val CONTROL_OR_BIDI_REGEX = Regex("[\\u200B-\\u200F\\u202A-\\u202E\\uFEFF]")
    private val VALID_PUBLIC_DOMAIN_REGEX = Regex(
        "^(?=.{4,253}$)(?:[a-zA-Z0-9](?:[a-zA-Z0-9-]{0,61}[a-zA-Z0-9])?\\.)+[a-zA-Z]{2,63}$"
    )
    private val IPV4_REGEX = Regex("^(\\d{1,3})\\.(\\d{1,3})\\.(\\d{1,3})\\.(\\d{1,3})$")

    fun validateOptional(rawUrl: String?, fieldLabelFa: String): PaymentUrlValidationResult {
        if (rawUrl == null || rawUrl.isEmpty()) {
            return PaymentUrlValidationResult.Valid("")
        }

        if (rawUrl.any { it.isWhitespace() || it.isISOControl() } ||
            CONTROL_OR_BIDI_REGEX.containsMatchIn(rawUrl)
        ) {
            return PaymentUrlValidationResult.Invalid(
                "لینک پرداخت در بخش «$fieldLabelFa» نباید شامل فضای خالی یا کاراکتر نامعتبر باشد."
            )
        }

        if (rawUrl.length > MAX_PAYMENT_URL_LENGTH) {
            return PaymentUrlValidationResult.Invalid(
                "طول لینک پرداخت در بخش «$fieldLabelFa» بیش از حد مجاز ($MAX_PAYMENT_URL_LENGTH کاراکتر) است."
            )
        }

        if (!rawUrl.startsWith("https://", ignoreCase = true)) {
            return PaymentUrlValidationResult.Invalid(
                "لینک پرداخت در بخش «$fieldLabelFa» نامعتبر است و باید فقط با https:// شروع شود."
            )
        }

        if (BaleFileReference.containsBotToken(rawUrl)) {
            return PaymentUrlValidationResult.Invalid(
                "لینک پرداخت در بخش «$fieldLabelFa» حاوی توکن ربات است و قابل بازیابی نیست."
            )
        }

        val canonicalScheme = "https://" + rawUrl.substring(8)
        val parsed = canonicalScheme.toHttpUrlOrNull()
            ?: return PaymentUrlValidationResult.Invalid(
                "ساختار لینک پرداخت در بخش «$fieldLabelFa» نامعتبر است."
            )

        if (!parsed.isHttps || parsed.scheme != "https") {
            return PaymentUrlValidationResult.Invalid(
                "لینک پرداخت در بخش «$fieldLabelFa» باید فقط با https:// باشد."
            )
        }

        if (parsed.username.isNotEmpty() || parsed.password.isNotEmpty()) {
            return PaymentUrlValidationResult.Invalid(
                "لینک پرداخت در بخش «$fieldLabelFa» نباید شامل نام کاربری یا رمز عبور باشد."
            )
        }

        val host = parsed.host.lowercase()
        if (host.isEmpty() ||
            host == "localhost" ||
            host.endsWith(".localhost") ||
            host.endsWith(".local") ||
            host.endsWith(".internal") ||
            isPrivateOrLoopbackIp(host) ||
            !VALID_PUBLIC_DOMAIN_REGEX.matches(host)
        ) {
            return PaymentUrlValidationResult.Invalid(
                "دامنه لینک پرداخت در بخش «$fieldLabelFa» معتبر نیست."
            )
        }

        return PaymentUrlValidationResult.Valid(canonicalScheme)
    }

    fun requireValidOptional(rawUrl: String?, fieldLabelFa: String): String {
        return when (val result = validateOptional(rawUrl, fieldLabelFa)) {
            is PaymentUrlValidationResult.Valid -> result.normalizedUrl
            is PaymentUrlValidationResult.Invalid -> throw BackupValidationException(result.reasonFa)
        }
    }

    private fun isPrivateOrLoopbackIp(host: String): Boolean {
        val match = IPV4_REGEX.matchEntire(host) ?: return host.contains(':')
        val a = match.groupValues[1].toIntOrNull() ?: return true
        val b = match.groupValues[2].toIntOrNull() ?: return true
        return a == 0 ||
            a == 10 ||
            a == 127 ||
            (a == 169 && b == 254) ||
            (a == 172 && b in 16..31) ||
            (a == 192 && b == 168)
    }
}
