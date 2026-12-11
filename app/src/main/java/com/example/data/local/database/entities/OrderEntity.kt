package com.example.data.local.database.entities

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * Durable Room table for structured customer orders (Stage 7).
 * Sensitive contact & shipping address snapshots are stored AES-256-GCM encrypted at rest.
 */
@Entity(
    tableName = "orders",
    indices = [
        Index(value = ["chatId"]),
        Index(value = ["customerCode"]),
        Index(value = ["status"]),
        Index(value = ["updatedAtEpochMs"])
    ]
)
data class OrderEntity(
    @PrimaryKey val id: String,
    val orderCode: String,
    val chatId: String,
    val customerCode: String,
    val customerName: String = "",
    val mobileEncrypted: String = "",
    val landlineEncrypted: String = "",
    val shippingAddressEncrypted: String = "",
    val productId: String = "",
    val productTitle: String = "",
    val selectedColor: String = "",
    val selectedSize: String = "",
    val quantity: Int = 1,
    val unitPriceToman: Long = 0L,
    val totalPriceToman: Long = 0L,
    val paymentGateway: String = "",
    val trackingCode: String = "",
    val status: String = STATUS_DRAFT_INTAKE,
    val deliveryNote: String = "",
    val createdAtEpochMs: Long = System.currentTimeMillis(),
    val updatedAtEpochMs: Long = System.currentTimeMillis()
) {
    companion object {
        const val STATUS_DRAFT_INTAKE = "DRAFT_INTAKE"
        const val STATUS_CONFIRMED_AWAITING_PAYMENT = "CONFIRMED_AWAITING_PAYMENT"
        const val STATUS_PAID = "PAID"
        const val STATUS_PREPARING = "PREPARING"
        const val STATUS_SHIPPED = "SHIPPED"
        const val STATUS_DELIVERED = "DELIVERED"
        const val STATUS_CANCELLED = "CANCELLED"

        fun statusLabelFa(status: String): String = when (status) {
            STATUS_DRAFT_INTAKE -> "در حال تکمیل مشخصات"
            STATUS_CONFIRMED_AWAITING_PAYMENT -> "تأییدشده (در انتظار پرداخت)"
            STATUS_PAID -> "پرداخت‌شده"
            STATUS_PREPARING -> "در حال آماده‌سازی"
            STATUS_SHIPPED -> "ارسال‌شده"
            STATUS_DELIVERED -> "تحویل داده‌شده"
            STATUS_CANCELLED -> "لغوشده"
            else -> status
        }
    }
}
