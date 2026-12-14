package com.example.service

import com.example.util.SecretMasker

/**
 * Deterministic PII scrubber for group messages, management reports, and learned knowledge drafts.
 * Strips Iranian mobile numbers, landlines, postal/national codes, bank cards, emails,
 * street addresses, explicit customer names, and bot secrets before sharing in groups or storing.
 */
object GroupPiiScrubber {

    private val MOBILE_REGEX = Regex(
        """(?<!\d)(?:\+?98|0098|0)[\s\-]?9\d{2}[\s\-]?\d{3}[\s\-]?\d{4}(?!\d)"""
    )
    private val LANDLINE_REGEX = Regex(
        """(?<!\d)0[1-8]\d[\s\-]?\d{4}[\s\-]?\d{4}(?!\d)"""
    )
    private val CARD_16_REGEX = Regex(
        """(?<!\d)\d{4}[\s\-]?\d{4}[\s\-]?\d{4}[\s\-]?\d{4}(?!\d)"""
    )
    private val POSTAL_OR_NATIONAL_LABELED_REGEX = Regex(
        """(?:کد\s*پستی|کد\s*ملی|شماره\s*ملی)\s*[:：\-]?\s*\d{5,12}"""
    )
    private val TEN_DIGIT_CODE_REGEX = Regex(
        """(?<!\d)\d{10}(?!\d)"""
    )
    private val EMAIL_REGEX = Regex(
        """[A-Za-z0-9._%+\-]+@[A-Za-z0-9.\-]+\.[A-Za-z]{2,}"""
    )
    private val ADDRESS_LINE_REGEX = Regex(
        """(?:آدرس|نشانی|محل\s*تحویل)\s*[:：\-]?\s*[^\n]+"""
    )
    private val STREET_DETAIL_REGEX = Regex(
        """(?:خیابان|بلوار|کوچه|میدان|محله)[^\n،.]{2,60}(?:پلاک|واحد|طبقه)[^\n،.]{0,30}"""
    )
    private val CUSTOMER_NAME_LABELED_REGEX = Regex(
        """(?:نام\s*مشتری|نام\s*و\s*نام\s*خانوادگی|گیرنده|تحویل\s*گیرنده)\s*[:：\-]?\s*[^\n،]+"""
    )
    private val HONORIFIC_NAME_REGEX = Regex(
        """(?:آقای|خانم|سرکار\s*خانم|جناب\s*آقای)\s+[\u0600-\u06FF]{2,20}(?:\s+[\u0600-\u06FF]{2,20})?"""
    )

    fun normalizeDigitsToAscii(raw: String): String {
        val sb = StringBuilder(raw.length)
        for (ch in raw) {
            when (ch) {
                in '۰'..'۹' -> sb.append(('0'.code + (ch.code - '۰'.code)).toChar())
                in '٠'..'٩' -> sb.append(('0'.code + (ch.code - '٠'.code)).toChar())
                else -> sb.append(ch)
            }
        }
        return sb.toString()
    }

    /**
     * Scrubs customer PII and secrets from [rawText].
     * Optionally strips any exact matches of [knownCustomerNames] or [knownMobiles] as defense-in-depth.
     */
    fun scrub(
        rawText: String,
        knownCustomerNames: Collection<String> = emptyList(),
        knownMobiles: Collection<String> = emptyList()
    ): String {
        if (rawText.isBlank()) return ""
        var text = SecretMasker.sanitizeText(normalizeDigitsToAscii(rawText))

        text = ADDRESS_LINE_REGEX.replace(text, "[آدرس حذف شد]")
        text = STREET_DETAIL_REGEX.replace(text, "[آدرس حذف شد]")
        text = CUSTOMER_NAME_LABELED_REGEX.replace(text, "[نام مشتری حذف شد]")
        text = HONORIFIC_NAME_REGEX.replace(text, "[نام حذف شد]")
        text = CARD_16_REGEX.replace(text, "[شماره کارت حذف شد]")
        text = MOBILE_REGEX.replace(text, "[شماره موبایل حذف شد]")
        text = LANDLINE_REGEX.replace(text, "[شماره تلفن حذف شد]")
        text = POSTAL_OR_NATIONAL_LABELED_REGEX.replace(text, "[کد پستی/ملی حذف شد]")
        text = TEN_DIGIT_CODE_REGEX.replace(text, "[کد ۱۰ رقمی حذف شد]")
        text = EMAIL_REGEX.replace(text, "[ایمیل حذف شد]")

        for (mobile in knownMobiles) {
            val cleanMobile = normalizeDigitsToAscii(mobile).filter(Char::isDigit)
            if (cleanMobile.length >= 9) {
                text = text.replace(cleanMobile, "[شماره موبایل حذف شد]")
                if (cleanMobile.startsWith("0")) {
                    text = text.replace(cleanMobile.drop(1), "[شماره موبایل حذف شد]")
                }
            }
        }

        for (name in knownCustomerNames) {
            val cleanName = name.trim()
            if (cleanName.length >= 3) {
                text = text.replace(cleanName, "[نام مشتری حذف شد]", ignoreCase = true)
            }
        }

        return text
            .replace(Regex("[ \\t]{2,}"), " ")
            .replace(Regex("\\n{3,}"), "\n\n")
            .trim()
    }

    fun containsPii(
        rawText: String,
        knownCustomerNames: Collection<String> = emptyList(),
        knownMobiles: Collection<String> = emptyList()
    ): Boolean {
        val normalized = normalizeDigitsToAscii(rawText)
        if (MOBILE_REGEX.containsMatchIn(normalized) ||
            LANDLINE_REGEX.containsMatchIn(normalized) ||
            CARD_16_REGEX.containsMatchIn(normalized) ||
            POSTAL_OR_NATIONAL_LABELED_REGEX.containsMatchIn(normalized) ||
            ADDRESS_LINE_REGEX.containsMatchIn(normalized) ||
            STREET_DETAIL_REGEX.containsMatchIn(normalized) ||
            EMAIL_REGEX.containsMatchIn(normalized)
        ) {
            return true
        }
        if (knownMobiles.any { m ->
                val digits = normalizeDigitsToAscii(m).filter(Char::isDigit)
                digits.length >= 9 && normalized.contains(digits)
            }
        ) {
            return true
        }
        if (knownCustomerNames.any { n ->
                val clean = n.trim()
                clean.length >= 3 && normalized.contains(clean, ignoreCase = true)
            }
        ) {
            return true
        }
        return false
    }
}
