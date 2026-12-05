package com.example.ui.screens

import androidx.compose.foundation.Image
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Inventory2
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Sort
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
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.R
import com.example.data.model.BotContact
import com.example.data.model.LeatherProduct
import com.example.data.model.LeatherType
import com.example.data.model.ProductCategory
import com.example.data.model.formatToman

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
    generatedCaption: String?,
    isBusy: Boolean,
    onSaveProduct: (LeatherProduct) -> Unit,
    onDeleteProduct: (String) -> Unit,
    onGenerateCaption: (LeatherProduct) -> Unit,
    onClearCaption: () -> Unit,
    onSendToBale: (LeatherProduct, String) -> Unit
) {
    var searchQuery by remember { mutableStateOf("") }
    var selectedCategory by remember { mutableStateOf<ProductCategory?>(null) }
    var selectedLeather by remember { mutableStateOf<LeatherType?>(null) }
    var sortOption by remember { mutableStateOf(ProductSort.NEWEST) }

    var editingProduct by remember { mutableStateOf<LeatherProduct?>(null) }
    var showProductDialog by remember { mutableStateOf(false) }
    var productToSend by remember { mutableStateOf<LeatherProduct?>(null) }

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
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 88.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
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

            // Category Filter Chips
            item {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    item {
                        FilterChip(
                            selected = selectedCategory == null,
                            onClick = { selectedCategory = null },
                            label = { Text("همه دسته‌ها (${products.size})") }
                        )
                    }
                    items(ProductCategory.entries) { cat ->
                        FilterChip(
                            selected = selectedCategory == cat,
                            onClick = {
                                selectedCategory = if (selectedCategory == cat) null else cat
                            },
                            label = { Text(cat.faLabel) }
                        )
                    }
                }
            }

            // Leather Type & Sort Row
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    LazyRow(
                        modifier = Modifier.weight(1f),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        items(LeatherType.entries) { lt ->
                            FilterChip(
                                selected = selectedLeather == lt,
                                onClick = { selectedLeather = if (selectedLeather == lt) null else lt },
                                label = { Text(lt.faLabel, style = MaterialTheme.typography.labelSmall) }
                            )
                        }
                    }
                    Spacer(Modifier.width(8.dp))
                    TextButton(
                        onClick = {
                            val entries = ProductSort.entries
                            sortOption = entries[(entries.indexOf(sortOption) + 1) % entries.size]
                        },
                        modifier = Modifier.testTag("catalog_sort_button")
                    ) {
                        Icon(Icons.Default.Sort, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(sortOption.label, style = MaterialTheme.typography.labelMedium)
                    }
                }
            }

            if (filteredProducts.isEmpty()) {
                item {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        shape = RoundedCornerShape(20.dp)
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
                                text = "برای ثبت کیف، کفش یا اکسسوری چرم طبیعی دکمه «+» را بزنید.",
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
                        onSendToBale = { productToSend = product }
                    )
                }
            }
        }

        FloatingActionButton(
            onClick = {
                editingProduct = null
                showProductDialog = true
            },
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(16.dp)
                .testTag("add_product_fab"),
            containerColor = MaterialTheme.colorScheme.primary,
            contentColor = MaterialTheme.colorScheme.onPrimary
        ) {
            Icon(Icons.Default.Add, contentDescription = "افزودن محصول جدید")
        }
    }

    if (showProductDialog) {
        ProductEditorDialog(
            initial = editingProduct,
            onDismiss = { showProductDialog = false },
            onSave = {
                onSaveProduct(it)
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
    onSendToBale: () -> Unit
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
            .testTag("product_card_${product.id}"),
        shape = RoundedCornerShape(20.dp),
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
                            color = MaterialTheme.colorScheme.primaryContainer,
                            shape = RoundedCornerShape(99.dp)
                        ) {
                            Text(
                                text = "${product.categoryEnum().faLabel} • ${product.leatherTypeEnum().faLabel}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                            )
                        }
                        Row {
                            IconButton(onClick = onEdit, modifier = Modifier.size(34.dp)) {
                                Icon(Icons.Default.Edit, contentDescription = "ویرایش", modifier = Modifier.size(18.dp))
                            }
                            IconButton(onClick = onDelete, modifier = Modifier.size(34.dp)) {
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
                        color = MaterialTheme.colorScheme.tertiary,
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
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = onSendToBale,
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Icon(Icons.AutoMirrored.Filled.Send, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("ارسال در بله")
                }
                OutlinedButton(
                    onClick = onGenerateCaption,
                    enabled = !isBusy,
                    modifier = Modifier.weight(1f),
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
private fun ProductEditorDialog(
    initial: LeatherProduct?,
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
        title = { Text(if (initial == null) "افزودن محصول چرم طبیعی" else "ویرایش محصول") },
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
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(ProductCategory.entries) { cat ->
                        FilterChip(
                            selected = category == cat,
                            onClick = { category = cat },
                            label = { Text(cat.faLabel) }
                        )
                    }
                }
                Text("نوع چرم طبیعی", style = MaterialTheme.typography.labelMedium)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(LeatherType.entries) { lt ->
                        FilterChip(
                            selected = leatherType == lt,
                            onClick = { leatherType = lt },
                            label = { Text(lt.faLabel) }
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
                    label = { Text("لینک پرداخت مستقیم (اختیاری)") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true
                )
                OutlinedTextField(
                    value = imageUrl,
                    onValueChange = { imageUrl = it },
                    label = { Text("آدرس URL تصویر محصول (اختیاری)") },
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
                Text("ذخیره محصول")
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
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("کارت محصول «${product.title}» همراه با دکمه پرداخت به شناسه چت یا کانال زیر ارسال می‌شود:")
                OutlinedTextField(
                    value = chatId,
                    onValueChange = { chatId = it },
                    label = { Text("شناسه چت (chat_id) یا @کانال") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true
                )
                if (contacts.isNotEmpty()) {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(contacts) { c ->
                            FilterChip(
                                selected = chatId == c.chatId,
                                onClick = { chatId = c.chatId },
                                label = { Text(c.displayName) }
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
