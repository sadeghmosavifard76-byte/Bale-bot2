package com.example.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.CreditCard
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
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
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.data.model.BotContact
import com.example.data.model.GatewayType
import com.example.data.model.LeatherProduct
import com.example.data.model.PaymentLink
import com.example.data.model.PaymentStatus
import com.example.data.model.formatToman

@Composable
fun PaymentsScreen(
    links: List<PaymentLink>,
    products: List<LeatherProduct>,
    contacts: List<BotContact>,
    defaultGatewayUrl: String,
    isBusy: Boolean,
    onCreateLink: (PaymentLink) -> Unit,
    onMarkStatus: (String, PaymentStatus) -> Unit,
    onDeleteLink: (String) -> Unit,
    onSendToBale: (PaymentLink) -> Unit
) {
    var searchQuery by remember { mutableStateOf("") }
    var selectedStatus by remember { mutableStateOf<PaymentStatus?>(null) }
    var showCreateDialog by remember { mutableStateOf(false) }

    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current

    val paidTotal = remember(links) {
        links.filter { it.statusEnum() == PaymentStatus.PAID }.sumOf { it.amountToman }
    }
    val pendingTotal = remember(links) {
        links.filter { it.statusEnum() == PaymentStatus.PENDING }.sumOf { it.amountToman }
    }

    val filtered = remember(links, searchQuery, selectedStatus) {
        val q = searchQuery.trim().lowercase()
        links.filter { l ->
            val matchesQuery = q.isEmpty() ||
                l.title.lowercase().contains(q) ||
                l.customerName.lowercase().contains(q) ||
                l.productName.lowercase().contains(q) ||
                l.trackingCode.lowercase().contains(q)
            val matchesStatus = selectedStatus == null || l.statusEnum() == selectedStatus
            matchesQuery && matchesStatus
        }.sortedByDescending { it.createdAt?.seconds ?: 0L }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 88.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Financial summary
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Card(
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(18.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer)
                    ) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                text = "پرداخت‌شده",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onTertiaryContainer
                            )
                            Text(
                                text = formatToman(paidTotal),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.tertiary
                            )
                        }
                    }
                    Card(
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(18.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)
                    ) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                text = "در انتظار پرداخت",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSecondaryContainer
                            )
                            Text(
                                text = formatToman(pendingTotal),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.secondary
                            )
                        }
                    }
                }
            }

            item {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("payment_search_input"),
                    placeholder = { Text("جستجو در نام مشتری، محصول یا کد پیگیری…") },
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                    trailingIcon = {
                        if (searchQuery.isNotEmpty()) {
                            IconButton(onClick = { searchQuery = "" }) {
                                Icon(Icons.Default.Clear, contentDescription = "پاک کردن")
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
                            label = { Text("همه (${links.size})") }
                        )
                    }
                    items(PaymentStatus.entries) { st ->
                        FilterChip(
                            selected = selectedStatus == st,
                            onClick = { selectedStatus = if (selectedStatus == st) null else st },
                            label = { Text(st.faLabel) }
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
                                Icons.Default.CreditCard,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(38.dp)
                            )
                            Text("لینک پرداخت یا فاکتوری ثبت نشده است", style = MaterialTheme.typography.titleSmall)
                            Text(
                                "دکمه «+» را بزنید تا فاکتور بومی بله یا لینک درگاه زرین‌پال/آیدی‌پی بسازید.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            } else {
                items(filtered, key = { it.id }) { link ->
                    PaymentLinkCard(
                        link = link,
                        isBusy = isBusy,
                        onCopy = {
                            val textToCopy = link.url.ifBlank {
                                "${link.title} - ${formatToman(link.amountToman)} - کد: ${link.trackingCode}"
                            }
                            clipboard.setText(AnnotatedString(textToCopy))
                        },
                        onShare = {
                            val shareText = buildString {
                                append("🧾 ${link.title}\n")
                                if (link.productName.isNotBlank()) append("محصول: ${link.productName}\n")
                                append("مبلغ: ${formatToman(link.amountToman)}\n")
                                if (link.trackingCode.isNotBlank()) append("کد پیگیری: ${link.trackingCode}\n")
                                if (link.url.isNotBlank()) append("لینک/اطلاعات پرداخت:\n${link.url}")
                            }
                            val intent = Intent(Intent.ACTION_SEND).apply {
                                type = "text/plain"
                                putExtra(Intent.EXTRA_TEXT, shareText)
                            }
                            context.startActivity(Intent.createChooser(intent, "اشتراک‌گذاری لینک پرداخت"))
                        },
                        onOpenUrl = {
                            if (link.url.startsWith("http://") || link.url.startsWith("https://")) {
                                runCatching {
                                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(link.url)))
                                }
                            }
                        },
                        onSendToBale = { onSendToBale(link) },
                        onMarkPaid = { onMarkStatus(link.id, PaymentStatus.PAID) },
                        onDelete = { onDeleteLink(link.id) }
                    )
                }
            }
        }

        FloatingActionButton(
            onClick = { showCreateDialog = true },
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(16.dp)
                .testTag("add_payment_link_fab"),
            containerColor = MaterialTheme.colorScheme.primary,
            contentColor = MaterialTheme.colorScheme.onPrimary
        ) {
            Icon(Icons.Default.Add, contentDescription = "ساخت لینک پرداخت جدید")
        }
    }

    if (showCreateDialog) {
        CreatePaymentLinkDialog(
            products = products,
            contacts = contacts,
            defaultGatewayUrl = defaultGatewayUrl,
            onDismiss = { showCreateDialog = false },
            onCreate = {
                onCreateLink(it)
                showCreateDialog = false
            }
        )
    }
}

@Composable
private fun PaymentLinkCard(
    link: PaymentLink,
    isBusy: Boolean,
    onCopy: () -> Unit,
    onShare: () -> Unit,
    onOpenUrl: () -> Unit,
    onSendToBale: () -> Unit,
    onMarkPaid: () -> Unit,
    onDelete: () -> Unit
) {
    val status = link.statusEnum()
    val statusContainer = when (status) {
        PaymentStatus.PAID -> MaterialTheme.colorScheme.tertiaryContainer
        PaymentStatus.PENDING -> MaterialTheme.colorScheme.secondaryContainer
        PaymentStatus.EXPIRED -> MaterialTheme.colorScheme.errorContainer
    }
    val statusTextColor = when (status) {
        PaymentStatus.PAID -> MaterialTheme.colorScheme.tertiary
        PaymentStatus.PENDING -> MaterialTheme.colorScheme.secondary
        PaymentStatus.EXPIRED -> MaterialTheme.colorScheme.error
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(color = statusContainer, shape = RoundedCornerShape(99.dp)) {
                    Text(
                        text = status.faLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = statusTextColor,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp)
                    )
                }
                Text(
                    text = link.gatewayEnum().faLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Text(link.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Text(
                text = formatToman(link.amountToman),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.Bold
            )

            val meta = buildString {
                if (link.customerName.isNotBlank()) append("مشتری: ${link.customerName}  ")
                if (link.customerChatId.isNotBlank()) append("چت: ${link.customerChatId}  ")
                if (link.trackingCode.isNotBlank()) append("کد: ${link.trackingCode}")
            }
            if (meta.isNotBlank()) {
                Text(meta, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (link.url.isNotBlank()) {
                Text(link.url, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.tertiary)
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Button(
                    onClick = onSendToBale,
                    enabled = !isBusy && link.customerChatId.isNotBlank(),
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Icon(Icons.AutoMirrored.Filled.Send, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("ارسال در بله")
                }
                if (status != PaymentStatus.PAID) {
                    OutlinedButton(
                        onClick = onMarkPaid,
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(Icons.Default.CheckCircle, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("تأیید پرداخت")
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End
            ) {
                IconButton(onClick = onCopy) {
                    Icon(Icons.Default.ContentCopy, contentDescription = "کپی لینک پرداخت")
                }
                IconButton(onClick = onShare) {
                    Icon(Icons.Default.Share, contentDescription = "اشتراک‌گذاری فاکتور")
                }
                if (link.url.startsWith("http://") || link.url.startsWith("https://")) {
                    IconButton(onClick = onOpenUrl) {
                        Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = "باز کردن در مرورگر")
                    }
                }
                IconButton(onClick = onDelete) {
                    Icon(Icons.Default.Delete, contentDescription = "حذف فاکتور", tint = MaterialTheme.colorScheme.error)
                }
            }
        }
    }
}

@Composable
private fun CreatePaymentLinkDialog(
    products: List<LeatherProduct>,
    contacts: List<BotContact>,
    defaultGatewayUrl: String,
    onDismiss: () -> Unit,
    onCreate: (PaymentLink) -> Unit
) {
    var title by remember { mutableStateOf("") }
    var productName by remember { mutableStateOf("") }
    var amountText by remember { mutableStateOf("") }
    var customerName by remember { mutableStateOf("") }
    var customerChatId by remember { mutableStateOf("") }
    var gatewayType by remember { mutableStateOf(GatewayType.ZARINPAL) }
    var url by remember { mutableStateOf(defaultGatewayUrl) }
    var trackingCode by remember { mutableStateOf("CHM-${(1000..9999).random()}") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("ساخت لینک پرداخت و فاکتور بله") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (products.isNotEmpty()) {
                    Text("انتخاب سریع از محصولات کاتالوگ:", style = MaterialTheme.typography.labelMedium)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(products) { prod ->
                            FilterChip(
                                selected = productName == prod.title,
                                onClick = {
                                    productName = prod.title
                                    if (title.isBlank()) title = "فاکتور ${prod.title}"
                                    amountText = prod.priceToman.toString()
                                    if (!prod.paymentUrl.isNullOrBlank()) url = prod.paymentUrl
                                },
                                label = { Text(prod.title) }
                            )
                        }
                    }
                }
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("عنوان فاکتور *") },
                    modifier = Modifier.fillMaxWidth().testTag("payment_title_input"),
                    singleLine = true
                )
                OutlinedTextField(
                    value = amountText,
                    onValueChange = { amountText = it.filter(Char::isDigit) },
                    label = { Text("مبلغ (تومان) *") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth().testTag("payment_amount_input"),
                    singleLine = true
                )
                Text("درگاه / روش پرداخت:", style = MaterialTheme.typography.labelMedium)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(GatewayType.entries) { gw ->
                        FilterChip(
                            selected = gatewayType == gw,
                            onClick = { gatewayType = gw },
                            label = { Text(gw.faLabel) }
                        )
                    }
                }
                OutlinedTextField(
                    value = url,
                    onValueChange = { url = it },
                    label = {
                        Text(
                            if (gatewayType == GatewayType.CARD_TO_CARD) "شماره کارت و نام صاحب حساب"
                            else "آدرس لینک درگاه پرداخت (https://...)"
                        )
                    },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true
                )
                OutlinedTextField(
                    value = customerName,
                    onValueChange = { customerName = it },
                    label = { Text("نام مشتری") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true
                )
                OutlinedTextField(
                    value = customerChatId,
                    onValueChange = { customerChatId = it },
                    label = { Text("شناسه چت بله مشتری (برای ارسال مستقیم)") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true
                )
                if (contacts.isNotEmpty()) {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(contacts) { c ->
                            FilterChip(
                                selected = customerChatId == c.chatId,
                                onClick = {
                                    customerChatId = c.chatId
                                    if (customerName.isBlank()) customerName = c.displayName
                                },
                                label = { Text(c.displayName) }
                            )
                        }
                    }
                }
                OutlinedTextField(
                    value = trackingCode,
                    onValueChange = { trackingCode = it },
                    label = { Text("کد پیگیری سفارش") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onCreate(
                        PaymentLink(
                            title = title.trim(),
                            customerName = customerName.trim(),
                            customerChatId = customerChatId.trim(),
                            productName = productName.trim(),
                            amountToman = amountText.toLongOrNull() ?: 0L,
                            gatewayType = gatewayType.name,
                            url = url.trim(),
                            trackingCode = trackingCode.trim(),
                            status = PaymentStatus.PENDING.name
                        )
                    )
                },
                enabled = title.isNotBlank() && (amountText.toLongOrNull() ?: 0L) > 0L,
                modifier = Modifier.testTag("save_payment_link_btn")
            ) {
                Text("ثبت فاکتور")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("انصراف") }
        }
    )
}
