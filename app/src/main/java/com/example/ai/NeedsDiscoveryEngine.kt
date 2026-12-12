package com.example.ai

import com.example.data.local.database.entities.CustomerNeedProfileEntity
import com.example.data.model.LeatherProduct
import com.example.data.model.LeatherType
import com.example.data.model.ProductCategory
import com.example.data.model.formatToman

data class RecommendedLeatherItem(
    val product: LeatherProduct,
    val reasonFa: String,
    val score: Int
)

data class ComplementaryLeatherItem(
    val product: LeatherProduct,
    val reasonFa: String
)

sealed interface NeedsDiscoveryDecision {
    /** Needs discovery feature is turned off in Settings. */
    data object Disabled : NeedsDiscoveryDecision

    /** Needs discovery already completed first recommendation or not applicable; delegate to full Sales AI. */
    data object DelegateToSalesAi : NeedsDiscoveryDecision

    /** Customer is in a hurry or "just looking" — skip questions and show top real bestsellers immediately. */
    data class ShowBestsellers(
        val bestsellers: List<RecommendedLeatherItem>,
        val complement: ComplementaryLeatherItem?
    ) : NeedsDiscoveryDecision

    /**
     * Customer asked directly for a price or specific product:
     * answer that question completely FIRST, then append ONE needs-discovery question with 3..5 quick buttons + «چیز دیگه».
     */
    data class AnswerInquiryThenAsk(
        val step: NeedsDiscoveryStep,
        val questionTextFa: String,
        val quickOptions: List<String>
    ) : NeedsDiscoveryDecision

    /** Ask ONE focused discovery question with 3..5 quick buttons + «چیز دیگه». */
    data class AskSingleQuestion(
        val step: NeedsDiscoveryStep,
        val questionTextFa: String,
        val quickOptions: List<String>,
        val acknowledgmentPrefixFa: String = ""
    ) : NeedsDiscoveryDecision

    /** Deliver 2..3 real catalog products with tailored per-customer reasons + 1 real complementary cross-sell item. */
    data class RecommendProducts(
        val primaryProducts: List<RecommendedLeatherItem>,
        val complement: ComplementaryLeatherItem?
    ) : NeedsDiscoveryDecision
}

/**
 * Deterministic + context-aware Needs Discovery Engine (Stage 6):
 * - Extracts all 11 need fields (explicit & implicit, e.g., «کیف دوشی زنانه» fills BOTH productType AND consumerGender)
 *   recording exact source & timestamp per field.
 * - Never re-asks already-known fields.
 * - Follows strict order: product/recipient -> usage -> size (shoes only) -> color -> polite budget (only if needed).
 * - Enforces max 2..3 questions (configurable) before delivering 2..3 tailored real catalog products + 1 complement.
 * - Handles direct price/product inquiries (answer first, then 1 question) and hurry/"just looking" (instant bestsellers).
 */
object NeedsDiscoveryEngine {

    private val PERSIAN_DIGITS_MAP = mapOf(
        '۰' to '0', '۱' to '1', '۲' to '2', '۳' to '3', '۴' to '4',
        '۵' to '5', '۶' to '6', '۷' to '7', '۸' to '8', '۹' to '9',
        '٠' to '0', '١' to '1', '٢' to '2', '٣' to '3', '٤' to '4',
        '٥' to '5', '٦' to '6', '٧' to '7', '٨' to '8', '٩' to '9'
    )

    private fun normalize(raw: String): String =
        CustomerIntentAnalyzer.normalizePersian(
            raw.map { PERSIAN_DIGITS_MAP[it] ?: it }.joinToString("")
        )

    private val HURRY_OR_BROWSING_SIGNALS = listOf(
        "عجله دارم", "وقت ندارم", "سریع بگو", "سریع نشون بده", "فوری بگو",
        "فقط نگاه", "فقط میبینم", "فقط ببینم", "فقط میخوام ببینم", "فقط دارم میبینم",
        "فقط چرخی", "فقط مرور", "سوال نپرس", "سؤال نپرس", "حوصله سوال", "حوصله سؤال",
        "پرفروش", "پر فروش", "محبوب ترین", "محبوب‌ترین", "بهترین مدل ها", "مدل های پرفروش"
    )

    fun isHurryOrBrowsingOnly(rawText: String): Boolean {
        val norm = normalize(rawText)
        if (norm.isBlank()) return false
        return HURRY_OR_BROWSING_SIGNALS.any { norm.contains(normalize(it)) }
    }

    fun isShoeProductType(productType: String): Boolean {
        val norm = normalize(productType)
        return listOf("کفش", "بوت", "نیم بوت", "نیم‌بوت", "کالج", "لوفر", "کتونی", "صندل", "پوتین").any {
            norm.contains(normalize(it))
        }
    }

    fun isDirectPriceOrProductInquiry(
        rawText: String,
        analysis: CustomerIntentAnalysis,
        catalogProducts: List<LeatherProduct>
    ): Boolean {
        val norm = normalize(rawText)
        if (norm.isBlank()) return false
        val hasExplicitPriceQuestion = listOf(
            "قیمت", "چنده", "چند تومن", "چند تومان", "تخفیف", "موجوده", "موجودی", "ارسال چقدر", "هزینه ارسال"
        ).any { norm.contains(it) }
        val isBudgetStatement = listOf("بودجه", "بودجم", "تا سقف", "رنج قیمتی").any { norm.contains(it) }
        if (isBudgetStatement && !hasExplicitPriceQuestion && !rawText.contains('؟') && !rawText.contains('?')) {
            return false
        }
        if (hasExplicitPriceQuestion) {
            return true
        }
        if (analysis.primaryIntent == CustomerIntent.PRICE_INQUIRY) return true
        // Check if customer explicitly mentioned a specific catalog product title (at least 2 meaningful tokens matching)
        val msgTokens = norm.split(" ", "،", ",", ".", "؟", "?").filter { it.length >= 3 }.toSet()
        if (msgTokens.size >= 2) {
            val matchedSpecific = catalogProducts.any { prod ->
                val titleTokens = normalize(prod.title).split(" ", "-", "_").filter { it.length >= 3 }
                val overlap = titleTokens.count { t -> t in msgTokens }
                overlap >= 2
            }
            if (matchedSpecific) return true
        }
        return false
    }

    /**
     * Extracts explicit AND implicit customer need fields from [rawText] (text or transcribed voice or button label)
     * and merges them into [existing], stamping EVERY updated field with [source] (or [SOURCE_AI_INFERRED] for implicit ones)
     * and [nowMs]. Previously captured fields are preserved unless explicitly updated.
     */
    fun extractFromMessage(
        rawText: String,
        existing: CustomerNeedProfileEntity,
        catalogProducts: List<LeatherProduct> = emptyList(),
        nowMs: Long = System.currentTimeMillis(),
        source: String = CustomerNeedProfileEntity.SOURCE_CUSTOMER_TEXT
    ): CustomerNeedProfileEntity {
        val trimmed = rawText.trim()
        if (trimmed.isEmpty()) return existing
        val norm = normalize(trimmed)

        var updated = existing
        var anyChanged = false

        fun applyField(
            currentVal: String,
            newVal: String?,
            fieldSource: String = source,
            setter: (CustomerNeedProfileEntity, String, String, Long) -> CustomerNeedProfileEntity
        ) {
            val cleanNew = newVal?.trim().orEmpty()
            if (cleanNew.isNotEmpty() && cleanNew != currentVal.trim()) {
                updated = setter(updated, cleanNew, fieldSource, nowMs)
                anyChanged = true
            }
        }

        // If customer previously tapped «چیز دیگه», capture their free-text reply directly into that awaited step first!
        val awaited = NeedsDiscoveryStep.fromCode(existing.awaitingOtherStep)
        if (awaited != null) {
            when (awaited) {
                NeedsDiscoveryStep.PRODUCT_RECIPIENT -> applyField(updated.productType, trimmed, source) { e, v, s, t ->
                    e.copy(productType = v, productTypeSource = s, productTypeUpdatedAt = t)
                }
                NeedsDiscoveryStep.USAGE -> applyField(updated.usage, trimmed, source) { e, v, s, t ->
                    e.copy(usage = v, usageSource = s, usageUpdatedAt = t)
                }
                NeedsDiscoveryStep.SIZE_FOOT_WIDTH -> applyField(updated.sizeAndFootWidth, trimmed, source) { e, v, s, t ->
                    e.copy(sizeAndFootWidth = v, sizeAndFootWidthSource = s, sizeAndFootWidthUpdatedAt = t)
                }
                NeedsDiscoveryStep.COLOR_MATCHING -> applyField(updated.colorAndMatching, trimmed, source) { e, v, s, t ->
                    e.copy(colorAndMatching = v, colorAndMatchingSource = s, colorAndMatchingUpdatedAt = t)
                }
                NeedsDiscoveryStep.BUDGET -> applyField(updated.budget, trimmed, source) { e, v, s, t ->
                    e.copy(budget = v, budgetSource = s, budgetUpdatedAt = t)
                }
            }
            updated = updated.copy(awaitingOtherStep = "")
            anyChanged = true
        }

        // 1. Recipient (برای چه کسی: خودش / هدیه)
        val detectedRecipient = detectRecipient(norm)
        applyField(updated.recipient, detectedRecipient, source) { e, v, s, t ->
            e.copy(recipient = v, recipientSource = s, recipientUpdatedAt = t)
        }

        // 2. Consumer Gender (مردانه / زنانه / مشترک) — also inferred from relationship words like پدرم/مادرم
        val (detectedGender, genderInferred) = detectGender(norm)
        applyField(
            updated.consumerGender,
            detectedGender,
            if (genderInferred && source == CustomerNeedProfileEntity.SOURCE_CUSTOMER_TEXT) CustomerNeedProfileEntity.SOURCE_AI_INFERRED else source
        ) { e, v, s, t ->
            e.copy(consumerGender = v, consumerGenderSource = s, consumerGenderUpdatedAt = t)
        }

        // 3. Age Group (optional)
        val detectedAge = detectAgeGroup(norm)
        applyField(updated.ageGroup, detectedAge, source) { e, v, s, t ->
            e.copy(ageGroup = v, ageGroupSource = s, ageGroupUpdatedAt = t)
        }

        // 4. Product Type (نوع محصول)
        val detectedProductType = detectProductType(norm, catalogProducts)
        applyField(updated.productType, detectedProductType, source) { e, v, s, t ->
            e.copy(productType = v, productTypeSource = s, productTypeUpdatedAt = t)
        }

        // 5. Usage (کاربرد) — also inferred implicitly from phrases like «کیف اداری» -> «اداری» or «کفش مجلسی» -> «مجلسی»
        val (detectedUsage, usageInferred) = detectUsage(norm, updated.recipient)
        applyField(
            updated.usage,
            detectedUsage,
            if (usageInferred && source == CustomerNeedProfileEntity.SOURCE_CUSTOMER_TEXT) CustomerNeedProfileEntity.SOURCE_AI_INFERRED else source
        ) { e, v, s, t ->
            e.copy(usage = v, usageSource = s, usageUpdatedAt = t)
        }

        // 6. Priority (اولویت: راحتی، رسمی بودن، دوام، سبکی، جاداری)
        val detectedPriority = detectPriority(norm)
        applyField(updated.priority, detectedPriority, source) { e, v, s, t ->
            e.copy(priority = v, prioritySource = s, priorityUpdatedAt = t)
        }

        // 7. Color & Matching (رنگ و ست)
        val detectedColor = detectColorAndMatching(norm)
        applyField(updated.colorAndMatching, detectedColor, source) { e, v, s, t ->
            e.copy(colorAndMatching = v, colorAndMatchingSource = s, colorAndMatchingUpdatedAt = t)
        }

        // 8. Size & Foot Width (سایز و پهنای پا برای کفش)
        val detectedSize = detectSizeAndFootWidth(norm)
        applyField(updated.sizeAndFootWidth, detectedSize, source) { e, v, s, t ->
            e.copy(sizeAndFootWidth = v, sizeAndFootWidthSource = s, sizeAndFootWidthUpdatedAt = t)
        }

        // 9. Carry Size / Laptop (اندازه وسایل)
        val detectedCarry = detectCarrySize(norm)
        applyField(updated.carrySize, detectedCarry, source) { e, v, s, t ->
            e.copy(carrySize = v, carrySizeSource = s, carrySizeUpdatedAt = t)
        }

        // 10. Budget (بودجه)
        val detectedBudget = detectBudget(norm)
        applyField(updated.budget, detectedBudget, source) { e, v, s, t ->
            e.copy(budget = v, budgetSource = s, budgetUpdatedAt = t)
        }

        // 11. Needed By / Urgency (زمان نیاز)
        val detectedNeededBy = detectNeededBy(norm)
        applyField(updated.neededBy, detectedNeededBy, source) { e, v, s, t ->
            e.copy(neededBy = v, neededBySource = s, neededByUpdatedAt = t)
        }

        if (isHurryOrBrowsingOnly(trimmed)) {
            updated = updated.copy(browsingOnly = true)
            anyChanged = true
        }

        return if (anyChanged) updated.copy(updatedAtEpochMs = nowMs) else existing
    }

    /**
     * Applies a quick-reply button selection (`nd:ans:<stepCode>:<optionIndex>`) and stamps the updated field(s)
     * with [CustomerNeedProfileEntity.SOURCE_CUSTOMER_BUTTON] and [nowMs].
     */
    fun applyButtonSelection(
        existing: CustomerNeedProfileEntity,
        step: NeedsDiscoveryStep,
        optionLabel: String,
        catalogProducts: List<LeatherProduct>,
        nowMs: Long = System.currentTimeMillis()
    ): CustomerNeedProfileEntity {
        val clean = optionLabel.trim()
        if (clean.isEmpty()) return existing

        // First run rich extractor with SOURCE_CUSTOMER_BUTTON (handles composite labels like «کیف مردانه برای خودم»)
        var updated = extractFromMessage(
            rawText = clean,
            existing = existing.copy(awaitingOtherStep = ""),
            catalogProducts = catalogProducts,
            nowMs = nowMs,
            source = CustomerNeedProfileEntity.SOURCE_CUSTOMER_BUTTON
        )

        // Ensure the primary field of THIS step is definitely populated even if the manager edited button text creatively
        val btnSrc = CustomerNeedProfileEntity.SOURCE_CUSTOMER_BUTTON
        updated = when (step) {
            NeedsDiscoveryStep.PRODUCT_RECIPIENT -> {
                if (updated.productType.isBlank()) {
                    updated.copy(productType = clean, productTypeSource = btnSrc, productTypeUpdatedAt = nowMs)
                } else updated
            }
            NeedsDiscoveryStep.USAGE -> {
                if (updated.usage.isBlank()) {
                    updated.copy(usage = clean, usageSource = btnSrc, usageUpdatedAt = nowMs)
                } else updated
            }
            NeedsDiscoveryStep.SIZE_FOOT_WIDTH -> {
                if (updated.sizeAndFootWidth.isBlank()) {
                    updated.copy(sizeAndFootWidth = clean, sizeAndFootWidthSource = btnSrc, sizeAndFootWidthUpdatedAt = nowMs)
                } else updated
            }
            NeedsDiscoveryStep.COLOR_MATCHING -> {
                if (updated.colorAndMatching.isBlank()) {
                    updated.copy(colorAndMatching = clean, colorAndMatchingSource = btnSrc, colorAndMatchingUpdatedAt = nowMs)
                } else updated
            }
            NeedsDiscoveryStep.BUDGET -> {
                if (updated.budget.isBlank()) {
                    updated.copy(budget = clean, budgetSource = btnSrc, budgetUpdatedAt = nowMs)
                } else updated
            }
        }
        return updated.copy(
            awaitingOtherStep = "",
            updatedAtEpochMs = nowMs
        )
    }

    /**
     * Decides the exact next action for the needs-discovery state machine:
     * - Hurry / «فقط نگاه می‌کنم» -> ShowBestsellers immediately (NO questions!)
     * - Direct price / product inquiry -> AnswerInquiryThenAsk (answer first, then 1 question if under cap)
     * - Already sent first recommendation -> DelegateToSalesAi
     * - Otherwise -> Ask next missing step in strict order up to `maxQuestionsBeforeRecommendation` (default 3, max 3),
     *   then RecommendProducts (2..3 real catalog products + 1 complement)!
     */
    fun decideNextStep(
        profile: CustomerNeedProfileEntity,
        settings: NeedsDiscoverySettings,
        customerMessage: String,
        analysis: CustomerIntentAnalysis,
        catalogProducts: List<LeatherProduct>,
        triggeredByDiscoveryButton: Boolean = false
    ): NeedsDiscoveryDecision {
        if (!settings.enabled) return NeedsDiscoveryDecision.Disabled
        if (catalogProducts.isEmpty()) return NeedsDiscoveryDecision.DelegateToSalesAi

        // Rule: Hurry or "just looking" -> skip questions, immediately show real bestsellers
        if (!triggeredByDiscoveryButton && isHurryOrBrowsingOnly(customerMessage)) {
            val bestsellers = pickBestsellers(catalogProducts)
            val complement = pickComplement(catalogProducts, bestsellers.map { it.product }, profile)
            return NeedsDiscoveryDecision.ShowBestsellers(bestsellers = bestsellers, complement = complement)
        }

        // If first recommendation was already sent and this isn't a discovery button click, let full Sales AI continue naturally
        if (profile.firstRecommendationSent && !triggeredByDiscoveryButton) {
            return NeedsDiscoveryDecision.DelegateToSalesAi
        }

        // Do not hijack payment / order / complaint / warranty / care / authenticity / size-guide specific conversations
        val bypassIntents = setOf(
            CustomerIntent.PAYMENT_OR_INSTALLMENT,
            CustomerIntent.ORDER_AND_SHIPPING,
            CustomerIntent.WARRANTY_AND_EXCHANGE,
            CustomerIntent.CARE_AND_MAINTENANCE,
            CustomerIntent.LEATHER_AUTHENTICITY
        )
        if (!triggeredByDiscoveryButton && analysis.primaryIntent in bypassIntents) {
            return NeedsDiscoveryDecision.DelegateToSalesAi
        }

        val maxQ = settings.effectiveMaxQuestions()
        val nextStep = findNextMissingStep(profile, catalogProducts)
        val answeringBudgetPrompt = profile.lastAskedStep == NeedsDiscoveryStep.BUDGET.code &&
            profile.budget.isNotBlank() &&
            !customerMessage.contains('؟') && !customerMessage.contains('?')
        val directInquiry = !triggeredByDiscoveryButton &&
            !answeringBudgetPrompt &&
            isDirectPriceOrProductInquiry(customerMessage, analysis, catalogProducts)

        // Rule: Direct price / specific product inquiry -> answer completely FIRST, then append 1 question (if under cap)
        if (directInquiry) {
            return if (nextStep != null && profile.questionsAskedCount < maxQ) {
                val tpl = settings.templateFor(nextStep)
                NeedsDiscoveryDecision.AnswerInquiryThenAsk(
                    step = nextStep,
                    questionTextFa = tpl.questionTextFa,
                    quickOptions = tpl.normalizedOptions()
                )
            } else {
                NeedsDiscoveryDecision.DelegateToSalesAi
            }
        }

        // Rule: If we hit max questions OR all relevant steps are answered OR profile is already rich enough after >=1 step -> Recommend!
        val reachedCap = profile.questionsAskedCount >= maxQ
        val readyToRecommend = nextStep == null || reachedCap ||
            (hasRichProfileForRecommendation(profile) && (profile.questionsAskedCount >= 1 || triggeredByDiscoveryButton))

        if (readyToRecommend && (profile.hasAnyNeedField() || reachedCap)) {
            val (primary, complement) = buildTailoredRecommendations(profile, catalogProducts)
            if (primary.isNotEmpty()) {
                return NeedsDiscoveryDecision.RecommendProducts(
                    primaryProducts = primary,
                    complement = complement
                )
            }
        }

        // Otherwise ask ONE focused question with 3..5 quick buttons + «چیز دیگه»
        val stepToAsk = nextStep ?: NeedsDiscoveryStep.PRODUCT_RECIPIENT
        val tpl = settings.templateFor(stepToAsk)
        val ackPrefix = buildNaturalAcknowledgment(profile)
        return NeedsDiscoveryDecision.AskSingleQuestion(
            step = stepToAsk,
            questionTextFa = tpl.questionTextFa,
            quickOptions = tpl.normalizedOptions(),
            acknowledgmentPrefixFa = ackPrefix
        )
    }

    /**
     * Finds the next unanswered step strictly in order:
     * 1) PRODUCT_RECIPIENT
     * 2) USAGE
     * 3) SIZE_FOOT_WIDTH (ONLY if productType is shoes/boots)
     * 4) COLOR_MATCHING
     * 5) BUDGET (ONLY if useful to narrow down catalog options)
     */
    fun findNextMissingStep(
        profile: CustomerNeedProfileEntity,
        catalogProducts: List<LeatherProduct>
    ): NeedsDiscoveryStep? {
        if (profile.productType.isBlank()) {
            return NeedsDiscoveryStep.PRODUCT_RECIPIENT
        }
        if (profile.usage.isBlank()) {
            return NeedsDiscoveryStep.USAGE
        }
        if (isShoeProductType(profile.productType) && profile.sizeAndFootWidth.isBlank()) {
            return NeedsDiscoveryStep.SIZE_FOOT_WIDTH
        }
        if (profile.colorAndMatching.isBlank()) {
            return NeedsDiscoveryStep.COLOR_MATCHING
        }
        if (profile.budget.isBlank() && shouldAskBudgetPoliteQuestion(catalogProducts)) {
            return NeedsDiscoveryStep.BUDGET
        }
        return null
    }

    private fun shouldAskBudgetPoliteQuestion(catalogProducts: List<LeatherProduct>): Boolean {
        val priced = catalogProducts.filter { it.priceToman > 0L }
        if (priced.size < 3) return false
        val minP = priced.minOf { it.priceToman }
        val maxP = priced.maxOf { it.priceToman }
        return maxP >= (minP * 13L) / 10L
    }

    private fun hasRichProfileForRecommendation(profile: CustomerNeedProfileEntity): Boolean {
        if (profile.productType.isBlank()) return false
        val needsShoeSize = isShoeProductType(profile.productType)
        if (needsShoeSize && profile.sizeAndFootWidth.isBlank()) return false
        val secondaryCount = listOf(
            profile.usage,
            profile.colorAndMatching,
            profile.budget,
            profile.priority,
            profile.carrySize
        ).count { it.isNotBlank() }
        return secondaryCount >= 2
    }

    private fun buildNaturalAcknowledgment(profile: CustomerNeedProfileEntity): String {
        val parts = mutableListOf<String>()
        if (profile.productType.isNotBlank()) parts.add(profile.productType)
        if (profile.consumerGender.isNotBlank() && !profile.productType.contains(profile.consumerGender)) {
            parts.add(profile.consumerGender)
        }
        if (profile.usage.isNotBlank() && !profile.productType.contains(profile.usage)) {
            parts.add("برای استفاده ${profile.usage}")
        }
        if (profile.colorAndMatching.isNotBlank()) {
            parts.add("رنگ ${profile.colorAndMatching}")
        }
        if (profile.sizeAndFootWidth.isNotBlank()) {
            parts.add(profile.sizeAndFootWidth)
        }
        return if (parts.isEmpty()) {
            "چشم، با کمال میل راهنماییتان می‌کنم."
        } else {
            "عالی! پس دنبال ${parts.take(3).joinToString(" ")} هستید."
        }
    }

    /**
     * Picks 2..3 real catalog products tailored to [profile] with explicit per-product reasons,
     * PLUS 1 real complementary cross-sell item (کمربند، کیف پول هم‌رنگ یا واکس/مراقبت چرم).
     */
    fun buildTailoredRecommendations(
        profile: CustomerNeedProfileEntity,
        catalogProducts: List<LeatherProduct>
    ): Pair<List<RecommendedLeatherItem>, ComplementaryLeatherItem?> {
        if (catalogProducts.isEmpty()) return emptyList<RecommendedLeatherItem>() to null

        val inStockOrAll = catalogProducts.filter { it.stockCount > 0L }.ifEmpty { catalogProducts }
        val budgetMaxToman = parseBudgetUpperToman(profile.budget)

        val scored = inStockOrAll.map { product ->
            val (score, reasons) = scoreProductForProfile(product, profile, budgetMaxToman)
            RecommendedLeatherItem(
                product = product,
                reasonFa = reasons.take(3).joinToString("، "),
                score = score
            )
        }.sortedWith(
            compareByDescending<RecommendedLeatherItem> { it.score }
                .thenByDescending { it.product.featured }
                .thenByDescending { it.product.stockCount }
        )

        val targetCount = when {
            scored.size >= 3 -> 3
            scored.size == 2 -> 2
            else -> scored.size
        }
        val primary = scored.take(targetCount)
        val complement = pickComplement(catalogProducts, primary.map { it.product }, profile)
        return primary to complement
    }

    fun pickBestsellers(catalogProducts: List<LeatherProduct>): List<RecommendedLeatherItem> {
        if (catalogProducts.isEmpty()) return emptyList()
        val pool = catalogProducts.filter { it.stockCount > 0L }.ifEmpty { catalogProducts }
        val sorted = pool.sortedWith(
            compareByDescending<LeatherProduct> { it.featured }
                .thenByDescending { it.stockCount }
        )
        val count = if (sorted.size >= 3) 3 else sorted.size
        return sorted.take(count).map { p ->
            val reason = buildString {
                if (p.featured) append("از مدل‌های پرفروش و محبوب فروشگاه")
                else append("از مدل‌های پرطرفدار و آماده ارسال")
                append(" با ${p.leatherTypeEnum().faLabel}")
                if (p.colors.isNotBlank()) append(" (رنگ: ${p.colors.take(28)})")
            }
            RecommendedLeatherItem(product = p, reasonFa = reason, score = if (p.featured) 100 else 50)
        }
    }

    private fun pickComplement(
        allCatalog: List<LeatherProduct>,
        primaryProducts: List<LeatherProduct>,
        profile: CustomerNeedProfileEntity
    ): ComplementaryLeatherItem? {
        val primaryIds = primaryProducts.map { it.id }.toSet()
        val primaryCategories = primaryProducts.map { it.categoryEnum() }.toSet()
        val candidates = allCatalog.filter { it.id !in primaryIds && it.stockCount > 0L }
            .ifEmpty { allCatalog.filter { it.id !in primaryIds } }
        if (candidates.isEmpty()) return null

        val targetColorNorm = normalize(profile.colorAndMatching)
        val primaryColorNorm = normalize(primaryProducts.firstOrNull()?.colors.orEmpty())

        val best = candidates.maxByOrNull { p ->
            var s = 0
            val cat = p.categoryEnum()
            val titleNorm = normalize(p.title)
            val colorNorm = normalize(p.colors)
            if (cat == ProductCategory.WALLETS || cat == ProductCategory.BELTS || cat == ProductCategory.CARE) {
                s += 30
            }
            if (listOf("واکس", "مراقبت", "کرم چرم", "کمربند", "کیف پول", "جاکارتی").any { titleNorm.contains(it) }) {
                s += 25
            }
            if (cat !in primaryCategories) s += 15
            if (targetColorNorm.isNotBlank() && colorNorm.contains(targetColorNorm.split(" ").first())) {
                s += 18
            } else if (primaryColorNorm.isNotBlank() && colorNorm.isNotBlank()) {
                val firstColor = primaryColorNorm.split("،", ",", " ").firstOrNull { it.length >= 3 }
                if (firstColor != null && colorNorm.contains(firstColor)) s += 10
            }
            if (p.featured) s += 4
            s
        } ?: return null

        val titleNorm = normalize(best.title)
        val reason = when {
            titleNorm.contains("واکس") || titleNorm.contains("مراقبت") || titleNorm.contains("کرم") ->
                "برای حفظ نرمی، براقیت و افزایش عمر چرم طبیعی خریدتان عالی است."
            best.categoryEnum() == ProductCategory.BELTS || titleNorm.contains("کمربند") ->
                "برای ست کردن شیک کنار انتخابتان، یک کمربند چرم طبیعی هم‌سبک پیشنهاد می‌شود."
            best.categoryEnum() == ProductCategory.WALLETS || titleNorm.contains("کیف پول") || titleNorm.contains("جاکارتی") ->
                "ست کردن کیف پول هم‌رنگ کنار محصول اصلی، استایلتان را کامل‌تر و شیک‌تر می‌کند."
            else ->
                "یک مکمل کاربردی از چرم طبیعی که به زیبایی کنار انتخابتان ست می‌شود."
        }
        return ComplementaryLeatherItem(product = best, reasonFa = reason)
    }

    private fun scoreProductForProfile(
        product: LeatherProduct,
        profile: CustomerNeedProfileEntity,
        budgetMaxToman: Long?
    ): Pair<Int, List<String>> {
        var score = if (product.featured) 6 else 2
        val reasons = mutableListOf<String>()

        val titleNorm = normalize(product.title)
        val descNorm = normalize(product.description)
        val colorsNorm = normalize(product.colors)
        val sizesNorm = normalize(product.sizes)
        val fullText = "$titleNorm $descNorm ${normalize(product.categoryEnum().faLabel)}"

        // 1. Product Type match
        val prodTypeNorm = normalize(profile.productType)
        if (prodTypeNorm.isNotBlank()) {
            val isShoeWanted = isShoeProductType(prodTypeNorm)
            val isShoeProd = product.categoryEnum() in setOf(ProductCategory.SHOES_FORMAL, ProductCategory.SHOES_CASUAL) ||
                isShoeProductType(product.title)
            val isBagWanted = prodTypeNorm.contains("کیف") || prodTypeNorm.contains("کوله")
            val isBagProd = product.categoryEnum() in setOf(ProductCategory.BAGS_MEN, ProductCategory.BAGS_WOMEN, ProductCategory.WALLETS) ||
                titleNorm.contains("کیف") || titleNorm.contains("کوله")
            val isBeltWanted = prodTypeNorm.contains("کمربند")
            val isWalletWanted = prodTypeNorm.contains("کیف پول") || prodTypeNorm.contains("جاکارتی")

            when {
                isWalletWanted && (product.categoryEnum() == ProductCategory.WALLETS || titleNorm.contains("کیف پول")) -> {
                    score += 40
                    reasons.add("دقیقاً مطابق نیاز شما به ${profile.productType}")
                }
                isBeltWanted && (product.categoryEnum() == ProductCategory.BELTS || titleNorm.contains("کمربند")) -> {
                    score += 40
                    reasons.add("دقیقاً مطابق نیاز شما به کمربند چرم طبیعی")
                }
                isShoeWanted && isShoeProd -> {
                    score += 36
                    reasons.add("متناسب با درخواست ${profile.productType}")
                }
                isBagWanted && isBagProd -> {
                    score += 36
                    if (prodTypeNorm.contains("دوشی") && fullText.contains("دوشی")) score += 12
                    if (prodTypeNorm.contains("اداری") && (fullText.contains("اداری") || fullText.contains("لپ"))) score += 12
                    if (prodTypeNorm.contains("کوله") && fullText.contains("کوله")) score += 12
                    reasons.add("هماهنگ با انتخاب ${profile.productType}")
                }
                prodTypeNorm.contains("هدیه") && (product.categoryEnum() == ProductCategory.GIFT_SETS || product.featured) -> {
                    score += 32
                    reasons.add("گزینه‌ای شیک و ارزشمند برای هدیه")
                }
            }
        }

        // 2. Gender match
        val genderNorm = normalize(profile.consumerGender)
        if (genderNorm.isNotBlank()) {
            val matchesWomen = genderNorm.contains("زن") &&
                (product.categoryEnum() == ProductCategory.BAGS_WOMEN || fullText.contains("زنانه"))
            val matchesMen = genderNorm.contains("مرد") &&
                (product.categoryEnum() == ProductCategory.BAGS_MEN || fullText.contains("مردانه"))
            if (matchesWomen || matchesMen) {
                score += 22
                reasons.add("طراحی‌شده ویژه استایل ${profile.consumerGender}")
            }
        }

        // 3. Usage match
        val usageNorm = normalize(profile.usage)
        if (usageNorm.isNotBlank()) {
            val usageMatched = when {
                usageNorm.contains("اداری") -> fullText.contains("اداری") || fullText.contains("لپ") || fullText.contains("رسمی") || product.categoryEnum() == ProductCategory.SHOES_FORMAL
                usageNorm.contains("مجلسی") || usageNorm.contains("مهمانی") -> fullText.contains("مجلسی") || fullText.contains("رسمی") || product.categoryEnum() == ProductCategory.SHOES_FORMAL
                usageNorm.contains("روزمره") || usageNorm.contains("اسپرت") -> fullText.contains("روزمره") || fullText.contains("دوشی") || fullText.contains("اسپرت") || product.categoryEnum() == ProductCategory.SHOES_CASUAL
                usageNorm.contains("دانشگاه") || usageNorm.contains("سفر") -> fullText.contains("کوله") || fullText.contains("دوشی") || fullText.contains("سفر") || fullText.contains("جادار")
                usageNorm.contains("هدیه") -> product.categoryEnum() == ProductCategory.GIFT_SETS || product.categoryEnum() == ProductCategory.WALLETS || product.featured
                else -> false
            }
            if (usageMatched) {
                score += 18
                reasons.add("بسیار مناسب برای استفاده ${profile.usage}")
            }
        }

        // 4. Color match
        val colorNorm = normalize(profile.colorAndMatching)
        if (colorNorm.isNotBlank() && colorsNorm.isNotBlank()) {
            val colorTokens = colorNorm.split(" ", "،", ",", "و").filter { it.length >= 3 }
            val matchedColor = colorTokens.firstOrNull { colorsNorm.contains(it) }
            if (matchedColor != null) {
                score += 18
                reasons.add("موجود در رنگ دلخواه شما (${profile.colorAndMatching})")
            }
        }

        // 5. Shoe size match
        val sizeNorm = normalize(profile.sizeAndFootWidth)
        if (sizeNorm.isNotBlank() && sizesNorm.isNotBlank()) {
            val digitMatch = Regex("\\b(3[5-9]|4[0-7])\\b").find(sizeNorm)?.value
            if (digitMatch != null && sizesNorm.contains(digitMatch)) {
                score += 16
                reasons.add("موجود در سایز $digitMatch")
            }
        }

        // 6. Carry size / laptop match
        val carryNorm = normalize(profile.carrySize)
        if (carryNorm.isNotBlank() && (fullText.contains("لپ") || fullText.contains("اداری") || fullText.contains("جادار") || fullText.contains("کوله"))) {
            score += 14
            reasons.add("فضای مناسب برای ${profile.carrySize}")
        }

        // 7. Priority match
        val prioNorm = normalize(profile.priority)
        if (prioNorm.isNotBlank()) {
            when {
                prioNorm.contains("دوام") && product.leatherTypeEnum() in setOf(LeatherType.COWHIDE, LeatherType.CAMEL) -> {
                    score += 12
                    reasons.add("دوام بسیار بالا به لطف ${product.leatherTypeEnum().faLabel}")
                }
                prioNorm.contains("سبک") && product.leatherTypeEnum() == LeatherType.GOATSKIN -> {
                    score += 12
                    reasons.add("وزن سبک و لطیف با ${product.leatherTypeEnum().faLabel}")
                }
                prioNorm.contains("راحت") && (product.categoryEnum() == ProductCategory.SHOES_CASUAL || fullText.contains("راحت") || fullText.contains("طبی")) -> {
                    score += 12
                    reasons.add("قالب راحت مناسب استفاده طولانی")
                }
                prioNorm.contains("رسمی") && (product.categoryEnum() == ProductCategory.SHOES_FORMAL || fullText.contains("اداری") || fullText.contains("رسمی")) -> {
                    score += 12
                    reasons.add("ظاهر شیک و کاملاً رسمی")
                }
            }
        }

        // 8. Budget match
        if (budgetMaxToman != null && product.priceToman > 0L) {
            if (product.priceToman <= budgetMaxToman) {
                score += 16
                reasons.add("کاملاً هماهنگ با بودجه شما")
            } else if (product.priceToman <= (budgetMaxToman * 12L) / 10L) {
                score += 6
            } else {
                score -= 10
            }
        }

        if (reasons.isEmpty()) {
            reasons.add("ساخته‌شده از ${product.leatherTypeEnum().faLabel} با کیفیت دوخت عالی و موجودی آماده ارسال")
        }
        return score to reasons
    }

    /** Formats the final tailored recommendation text (2..3 products + 1 complement) cleanly in Persian. */
    fun formatRecommendationMessage(
        shopName: String,
        profile: CustomerNeedProfileEntity,
        primaryProducts: List<RecommendedLeatherItem>,
        complement: ComplementaryLeatherItem?,
        isBestsellersMode: Boolean = false
    ): String = buildString {
        if (isBestsellersMode) {
            appendLine("با کمال میل! بدون معطلی این چند مدل پرفروش و آماده ارسال $shopName را ببینید:")
        } else {
            val summaryBits = listOfNotNull(
                profile.productType.takeIf { it.isNotBlank() },
                profile.consumerGender.takeIf { it.isNotBlank() && !profile.productType.contains(it) },
                profile.usage.takeIf { it.isNotBlank() }?.let { "برای $it" },
                profile.colorAndMatching.takeIf { it.isNotBlank() }?.let { "رنگ $it" },
                profile.sizeAndFootWidth.takeIf { it.isNotBlank() }
            ).take(4)
            if (summaryBits.isNotEmpty()) {
                appendLine("بر اساس نیاز شما (${summaryBits.joinToString("، ")}) این ${primaryProducts.size} مدل واقعی از کاتالوگ $shopName بهترین انتخاب هستند:")
            } else {
                appendLine("این ${primaryProducts.size} مدل چرم طبیعی از کاتالوگ $shopName بهترین گزینه‌ها برای شما هستند:")
            }
        }
        appendLine()
        primaryProducts.forEachIndexed { idx, item ->
            val p = item.product
            appendLine("${idx + 1}) ${p.title}")
            appendLine("   • چرم: ${p.leatherTypeEnum().faLabel} | قیمت دقیق: ${formatToman(p.priceToman)}")
            if (p.colors.isNotBlank()) appendLine("   • رنگ‌ها: ${p.colors}")
            if (p.sizes.isNotBlank() && isShoeProductType(p.title)) appendLine("   • سایزهای موجود: ${p.sizes}")
            appendLine("   • چرا مناسب شماست: ${item.reasonFa}")
            appendLine()
        }
        if (complement != null) {
            val c = complement.product
            appendLine("✨ پیشنهاد مکمل برای کامل‌تر شدن استایل:")
            appendLine("• ${c.title} (${formatToman(c.priceToman)}) — ${complement.reasonFa}")
            appendLine()
        }
        append("روی دکمه هر مدل زیر بزنید تا مشخصات کامل، عکس و گزینه ثبت سفارش برایتان باز شود.")
    }.trim()

    /** Builds a natural spoken Persian voice script (<= 40 seconds) for the recommendation message. */
    fun formatRecommendationVoiceScript(
        shopName: String,
        primaryProducts: List<RecommendedLeatherItem>,
        complement: ComplementaryLeatherItem?,
        isBestsellersMode: Boolean = false
    ): String = buildString {
        if (isBestsellersMode) {
            append("سلام، بدون معطلی پرفروش‌ترین مدل‌های آماده ارسال $shopName را برایتان فرستادم. ")
        } else {
            append("بر اساس سلیقه و نیازی که گفتید، ")
            append("${primaryProducts.size} مدل عالی از چرم طبیعی $shopName برایتان انتخاب کردم. ")
        }
        primaryProducts.forEachIndexed { idx, item ->
            val ord = when (idx) {
                0 -> "مدل اول"
                1 -> "مدل دوم"
                else -> "مدل سوم"
            }
            append("$ord، ${item.product.title} با قیمت ${formatToman(item.product.priceToman)} که ${item.reasonFa}. ")
        }
        if (complement != null) {
            append("به عنوان مکمل هم ${complement.product.title} کنارش خیلی شیک ست می‌شود. ")
        }
        append("هر مدلی پسندتان شد روی دکمه‌اش بزنید تا عکس و ثبت سفارش برایتان باز شود.")
    }.trim()

    // ---- Field Detectors ----

    private fun detectRecipient(norm: String): String? = when {
        listOf("هدیه", "کادو", "سوپرایز", "سورپرایز", "تولد", "ولنتاین", "سالگرد", "روز پدر", "روز مادر", "روز مرد", "روز زن",
            "برای همسرم", "واسه همسرم", "برای پدرم", "برای بابام", "برای مادرم", "برای مامانم", "برای دوستم", "برای برادرم", "برای خواهرم", "برای نامزدم", "برای شوهرم", "برای خانمم")
            .any { norm.contains(it) } -> "هدیه"
        listOf("برای خودم", "واسه خودم", "مال خودم", "استفاده شخصی", "شخصی خودم").any { norm.contains(it) } -> "برای خودش"
        else -> null
    }

    private fun detectGender(norm: String): Pair<String?, Boolean> = when {
        listOf("زنانه", "خانومانه", "بانوان", "دخترانه", "برای خانم", "برای خانمم").any { norm.contains(it) } -> "زنانه" to false
        listOf("مردانه", "آقایان", "پسرانه", "برای آقا").any { norm.contains(it) } -> "مردانه" to false
        listOf("مادرم", "مامانم", "خواهرم", "دخترم", "روز مادر", "روز زن").any { norm.contains(it) } -> "زنانه" to true
        listOf("پدرم", "بابام", "برادرم", "پسرم", "شوهرم", "داماد", "روز پدر", "روز مرد").any { norm.contains(it) } -> "مردانه" to true
        listOf("مشترک", "یونیسکس", "اسپرت مشترک").any { norm.contains(it) } -> "مشترک" to false
        else -> null to false
    }

    private fun detectAgeGroup(norm: String): String? = when {
        listOf("نوجوان", "دبیرستانی").any { norm.contains(it) } -> "نوجوان"
        listOf("جوان", "جوون", "دانشجو", "بیست ساله", "۲۰ ساله").any { norm.contains(it) } -> "جوان"
        listOf("میانسال", "چهل ساله", "۴۰ ساله", "پنجاه ساله", "۵۰ ساله", "سنگین و رسمی").any { norm.contains(it) } -> "میانسال"
        listOf("مسن", "سالمند", "پدربزرگ", "مادربزرگ", "شصت ساله", "۶۰ ساله").any { norm.contains(it) } -> "بزرگسال / مسن"
        else -> null
    }

    private fun detectProductType(norm: String, catalogProducts: List<LeatherProduct>): String? = when {
        norm.contains("کیف دوشی") || norm.contains("دوشی") -> "کیف دوشی"
        norm.contains("کیف اداری") || norm.contains("کیف لپ") || norm.contains("کیف مهندسی") || norm.contains("کیف دیپلمات") -> "کیف اداری و لپ‌تاپ"
        norm.contains("کوله پشتی") || norm.contains("کوله") -> "کوله‌پشتی چرم"
        norm.contains("کیف پول") || norm.contains("جاکارتی") || norm.contains("جا کارتی") -> "کیف پول و جاکارتی"
        norm.contains("کیف پاسپورت") || norm.contains("کیف دستی") || norm.contains("پاسپورتی") -> "کیف دستی و پاسپورتی"
        norm.contains("کیف مجلسی") -> "کیف مجلسی"
        norm.contains("نیم بوت") || norm.contains("نیم‌بوت") || norm.contains("بوت") || norm.contains("پوتین") -> "بوت و نیم‌بوت چرم"
        norm.contains("کفش مجلسی") || norm.contains("کفش رسمی") || norm.contains("کفش اداری") -> "کفش مجلسی"
        norm.contains("کفش روزمره") || norm.contains("کفش اسپرت") || norm.contains("کفش راحتی") || norm.contains("کالج") || norm.contains("لوفر") -> "کفش روزمره و کالج"
        norm.contains("کفش") -> "کفش چرم طبیعی"
        norm.contains("کمربند") -> "کمربند چرم"
        norm.contains("ست هدیه") || norm.contains("پک هدیه") || norm.contains("هدیه شیک چرم") -> "ست هدیه چرم"
        norm.contains("واکس") || norm.contains("کرم چرم") || norm.contains("مراقبت چرم") -> "محصول مراقبت و واکس چرم"
        norm.contains("کیف") -> "کیف چرم طبیعی"
        else -> {
            // Check if customer directly mentioned a catalog product title
            val matched = catalogProducts.firstOrNull { p ->
                val pNorm = normalize(p.title)
                pNorm.length >= 4 && norm.contains(pNorm)
            }
            matched?.categoryEnum()?.faLabel
        }
    }

    private fun detectUsage(norm: String, knownRecipient: String): Pair<String?, Boolean> {
        val explicit = mutableListOf<String>()
        if (norm.contains("روزمره") || norm.contains("هر روز") || norm.contains("دم دستی")) explicit.add("روزمره")
        if (norm.contains("اداری") || norm.contains("محل کار") || norm.contains("شرکت") || norm.contains("سر کار") || norm.contains("مهندسی")) explicit.add("اداری")
        if (norm.contains("مجلسی") || norm.contains("عروسی") || norm.contains("رسمی")) explicit.add("مجلسی")
        if (norm.contains("مهمانی") || norm.contains("مهمونی") || norm.contains("دورهمی")) explicit.add("مهمانی")
        if (norm.contains("سفر") || norm.contains("مسافرت")) explicit.add("سفر")
        if (norm.contains("دانشگاه") || norm.contains("دانشجو") || norm.contains("کلاس")) explicit.add("دانشگاه")
        if (norm.contains("اسپرت") || norm.contains("کژوال") || norm.contains("پیاده روی") || norm.contains("پیاده‌روی")) explicit.add("اسپرت")
        if (norm.contains("هدیه") || norm.contains("کادو") || norm.contains("تولد")) explicit.add("هدیه")

        if (explicit.isNotEmpty()) {
            return explicit.distinct().take(2).joinToString(" و ") to false
        }
        if (knownRecipient == "هدیه") {
            return "هدیه" to true
        }
        return null to false
    }

    private fun detectPriority(norm: String): String? {
        val items = mutableListOf<String>()
        if (listOf("راحت", "طبی", "نرم", "اذیت نکنه").any { norm.contains(it) }) items.add("راحتی")
        if (listOf("رسمی", "شیک", "کلاسیک", "لاکچری").any { norm.contains(it) }) items.add("رسمی بودن")
        if (listOf("دوام", "محکم", "عمر بالا", "با دوام", "مقاوم", "ضخیم", "کیفیت چرم").any { norm.contains(it) }) items.add("دوام و کیفیت")
        if (listOf("سبک", "وزن کم", "سنگین نباشه").any { norm.contains(it) }) items.add("سبکی")
        if (listOf("جادار", "فضای زیاد", "بزرگ", "جیب زیاد").any { norm.contains(it) }) items.add("جاداری")
        return items.takeIf { it.isNotEmpty() }?.distinct()?.joinToString("، ")
    }

    private fun detectColorAndMatching(norm: String): String? {
        val colors = listOf(
            "مشکی" to "مشکی",
            "سیاه" to "مشکی",
            "قهوه ای" to "قهوه‌ای",
            "قهوه‌ای" to "قهوه‌ای",
            "شکلاتی" to "شکلاتی",
            "عسلی" to "عسلی",
            "شتری" to "شتری",
            "زرشکی" to "زرشکی",
            "سرمه ای" to "سرمه‌ای",
            "سرمه‌ای" to "سرمه‌ای",
            "طوسی" to "طوسی",
            "کرم" to "کرم",
            "سفید" to "سفید",
            "سبز" to "سبز",
            "زیتونی" to "زیتونی",
            "عنابی" to "عنابی",
            "تیره" to "رنگ تیره",
            "روشن" to "رنگ روشن"
        )
        val matched = colors.filter { (kw, _) -> norm.contains(normalize(kw)) }.map { it.second }.distinct()
        if (matched.isEmpty()) return null
        val isMatchingReq = norm.contains("ست ") || norm.contains("ست کنم") || norm.contains("ست بشه") || norm.contains("هماهنگ")
        val base = matched.take(2).joinToString(" / ")
        return if (isMatchingReq) "ست $base" else base
    }

    private fun detectSizeAndFootWidth(norm: String): String? {
        val sizeRangeMatch = Regex("(3[5-9]|4[0-7])\\s*(?:تا|-)\\s*(3[5-9]|4[0-7])").find(norm)
        val singleSizeMatch = if (sizeRangeMatch == null) {
            Regex("(?:سایز|شماره|پا)?\\s*\\b(3[5-9]|4[0-7])\\b").find(norm)
        } else null

        val width = when {
            listOf("پنجه پهن", "پهن", "پام پهنه", "قالب راحت").any { norm.contains(it) } -> "پنجه پهن"
            listOf("پنجه باریک", "باریک", "لاغر").any { norm.contains(it) } -> "پنجه باریک"
            listOf("استاندارد", "معمولی").any { norm.contains(it) } && (sizeRangeMatch != null || singleSizeMatch != null) -> "قالب استاندارد"
            else -> null
        }

        val sizePart = when {
            sizeRangeMatch != null -> "سایز ${sizeRangeMatch.groupValues[1]} تا ${sizeRangeMatch.groupValues[2]}"
            singleSizeMatch != null -> {
                val hasSizeContext = listOf("سایز", "پا", "کفش", "بوت", "شماره").any { norm.contains(it) } ||
                    norm.trim().matches(Regex("^(3[5-9]|4[0-7])$"))
                if (hasSizeContext) "سایز ${singleSizeMatch.groupValues[1]}" else null
            }
            else -> null
        }

        return when {
            sizePart != null && width != null -> "$sizePart ($width)"
            sizePart != null -> sizePart
            width != null -> width
            else -> null
        }
    }

    private fun detectCarrySize(norm: String): String? {
        val laptopMatch = Regex("(?:لپ ?تاپ|لپتاپ)\\s*(1[3-7](?:\\.\\d)?)?").find(norm)
        if (laptopMatch != null) {
            val inch = laptopMatch.groupValues[1].trim()
            return if (inch.isNotEmpty()) "لپ‌تاپ $inch اینچ" else "لپ‌تاپ"
        }
        return when {
            norm.contains("تبلت") || norm.contains("آیپد") -> "تبلت و مدارک"
            norm.contains("a4") || norm.contains("مدارک") || norm.contains("زونکن") || norm.contains("پرونده") -> "مدارک A4 و پرونده"
            norm.contains("کتاب") || norm.contains("جزوه") -> "کتاب و جزوه"
            norm.contains("وسایل کم") || norm.contains("فقط گوشی") || norm.contains("مینی") -> "وسایل سبک و روزمره"
            else -> null
        }
    }

    private fun detectBudget(norm: String): String? {
        if (norm.contains("اقتصادی") || norm.contains("مقرون")) return "اقتصادی (تا ۲ میلیون)"
        if (norm.contains("میان‌رده") || norm.contains("میان رده")) return "میان‌رده (۲ تا ۴ میلیون)"
        if (norm.contains("لوکس") || norm.contains("بالای 4 میلیون")) return "لوکس (بالای ۴ میلیون)"
        if (norm.contains("کیفیت چرم مهم") || norm.contains("مهم نیست قیمت") || norm.contains("بودجه مهم نیست")) {
            return "کیفیت مهم‌تر از قیمت"
        }
        val rangeMatch = Regex("(\\d+(?:\\.\\d+)?)\\s*(?:تا|-)\\s*(\\d+(?:\\.\\d+)?)\\s*میلیون").find(norm)
        if (rangeMatch != null) {
            return "${rangeMatch.groupValues[1]} تا ${rangeMatch.groupValues[2]} میلیون تومان"
        }
        val upToMatch = Regex("(?:تا|حدود|حداکثر|زیر|نهایت|بودجه|سقف)\\s*(\\d+(?:\\.\\d+)?)\\s*میلیون").find(norm)
        if (upToMatch != null) {
            return "تا ${upToMatch.groupValues[1]} میلیون تومان"
        }
        val plainMillion = Regex("\\b(\\d+(?:\\.\\d+)?)\\s*میلیون\\b").find(norm)
        if (plainMillion != null) {
            return "حدود ${plainMillion.groupValues[1]} میلیون تومان"
        }
        val hundredThousand = Regex("(?:تا|حدود|زیر)?\\s*(\\d{3,4})\\s*هزار").find(norm)
        if (hundredThousand != null) {
            return "حدود ${hundredThousand.groupValues[1]} هزار تومان"
        }
        return null
    }

    private fun parseBudgetUpperToman(budget: String): Long? {
        if (budget.isBlank()) return null
        val norm = normalize(budget)
        val nums = Regex("(\\d+(?:\\.\\d+)?)").findAll(norm).mapNotNull { it.groupValues[1].toDoubleOrNull() }.toList()
        if (nums.isEmpty()) return null
        val upper = nums.maxOrNull() ?: return null
        return when {
            norm.contains("میلیون") -> (upper * 1_000_000.0).toLong()
            norm.contains("هزار") -> (upper * 1_000.0).toLong()
            upper >= 100_000.0 -> upper.toLong()
            else -> null
        }
    }

    private fun detectNeededBy(norm: String): String? = when {
        listOf("امروز", "فوری", "همین الان", "تا شب").any { norm.contains(it) } -> "فوری (امروز)"
        listOf("فردا", "پس فردا", "پس‌فردا").any { norm.contains(it) } -> "فردا / پس‌فردا"
        listOf("همین هفته", "آخر هفته", "پنجشنبه", "جمعه").any { norm.contains(it) } -> "همین هفته"
        listOf("هفته دیگه", "هفته آینده", "هفته بعد").any { norm.contains(it) } -> "هفته آینده"
        listOf("ماه آینده", "ماه بعد", "عید", "نوروز").any { norm.contains(it) } -> "ماه آینده / مناسبت پیش‌رو"
        else -> null
    }
}
