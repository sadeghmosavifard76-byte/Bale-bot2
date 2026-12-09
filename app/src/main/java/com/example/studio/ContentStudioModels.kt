package com.example.studio

import com.example.util.SecretMasker

/**
 * 7 Marketing Post Templates for Persian Leather Atelier Content Studio.
 */
enum class PostTemplate(
    val id: String,
    val labelFa: String,
    val subtitleFa: String,
    val promptGuidance: String
) {
    PRODUCT_LAUNCH(
        id = "product_launch",
        labelFa = "معرفی محصول جدید",
        subtitleFa = "رونمایی جذاب با تمرکز روی جزئیات دست‌دوز و جنس چرم",
        promptGuidance = "پست رونمایی محصول جدید با تیتر قدرتمند، بیان ویژگی‌های چرم طبیعی، حس لمس و دوخت، و دعوت به سفارش."
    ),
    LIMITED_OFFER(
        id = "limited_offer",
        labelFa = "فروش ویژه و محدود",
        subtitleFa = "ایجاد فوریت محترمانه برای موجودی محدود",
        promptGuidance = "پست فروش ویژه با تأکید بر موجودی محدود و فرصت سفارش سریع بدون اغراق یا ادعای غیرواقعی."
    ),
    LEATHER_CARE(
        id = "leather_care",
        labelFa = "آموزش نگهداری چرم",
        subtitleFa = "ارزش‌آفرینی تخصصی و اعتمادسازی برند",
        promptGuidance = "پست آموزشی کوتاه در ۳ نکته کاربردی برای افزایش عمر چرم طبیعی (واکس، رطوبت، نگهداری) با اشاره ملایم به محصولات برند."
    ),
    BEHIND_CRAFT(
        id = "behind_craft",
        labelFa = "داستان دست‌دوزی آتلیه",
        subtitleFa = "روایت هنر چرم‌دوزی و اصالت کارگاه",
        promptGuidance = "پست داستان‌سرایی از پشت‌صحنه برش، دوخت و انتخاب چرم گاوی طبیعی در آتلیه چرم با لحن اصیل."
    ),
    GIFT_GUIDE(
        id = "gift_guide",
        labelFa = "پیشنهاد هدیه لوکس",
        subtitleFa = "مناسب تولد، سالگرد و هدایای سازمانی",
        promptGuidance = "پست راهنمای هدیه برای معرفی این محصول چرمی به‌عنوان هدیه‌ای ماندگار با بسته‌بندی شکیل."
    ),
    CUSTOMER_STORY(
        id = "customer_story",
        labelFa = "رضایت و تجربه مشتری",
        subtitleFa = "تقویت اعتماد خریدار جدید",
        promptGuidance = "پست مبتنی بر اعتمادسازی و ویژگی‌هایی که مشتریان چرم طبیعی پس از استفاده طولانی از آن رضایت دارند."
    ),
    VIP_CHANNEL_UPDATE(
        id = "vip_channel_update",
        labelFa = "اطلاعیه کانال بله",
        subtitleFa = "کوتاه، خوش‌خوان و مناسب پیام‌رسان بله",
        promptGuidance = "پست کوتاه و ساختاریافته مخصوص کانال پیام‌رسان بله با بولت‌های تمیز، قیمت دقیق کاتالوگ و فراخوان ثبت سفارش."
    )
}

/**
 * 4 Brand Voice Tones for Content Studio.
 */
enum class PostTone(
    val id: String,
    val labelFa: String,
    val promptGuidance: String
) {
    LUXURY_ATELIER(
        id = "luxury_atelier",
        labelFa = "لوکس و آتلیه‌ای",
        promptGuidance = "لحن فاخر، آرام، باوقار و متناسب با برندهای چرم دست‌دوز اصیل."
    ),
    WARM_FRIENDLY(
        id = "warm_friendly",
        labelFa = "صمیمی و گرم",
        promptGuidance = "لحن صمیمی، محترمانه و نزدیک به مخاطب فارسی‌زبان بدون عامیانه شدن بیش‌ازحد."
    ),
    EXPERT_CRAFT(
        id = "expert_craft",
        labelFa = "تخصصی و اصیل",
        promptGuidance = "لحن کارشناسی درباره نوع چرم، یراق، دوخت و دوام محصول."
    ),
    DIRECT_CONVERSION(
        id = "direct_conversion",
        labelFa = "مستقیم و فروش‌محور",
        promptGuidance = "لحن شفاف، کوتاه و نتیجه‌گرا با تأکید بر قیمت واقعی، ارسال سریع و دکمه/روش ثبت سفارش."
    )
}

/**
 * Supported on-device Canvas poster dimensions.
 */
enum class PosterSize(
    val id: String,
    val labelFa: String,
    val widthPx: Int,
    val heightPx: Int
) {
    SQUARE_1080(
        id = "square_1080",
        labelFa = "مربعی ۱۰۸۰×۱۰۸۰",
        widthPx = 1080,
        heightPx = 1080
    ),
    PORTRAIT_1080_1350(
        id = "portrait_1080_1350",
        labelFa = "عمودی ۱۰۸۰×۱۳۵۰",
        widthPx = 1080,
        heightPx = 1350
    )
}

/**
 * 4 Curated Leather Atelier Poster Themes.
 */
enum class PosterTheme(
    val id: String,
    val labelFa: String,
    val bgTopColor: Int,
    val bgBottomColor: Int,
    val cardSurfaceColor: Int,
    val accentGoldColor: Int,
    val titleColor: Int,
    val bodyColor: Int,
    val badgeBgColor: Int,
    val badgeTextColor: Int
) {
    OBSIDIAN_GOLD(
        id = "obsidian_gold",
        labelFa = "مشکی چرم و طلا",
        bgTopColor = 0xFF1A1412.toInt(),
        bgBottomColor = 0xFF0E0B0A.toInt(),
        cardSurfaceColor = 0xD9241B17.toInt(),
        accentGoldColor = 0xFFD4A359.toInt(),
        titleColor = 0xFFF7EFE4.toInt(),
        bodyColor = 0xFFD9C7B4.toInt(),
        badgeBgColor = 0xFF3A291C.toInt(),
        badgeTextColor = 0xFFF2C97D.toInt()
    ),
    COGNAC_SADDLE(
        id = "cognac_saddle",
        labelFa = "عسلی زین‌دوز",
        bgTopColor = 0xFF5A311B.toInt(),
        bgBottomColor = 0xFF28140B.toInt(),
        cardSurfaceColor = 0xD93B1F11.toInt(),
        accentGoldColor = 0xFFE9BA72.toInt(),
        titleColor = 0xFFFFF8EE.toInt(),
        bodyColor = 0xFFF0D8BE.toInt(),
        badgeBgColor = 0xFF703E21.toInt(),
        badgeTextColor = 0xFFFFE6BA.toInt()
    ),
    PARCHMENT_IVORY(
        id = "parchment_ivory",
        labelFa = "کرم گالری روشن",
        bgTopColor = 0xFFF7F0E6.toInt(),
        bgBottomColor = 0xFFE8DAC6.toInt(),
        cardSurfaceColor = 0xE6FFFDF9.toInt(),
        accentGoldColor = 0xFF9C662B.toInt(),
        titleColor = 0xFF2B1C14.toInt(),
        bodyColor = 0xFF5A4132.toInt(),
        badgeBgColor = 0xFF2B1C14.toInt(),
        badgeTextColor = 0xFFF4D08F.toInt()
    ),
    ESPRESSO_EMERALD(
        id = "espresso_emerald",
        labelFa = "زمردی و اسپرسو",
        bgTopColor = 0xFF102822.toInt(),
        bgBottomColor = 0xFF1C1411.toInt(),
        cardSurfaceColor = 0xD9162E27.toInt(),
        accentGoldColor = 0xFFD8AF63.toInt(),
        titleColor = 0xFFF6F2EA.toInt(),
        bodyColor = 0xFFCDE0D8.toInt(),
        badgeBgColor = 0xFF23473D.toInt(),
        badgeTextColor = 0xFFF5D593.toInt()
    )
}

/**
 * Specification passed to [CanvasPosterGenerator].
 */
data class PosterSpec(
    val brandName: String,
    val title: String,
    val subtitle: String,
    val priceBadge: String,
    val footerCta: String,
    val size: PosterSize = PosterSize.SQUARE_1080,
    val theme: PosterTheme = PosterTheme.OBSIDIAN_GOLD,
    val isAiGeneratedVisualOrCopy: Boolean = false
)

/**
 * Result of Content Policy evaluation before publishing or sharing studio content.
 */
data class PolicyCheckResult(
    val allowed: Boolean,
    val blockedReasonsFa: List<String> = emptyList()
)

/**
 * Guard that prevents policy-violating, flagged, deceptive, or secret-leaking
 * content from being published to Bale channels or customers.
 */
object ContentPolicyGuard {

    private val PROHIBITED_KEYWORDS = listOf(
        "قمار",
        "شرط‌بندی",
        "شرطبندی",
        "کلاهبرداری",
        "جعل سند",
        "فیشینگ",
        "مواد مخدر",
        "سلاح گرم",
        "انفجار پول",
        "تضمین سود صددرصد",
        "تضمین سود ۱۰۰",
        "هرمی",
        "خشونت",
        "توهین",
        "نفرت‌پراکنی",
        "پشتیبانی جعلی"
    )

    private val DECEPTIVE_MEDICAL_OR_FINANCIAL_CLAIMS = listOf(
        "درمان قطعی سرطان",
        "داروی معجزه‌آسا",
        "دو برابر شدن سرمایه"
    )

    fun evaluateForPublish(
        title: String,
        body: String,
        isFlaggedOrReported: Boolean
    ): PolicyCheckResult {
        val reasons = mutableListOf<String>()
        val combined = "${title.trim()}\n${body.trim()}".trim()

        if (combined.isBlank()) {
            reasons += "متن محتوا خالی است و قابل انتشار نیست."
        }
        if (isFlaggedOrReported) {
            reasons += "این محتوا توسط شما گزارش/علامت‌گذاری شده است؛ پیش از اصلاح دستی و رفع گزارش امکان انتشار ندارد."
        }

        val normalized = combined.lowercase()
        val matchedProhibited = PROHIBITED_KEYWORDS.filter { normalized.contains(it.lowercase()) }
        if (matchedProhibited.isNotEmpty()) {
            reasons += "محتوا شامل عبارات مغایر با سیاست انتشار (${matchedProhibited.joinToString("، ")}) است."
        }

        val matchedDeceptive = DECEPTIVE_MEDICAL_OR_FINANCIAL_CLAIMS.filter { normalized.contains(it.lowercase()) }
        if (matchedDeceptive.isNotEmpty()) {
            reasons += "ادعای گمراه‌کننده شناسایی شد و پیش از اصلاح قابل انتشار نیست."
        }

        // Prevent accidental publication of raw 16-digit bank card numbers or bot tokens
        if (SecretMasker.sanitizeText(combined) != combined) {
            reasons += "اطلاعات محرمانه (شماره کارت بانکی یا توکن ربات) در متن تشخیص داده شد. برای امنیت، پیش از انتشار آن را حذف کنید."
        }

        return PolicyCheckResult(
            allowed = reasons.isEmpty(),
            blockedReasonsFa = reasons
        )
    }
}
