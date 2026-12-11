package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.ReceiptLong
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import com.example.crm.JalaliCalendarUtil
import com.example.data.local.database.entities.FinancialEventEntity
import com.example.data.model.formatToman

/**
 * Stage 8 Financial Events Ledger UI:
 * - Lists every financial event (PAYMENT_REQUESTED, LINK_OR_CARD_SENT, RECEIPT_SUBMITTED, PAYMENT_SUCCEEDED)
 *   with timestamp, product, amount, gateway, readable Customer Code (EC-XXXX), and tracking code.
 * - Filters by 4 finance queues: در انتظار پرداخت / اطلاعات ناقص / نیاز به پیگیری / پرداخت‌شده.
 * - Searches by Customer Code (EC-XXXX), name, product, gateway, or tracking code.
 * - Manual status switcher + Receipt photo viewer & one-tap manager approval.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun FinancialLedgerSection(
    events: List<FinancialEventEntity>,
    isBusy: Boolean,
    onChangeStatus: (eventId: String, newStatus: String) -> Unit,
    onApproveReceipt: (FinancialEventEntity) -> Unit
) {
    var searchQuery by remember { mutableStateOf("") }
    var selectedStatus by remember { mutableStateOf<String?>(null) }
    var previewReceiptEvent by remember { mutableStateOf<FinancialEventEntity?>(null) }

    val statusCounts = remember(events) {
        FinancialEventEntity.ALL_STATUSES.associateWith { st ->
            events.count { it.financeStatus == st }
        }
    }

    val filtered = remember(events, searchQuery, selectedStatus) {
        val q = searchQuery.trim().lowercase()
        events.filter { ev ->
            val matchesStatus = selectedStatus == null || ev.financeStatus == selectedStatus
            val matchesQuery = q.isEmpty() ||
                ev.customerCode.lowercase().contains(q) ||
                ev.customerName.lowercase().contains(q) ||
                ev.productTitle.lowercase().contains(q) ||
                ev.gatewayType.lowercase().contains(q) ||
                ev.trackingCode.lowercase().contains(q) ||
                ev.orderCode.lowercase().contains(q)
            matchesStatus && matchesQuery
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 88.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            AtelierBannerHeader(
                badge = "دفتر کل رویدادهای مالی و رسیدها",
                title = "پیگیری مالی، رسیدها و تأیید پرداخت",
                subtitle = "ثبت خودکار درخواست پرداخت، ارسال لینک/کارت، ارسال تصویر رسید و پرداخت موفق همراه با کد مشتری (EC-XXXX).",
                icon = Icons.Default.ReceiptLong
            )
        }

        item {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("finance_ledger_search_input"),
                placeholder = { Text("جست‌وجو با کد مشتری (EC-...)، نام، محصول، درگاه یا کد پیگیری…") },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                trailingIcon = {
                    if (searchQuery.isNotEmpty()) {
                        IconButton(onClick = { searchQuery = "" }) {
                            Icon(Icons.Default.Clear, contentDescription = "پاک کردن جست‌وجو")
                        }
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(16.dp)
            )
        }

        item {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                item {
                    FilterChip(
                        selected = selectedStatus == null,
                        onClick = { selectedStatus = null },
                        label = { Text("همه (${events.size})") },
                        modifier = Modifier.testTag("finance_status_filter_all")
                    )
                }
                items(FinancialEventEntity.ALL_STATUSES) { status ->
                    val count = statusCounts[status] ?: 0
                    FilterChip(
                        selected = selectedStatus == status,
                        onClick = { selectedStatus = if (selectedStatus == status) null else status },
                        label = { Text("${FinancialEventEntity.financeStatusLabelFa(status)} ($count)") },
                        modifier = Modifier.testTag("finance_status_filter_${status.lowercase()}")
                    )
                }
            }
        }

        if (filtered.isEmpty()) {
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            Icons.Default.ReceiptLong,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(36.dp)
                        )
                        Text(
                            text = if (events.isEmpty()) "هنوز رویداد مالی ثبت نشده است" else "موردی با این فیلتر یا کد مشتری پیدا نشد",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "به‌محض درخواست پرداخت، ارسال لینک/کارت یا ارسال رسید از سوی مشتری، همه جزئیات اینجا ثبت می‌شود.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        } else {
            items(filtered, key = { it.id }) { ev ->
                FinancialEventCard(
                    event = ev,
                    isBusy = isBusy,
                    onChangeStatus = { newStatus -> onChangeStatus(ev.id, newStatus) },
                    onOpenReceipt = { previewReceiptEvent = ev },
                    onApproveReceipt = { onApproveReceipt(ev) }
                )
            }
        }
    }

    previewReceiptEvent?.let { ev ->
        ReceiptPhotoApprovalDialog(
            event = ev,
            isBusy = isBusy,
            onDismiss = { previewReceiptEvent = null },
            onApprove = {
                onApproveReceipt(ev)
                previewReceiptEvent = null
            }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FinancialEventCard(
    event: FinancialEventEntity,
    isBusy: Boolean,
    onChangeStatus: (String) -> Unit,
    onOpenReceipt: () -> Unit,
    onApproveReceipt: () -> Unit
) {
    val statusContainer = when (event.financeStatus) {
        FinancialEventEntity.STATUS_PAID -> MaterialTheme.colorScheme.tertiaryContainer
        FinancialEventEntity.STATUS_NEEDS_FOLLOW_UP -> MaterialTheme.colorScheme.errorContainer
        FinancialEventEntity.STATUS_INCOMPLETE_INFO -> MaterialTheme.colorScheme.secondaryContainer
        else -> MaterialTheme.colorScheme.primaryContainer
    }
    val statusContent = when (event.financeStatus) {
        FinancialEventEntity.STATUS_PAID -> MaterialTheme.colorScheme.onTertiaryContainer
        FinancialEventEntity.STATUS_NEEDS_FOLLOW_UP -> MaterialTheme.colorScheme.onErrorContainer
        FinancialEventEntity.STATUS_INCOMPLETE_INFO -> MaterialTheme.colorScheme.onSecondaryContainer
        else -> MaterialTheme.colorScheme.onPrimaryContainer
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .leatherStitchBorder(cornerRadius = 18.dp)
            .testTag("financial_event_card_${event.id}"),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    if (event.customerCode.isNotBlank()) {
                        Surface(
                            color = MaterialTheme.colorScheme.primary,
                            shape = RoundedCornerShape(99.dp)
                        ) {
                            Text(
                                text = event.customerCode,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.ExtraBold,
                                color = MaterialTheme.colorScheme.onPrimary,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                            )
                        }
                    }
                    Text(
                        text = event.customerName.ifBlank { "مشتری بله" },
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Surface(
                    color = statusContainer,
                    shape = RoundedCornerShape(99.dp)
                ) {
                    Text(
                        text = FinancialEventEntity.financeStatusLabelFa(event.financeStatus),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = statusContent,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp)
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Text(
                        text = FinancialEventEntity.eventTypeLabelFa(event.eventType),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                }
                Text(
                    text = JalaliCalendarUtil.formatJalaliDateTime(event.timestampEpochMs),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            if (event.productTitle.isNotBlank()) {
                Text(
                    text = "محصول: ${event.productTitle}",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = if (event.amountToman > 0L) "مبلغ: ${formatToman(event.amountToman)}" else "مبلغ: نامشخص",
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary
                )
                if (event.gatewayType.isNotBlank()) {
                    Text(
                        text = "درگاه: ${event.gatewayType}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            if (event.trackingCode.isNotBlank()) {
                Text(
                    text = "کد پیگیری: ${event.trackingCode}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            if (event.note.isNotBlank()) {
                Text(
                    text = event.note,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            // Receipt photo thumbnail + approve actions
            if (!event.receiptPhotoUrl.isNullOrBlank()) {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(onClick = onOpenReceipt)
                            .padding(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        AsyncImage(
                            model = event.receiptPhotoUrl,
                            contentDescription = "تصویر رسید پرداخت مشتری",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .size(64.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(MaterialTheme.colorScheme.surfaceVariant)
                        )
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                text = if (event.receiptApproved) "✅ رسید تأیید شده است" else "🖼 تصویر رسید پرداخت مشتری",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = if (event.receiptApproved) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.primary
                            )
                            Text(
                                text = "برای بزرگ‌نمایی و بررسی دقیق رسید لمس کنید",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = onOpenReceipt,
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("view_receipt_btn_${event.id}")
                    ) {
                        Icon(Icons.Default.Image, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("مشاهده رسید")
                    }
                    if (!event.receiptApproved) {
                        Button(
                            onClick = onApproveReceipt,
                            enabled = !isBusy,
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("approve_receipt_btn_${event.id}")
                        ) {
                            Icon(Icons.Default.Verified, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("تأیید پرداخت")
                        }
                    }
                }
            }

            HorizontalDivider()

            Text(
                text = "تغییر دستی وضعیت:",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                FinancialEventEntity.ALL_STATUSES.forEach { st ->
                    FilterChip(
                        selected = event.financeStatus == st,
                        onClick = { if (event.financeStatus != st) onChangeStatus(st) },
                        label = {
                            Text(
                                text = FinancialEventEntity.financeStatusLabelFa(st),
                                style = MaterialTheme.typography.labelSmall
                            )
                        },
                        modifier = Modifier.testTag("event_status_chip_${event.id}_${st.lowercase()}")
                    )
                }
            }
        }
    }
}

@Composable
private fun ReceiptPhotoApprovalDialog(
    event: FinancialEventEntity,
    isBusy: Boolean,
    onDismiss: () -> Unit,
    onApprove: () -> Unit
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.94f)
                .heightIn(max = 680.dp),
            shape = RoundedCornerShape(22.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 6.dp
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "بررسی و تأیید رسید پرداخت",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "${event.customerName.ifBlank { "مشتری" }} (${event.customerCode.ifBlank { "—" }}) • ${formatToman(event.amountToman)}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Default.Close, contentDescription = "بستن پنجره رسید")
                    }
                }

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(360.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant),
                    contentAlignment = Alignment.Center
                ) {
                    AsyncImage(
                        model = event.receiptPhotoUrl,
                        contentDescription = "تصویر کامل رسید واریز مشتری",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize()
                    )
                }

                Text(
                    text = "محصول: ${event.productTitle.ifBlank { "—" }} | کد پیگیری: ${event.trackingCode.ifBlank { "—" }}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = onDismiss,
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                    ) {
                        Text("بستن")
                    }
                    if (!event.receiptApproved) {
                        Button(
                            onClick = onApprove,
                            enabled = !isBusy,
                            colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.tertiary),
                            modifier = Modifier
                                .weight(1.4f)
                                .heightIn(min = 48.dp)
                                .testTag("dialog_confirm_approve_receipt_btn")
                        ) {
                            Icon(Icons.Default.CheckCircle, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("تأیید رسید و ثبت پرداخت موفق")
                        }
                    }
                }
            }
        }
    }
}
