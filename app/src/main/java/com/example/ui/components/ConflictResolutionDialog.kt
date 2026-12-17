package com.example.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.local.database.entities.SyncConflictEntity
import com.example.service.SyncCollection
import org.json.JSONObject

/**
 * Non-destructive conflict resolution modal. Shows both Phone and Server versions side-by-side
 * so the manager chooses explicitly — neither version is ever silently dropped.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ConflictResolutionDialog(
    conflicts: List<SyncConflictEntity>,
    onKeepPhone: (String) -> Unit,
    onUseServer: (String) -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.testTag("conflict_resolution_dialog"),
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.WarningAmber,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.tertiary
                )
                Text(
                    text = "تعارض همگام‌سازی (${conflicts.size} مورد)",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 420.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "در این موارد هم در گوشی و هم در سرور تغییر ثبت شده است. هیچ داده‌ای خودکار پاک نشده؛ انتخاب کنید کدام نسخه بماند:",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                if (conflicts.isEmpty()) {
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "تعارض فعالی باقی نمانده است.",
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                } else {
                    conflicts.forEach { conflict ->
                        Card(
                            shape = RoundedCornerShape(14.dp),
                            colors = CardDefaults.cardColors(
                                containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("conflict_item_${conflict.id}")
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = "${collectionLabelFa(conflict.collection)}: ${conflict.recordTitle.ifBlank { conflict.recordUuid }}",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold
                                )
                                if (conflict.summaryFa.isNotBlank()) {
                                    Text(
                                        text = conflict.summaryFa,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.tertiary
                                    )
                                }

                                ConflictVersionBox(
                                    title = "نسخه گوشی (${conflict.localUpdatedAt.ifBlank { "ثبت جدید" }})",
                                    previewText = summarizeJsonForDisplay(conflict.localJson),
                                    isServer = false
                                )
                                ConflictVersionBox(
                                    title = "نسخه سرور (${conflict.serverUpdatedAt.ifBlank { "نامشخص" }})",
                                    previewText = summarizeJsonForDisplay(conflict.serverJson),
                                    isServer = true
                                )

                                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

                                FlowRow(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Button(
                                        onClick = { onKeepPhone(conflict.id) },
                                        shape = RoundedCornerShape(10.dp),
                                        modifier = Modifier
                                            .heightIn(min = 48.dp)
                                            .testTag("conflict_keep_phone_${conflict.id}")
                                    ) {
                                        Icon(
                                            Icons.Default.PhoneAndroid,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Spacer(Modifier.width(4.dp))
                                        Text("نسخه گوشی بماند")
                                    }
                                    OutlinedButton(
                                        onClick = { onUseServer(conflict.id) },
                                        shape = RoundedCornerShape(10.dp),
                                        modifier = Modifier
                                            .heightIn(min = 48.dp)
                                            .testTag("conflict_use_server_${conflict.id}")
                                    ) {
                                        Icon(
                                            Icons.Default.CloudDone,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Spacer(Modifier.width(4.dp))
                                        Text("نسخه سرور بماند")
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("conflict_dialog_close_btn")
            ) {
                Text("بستن")
            }
        }
    )
}

@Composable
private fun ConflictVersionBox(
    title: String,
    previewText: String,
    isServer: Boolean
) {
    Surface(
        color = if (isServer) {
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
        } else {
            MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.45f)
        },
        shape = RoundedCornerShape(10.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                color = if (isServer) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.secondary
            )
            Text(
                text = previewText.ifBlank { "(بدون جزئیات متنی)" },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface
            )
        }
    }
}

internal fun collectionLabelFa(collection: String): String = when (collection) {
    SyncCollection.PRODUCTS -> "محصول"
    SyncCollection.KNOWLEDGE -> "دانش و آموزش"
    SyncCollection.SALES_SETTINGS -> "تنظیمات فروش"
    SyncCollection.VOICE_SETTINGS -> "تنظیمات صدا"
    SyncCollection.PAYMENT_METHODS -> "روش‌های پرداخت"
    SyncCollection.TEMPLATES -> "قالب پیام"
    SyncCollection.AUTO_RULES -> "قانون پاسخ خودکار"
    SyncCollection.CUSTOMERS -> "مشتری (CRM)"
    SyncCollection.MESSAGES -> "پیام"
    SyncCollection.ORDERS -> "سفارش"
    SyncCollection.FOLLOWUPS -> "پیگیری خودکار"
    SyncCollection.BROADCASTS -> "کمپین ارسال انبوه"
    SyncCollection.CHANNELS -> "کانال یا گروه"
    else -> collection
}

private fun summarizeJsonForDisplay(rawJson: String): String {
    val obj = runCatching { JSONObject(rawJson) }.getOrNull() ?: return rawJson.take(180)
    val preferredKeys = listOf(
        "title", "name", "shopName", "priceToman", "stockCount",
        "content", "body", "replyText", "status", "totalAmountToman",
        "description", "voiceName", "model", "keyword"
    )
    val parts = buildList {
        preferredKeys.forEach { key ->
            val v = obj.opt(key)?.toString()?.trim().orEmpty()
            if (v.isNotBlank() && v != "null") {
                add("$key: ${v.take(70)}")
            }
        }
    }
    return if (parts.isNotEmpty()) parts.take(4).joinToString(" • ") else rawJson.take(180)
}
