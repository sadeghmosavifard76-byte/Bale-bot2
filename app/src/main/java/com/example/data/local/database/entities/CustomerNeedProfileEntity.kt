package com.example.data.local.database.entities

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * Persistent Room table storing per-customer needs discovery profile (Stage 6).
 * Every single profile field carries its value, source (customer text/voice, quick button, AI inference,
 * or manual CRM edit), and exact epoch-ms timestamp so the bot never re-asks known facts and the store
 * manager can audit or override every field inside the CRM panel.
 */
@Entity(
    tableName = "customer_need_profiles",
    indices = [Index(value = ["updatedAtEpochMs"])]
)
data class CustomerNeedProfileEntity(
    @PrimaryKey val chatId: String,

    // 1. برای چه کسی (خودش / هدیه)
    val recipient: String = "",
    val recipientSource: String = "",
    val recipientUpdatedAt: Long = 0L,

    // 2. جنسیت مصرف‌کننده (مردانه / زنانه / مشترک)
    val consumerGender: String = "",
    val consumerGenderSource: String = "",
    val consumerGenderUpdatedAt: Long = 0L,

    // 3. رده سنی (اختیاری)
    val ageGroup: String = "",
    val ageGroupSource: String = "",
    val ageGroupUpdatedAt: Long = 0L,

    // 4. نوع محصول (کیف دوشی، کیف اداری، کیف پول، کفش مجلسی، کفش روزمره، کمربند و...)
    val productType: String = "",
    val productTypeSource: String = "",
    val productTypeUpdatedAt: Long = 0L,

    // 5. کاربرد (روزمره، اداری، مجلسی، مهمانی، سفر، دانشگاه، اسپرت، هدیه)
    val usage: String = "",
    val usageSource: String = "",
    val usageUpdatedAt: Long = 0L,

    // 6. اولویت (راحتی، رسمی بودن، دوام، سبکی، جاداری)
    val priority: String = "",
    val prioritySource: String = "",
    val priorityUpdatedAt: Long = 0L,

    // 7. رنگ و ست
    val colorAndMatching: String = "",
    val colorAndMatchingSource: String = "",
    val colorAndMatchingUpdatedAt: Long = 0L,

    // 8. سایز و پهنای پا (برای کفش)
    val sizeAndFootWidth: String = "",
    val sizeAndFootWidthSource: String = "",
    val sizeAndFootWidthUpdatedAt: Long = 0L,

    // 9. اندازه وسایل (مثلاً لپ‌تاپ ۱۴/۱۵/۱۶ اینچ، تبلت، مدارک A4)
    val carrySize: String = "",
    val carrySizeSource: String = "",
    val carrySizeUpdatedAt: Long = 0L,

    // 10. بودجه
    val budget: String = "",
    val budgetSource: String = "",
    val budgetUpdatedAt: Long = 0L,

    // 11. زمان نیاز / فوریت
    val neededBy: String = "",
    val neededBySource: String = "",
    val neededByUpdatedAt: Long = 0L,

    // Needs-discovery session tracking
    val questionsAskedCount: Int = 0,
    val lastAskedStep: String = "",
    val awaitingOtherStep: String = "",
    val browsingOnly: Boolean = false,
    val firstRecommendationSent: Boolean = false,
    val updatedAtEpochMs: Long = 0L
) {
    fun hasAnyNeedField(): Boolean = listOf(
        recipient, consumerGender, ageGroup, productType, usage, priority,
        colorAndMatching, sizeAndFootWidth, carrySize, budget, neededBy
    ).any { it.isNotBlank() }

    fun filledFieldCount(): Int = listOf(
        recipient, consumerGender, ageGroup, productType, usage, priority,
        colorAndMatching, sizeAndFootWidth, carrySize, budget, neededBy
    ).count { it.isNotBlank() }

    companion object {
        const val SOURCE_CUSTOMER_TEXT = "CUSTOMER_TEXT"
        const val SOURCE_CUSTOMER_BUTTON = "CUSTOMER_BUTTON"
        const val SOURCE_AI_INFERRED = "AI_INFERRED"
        const val SOURCE_CRM_MANUAL = "CRM_MANUAL"

        fun sourceLabelFa(source: String): String = when (source.trim().uppercase()) {
            SOURCE_CUSTOMER_TEXT -> "پیام مشتری"
            SOURCE_CUSTOMER_BUTTON -> "دکمه سریع"
            SOURCE_AI_INFERRED -> "استنتاج هوشمند"
            SOURCE_CRM_MANUAL -> "ویرایش مدیر"
            else -> "نامشخص"
        }
    }
}
