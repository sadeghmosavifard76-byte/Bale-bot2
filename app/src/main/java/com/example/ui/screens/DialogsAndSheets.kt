package com.example.ui.screens

import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.MenuBook
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.ai.AiModelCatalog
import com.example.data.model.BaleWebhookStatus
import com.example.data.model.BotSettings
import com.example.util.SecretMasker

@Composable
private fun MaskedSecretField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    testTagName: String,
    extraHint: String? = null,
    isBankCard: Boolean = false
) {
    var visible by remember { mutableStateOf(false) }
    val maskedPreview = remember(value, isBankCard) {
        if (isBankCard) SecretMasker.maskCardNumber(value) else SecretMasker.maskToken(value)
    }

    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
        trailingIcon = {
            IconButton(
                onClick = { visible = !visible },
                modifier = Modifier.testTag("${testTagName}_toggle_visibility")
            ) {
                Icon(
                    imageVector = if (visible) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                    contentDescription = stringResource(
                        if (visible) R.string.cd_hide_secret else R.string.cd_show_secret
                    )
                )
            }
        },
        supportingText = {
            val parts = buildList {
                if (maskedPreview.isNotEmpty()) {
                    add(stringResource(R.string.settings_secret_saved_masked, maskedPreview))
                }
                if (!extraHint.isNullOrBlank()) {
                    add(extraHint)
                }
            }
            if (parts.isNotEmpty()) {
                Text(parts.joinToString("\n"))
            }
        },
        modifier = Modifier
            .fillMaxWidth()
            .testTag(testTagName),
        singleLine = true
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun BotSettingsDialog(
    initial: BotSettings,
    webhookStatus: BaleWebhookStatus?,
    isBusy: Boolean,
    onDismiss: () -> Unit,
    onSave: (BotSettings, Boolean) -> Unit,
    onRegisterCommands: () -> Unit,
    onRefreshWebhook: () -> Unit,
    onUpdateWebhook: (String) -> Unit
) {
    var botToken by remember(initial) { mutableStateOf(initial.botToken) }
    var shopName by remember(initial) { mutableStateOf(initial.shopName) }
    var providerToken by remember(initial) { mutableStateOf(initial.paymentProviderToken) }
    var defaultGateway by remember(initial) { mutableStateOf(initial.defaultCardOrGateway) }
    var cardNumber by remember(initial) { mutableStateOf(initial.cardNumber) }
    var cardOwnerName by remember(initial) { mutableStateOf(initial.cardOwnerName) }
    var zarinpalMerchantId by remember(initial) { mutableStateOf(initial.zarinpalMerchantId) }
    var idpayApiKey by remember(initial) { mutableStateOf(initial.idpayApiKey) }
    var zarinpalManualUrl by remember(initial) { mutableStateOf(initial.zarinpalManualUrl) }
    var idpayManualUrl by remember(initial) { mutableStateOf(initial.idpayManualUrl) }
    var snappPayUrl by remember(initial) { mutableStateOf(initial.snappPayUrl) }
    var torobPayUrl by remember(initial) { mutableStateOf(initial.torobPayUrl) }
    var digiPayUrl by remember(initial) { mutableStateOf(initial.digiPayUrl) }
    var welcomeMessage by remember(initial) { mutableStateOf(initial.welcomeMessage) }
    var aiAutoAssist by remember(initial) { mutableStateOf(initial.aiAutoAssistEnabled) }
    var autoVoiceReply by remember(initial) { mutableStateOf(initial.autoVoiceReplyEnabled) }
    var liveAutoPolling by remember(initial) { mutableStateOf(initial.liveAutoPollingEnabled) }
    var geminiApiKey by remember(initial) { mutableStateOf(initial.geminiApiKey) }
    var aiPrimaryModel by remember(initial) { mutableStateOf(AiModelCatalog.resolveModelId(initial.aiPrimaryModel)) }
    var webhookUrl by remember(webhookStatus) { mutableStateOf(webhookStatus?.url.orEmpty()) }

    LaunchedEffect(initial.botToken) {
        if (initial.botToken.isNotBlank()) {
            onRefreshWebhook()
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.settings_dialog_title)) },
        text = {
            Column(
                modifier = Modifier
                    .heightIn(max = 520.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = stringResource(R.string.settings_section_bot),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold
                )
                OutlinedTextField(
                    value = shopName,
                    onValueChange = { shopName = it },
                    label = { Text(stringResource(R.string.settings_shop_name_label)) },
                    modifier = Modifier.fillMaxWidth().testTag("settings_shop_name_input"),
                    singleLine = true
                )
                MaskedSecretField(
                    value = botToken,
                    onValueChange = { botToken = it },
                    label = stringResource(R.string.settings_bot_token_label),
                    testTagName = "settings_bot_token_input"
                )
                if (initial.botUsername.isNotBlank()) {
                    Text(
                        text = "ربات متصل: ${initial.botDisplayName} (${initial.botUsername})",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.tertiary
                    )
                }
                OutlinedTextField(
                    value = welcomeMessage,
                    onValueChange = { welcomeMessage = it },
                    label = { Text(stringResource(R.string.settings_welcome_label)) },
                    modifier = Modifier.fillMaxWidth(),
                    minLines = 2
                )

                HorizontalDivider()
                Text(
                    text = stringResource(R.string.settings_section_ai),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold
                )

                Text(
                    text = "مدل هوش مصنوعی (Firebase AI Logic):",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold
                )
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    AiModelCatalog.SUPPORTED_MODELS.forEach { option ->
                        FilterChip(
                            selected = aiPrimaryModel == option.modelId,
                            onClick = { aiPrimaryModel = option.modelId },
                            label = { Text(option.modelId, style = MaterialTheme.typography.labelSmall) },
                            modifier = Modifier.testTag("ai_model_chip_${option.modelId}")
                        )
                    }
                }
                val selectedOption = AiModelCatalog.SUPPORTED_MODELS.firstOrNull { it.modelId == aiPrimaryModel }
                if (selectedOption != null) {
                    Text(
                        text = "${selectedOption.titleFa}: ${selectedOption.subtitleFa}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                MaskedSecretField(
                    value = geminiApiKey,
                    onValueChange = { geminiApiKey = it },
                    label = stringResource(R.string.settings_gemini_key_label),
                    testTagName = "settings_gemini_api_key_input",
                    extraHint = stringResource(R.string.settings_gemini_key_hint)
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(R.string.settings_toggle_ai_auto),
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.weight(1f)
                    )
                    Switch(
                        checked = aiAutoAssist,
                        onCheckedChange = { aiAutoAssist = it },
                        modifier = Modifier.testTag("settings_ai_auto_switch")
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(R.string.settings_toggle_live_polling),
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.weight(1f)
                    )
                    Switch(
                        checked = liveAutoPolling,
                        onCheckedChange = { liveAutoPolling = it },
                        modifier = Modifier.testTag("settings_live_polling_switch")
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(R.string.settings_toggle_auto_voice),
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.weight(1f)
                    )
                    Switch(
                        checked = autoVoiceReply,
                        onCheckedChange = { autoVoiceReply = it },
                        modifier = Modifier.testTag("settings_auto_voice_switch")
                    )
                }

                HorizontalDivider()
                Text(
                    text = stringResource(R.string.settings_section_gateways),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold
                )

                MaskedSecretField(
                    value = providerToken,
                    onValueChange = { providerToken = it },
                    label = stringResource(R.string.settings_provider_token_label),
                    testTagName = "settings_provider_token_input"
                )
                MaskedSecretField(
                    value = cardNumber,
                    onValueChange = { cardNumber = it },
                    label = "شماره کارت بانکی (ذخیره رمزنگاری‌شده AES-256)",
                    testTagName = "settings_card_number_input",
                    extraHint = "فقط در حافظه رمزنگاری‌شده نگهداری می‌شود و هرگز لاگ یا در بکاپ ذخیره نمی‌شود.",
                    isBankCard = true
                )
                OutlinedTextField(
                    value = cardOwnerName,
                    onValueChange = { cardOwnerName = it },
                    label = { Text("نام صاحب کارت (رمزنگاری‌شده)") },
                    modifier = Modifier.fillMaxWidth().testTag("settings_card_owner_input"),
                    singleLine = true
                )
                MaskedSecretField(
                    value = zarinpalMerchantId,
                    onValueChange = { zarinpalMerchantId = it },
                    label = "مرچنت کد رسمی زرین‌پال (اختیاری)",
                    testTagName = "settings_zarinpal_merchant_input",
                    extraHint = "در صورت خالی بودن، زرین‌پال شفاف در حالت «لینک دستی» کار می‌کند."
                )
                OutlinedTextField(
                    value = zarinpalManualUrl,
                    onValueChange = { zarinpalManualUrl = it },
                    label = { Text("لینک دستی زرین‌پال (مثلاً zarinp.al/yourshop)") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true
                )
                MaskedSecretField(
                    value = idpayApiKey,
                    onValueChange = { idpayApiKey = it },
                    label = "کلید API رسمی آیدی‌پی (اختیاری)",
                    testTagName = "settings_idpay_key_input",
                    extraHint = "در صورت خالی بودن، آیدی‌پی در حالت «لینک دستی» عمل می‌کند."
                )
                OutlinedTextField(
                    value = idpayManualUrl,
                    onValueChange = { idpayManualUrl = it },
                    label = { Text("لینک دستی آیدی‌پی (مثلاً idpay.ir/yourshop)") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true
                )
                OutlinedTextField(
                    value = snappPayUrl,
                    onValueChange = { snappPayUrl = it },
                    label = { Text("لینک دستی درگاه اسنپ‌پی (SnappPay)") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true
                )
                OutlinedTextField(
                    value = torobPayUrl,
                    onValueChange = { torobPayUrl = it },
                    label = { Text("لینک دستی درگاه ترب‌پی (TorobPay)") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true
                )
                OutlinedTextField(
                    value = digiPayUrl,
                    onValueChange = { digiPayUrl = it },
                    label = { Text("لینک دستی درگاه دیجی‌پی (DigiPay)") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true
                )
                OutlinedTextField(
                    value = defaultGateway,
                    onValueChange = { defaultGateway = it },
                    label = { Text("لینک پرداخت اختصاصی فروشگاه (HTTPS)") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true
                )

                HorizontalDivider()

                Text(
                    text = stringResource(R.string.settings_section_advanced),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold
                )
                FilledTonalButton(
                    onClick = onRegisterCommands,
                    enabled = botToken.isNotBlank() && !isBusy,
                    modifier = Modifier.fillMaxWidth().testTag("register_bale_commands_btn"),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Icon(Icons.Default.MenuBook, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("ثبت ۶ دستور منوی فروشگاه (/catalog, /sizes, /pay…)")
                }

                OutlinedTextField(
                    value = webhookUrl,
                    onValueChange = { webhookUrl = it },
                    label = { Text("آدرس Webhook (خالی برای دریافت خودکار getUpdates)") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true
                )
                if (webhookStatus != null) {
                    Text(
                        text = "وضعیت فعلی وبهوک: ${webhookStatus.url.ifBlank { "غیرفعال (حالت Polling)" }} | صف پیام‌ها: ${webhookStatus.pendingUpdateCount}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = { onUpdateWebhook(webhookUrl) },
                        enabled = botToken.isNotBlank() && !isBusy,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("تنظیم/حذف Webhook")
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onSave(
                        initial.copy(
                            botToken = botToken.trim(),
                            shopName = shopName.trim().ifBlank { "چرم‌سرای اصیل" },
                            paymentProviderToken = providerToken.trim(),
                            defaultCardOrGateway = defaultGateway.trim(),
                            cardNumber = cardNumber.trim(),
                            cardOwnerName = cardOwnerName.trim(),
                            zarinpalMerchantId = zarinpalMerchantId.trim(),
                            idpayApiKey = idpayApiKey.trim(),
                            zarinpalManualUrl = zarinpalManualUrl.trim(),
                            idpayManualUrl = idpayManualUrl.trim(),
                            snappPayUrl = snappPayUrl.trim(),
                            torobPayUrl = torobPayUrl.trim(),
                            digiPayUrl = digiPayUrl.trim(),
                            welcomeMessage = welcomeMessage.trim(),
                            aiAutoAssistEnabled = aiAutoAssist,
                            autoVoiceReplyEnabled = autoVoiceReply,
                            liveAutoPollingEnabled = liveAutoPolling,
                            geminiApiKey = geminiApiKey.trim(),
                            aiPrimaryModel = aiPrimaryModel
                        ),
                        botToken.isNotBlank()
                    )
                    onDismiss()
                },
                enabled = !isBusy,
                modifier = Modifier.testTag("save_bot_settings_btn")
            ) {
                Icon(Icons.Default.VerifiedUser, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.action_save_and_test))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_close)) }
        }
    )
}

@Composable
fun HtmlExportDialog(
    htmlContent: String,
    onDismiss: () -> Unit,
    onCopied: () -> Unit
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("خروجی فایل HTML پنل و کاتالوگ") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "کد کامل تک‌فایلی HTML راست‌به‌چپ شامل جستجو، دسته‌بندی محصولات چرم، آمار پاسخ‌های خودکار و لینک‌های پرداخت آماده است:",
                    style = MaterialTheme.typography.bodySmall
                )
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 240.dp)
                ) {
                    Text(
                        text = htmlContent.take(2500) + if (htmlContent.length > 2500) "\n… (${htmlContent.length} کاراکتر)" else "",
                        style = com.example.ui.theme.MonoCodeTextStyle,
                        modifier = Modifier
                            .verticalScroll(rememberScrollState())
                            .padding(10.dp)
                    )
                }
            }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = {
                        clipboard.setText(AnnotatedString(htmlContent))
                        onCopied()
                    },
                    modifier = Modifier.testTag("copy_html_btn")
                ) {
                    Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(stringResource(R.string.action_copy_html))
                }
                Button(
                    onClick = {
                        val intent = Intent(Intent.ACTION_SEND).apply {
                            type = "text/html"
                            putExtra(Intent.EXTRA_SUBJECT, "charmyar-bale-dashboard.html")
                            putExtra(Intent.EXTRA_TEXT, htmlContent)
                        }
                        context.startActivity(Intent.createChooser(intent, "ارسال یا ذخیره فایل HTML"))
                    },
                    modifier = Modifier.testTag("share_html_btn")
                ) {
                    Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(stringResource(R.string.action_share_file))
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_close)) }
        }
    )
}
