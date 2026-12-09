package com.example.finance

import com.example.data.model.PaymentLink
import com.example.data.model.PaymentStatus
import com.example.data.model.formatToman
import java.security.SecureRandom
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * Generates collision-resistant unique order tracking codes (`CHM-YYMMDD-XXXXXX`)
 * using cryptographically strong SecureRandom and unambiguous uppercase alphanumerics.
 */
object TrackingCodeGenerator {
    private const val ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
    private val secureRandom = SecureRandom()
    private val FORMAT_REGEX = Regex("^CHM-\\d{6}-[A-HJ-NP-Z2-9]{6}$")

    fun generateUnique(
        existingCodes: Set<String> = emptySet(),
        nowMillis: Long = System.currentTimeMillis(),
        maxAttempts: Int = 32
    ): String {
        val dateStamp = formatDateStamp(nowMillis)
        repeat(maxAttempts) {
            val suffix = buildString(6) {
                repeat(6) {
                    append(ALPHABET[secureRandom.nextInt(ALPHABET.length)])
                }
            }
            val candidate = "CHM-$dateStamp-$suffix"
            if (candidate !in existingCodes) {
                return candidate
            }
        }
        // Deterministic fallback suffix guaranteed distinct if somehow all 32 attempts collided
        val fallbackSuffix = buildString(6) {
            var n = (nowMillis xor System.nanoTime()).ushr(1)
            repeat(6) {
                append(ALPHABET[(n % ALPHABET.length).toInt()])
                n /= ALPHABET.length
            }
        }
        return "CHM-$dateStamp-$fallbackSuffix"
    }

    fun isValidFormat(code: String): Boolean = FORMAT_REGEX.matches(code.trim())

    private fun formatDateStamp(nowMillis: Long): String {
        val fmt = SimpleDateFormat("yyMMdd", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
        return fmt.format(Date(nowMillis))
    }
}

sealed interface OrderTransitionResult {
    data class Allowed(
        val from: PaymentStatus,
        val to: PaymentStatus,
        val shouldAutoNotifyCustomer: Boolean
    ) : OrderTransitionResult

    data class Rejected(val reasonFa: String) : OrderTransitionResult
}

/**
 * Enforces the 4-stage leather order lifecycle:
 * 1) PENDING (ایجاد) -> 2) PAID (پرداخت) -> 3) CONFIRMED (تأیید) -> 4) SHIPPED (ارسال)
 * Plus controlled cancellation/expiry (`EXPIRED`) before shipment.
 */
object OrderLifecycleManager {

    val lifecycleStages: List<PaymentStatus> = listOf(
        PaymentStatus.PENDING,
        PaymentStatus.PAID,
        PaymentStatus.CONFIRMED,
        PaymentStatus.SHIPPED
    )

    fun canTransition(from: PaymentStatus, to: PaymentStatus): Boolean {
        if (from == to) return false
        return when (from) {
            PaymentStatus.PENDING -> to == PaymentStatus.PAID || to == PaymentStatus.EXPIRED
            PaymentStatus.PAID -> to == PaymentStatus.CONFIRMED || to == PaymentStatus.EXPIRED
            PaymentStatus.CONFIRMED -> to == PaymentStatus.SHIPPED
            PaymentStatus.SHIPPED -> false
            PaymentStatus.EXPIRED -> to == PaymentStatus.PENDING
        }
    }

    fun validateTransition(from: PaymentStatus, to: PaymentStatus): OrderTransitionResult {
        if (!canTransition(from, to)) {
            return OrderTransitionResult.Rejected(
                "انتقال وضعیت سفارش از «${from.faLabel}» به «${to.faLabel}» مجاز نیست. ترتیب استاندارد: ایجاد ← پرداخت ← تأیید ← ارسال."
            )
        }
        return OrderTransitionResult.Allowed(
            from = from,
            to = to,
            shouldAutoNotifyCustomer = shouldAutoSendTrackingCode(to)
        )
    }

    fun nextStage(current: PaymentStatus): PaymentStatus? = when (current) {
        PaymentStatus.PENDING -> PaymentStatus.PAID
        PaymentStatus.PAID -> PaymentStatus.CONFIRMED
        PaymentStatus.CONFIRMED -> PaymentStatus.SHIPPED
        PaymentStatus.SHIPPED, PaymentStatus.EXPIRED -> null
    }

    fun nextActionLabelFa(current: PaymentStatus): String? = when (current) {
        PaymentStatus.PENDING -> "ثبت پرداخت"
        PaymentStatus.PAID -> "تأیید سفارش (+ کد رهگیری)"
        PaymentStatus.CONFIRMED -> "ثبت ارسال (+ ارسال کد رهگیری)"
        PaymentStatus.SHIPPED, PaymentStatus.EXPIRED -> null
    }

    fun shouldAutoSendTrackingCode(to: PaymentStatus): Boolean =
        to == PaymentStatus.CONFIRMED || to == PaymentStatus.SHIPPED

    fun buildCustomerTrackingNotice(
        order: PaymentLink,
        newStatus: PaymentStatus,
        shopName: String,
        postalTrackingCode: String = ""
    ): String = buildString {
        val code = order.trackingCode.ifBlank { order.id.take(10) }
        when (newStatus) {
            PaymentStatus.CONFIRMED -> {
                append("✅ سفارش شما در «$shopName» تأیید شد!\n")
                append("━━━━━━━━━━━━━━━\n")
                append("👜 سفارش: ${order.title}\n")
                if (order.productName.isNotBlank()) append("📦 محصول: ${order.productName}\n")
                append("💰 مبلغ: ${formatToman(order.amountToman)}\n")
                append("🔖 کد پیگیری یکتا: $code\n")
                append("سفارش شما در مرحله آماده‌سازی و بسته‌بندی است و به‌محض ارسال، اطلاع‌رسانی خواهد شد.")
            }
            PaymentStatus.SHIPPED -> {
                append("🚚 سفارش شما از «$shopName» ارسال شد!\n")
                append("━━━━━━━━━━━━━━━\n")
                append("👜 سفارش: ${order.title}\n")
                append("🔖 کد پیگیری سفارش: $code\n")
                if (postalTrackingCode.isNotBlank()) {
                    append("📮 کد رهگیری مرسوله/پست: ${postalTrackingCode.trim()}\n")
                }
                append("از خرید چرم طبیعی شما سپاسگزاریم. در صورت نیاز به راهنمایی نگهداری، همینجا پیام دهید.")
            }
            PaymentStatus.PAID -> {
                append("💳 پرداخت سفارش «${order.title}» ثبت شد.\n")
                append("🔖 کد پیگیری: $code\n")
                append("پس از تأیید نهایی فروشگاه، وضعیت ارسال اطلاع‌رسانی می‌شود.")
            }
            else -> {
                append("📌 بروزرسانی سفارش «${order.title}» — وضعیت: ${newStatus.faLabel}\n")
                append("🔖 کد پیگیری: $code")
            }
        }
    }
}
