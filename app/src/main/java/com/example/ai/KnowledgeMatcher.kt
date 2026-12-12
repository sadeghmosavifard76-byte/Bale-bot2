package com.example.ai

import com.example.crm.JalaliCalendarUtil
import com.example.data.local.FolderedKnowledgeEntry
import com.example.data.local.database.entities.KnowledgeFolderEntity
import com.example.data.model.AiTrainingItem
import com.example.data.model.LeatherProduct
import com.example.data.model.formatToman

data class MatchedContextBundle(
    val managerTrainingMatches: List<AiTrainingItem>,
    val catalogMatches: List<LeatherProduct>,
    val knowledgeBankMatches: List<KnowledgeBankEntry>,
    val bestCatalogProduct: LeatherProduct?,
    val folderedKnowledgeMatches: List<FolderedKnowledgeEntry> = emptyList()
) {
    /**
     * Builds the strict priority-ordered prompt context sent on every AI sales turn:
     * 1) Manager's custom training (highest priority)
     * 2) Live Store Catalog (exact prices, stock, colors, sizes ONLY from here) + Active Payment Gateways
     * 3) Customer Profile & Persistent Order/Conversation State (DO NOT RE-ASK known fields)
     * 4) Full Single-Customer Conversation History (isolated strictly to this chatId)
     * 5) 200-item Leather Knowledge Bank
     */
    fun toPromptContext(
        shopName: String,
        singleCustomerHistory: String,
        customerProfileSummary: String = "",
        orderStateSummary: String = "",
        activeGatewaysSummary: String = "",
        customerNeedProfileSummary: String = ""
    ): String = buildString {
        appendLine("نام فروشگاه: $shopName")

        // Priority 1: Stage 9 Foldered Knowledge Base (versioned & dated, highest authority) + Legacy Manager Training
        if (folderedKnowledgeMatches.isNotEmpty()) {
            appendLine("\n[اولویت ۱ — پایگاه دانش پوشه‌بندی‌شده مدیر فروشگاه (جدیدترین نسخه معتبر)]:")
            folderedKnowledgeMatches.forEach { entry ->
                val jalaliDate = JalaliCalendarUtil.epochMsToJalali(entry.item.updatedAtEpochMs).format()
                appendLine("- [پوشه: ${entry.folderName} | نسخه v${entry.item.version} | تاریخ $jalaliDate] ${entry.item.title}: ${entry.item.content}")
            }
        }
        if (managerTrainingMatches.isNotEmpty()) {
            appendLine("\n[اولویت ۱ — آموزش‌ها و قوانین اختصاصی مدیر فروشگاه (مقدم بر همه)]:")
            managerTrainingMatches.forEach { item ->
                appendLine("- [${item.category}] ${item.title}: ${item.content}")
            }
        }

        // Priority 2: Live Catalog
        appendLine("\n[اولویت ۲ — کاتالوگ واقعی فروشگاه (قیمت، موجودی، رنگ و سایز فقط و فقط از این بخش مجاز است)]:")
        if (catalogMatches.isEmpty()) {
            appendLine("- محصول منطبق در کاتالوگ ثبت نشده است؛ هرگز قیمت، رنگ، سایز یا موجودی ساختگی اعلام نکن و شفاف بگو نیاز به بررسی با فروشنده دارد.")
        } else {
            catalogMatches.forEach { p ->
                val imgFlag = if (!p.imageUrl.isNullOrBlank()) "دارد" else "ندارد"
                val payFlag = if (!p.paymentUrl.isNullOrBlank()) "دارد" else "ندارد"
                val shortDesc = p.description.trim().replace("\n", " ").take(90)
                val descPart = if (shortDesc.isNotBlank()) " | توضیح: $shortDesc" else ""
                appendLine(
                    "- id=${p.id} | نام: ${p.title} | دسته: ${p.categoryEnum().faLabel} | چرم: ${p.leatherTypeEnum().faLabel} | " +
                        "قیمت دقیق: ${formatToman(p.priceToman)} | موجودی: ${p.stockCount} عدد | سایز: ${p.sizes.ifBlank { "—" }} | رنگ: ${p.colors.ifBlank { "—" }} | " +
                        "عکس: $imgFlag | لینک پرداخت: $payFlag$descPart"
                )
            }
        }

        // Priority 2.5: Active Configured Payment Gateways
        if (activeGatewaysSummary.isNotBlank()) {
            appendLine("\n[درگاه‌ها و روش‌های پرداخت فعال واقعی فروشگاه (هرگز درگاه دیگری حدس نزن)]:")
            appendLine(activeGatewaysSummary)
        }

        // Priority 3: Customer Profile, Need Profile & Order State
        if (customerProfileSummary.isNotBlank()) {
            appendLine("\n[پروفایل همین مشتری]:")
            appendLine(customerProfileSummary)
        }
        if (customerNeedProfileSummary.isNotBlank()) {
            appendLine("\n[نیازسنجی ثبت‌شده این مشتری (هرگز موارد مشخص‌شده زیر را دوباره نپرس!)]:")
            appendLine(customerNeedProfileSummary)
        }
        if (orderStateSummary.isNotBlank()) {
            appendLine("\n[وضعیت فعلی گفتگو و سفارش همین مشتری — هرگز اطلاعات قبلاً دریافت‌شده را دوباره نپرس!]:")
            appendLine(orderStateSummary)
        }

        // Priority 3: 200-entry Knowledge Bank
        if (knowledgeBankMatches.isNotEmpty()) {
            appendLine("\n[اولویت ۳ — دانش تخصصی مرتبط درباره چرم طبیعی و فروش]:")
            knowledgeBankMatches.forEach { kb ->
                appendLine("- (${kb.topic}) ${kb.answer}")
            }
        }

        // Priority 4: Full Single-Customer Conversation History (isolated strictly to this chatId)
        if (singleCustomerHistory.isNotBlank()) {
            appendLine("\n[اولویت ۴ — تاریخچه کامل مکالمه فقط همین مشتری (از قدیم به جدید)]:")
            appendLine(singleCustomerHistory.takeLast(6000))
        }
    }
}

/**
 * Matches and ranks context across Manager Training (Priority 1), Live Catalog + Cross-Sell (Priority 2),
 * and the 200-entry LeatherKnowledgeBank (Priority 3).
 */
object KnowledgeMatcher {

    private fun tokenize(raw: String): Set<String> =
        CustomerIntentAnalyzer.normalizePersian(raw)
            .split(" ", "،", ",", ".", "؟", "?", "!", "-", "_", "/", ":", "\n")
            .map { it.trim() }
            .filter { it.length >= 2 }
            .toSet()

    fun selectRelevantFolderedItems(
        customerMessage: String,
        intent: CustomerIntent?,
        entries: List<FolderedKnowledgeEntry>,
        maxItems: Int = 8
    ): List<FolderedKnowledgeEntry> {
        val active = entries.filter { it.item.enabled && it.item.content.isNotBlank() }
        if (active.isEmpty()) return emptyList()
        val normMsg = CustomerIntentAnalyzer.normalizePersian(customerMessage)
        val tokens = tokenize(customerMessage)

        val preferredFolderId = when (intent) {
            CustomerIntent.PRICE_INQUIRY -> KnowledgeFolderEntity.ID_PRICING
            CustomerIntent.ORDER_AND_SHIPPING -> KnowledgeFolderEntity.ID_SHIPPING
            CustomerIntent.PAYMENT_OR_INSTALLMENT -> KnowledgeFolderEntity.ID_PAYMENT
            CustomerIntent.WARRANTY_AND_EXCHANGE -> KnowledgeFolderEntity.ID_WARRANTY
            CustomerIntent.SIZE_GUIDE -> KnowledgeFolderEntity.ID_SIZING
            CustomerIntent.CARE_AND_MAINTENANCE -> KnowledgeFolderEntity.ID_CARE
            CustomerIntent.PHOTO_OR_CATALOG_REQUEST,
            CustomerIntent.LEATHER_AUTHENTICITY -> KnowledgeFolderEntity.ID_PRODUCTS
            else -> null
        }

        return active.map { entry ->
            val haystack = CustomerIntentAnalyzer.normalizePersian(
                "${entry.folderName} ${entry.item.title} ${entry.item.keywords} ${entry.item.content}"
            )
            var score = 0
            tokens.forEach { tok ->
                if (haystack.contains(tok)) score += 7
            }
            entry.item.keywords.split(",", "،").forEach { kw ->
                val cleanKw = CustomerIntentAnalyzer.normalizePersian(kw)
                if (cleanKw.length >= 2 && normMsg.contains(cleanKw)) score += 9
            }
            if (preferredFolderId != null && entry.item.folderId == preferredFolderId) {
                score += 12
            }
            if (entry.item.folderId == KnowledgeFolderEntity.ID_POLICIES && score == 0) {
                score += 2
            }
            // Prefer newer versions when tied
            val recencyTieBreaker = entry.item.version.coerceAtMost(20)
            entry to (score * 100 + recencyTieBreaker)
        }
            .filter { it.second > 0 }
            .sortedByDescending { it.second }
            .take(maxItems)
            .map { it.first }
    }

    fun matchContext(
        customerMessage: String,
        analysis: CustomerIntentAnalysis,
        trainingItems: List<AiTrainingItem>,
        catalogProducts: List<LeatherProduct>,
        knowledgeBank: List<KnowledgeBankEntry> = LeatherKnowledgeBank.entries,
        maxTraining: Int = 8,
        maxCatalog: Int = 12,
        maxBank: Int = 6,
        folderedEntries: List<FolderedKnowledgeEntry> = emptyList()
    ): MatchedContextBundle {
        val normMsg = CustomerIntentAnalyzer.normalizePersian(customerMessage)
        val tokens = tokenize(customerMessage)

        // Priority 1a: Stage 9 Foldered Knowledge Base
        val matchedFoldered = selectRelevantFolderedItems(
            customerMessage = customerMessage,
            intent = analysis.primaryIntent,
            entries = folderedEntries,
            maxItems = maxTraining
        )
        val folderedContentSet = matchedFoldered.map { it.item.content.trim() }.toSet()

        // Priority 1b: Legacy Manager Training (deduplicated against migrated foldered items)
        val activeTraining = trainingItems.filter {
            it.enabled && it.content.isNotBlank() && it.content.trim() !in folderedContentSet
        }
        val scoredTraining = activeTraining.map { item ->
            val haystack = CustomerIntentAnalyzer.normalizePersian("${item.category} ${item.title} ${item.content}")
            var score = 10 // Base priority boost so manager rules always lead
            tokens.forEach { tok -> if (haystack.contains(tok)) score += 6 }
            if (analysis.primaryIntent == CustomerIntent.PRICE_INQUIRY && haystack.contains("قیمت")) score += 5
            if (analysis.primaryIntent == CustomerIntent.PAYMENT_OR_INSTALLMENT && haystack.contains("اقساط")) score += 5
            if (analysis.primaryIntent == CustomerIntent.WARRANTY_AND_EXCHANGE && haystack.contains("گارانتی")) score += 5
            item to score
        }.sortedByDescending { it.second }.take(maxTraining).map { it.first }

        // Priority 2: Live Catalog (+ complementary upsell/cross-sell real products when available)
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
        val primaryMatches = scoredCatalog.take((maxCatalog - 2).coerceAtLeast(1)).map { it.first }.toMutableList()

        // Append up to 2 real in-stock complementary items (different category, e.g., belt/wallet/wax) for genuine cross-sell
        if (bestProduct != null && primaryMatches.size < maxCatalog) {
            val existingIds = primaryMatches.map { it.id }.toSet()
            val complementary = catalogProducts
                .filter { it.id !in existingIds && it.stockCount > 0L && it.categoryEnum() != bestProduct.categoryEnum() }
                .sortedByDescending { p ->
                    var compScore = if (p.featured) 2 else 0
                    val catName = p.categoryEnum().name
                    if (catName.contains("BELT") || catName.contains("WALLET") || catName.contains("ACCESSOR") || catName.contains("GIFT")) {
                        compScore += 5
                    }
                    if (bestProduct.colors.isNotBlank() && p.colors.contains(bestProduct.colors.split("،", ",").first().trim())) {
                        compScore += 3
                    }
                    compScore
                }
                .take(maxCatalog - primaryMatches.size)
            primaryMatches.addAll(complementary)
        }
        val selectedCatalog = primaryMatches.distinctBy { it.id }.take(maxCatalog)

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
            bestCatalogProduct = bestProduct,
            folderedKnowledgeMatches = matchedFoldered
        )
    }
}
