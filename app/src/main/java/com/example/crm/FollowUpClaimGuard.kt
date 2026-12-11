package com.example.crm

import com.example.data.model.LeatherProduct
import com.example.data.model.formatToman

/**
 * Enforces Stage 8 integrity rules on all automated follow-up and birthday messages:
 * 1. Strictly forbids fabricated scarcity/urgency claims (e.g., «فقط ۱ عدد باقی مونده», «فردا گرون میشه», «تخفیف فقط تا امشب»).
 * 2. Ensures each reminder is non-repetitive compared to [previousMessages].
 * 3. Provides grounded, honest, value-adding fallback messages if AI fails or produces a prohibited claim.
 */
object FollowUpClaimGuard {

    private val FORBIDDEN_CLAIM_PATTERNS = listOf(
        Regex("""فقط\s*[۰-۹0-9]+\s*(عدد|جفت|تعداد|تا)\s*(باقی|مونده|مانده|موجود)"""),
        Regex("""آخرین\s*(عدد|جفت|موجودی|تعداد|فرصت)"""),
        Regex("""(الان|تا\s*امشب|تا\s*ساعتی\s*دیگر|به‌زودی|زود)\s*(تموم|تمام)\s*(میشه|می‌شود|خواهد\s*شد)"""),
        Regex("""(فردا|هفته\s*آینده|به‌زودی)\s*(گرون|گران|افزایش\s*قیمت)"""),
        Regex("""تخفیف\s*(فقط|ویژه)?\s*تا\s*(امشب|ساعت|فردا|پایان\s*امروز)"""),
        Regex("""ظرفیت\s*(محدود|در\s*حال\s*تکمیل)"""),
        Regex("""عجله\s*کنید"""),
        Regex("""اگر\s*الان\s*سفارش\s*ندهید""")
    )

    fun containsFabricatedClaim(text: String): Boolean {
        val clean = normalizeForComparison(text)
        if (clean.isBlank()) return false
        return FORBIDDEN_CLAIM_PATTERNS.any { it.containsMatchIn(clean) }
    }

    fun isRepetitive(candidate: String, previousMessages: List<String>): Boolean {
        val normCandidate = normalizeForComparison(candidate)
        if (normCandidate.isBlank()) return true
        val candidateTokens = tokenize(normCandidate)
        return previousMessages.any { prev ->
            val normPrev = normalizeForComparison(prev)
            if (normPrev == normCandidate) return@any true
            val prevTokens = tokenize(normPrev)
            if (candidateTokens.isEmpty() || prevTokens.isEmpty()) return@any false
            val overlap = candidateTokens.intersect(prevTokens).size.toDouble() /
                maxOf(candidateTokens.size, prevTokens.size).toDouble()
            overlap >= 0.78
        }
    }

    /**
     * Validates an AI-generated follow-up message. If it contains any fabricated scarcity/urgency claim
     * or repeats a previous follow-up, replaces it with an honest, grounded, step-varied message.
     */
    fun sanitizeOrFallback(
        candidate: String?,
        stepIndex: Int,
        customerName: String,
        productContext: String,
        matchingProduct: LeatherProduct?,
        shopName: String,
        previousMessages: List<String>
    ): String {
        val trimmed = candidate?.trim().orEmpty()
        val isClean = trimmed.length >= 20 &&
            !containsFabricatedClaim(trimmed) &&
            !isRepetitive(trimmed, previousMessages)
        if (isClean) return trimmed

        return buildHonestGroundedFallback(
            stepIndex = stepIndex,
            customerName = customerName,
            productContext = productContext,
            matchingProduct = matchingProduct,
            shopName = shopName,
            previousMessages = previousMessages
        )
    }

    fun buildHonestGroundedFallback(
        stepIndex: Int,
        customerName: String,
        productContext: String,
        matchingProduct: LeatherProduct?,
        shopName: String,
        previousMessages: List<String>
    ): String {
        val greeting = if (customerName.isNotBlank()) "سلام $customerName عزیز،" else "سلام وقت بخیر،"
        val itemLabel = matchingProduct?.title?.takeIf { it.isNotBlank() }
            ?: productContext.trim().takeIf { it.isNotBlank() }
            ?: "محصول چرمی مدنظرتون"
        val stockFact = when {
            matchingProduct != null && matchingProduct.stockCount > 0 ->
                "در حال حاضر در موجودی فروشگاه هست (${formatToman(matchingProduct.priceToman)})."
            matchingProduct != null && matchingProduct.stockCount <= 0 ->
                "اگر دوست دارید مدل‌های مشابه موجود در کاتالوگ رو براتون معرفی کنم."
            else -> "هر زمان فرصت داشتید با کمال میل در کنارتون هستیم."
        }

        val candidates = listOf(
            "$greeting پیرو گفتگومون درباره «$itemLabel»، $stockFact اگر سوالی درباره جزئیات دوخت یا رنگ‌بندی دارید خوشحال می‌شم راهنمایی‌تون کنم.",
            "$greeting برای انتخاب دقیق‌تر «$itemLabel» می‌تونم راهنمای سایز و ابعاد دقیقش رو براتون بفرستم تا کاملاً مطمئن خرید کنید.",
            "$greeting اگه دوست دارید قبل از تصمیم‌گیری، مشخصات نوع چرم طبیعی و نحوه نگهداری «$itemLabel» رو بدونید، در خدمتم.",
            "$greeting در فروشگاه $shopName کنار «$itemLabel»، مدل‌های ست و مکمل هم داریم؛ اگر مایل بودید گزینه‌های متناسب با سلیقه‌تون رو بفرستم.",
            "$greeting می‌خواستم مطمئن شم درباره ارسال، زمان تحویل یا شیوه پرداخت «$itemLabel» ابهامی باقی نمونده باشه؛ هر سوالی بود بفرمایید.",
            "$greeting اگر هنوز بین چند مدل مردد هستید، کافیه بگید کاربرد اصلی‌تون چیه تا صادقانه بهترین گزینه از کاتالوگ $shopName رو مقایسه کنم.",
            "$greeting ممنون از همراهی‌تون با $shopName. هر زمان برای «$itemLabel» یا هر محصول چرم طبیعی دیگه نیاز به مشاوره داشتید، فقط کافیه پیام بدید."
        )

        val preferred = candidates[stepIndex.coerceAtLeast(0) % candidates.size]
        if (!isRepetitive(preferred, previousMessages)) return preferred
        return candidates.firstOrNull { !isRepetitive(it, previousMessages) }
            ?: "$greeting امیدوارم روز خوبی داشته باشید؛ هر زمان درباره «$itemLabel» در $shopName نیاز به راهنمایی داشتید در خدمتم."
    }

    private fun normalizeForComparison(raw: String): String = raw
        .replace('ي', 'ی')
        .replace('ك', 'ک')
        .replace('\u200C', ' ')
        .replace(Regex("\\s+"), " ")
        .trim()

    private fun tokenize(text: String): Set<String> = text
        .replace(Regex("[^\\p{L}\\p{N}\\s]"), " ")
        .split(Regex("\\s+"))
        .filter { it.length >= 2 }
        .toSet()
}
