package com.example.ui.screens

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.SmartButton
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import com.example.R
import com.example.data.model.ChannelMonitorStatus
import com.example.data.model.LeatherProduct
import com.example.data.model.ProductCategory
import com.example.data.model.formatToman
import com.example.data.remote.ChannelPostButtonSpec
import com.example.data.remote.ChannelPostTemplateConfig
import com.example.ui.theme.atelierColors

private enum class PreviewSubPanel {
    NONE,
    EDIT_TEXT,
    EDIT_BUTTONS,
    SCHEDULE
}

/**
 * Controlled pre-publish preview dialog for sending a product post to a Bale channel.
 * Shows full post preview (photo, text, price, inline glass buttons) and 5 explicit actions:
 * «ارسال», «ویرایش متن», «ویرایش دکمه‌ها», «زمان‌بندی», «لغو».
 */
@Composable
fun ChannelPublishPreviewDialog(
    product: LeatherProduct,
    shopName: String,
    templateConfig: ChannelPostTemplateConfig,
    configuredChannels: List<String>,
    discoveredChannels: List<ChannelMonitorStatus>,
    isBusy: Boolean,
    onDismiss: () -> Unit,
    onPublishNow: (channelTarget: String, captionText: String, buttons: List<ChannelPostButtonSpec>) -> Unit,
    onSchedulePublish: (channelTarget: String, captionText: String, buttons: List<ChannelPostButtonSpec>, scheduledForEpochMs: Long) -> Unit
) {
    val atelier = MaterialTheme.atelierColors
    val suggestedChannels = remember(templateConfig, configuredChannels, discoveredChannels) {
        val list = LinkedHashSet<String>()
        if (templateConfig.defaultTargetChannel.isNotBlank()) {
            list.add(templateConfig.defaultTargetChannel.trim())
        }
        configuredChannels.forEach { if (it.isNotBlank()) list.add(it.trim()) }
        discoveredChannels
            .sortedByDescending { it.isBotAdmin == true }
            .forEach { st ->
                val target = st.channelUsername.takeIf { it.isNotBlank() }?.let { "@$it" }
                    ?: st.resolvedChatId.takeIf { it.isNotBlank() }
                    ?: st.channelKey
                if (target.isNotBlank()) list.add(target.trim())
            }
        list.toList()
    }

    var channelTarget by remember(product.id, suggestedChannels) {
        mutableStateOf(suggestedChannels.firstOrNull().orEmpty())
    }
    var captionText by remember(product.id, shopName) {
        mutableStateOf(ChannelPostTemplateConfig.buildDefaultPostText(product, shopName))
    }
    var buttons by remember(product.id, templateConfig) {
        mutableStateOf(templateConfig.orderedButtons())
    }
    var activePanel by remember { mutableStateOf(PreviewSubPanel.NONE) }
    var scheduleMinutes by remember { mutableIntStateOf(60) }
    var customMinutesText by remember { mutableStateOf("60") }

    val activeButtons = remember(buttons) {
        buttons.sortedBy { it.orderIndex }.filter { it.enabled && it.effectiveLabel().isNotBlank() }
    }

    val isShoe = product.categoryEnum() == ProductCategory.SHOES_FORMAL ||
        product.categoryEnum() == ProductCategory.SHOES_CASUAL
    val fallbackRes = if (isShoe) {
        R.drawable.img_leather_shoes_1796491865505
    } else {
        R.drawable.img_leather_bag_1796491866317
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.95f)
                .testTag("channel_publish_preview_dialog"),
            shape = RoundedCornerShape(22.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 6.dp
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // Header
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "پیش‌نمایش انتشار در کانال بله",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "قبل از ارسال، عکس، متن، قیمت و دکمه‌های شیشه‌ای را بررسی کنید (محافظت‌شده با OutboundGuard)",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier.testTag("channel_preview_close_icon")
                    ) {
                        Icon(Icons.Default.Close, contentDescription = "بستن")
                    }
                }

                // Scrollable Body
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 470.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    // Target channel input + quick chips
                    OutlinedTextField(
                        value = channelTarget,
                        onValueChange = { channelTarget = it },
                        label = { Text("کانال مقصد بله (@آیدی، لینک ble.ir یا شناسه عددی) *") },
                        placeholder = { Text("@charm_gallery") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("channel_preview_target_input")
                    )

                    if (suggestedChannels.isNotEmpty()) {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            items(suggestedChannels) { ch ->
                                FilterChip(
                                    selected = channelTarget.trim().equals(ch, ignoreCase = true),
                                    onClick = { channelTarget = ch },
                                    label = { Text(ch, style = MaterialTheme.typography.labelSmall) }
                                )
                            }
                        }
                    }

                    // Live Bale Channel Post Preview Card
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("channel_preview_post_card"),
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
                        )
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "پیش‌نمایش پست در کانال",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                Surface(
                                    color = atelier.success.copy(alpha = 0.16f),
                                    shape = RoundedCornerShape(99.dp)
                                ) {
                                    Text(
                                        text = if (product.priceToman > 0L) formatToman(product.priceToman) else "قیمت نامشخص",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = atelier.success,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                    )
                                }
                            }

                            // Photo preview
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(175.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(MaterialTheme.colorScheme.surface)
                            ) {
                                if (!product.imageUrl.isNullOrBlank()) {
                                    AsyncImage(
                                        model = product.imageUrl,
                                        contentDescription = stringResource(id = R.string.cd_product_image),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(175.dp),
                                        contentScale = ContentScale.Crop
                                    )
                                } else {
                                    Image(
                                        painter = painterResource(id = fallbackRes),
                                        contentDescription = stringResource(id = R.string.cd_product_image),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(175.dp),
                                        contentScale = ContentScale.Crop
                                    )
                                }
                            }

                            // Post text preview
                            Text(
                                text = captionText.ifBlank { "(متن پست خالی است)" },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )

                            // Inline glass buttons preview
                            if (activeButtons.isNotEmpty()) {
                                Column(
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("channel_preview_inline_buttons")
                                ) {
                                    activeButtons.forEach { btn ->
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clip(RoundedCornerShape(10.dp))
                                                .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f))
                                                .border(
                                                    width = 1.dp,
                                                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.35f),
                                                    shape = RoundedCornerShape(10.dp)
                                                )
                                                .padding(vertical = 9.dp, horizontal = 12.dp),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Text(
                                                text = btn.effectiveLabel(),
                                                style = MaterialTheme.typography.labelMedium,
                                                fontWeight = FontWeight.SemiBold,
                                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                                textAlign = TextAlign.Center
                                            )
                                        }
                                    }
                                }
                            } else {
                                Text(
                                    text = "بدون دکمه شیشه‌ای (همه‌ی دکمه‌ها خاموش هستند)",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }

                    // Expandable Editor: Edit Text
                    if (activePanel == PreviewSubPanel.EDIT_TEXT) {
                        Surface(
                            color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.3f),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("channel_preview_text_editor_panel")
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "ویرایش متن پست (${captionText.length} کاراکتر)",
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.Bold
                                    )
                                    TextButton(
                                        onClick = {
                                            captionText = ChannelPostTemplateConfig.buildDefaultPostText(product, shopName)
                                        }
                                    ) {
                                        Icon(Icons.Default.RestartAlt, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text("متن پیش‌فرض")
                                    }
                                }
                                OutlinedTextField(
                                    value = captionText,
                                    onValueChange = { captionText = it },
                                    label = { Text("متن و کپشن پست کانال") },
                                    minLines = 4,
                                    maxLines = 10,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("channel_preview_caption_input")
                                )
                            }
                        }
                    }

                    // Expandable Editor: Edit Buttons (text, enabled count, order)
                    if (activePanel == PreviewSubPanel.EDIT_BUTTONS) {
                        Surface(
                            color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.3f),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("channel_preview_buttons_editor_panel")
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "ویرایش دکمه‌های شیشه‌ای این پست (${activeButtons.size} فعال)",
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.Bold
                                    )
                                    TextButton(
                                        onClick = { buttons = ChannelPostTemplateConfig.defaultButtons() }
                                    ) {
                                        Icon(Icons.Default.RestartAlt, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text("پیش‌فرض")
                                    }
                                }
                                val ordered = buttons.sortedBy { it.orderIndex }
                                ordered.forEachIndexed { idx, spec ->
                                    ChannelPostButtonEditorRow(
                                        spec = spec,
                                        canMoveUp = idx > 0,
                                        canMoveDown = idx < ordered.lastIndex,
                                        onLabelChange = { newLabel ->
                                            buttons = ordered.mapIndexed { i, item ->
                                                if (i == idx) item.copy(label = newLabel, orderIndex = i)
                                                else item.copy(orderIndex = i)
                                            }
                                        },
                                        onEnabledChange = { enabled ->
                                            buttons = ordered.mapIndexed { i, item ->
                                                if (i == idx) item.copy(enabled = enabled, orderIndex = i)
                                                else item.copy(orderIndex = i)
                                            }
                                        },
                                        onMoveUp = {
                                            if (idx > 0) {
                                                val mutable = ordered.toMutableList()
                                                val prev = mutable[idx - 1]
                                                mutable[idx - 1] = mutable[idx]
                                                mutable[idx] = prev
                                                buttons = mutable.mapIndexed { i, item -> item.copy(orderIndex = i) }
                                            }
                                        },
                                        onMoveDown = {
                                            if (idx < ordered.lastIndex) {
                                                val mutable = ordered.toMutableList()
                                                val next = mutable[idx + 1]
                                                mutable[idx + 1] = mutable[idx]
                                                mutable[idx] = next
                                                buttons = mutable.mapIndexed { i, item -> item.copy(orderIndex = i) }
                                            }
                                        }
                                    )
                                }
                            }
                        }
                    }

                    // Expandable Editor: Schedule Publish
                    if (activePanel == PreviewSubPanel.SCHEDULE) {
                        Surface(
                            color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.35f),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("channel_preview_schedule_panel")
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = "زمان‌بندی ارسال پست به کانال",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Bold
                                )
                                val presets = listOf(
                                    15 to "۱۵ دقیقه بعد",
                                    60 to "۱ ساعت بعد",
                                    180 to "۳ ساعت بعد",
                                    1440 to "فردا همین ساعت"
                                )
                                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    items(presets) { (mins, label) ->
                                        FilterChip(
                                            selected = scheduleMinutes == mins,
                                            onClick = {
                                                scheduleMinutes = mins
                                                customMinutesText = mins.toString()
                                            },
                                            label = { Text(label, style = MaterialTheme.typography.labelSmall) }
                                        )
                                    }
                                }
                                OutlinedTextField(
                                    value = customMinutesText,
                                    onValueChange = { raw ->
                                        val digits = raw.filter(Char::isDigit).take(5)
                                        customMinutesText = digits
                                        digits.toIntOrNull()?.takeIf { it > 0 }?.let { scheduleMinutes = it }
                                    },
                                    label = { Text("تأخیر ارسال (دقیقه)") },
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                    singleLine = true,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("channel_preview_schedule_minutes_input")
                                )
                                Button(
                                    onClick = {
                                        val delayMs = scheduleMinutes.coerceAtLeast(1) * 60_000L
                                        onSchedulePublish(
                                            channelTarget.trim(),
                                            captionText.trim(),
                                            buttons,
                                            System.currentTimeMillis() + delayMs
                                        )
                                        onDismiss()
                                    },
                                    enabled = channelTarget.isNotBlank() && !isBusy,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(48.dp)
                                        .testTag("channel_preview_confirm_schedule_btn"),
                                    shape = RoundedCornerShape(12.dp)
                                ) {
                                    Icon(Icons.Default.Schedule, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("تأیید زمان‌بندی ($scheduleMinutes دقیقه بعد)")
                                }
                            }
                        }
                    }
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))

                // 3 Control Buttons: «ویرایش متن», «ویرایش دکمه‌ها», «زمان‌بندی»
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    FilledTonalButton(
                        onClick = {
                            activePanel = if (activePanel == PreviewSubPanel.EDIT_TEXT) PreviewSubPanel.NONE else PreviewSubPanel.EDIT_TEXT
                        },
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("channel_preview_edit_text_btn"),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(Icons.Default.Edit, contentDescription = null, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("ویرایش متن", style = MaterialTheme.typography.labelSmall, maxLines = 1)
                    }
                    FilledTonalButton(
                        onClick = {
                            activePanel = if (activePanel == PreviewSubPanel.EDIT_BUTTONS) PreviewSubPanel.NONE else PreviewSubPanel.EDIT_BUTTONS
                        },
                        modifier = Modifier
                            .weight(1.1f)
                            .height(48.dp)
                            .testTag("channel_preview_edit_buttons_btn"),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(Icons.Default.SmartButton, contentDescription = null, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("ویرایش دکمه‌ها", style = MaterialTheme.typography.labelSmall, maxLines = 1)
                    }
                    FilledTonalButton(
                        onClick = {
                            activePanel = if (activePanel == PreviewSubPanel.SCHEDULE) PreviewSubPanel.NONE else PreviewSubPanel.SCHEDULE
                        },
                        modifier = Modifier
                            .weight(0.95f)
                            .height(48.dp)
                            .testTag("channel_preview_schedule_btn"),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(Icons.Default.Schedule, contentDescription = null, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("زمان‌بندی", style = MaterialTheme.typography.labelSmall, maxLines = 1)
                    }
                }

                // Primary Action Row: «ارسال» & «لغو»
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = onDismiss,
                        modifier = Modifier
                            .weight(0.85f)
                            .height(48.dp)
                            .testTag("channel_preview_cancel_btn"),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text("لغو")
                    }
                    Button(
                        onClick = {
                            onPublishNow(channelTarget.trim(), captionText.trim(), buttons)
                            onDismiss()
                        },
                        enabled = channelTarget.isNotBlank() && !isBusy,
                        modifier = Modifier
                            .weight(1.4f)
                            .height(48.dp)
                            .testTag("channel_preview_send_btn"),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(Icons.AutoMirrored.Filled.Send, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("ارسال", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

@Composable
internal fun ChannelPostButtonEditorRow(
    spec: ChannelPostButtonSpec,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    onLabelChange: (String) -> Unit,
    onEnabledChange: (Boolean) -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("channel_btn_editor_${spec.type.name.lowercase()}")
    ) {
        Column(
            modifier = Modifier.padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = spec.type.defaultLabel,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = spec.type.descriptionFa,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = onMoveUp,
                        enabled = canMoveUp,
                        modifier = Modifier
                            .size(40.dp)
                            .testTag("channel_btn_up_${spec.type.name.lowercase()}")
                    ) {
                        Icon(Icons.Default.ArrowUpward, contentDescription = "بالا بردن دکمه", modifier = Modifier.size(18.dp))
                    }
                    IconButton(
                        onClick = onMoveDown,
                        enabled = canMoveDown,
                        modifier = Modifier
                            .size(40.dp)
                            .testTag("channel_btn_down_${spec.type.name.lowercase()}")
                    ) {
                        Icon(Icons.Default.ArrowDownward, contentDescription = "پایین آوردن دکمه", modifier = Modifier.size(18.dp))
                    }
                    Switch(
                        checked = spec.enabled,
                        onCheckedChange = onEnabledChange,
                        modifier = Modifier.testTag("channel_btn_toggle_${spec.type.name.lowercase()}")
                    )
                }
            }
            if (spec.enabled) {
                OutlinedTextField(
                    value = spec.label,
                    onValueChange = onLabelChange,
                    label = { Text("متن نمایشی دکمه") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("channel_btn_label_${spec.type.name.lowercase()}")
                )
            }
        }
    }
}
