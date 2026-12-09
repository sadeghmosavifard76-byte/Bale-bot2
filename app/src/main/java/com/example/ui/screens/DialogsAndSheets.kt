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
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.ContentCopy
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
    onUpdateWebhook: (String) -> Unit,
    onTestGapGptConnection: (String, String, String, com.example.data.model.AiProvider, (Boolean, String) -> Unit) -> Unit = { _, _, _, _, _ -> }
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
    var aiProvider by remember(initial) { mutableStateOf(initial.aiProviderEnum()) }
    var geminiApiKey by remember(initial) { mutableStateOf(initial.geminiApiKey) }
    var aiPrimaryModel by remember(initial) { mutableStateOf(AiModelCatalog.resolveModelId(initial.aiPrimaryModel)) }
    var gapGptApiKey by remember(initial) { mutableStateOf(initial.gapGptApiKey) }
    var gapGptBaseUrl by remember(initial) {
        mutableStateOf(
            initial.gapGptBaseUrl.ifBlank {
                initial.aiProviderEnum().defaultBaseUrl.ifBlank { BotSettings.DEFAULT_GAPGPT_BASE_URL }
            }
        )
    }
    var gapGptModel by remember(initial) {
        mutableStateOf(
            initial.gapGptModel.ifBlank {
                initial.aiProviderEnum().defaultModel.ifBlank { BotSettings.DEFAULT_GAPGPT_MODEL }
            }
        )
    }
    var gapGptTestStatus by remember { mutableStateOf<Pair<Boolean, String>?>(null) }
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
                    text = "سرویس‌دهنده هوش مصنوعی:",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold
                )
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    com.example.data.model.AiProvider.entries.forEach { providerOption ->
                        FilterChip(
                            selected = aiProvider == providerOption,
                            onClick = {
                                val prevProvider = aiProvider
                                aiProvider = providerOption
                                gapGptTestStatus = null
                                if (providerOption.usesExternalApi) {
                                    val knownDefaults = com.example.data.model.AiProvider.entries
                                        .map { it.defaultBaseUrl }.filter { it.isNotBlank() } +
                                        com.example.ai.GapGptModelCatalog.GAPGPT_BASE_URL_PRESETS.map { it.baseUrl } +
                                        com.example.ai.GapGptModelCatalog.IRANIAN_GATEWAY_PRESETS.map { it.baseUrl }
                                    if (gapGptBaseUrl.isBlank() ||
                                        prevProvider != providerOption && knownDefaults.any { it.equals(gapGptBaseUrl.trim().trimEnd('/'), ignoreCase = true) }
                                    ) {
                                        gapGptBaseUrl = providerOption.defaultBaseUrl
                                    }
                                    val knownModels = com.example.data.model.AiProvider.entries.map { it.defaultModel } +
                                        com.example.ai.GapGptModelCatalog.PRESET_MODELS.map { it.modelId } +
                                        com.example.ai.GapGptModelCatalog.OPENAI_MODELS.map { it.modelId } +
                                        com.example.ai.GapGptModelCatalog.CLAUDE_MODELS.map { it.modelId }
                                    if (gapGptModel.isBlank() ||
                                        prevProvider != providerOption && knownModels.any { it.equals(gapGptModel.trim(), ignoreCase = true) }
                                    ) {
                                        gapGptModel = providerOption.defaultModel
                                    }
                                }
                            },
                            label = { Text(providerOption.faLabel, style = MaterialTheme.typography.labelSmall) },
                            modifier = Modifier.testTag("ai_provider_chip_${providerOption.name.lowercase()}")
                        )
                    }
                }

                if (aiProvider.usesExternalApi) {
                    val providerDesc = when (aiProvider) {
                        com.example.data.model.AiProvider.GAPGPT ->
                            "اتصال مستقیم به GapGPT (مسیر /chat/completions با Authorization: Bearer و پاسخ از choices[0].message.content)."
                        com.example.data.model.AiProvider.OPENAI_CHATGPT ->
                            "اتصال مستقیم به ChatGPT / OpenAI API (مسیر /chat/completions با هدر Bearer)."
                        com.example.data.model.AiProvider.ANTHROPIC_CLAUDE ->
                            "اتصال مستقیم به Claude Anthropic (/messages با هدر x-api-key) یا پروکسی سازگار با OpenAI."
                        else ->
                            "سرویس‌های هوش مصنوعی ایرانی و بین‌المللی سازگار با OpenAI (آوال‌ای‌آی، گپ جی پی تی، لیارا، متیس یا هر آدرس HTTPS دلخواه)."
                    }
                    Text(
                        text = providerDesc,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    if (aiProvider == com.example.data.model.AiProvider.GAPGPT) {
                        FlowRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            com.example.ai.GapGptModelCatalog.GAPGPT_BASE_URL_PRESETS.forEach { preset ->
                                FilterChip(
                                    selected = gapGptBaseUrl.trim().trimEnd('/').equals(preset.baseUrl, ignoreCase = true),
                                    onClick = {
                                        gapGptBaseUrl = preset.baseUrl
                                        gapGptTestStatus = null
                                    },
                                    label = { Text(preset.titleFa, style = MaterialTheme.typography.labelSmall) }
                                )
                            }
                        }
                    } else if (aiProvider == com.example.data.model.AiProvider.IRANIAN_OPENAI) {
                        Text(
                            text = "سرویس‌های آماده ایرانی (تک‌ضرب):",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        FlowRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            com.example.ai.GapGptModelCatalog.IRANIAN_GATEWAY_PRESETS.forEach { preset ->
                                FilterChip(
                                    selected = gapGptBaseUrl.trim().trimEnd('/').equals(preset.baseUrl, ignoreCase = true),
                                    onClick = {
                                        gapGptBaseUrl = preset.baseUrl
                                        gapGptModel = preset.defaultModel
                                        gapGptTestStatus = null
                                    },
                                    label = { Text(preset.titleFa, style = MaterialTheme.typography.labelSmall) },
                                    modifier = Modifier.testTag("iranian_gateway_${preset.baseUrl.hashCode()}")
                                )
                            }
                        }
                    }

                    val keyLabel = when (aiProvider) {
                        com.example.data.model.AiProvider.GAPGPT -> "کلید API گپ جی پی تی (GapGPT)"
                        com.example.data.model.AiProvider.OPENAI_CHATGPT -> "کلید API چت جی پی تی (OpenAI sk-...)"
                        com.example.data.model.AiProvider.ANTHROPIC_CLAUDE -> "کلید API کلاد (sk-ant-...)"
                        else -> "کلید API سرویس هوش مصنوعی"
                    }
                    val keyExtraHint = when (aiProvider) {
                        com.example.data.model.AiProvider.GAPGPT ->
                            "راهنما: وارد پنل gapgpt.app یا gapgpt.ir شوید ← بخش API Keys ← کلید جدید بسازید و اینجا وارد کنید (ذخیره پوشیده و رمزنگاری‌شده AES-256)."
                        com.example.data.model.AiProvider.OPENAI_CHATGPT ->
                            "کلید ساخته‌شده در platform.openai.com/api-keys را وارد کنید (ذخیره پوشیده و رمزنگاری‌شده AES-256)."
                        com.example.data.model.AiProvider.ANTHROPIC_CLAUDE ->
                            "کلید ساخته‌شده در console.anthropic.com (یا کلید سرویس واسط) را وارد کنید (ذخیره پوشیده و رمزنگاری‌شده AES-256)."
                        else ->
                            "کلید API سرویس انتخاب‌شده (مثلاً آوال‌ای‌آی، لیارا، متیس یا گپ جی پی تی) را وارد کنید (ذخیره رمزنگاری‌شده AES-256)."
                    }
                    MaskedSecretField(
                        value = gapGptApiKey,
                        onValueChange = {
                            gapGptApiKey = it
                            gapGptTestStatus = null
                        },
                        label = keyLabel,
                        testTagName = "settings_gapgpt_api_key_input",
                        extraHint = keyExtraHint
                    )
                    OutlinedTextField(
                        value = gapGptBaseUrl,
                        onValueChange = {
                            gapGptBaseUrl = it
                            gapGptTestStatus = null
                        },
                        label = { Text("آدرس پایه (Base URL) — قابل تغییر") },
                        placeholder = { Text(aiProvider.defaultBaseUrl.ifBlank { BotSettings.DEFAULT_GAPGPT_BASE_URL }) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("settings_gapgpt_base_url_input"),
                        singleLine = true
                    )
                    Text(
                        text = "مدل انتخابی (${aiProvider.faLabel}):",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        com.example.ai.GapGptModelCatalog.modelsFor(aiProvider).forEach { opt ->
                            FilterChip(
                                selected = gapGptModel.equals(opt.modelId, ignoreCase = true),
                                onClick = {
                                    gapGptModel = opt.modelId
                                    gapGptTestStatus = null
                                },
                                label = { Text(opt.modelId, style = MaterialTheme.typography.labelSmall) },
                                modifier = Modifier.testTag("gapgpt_model_chip_${opt.modelId}")
                            )
                        }
                    }
                    OutlinedTextField(
                        value = gapGptModel,
                        onValueChange = { gapGptModel = it },
                        label = { Text("نام دقیق مدل (پیش‌فرض: ${aiProvider.defaultModel})") },
                        placeholder = { Text(aiProvider.defaultModel) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("settings_gapgpt_model_input"),
                        singleLine = true
                    )
                    FilledTonalButton(
                        onClick = {
                            gapGptTestStatus = null
                            onTestGapGptConnection(gapGptBaseUrl, gapGptApiKey, gapGptModel, aiProvider) { ok, msg ->
                                gapGptTestStatus = ok to msg
                            }
                        },
                        enabled = gapGptApiKey.isNotBlank() && !isBusy,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("test_gapgpt_connection_btn"),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(Icons.Default.VerifiedUser, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("تست اتصال به ${aiProvider.faLabel}")
                    }
                    gapGptTestStatus?.let { (ok, msg) ->
                        Text(
                            text = msg,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (ok) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                } else {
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
                }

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
                    Icon(Icons.AutoMirrored.Filled.MenuBook, contentDescription = null, modifier = Modifier.size(18.dp))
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
                            shopName = shopName.trim().ifBlank { "بازویار" },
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
                            aiPrimaryModel = aiPrimaryModel,
                            aiProvider = aiProvider.name,
                            gapGptApiKey = gapGptApiKey.trim(),
                            gapGptBaseUrl = gapGptBaseUrl.trim().trimEnd('/').ifBlank {
                                aiProvider.defaultBaseUrl.ifBlank { BotSettings.DEFAULT_GAPGPT_BASE_URL }
                            },
                            gapGptModel = gapGptModel.trim().ifBlank {
                                aiProvider.defaultModel.ifBlank { BotSettings.DEFAULT_GAPGPT_MODEL }
                            }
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
