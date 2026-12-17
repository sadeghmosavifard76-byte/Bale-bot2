package com.example.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import com.example.ui.components.CompactWrappingChipGroup
import com.example.ui.components.WrappingChipLabel
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.CloudQueue
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.CreditCard
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.HourglassTop
import androidx.compose.material.icons.filled.LocalShipping
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.data.model.BotContact
import com.example.data.model.BotSettings
import com.example.data.model.CrmCustomerThread
import com.example.data.model.GatewayType
import com.example.data.model.LeatherProduct
import com.example.data.model.PaymentLink
import com.example.data.model.PaymentStatus
import com.example.data.model.formatToman
import com.example.data.remote.ServerOrderDto
import com.example.finance.OrderLifecycleManager
import com.example.finance.PaymentExecutionMode
import com.example.finance.PaymentStrategyRegistry
import com.example.finance.TrackingCodeGenerator
import com.example.ui.ServerOrdersUiState
import com.example.ui.components.AtelierBannerHeader
import com.example.ui.components.AtelierMetricTile
import com.example.ui.components.BalePaymentMenuLivePreview
import com.example.ui.components.leatherStitchBorder
import com.example.ui.theme.MonoCodeTextStyle
import com.example.util.SecretMasker

@Composable
fun PaymentsScreen(
    links: List<PaymentLink>,
    products: List<LeatherProduct>,
    contacts: List<BotContact>,
    crmThreads: List<CrmCustomerThread>,
    settings: BotSettings,
    isBusy: Boolean,
    onCreateLink: (PaymentLink) -> Unit,
    onMarkStatus: (String, PaymentStatus) -> Unit,
    onAdvanceOrderStatus: (PaymentLink, PaymentStatus, String) -> Unit,
    onDeleteLink: (String) -> Unit,
    onSendToBale: (PaymentLink) -> Unit,
    onOpenBotSettings: (() -> Unit)? = null,
    serverOrdersState: ServerOrdersUiState = ServerOrdersUiState.Idle,
    onRefreshServerOrders: () -> Unit = {}
) {
    var searchQuery by remember { mutableStateOf("") }
    var selectedStatus by remember { mutableStateOf<PaymentStatus?>(null) }
    var selectedGateway by remember { mutableStateOf<GatewayType?>(null) }
    var showCreateDialog by remember { mutableStateOf(false) }
    var shippingDialogOrder by remember { mutableStateOf<PaymentLink?>(null) }

    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current

    val settledStatuses = setOf(PaymentStatus.PAID, PaymentStatus.CONFIRMED, PaymentStatus.SHIPPED)
    val paidTotal = remember(links) {
        links.filter { it.statusEnum() in settledStatuses }.sumOf { it.amountToman }
    }
    val paidCount = remember(links) {
        links.count { it.statusEnum() in settledStatuses }
    }
    val pendingTotal = remember(links) {
        links.filter { it.statusEnum() == PaymentStatus.PENDING }.sumOf { it.amountToman }
    }
    val pendingCount = remember(links) {
        links.count { it.statusEnum() == PaymentStatus.PENDING }
    }

    val filtered = remember(links, searchQuery, selectedStatus, selectedGateway) {
        val q = searchQuery.trim().lowercase()
        links.filter { l ->
            val matchesQuery = q.isEmpty() ||
                l.title.lowercase().contains(q) ||
                l.customerName.lowercase().contains(q) ||
                l.productName.lowercase().contains(q) ||
                l.trackingCode.lowercase().contains(q)
            val matchesStatus = selectedStatus == null || l.statusEnum() == selectedStatus
            val matchesGw = selectedGateway == null || l.gatewayEnum() == selectedGateway
            matchesQuery && matchesStatus && matchesGw
        }.sortedByDescending { it.createdAt?.seconds ?: 0L }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 88.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                AtelierBannerHeader(
                    badge = "۸ روش پرداخت + چرخه ۴ مرحله‌ای سفارش",
                    title = "مالی، درگاه‌ها و پیگیری سفارش",
                    subtitle = "بله، اسنپ‌پی، ترب‌پی، دیجی‌پی، کارت‌به‌کارت رمزنگاری‌شده، زرین‌پال، آیدی‌پی و لینک اختصاصی با کد پیگیری یکتا و ارسال خودکار.",
                    icon = Icons.Default.AccountBalanceWallet
                )
            }

            // Sales Analytics Tiles
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    AtelierMetricTile(
                        title = "فروش تسویه‌شده",
                        value = formatToman(paidTotal),
                        subtitle = "$paidCount سفارش پرداخت/تأیید/ارسال",
                        icon = Icons.Default.CheckCircle,
                        accent = MaterialTheme.colorScheme.tertiary,
                        modifier = Modifier.weight(1f)
                    )
                    AtelierMetricTile(
                        title = "در انتظار پرداخت",
                        value = formatToman(pendingTotal),
                        subtitle = "$pendingCount سفارش باز",
                        icon = Icons.Default.HourglassTop,
                        accent = MaterialTheme.colorScheme.secondary,
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            // External Bot Server Orders (`GET /api/orders`)
            item {
                ServerOrdersCard(
                    settings = settings,
                    state = serverOrdersState,
                    onRefresh = onRefreshServerOrders,
                    onOpenBotSettings = onOpenBotSettings
                )
            }

            // 8 Payment Gateways filter grid (zero horizontal scroll)
            item {
                CompactWrappingChipGroup(
                    horizontalSpacing = 6.dp,
                    verticalSpacing = 4.dp,
                    modifier = Modifier.testTag("payments_gateway_wrap_group")
                ) {
                    FilterChip(
                        selected = selectedGateway == null,
                        onClick = { selectedGateway = null },
                        label = { WrappingChipLabel("همه ۸ روش") }
                    )
                    GatewayType.PRIMARY_EIGHT.forEach { gw ->
                        val count = links.count { it.gatewayEnum() == gw }
                        FilterChip(
                            selected = selectedGateway == gw,
                            onClick = { selectedGateway = if (selectedGateway == gw) null else gw },
                            label = { WrappingChipLabel(if (count > 0) "${gw.faLabel} ($count)" else gw.faLabel) },
                            modifier = Modifier.testTag("gateway_filter_${gw.name}")
                        )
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
                CompactWrappingChipGroup(horizontalSpacing = 6.dp, verticalSpacing = 4.dp) {
                    FilterChip(
                        selected = selectedStatus == null,
                        onClick = { selectedStatus = null },
                        label = { WrappingChipLabel("همه مراحل (${links.size})") }
                    )
                    PaymentStatus.entries.forEach { st ->
                        FilterChip(
                            selected = selectedStatus == st,
                            onClick = { selectedStatus = if (selectedStatus == st) null else st },
                            label = { WrappingChipLabel(st.faLabel) }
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
                            Text("سفارش یا فاکتوری ثبت نشده است", style = MaterialTheme.typography.titleSmall)
                            Text(
                                "دکمه «+» را بزنید تا سفارش جدید با یکی از ۸ روش پرداخت و کد پیگیری یکتا بسازید.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            } else {
                items(filtered, key = { it.id }) { link ->
                    val resolution = remember(link, settings) {
                        PaymentStrategyRegistry.resolve(link, settings)
                    }
                    PaymentLinkCard(
                        link = link,
                        executionMode = resolution.mode,
                        safeDisplay = resolution.uiSafeDisplay,
                        isBusy = isBusy,
                        onCopy = {
                            val textToCopy = buildString {
                                append("${link.title} — ${formatToman(link.amountToman)}")
                                if (link.trackingCode.isNotBlank()) append(" | کد پیگیری: ${link.trackingCode}")
                                if (link.url.startsWith("http://") || link.url.startsWith("https://")) {
                                    append("\n${link.url}")
                                }
                            }
                            clipboard.setText(AnnotatedString(textToCopy))
                        },
                        onShare = {
                            val shareText = buildString {
                                append("🧾 ${link.title}\n")
                                if (link.productName.isNotBlank()) append("محصول: ${link.productName}\n")
                                append("مبلغ: ${formatToman(link.amountToman)}\n")
                                append("روش پرداخت: ${link.gatewayEnum().faLabel}\n")
                                if (link.trackingCode.isNotBlank()) append("کد پیگیری: ${link.trackingCode}\n")
                                if (link.url.startsWith("http://") || link.url.startsWith("https://")) {
                                    append("لینک پرداخت:\n${link.url}")
                                }
                            }
                            val intent = Intent(Intent.ACTION_SEND).apply {
                                type = "text/plain"
                                putExtra(Intent.EXTRA_TEXT, shareText)
                            }
                            context.startActivity(Intent.createChooser(intent, "اشتراک‌گذاری فاکتور"))
                        },
                        onOpenUrl = {
                            val safeUrl = com.example.util.HtmlExporter.safeHttpsUrl(link.url)
                            if (safeUrl != null) {
                                runCatching {
                                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(safeUrl)))
                                }
                            }
                        },
                        onSendToBale = { onSendToBale(link) },
                        onAdvanceNextStage = { nextStage ->
                            if (nextStage == PaymentStatus.SHIPPED) {
                                shippingDialogOrder = link
                            } else {
                                onAdvanceOrderStatus(link, nextStage, "")
                            }
                        },
                        onCancelOrder = { onMarkStatus(link.id, PaymentStatus.EXPIRED) },
                        onDelete = { onDeleteLink(link.id) }
                    )
                }
            }

            // Live preview of the exact payment menu customers see in Bale
            item {
                BalePaymentMenuLivePreview(
                    settings = settings,
                    paymentLinks = links,
                    onOpenSettings = onOpenBotSettings
                )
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
            Icon(Icons.Default.Add, contentDescription = "ساخت فاکتور و سفارش جدید")
        }
    }

    if (showCreateDialog) {
        CreatePaymentLinkDialog(
            products = products,
            contacts = contacts,
            crmThreads = crmThreads,
            existingCodes = links.map { it.trackingCode }.toSet(),
            settings = settings,
            onDismiss = { showCreateDialog = false },
            onCreate = {
                onCreateLink(it)
                showCreateDialog = false
            }
        )
    }

    val orderToShip = shippingDialogOrder
    if (orderToShip != null) {
        var postalCode by remember(orderToShip.id) { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { shippingDialogOrder = null },
            title = { Text("ثبت ارسال سفارش و ارسال کد رهگیری") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "کد پیگیری یکتای سفارش (${orderToShip.trackingCode}) به‌صورت خودکار در بله برای مشتری ارسال می‌شود. در صورت تمایل کد مرسوله پست/تیپاکس را هم وارد کنید:",
                        style = MaterialTheme.typography.bodySmall
                    )
                    OutlinedTextField(
                        value = postalCode,
                        onValueChange = { postalCode = it },
                        label = { Text("کد رهگیری پست / تیپاکس (اختیاری)") },
                        modifier = Modifier.fillMaxWidth().testTag("postal_tracking_input"),
                        singleLine = true
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        onAdvanceOrderStatus(orderToShip, PaymentStatus.SHIPPED, postalCode.trim())
                        shippingDialogOrder = null
                    },
                    modifier = Modifier.heightIn(min = 48.dp).testTag("confirm_ship_order_btn")
                ) {
                    Icon(Icons.Default.LocalShipping, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("ثبت ارسال و اطلاع‌رسانی")
                }
            },
            dismissButton = {
                TextButton(onClick = { shippingDialogOrder = null }) { Text("انصراف") }
            }
        )
    }
}

@Composable
private fun OrderLifecycleStepper(currentStatus: PaymentStatus) {
    val stages = OrderLifecycleManager.lifecycleStages
    val currentRank = currentStatus.stageIndex

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        stages.forEachIndexed { idx, stage ->
            val reached = currentRank >= stage.stageIndex && currentStatus != PaymentStatus.EXPIRED
            val isCurrent = currentStatus == stage
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.weight(1f)
            ) {
                Box(
                    modifier = Modifier
                        .size(24.dp)
                        .clip(CircleShape)
                        .background(
                            when {
                                isCurrent -> MaterialTheme.colorScheme.primary
                                reached -> MaterialTheme.colorScheme.tertiary
                                else -> MaterialTheme.colorScheme.surfaceVariant
                            }
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "${idx + 1}",
                        style = MaterialTheme.typography.labelSmall,
                        color = when {
                            isCurrent -> MaterialTheme.colorScheme.onPrimary
                            reached -> MaterialTheme.colorScheme.onTertiary
                            else -> MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        fontWeight = FontWeight.Bold
                    )
                }
                Spacer(Modifier.height(3.dp))
                Text(
                    text = when (stage) {
                        PaymentStatus.PENDING -> "ایجاد"
                        PaymentStatus.PAID -> "پرداخت"
                        PaymentStatus.CONFIRMED -> "تأیید"
                        PaymentStatus.SHIPPED -> "ارسال"
                        PaymentStatus.EXPIRED -> "لغو"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = if (reached) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                    fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Normal
                )
            }
        }
    }
}

@Composable
private fun PaymentLinkCard(
    link: PaymentLink,
    executionMode: PaymentExecutionMode,
    safeDisplay: String,
    isBusy: Boolean,
    onCopy: () -> Unit,
    onShare: () -> Unit,
    onOpenUrl: () -> Unit,
    onSendToBale: () -> Unit,
    onAdvanceNextStage: (PaymentStatus) -> Unit,
    onCancelOrder: () -> Unit,
    onDelete: () -> Unit
) {
    val status = link.statusEnum()
    val nextStage = OrderLifecycleManager.nextStage(status)
    val nextActionLabel = OrderLifecycleManager.nextActionLabelFa(status)

    val statusContainer = when (status) {
        PaymentStatus.SHIPPED -> MaterialTheme.colorScheme.primaryContainer
        PaymentStatus.CONFIRMED, PaymentStatus.PAID -> MaterialTheme.colorScheme.tertiaryContainer
        PaymentStatus.PENDING -> MaterialTheme.colorScheme.secondaryContainer
        PaymentStatus.EXPIRED -> MaterialTheme.colorScheme.errorContainer
    }
    val statusTextColor = when (status) {
        PaymentStatus.SHIPPED -> MaterialTheme.colorScheme.onPrimaryContainer
        PaymentStatus.CONFIRMED, PaymentStatus.PAID -> MaterialTheme.colorScheme.onTertiaryContainer
        PaymentStatus.PENDING -> MaterialTheme.colorScheme.onSecondaryContainer
        PaymentStatus.EXPIRED -> MaterialTheme.colorScheme.onErrorContainer
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .leatherStitchBorder(cornerRadius = 18.dp),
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
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f),
                        shape = RoundedCornerShape(99.dp)
                    ) {
                        Text(
                            text = link.gatewayEnum().faLabel,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                        )
                    }
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        shape = RoundedCornerShape(99.dp)
                    ) {
                        Text(
                            text = executionMode.faLabel,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                        )
                    }
                }
            }

            // 4-stage visual order lifecycle stepper
            OrderLifecycleStepper(currentStatus = status)

            Text(link.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = formatToman(link.amountToman),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.Bold
                )
                if (link.trackingCode.isNotBlank()) {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        Text(
                            text = link.trackingCode,
                            style = MonoCodeTextStyle,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                        )
                    }
                }
            }

            val meta = buildString {
                if (link.customerName.isNotBlank()) append("مشتری: ${link.customerName}  ")
                if (link.customerChatId.isNotBlank()) append("چت بله: ${link.customerChatId}")
            }
            if (meta.isNotBlank()) {
                Text(meta, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (safeDisplay.isNotBlank()) {
                Text(
                    text = SecretMasker.sanitizeText(safeDisplay),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.tertiary
                )
            }

            // Primary Actions: Send Invoice to Bale + Advance Lifecycle Stage
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = onSendToBale,
                    enabled = !isBusy && link.customerChatId.isNotBlank(),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("send_invoice_bale_${link.id}"),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Icon(Icons.AutoMirrored.Filled.Send, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("ارسال فاکتور")
                }
                if (nextStage != null && nextActionLabel != null) {
                    Button(
                        onClick = { onAdvanceNextStage(nextStage) },
                        enabled = !isBusy,
                        modifier = Modifier
                            .weight(1.25f)
                            .heightIn(min = 48.dp)
                            .testTag("advance_order_${link.id}"),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(
                            imageVector = if (nextStage == PaymentStatus.SHIPPED) Icons.Default.LocalShipping else Icons.AutoMirrored.Filled.ArrowForward,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(nextActionLabel, maxLines = 1)
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (status == PaymentStatus.PENDING) {
                    TextButton(onClick = onCancelOrder) {
                        Text("لغو سفارش", color = MaterialTheme.colorScheme.error)
                    }
                } else {
                    Spacer(Modifier.width(1.dp))
                }
                Row {
                    IconButton(onClick = onCopy) {
                        Icon(Icons.Default.ContentCopy, contentDescription = "کپی اطلاعات سفارش")
                    }
                    IconButton(onClick = onShare) {
                        Icon(Icons.Default.Share, contentDescription = "اشتراک‌گذاری فاکتور")
                    }
                    if (link.url.startsWith("http://") || link.url.startsWith("https://")) {
                        IconButton(onClick = onOpenUrl) {
                            Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = "باز کردن لینک")
                        }
                    }
                    IconButton(onClick = onDelete) {
                        Icon(Icons.Default.Delete, contentDescription = "حذف سفارش", tint = MaterialTheme.colorScheme.error)
                    }
                }
            }
        }
    }
}

@Composable
private fun CreatePaymentLinkDialog(
    products: List<LeatherProduct>,
    contacts: List<BotContact>,
    crmThreads: List<CrmCustomerThread>,
    existingCodes: Set<String>,
    settings: BotSettings,
    onDismiss: () -> Unit,
    onCreate: (PaymentLink) -> Unit
) {
    fun defaultUrlFor(gw: GatewayType): String = when (gw) {
        GatewayType.SNAPP_PAY -> settings.snappPayUrl
        GatewayType.TOROB_PAY -> settings.torobPayUrl
        GatewayType.DIGIPAY -> settings.digiPayUrl
        GatewayType.ZARINPAL -> settings.zarinpalManualUrl.ifBlank { settings.defaultCardOrGateway }
        GatewayType.IDPAY -> settings.idpayManualUrl.ifBlank { settings.defaultCardOrGateway }
        GatewayType.CARD_TO_CARD -> "" // Card number comes from encrypted SecretStore, never stored plaintext in URL
        else -> settings.defaultCardOrGateway
    }

    var title by remember { mutableStateOf("") }
    var productName by remember { mutableStateOf("") }
    var amountText by remember { mutableStateOf("") }
    var customerName by remember { mutableStateOf(crmThreads.firstOrNull()?.displayName.orEmpty()) }
    var customerChatId by remember { mutableStateOf(crmThreads.firstOrNull()?.chatId.orEmpty()) }
    var gatewayType by remember { mutableStateOf(GatewayType.BALE_WALLET) }
    var url by remember { mutableStateOf(defaultUrlFor(GatewayType.BALE_WALLET)) }
    val generatedTrackingCode = remember { TrackingCodeGenerator.generateUnique(existingCodes = existingCodes) }

    val previewResolution = remember(gatewayType, url, title, amountText, settings) {
        PaymentStrategyRegistry.resolve(
            link = PaymentLink(
                title = title.ifBlank { "فاکتور جدید" },
                amountToman = amountText.toLongOrNull() ?: 0L,
                gatewayType = gatewayType.name,
                url = url.trim(),
                trackingCode = generatedTrackingCode
            ),
            settings = settings
        )
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("ثبت سفارش و انتخاب روش پرداخت") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (products.isNotEmpty()) {
                    Text("انتخاب سریع از کاتالوگ:", style = MaterialTheme.typography.labelMedium)
                    CompactWrappingChipGroup(horizontalSpacing = 6.dp, verticalSpacing = 4.dp) {
                        products.forEach { prod ->
                            FilterChip(
                                selected = productName == prod.title,
                                onClick = {
                                    productName = prod.title
                                    if (title.isBlank()) title = "سفارش ${prod.title}"
                                    amountText = prod.priceToman.toString()
                                    if (!prod.paymentUrl.isNullOrBlank() && gatewayType != GatewayType.CARD_TO_CARD) {
                                        url = prod.paymentUrl
                                    }
                                },
                                label = { WrappingChipLabel(prod.title) }
                            )
                        }
                    }
                }
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("عنوان سفارش / فاکتور *") },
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
                Text("انتخاب از ۸ روش پرداخت:", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                CompactWrappingChipGroup(horizontalSpacing = 6.dp, verticalSpacing = 4.dp) {
                    GatewayType.PRIMARY_EIGHT.forEach { gw ->
                        FilterChip(
                            selected = gatewayType == gw,
                            onClick = {
                                gatewayType = gw
                                url = defaultUrlFor(gw)
                            },
                            label = { WrappingChipLabel(gw.faLabel) },
                            modifier = Modifier.testTag("create_gw_${gw.name}")
                        )
                    }
                }

                // Transparent Strategy Mode indicator (Official vs Manual Link vs Encrypted Card)
                Surface(
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(
                            text = "حالت اجرا: ${previewResolution.mode.faLabel}",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = previewResolution.uiSafeDisplay,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                    }
                }

                if (gatewayType != GatewayType.CARD_TO_CARD) {
                    OutlinedTextField(
                        value = url,
                        onValueChange = { url = it },
                        label = {
                            Text(
                                when (gatewayType) {
                                    GatewayType.BALE_WALLET -> "لینک پرداخت دستی (اختیاری؛ در صورت ثبت توکن بله فاکتور بومی ارسال می‌شود)"
                                    else -> "لینک پرداخت دستی (${gatewayType.faLabel})"
                                }
                            )
                        },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true
                    )
                }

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
                    label = { Text("شناسه چت بله مشتری (برای ارسال فاکتور و کد رهگیری)") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true
                )
                if (crmThreads.isNotEmpty() || contacts.isNotEmpty()) {
                    CompactWrappingChipGroup(horizontalSpacing = 6.dp, verticalSpacing = 4.dp) {
                        crmThreads.forEach { t ->
                            FilterChip(
                                selected = customerChatId == t.chatId,
                                onClick = {
                                    customerChatId = t.chatId
                                    if (customerName.isBlank()) customerName = t.displayName
                                },
                                label = { WrappingChipLabel(t.displayName) }
                            )
                        }
                        contacts.forEach { c ->
                            FilterChip(
                                selected = customerChatId == c.chatId,
                                onClick = {
                                    customerChatId = c.chatId
                                    if (customerName.isBlank()) customerName = c.displayName
                                },
                                label = { WrappingChipLabel(c.displayName) }
                            )
                        }
                    }
                }

                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "کد پیگیری یکتای خودکار: $generatedTrackingCode",
                        style = MonoCodeTextStyle,
                        modifier = Modifier.padding(10.dp)
                    )
                }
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
                            url = if (gatewayType == GatewayType.CARD_TO_CARD) "" else url.trim(),
                            trackingCode = generatedTrackingCode,
                            status = PaymentStatus.PENDING.name
                        )
                    )
                },
                enabled = title.isNotBlank() && (amountText.toLongOrNull() ?: 0L) > 0L,
                modifier = Modifier.heightIn(min = 48.dp).testTag("save_payment_link_btn")
            ) {
                Text("ثبت سفارش")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("انصراف") }
        }
    )
}

@Composable
private fun ServerOrdersCard(
    settings: BotSettings,
    state: ServerOrdersUiState,
    onRefresh: () -> Unit,
    onOpenBotSettings: (() -> Unit)?
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .leatherStitchBorder(cornerRadius = 18.dp)
            .testTag("payments_server_orders_card"),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.CloudQueue,
                        contentDescription = "سفارش‌های سرور ربات",
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Column {
                        Text(
                            text = "سفارش‌های سرور ربات",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold
                        )
                        val countHint = (state as? ServerOrdersUiState.Ready)?.orders?.size?.let { "$it سفارش ثبت‌شده" }
                            ?: if (settings.isServerConfigured) "دریافت از API سرور" else "سرور تنظیم نشده"
                        Text(
                            text = countHint,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Button(
                    onClick = onRefresh,
                    enabled = state !is ServerOrdersUiState.Loading,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("payments_refresh_server_orders_btn")
                ) {
                    Icon(Icons.Default.Refresh, contentDescription = "تازه‌سازی سفارش‌های سرور", modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("تازه‌سازی")
                }
            }

            when (state) {
                ServerOrdersUiState.Idle, ServerOrdersUiState.NotConfigured -> {
                    if (!settings.isServerConfigured) {
                        Text(
                            text = "برای مشاهده سفارش‌های ثبت‌شده در سرور ربات بله، آدرس HTTPS و کلید مدیر را در تنظیمات «اتصال به سرور» ذخیره کنید.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (onOpenBotSettings != null) {
                            OutlinedButton(
                                onClick = onOpenBotSettings,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .testTag("payments_open_server_settings_btn")
                            ) {
                                Icon(Icons.Default.Settings, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("تنظیم اتصال به سرور")
                            }
                        }
                    } else {
                        Text(
                            text = "برای دریافت لیست سفارش‌های سرور روی «تازه‌سازی» بزنید.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                ServerOrdersUiState.Loading -> {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                        Text(
                            text = "در حال دریافت سفارش‌ها از سرور…",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                is ServerOrdersUiState.Error -> {
                    Surface(
                        color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.7f),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = state.message,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                }

                is ServerOrdersUiState.Ready -> {
                    val serverOrders: List<ServerOrderDto> = state.orders
                    if (serverOrders.isEmpty()) {
                        Text(
                            text = "هیچ سفارشی روی سرور ثبت نشده است.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            serverOrders.take(15).forEach { ord ->
                                Surface(
                                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.42f),
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("server_order_item_${ord.id}")
                                ) {
                                    Column(
                                        modifier = Modifier.padding(10.dp),
                                        verticalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text(
                                                text = ord.productTitle,
                                                style = MaterialTheme.typography.labelLarge,
                                                fontWeight = FontWeight.Bold,
                                                modifier = Modifier.weight(1f)
                                            )
                                            Surface(
                                                color = MaterialTheme.colorScheme.primaryContainer,
                                                shape = RoundedCornerShape(99.dp)
                                            ) {
                                                Text(
                                                    text = ord.status,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                                )
                                            }
                                        }
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween
                                        ) {
                                            Text(
                                                text = "${ord.customerLabel} • تعداد: ${ord.quantity}",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                            if (ord.totalPriceToman > 0L) {
                                                Text(
                                                    text = formatToman(ord.totalPriceToman),
                                                    style = MaterialTheme.typography.labelMedium,
                                                    color = MaterialTheme.colorScheme.primary,
                                                    fontWeight = FontWeight.Bold
                                                )
                                            }
                                        }
                                        val metaLine = buildString {
                                            if (ord.orderCode.isNotBlank()) append("کد: ${ord.orderCode}")
                                            if (ord.createdAt.isNotBlank()) {
                                                if (isNotEmpty()) append(" • ")
                                                append(ord.createdAt.take(19).replace("T", " "))
                                            }
                                        }
                                        if (metaLine.isNotBlank()) {
                                            Text(
                                                text = metaLine,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                        if (ord.note.isNotBlank()) {
                                            Text(
                                                text = ord.note,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
