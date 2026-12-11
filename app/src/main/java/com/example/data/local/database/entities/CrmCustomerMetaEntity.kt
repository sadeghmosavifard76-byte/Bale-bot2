package com.example.data.local.database.entities

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * Enriched CRM metadata per customer chatId:
 * - Sales funnel stage (مرحله قیف فروش)
 * - Lead hotness score (امتیاز داغی لید 0..100)
 * - Viewed products history (محصولات دیده‌شده)
 * - Manager private notes (یادداشت مدیر)
 * - Birthday reminder customer permission (`birthdayOptIn`) and last congratulated Jalali year
 */
@Entity(
    tableName = "crm_customer_meta",
    indices = [
        Index(value = ["funnelStage"]),
        Index(value = ["hotnessScore"]),
        Index(value = ["updatedAtEpochMs"])
    ]
)
data class CrmCustomerMetaEntity(
    @PrimaryKey val chatId: String,
    val funnelStage: String = STAGE_NEW_LEAD,
    val hotnessScore: Int = 10,
    val viewedProductsJson: String = "[]",
    val managerNotes: String = "",
    val birthdayOptIn: Boolean = false,
    val lastBirthdayWishJalaliYear: Int = 0,
    val updatedAtEpochMs: Long = System.currentTimeMillis()
) {
    companion object {
        const val STAGE_NEW_LEAD = "NEW_LEAD"
        const val STAGE_NEEDS_DISCOVERY = "NEEDS_DISCOVERY"
        const val STAGE_PRODUCT_INTEREST = "PRODUCT_INTEREST"
        const val STAGE_ORDER_INTAKE = "ORDER_INTAKE"
        const val STAGE_AWAITING_PAYMENT = "AWAITING_PAYMENT"
        const val STAGE_PAID_CUSTOMER = "PAID_CUSTOMER"
        const val STAGE_LOST_OR_COLD = "LOST_OR_COLD"

        val ALL_STAGES = listOf(
            STAGE_NEW_LEAD,
            STAGE_NEEDS_DISCOVERY,
            STAGE_PRODUCT_INTEREST,
            STAGE_ORDER_INTAKE,
            STAGE_AWAITING_PAYMENT,
            STAGE_PAID_CUSTOMER,
            STAGE_LOST_OR_COLD
        )

        fun stageRank(stage: String): Int = when (stage) {
            STAGE_NEW_LEAD -> 0
            STAGE_NEEDS_DISCOVERY -> 1
            STAGE_PRODUCT_INTEREST -> 2
            STAGE_ORDER_INTAKE -> 3
            STAGE_AWAITING_PAYMENT -> 4
            STAGE_PAID_CUSTOMER -> 5
            STAGE_LOST_OR_COLD -> -1
            else -> 0
        }

        fun stageLabelFa(stage: String): String = when (stage) {
            STAGE_NEW_LEAD -> "ورودی جدید"
            STAGE_NEEDS_DISCOVERY -> "نیازسنجی"
            STAGE_PRODUCT_INTEREST -> "بررسی محصول"
            STAGE_ORDER_INTAKE -> "تکمیل مشخصات"
            STAGE_AWAITING_PAYMENT -> "در انتظار پرداخت"
            STAGE_PAID_CUSTOMER -> "خریدار قطعی"
            STAGE_LOST_OR_COLD -> "سرد / متوقف"
            else -> "ورودی جدید"
        }

        fun hotnessLabelFa(score: Int): String = when {
            score >= 75 -> "🔥 داغ ($score)"
            score >= 50 -> "🟠 گرم ($score)"
            score >= 25 -> "🟡 علاقه‌مند ($score)"
            else -> "❄️ سرد ($score)"
        }
    }
}
