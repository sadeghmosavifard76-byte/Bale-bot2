package com.example.data.local.database.entities

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * Persists per-chatId conversation, customer profile, and order state in Room
 * so the AI salesperson remembers everything the customer already provided
 * (product, color, size, leather type, budget, city, delivery/payment preference, name)
 * and NEVER asks the same question twice across turns or app restarts.
 */
@Entity(
    tableName = "chat_order_states",
    indices = [
        Index(value = ["updatedAtEpochMs"])
    ]
)
data class ChatOrderStateEntity(
    @PrimaryKey
    val chatId: String,
    val stage: String = STAGE_DISCOVERY,
    val selectedProductId: String = "",
    val selectedProductTitle: String = "",
    val selectedColor: String = "",
    val selectedSize: String = "",
    val selectedLeatherType: String = "",
    val quantity: Int = 1,
    val budgetToman: Long = 0L,
    val city: String = "",
    val deliveryMethod: String = "",
    val paymentGateway: String = "",
    val customerName: String = "",
    val customerGender: String = "",
    val customerStylePreference: String = "",
    val customerNotes: String = "",
    val lastIntent: String = "",
    val lastFallbackKey: String = "",
    val updatedAtEpochMs: Long = System.currentTimeMillis()
) {
    fun isAwaitingReceipt(): Boolean = stage.equals(STAGE_AWAITING_RECEIPT, ignoreCase = true)

    fun pendingReceiptOrderCode(): String =
        if (lastIntent.startsWith(AWAITING_RECEIPT_ORDER_PREFIX)) {
            lastIntent.removePrefix(AWAITING_RECEIPT_ORDER_PREFIX).trim()
        } else {
            ""
        }

    companion object {
        const val STAGE_DISCOVERY = "DISCOVERY"
        const val STAGE_PRODUCT_SELECTED = "PRODUCT_SELECTED"
        const val STAGE_COLLECTING_SPECS = "COLLECTING_SPECS"
        const val STAGE_PAYMENT_READY = "PAYMENT_READY"
        const val STAGE_AWAITING_RECEIPT = "AWAITING_RECEIPT"
        const val STAGE_ORDER_CONFIRMED = "ORDER_CONFIRMED"

        const val AWAITING_RECEIPT_ORDER_PREFIX = "AWAITING_RECEIPT_ORDER:"

        fun stageLabelFa(stage: String): String = when (stage.trim().uppercase()) {
            STAGE_PRODUCT_SELECTED -> "انتخاب محصول"
            STAGE_COLLECTING_SPECS -> "تکمیل مشخصات (رنگ/سایز/ارسال)"
            STAGE_PAYMENT_READY -> "آماده پرداخت و نهایی‌سازی"
            STAGE_AWAITING_RECEIPT -> "در انتظار ارسال رسید"
            STAGE_ORDER_CONFIRMED -> "سفارش تأییدشده"
            else -> "کشف نیاز و مشاوره"
        }
    }
}
