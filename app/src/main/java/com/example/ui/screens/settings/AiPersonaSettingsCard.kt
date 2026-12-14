package com.example.ui.screens.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import com.example.ai.AiModelCatalog
import com.example.ai.AiThinkingLevel
import com.example.ai.GapGptModelCatalog
import com.example.data.local.SecretStore
import com.example.data.model.AiProvider
import com.example.data.model.BotSettings
import com.example.ui.components.ProtectedSecretField
import com.example.util.SecretMasker

/**
 * Card 2 of 9: هوش مصنوعی و شخصیت فروشنده
 * Covers shop name, seller welcome message, AI provider, text model, thinking level, API keys, and AI auto-assist toggle.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AiPersonaSettingsCard(
    settings: BotSettings,
    expanded: Boolean,
    onToggleExpand: () -> Unit,
    isBusy: Boolean,
    onSaveSettings: (BotSettings, Boolean, Set<String>) -> Unit,
    onTestAiConnection: (String, String, String, AiProvider, (Boolean, String) -> Unit) -> Unit
) {
    var shopName by remember(settings.shopName) { mutableStateOf(settings.shopName) }
    var welcomeMessage by remember(settings.welcomeMessage) { mutableStateOf(settings.welcomeMessage) }
    var aiAutoAssist by remember(settings.aiAutoAssistEnabled) { mutableStateOf(settings.aiAutoAssistEnabled) }
    var aiProvider by remember(settings.aiProvider) { mutableStateOf(settings.aiProviderEnum()) }
    var aiPrimaryModel by remember(settings.aiPrimaryModel) { mutableStateOf(AiModelCatalog.resolveModelId(settings.aiPrimaryModel)) }
    var aiThinkingLevel by remember(settings.aiThinkingLevel) { mutableStateOf(settings.aiThinkingLevelEnum()) }
    var geminiApiKeyInput by remember(settings.geminiApiKey) { mutableStateOf("") }
    var clearGeminiKey by remember(settings.geminiApiKey) { mutableStateOf(false) }
    var geminiApiBaseUrl by remember(settings.geminiApiBaseUrl) {
        mutableStateOf(settings.geminiApiBaseUrl.ifBlank { BotSettings.DEFAULT_GEMINI_BASE_URL })
    }
    var allowForeignAiFailover by remember(settings.allowForeignAiFailover) {
        mutableStateOf(settings.allowForeignAiFailover)
    }
    var gapGptApiKeyInput by remember(settings.gapGptApiKey) { mutableStateOf("") }
    var clearGapGptKey by remember(settings.gapGptApiKey) { mutableStateOf(false) }
    var gapGptBaseUrl by remember(settings.gapGptBaseUrl, aiProvider) {
        mutableStateOf(
            settings.gapGptBaseUrl.ifBlank {
                aiProvider.defaultBaseUrl.ifBlank { BotSettings.DEFAULT_GAPGPT_BASE_URL }
            }
        )
    }
    var gapGptModel by remember(settings.gapGptModel, aiProvider) {
        mutableStateOf(
            settings.gapGptModel.ifBlank {
                aiProvider.defaultModel.ifBlank { BotSettings.DEFAULT_GAPGPT_MODEL }
            }
        )
    }
    var feedback by remember { mutableStateOf<SettingsCardFeedback?>(null) }

    val hasExternalKey = (settings.gapGptApiKey.isNotBlank() && !clearGapGptKey) || gapGptApiKeyInput.isNotBlank()
    val status = when {
        !aiAutoAssist -> SettingsHealthStatus.YELLOW
        aiProvider.usesExternalApi && !hasExternalKey -> SettingsHealthStatus.RED
        shopName.isBlank() -> SettingsHealthStatus.YELLOW
        else -> SettingsHealthStatus.GREEN
    }
    val statusLabel = when {
        !aiAutoAssist -> "پاسخ AI خاموش"
        aiProvider.usesExternalApi && !hasExternalKey -> "بدون کلید API"
        aiProvider.iranAccessibleWithoutVpn -> "فعال (بدون فیلترشکن)"
        else -> "فعال"
    }
    val activeModelDisplay = if (aiProvider.usesExternalApi) gapGptModel else aiPrimaryModel
    val subtitle = "${aiProvider.faLabel} • مدل متن: $activeModelDisplay • فروشگاه ${shopName.ifBlank { "بازویار" }}"

    SettingsCardFrame(
        cardId = "ai_persona",
        title = "۲. هوش مصنوعی و شخصیت فروشنده",
        subtitle = subtitle,
        icon = Icons.Default.AutoAwesome,
        status = status,
        statusLabel = statusLabel,
        expanded = expanded,
        onToggleExpand = onToggleExpand,
        isBusy = isBusy,
        feedback = feedback,
        saveButtonLabel = "ذخیره هوش مصنوعی",
        testButtonLabel = "تست اتصال AI",
        onSave = {
            val cleared = buildSet {
                if (clearGeminiKey) add(SecretStore.KEY_GEMINI_KEY)
                if (clearGapGptKey) add(SecretStore.KEY_GAPGPT_KEY)
            }
            val updated = settings.clearedSecretsCopyForPartialSave().copy(
                shopName = shopName.trim().ifBlank { "بازویار" },
                welcomeMessage = welcomeMessage.trim(),
                aiAutoAssistEnabled = aiAutoAssist,
                aiProvider = aiProvider.name,
                aiPrimaryModel = aiPrimaryModel,
                aiThinkingLevel = aiThinkingLevel.name,
                geminiApiKey = geminiApiKeyInput.trim(),
                geminiApiBaseUrl = geminiApiBaseUrl.trim().trimEnd('/').ifBlank { BotSettings.DEFAULT_GEMINI_BASE_URL },
                allowForeignAiFailover = allowForeignAiFailover,
                gapGptApiKey = gapGptApiKeyInput.trim(),
                gapGptBaseUrl = gapGptBaseUrl.trim(),
                gapGptModel = gapGptModel.trim()
            )
            onSaveSettings(updated, false, cleared)
            feedback = SettingsCardFeedback(true, "تنظیمات مدل متن، آدرس رله، کلید API و شخصیت فروشنده ذخیره شد.")
        },
        onTest = {
            if (aiProvider.usesExternalApi) {
                val effectiveKey = gapGptApiKeyInput.trim().ifBlank { settings.gapGptApiKey }
                if (effectiveKey.isBlank()) {
                    feedback = SettingsCardFeedback(false, "ابتدا کلید API برای ${aiProvider.faLabel} را وارد کنید.")
                } else {
                    onTestAiConnection(gapGptBaseUrl.trim(), effectiveKey, gapGptModel.trim(), aiProvider) { ok, msg ->
                        feedback = SettingsCardFeedback(ok, msg)
                    }
                }
            } else {
                val effectiveGeminiKey = geminiApiKeyInput.trim().ifBlank { settings.geminiApiKey }
                onTestAiConnection(
                    geminiApiBaseUrl.trim(),
                    effectiveGeminiKey,
                    aiPrimaryModel,
                    AiProvider.FIREBASE_GEMINI
                ) { ok, msg ->
                    feedback = SettingsCardFeedback(ok, msg)
                }
            }
        }
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "پاسخ‌گویی هوشمند فروشنده AI در بله",
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f)
            )
            Switch(
                checked = aiAutoAssist,
                onCheckedChange = { aiAutoAssist = it },
                modifier = Modifier.testTag("settings_ai_auto_assist_switch")
            )
        }

        OutlinedTextField(
            value = shopName,
            onValueChange = { shopName = it },
            label = { Text("نام فروشگاه (در معرفی فروشنده)") },
            singleLine = true,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("settings_shop_name_input")
        )

        OutlinedTextField(
            value = welcomeMessage,
            onValueChange = { welcomeMessage = it },
            label = { Text("پیام خوش‌آمدگویی و لحن شروع گفتگو") },
            minLines = 2,
            maxLines = 4,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("settings_welcome_msg_input")
        )

        Text(
            text = "ارائه‌دهنده هوش مصنوعی (پیش‌فرض: بدون فیلترشکن در ایران):",
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Bold
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            AiProvider.entries.forEach { prov ->
                FilterChip(
                    selected = aiProvider == prov,
                    onClick = {
                        aiProvider = prov
                        if (prov.usesExternalApi) {
                            gapGptBaseUrl = prov.defaultBaseUrl
                            gapGptModel = prov.defaultModel
                        }
                    },
                    label = { Text(prov.faLabel) },
                    modifier = Modifier.testTag("settings_ai_provider_${prov.name.lowercase()}")
                )
            }
        }

        Text(
            text = if (aiProvider.iranAccessibleWithoutVpn) {
                "✓ این سرویس داخل ایران بدون فیلترشکن در دسترس است. در صورت تمایل می‌توانید آدرس پایه (رله شخصی HTTPS) را هم تغییر دهید."
            } else {
                "⚠ دسترسی مستقیم به این سرویس از داخل ایران معمولاً نیازمند فیلترشکن یا آدرس پایه رله (HTTPS) شخصی است."
            },
            style = MaterialTheme.typography.bodySmall,
            color = if (aiProvider.iranAccessibleWithoutVpn) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.error
            }
        )

        if (!aiProvider.usesExternalApi) {
            Text(
                text = "مدل متن Gemini:",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                AiModelCatalog.SUPPORTED_MODELS.forEach { opt ->
                    FilterChip(
                        selected = aiPrimaryModel == opt.modelId,
                        onClick = { aiPrimaryModel = opt.modelId },
                        label = { Text(opt.titleFa) },
                        modifier = Modifier.testTag("settings_gemini_model_${opt.modelId}")
                    )
                }
            }

            Text(
                text = "عمق استدلال (Thinking Level):",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                AiThinkingLevel.entries.forEach { lvl ->
                    FilterChip(
                        selected = aiThinkingLevel == lvl,
                        onClick = { aiThinkingLevel = lvl },
                        label = { Text(lvl.faLabel) }
                    )
                }
            }

            OutlinedTextField(
                value = geminiApiBaseUrl,
                onValueChange = { geminiApiBaseUrl = it },
                label = { Text("آدرس پایه Gemini / رله شخصی (HTTPS)") },
                placeholder = { Text(BotSettings.DEFAULT_GEMINI_BASE_URL) },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("settings_gemini_base_url")
            )

            ProtectedSecretField(
                inputValue = geminiApiKeyInput,
                onInputChange = {
                    geminiApiKeyInput = it
                    if (it.isNotBlank()) clearGeminiKey = false
                },
                hasSavedValue = settings.geminiApiKey.isNotBlank(),
                savedMaskedDisplay = SecretMasker.maskToken(settings.geminiApiKey),
                isMarkedForDeletion = clearGeminiKey,
                onToggleDelete = { clearGeminiKey = !clearGeminiKey },
                label = "کلید اختصاصی Gemini API (اختیاری)",
                testTagName = "settings_gemini_key_input",
                extraHint = "در صورت وارد کردن کلید و آدرس رله، بدون Firebase از کلید اختصاصی استفاده می‌شود."
            )
        } else {
            val gatewayPresets = when (aiProvider) {
                AiProvider.GAPGPT -> GapGptModelCatalog.GAPGPT_BASE_URL_PRESETS
                AiProvider.IRANIAN_OPENAI -> GapGptModelCatalog.IRANIAN_GATEWAY_PRESETS
                else -> emptyList()
            }
            if (gatewayPresets.isNotEmpty()) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    gatewayPresets.forEach { preset ->
                        FilterChip(
                            selected = gapGptBaseUrl.trimEnd('/').equals(preset.baseUrl.trimEnd('/'), ignoreCase = true),
                            onClick = {
                                gapGptBaseUrl = preset.baseUrl
                                if (gapGptModel.isBlank()) gapGptModel = preset.defaultModel
                            },
                            label = { Text(preset.titleFa) }
                        )
                    }
                }
            }

            val presets = GapGptModelCatalog.modelsFor(aiProvider)
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                presets.forEach { opt ->
                    FilterChip(
                        selected = gapGptModel == opt.modelId,
                        onClick = { gapGptModel = opt.modelId },
                        label = { Text(opt.modelId) }
                    )
                }
            }

            OutlinedTextField(
                value = gapGptBaseUrl,
                onValueChange = { gapGptBaseUrl = it },
                label = { Text("آدرس پایه API / رله سفارشی (HTTPS Base URL)") },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("settings_external_ai_base_url")
            )
            OutlinedTextField(
                value = gapGptModel,
                onValueChange = { gapGptModel = it },
                label = { Text("نام دقیق مدل متن (مثلاً gpt-4o)") },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("settings_external_ai_model")
            )
            ProtectedSecretField(
                inputValue = gapGptApiKeyInput,
                onInputChange = {
                    gapGptApiKeyInput = it
                    if (it.isNotBlank()) clearGapGptKey = false
                },
                hasSavedValue = settings.gapGptApiKey.isNotBlank(),
                savedMaskedDisplay = SecretMasker.maskToken(settings.gapGptApiKey),
                isMarkedForDeletion = clearGapGptKey,
                onToggleDelete = { clearGapGptKey = !clearGapGptKey },
                label = "کلید API برای ${aiProvider.faLabel}",
                testTagName = "settings_external_ai_key_input"
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "پشتیبان آخر اختیاری (Gemini مستقیم / Firebase)",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "فقط اگر سرویس اصلی در دسترس نبود، در مرحله آخر به Gemini/Firebase برود. در صورت قطع کامل AI، پاسخ‌گوی امن قانون‌محور فعال است.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = allowForeignAiFailover,
                    onCheckedChange = { allowForeignAiFailover = it },
                    modifier = Modifier.testTag("settings_allow_foreign_failover_switch")
                )
            }
        }
    }
}
