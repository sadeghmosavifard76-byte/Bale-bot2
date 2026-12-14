package com.example.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import com.example.ui.components.CompactWrappingChipGroup
import com.example.ui.components.WrappingChipLabel
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AddPhotoAlternate
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Campaign
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.CloudSync
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Inventory2
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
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
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.R
import com.example.data.local.ChannelPublishLogEntry
import com.example.data.local.ScheduledChannelPost
import com.example.data.model.BotContact
import com.example.data.model.LeatherProduct
import com.example.data.model.LeatherType
import com.example.data.model.PendingChannelProduct
import com.example.data.model.ChannelExtractionLogEntry
import com.example.data.model.ChannelMonitorStatus
import com.example.data.model.ProductCategory
import com.example.data.model.formatToman
import com.example.data.remote.ChannelPostButtonSpec
import com.example.data.remote.ChannelPostTemplateConfig
import com.example.ui.components.leatherStitchBorder

private enum class ProductSort(val label: String) {
    NEWEST("جدیدترین"),
    PRICE_LOW("ارزان‌ترین"),
    PRICE_HIGH("گران‌ترین"),
    STOCK("موجودی بیشتر")
}

@Composable
fun CatalogScreen(
    products: List<LeatherProduct>,
    contacts: List<BotContact>,
    pendingChannelProducts: List<PendingChannelProduct> = emptyList(),
    productSourceChannelsRaw: String = "",
    configuredSourceChannels: List<String> = emptyList(),
    autoImportChannelProductsEnabled: Boolean = true,
    generatedCaption: String?,
    isBusy: Boolean,
    websiteApiUrl: String = "",
    hasWebsiteApiKey: Boolean = false,
    onSaveProduct: (LeatherProduct) -> Unit,
    onDeleteProduct: (String) -> Unit,
    onGenerateCaption: (LeatherProduct) -> Unit,
    onClearCaption: () -> Unit,
    onSendToBale: (LeatherProduct, String) -> Unit,
    onSyncWebsiteApi: (String, String, String) -> Unit = { _, _, _ -> },
    onAttachProductPhoto: (LeatherProduct, Uri) -> Unit = { _, _ -> },
    onSeedSampleProducts: () -> Unit = {},
    onSaveProductSourceChannels: (String, Boolean) -> Unit = { _, _ -> },
    onVerifyBaleChannel: (String, (Boolean, String) -> Unit) -> Unit = { _, _ -> },
    onScanBaleChannelsNow: () -> Unit = {},
    onRefreshChannelAdminStatuses: () -> Unit = {},
    onExtractFromChannelPost: (String, String, Uri?) -> Unit = { _, _, _ -> },
    onApprovePendingProduct: (PendingChannelProduct, LeatherProduct?) -> Unit = { _, _ -> },
    onApproveAllPendingProducts: () -> Unit = {},
    onRejectPendingProduct: (String) -> Unit = {},
    channelStatuses: List<ChannelMonitorStatus> = emptyList(),
    channelLogs: List<ChannelExtractionLogEntry> = emptyList(),
    shopName: String = "",
    channelPostTemplateConfig: ChannelPostTemplateConfig = ChannelPostTemplateConfig(),
    channelPublishLogs: List<ChannelPublishLogEntry> = emptyList(),
    scheduledChannelPosts: List<ScheduledChannelPost> = emptyList(),
    onPublishProductToChannel: (LeatherProduct, String, String, List<ChannelPostButtonSpec>) -> Unit = { _, _, _, _ -> },
    onScheduleProductToChannel: (LeatherProduct, String, String, List<ChannelPostButtonSpec>, Long) -> Unit = { _, _, _, _, _ -> },
    onCancelScheduledChannelPost: (String) -> Unit = {}
) {
    var searchQuery by remember { mutableStateOf("") }
    var selectedCategory by remember { mutableStateOf<ProductCategory?>(null) }
    var selectedLeather by remember { mutableStateOf<LeatherType?>(null) }
    var sortOption by remember { mutableStateOf(ProductSort.NEWEST) }

    var editingProduct by remember { mutableStateOf<LeatherProduct?>(null) }
    var approvingDraftForEdit by remember { mutableStateOf<PendingChannelProduct?>(null) }
    var showProductDialog by remember { mutableStateOf(false) }
    var showWebsiteApiDialog by remember { mutableStateOf(false) }
    var showChannelConfigDialog by remember { mutableStateOf(false) }
    var showManualChannelPostDialog by remember { mutableStateOf(false) }
    var productToSend by remember { mutableStateOf<LeatherProduct?>(null) }
    var productToPublishChannel by remember { mutableStateOf<LeatherProduct?>(null) }
    var photoTargetProduct by remember { mutableStateOf<LeatherProduct?>(null) }

    // Zero-permission Android Photo Picker for per-product gallery photo attachment
    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        val target = photoTargetProduct
        photoTargetProduct = null
        if (uri != null && target != null) {
            onAttachProductPhoto(target, uri)
        }
    }

    val clipboard = LocalClipboardManager.current

    val filteredProducts = remember(products, searchQuery, selectedCategory, selectedLeather, sortOption) {
        val q = searchQuery.trim().lowercase()
        val base = products.filter { p ->
            val matchesQuery = q.isEmpty() ||
                p.title.lowercase().contains(q) ||
                p.description.lowercase().contains(q) ||
                p.colors.lowercase().contains(q) ||
                p.categoryEnum().faLabel.lowercase().contains(q) ||
                p.leatherTypeEnum().faLabel.lowercase().contains(q)
            val matchesCat = selectedCategory == null || p.categoryEnum() == selectedCategory
            val matchesLeather = selectedLeather == null || p.leatherTypeEnum() == selectedLeather
            matchesQuery && matchesCat && matchesLeather
        }
        when (sortOption) {
            ProductSort.NEWEST -> base.sortedByDescending { it.createdAt?.seconds ?: 0L }
            ProductSort.PRICE_LOW -> base.sortedBy { it.priceToman }
            ProductSort.PRICE_HIGH -> base.sortedByDescending { it.priceToman }
            ProductSort.STOCK -> base.sortedByDescending { it.stockCount }
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 92.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Bale Channel Auto-Import + AI Extraction Card
            item {
                BaleChannelImportCard(
                    configuredChannels = configuredSourceChannels,
                    autoImportEnabled = autoImportChannelProductsEnabled,
                    pendingCount = pendingChannelProducts.size,
                    isBusy = isBusy,
                    onConfigureChannels = { showChannelConfigDialog = true },
                    onScanNow = onScanBaleChannelsNow,
                    onOpenManualAiImport = { showManualChannelPostDialog = true },
                    onRefreshAdminStatus = onRefreshChannelAdminStatuses,
                    channelStatuses = channelStatuses,
                    channelLogs = channelLogs
                )
            }

            // Controlled Channel Publish Logs & Scheduled Queue Panel
            item {
                ChannelPublishLogsCard(
                    autoPublishEnabled = channelPostTemplateConfig.autoPublishNewProductsEnabled,
                    defaultTargetChannel = channelPostTemplateConfig.defaultTargetChannel,
                    publishLogs = channelPublishLogs,
                    scheduledPosts = scheduledChannelPosts,
                    onCancelScheduledPost = onCancelScheduledChannelPost
                )
            }

            // Pending Channel Products Approval Queue
            if (pendingChannelProducts.isNotEmpty()) {
                item {
                    PendingChannelQueueHeader(
                        pendingCount = pendingChannelProducts.size,
                        isBusy = isBusy,
                        onApproveAll = onApproveAllPendingProducts
                    )
                }
                items(pendingChannelProducts, key = { "pending_${it.id}" }) { draft ->
                    PendingChannelProductCard(
                        draft = draft,
                        isBusy = isBusy,
                        onApprove = { onApprovePendingProduct(draft, null) },
                        onEditBeforeApprove = {
                            approvingDraftForEdit = draft
                            editingProduct = draft.toLeatherProduct()
                            showProductDialog = true
                        },
                        onReject = { onRejectPendingProduct(draft.id) }
                    )
                }
            }

            // 1-Tap 20 Sample Leather Models Banner
            if (products.size < 20) {
                item {
                    OutlinedButton(
                        onClick = onSeedSampleProducts,
                        enabled = !isBusy,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("catalog_seed_20_samples_btn"),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("افزودن ۲۰ مدل نمونه محصول به کاتالوگ (تک‌ضرب)")
                    }
                }
            }

            // Website / WooCommerce API Product Sync Card (Bazoyar Page 5)
            item {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .leatherStitchBorder(cornerRadius = 18.dp),
                    shape = MaterialTheme.shapes.medium,
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(42.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(MaterialTheme.colorScheme.primaryContainer),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Default.CloudSync,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(22.dp)
                                )
                            }
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = "دریافت محصولات از API سایت",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = if (websiteApiUrl.isNotBlank()) {
                                        "متصل به: ${websiteApiUrl.take(42)}"
                                    } else {
                                        "همگام‌سازی خودکار محصولات WooCommerce یا API اختصاصی (فقط HTTPS)"
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        FilledTonalButton(
                            onClick = { showWebsiteApiDialog = true },
                            enabled = !isBusy,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("open_website_api_sync_btn"),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Icon(Icons.Default.CloudSync, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("اتصال به API سایت و همگام‌سازی")
                        }
                    }
                }
            }

            // Search Input
            item {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("catalog_search_input"),
                    placeholder = { Text("جستجو در کیف، کفش، رنگ یا نوع چرم…") },
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                    trailingIcon = {
                        if (searchQuery.isNotEmpty()) {
                            IconButton(onClick = { searchQuery = "" }) {
                                Icon(Icons.Default.Clear, contentDescription = "پاک کردن جستجو")
                            }
                        }
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(16.dp)
                )
            }

            // Category Filter Chips (wrapping, zero horizontal scroll)
            item {
                CompactWrappingChipGroup(
                    horizontalSpacing = 6.dp,
                    verticalSpacing = 4.dp,
                    modifier = Modifier.testTag("catalog_category_wrap_group")
                ) {
                    FilterChip(
                        selected = selectedCategory == null,
                        onClick = { selectedCategory = null },
                        label = { WrappingChipLabel("همه (${products.size})") }
                    )
                    ProductCategory.entries.forEach { cat ->
                        FilterChip(
                            selected = selectedCategory == cat,
                            onClick = {
                                selectedCategory = if (selectedCategory == cat) null else cat
                            },
                            label = { WrappingChipLabel(cat.faLabel) }
                        )
                    }
                }
            }

            // Sort Chips (wrapping, zero horizontal scroll)
            item {
                CompactWrappingChipGroup(
                    horizontalSpacing = 6.dp,
                    verticalSpacing = 4.dp,
                    modifier = Modifier.testTag("catalog_sort_wrap_group")
                ) {
                    ProductSort.entries.forEach { option ->
                        FilterChip(
                            selected = sortOption == option,
                            onClick = { sortOption = option },
                            label = { WrappingChipLabel(option.label) },
                            modifier = Modifier.testTag("catalog_sort_${option.name.lowercase()}")
                        )
                    }
                }
            }

            // Leather Type Filter (wrapping, zero horizontal scroll)
            item {
                CompactWrappingChipGroup(horizontalSpacing = 6.dp, verticalSpacing = 4.dp) {
                    LeatherType.entries.forEach { lt ->
                        FilterChip(
                            selected = selectedLeather == lt,
                            onClick = { selectedLeather = if (selectedLeather == lt) null else lt },
                            label = { WrappingChipLabel(lt.faLabel) }
                        )
                    }
                }
            }

            if (filteredProducts.isEmpty()) {
                item {
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .leatherStitchBorder(cornerRadius = 18.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        shape = MaterialTheme.shapes.medium
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(28.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Inventory2,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(40.dp)
                            )
                            Text(
                                text = "محصولی با این فیلتر یافت نشد",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "برای ثبت کیف، کفش یا اکسسوری جدید دکمه «+ محصول جدید» را بزنید یا از API سایت همگام‌سازی کنید.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            } else {
                items(filteredProducts, key = { it.id }) { product ->
                    ProductCard(
                        product = product,
                        isBusy = isBusy,
                        onEdit = {
                            editingProduct = product
                            showProductDialog = true
                        },
                        onDelete = { onDeleteProduct(product.id) },
                        onGenerateCaption = { onGenerateCaption(product) },
                        onSendToBale = { productToSend = product },
                        onPublishToChannel = { productToPublishChannel = product },
                        onPickPhoto = {
                            photoTargetProduct = product
                            photoPickerLauncher.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                            )
                        }
                    )
                }
            }
        }

        ExtendedFloatingActionButton(
            onClick = {
                editingProduct = null
                showProductDialog = true
            },
            icon = { Icon(Icons.Default.Add, contentDescription = null) },
            text = { Text("محصول جدید", fontWeight = FontWeight.SemiBold) },
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(16.dp)
                .testTag("add_product_fab"),
            containerColor = MaterialTheme.colorScheme.primary,
            contentColor = MaterialTheme.colorScheme.onPrimary
        )
    }

    if (showWebsiteApiDialog) {
        WebsiteApiSyncDialog(
            initialUrl = websiteApiUrl,
            hasSavedKey = hasWebsiteApiKey,
            onDismiss = { showWebsiteApiDialog = false },
            onSync = { url, key, secret ->
                onSyncWebsiteApi(url, key, secret)
                showWebsiteApiDialog = false
            }
        )
    }

    if (showChannelConfigDialog) {
        ChannelSourceConfigDialog(
            initialChannelsRaw = productSourceChannelsRaw,
            initialAutoImportEnabled = autoImportChannelProductsEnabled,
            isBusy = isBusy,
            onDismiss = { showChannelConfigDialog = false },
            onSave = onSaveProductSourceChannels,
            onVerifyChannel = onVerifyBaleChannel
        )
    }

    if (showManualChannelPostDialog) {
        ManualChannelPostDialog(
            defaultChannelName = configuredSourceChannels.firstOrNull().orEmpty(),
            isBusy = isBusy,
            onDismiss = { showManualChannelPostDialog = false },
            onExtract = onExtractFromChannelPost
        )
    }

    if (showProductDialog) {
        ProductEditorDialog(
            initial = editingProduct,
            isApprovingChannelDraft = approvingDraftForEdit != null,
            onDismiss = {
                showProductDialog = false
                approvingDraftForEdit = null
            },
            onSave = { saved ->
                val pending = approvingDraftForEdit
                if (pending != null) {
                    onApprovePendingProduct(pending, saved)
                    approvingDraftForEdit = null
                } else {
                    onSaveProduct(saved)
                }
                showProductDialog = false
            }
        )
    }

    productToSend?.let { prod ->
        SendProductToBaleDialog(
            product = prod,
            contacts = contacts,
            onDismiss = { productToSend = null },
            onConfirm = { chatId ->
                onSendToBale(prod, chatId)
                productToSend = null
            }
        )
    }

    productToPublishChannel?.let { prod ->
        ChannelPublishPreviewDialog(
            product = prod,
            shopName = shopName,
            templateConfig = channelPostTemplateConfig,
            configuredChannels = configuredSourceChannels,
            discoveredChannels = channelStatuses,
            isBusy = isBusy,
            onDismiss = { productToPublishChannel = null },
            onPublishNow = { channelTarget, caption, buttons ->
                onPublishProductToChannel(prod, channelTarget, caption, buttons)
            },
            onSchedulePublish = { channelTarget, caption, buttons, scheduledMs ->
                onScheduleProductToChannel(prod, channelTarget, caption, buttons, scheduledMs)
            }
        )
    }

    if (generatedCaption != null) {
        AlertDialog(
            onDismissRequest = onClearCaption,
            title = { Text("کپشن فروش تولیدشده با هوش مصنوعی") },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    Text(generatedCaption, style = MaterialTheme.typography.bodyMedium)
                }
            },
            confirmButton = {
                Button(onClick = {
                    clipboard.setText(AnnotatedString(generatedCaption))
                    onClearCaption()
                }) {
                    Text("کپی متن")
                }
            },
            dismissButton = {
                TextButton(onClick = onClearCaption) { Text("بستن") }
            }
        )
    }
}

@Composable
private fun ProductCard(
    product: LeatherProduct,
    isBusy: Boolean,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    onGenerateCaption: () -> Unit,
    onSendToBale: () -> Unit,
    onPublishToChannel: () -> Unit,
    onPickPhoto: () -> Unit
) {
    val isShoe = product.categoryEnum() == ProductCategory.SHOES_FORMAL ||
        product.categoryEnum() == ProductCategory.SHOES_CASUAL
    val fallbackRes = if (isShoe) {
        R.drawable.img_leather_shoes_1796491865505
    } else {
        R.drawable.img_leather_bag_1796491866317
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .leatherStitchBorder(cornerRadius = 18.dp)
            .testTag("product_card_${product.id}"),
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                if (!product.imageUrl.isNullOrBlank()) {
                    AsyncImage(
                        model = product.imageUrl,
                        contentDescription = stringResource(id = R.string.cd_product_image),
                        modifier = Modifier
                            .size(92.dp)
                            .clip(RoundedCornerShape(14.dp)),
                        contentScale = ContentScale.Crop
                    )
                } else {
                    Image(
                        painter = painterResource(id = fallbackRes),
                        contentDescription = stringResource(id = R.string.cd_product_image),
                        modifier = Modifier
                            .size(92.dp)
                            .clip(RoundedCornerShape(14.dp)),
                        contentScale = ContentScale.Crop
                    )
                }
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Surface(
                            color = MaterialTheme.colorScheme.tertiaryContainer,
                            shape = RoundedCornerShape(99.dp)
                        ) {
                            Text(
                                text = "${product.categoryEnum().faLabel} • ${product.leatherTypeEnum().faLabel}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onTertiaryContainer,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp)
                            )
                        }
                        Row {
                            IconButton(onClick = onEdit, modifier = Modifier.size(36.dp)) {
                                Icon(Icons.Default.Edit, contentDescription = "ویرایش", modifier = Modifier.size(18.dp))
                            }
                            IconButton(onClick = onDelete, modifier = Modifier.size(36.dp)) {
                                Icon(
                                    Icons.Default.Delete,
                                    contentDescription = "حذف",
                                    tint = MaterialTheme.colorScheme.error,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                    Text(
                        text = product.title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = formatToman(product.priceToman),
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "موجودی: ${product.stockCount} | سایز: ${product.sizes.ifBlank { "-" }} | رنگ: ${product.colors.ifBlank { "-" }}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            if (product.description.isNotBlank()) {
                Text(
                    text = product.description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            // Direct Photo Picker button (Bazoyar Page 5 — zero storage permissions)
            OutlinedButton(
                onClick = onPickPhoto,
                enabled = !isBusy,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("pick_product_photo_${product.id}"),
                shape = RoundedCornerShape(12.dp)
            ) {
                Icon(Icons.Default.AddPhotoAlternate, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("افزودن عکس محصول از گالری")
            }

            // Controlled channel publishing button (ALWAYS opens preview dialog first)
            Button(
                onClick = onPublishToChannel,
                enabled = !isBusy,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("publish_to_channel_${product.id}"),
                shape = RoundedCornerShape(12.dp)
            ) {
                Icon(Icons.Default.Campaign, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("پیش‌نمایش و انتشار در کانال بله")
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilledTonalButton(
                    onClick = onSendToBale,
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Icon(Icons.AutoMirrored.Filled.Send, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("ارسال به مشتری")
                }
                FilledTonalButton(
                    onClick = onGenerateCaption,
                    enabled = !isBusy,
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Icon(Icons.Default.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("کپشن AI")
                }
            }
        }
    }
}

@Composable
private fun WebsiteApiSyncDialog(
    initialUrl: String,
    hasSavedKey: Boolean,
    onDismiss: () -> Unit,
    onSync: (String, String, String) -> Unit
) {
    var apiUrl by remember { mutableStateOf(initialUrl) }
    var consumerKey by remember { mutableStateOf("") }
    var consumerSecret by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("اتصال به API سایت فروشگاه") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "آدرس HTTPS اندپوینت WooCommerce (مثلاً https://yourshop.ir/wp-json/wc/v3/products) یا API اختصاصی JSON را وارد کنید. کلیدها به‌صورت رمزنگاری‌شده ذخیره می‌شوند.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = apiUrl,
                    onValueChange = { apiUrl = it },
                    label = { Text("آدرس HTTPS محصولات *") },
                    placeholder = { Text("https://yourshop.ir/wp-json/wc/v3/products") },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("website_api_url_input"),
                    singleLine = true
                )
                OutlinedTextField(
                    value = consumerKey,
                    onValueChange = { consumerKey = it },
                    label = { Text(if (hasSavedKey) "Consumer Key (ذخیره‌شده — برای تغییر وارد کنید)" else "Consumer Key (اختیاری)") },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("website_api_key_input"),
                    singleLine = true
                )
                OutlinedTextField(
                    value = consumerSecret,
                    onValueChange = { consumerSecret = it },
                    label = { Text(if (hasSavedKey) "Consumer Secret (ذخیره‌شده)" else "Consumer Secret (اختیاری)") },
                    visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("website_api_secret_input"),
                    singleLine = true
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onSync(apiUrl, consumerKey, consumerSecret) },
                enabled = apiUrl.trim().startsWith("https://", ignoreCase = true),
                modifier = Modifier.testTag("confirm_website_api_sync_btn")
            ) {
                Text("همگام‌سازی محصولات")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("انصراف") }
        }
    )
}

@Composable
private fun ProductEditorDialog(
    initial: LeatherProduct?,
    isApprovingChannelDraft: Boolean = false,
    onDismiss: () -> Unit,
    onSave: (LeatherProduct) -> Unit
) {
    var title by remember { mutableStateOf(initial?.title.orEmpty()) }
    var category by remember { mutableStateOf(initial?.categoryEnum() ?: ProductCategory.BAGS_MEN) }
    var leatherType by remember { mutableStateOf(initial?.leatherTypeEnum() ?: LeatherType.COWHIDE) }
    var priceText by remember { mutableStateOf(initial?.priceToman?.takeIf { it > 0 }?.toString().orEmpty()) }
    var stockText by remember { mutableStateOf(initial?.stockCount?.toString() ?: "5") }
    var sizes by remember { mutableStateOf(initial?.sizes.orEmpty()) }
    var colors by remember { mutableStateOf(initial?.colors.orEmpty()) }
    var description by remember { mutableStateOf(initial?.description.orEmpty()) }
    var imageUrl by remember { mutableStateOf(initial?.imageUrl.orEmpty()) }
    var paymentUrl by remember { mutableStateOf(initial?.paymentUrl.orEmpty()) }
    var featured by remember { mutableStateOf(initial?.featured ?: false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                when {
                    isApprovingChannelDraft -> "بررسی و تایید محصول کانال"
                    initial == null -> "افزودن محصول چرم طبیعی"
                    else -> "ویرایش محصول"
                }
            )
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("نام محصول *") },
                    modifier = Modifier.fillMaxWidth().testTag("product_title_input"),
                    singleLine = true
                )
                Text("دسته‌بندی", style = MaterialTheme.typography.labelMedium)
                CompactWrappingChipGroup(horizontalSpacing = 6.dp, verticalSpacing = 4.dp) {
                    ProductCategory.entries.forEach { cat ->
                        FilterChip(
                            selected = category == cat,
                            onClick = { category = cat },
                            label = { WrappingChipLabel(cat.faLabel) }
                        )
                    }
                }
                Text("نوع چرم طبیعی", style = MaterialTheme.typography.labelMedium)
                CompactWrappingChipGroup(horizontalSpacing = 6.dp, verticalSpacing = 4.dp) {
                    LeatherType.entries.forEach { lt ->
                        FilterChip(
                            selected = leatherType == lt,
                            onClick = { leatherType = lt },
                            label = { WrappingChipLabel(lt.faLabel) }
                        )
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = priceText,
                        onValueChange = { priceText = it.filter(Char::isDigit) },
                        label = { Text("قیمت (تومان)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1.4f),
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = stockText,
                        onValueChange = { stockText = it.filter(Char::isDigit) },
                        label = { Text("موجودی") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(0.8f),
                        singleLine = true
                    )
                }
                OutlinedTextField(
                    value = sizes,
                    onValueChange = { sizes = it },
                    label = { Text("سایز / ابعاد (مثلاً ۴۰ تا ۴۵)") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true
                )
                OutlinedTextField(
                    value = colors,
                    onValueChange = { colors = it },
                    label = { Text("رنگ‌بندی (مثلاً عسلی، مشکی)") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true
                )
                OutlinedTextField(
                    value = description,
                    onValueChange = { description = it },
                    label = { Text("توضیحات فنی چرم و دوخت") },
                    modifier = Modifier.fillMaxWidth(),
                    minLines = 2
                )
                OutlinedTextField(
                    value = paymentUrl,
                    onValueChange = { paymentUrl = it },
                    label = { Text("لینک پرداخت مستقیم HTTPS (اختیاری)") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true
                )
                OutlinedTextField(
                    value = imageUrl,
                    onValueChange = { imageUrl = it },
                    label = { Text("آدرس HTTPS تصویر محصول (اختیاری)") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("محصول ویژه فروشگاه")
                    Switch(checked = featured, onCheckedChange = { featured = it })
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (title.isNotBlank()) {
                        onSave(
                            LeatherProduct(
                                id = initial?.id.orEmpty(),
                                title = title.trim(),
                                category = category.name,
                                leatherType = leatherType.name,
                                priceToman = priceText.toLongOrNull() ?: 0L,
                                stockCount = stockText.toLongOrNull() ?: 0L,
                                sizes = sizes.trim(),
                                colors = colors.trim(),
                                description = description.trim(),
                                imageUrl = imageUrl.trim().ifBlank { null },
                                paymentUrl = paymentUrl.trim().ifBlank { null },
                                featured = featured
                            )
                        )
                    }
                },
                enabled = title.isNotBlank(),
                modifier = Modifier.testTag("save_product_button")
            ) {
                Text(if (isApprovingChannelDraft) "تایید و افزودن" else "ذخیره محصول")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("انصراف") }
        }
    )
}

@Composable
private fun SendProductToBaleDialog(
    product: LeatherProduct,
    contacts: List<BotContact>,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    var chatId by remember { mutableStateOf(contacts.firstOrNull()?.chatId.orEmpty()) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("ارسال محصول در بله") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text("کارت محصول «${product.title}» همراه با دکمه پرداخت به شناسه چت یا کانال زیر ارسال می‌شود:")
                OutlinedTextField(
                    value = chatId,
                    onValueChange = { chatId = it },
                    label = { Text("شناسه چت (chat_id) یا @کانال") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true
                )
                if (contacts.isNotEmpty()) {
                    CompactWrappingChipGroup(horizontalSpacing = 6.dp, verticalSpacing = 4.dp) {
                        contacts.forEach { c ->
                            FilterChip(
                                selected = chatId == c.chatId,
                                onClick = { chatId = c.chatId },
                                label = { WrappingChipLabel(c.displayName) }
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = { onConfirm(chatId) }, enabled = chatId.isNotBlank()) {
                Text("ارسال در بله")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("انصراف") }
        }
    )
}
