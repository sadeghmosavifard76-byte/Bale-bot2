package com.example.util

/**
 * Masks sensitive credentials (Bale bot token, payment provider token, Gemini API key)
 * so secrets never leak in logs, HTTP traces, Crashlytics, error banners, or UI previews.
 */
object SecretMasker {

    private val BALE_TOKEN_IN_URL_REGEX = Regex("/(file/)?bot[^/\\s?&#]+", RegexOption.IGNORE_CASE)
    private val BALE_TOKEN_PATTERN = Regex("\\b\\d{5,15}:[A-Za-z0-9_\\-]{10,}\\b")
    private val GEMINI_KEY_PATTERN = Regex("\\bAIza[0-9A-Za-z_\\-]{20,}\\b")
    private val OPENAI_STYLE_KEY_PATTERN = Regex("\\bsk-[A-Za-z0-9_\\-]{10,}\\b")
    private val IRANIAN_KEY_PATTERN = Regex("\\baa-[A-Za-z0-9_\\-]{10,}\\b")
    private val BEARER_HEADER_PATTERN = Regex("Bearer\\s+[^\\s\"'`,;]+", RegexOption.IGNORE_CASE)
    private val X_API_KEY_HEADER_PATTERN = Regex("x-api-key\\s*[:=]\\s*[A-Za-z0-9_\\-.]{8,}", RegexOption.IGNORE_CASE)
    private val BANK_CARD_16_REGEX = Regex("(?<!\\d)\\d{4}[\\s\\-]?\\d{4}[\\s\\-]?\\d{4}[\\s\\-]?\\d{4}(?!\\d)")
    private val BEARER_OR_KEY_QUERY = Regex("(key|token|secret|merchant_id)=([^&\\s]+)", RegexOption.IGNORE_CASE)
    private val JSON_SECRET_FIELD = Regex("\"(provider_token|bot_token|api_key|token|secret|card_number|merchant_id|idpay_key|admin_key|server_admin_key|adminKey|authorization)\"\\s*:\\s*\"[^\"]+\"", RegexOption.IGNORE_CASE)

    fun maskToken(raw: String): String {
        val clean = raw.trim()
        if (clean.isEmpty()) return ""
        if (clean.length <= 8) return "••••••••"
        return "${clean.take(4)}••••${clean.takeLast(4)}"
    }

    fun toAsciiDigits(raw: String): String = buildString(raw.length) {
        for (ch in raw) {
            when (ch) {
                in '۰'..'۹' -> append(('0'.code + (ch.code - '۰'.code)).toChar())
                in '٠'..'٩' -> append(('0'.code + (ch.code - '٠'.code)).toChar())
                else -> append(ch)
            }
        }
    }

    fun toPersianDigits(raw: String): String = buildString(raw.length) {
        for (ch in raw) {
            when (ch) {
                in '0'..'9' -> append(('۰'.code + (ch.code - '0'.code)).toChar())
                else -> append(ch)
            }
        }
    }

    fun maskCardNumber(raw: String): String {
        val digits = toAsciiDigits(raw).filter { it.isDigit() }
        if (digits.isEmpty()) return ""
        if (digits.length < 12) return "••••-••••"
        return "${digits.take(4)}-••••-••••-${digits.takeLast(4)}"
    }

    /**
     * Persian RTL UI display format for stored bank cards:
     * `۶۰۳۷ •••• •••• ۱۲۳۴ – موسوی` (never appends empty parentheses or trailing dash when owner is blank).
     */
    fun maskCardDisplayFa(rawCard: String, ownerName: String = ""): String {
        val digits = toAsciiDigits(rawCard).filter { it.isDigit() }
        if (digits.isEmpty()) return ""
        val maskedPart = if (digits.length < 12) {
            "•••• ••••"
        } else {
            "${toPersianDigits(digits.take(4))} •••• •••• ${toPersianDigits(digits.takeLast(4))}"
        }
        val cleanOwner = ownerName.trim()
        return if (cleanOwner.isNotEmpty()) "$maskedPart – $cleanOwner" else maskedPart
    }

    private val IRAN_MOBILE_REGEX = Regex("(?<![0-9۰-۹٠-٩])(?:\\+98|\\+۹۸|0098|۰۰۹۸|98|۹۸|0|۰)?[9۹٩][0-9۰-۹٠-٩]{9}(?![0-9۰-۹٠-٩])")
    private val POSTAL_CODE_10_REGEX = Regex("(?<![0-9۰-۹٠-٩])[0-9۰-۹٠-٩]{5}[\\s\\-]?[0-9۰-۹٠-٩]{5}(?![0-9۰-۹٠-٩])")
    private val BANK_CARD_16_UNICODE_REGEX = Regex("(?<![0-9۰-۹٠-٩])[0-9۰-۹٠-٩]{4}[\\s\\-]?[0-9۰-۹٠-٩]{4}[\\s\\-]?[0-9۰-۹٠-٩]{4}[\\s\\-]?[0-9۰-۹٠-٩]{4}(?![0-9۰-۹٠-٩])")

    fun maskMobile(raw: String): String {
        val digits = toAsciiDigits(raw).filter { it.isDigit() }
        if (digits.length < 7) return "•••••••"
        return "${digits.take(4)}•••${digits.takeLast(3)}"
    }

    fun maskPostalCode(raw: String): String {
        val digits = toAsciiDigits(raw).filter { it.isDigit() }
        if (digits.length < 6) return "••••••••••"
        return "${digits.take(3)}••••${digits.takeLast(3)}"
    }

    fun maskAddressPreview(
        province: String,
        city: String,
        streetAddress: String,
        plaque: String,
        unit: String,
        postalCode: String
    ): String = buildString {
        if (province.isNotBlank()) append("استان $province")
        if (city.isNotBlank()) {
            if (isNotEmpty()) append("، ")
            append("شهر $city")
        }
        if (streetAddress.isNotBlank()) {
            if (isNotEmpty()) append("، ")
            val shortStreet = streetAddress.trim().take(18)
            append(if (streetAddress.trim().length > 18) "$shortStreet…" else shortStreet)
        }
        if (plaque.isNotBlank()) append(" (پلاک ثبت‌شده)")
        if (unit.isNotBlank()) append(" (واحد ثبت‌شده)")
        if (postalCode.isNotBlank()) append(" • کد پستی: ${maskPostalCode(postalCode)}")
    }.trim()

    fun sanitizeText(input: String?): String {
        if (input.isNullOrBlank()) return ""
        return input
            .replace(BALE_TOKEN_IN_URL_REGEX) { match ->
                val prefix = match.groupValues[1]
                "/${prefix}bot***MASKED***"
            }
            .replace(BEARER_HEADER_PATTERN, "Bearer ***MASKED***")
            .replace(X_API_KEY_HEADER_PATTERN, "x-api-key: ***MASKED***")
            .replace(BALE_TOKEN_PATTERN, "***TOKEN***")
            .replace(GEMINI_KEY_PATTERN, "***API_KEY***")
            .replace(OPENAI_STYLE_KEY_PATTERN, "***API_KEY***")
            .replace(IRANIAN_KEY_PATTERN, "***API_KEY***")
            .replace(BANK_CARD_16_REGEX) { match -> maskCardNumber(match.value) }
            .replace(BEARER_OR_KEY_QUERY, "$1=***MASKED***")
            .replace(JSON_SECRET_FIELD, "\"$1\":\"***MASKED***\"")
    }

    /**
     * Strict log & note sanitizer: masks tokens, API keys, bank cards, Iranian mobile numbers,
     * and 10-digit postal codes (supporting Persian/Arabic/ASCII digits without altering unrelated Persian numbers).
     */
    fun sanitizeForLog(input: String?): String {
        if (input.isNullOrBlank()) return ""
        return sanitizeText(input)
            .replace(BANK_CARD_16_UNICODE_REGEX) { match -> maskCardNumber(match.value) }
            .replace(IRAN_MOBILE_REGEX) { match -> maskMobile(match.value) }
            .replace(POSTAL_CODE_10_REGEX) { match -> maskPostalCode(match.value) }
    }

    fun safeMessage(throwable: Throwable?, fallback: String = "خطای نامشخص"): String {
        val cleaned = sanitizeForLog(throwable?.localizedMessage ?: throwable?.message)
        return cleaned.ifBlank { fallback }
    }
}

sealed interface TokenValidationResult {
    data class Valid(val sanitizedToken: String) : TokenValidationResult
    data class Invalid(val reasonFa: String) : TokenValidationResult
}

/**
 * Sanitizes and validates Bale bot tokens (Persian/Arabic digits, accidental /bot prefix,
 * full API URLs, spaces, newlines, control chars, and expected `<botId>:<secret>` format).
 */
object BaleTokenValidator {

    private val STRICT_FORMAT = Regex("^\\d{5,15}:[A-Za-z0-9_\\-]{10,128}$")

    fun sanitize(raw: String): String {
        val asciiDigits = buildString(raw.length) {
            for (ch in raw) {
                when (ch) {
                    in '۰'..'۹' -> append(('0'.code + (ch.code - '۰'.code)).toChar())
                    in '٠'..'٩' -> append(('0'.code + (ch.code - '٠'.code)).toChar())
                    else -> if (!ch.isISOControl()) append(ch)
                }
            }
        }
        var cleaned = asciiDigits.trim()
        val urlIndex = cleaned.indexOf("/bot", ignoreCase = true)
        if (urlIndex >= 0) {
            cleaned = cleaned.substring(urlIndex + 4).substringBefore("/").substringBefore("?")
        }
        if (cleaned.startsWith("bot", ignoreCase = true) && cleaned.contains(":")) {
            cleaned = cleaned.substring(3)
        }
        return cleaned.replace(Regex("[\\s\\u200B-\\u200F\\uFEFF]+"), "")
    }

    fun validate(raw: String): TokenValidationResult {
        val clean = sanitize(raw)
        if (clean.isEmpty()) {
            return TokenValidationResult.Invalid("توکن ربات بله خالی است. لطفاً توکن دریافتی از @BotFather را وارد کنید.")
        }
        if (!STRICT_FORMAT.matches(clean)) {
            return TokenValidationResult.Invalid("فرمت توکن ربات بله نامعتبر است (باید مانند 123456789:ABCdef... بدون فاصله باشد).")
        }
        return TokenValidationResult.Valid(clean)
    }
}
