package com.example.ui.screens.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.Campaign
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.SmartToy
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.crm.JalaliCalendarUtil
import com.example.data.local.SecretStore
import com.example.data.model.BaleWebhookStatus
import com.example.data.model.BotSettings
import com.example.data.model.ChannelMonitorStatus
import com.example.service.PollingServiceState
import com.example.ui.components.ProtectedSecretField
import com.example.ui.theme.atelierColors
import com.example.util.FeatureFlags
import com.example.util.SecretMasker

/**
 * Card 1 of 9: اتصال ربات بله
 * Covers Bot Token, live token test, polling & webhook status, source channels with bot admin check, and menu commands.
 */
@Composable
fun BaleConnectionSettingsCard(
    settings: BotSettings,
    webhookStatus: BaleWebhookStatus?,
    pollingState: PollingServiceState,
    channelStatuses: List<ChannelMonitorStatus>,
    expanded: Boolean,
    onToggleExpand: () -> Unit,
    isBusy: Boolean,
    onSaveSettings: (BotSettings, Boolean, Set<String>) -> Unit,
    onToggleLivePolling: (Boolean) -> Unit,
    onRegisterCommands: () -> Unit,
    onRefreshWebhook: () -> Unit,
    onUpdateWebhook: (String) -> Unit,
    onVerifyChannel: (String, (Boolean, String) -> Unit) -> Unit
) {
    var botTokenInput by remember(settings.botToken) { mutableStateOf("") }
    var clearToken by remember(settings.botToken) { mutableStateOf(false) }
    var liveAutoPolling by remember(settings.liveAutoPollingEnabled) { mutableStateOf(settings.liveAutoPollingEnabled) }
    var webhookUrlInput by remember(webhookStatus?.url) { mutableStateOf(webhookStatus?.url.orEmpty()) }
    var sourceChannelsInput by remember(settings.productSourceChannels) { mutableStateOf(settings.productSourceChannels) }
    var autoImportChannels by remember(settings.autoImportChannelProductsEnabled) {
        mutableStateOf(settings.autoImportChannelProductsEnabled)
    }
    var keyboardConfig by remember(settings.persistentKeyboardJson) {
        mutableStateOf(settings.persistentKeyboardConfig())
    }
    var miniAppUrlInput by remember(settings.miniAppUrl) {
        mutableStateOf(settings.miniAppUrl)
    }
    var feedback by remember { mutableStateOf<SettingsCardFeedback?>(null) }

    val hasToken = settings.botToken.isNotBlank() && !clearToken
    val hasWebhookConflict = webhookStatus != null && webhookStatus.url.isNotBlank() && liveAutoPolling
    val status = when {
        !hasToken -> SettingsHealthStatus.RED
        hasWebhookConflict || !pollingState.isNetworkAvailable || pollingState.lastErrorFa.isNotBlank() -> SettingsHealthStatus.YELLOW
        else -> SettingsHealthStatus.GREEN
    }
    val statusLabel = when {
        !hasToken -> "بدون توکن"
        hasWebhookConflict -> "تداخل وبهوک"
        pollingState.running && !pollingState.isNetworkAvailable -> "آفلاین (زنده)"
        pollingState.running -> "آنلاین (Polling)"
        else -> "متصل"
    }
    val subtitle = when {
        !hasToken -> "توکن ربات را از @BotFather بله وارد و تست کنید."
        settings.botUsername.isNotBlank() -> "@${settings.botUsername} • Polling ${if (pollingState.running) "فعال" else "خاموش"} • ${settings.sourceChannelList().size} کانال"
        else -> "توکن ذخیره شده • وضعیت polling، وبهوک، کانال‌ها و منو"
    }

    fun buildUpdated(verifyToken: Boolean) {
        val cleared = if (clearToken) setOf(SecretStore.KEY_BOT_TOKEN) else emptySet()
        val updated = settings.clearedSecretsCopyForPartialSave().copy(
            botToken = botTokenInput.trim(),
            liveAutoPollingEnabled = liveAutoPolling,
            productSourceChannels = sourceChannelsInput.trim(),
            autoImportChannelProductsEnabled = autoImportChannels,
            persistentKeyboardJson = keyboardConfig.toJson(),
            miniAppUrl = if (FeatureFlags.MINI_APP_ENABLED) miniAppUrlInput.trim() else settings.miniAppUrl
        )
        onSaveSettings(updated, verifyToken, cleared)
    }

    SettingsCardFrame(
        cardId = "bale_connection",
        title = "۱. اتصال ربات بله",
        subtitle = subtitle,
        icon = Icons.Default.SmartToy,
        status = status,
        statusLabel = statusLabel,
        expanded = expanded,
        onToggleExpand = onToggleExpand,
        isBusy = isBusy,
        feedback = feedback,
        saveButtonLabel = "ذخیره اتصال",
        testButtonLabel = "تست ربات",
        onSave = {
            buildUpdated(verifyToken = false)
            feedback = SettingsCardFeedback(true, "تنظیمات اتصال بله و کانال‌ها ذخیره شد.")
        },
        onTest = {
            if (!hasToken && botTokenInput.isBlank()) {
                feedback = SettingsCardFeedback(false, "ابتدا توکن ربات بله را وارد کنید.")
            } else {
                buildUpdated(verifyToken = true)
                onRefreshWebhook()
                feedback = SettingsCardFeedback(true, "درخواست تست getMe و بررسی وبهوک به سرور بله ارسال شد.")
            }
        }
    ) {
        ProtectedSecretField(
            inputValue = botTokenInput,
            onInputChange = {
                botTokenInput = it
                if (it.isNotBlank()) clearToken = false
            },
            hasSavedValue = settings.botToken.isNotBlank(),
            savedMaskedDisplay = SecretMasker.maskToken(settings.botToken),
            isMarkedForDeletion = clearToken,
            onToggleDelete = { clearToken = !clearToken },
            label = "توکن ربات بله (Bot Token)",
            testTagName = "settings_bale_token_input",
            extraHint = "از @BotFather در بله دریافت کنید. به‌صورت رمزنگاری‌شده ذخیره می‌شود."
        )

        // Polling status row
        Surface(
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "دریافت زنده پیام‌ها (Live Polling)",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = when {
                                pollingState.running && !pollingState.isNetworkAvailable ->
                                    "آفلاین • سرویس زنده است و پس از وصل اینترنت خودکار ادامه می‌دهد" +
                                        if (pollingState.queuedOutboundCount > 0) " • صف ارسال: ${pollingState.queuedOutboundCount}" else ""
                                pollingState.running ->
                                    "فعال • ${pollingState.processedCount} پیام پردازش‌شده • ${pollingState.autoRepliedCount} پاسخ خودکار" +
                                        if (pollingState.queuedOutboundCount > 0) " • صف ارسال: ${pollingState.queuedOutboundCount}" else ""
                                else ->
                                    pollingState.statusNoteFa.ifBlank { "دریافت خودکار در پس‌زمینه خاموش است." } +
                                        if (pollingState.queuedOutboundCount > 0) " (صف ارسال مجدد: ${pollingState.queuedOutboundCount})" else ""
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = if (!pollingState.isNetworkAvailable && pollingState.running) {
                                MaterialTheme.colorScheme.error
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            }
                        )
                    }
                    Switch(
                        checked = liveAutoPolling,
                        onCheckedChange = {
                            liveAutoPolling = it
                            onToggleLivePolling(it)
                        },
                        modifier = Modifier.testTag("settings_live_polling_switch")
                    )
                }

                Surface(
                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.5f),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("settings_offline_transparency_notice")
                ) {
                    Text(
                        text = "شفافیت قطع اینترنت: بدون اینترنت پیامی از بله به گوشی نمی‌رسد. «روشن ماندن سرویس» یعنی سرویس پایش زنده می‌ماند، پیام‌های ارسال‌نشده را صف می‌کند و پس از وصل شدن اینترنت (با فیلتر ضدتکرار) به‌صورت خودکار ادامه می‌دهد؛ نه پاسخ‌گویی آفلاین.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.padding(10.dp)
                    )
                }

                // Webhook section
                Text(
                    text = "وضعیت وبهوک: ${
                        when {
                            webhookStatus == null -> "بررسی‌نشده"
                            webhookStatus.url.isBlank() -> "خاموش (مناسب Polling)"
                            else -> "فعال روی ${webhookStatus.url} (صف: ${webhookStatus.pendingUpdateCount})"
                        }
                    }",
                    style = MaterialTheme.typography.bodySmall,
                    color = if (hasWebhookConflict) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
                )

                OutlinedTextField(
                    value = webhookUrlInput,
                    onValueChange = { webhookUrlInput = it },
                    label = { Text("آدرس Webhook (خالی = Polling)") },
                    placeholder = { Text("https://example.ir/bale-webhook") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("settings_webhook_input")
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = onRefreshWebhook,
                        enabled = !isBusy,
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("settings_refresh_webhook_btn"),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("وضعیت وبهوک")
                    }
                    FilledTonalButton(
                        onClick = { onUpdateWebhook(webhookUrlInput.trim()) },
                        enabled = !isBusy,
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("settings_apply_webhook_btn"),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Text(if (webhookUrlInput.isBlank()) "حذف وبهوک" else "ثبت وبهوک")
                    }
                }
            }
        }

        // Source channels & bot admin status
        OutlinedTextField(
            value = sourceChannelsInput,
            onValueChange = { sourceChannelsInput = it },
            label = { Text("کانال‌های منبع محصول (هر خط یا با ویرگول، مثلاً @my_leather)") },
            modifier = Modifier
                .fillMaxWidth()
                .testTag("settings_channels_input"),
            minLines = 2,
            maxLines = 3
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "استخراج خودکار پست‌های کانال (channel_post)",
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.weight(1f)
            )
            Switch(
                checked = autoImportChannels,
                onCheckedChange = { autoImportChannels = it },
                modifier = Modifier.testTag("settings_auto_import_channel_switch")
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedButton(
                onClick = {
                    val firstChannel = sourceChannelsInput
                        .split(',', '،', '\n', ' ')
                        .map { it.trim() }
                        .firstOrNull { it.isNotBlank() }
                        .orEmpty()
                    if (firstChannel.isBlank()) {
                        feedback = SettingsCardFeedback(false, "ابتدا حداقل یک شناسه کانال (مثل @channel) وارد کنید.")
                    } else {
                        onVerifyChannel(firstChannel) { ok, msg ->
                            feedback = SettingsCardFeedback(ok, msg)
                        }
                    }
                },
                enabled = !isBusy,
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
                    .testTag("settings_verify_channel_btn"),
                shape = RoundedCornerShape(10.dp)
            ) {
                Icon(Icons.Default.Campaign, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("بررسی ادمین کانال")
            }
            FilledTonalButton(
                onClick = {
                    onRegisterCommands()
                    feedback = SettingsCardFeedback(true, "دستورات منوی ربات (/start، /catalog، /order، /pay، /support) ثبت شد.")
                },
                enabled = !isBusy,
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
                    .testTag("settings_register_commands_btn"),
                shape = RoundedCornerShape(10.dp)
            ) {
                Icon(Icons.AutoMirrored.Filled.MenuBook, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("ثبت منوی دستورات")
            }
        }

        if (channelStatuses.isNotEmpty()) {
            val atelier = MaterialTheme.atelierColors
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                channelStatuses.take(3).forEach { st ->
                    val badgeColor = when (st.isBotAdmin) {
                        true -> atelier.success
                        false -> MaterialTheme.colorScheme.error
                        null -> MaterialTheme.colorScheme.tertiary
                    }
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = st.channelTitle.ifBlank { st.channelKey },
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = when (st.isBotAdmin) {
                                        true -> "ادمین ✓"
                                        false -> "ادمین نیست ✕"
                                        null -> "بررسی‌نشده"
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = badgeColor,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                            if (st.lastPostEpochMs > 0L) {
                                val jalali = JalaliCalendarUtil.epochMsToJalali(st.lastPostEpochMs).format()
                                Text(
                                    text = "آخرین پست ($jalali): ${st.lastPostPreview.ifBlank { "(رسانه بدون متن)" }}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        }

        // Stage 11: Persistent bottom ReplyKeyboard editor + live preview
        PersistentKeyboardEditorSection(
            config = keyboardConfig,
            onConfigChange = { keyboardConfig = it }
        )

        // Stage 11: Mini App URL setting kept intact behind MINI_APP_ENABLED = false
        if (FeatureFlags.MINI_APP_ENABLED) {
            OutlinedTextField(
                value = miniAppUrlInput,
                onValueChange = { miniAppUrlInput = it },
                label = { Text("آدرس مینی‌اپ بله (Mini App URL)") },
                placeholder = { Text("https://example.ir/miniapp") },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("settings_mini_app_url_input")
            )
        }
    }
}
