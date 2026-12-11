package com.example.data.local.database.entities

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * Persists the automated multi-step follow-up chain per customer chatId.
 * Stops immediately on customer reply, completed purchase, manual manager stop, or max reminders reached.
 */
@Entity(
    tableName = "follow_up_schedules",
    indices = [
        Index(value = ["status"]),
        Index(value = ["nextDueEpochMs"])
    ]
)
data class FollowUpScheduleEntity(
    @PrimaryKey val chatId: String,
    val customerCode: String = "",
    val customerName: String = "",
    val status: String = STATUS_ACTIVE,
    val stepIndex: Int = 0,
    val sentCount: Int = 0,
    val lastBotReplyEpochMs: Long = 0L,
    val nextDueEpochMs: Long = 0L,
    val lastSentText: String = "",
    val previousMessagesJson: String = "[]",
    val productContext: String = "",
    val updatedAtEpochMs: Long = System.currentTimeMillis()
) {
    companion object {
        const val STATUS_ACTIVE = "ACTIVE"
        const val STATUS_STOPPED_BY_CUSTOMER_REPLY = "STOPPED_BY_CUSTOMER_REPLY"
        const val STATUS_STOPPED_BY_PURCHASE = "STOPPED_BY_PURCHASE"
        const val STATUS_STOPPED_MANUALLY = "STOPPED_MANUALLY"
        const val STATUS_COMPLETED = "COMPLETED"

        fun statusLabelFa(status: String): String = when (status) {
            STATUS_ACTIVE -> "پیگیری خودکار فعال"
            STATUS_STOPPED_BY_CUSTOMER_REPLY -> "متوقف (پاسخ مشتری)"
            STATUS_STOPPED_BY_PURCHASE -> "متوقف (خرید تکمیل شد)"
            STATUS_STOPPED_MANUALLY -> "توقف دستی مدیر"
            STATUS_COMPLETED -> "زنجیره کامل شد"
            else -> status
        }
    }
}
