package com.example.data.model

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp
import java.text.NumberFormat
import java.util.Locale

enum class ProductCategory(val faLabel: String) {
    BAGS_WOMEN("کیف زنانه"),
    BAGS_MEN("کیف مردانه و اداری"),
    SHOES_FORMAL("کفش مجلسی"),
    SHOES_CASUAL("کفش روزمره و کژوال"),
    WALLETS("کیف پول و جاکارتی"),
    BELTS("کمربند و اکسسوری"),
    GIFT_SETS("ست هدیه چرم"),
    CARE("واکس و مراقبت چرم");

    companion object {
        fun fromRaw(raw: String): ProductCategory =
            entries.firstOrNull { it.name == raw } ?: BAGS_MEN
    }
}

enum class LeatherType(val faLabel: String) {
    COWHIDE("چرم گاوی طبیعی"),
    GOATSKIN("چرم بزی طبیعی"),
    CAMEL("چرم شتر طبیعی"),
    NUBUCK("چرم نبوک"),
    SUEDE("چرم جیر طبیعی");

    companion object {
        fun fromRaw(raw: String): LeatherType =
            entries.firstOrNull { it.name == raw } ?: COWHIDE
    }
}

enum class MatchType(val faLabel: String) {
    CONTAINS("شامل کلمه کلیدی"),
    EXACT("تطابق دقیق"),
    STARTS_WITH("شروع با کلمه");

    companion object {
        fun fromRaw(raw: String): MatchType =
            entries.firstOrNull { it.name == raw } ?: CONTAINS
    }
}

enum class RuleCategory(val faLabel: String) {
    SALES("فروش و قیمت"),
    SIZING("راهنمای سایز"),
    LEATHER_CARE("مراقبت و اصالت چرم"),
    SHIPPING("ارسال و مرجوعی"),
    PAYMENT("پرداخت و سفارش"),
    GENERAL("عمومی و خوش‌آمدگویی");

    companion object {
        fun fromRaw(raw: String): RuleCategory =
            entries.firstOrNull { it.name == raw } ?: GENERAL
    }
}

enum class GatewayType(val faLabel: String) {
    BALE_WALLET("بله (کیف پول / فاکتور)"),
    BALE_INVOICE("فاکتور بومی بله"),
    SNAPP_PAY("اسنپ‌پی"),
    TOROB_PAY("ترب‌پی"),
    DIGIPAY("دیجی‌پی"),
    CARD_TO_CARD("کارت‌به‌کارت"),
    ZARINPAL("زرین‌پال"),
    IDPAY("آیدی‌پی"),
    CUSTOM_LINK("لینک اختصاصی");

    companion object {
        /** The 8 distinct payment methods exposed in UI and Strategy Registry. */
        val PRIMARY_EIGHT: List<GatewayType> = listOf(
            BALE_WALLET,
            SNAPP_PAY,
            TOROB_PAY,
            DIGIPAY,
            CARD_TO_CARD,
            ZARINPAL,
            IDPAY,
            CUSTOM_LINK
        )

        fun fromRaw(raw: String): GatewayType =
            entries.firstOrNull { it.name == raw } ?: BALE_WALLET
    }
}

enum class PaymentStatus(val faLabel: String, val stageIndex: Int) {
    PENDING("ایجادشده (در انتظار پرداخت)", 0),
    PAID("پرداخت‌شده", 1),
    CONFIRMED("تأییدشده", 2),
    SHIPPED("ارسال‌شده", 3),
    EXPIRED("لغو / منقضی", -1);

    companion object {
        fun fromRaw(raw: String): PaymentStatus =
            entries.firstOrNull { it.name == raw } ?: PENDING
    }
}

enum class BroadcastStatus(val faLabel: String) {
    DRAFT("پیش‌نویس"),
    SENT("ارسال موفق"),
    PARTIAL("ارسال ناقص"),
    FAILED("ناموفق");

    companion object {
        fun fromRaw(raw: String): BroadcastStatus =
            entries.firstOrNull { it.name == raw } ?: DRAFT
    }
}

enum class ContactSegment(val faLabel: String) {
    VIP("مشتریان VIP"),
    BAGS("علاقه‌مندان کیف"),
    SHOES("علاقه‌مندان کفش"),
    CHANNEL("کانال‌ها و گروه‌ها"),
    GENERAL("مخاطبین عمومی");

    companion object {
        fun fromRaw(raw: String): ContactSegment =
            entries.firstOrNull { it.name == raw } ?: GENERAL
    }
}

@Keep
@IgnoreExtraProperties
data class LeatherProduct(
    @DocumentId val id: String = "",
    val userId: String = "",
    val title: String = "",
    val category: String = ProductCategory.BAGS_MEN.name,
    val leatherType: String = LeatherType.COWHIDE.name,
    val priceToman: Long = 0L,
    val stockCount: Long = 0L,
    val sizes: String = "",
    val colors: String = "",
    val description: String = "",
    val imageUrl: String? = null,
    val paymentUrl: String? = null,
    val featured: Boolean = false,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    fun categoryEnum(): ProductCategory = ProductCategory.fromRaw(category)
    fun leatherTypeEnum(): LeatherType = LeatherType.fromRaw(leatherType)
}

@Keep
@IgnoreExtraProperties
data class AutoReplyRule(
    @DocumentId val id: String = "",
    val userId: String = "",
    val title: String = "",
    val keywords: String = "",
    val matchType: String = MatchType.CONTAINS.name,
    val category: String = RuleCategory.SALES.name,
    val replyText: String = "",
    val paymentLink: String? = null,
    val photoUrl: String? = null,
    val active: Boolean = true,
    val triggerCount: Long = 0L,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    fun matchTypeEnum(): MatchType = MatchType.fromRaw(matchType)
    fun categoryEnum(): RuleCategory = RuleCategory.fromRaw(category)

    fun keywordList(): List<String> =
        keywords.split(",", "،", "\n")
            .map { it.trim() }
            .filter { it.isNotEmpty() }

    fun matchesInput(input: String): Boolean {
        if (!active) return false
        val normalized = input.trim().lowercase()
        if (normalized.isEmpty()) return false
        return keywordList().any { kw ->
            val target = kw.lowercase()
            when (matchTypeEnum()) {
                MatchType.CONTAINS -> normalized.contains(target)
                MatchType.EXACT -> normalized == target
                MatchType.STARTS_WITH -> normalized.startsWith(target)
            }
        }
    }
}

@Keep
@IgnoreExtraProperties
data class PaymentLink(
    @DocumentId val id: String = "",
    val userId: String = "",
    val title: String = "",
    val customerName: String = "",
    val customerChatId: String = "",
    val productName: String = "",
    val amountToman: Long = 0L,
    val gatewayType: String = GatewayType.ZARINPAL.name,
    val url: String = "",
    val trackingCode: String = "",
    val status: String = PaymentStatus.PENDING.name,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    fun gatewayEnum(): GatewayType = GatewayType.fromRaw(gatewayType)
    fun statusEnum(): PaymentStatus = PaymentStatus.fromRaw(status)
}

@Keep
@IgnoreExtraProperties
data class BroadcastCampaign(
    @DocumentId val id: String = "",
    val userId: String = "",
    val title: String = "",
    val messageText: String = "",
    val category: String = "ALL",
    val hasPhoto: Boolean = false,
    val photoLabel: String = "",
    val paymentUrl: String = "",
    val recipientCount: Long = 0L,
    val deliveredCount: Long = 0L,
    val failedCount: Long = 0L,
    val status: String = BroadcastStatus.DRAFT.name,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    fun statusEnum(): BroadcastStatus = BroadcastStatus.fromRaw(status)
}

@Keep
@IgnoreExtraProperties
data class BotContact(
    @DocumentId val id: String = "",
    val userId: String = "",
    val chatId: String = "",
    val displayName: String = "",
    val username: String = "",
    val segment: String = ContactSegment.GENERAL.name,
    val notes: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    fun segmentEnum(): ContactSegment = ContactSegment.fromRaw(segment)
}

@Keep
@IgnoreExtraProperties
data class MessageTemplate(
    val id: String = "",
    val title: String = "",
    val category: String = "فروش و پیگیری",
    val body: String = "",
    val updatedAtEpochMs: Long = System.currentTimeMillis()
)

@Keep
@IgnoreExtraProperties
data class ContentDraft(
    val id: String = "",
    val title: String = "",
    val channel: String = "BALE_CHANNEL",
    val body: String = "",
    val status: String = "DRAFT",
    val updatedAtEpochMs: Long = System.currentTimeMillis()
)

fun formatToman(amount: Long): String {
    val formatted = NumberFormat.getNumberInstance(Locale.US).format(amount)
    return "$formatted تومان"
}
