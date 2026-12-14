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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ReceiptLong
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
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
import androidx.compose.material3.TextButton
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
import com.example.data.local.CustomerRecord
import com.example.data.local.OrderRecord
import com.example.data.local.ShippingAddress
import com.example.data.local.database.entities.FinancialEventEntity
import com.example.data.model.formatToman
import com.example.data.remote.BaleFileReference
import com.example.util.PiiEncryptor
import com.example.util.SecretMasker

private data class ResolvedReceiptDetails(
    val productTitle: String,
    val selectedColor: String,
    val selectedSize: String,
    val quantity: Int,
    val amountToman: Long,
    val customerName: String,
    val mobileFa: String,
    val streetAddressFa: String,
    val postalCodeFa: String,
    val deliveryNoteFa: String
)

private fun isAwaitingReceiptApproval(event: FinancialEventEntity): Boolean =
    event.financeStatus == FinancialEventEntity.STATUS_AWAITING_RECEIPT_APPROVAL ||
        (event.eventType == FinancialEventEntity.EVENT_RECEIPT_SUBMITTED &&
            !event.receiptApproved &&
            event.financeStatus != FinancialEventEntity.STATUS_PAID &&
            event.financeStatus != FinancialEventEntity.STATUS_RECEIPT_REJECTED)

private fun resolveReceiptDetails(
    event: FinancialEventEntity,
    orders: List<OrderRecord>,
    customersMap: Map<String, CustomerRecord>
): ResolvedReceiptDetails {
    val matchedOrder = orders.firstOrNull { ord ->
        event.orderCode.isNotBlank() && (
            ord.orderCode.equals(event.orderCode, ignoreCase = true) ||
                ord.orderCode.replace("-", "").equals(event.orderCode.replace("-", ""), ignoreCase = true)
            )
    } ?: orders.firstOrNull { it.chatId == event.chatId }

    val customer = customersMap[event.chatId]

    val addr: ShippingAddress? = when {
        matchedOrder != null && !matchedOrder.shippingAddressUnreadable && matchedOrder.shippingAddress.hasAnyPart() ->
            matchedOrder.shippingAddress
        customer != null && !customer.primaryAddressUnreadable && customer.primaryAddress.hasAnyPart() ->
            customer.primaryAddress
        else -> null
    }
    val addressUnreadable = (matchedOrder?.shippingAddressUnreadable == true) ||
        (addr == null && customer?.primaryAddressUnreadable == true)

    val streetParts = buildList {
        if (addr != null) {
            if (addr.province.isNotBlank()) add("استان ${addr.province}")
            if (addr.city.isNotBlank()) add("شهر ${addr.city}")
            if (addr.streetAddress.isNotBlank()) add(addr.streetAddress)
            if (addr.plaque.isNotBlank()) add("پلاک ${addr.plaque}")
            if (addr.unit.isNotBlank()) add("واحد ${addr.unit}")
        }
    }
    val streetAddressFa = when {
        addressUnreadable -> PiiEncryptor.UNREADABLE_LABEL_FA
        streetParts.isNotEmpty() -> streetParts.joinToString("، ")
        else -> ""
    }
    val postalCodeFa = if (addressUnreadable) {
        PiiEncryptor.UNREADABLE_LABEL_FA
    } else {
        addr?.postalCode?.takeIf { it.isNotBlank() }?.let { SecretMasker.toPersianDigits(it) }.orEmpty()
    }
    val deliveryNoteFa = matchedOrder?.deliveryNote?.takeIf { it.isNotBlank() }
        ?: addr?.deliveryNote?.takeIf { it.isNotBlank() }
        ?: ""

    val mobileFa = matchedOrder?.mobileDisplayFa()?.takeIf { it.isNotBlank() }
        ?: customer?.mobileDisplayFa()?.takeIf { it.isNotBlank() }
        ?: ""

    return ResolvedReceiptDetails(
        productTitle = matchedOrder?.productTitle?.takeIf { it.isNotBlank() } ?: event.productTitle,
        selectedColor = matchedOrder?.selectedColor.orEmpty(),
        selectedSize = matchedOrder?.selectedSize.orEmpty(),
        quantity = matchedOrder?.quantity ?: 1,
        amountToman = event.amountToman.takeIf { it > 0L } ?: (matchedOrder?.totalPriceToman ?: 0L),
        customerName = matchedOrder?.customerName?.takeIf { it.isNotBlank() }
            ?: customer?.fullName?.takeIf { it.isNotBlank() }
            ?: event.customerName.ifBlank { "مشتری بله" },
        mobileFa = mobileFa,
        streetAddressFa = streetAddressFa,
        postalCodeFa = postalCodeFa,
        deliveryNoteFa = deliveryNoteFa
    )
}

/**
 * Financial Events & Receipt Review UI:
 * - Highlights awaiting-receipt transfers ("در انتظار تأیید رسید") with receipt photo, amount,
 *   product, color, size, and complete customer shipping info (name, mobile, postal address,
 *   postal code, delivery note).
 * - Provides explicit «تأیید واریزی» and «رد» (with manager reason dialog sent to customer) actions.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun FinancialLedgerSection(
    events: List<FinancialEventEntity>,
    orders: List<OrderRecord> = emptyList(),
    customersMap: Map<String, CustomerRecord> = emptyMap(),
    isBusy: Boolean,
    onChangeStatus: (eventId: String, newStatus: String) -> Unit,
    onApproveReceipt: (FinancialEventEntity) -> Unit,
    onRejectReceipt: (FinancialEventEntity, String) -> Unit = { _, _ -> }
) {
    var searchQuery by remember { mutableStateOf("") }
    var selectedStatus by remember { mutableStateOf<String?>(null) }
    var previewReceiptEvent by remember { mutableStateOf<FinancialEventEntity?>(null) }
    var rejectTargetEvent by remember { mutableStateOf<FinancialEventEntity?>(null) }

    val statusCounts = remember(events) {
        FinancialEventEntity.ALL_STATUSES.associateWith { st ->
            if (st == FinancialEventEntity.STATUS_AWAITING_RECEIPT_APPROVAL) {
                events.count { isAwaitingReceiptApproval(it) }
            } else {
                events.count { it.financeStatus == st }
            }
        }
    }

    val awaitingCount = statusCounts[FinancialEventEntity.STATUS_AWAITING_RECEIPT_APPROVAL] ?: 0

    val filtered = remember(events, searchQuery, selectedStatus) {
        val q = searchQuery.trim().lowercase()
        events.filter { ev ->
            val matchesStatus = when (selectedStatus) {
                null -> true
                FinancialEventEntity.STATUS_AWAITING_RECEIPT_APPROVAL -> isAwaitingReceiptApproval(ev)
                else -> ev.financeStatus == selectedStatus
            }
            val matchesQuery = q.isEmpty() ||
                ev.customerCode.lowercase().contains(q) ||
                ev.customerName.lowercase().contains(q) ||
                ev.productTitle.lowercase().contains(q) ||
                ev.gatewayType.lowercase().contains(q) ||
                ev.trackingCode.lowercase().contains(q) ||
                ev.orderCode.lowercase().contains(q)
            matchesStatus && matchesQuery
        }.sortedWith(
            compareByDescending<FinancialEventEntity> { isAwaitingReceiptApproval(it) }
                .thenByDescending { it.timestampEpochMs }
        )
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 88.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            AtelierBannerHeader(
                badge = if (awaitingCount > 0) "در انتظار تأیید رسید ($awaitingCount)" else "دفتر کل رویدادهای مالی و رسیدها",
                title = "پیگیری مالی، رسیدها و تأیید واریزی",
                subtitle = "مشاهده تصویر رسید، مبلغ، محصول، رنگ/سایز و اطلاعات کامل ارسال مشتری به همراه تأیید یا رد با دلیل.",
                icon = Icons.AutoMirrored.Filled.ReceiptLong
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
            CompactWrappingChipGroup(
                horizontalSpacing = 6.dp,
                verticalSpacing = 4.dp,
                modifier = Modifier.testTag("finance_status_wrap_group")
            ) {
                FilterChip(
                    selected = selectedStatus == null,
                    onClick = { selectedStatus = null },
                    label = { WrappingChipLabel("همه (${events.size})") },
                    modifier = Modifier.testTag("finance_status_filter_all")
                )
                FinancialEventEntity.ALL_STATUSES.forEach { status ->
                    val count = statusCounts[status] ?: 0
                    FilterChip(
                        selected = selectedStatus == status,
                        onClick = { selectedStatus = if (selectedStatus == status) null else status },
                        label = { WrappingChipLabel("${FinancialEventEntity.financeStatusLabelFa(status)} ($count)") },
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
                            Icons.AutoMirrored.Filled.ReceiptLong,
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
                            text = "به‌محض ارسال رسید توسط مشتری، آیتم «در انتظار تأیید رسید» همراه با تصویر رسید و اطلاعات کامل مشتری اینجا نمایش داده می‌شود.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        } else {
            items(filtered, key = { it.id }) { ev ->
                val details = remember(ev, orders, customersMap) {
                    resolveReceiptDetails(ev, orders, customersMap)
                }
                FinancialEventCard(
                    event = ev,
                    details = details,
                    isBusy = isBusy,
                    onChangeStatus = { newStatus -> onChangeStatus(ev.id, newStatus) },
                    onOpenReceipt = { previewReceiptEvent = ev },
                    onApproveReceipt = { onApproveReceipt(ev) },
                    onRejectReceipt = { rejectTargetEvent = ev }
                )
            }
        }
    }

    previewReceiptEvent?.let { ev ->
        val details = remember(ev, orders, customersMap) {
            resolveReceiptDetails(ev, orders, customersMap)
        }
        ReceiptPhotoApprovalDialog(
            event = ev,
            details = details,
            isBusy = isBusy,
            onDismiss = { previewReceiptEvent = null },
            onApprove = {
                onApproveReceipt(ev)
                previewReceiptEvent = null
            },
            onReject = {
                previewReceiptEvent = null
                rejectTargetEvent = ev
            }
        )
    }

    rejectTargetEvent?.let { ev ->
        RejectReceiptReasonDialog(
            event = ev,
            isBusy = isBusy,
            onDismiss = { rejectTargetEvent = null },
            onConfirmReject = { reason ->
                onRejectReceipt(ev, reason)
                rejectTargetEvent = null
            }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FinancialEventCard(
    event: FinancialEventEntity,
    details: ResolvedReceiptDetails,
    isBusy: Boolean,
    onChangeStatus: (String) -> Unit,
    onOpenReceipt: () -> Unit,
    onApproveReceipt: () -> Unit,
    onRejectReceipt: () -> Unit
) {
    val awaitingReview = isAwaitingReceiptApproval(event)
    val effectiveStatus = if (awaitingReview) {
        FinancialEventEntity.STATUS_AWAITING_RECEIPT_APPROVAL
    } else {
        event.financeStatus
    }
    val statusContainer = when (effectiveStatus) {
        FinancialEventEntity.STATUS_AWAITING_RECEIPT_APPROVAL -> MaterialTheme.colorScheme.primaryContainer
        FinancialEventEntity.STATUS_PAID -> MaterialTheme.colorScheme.tertiaryContainer
        FinancialEventEntity.STATUS_RECEIPT_REJECTED,
        FinancialEventEntity.STATUS_NEEDS_FOLLOW_UP -> MaterialTheme.colorScheme.errorContainer
        FinancialEventEntity.STATUS_INCOMPLETE_INFO -> MaterialTheme.colorScheme.secondaryContainer
        else -> MaterialTheme.colorScheme.surfaceVariant
    }
    val statusContent = when (effectiveStatus) {
        FinancialEventEntity.STATUS_AWAITING_RECEIPT_APPROVAL -> MaterialTheme.colorScheme.onPrimaryContainer
        FinancialEventEntity.STATUS_PAID -> MaterialTheme.colorScheme.onTertiaryContainer
        FinancialEventEntity.STATUS_RECEIPT_REJECTED,
        FinancialEventEntity.STATUS_NEEDS_FOLLOW_UP -> MaterialTheme.colorScheme.onErrorContainer
        FinancialEventEntity.STATUS_INCOMPLETE_INFO -> MaterialTheme.colorScheme.onSecondaryContainer
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .leatherStitchBorder(cornerRadius = 18.dp)
            .testTag("financial_event_card_${event.id}"),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (awaitingReview) {
                MaterialTheme.colorScheme.surfaceContainerHigh
            } else {
                MaterialTheme.colorScheme.surface
            }
        )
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
                        text = details.customerName,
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
                        text = FinancialEventEntity.financeStatusLabelFa(effectiveStatus),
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

            // Product, color, size & quantity summary
            if (details.productTitle.isNotBlank() || details.selectedColor.isNotBlank() || details.selectedSize.isNotBlank()) {
                val specParts = buildList {
                    if (details.selectedColor.isNotBlank()) add("رنگ: ${details.selectedColor}")
                    if (details.selectedSize.isNotBlank()) add("سایز: ${details.selectedSize}")
                    if (details.quantity > 1) add("تعداد: ${details.quantity}")
                }
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    if (details.productTitle.isNotBlank()) {
                        Text(
                            text = "محصول: ${details.productTitle}",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    if (specParts.isNotEmpty()) {
                        Text(
                            text = specParts.joinToString(" • "),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = if (details.amountToman > 0L) "مبلغ: ${formatToman(details.amountToman)}" else "مبلغ: نامشخص",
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

            val codeSummary = buildList {
                if (event.orderCode.isNotBlank()) add("کد سفارش: ${event.orderCode}")
                if (event.trackingCode.isNotBlank() && event.trackingCode != event.orderCode) {
                    add("کد پیگیری: ${event.trackingCode}")
                }
            }
            if (codeSummary.isNotEmpty()) {
                Text(
                    text = codeSummary.joinToString(" | "),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            // Full customer & shipping info block (always shown for receipts or when shipping data exists)
            val hasCustomerShippingInfo = details.mobileFa.isNotBlank() ||
                details.streetAddressFa.isNotBlank() ||
                details.postalCodeFa.isNotBlank() ||
                details.deliveryNoteFa.isNotBlank()
            if (event.eventType == FinancialEventEntity.EVENT_RECEIPT_SUBMITTED || hasCustomerShippingInfo) {
                CustomerShippingDetailsBox(details = details)
            }

            if (event.note.isNotBlank()) {
                Text(
                    text = event.note,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (event.financeStatus == FinancialEventEntity.STATUS_RECEIPT_REJECTED) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    }
                )
            }

            // Receipt photo preview + Approve / Reject actions
            val receiptModel = event.receiptPhotoUrl?.takeIf { it.isNotBlank() }
                ?: event.receiptFileId?.takeIf { it.isNotBlank() }?.let { BaleFileReference.fileIdUri(it) }
            val hasReceipt = !receiptModel.isNullOrBlank() || event.eventType == FinancialEventEntity.EVENT_RECEIPT_SUBMITTED
            if (hasReceipt) {
                if (!receiptModel.isNullOrBlank()) {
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
                                model = receiptModel,
                                contentDescription = "تصویر رسید پرداخت مشتری",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .size(72.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(MaterialTheme.colorScheme.surfaceVariant)
                            )
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(
                                    text = when {
                                        event.receiptApproved -> "✅ واریزی تأیید شده است"
                                        event.financeStatus == FinancialEventEntity.STATUS_RECEIPT_REJECTED -> "❌ رسید رد شده است"
                                        else -> "🖼 تصویر رسید واریز (در انتظار تأیید)"
                                    },
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = when {
                                        event.receiptApproved -> MaterialTheme.colorScheme.tertiary
                                        event.financeStatus == FinancialEventEntity.STATUS_RECEIPT_REJECTED -> MaterialTheme.colorScheme.error
                                        else -> MaterialTheme.colorScheme.primary
                                    }
                                )
                                Text(
                                    text = "برای بزرگ‌نمایی و بررسی دقیق تصویر رسید لمس کنید",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }

                if (!event.receiptApproved && event.financeStatus != FinancialEventEntity.STATUS_PAID) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = onApproveReceipt,
                            enabled = !isBusy,
                            colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.tertiary),
                            modifier = Modifier
                                .weight(1.2f)
                                .heightIn(min = 48.dp)
                                .testTag("approve_receipt_btn_${event.id}")
                        ) {
                            Icon(Icons.Default.Verified, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("تأیید واریزی")
                        }
                        OutlinedButton(
                            onClick = onRejectReceipt,
                            enabled = !isBusy,
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                            modifier = Modifier
                                .weight(0.9f)
                                .heightIn(min = 48.dp)
                                .testTag("reject_receipt_btn_${event.id}")
                        ) {
                            Icon(Icons.Default.Cancel, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("رد")
                        }
                    }
                }

                if (!receiptModel.isNullOrBlank()) {
                    OutlinedButton(
                        onClick = onOpenReceipt,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("view_receipt_btn_${event.id}")
                    ) {
                        Icon(Icons.Default.Image, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("مشاهده تصویر رسید و جزئیات کامل")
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
                        selected = effectiveStatus == st,
                        onClick = { if (effectiveStatus != st) onChangeStatus(st) },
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
private fun CustomerShippingDetailsBox(details: ResolvedReceiptDetails) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                text = "اطلاعات کامل مشتری و ارسال:",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary
            )
            Text(
                text = "نام: ${details.customerName}",
                style = MaterialTheme.typography.bodySmall
            )
            Text(
                text = "موبایل: ${details.mobileFa.ifBlank { "ثبت نشده" }}",
                style = MaterialTheme.typography.bodySmall
            )
            Text(
                text = "آدرس پستی: ${details.streetAddressFa.ifBlank { "ثبت نشده" }}",
                style = MaterialTheme.typography.bodySmall
            )
            Text(
                text = "کد پستی: ${details.postalCodeFa.ifBlank { "ثبت نشده" }}",
                style = MaterialTheme.typography.bodySmall
            )
            Text(
                text = "توضیح ارسال: ${details.deliveryNoteFa.ifBlank { "ندارد" }}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun ReceiptPhotoApprovalDialog(
    event: FinancialEventEntity,
    details: ResolvedReceiptDetails,
    isBusy: Boolean,
    onDismiss: () -> Unit,
    onApprove: () -> Unit,
    onReject: () -> Unit
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.94f)
                .heightIn(max = 760.dp),
            shape = RoundedCornerShape(22.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 6.dp
        ) {
            Column(
                modifier = Modifier
                    .padding(16.dp)
                    .verticalScroll(rememberScrollState()),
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
                            text = "${details.customerName} (${event.customerCode.ifBlank { "—" }}) • ${formatToman(details.amountToman)}",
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
                        .height(300.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant),
                    contentAlignment = Alignment.Center
                ) {
                    val dialogReceiptModel = event.receiptPhotoUrl?.takeIf { it.isNotBlank() }
                        ?: event.receiptFileId?.takeIf { it.isNotBlank() }?.let { BaleFileReference.fileIdUri(it) }
                    AsyncImage(
                        model = dialogReceiptModel,
                        contentDescription = "تصویر کامل رسید واریز مشتری",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize()
                    )
                }

                val productSpecs = buildList {
                    if (details.productTitle.isNotBlank()) add("محصول: ${details.productTitle}")
                    if (details.selectedColor.isNotBlank()) add("رنگ: ${details.selectedColor}")
                    if (details.selectedSize.isNotBlank()) add("سایز: ${details.selectedSize}")
                    if (event.trackingCode.isNotBlank()) add("کد پیگیری: ${event.trackingCode}")
                }
                if (productSpecs.isNotEmpty()) {
                    Text(
                        text = productSpecs.joinToString(" | "),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                CustomerShippingDetailsBox(details = details)

                if (!event.receiptApproved && event.financeStatus != FinancialEventEntity.STATUS_PAID) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Button(
                            onClick = onApprove,
                            enabled = !isBusy,
                            colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.tertiary),
                            modifier = Modifier
                                .weight(1.3f)
                                .heightIn(min = 48.dp)
                                .testTag("dialog_confirm_approve_receipt_btn")
                        ) {
                            Icon(Icons.Default.CheckCircle, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("تأیید واریزی")
                        }
                        OutlinedButton(
                            onClick = onReject,
                            enabled = !isBusy,
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                            modifier = Modifier
                                .weight(0.9f)
                                .heightIn(min = 48.dp)
                                .testTag("dialog_reject_receipt_btn")
                        ) {
                            Icon(Icons.Default.Cancel, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("رد")
                        }
                    }
                } else {
                    OutlinedButton(
                        onClick = onDismiss,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                    ) {
                        Text("بستن")
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RejectReceiptReasonDialog(
    event: FinancialEventEntity,
    isBusy: Boolean,
    onDismiss: () -> Unit,
    onConfirmReject: (String) -> Unit
) {
    var reason by remember(event.id) { mutableStateOf("") }
    val quickReasons = remember {
        listOf(
            "تصویر رسید ناخوانا است؛ لطفاً عکس واضح‌تر بفرستید.",
            "مبلغ واریزی با مبلغ سفارش مطابقت ندارد.",
            "شماره پیگیری یا تاریخ واریز در تصویر مشخص نیست.",
            "واریزی به حساب فروشگاه ثبت نشده است."
        )
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = "رد رسید پرداخت",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "دلیل رد رسید برای ${event.customerName.ifBlank { "مشتری" }} را مشخص کنید تا مستقیم در بله ارسال شود:",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    quickReasons.forEachIndexed { idx, preset ->
                        AssistChip(
                            onClick = { reason = preset },
                            label = {
                                Text(
                                    text = preset.take(36),
                                    style = MaterialTheme.typography.labelSmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            },
                            modifier = Modifier.testTag("reject_reason_preset_$idx")
                        )
                    }
                }
                OutlinedTextField(
                    value = reason,
                    onValueChange = { reason = it },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("reject_receipt_reason_input"),
                    label = { Text("دلیل رد رسید") },
                    placeholder = { Text("مثلاً: مبلغ ناقص است یا تصویر خوانا نیست…") },
                    minLines = 2,
                    maxLines = 4,
                    shape = RoundedCornerShape(14.dp)
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirmReject(reason.trim()) },
                enabled = !isBusy && reason.trim().isNotBlank(),
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("confirm_reject_receipt_btn")
            ) {
                Text("رد و ارسال دلیل به مشتری")
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.heightIn(min = 48.dp)
            ) {
                Text("انصراف")
            }
        }
    )
}
