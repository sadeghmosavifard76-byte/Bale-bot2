package com.example.service

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.data.local.database.entities.FinancialEventEntity
import com.example.data.model.formatToman

/**
 * Posts a manager-facing Android notification whenever a customer submits a payment receipt
 * so pending transfers never get lost in chat threads.
 */
object ManagerReceiptNotifier {
    const val CHANNEL_ID = "charmyar_receipt_alerts"
    private const val CHANNEL_NAME = "اعلان رسیدهای واریزی مشتریان"

    fun notifyReceiptSubmitted(context: Context, event: FinancialEventEntity) {
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                val granted = ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.POST_NOTIFICATIONS
                ) == PackageManager.PERMISSION_GRANTED
                if (!granted) return
            }

            val manager = context.getSystemService(NotificationManager::class.java) ?: return
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val channel = NotificationChannel(
                    CHANNEL_ID,
                    CHANNEL_NAME,
                    NotificationManager.IMPORTANCE_HIGH
                ).apply {
                    description = "اطلاع‌رسانی فوری هنگام ارسال تصویر رسید واریز برای تأیید در بخش مالی"
                }
                manager.createNotificationChannel(channel)
            }

            val launchIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            val pendingFlags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            val openPending = PendingIntent.getActivity(context, event.id.hashCode(), launchIntent, pendingFlags)

            val customerLabel = buildString {
                append(event.customerName.ifBlank { "مشتری" })
                if (event.customerCode.isNotBlank()) append(" (${event.customerCode})")
            }
            val amountPart = if (event.amountToman > 0L) " • ${formatToman(event.amountToman)}" else ""
            val orderPart = event.orderCode.ifBlank { event.trackingCode }.takeIf { it.isNotBlank() }?.let { " | کد: $it" }.orEmpty()
            val body = "$customerLabel رسید پرداخت ارسال کرد$amountPart$orderPart"

            val notification = NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.ic_dialog_info)
                .setContentTitle("🧾 رسید جدید در انتظار تأیید مالی")
                .setContentText(body)
                .setStyle(NotificationCompat.BigTextStyle().bigText(body))
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setAutoCancel(true)
                .setContentIntent(openPending)
                .build()

            val notifId = 41000 + (event.id.hashCode() and 0x7FFF)
            manager.notify(notifId, notification)
        }
    }
}
