package com.example.ai

import android.graphics.Bitmap
import android.util.Log
import com.example.BuildConfig
import com.example.data.model.BaleChannelPost
import com.example.data.model.LeatherType
import com.example.data.model.PendingChannelProduct
import com.example.data.model.ProductCategory
import com.example.util.SecretMasker
import kotlinx.coroutines.CancellationException
import org.json.JSONObject
import java.util.UUID

private const val TAG = "ChannelProductAi"

class ChannelProductAiExtractor(
    private val aiRepository: LeatherAiRepository
) {
    fun matchesConfiguredChannel(post: BaleChannelPost, configuredChannels: List<String>): Boolean {
        if (configuredChannels.isEmpty()) return false
        val postId = post.chatId.trim()
        val postUser = post.channelUsername.trim().removePrefix("@").lowercase()
        val postTitle = post.channelTitle.trim().lowercase()

        return configuredChannels.any { raw ->
            val target = raw.trim()
                .removePrefix("https://ble.ir/")
                .removePrefix("http://ble.ir/")
                .removePrefix("ble.ir/")
                .trimEnd('/')
            if (target == "*" || target == "همه") return@any true
            val cleanUser = target.removePrefix("@").lowercase()
            target == postId ||
                (postUser.isNotBlank() && cleanUser == postUser) ||
                (postTitle.isNotBlank() && cleanUser == postTitle)
        }
    }

    suspend fun extractProductDraft(
        post: BaleChannelPost,
        shopName: String,
        aiConfig: AiRequestConfig,
        localPhotoUri: String? = null,
        attachedBitmap: Bitmap? = null,
        forceIncludeAsProduct: Boolean = false
    ): PendingChannelProduct? {
        val rawText = post.text.trim()
        if (rawText.isBlank() && localPhotoUri.isNullOrBlank() && attachedBitmap == null) return null

        val heuristic = parseHeuristically(post = post, localPhotoUri = localPhotoUri)

        val aiJsonText = try {
            val prompt = buildExtractionPrompt(shopName = shopName, post = post, forceProduct = forceIncludeAsProduct)
            aiRepository.generateStructuredJsonPrompt(
                prompt = prompt,
                aiConfig = aiConfig,
                attachedBitmap = attachedBitmap
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (BuildConfig.DEBUG) {
                Log.w(TAG, "AI channel product extraction fallback: ${SecretMasker.safeMessage(e)}")
            }
            ""
        }

        if (aiJsonText.isBlank()) {
            return if (forceIncludeAsProduct || heuristic.priceToman > 0L || looksLikeProductPost(rawText)) {
                heuristic.copy(
                    aiCompleted = false,
                    aiNote = "استخراج سریع هوشمند (آفلاین) — لطفاً پیش از تایید بررسی کنید."
                )
            } else {
                null
            }
        }

        return mergeAiJsonWithHeuristic(
            rawJson = aiJsonText,
            heuristic = heuristic,
            forceIncludeAsProduct = forceIncludeAsProduct
        )
    }

    internal fun mergeAiJsonWithHeuristic(
        rawJson: String,
        heuristic: PendingChannelProduct,
        forceIncludeAsProduct: Boolean
    ): PendingChannelProduct? {
        val cleaned = extractFirstJsonObject(rawJson)
        val obj = runCatching { JSONObject(cleaned) }.getOrNull() ?: return heuristic

        val isProduct = obj.optBoolean("is_product", true)
        val confidence = obj.optInt("confidence", 85).coerceIn(1, 100)
        if (!isProduct && !forceIncludeAsProduct && confidence >= 65) {
            return null
        }

        val title = obj.optString("title", "").trim().ifBlank { heuristic.title }
        val categoryRaw = obj.optString("category", "").trim()
        val category = ProductCategory.entries.firstOrNull {
            it.name.equals(categoryRaw, ignoreCase = true) || it.faLabel == categoryRaw
        }?.name ?: heuristic.category

        val leatherRaw = obj.optString("leather_type", "").trim()
            .ifBlank { obj.optString("leatherType", "").trim() }
        val leatherType = LeatherType.entries.firstOrNull {
            it.name.equals(leatherRaw, ignoreCase = true) || it.faLabel == leatherRaw
        }?.name ?: heuristic.leatherType

        val aiPrice = obj.optLong("price_toman", -1L)
            .takeIf { it > 0L }
            ?: parsePersianPriceToman(obj.optString("price_toman", ""))
            .takeIf { it > 0L }
            ?: heuristic.priceToman

        val aiStock = obj.optLong("stock_count", -1L).takeIf { it >= 0L } ?: heuristic.stockCount
        val sizes = obj.optString("sizes", "").trim().ifBlank { heuristic.sizes }
        val colors = obj.optString("colors", "").trim().ifBlank { heuristic.colors }
        val description = obj.optString("description", "").trim().ifBlank { heuristic.description }
        val paymentUrl = obj.optString("payment_url", "").trim()
            .takeIf { it.startsWith("https://", ignoreCase = true) }
            ?: heuristic.paymentUrl
        val summaryNote = obj.optString("ai_note", "").trim()
            .ifBlank { "مشخصات محصول توسط هوش مصنوعی شناسایی و تکمیل شد." }

        return heuristic.copy(
            title = title,
            category = category,
            leatherType = leatherType,
            priceToman = aiPrice,
            stockCount = aiStock,
            sizes = sizes,
            colors = colors,
            description = description,
            paymentUrl = paymentUrl,
            aiCompleted = true,
            aiConfidence = confidence,
            aiNote = summaryNote
        )
    }

    internal fun parseHeuristically(
        post: BaleChannelPost,
        localPhotoUri: String? = null
    ): PendingChannelProduct {
        val text = post.text.trim()
        val lines = text.lines().map { it.trim() }.filter { it.isNotBlank() }
        val firstLineTitle = lines.firstOrNull()
            ?.replace(Regex("^[\\p{So}\\p{Sk}•\\-*✅🔥👜👞💼✨]+\\s*"), "")
            ?.take(72)
            ?.ifBlank { "محصول جدید کانال بله" }
            ?: "محصول جدید کانال بله"

        val normalized = normalizeDigits(text).lowercase()
        val category = inferCategory(normalized)
        val leatherType = inferLeatherType(normalized)
        val priceToman = parsePersianPriceToman(text)
        val colors = extractColors(text)
        val sizes = extractSizes(text)
        val paymentUrl = Regex("https://[^\\s]+", RegexOption.IGNORE_CASE).find(text)?.value
        val draftId = if (post.chatId.isNotBlank() && post.messageId > 0L) {
            "ch_${post.chatId}_${post.messageId}"
        } else {
            "ch_manual_${UUID.randomUUID().toString().take(8)}"
        }

        return PendingChannelProduct(
            id = draftId,
            sourceChannelId = post.chatId,
            sourceChannelUsername = post.channelUsername,
            sourceChannelTitle = post.channelTitle,
            sourceMessageId = post.messageId,
            rawPostText = text,
            title = firstLineTitle,
            category = category.name,
            leatherType = leatherType.name,
            priceToman = priceToman,
            stockCount = 5L,
            sizes = sizes,
            colors = colors,
            description = text.take(450),
            imageUrl = localPhotoUri ?: post.photoDownloadUrl,
            paymentUrl = paymentUrl,
            aiCompleted = false,
            aiConfidence = if (priceToman > 0L) 78 else 62,
            aiNote = "استخراج اولیه از متن پست کانال بله",
            capturedAtEpochMs = System.currentTimeMillis()
        )
    }

    private fun buildExtractionPrompt(
        shopName: String,
        post: BaleChannelPost,
        forceProduct: Boolean
    ): String {
        val safePost = SmartCustomerResponder.sanitizeCustomerDataTag(post.text.take(2500))
        val channelLabel = post.channelTitle.ifBlank { post.channelUsername }.ifBlank { post.chatId }
        return """
تو دستیار هوشمند ثبت خودکار محصول برای فروشگاه «$shopName» هستی.
یک پست از کانال بله («$channelLabel») دریافت شده است. متن پست (و در صورت وجود تصویر پیوست) را بررسی کن، تشخیص بده آیا معرفی یک محصول برای فروش است یا خیر، و تمام فیلدهای کاتالوگ محصول را هوشمندانه استخراج و تکمیل کن.
${if (forceProduct) "نکته: فروشنده این پست را صراحتاً به عنوان محصول ارسال کرده است، پس is_product را true قرار بده." else "اگر پست فقط پیام تبریک، اطلاعیه تعطیلی یا خبر غیرمرتبط بدون محصول است، is_product را false بگذار."}

فقط و فقط یک شیء JSON معتبر بدون توضیح اضافه برگردان با کلیدهای دقیق زیر:
{
  "is_product": true,
  "confidence": 92,
  "title": "نام کامل و جذاب فارسی محصول (کوتاه و شفاف)",
  "category": "یکی از: BAGS_WOMEN, BAGS_MEN, SHOES_FORMAL, SHOES_CASUAL, WALLETS, BELTS, GIFT_SETS, CARE",
  "leather_type": "یکی از: COWHIDE, GOATSKIN, CAMEL, NUBUCK, SUEDE",
  "price_toman": 4850000,
  "stock_count": 5,
  "sizes": "سایزها یا ابعاد استخراج‌شده یا استاندارد متناسب با مدل",
  "colors": "رنگ‌های ذکرشده در پست یا تصویر (با ویرگول فارسی)",
  "description": "توضیحات فنی و فروش‌پسند فارسی کامل‌شده در ۲ تا ۳ جمله دقیق بدون اغراق",
  "payment_url": "",
  "ai_note": "توضیح کوتاه فارسی درباره مواردی که هوش مصنوعی تشخیص داد و تکمیل کرد"
}

قواعد تبدیل قیمت:
- قیمت را حتماً به عدد صحیح «تومان» تبدیل کن (مثلاً «۴/۵ میلیون» -> 4500000، «۳،۲۰۰،۰۰۰ تومان» -> 3200000، «۴۵ میلیون ریال» -> 4500000).
- اگر قیمتی ذکر نشده بود، 0 بگذار و در ai_note بنویس قیمت نیاز به تکمیل دارد.

<channel_post_data>
$safePost
</channel_post_data>
        """.trimIndent()
    }

    companion object {
        fun looksLikeProductPost(text: String): Boolean {
            if (text.isBlank()) return false
            val lower = normalizeDigits(text).lowercase()
            val keywords = listOf(
                "قیمت", "تومان", "ریال", "سفارش", "سایز", "رنگ", "چرم",
                "کیف", "کفش", "کمربند", "کوله", "بوت", "لوفر", "ست هدیه",
                "موجود", "کد", "مدل", "جنس", "ارسال"
            )
            val hits = keywords.count { lower.contains(it) }
            return hits >= 2 || parsePersianPriceToman(text) > 0L
        }

        fun normalizeDigits(input: String): String {
            val sb = StringBuilder(input.length)
            for (ch in input) {
                when (ch) {
                    in '۰'..'۹' -> sb.append(('0'.code + (ch.code - '۰'.code)).toChar())
                    in '٠'..'٩' -> sb.append(('0'.code + (ch.code - '٠'.code)).toChar())
                    else -> sb.append(ch)
                }
            }
            return sb.toString()
        }

        fun parsePersianPriceToman(raw: String): Long {
            val norm = normalizeDigits(raw)
            val millionRegex = Regex("(\\d+(?:[./٫]\\d+)?)\\s*(?:میلیون|ملیون)")
            millionRegex.find(norm)?.let { match ->
                val num = match.groupValues[1].replace('/', '.').replace('٫', '.').toDoubleOrNull()
                if (num != null && num > 0.0) {
                    val isRial = norm.substring(match.range.first).take(30).contains("ریال")
                    val toman = (num * 1_000_000.0).toLong()
                    return if (isRial) toman / 10L else toman
                }
            }
            val thousandRegex = Regex("(\\d+(?:[./٫]\\d+)?)\\s*هزار")
            thousandRegex.find(norm)?.let { match ->
                val num = match.groupValues[1].replace('/', '.').replace('٫', '.').toDoubleOrNull()
                if (num != null && num > 0.0) {
                    val isRial = norm.substring(match.range.first).take(30).contains("ریال")
                    val toman = (num * 1_000.0).toLong()
                    return if (isRial) toman / 10L else toman
                }
            }
            val directPriceRegex = Regex("(?:قیمت\\s*[:：]?\\s*)?(\\d{1,3}(?:[,،._\\s]\\d{3})+|\\d{5,9})\\s*(تومان|تومن|ریال|ت\\b)?")
            for (m in directPriceRegex.findAll(norm)) {
                val digitsOnly = m.groupValues[1].filter(Char::isDigit)
                val value = digitsOnly.toLongOrNull() ?: continue
                val unit = m.groupValues[2]
                val hasPriceContext = unit.isNotBlank() ||
                    m.value.contains("قیمت") ||
                    value in 50_000L..500_000_000L
                if (hasPriceContext && value >= 10_000L) {
                    return if (unit == "ریال") value / 10L else value
                }
            }
            return 0L
        }

        private fun inferCategory(lower: String): ProductCategory = when {
            lower.contains("واکس") || lower.contains("فرچه") || lower.contains("مراقبت") -> ProductCategory.CARE
            lower.contains("ست هدیه") || lower.contains("پک هدیه") || lower.contains("کادو") -> ProductCategory.GIFT_SETS
            lower.contains("کمربند") -> ProductCategory.BELTS
            lower.contains("کیف پول") || lower.contains("جاکارتی") || lower.contains("پاسپورت") -> ProductCategory.WALLETS
            lower.contains("آکسفورد") || lower.contains("دربی") || (lower.contains("مجلسی") && lower.contains("کفش")) -> ProductCategory.SHOES_FORMAL
            lower.contains("کفش") || lower.contains("لوفر") || lower.contains("کتانی") || lower.contains("اسنیکر") || lower.contains("بوت") -> ProductCategory.SHOES_CASUAL
            lower.contains("زنانه") || lower.contains("دخترانه") || lower.contains("توت") || lower.contains("کراس") -> ProductCategory.BAGS_WOMEN
            else -> ProductCategory.BAGS_MEN
        }

        private fun inferLeatherType(lower: String): LeatherType = when {
            lower.contains("بزی") -> LeatherType.GOATSKIN
            lower.contains("شتر") -> LeatherType.CAMEL
            lower.contains("نبوک") -> LeatherType.NUBUCK
            lower.contains("جیر") -> LeatherType.SUEDE
            else -> LeatherType.COWHIDE
        }

        private fun extractColors(text: String): String {
            val palette = listOf(
                "مشکی", "عسلی", "قهوه‌ای", "قهوه ای", "زرشکی", "شتری",
                "سرمه‌ای", "سرمه ای", "سبز", "خاکی", "طوسی", "سفید",
                "کرم", "نسکافه‌ای", "گردویی", "کاراملی", "زیتونی"
            )
            return palette.filter { text.contains(it) }.distinct().joinToString("، ")
        }

        private fun extractSizes(text: String): String {
            val norm = normalizeDigits(text)
            val sizeLine = Regex("(?:سایز|ابعاد|اندازه)\\s*[:：]?\\s*([^\\n]+)").find(norm)
            if (sizeLine != null) {
                return sizeLine.groupValues[1].trim().take(60)
            }
            val rangeMatch = Regex("\\b(3[5-9]|4[0-6])\\s*(?:تا|-|الی)\\s*(3[6-9]|4[0-7])\\b").find(norm)
            if (rangeMatch != null) {
                return "${rangeMatch.groupValues[1]} تا ${rangeMatch.groupValues[2]}"
            }
            return ""
        }

        private fun extractFirstJsonObject(raw: String): String {
            val cleaned = raw.trim()
                .removePrefix("```json")
                .removePrefix("```")
                .removeSuffix("```")
                .trim()
            val start = cleaned.indexOf('{')
            val end = cleaned.lastIndexOf('}')
            return if (start >= 0 && end > start) cleaned.substring(start, end + 1) else cleaned
        }
    }
}
