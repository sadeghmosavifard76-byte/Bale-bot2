package com.example.ui.screens.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Campaign
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.data.model.BotSettings
import com.example.data.remote.ChannelPostTemplateConfig
import com.example.ui.screens.ChannelPostButtonEditorRow

/**
 * Settings card for controlled Bale channel product publishing:
 * - Default publish channel (@username, ble.ir link, or numeric ID)
 * - Explicit auto-publish opt-in switch (OFF by default)
 * - Configurable glass inline buttons (Order, Ask Bot, Catalog): text, enabled count, order, and default reset.
 */
@Composable
fun ChannelPublishSettingsCard(
    settings: BotSettings,
    expanded: Boolean,
    onToggleExpand: () -> Unit,
    isBusy: Boolean,
    onSaveChannelPostTemplateConfig: (ChannelPostTemplateConfig) -> Unit,
    onVerifyChannel: (String, (Boolean, String) -> Unit) -> Unit
) {
    val initialConfig = remember(
        settings.channelPostButtonsJson,
        settings.autoPublishChannelProductsEnabled,
        settings.publishTargetChannel,
        settings.productSourceChannels
    ) {
        settings.channelPostTemplateConfig()
    }

    var defaultTargetChannel by remember(initialConfig.defaultTargetChannel) {
        mutableStateOf(initialConfig.defaultTargetChannel)
    }
    var autoPublishEnabled by remember(initialConfig.autoPublishNewProductsEnabled) {
        mutableStateOf(initialConfig.autoPublishNewProductsEnabled)
    }
    var buttons by remember(initialConfig.buttons) {
        mutableStateOf(initialConfig.orderedButtons())
    }
    var feedback by remember { mutableStateOf<SettingsCardFeedback?>(null) }

    val activeButtons = remember(buttons) {
        buttons.sortedBy { it.orderIndex }.filter { it.enabled && it.effectiveLabel().isNotBlank() }
    }

    val status = when {
        defaultTargetChannel.isBlank() -> SettingsHealthStatus.YELLOW
        else -> SettingsHealthStatus.GREEN
    }
    val statusLabel = when {
        autoPublishEnabled -> "خودکار روشن"
        defaultTargetChannel.isNotBlank() -> "کنترل دستی (${activeButtons.size} دکمه)"
        else -> "کانال مقصد تعیین نشده"
    }

    SettingsCardFrame(
        cardId = "channel_publish",
        title = "انتشار محصول در کانال و دکمه‌های شیشه‌ای",
        subtitle = if (defaultTargetChannel.isNotBlank()) {
            "کانال پیش‌فرض: $defaultTargetChannel • ${activeButtons.size} دکمه فعال"
        } else {
            "تنظیم دکمه‌های سفارش/ربات/کاتالوگ و سوئیچ صریح ارسال خودکار"
        },
        icon = Icons.Default.Campaign,
        status = status,
        statusLabel = statusLabel,
        expanded = expanded,
        onToggleExpand = onToggleExpand,
        isBusy = isBusy,
        feedback = feedback,
        saveButtonLabel = "ذخیره قالب کانال",
        testButtonLabel = "بررسی کانال",
        onSave = {
            val cfg = ChannelPostTemplateConfig(
                autoPublishNewProductsEnabled = autoPublishEnabled,
                defaultTargetChannel = defaultTargetChannel.trim(),
                buttons = buttons.sortedBy { it.orderIndex }.mapIndexed { i, b -> b.copy(orderIndex = i) }
            )
            onSaveChannelPostTemplateConfig(cfg)
            feedback = SettingsCardFeedback(
                isSuccess = true,
                message = "قالب دکمه‌های کانال و وضعیت ارسال خودکار ذخیره شد."
            )
        },
        onTest = {
            val ch = defaultTargetChannel.trim()
            if (ch.isBlank()) {
                feedback = SettingsCardFeedback(
                    isSuccess = false,
                    message = "ابتدا آیدی یا شناسه کانال مقصد را وارد کنید."
                )
            } else {
                onVerifyChannel(ch) { ok, msg ->
                    feedback = SettingsCardFeedback(isSuccess = ok, message = msg)
                }
            }
        }
    ) {
        OutlinedTextField(
            value = defaultTargetChannel,
            onValueChange = { defaultTargetChannel = it },
            label = { Text("کانال پیش‌فرض انتشار محصول (@username، لینک ble.ir یا شناسه عددی)") },
            placeholder = { Text("@charm_gallery") },
            singleLine = true,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("settings_publish_channel_input")
        )

        // Explicit auto-publish switch (OFF by default)
        Surface(
            color = if (autoPublishEnabled) {
                MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.45f)
            } else {
                MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
            },
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = "ارسال خودکار محصولات جدید به کانال",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = if (autoPublishEnabled) {
                            "روشن است: هر محصول تازه‌ای که ثبت کنید، با عبور از OutboundGuard به کانال پیش‌فرض ارسال می‌شود."
                        } else {
                            "خاموش است (پیشنهادی): هیچ پستی بدون پیش‌نمایش و تأیید شما به کانال ارسال نمی‌شود."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Spacer(Modifier.width(8.dp))
                Switch(
                    checked = autoPublishEnabled,
                    onCheckedChange = { autoPublishEnabled = it },
                    modifier = Modifier.testTag("settings_auto_publish_channel_switch")
                )
            }
        }

        // Configurable inline glass buttons editor
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "دکمه‌های شیشه‌ای زیر هر پست کانال (${activeButtons.size} از ${buttons.size} فعال)",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "متن، تعداد و ترتیب دکمه‌ها را تنظیم کنید:",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            TextButton(
                onClick = { buttons = ChannelPostTemplateConfig.defaultButtons() },
                modifier = Modifier.testTag("settings_reset_channel_buttons_btn")
            ) {
                Icon(Icons.Default.RestartAlt, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("قالب پیش‌فرض")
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
                onEnabledChange = { isEnabled ->
                    buttons = ordered.mapIndexed { i, item ->
                        if (i == idx) item.copy(enabled = isEnabled, orderIndex = i)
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

        // Live preview of button layout
        if (activeButtons.isNotEmpty()) {
            Surface(
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = "پیش‌نمایش ترتیب دکمه‌ها زیر پست:",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )
                    activeButtons.forEach { btn ->
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(9.dp))
                                .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f))
                                .border(
                                    1.dp,
                                    MaterialTheme.colorScheme.primary.copy(alpha = 0.35f),
                                    RoundedCornerShape(9.dp)
                                )
                                .padding(vertical = 8.dp, horizontal = 10.dp),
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
            }
        }
    }
}
