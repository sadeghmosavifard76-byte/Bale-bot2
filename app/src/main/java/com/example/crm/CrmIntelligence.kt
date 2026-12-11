package com.example.crm

import com.example.data.model.CrmCustomerThread
import com.example.data.model.CrmLeadStage
import com.example.data.model.CrmTopic
import com.example.data.model.GatewayType
import com.example.data.model.IncomingBaleMessage

/**
 * Six CRM Inbox folders for rapid leather store customer triage.
 */
enum class CrmFolder(val faLabel: String) {
    ALL("همه گفتگوها"),
    UNREAD("خوانده‌نشده"),
    STARRED("ستاره‌دار"),
    HOT_LEADS("مشتری داغ"),
    PAYMENT_ORDERS("پرداخت و سفارش"),
    MEDIA_VOICE("دارای ویس و عکس")
}

data class ExtractedCustomerProfile(
    val phones: List<String> = emptyList(),
    val sizes: List<String> = emptyList(),
    val colors: List<String> = emptyList(),
    val products: List<String> = emptyList(),
    val paymentMethods: List<String> = emptyList(),
    val aiNotes: List<String> = emptyList()
)

data class LeadScoreBreakdown(
    val totalScore: Int, // Strictly clamped to 5..100
    val baseScore: Int,
    val engagementBonus: Int,
    val phoneBonus: Int,
    val buyingIntentBonus: Int,
    val paymentBonus: Int,
    val productSpecBonus: Int,
    val mediaBonus: Int,
    val starBonus: Int,
    val coldPenalty: Int
)

/**
 * Deterministic CRM data extraction & documented Lead Scoring (5..100) for Persian leather sales.
 *
 * Lead Score Formula (strictly clamped to 5..100):
 * - Base score: 10
 * - Cold penalty: -5 if incomingCount == 0 (minimum possible score = 5)
 * - Engagement: +4 per incoming message (max +20), +5 if 2-way conversation (outgoingCount >= 1)
 * - Contactability: +15 if valid Iranian mobile phone extracted (09xxxxxxxxx / +98...)
 * - Buying / Order intent: +20 if explicit order/purchase intent detected
 * - Payment / Installment intent: +15 if payment method or installment inquiry detected
 * - Product specificity: +5 product + +5 shoe size (35..47) + +5 color (max +15)
 * - Rich media engagement: +5 if customer sent photo or voice note
 * - Seller star priority: +10 if starred by store manager
 * - Clamped: total.coerceIn(5, 100)
 */
object CrmIntelligence {

    private val IRAN_MOBILE_REGEX = Regex(
        "(?<![0-9])(?:\\+98|0098|98|0)[\\s\\-.]?9[0-9]{2}[\\s\\-.]?[0-9]{3}[\\s\\-.]?[0-9]{4}(?![0-9])"
    )
    private val LONG_NUMBER_REGEX = Regex("\\b[0-9]{5,}\\b")
    private val SHOE_SIZE_CANDIDATE_REGEX = Regex("(?<![0-9.,])(3[5-9]|4[0-7])(?![0-9.,])")

    private val COLOR_CANONICAL_MAP: List<Pair<String, List<String>>> = listOf(
        "مشکی" to listOf("مشکی", "سیاه"),
        "عسلی" to listOf("عسلی", "کاراملی"),
        "قهوه‌ای" to listOf("قهوه ای", "قهوه‌ای", "شکلاتی", "نسکافه ای"),
        "زرشکی" to listOf("زرشکی", "عنابی", "شرابی"),
        "شتری" to listOf("شتری", "نخودی"),
        "سرمه‌ای" to listOf("سرمه ای", "سرمه‌ای", "آبی تیره"),
        "کرم" to listOf("کرم", "شیری", "بژ"),
        "گردویی" to listOf("گردویی", "فندقی"),
        "طوسی" to listOf("طوسی", "خاکستری"),
        "سبز" to listOf("سبز", "زیتونی", "یشمی")
    )

    private val PRODUCT_CANONICAL_MAP: List<Pair<String, List<String>>> = listOf(
        "کیف پول و جاکارتی" to listOf("کیف پول", "جاکارتی", "کتی", "پاسپورتی"),
        "کیف اداری و لپ‌تاپ" to listOf("کیف اداری", "لپتاپ", "لپ تاپ", "دیپلمات", "کیف مردانه"),
        "کیف دوشی و زنانه" to listOf("کیف زنانه", "کیف دوشی", "توت بگ", "مجلسی زنانه"),
        "کوله چرم" to listOf("کوله", "کوله‌پشتی"),
        "کفش مجلسی" to listOf("کفش مجلسی", "آکسفورد", "دربی", "کالج", "لوفر", "داماد"),
        "کفش روزمره و کژوال" to listOf("کفش کژوال", "کفش روزمره", "کتانی چرم", "اسپرت چرم", "کفش طبی"),
        "نیم‌بوت و بوت" to listOf("نیم بوت", "نیم‌بوت", "بوت چرم", "چلسی", "پوتین"),
        "کمربند چرم" to listOf("کمربند", "سگک"),
        "ست هدیه چرم" to listOf("ست هدیه", "ست کادو", "جعبه هدیه", "ست مردانه", "ست زنانه"),
        "واکس و مراقبت چرم" to listOf("واکس", "روغن چرم", "اسپری ضدآب")
    )

    private val PAYMENT_CANONICAL_MAP: List<Pair<String, List<String>>> = listOf(
        "اسنپ‌پی" to listOf("اسنپ پی", "اسنپ‌پی", "snapppay", "snapp pay"),
        "ترب‌پی" to listOf("ترب پی", "ترب‌پی", "torobpay", "torob pay"),
        "دیجی‌پی" to listOf("دیجی پی", "دیجی‌پی", "digipay", "digi pay"),
        "زرین‌پال" to listOf("زرین پال", "زرین‌پال", "زرینپال", "zarinpal", "zarinp.al"),
        "آیدی‌پی" to listOf("آیدی پی", "آیدی‌پی", "ایدی پی", "idpay", "id pay"),
        "کیف پول بله" to listOf("کیف پول بله", "پرداخت بله", "فاکتور بله"),
        "کارت‌به‌کارت" to listOf("کارت به کارت", "کارت‌به‌کارت", "شماره کارت", "واریز کارت", "عابر بانک"),
        "درگاه آنلاین" to listOf("لینک پرداخت", "درگاه آنلاین", "پرداخت آنلاین", "پرداخت اینترنتی"),
        "پرداخت اقساطی" to listOf("قسطی", "اقساط", "اقساطی", "چند قسط")
    )

    private val PAYMENT_CONTEXT_HINTS = listOf(
        "پرداخت", "قسط", "اقساط", "خرید", "بخرم", "لینک", "درگاه", "حساب", "واریز", "فاکتور", "بدم", "بزنم", "کنم"
    )

    private val BUYING_INTENT_KEYWORDS = listOf(
        "سفارش", "می خوام", "میخوام", "بخرم", "خرید", "ثبت کن", "ارسال کن", "بفرستید", "آدرس", "فاکتور"
    )

    fun normalizePersianAndDigits(raw: String): String {
        val sb = StringBuilder(raw.length)
        for (ch in raw) {
            val mapped = when (ch) {
                in '۰'..'۹' -> ('0'.code + (ch.code - '۰'.code)).toChar()
                in '٠'..'٩' -> ('0'.code + (ch.code - '٠'.code)).toChar()
                'ي' -> 'ی'
                'ك' -> 'ک'
                'ة' -> 'ه'
                'ؤ' -> 'و'
                'إ', 'أ' -> 'ا'
                '\u200C' -> ' '
                else -> ch
            }
            sb.append(mapped.lowercaseChar())
        }
        return sb.toString().replace(Regex("\\s+"), " ").trim()
    }

    /**
     * Extracts Iranian mobile numbers (09xxxxxxxxx, +989xxxxxxxxx, 00989xxxxxxxxx, 989xxxxxxxxx)
     * supporting Persian & Arabic digits and common separators, normalized to 09xxxxxxxxx.
     */
    fun extractIranianMobiles(rawText: String): List<String> {
        val normalized = normalizePersianAndDigits(rawText)
        val result = linkedSetOf<String>()
        IRAN_MOBILE_REGEX.findAll(normalized).forEach { match ->
            val digitsOnly = match.value.filter { it.isDigit() }
            val canonical = when {
                digitsOnly.startsWith("0098") && digitsOnly.length == 14 -> "0" + digitsOnly.substring(4)
                digitsOnly.startsWith("98") && digitsOnly.length == 12 -> "0" + digitsOnly.substring(2)
                digitsOnly.startsWith("09") && digitsOnly.length == 11 -> digitsOnly
                else -> null
            }
            if (canonical != null && canonical.length == 11 && canonical.startsWith("09")) {
                result.add(canonical)
            }
        }
        return result.toList()
    }

    /**
     * Extracts valid shoe sizes strictly in range 35..47, ignoring digits inside phone numbers,
     * prices, tracking codes, or out-of-range numbers (<35 or >47).
     */
    fun extractShoeSizes(rawText: String): List<String> {
        var cleaned = normalizePersianAndDigits(rawText)
        // Strip mobile numbers & long numbers (prices, card numbers, postal codes) first
        cleaned = cleaned.replace(IRAN_MOBILE_REGEX, " ")
        cleaned = cleaned.replace(LONG_NUMBER_REGEX, " ")

        val result = linkedSetOf<String>()
        SHOE_SIZE_CANDIDATE_REGEX.findAll(cleaned).forEach { match ->
            val value = match.groupValues[1].toIntOrNull()
            if (value != null && value in 35..47) {
                // Guard against currency amounts like "45 تومن" or "40 هزار" or "38 درصد"
                val afterIdx = match.range.last + 1
                val suffix = cleaned.substring(afterIdx).trimStart()
                val looksLikeCurrencyOrPercent = listOf("تومان", "تومن", "هزار", "میلیون", "درصد", "%", "ساعت", "روز", "دقیقه")
                    .any { suffix.startsWith(it) }
                if (!looksLikeCurrencyOrPercent) {
                    result.add(value.toString())
                }
            }
        }
        return result.toList()
    }

    fun extractColors(rawText: String): List<String> {
        val norm = normalizePersianAndDigits(rawText)
        val result = linkedSetOf<String>()
        for ((canonical, variants) in COLOR_CANONICAL_MAP) {
            if (variants.any { norm.contains(normalizePersianAndDigits(it)) }) {
                result.add(canonical)
            }
        }
        return result.toList()
    }

    fun extractProducts(rawText: String, catalogTitles: List<String> = emptyList()): List<String> {
        val norm = normalizePersianAndDigits(rawText)
        val result = linkedSetOf<String>()
        for (title in catalogTitles) {
            val tNorm = normalizePersianAndDigits(title)
            if (tNorm.length >= 4 && norm.contains(tNorm)) {
                result.add(title.trim())
            }
        }
        for ((canonical, variants) in PRODUCT_CANONICAL_MAP) {
            if (variants.any { norm.contains(normalizePersianAndDigits(it)) }) {
                result.add(canonical)
            }
        }
        if (result.isEmpty()) {
            if (norm.contains("کفش")) result.add("کفش چرم")
            if (norm.contains("کیف")) result.add("کیف چرم")
        }
        return result.toList()
    }

    fun extractPaymentMethods(rawText: String): List<String> {
        val norm = normalizePersianAndDigits(rawText)
        val result = linkedSetOf<String>()
        for ((canonical, variants) in PAYMENT_CANONICAL_MAP) {
            if (variants.any { norm.contains(normalizePersianAndDigits(it)) }) {
                result.add(canonical)
            }
        }
        return result.toList()
    }

    /**
     * Detects a specific payment gateway explicitly requested by the customer in text or voice transcript
     * (e.g. "با اسنپ پرداخت کنم", "شماره کارت بفرست", "لینک زرین‌پال دارید؟").
     */
    fun detectRequestedGateway(rawText: String): GatewayType? {
        if (rawText.isBlank()) return null
        val norm = normalizePersianAndDigits(rawText)
        val hasPaymentContext = PAYMENT_CONTEXT_HINTS.any { norm.contains(it) }

        return when {
            listOf("اسنپ پی", "snapppay", "snapp pay", "اسنپپی").any { norm.contains(it) } ||
                (norm.contains("اسنپ") && hasPaymentContext) -> GatewayType.SNAPP_PAY

            listOf("ترب پی", "torobpay", "torob pay", "تربپی").any { norm.contains(it) } ||
                (norm.contains("ترب") && hasPaymentContext) -> GatewayType.TOROB_PAY

            listOf("دیجی پی", "digipay", "digi pay", "دیجیپی").any { norm.contains(it) } ||
                (norm.contains("دیجی") && hasPaymentContext) -> GatewayType.DIGIPAY

            listOf("زرین پال", "زرینپال", "zarinpal", "zarinp.al").any { norm.contains(it) } ->
                GatewayType.ZARINPAL

            listOf("آیدی پی", "ایدی پی", "idpay", "id pay").any { norm.contains(it) } ->
                GatewayType.IDPAY

            listOf("کیف پول بله", "پرداخت بله", "فاکتور بله", "با بله پرداخت").any { norm.contains(it) } ->
                GatewayType.BALE_WALLET

            listOf("کارت به کارت", "شماره کارت", "واریز کارت", "کارت بزنم", "کارت بفرست", "عابر بانک").any { norm.contains(it) } ->
                GatewayType.CARD_TO_CARD

            listOf("لینک اختصاصی", "لینک مستقیم پرداخت").any { norm.contains(it) } ->
                GatewayType.CUSTOM_LINK

            else -> null
        }
    }

    /**
     * Merges a new AI note into existing notes without duplicates (normalizes whitespace, punctuation, and case).
     */
    fun mergeDeduplicatedAiNotes(existing: List<String>, newNote: String?): List<String> {
        val cleanedNotes = LinkedHashMap<String, String>()
        fun addIfUnique(raw: String?) {
            val trimmed = raw?.trim().orEmpty()
            if (trimmed.isBlank()) return
            val fingerprint = normalizePersianAndDigits(trimmed)
                .replace(Regex("[^\\p{L}\\p{N}]+"), " ")
                .trim()
            if (fingerprint.isNotEmpty() && !cleanedNotes.containsKey(fingerprint)) {
                cleanedNotes[fingerprint] = trimmed
            }
        }
        existing.forEach { addIfUnique(it) }
        addIfUnique(newNote)
        return cleanedNotes.values.toList()
    }

    fun extractProfile(
        incomingMessages: List<IncomingBaleMessage>,
        existingAiNotes: List<String> = emptyList(),
        catalogTitles: List<String> = emptyList()
    ): ExtractedCustomerProfile {
        val combined = incomingMessages.joinToString("\n") { it.text }
        return ExtractedCustomerProfile(
            phones = extractIranianMobiles(combined),
            sizes = extractShoeSizes(combined),
            colors = extractColors(combined),
            products = extractProducts(combined, catalogTitles),
            paymentMethods = extractPaymentMethods(combined),
            aiNotes = mergeDeduplicatedAiNotes(existingAiNotes, null)
        )
    }

    fun calculateLeadScore(
        incomingMessages: List<IncomingBaleMessage>,
        outgoingCount: Int,
        profile: ExtractedCustomerProfile,
        isStarred: Boolean
    ): LeadScoreBreakdown {
        val base = 10
        val incomingCount = incomingMessages.size
        val coldPenalty = if (incomingCount == 0) -5 else 0

        val engagementBonus = (incomingCount * 4).coerceAtMost(20) +
            if (incomingCount > 0 && outgoingCount >= 1) 5 else 0

        val phoneBonus = if (profile.phones.isNotEmpty()) 15 else 0

        val combinedNorm = normalizePersianAndDigits(incomingMessages.joinToString(" ") { it.text })
        val buyingIntentBonus = if (BUYING_INTENT_KEYWORDS.any { combinedNorm.contains(it) }) 20 else 0

        val paymentBonus = if (profile.paymentMethods.isNotEmpty()) 15 else 0

        val productSpecBonus =
            (if (profile.products.isNotEmpty()) 5 else 0) +
                (if (profile.sizes.isNotEmpty()) 5 else 0) +
                (if (profile.colors.isNotEmpty()) 5 else 0)

        val hasMedia = incomingMessages.any {
            !it.photoFileId.isNullOrBlank() || !it.voiceFileId.isNullOrBlank()
        }
        val mediaBonus = if (hasMedia) 5 else 0

        val starBonus = if (isStarred) 10 else 0

        val rawTotal = base + coldPenalty + engagementBonus + phoneBonus +
            buyingIntentBonus + paymentBonus + productSpecBonus + mediaBonus + starBonus

        return LeadScoreBreakdown(
            totalScore = rawTotal.coerceIn(5, 100),
            baseScore = base,
            engagementBonus = engagementBonus,
            phoneBonus = phoneBonus,
            buyingIntentBonus = buyingIntentBonus,
            paymentBonus = paymentBonus,
            productSpecBonus = productSpecBonus,
            mediaBonus = mediaBonus,
            starBonus = starBonus,
            coldPenalty = coldPenalty
        )
    }

    fun stageForScore(score: Int, incomingCount: Int): CrmLeadStage = when {
        score >= 70 -> CrmLeadStage.HOT_LEAD
        score >= 50 || incomingCount >= 5 -> CrmLeadStage.REPEAT_VIP
        score >= 25 -> CrmLeadStage.INTERESTED
        else -> CrmLeadStage.NEW_INQUIRY
    }

    fun filterByFolder(
        threads: List<CrmCustomerThread>,
        folder: CrmFolder
    ): List<CrmCustomerThread> = when (folder) {
        CrmFolder.ALL -> threads
        CrmFolder.UNREAD -> threads.filter { it.isUnread }
        CrmFolder.STARRED -> threads.filter { it.isStarred }
        CrmFolder.HOT_LEADS -> threads.filter { it.leadScore >= 70 || it.leadStage == CrmLeadStage.HOT_LEAD }
        CrmFolder.PAYMENT_ORDERS -> threads.filter {
            it.primaryTopic == CrmTopic.PAYMENT || it.extractedProfile.paymentMethods.isNotEmpty()
        }
        CrmFolder.MEDIA_VOICE -> threads.filter { it.voiceCount > 0 || it.photoCount > 0 }
    }
}
