package com.example.ai

import com.example.data.model.AiTrainingItem
import com.example.data.model.LeatherProduct
import com.example.data.model.formatToman

data class MatchedContextBundle(
    val managerTrainingMatches: List<AiTrainingItem>,
    val catalogMatches: List<LeatherProduct>,
    val knowledgeBankMatches: List<KnowledgeBankEntry>,
    val bestCatalogProduct: LeatherProduct?
) {
    /**
     * Builds the strict priority-ordered prompt context:
     * 1) Manager's custom training (highest priority)
     * 2) Live Store Catalog (exact prices & stock ONLY from here)
     * 3) 200-item Leather Knowledge Bank
     * 4) Single-customer recent conversation history (never other customers)
     */
    fun toPromptContext(
        shopName: String,
        singleCustomerHistory: String
    ): String = buildString {
        appendLine("نام فروشگاه: $shopName")

        // Priority 1: Manager Training
        if (managerTrainingMatches.isNotEmpty()) {
            appendLine("\n[اولویت ۱ — آموزش‌ها و قوانین اختصاصی مدیر فروشگاه (مقدم بر همه)]:")
            managerTrainingMatches.forEach { item ->
                appendLine("- [${item.category}] ${item.title}: ${item.content}")
            }
        }

        // Priority 2: Live Catalog
        appendLine("\n[اولویت ۲ — کاتالوگ واقعی فروشگاه (قیمت و موجودی فقط و فقط از این بخش مجاز است)]:")
        if (catalogMatches.isEmpty()) {
            appendLine("- محصول منطبق در کاتالوگ ثبت نشده است؛ هرگز قیمت یا موجودی ساختگی اعلام نکن و بگو برای قیمت/موجودی دقیق با فروشنده هماهنگ می‌شود.")
        } else {
            catalogMatches.forEach { p ->
                val imgFlag = if (!p.imageUrl.isNullOrBlank()) "دارد" else "ندارد"
                val payFlag = if (!p.paymentUrl.isNullOrBlank()) "دارد" else "ندارد"
                appendLine(
                    "- id=${p.id} | نام: ${p.title} | دسته: ${p.categoryEnum().faLabel} | چرم: ${p.leatherTypeEnum().faLabel} | " +
                        "قیمت دقیق: ${formatToman(p.priceToman)} | موجودی: ${p.stockCount} عدد | سایز: ${p.sizes} | رنگ: ${p.colors} | " +
                        "عکس: $imgFlag | لینک پرداخت: $payFlag"
                )
            }
        }

        // Priority 3: 200-entry Knowledge Bank
        if (knowledgeBankMatches.isNotEmpty()) {
            appendLine("\n[اولویت ۳ — مخزن دانش تخصصی چرم طبیعی]:")
            knowledgeBankMatches.forEach { kb ->
                appendLine("- (${kb.topic}) ${kb.answer}")
            }
        }

        // Priority 4: Single-Customer Conversation History
        if (singleCustomerHistory.isNotBlank()) {
            appendLine("\n[اولویت ۴ — سابقه اخیر مکالمه فقط همین مشتری]:")
            appendLine(singleCustomerHistory.take(1200))
        }
    }
}

/**
 * Matches and ranks context across Manager Training (Priority 1), Live Catalog (Priority 2),
 * and the 200-entry LeatherKnowledgeBank (Priority 3).
 */
object KnowledgeMatcher {

    private fun tokenize(raw: String): Set<String> =
        CustomerIntentAnalyzer.normalizePersian(raw)
            .split(" ", "،", ",", ".", "؟", "?", "!", "-", "_", "/", ":", "\n")
            .map { it.trim() }
            .filter { it.length >= 2 }
            .toSet()

    fun matchContext(
        customerMessage: String,
        analysis: CustomerIntentAnalysis,
        trainingItems: List<AiTrainingItem>,
        catalogProducts: List<LeatherProduct>,
        knowledgeBank: List<KnowledgeBankEntry> = LeatherKnowledgeBank.entries,
        maxTraining: Int = 8,
        maxCatalog: Int = 10,
        maxBank: Int = 5
    ): MatchedContextBundle {
        val normMsg = CustomerIntentAnalyzer.normalizePersian(customerMessage)
        val tokens = tokenize(customerMessage)

        // Priority 1: Manager Training (active items scored by relevance; always keep top relevant + general policies)
        val activeTraining = trainingItems.filter { it.enabled && it.content.isNotBlank() }
        val scoredTraining = activeTraining.map { item ->
            val haystack = CustomerIntentAnalyzer.normalizePersian("${item.category} ${item.title} ${item.content}")
            var score = 10 // Base priority boost so manager rules always lead
            tokens.forEach { tok -> if (haystack.contains(tok)) score += 6 }
            if (analysis.primaryIntent == CustomerIntent.PRICE_INQUIRY && haystack.contains("قیمت")) score += 5
            if (analysis.primaryIntent == CustomerIntent.PAYMENT_OR_INSTALLMENT && haystack.contains("اقساط")) score += 5
            if (analysis.primaryIntent == CustomerIntent.WARRANTY_AND_EXCHANGE && haystack.contains("گارانتی")) score += 5
            item to score
        }.sortedByDescending { it.second }.take(maxTraining).map { it.first }

        // Priority 2: Live Catalog
        val scoredCatalog = catalogProducts.map { p ->
            var score = 0
            val titleNorm = CustomerIntentAnalyzer.normalizePersian(p.title)
            val descNorm = CustomerIntentAnalyzer.normalizePersian(p.description)
            val colorNorm = CustomerIntentAnalyzer.normalizePersian(p.colors)
            val sizeNorm = CustomerIntentAnalyzer.normalizePersian(p.sizes)

            tokens.forEach { tok ->
                if (titleNorm.contains(tok)) score += 8
                if (descNorm.contains(tok)) score += 3
                if (colorNorm.contains(tok)) score += 4
                if (sizeNorm.contains(tok)) score += 3
            }
            if (analysis.detectedCategory != null && p.categoryEnum() == analysis.detectedCategory) score += 10
            if (analysis.detectedLeatherType != null && p.leatherTypeEnum() == analysis.detectedLeatherType) score += 6
            if (analysis.detectedColor != null && colorNorm.contains(analysis.detectedColor)) score += 5
            if (analysis.detectedSize != null && sizeNorm.contains(analysis.detectedSize)) score += 5
            if (p.featured) score += 1
            if (p.stockCount > 0L) score += 1
            p to score
        }.sortedByDescending { it.second }

        val bestProduct = scoredCatalog.firstOrNull()?.takeIf { it.second >= 6 }?.first
        val selectedCatalog = scoredCatalog.take(maxCatalog).map { it.first }

        // Priority 3: 200-entry Knowledge Bank
        val scoredBank = knowledgeBank.map { entry ->
            var score = 0
            val topicNorm = CustomerIntentAnalyzer.normalizePersian(entry.topic)
            val answerNorm = CustomerIntentAnalyzer.normalizePersian(entry.answer)

            entry.keywords.forEach { kw ->
                val kwNorm = CustomerIntentAnalyzer.normalizePersian(kw)
                if (kwNorm.isNotEmpty() && normMsg.contains(kwNorm)) {
                    score += 10
                } else if (kwNorm.length >= 2 && tokens.any { tok -> kwNorm.contains(tok) || tok.contains(kwNorm) }) {
                    score += 4
                }
            }
            tokens.forEach { tok ->
                if (topicNorm.contains(tok)) score += 4
                if (answerNorm.contains(tok)) score += 2
            }

            // Intent alignment boost
            when (analysis.primaryIntent) {
                CustomerIntent.SIZE_GUIDE -> if (topicNorm.contains("سایز")) score += 8
                CustomerIntent.LEATHER_AUTHENTICITY -> if (topicNorm.contains("اصالت") || topicNorm.contains("نوع چرم")) score += 8
                CustomerIntent.CARE_AND_MAINTENANCE -> if (topicNorm.contains("نگهداری")) score += 8
                CustomerIntent.PAYMENT_OR_INSTALLMENT -> if (topicNorm.contains("پرداخت")) score += 8
                CustomerIntent.ORDER_AND_SHIPPING -> if (topicNorm.contains("ارسال") || topicNorm.contains("سفارش")) score += 8
                CustomerIntent.WARRANTY_AND_EXCHANGE -> if (topicNorm.contains("گارانتی")) score += 8
                CustomerIntent.GIFT_SUGGESTION -> if (topicNorm.contains("هدیه") || topicNorm.contains("استایل")) score += 8
                CustomerIntent.GREETING -> if (entry.keywords.any { it == "سلام" }) score += 8
                else -> {}
            }
            entry to score
        }
            .filter { it.second > 0 }
            .sortedByDescending { it.second }
            .take(maxBank)
            .map { it.first }

        return MatchedContextBundle(
            managerTrainingMatches = scoredTraining,
            catalogMatches = selectedCatalog,
            knowledgeBankMatches = scoredBank,
            bestCatalogProduct = bestProduct
        )
    }
}
