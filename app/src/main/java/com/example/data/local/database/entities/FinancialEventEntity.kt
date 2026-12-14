package com.example.data.local.database.entities

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * Room table recording every financial event in the store with timestamp, product, amount,
 * gateway, readable customer code (`EC-XXXX`), tracking code, optional receipt photo, and finance status.
 */
@Entity(
    tableName = "financial_events",
    indices = [
        Index(value = ["chatId"]),
        Index(value = ["customerCode"]),
        Index(value = ["financeStatus"]),
        Index(value = ["eventType"]),
        Index(value = ["timestampEpochMs"])
    ]
)
data class FinancialEventEntity(
    @PrimaryKey val id: String,
    val timestampEpochMs: Long,
    val chatId: String,
    val customerCode: String = "",
    val customerName: String = "",
    val orderCode: String = "",
    val productTitle: String = "",
    val amountToman: Long = 0L,
    val gatewayType: String = "",
    val trackingCode: String = "",
    val eventType: String = EVENT_PAYMENT_REQUESTED,
    val financeStatus: String = STATUS_AWAITING_PAYMENT,
    val receiptPhotoUrl: String? = null,
    val receiptFileId: String? = null,
    val receiptApproved: Boolean = false,
    val note: String = "",
    val updatedAtEpochMs: Long = timestampEpochMs
) {
    companion object {
        // 4 required financial event types
        const val EVENT_PAYMENT_REQUESTED = "PAYMENT_REQUESTED"
        const val EVENT_LINK_OR_CARD_SENT = "LINK_OR_CARD_SENT"
        const val EVENT_RECEIPT_SUBMITTED = "RECEIPT_SUBMITTED"
        const val EVENT_PAYMENT_SUCCEEDED = "PAYMENT_SUCCEEDED"

        // Finance list statuses
        const val STATUS_AWAITING_RECEIPT_APPROVAL = "AWAITING_RECEIPT_APPROVAL"
        const val STATUS_AWAITING_PAYMENT = "AWAITING_PAYMENT"
        const val STATUS_INCOMPLETE_INFO = "INCOMPLETE_INFO"
        const val STATUS_NEEDS_FOLLOW_UP = "NEEDS_FOLLOW_UP"
        const val STATUS_PAID = "PAID"
        const val STATUS_RECEIPT_REJECTED = "RECEIPT_REJECTED"

        val ALL_STATUSES = listOf(
            STATUS_AWAITING_RECEIPT_APPROVAL,
            STATUS_AWAITING_PAYMENT,
            STATUS_INCOMPLETE_INFO,
            STATUS_NEEDS_FOLLOW_UP,
            STATUS_PAID,
            STATUS_RECEIPT_REJECTED
        )

        fun eventTypeLabelFa(type: String): String = when (type) {
            EVENT_PAYMENT_REQUESTED -> "درخواست پرداخت"
            EVENT_LINK_OR_CARD_SENT -> "دریافت لینک یا شماره کارت"
            EVENT_RECEIPT_SUBMITTED -> "ارسال رسید"
            EVENT_PAYMENT_SUCCEEDED -> "پرداخت موفق"
            else -> type
        }

        fun financeStatusLabelFa(status: String): String = when (status) {
            STATUS_AWAITING_RECEIPT_APPROVAL -> "در انتظار تأیید رسید"
            STATUS_AWAITING_PAYMENT -> "در انتظار پرداخت"
            STATUS_INCOMPLETE_INFO -> "اطلاعات ناقص"
            STATUS_NEEDS_FOLLOW_UP -> "نیاز به پیگیری"
            STATUS_PAID -> "پرداخت‌شده"
            STATUS_RECEIPT_REJECTED -> "رسید رد شده"
            else -> status
        }
    }
}
