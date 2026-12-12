package com.example.ui.screens.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.RecordVoiceOver
import androidx.compose.material3.MaterialTheme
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
import com.example.ai.TtsConfig
import com.example.ai.TtsProvider
import com.example.ai.VoiceDispatchLogEntry
import com.example.data.model.BotSettings
import com.example.ui.components.VoiceSettingsSection

/**
 * Card 3 of 9: صدا
 * Controls automatic Persian voice replies, unified TTS provider/model/speaker/speed, live preview, and dispatch log.
 */
@Composable
fun VoiceSettingsCard(
    settings: BotSettings,
    dynamicGeminiTtsModels: List<String>,
    isLoadingGeminiTtsModels: Boolean,
    voiceDispatchLogs: List<VoiceDispatchLogEntry>,
    expanded: Boolean,
    onToggleExpand: () -> Unit,
    isBusy: Boolean,
    onSaveSettings: (BotSettings, Boolean, Set<String>) -> Unit,
    onSaveDefaultTtsConfig: (TtsConfig) -> Unit,
    onRefreshGeminiTtsModels: () -> Unit,
    onPreviewTtsVoice: (TtsConfig, (Boolean, String) -> Unit) -> Unit
) {
    var autoVoiceReply by remember(settings.autoVoiceReplyEnabled) { mutableStateOf(settings.autoVoiceReplyEnabled) }
    var ttsDraft by remember(
        settings.ttsProvider,
        settings.ttsModel,
        settings.ttsVoiceName,
        settings.ttsStyleInstruction,
        settings.ttsSpeed,
        settings.ttsAllowFallback
    ) {
        mutableStateOf(TtsConfig.fromSettings(settings))
    }
    var feedback by remember { mutableStateOf<SettingsCardFeedback?>(null) }

    val missingRequiredKey = (ttsDraft.provider == TtsProvider.DIRECT_GEMINI && settings.geminiApiKey.isBlank()) ||
        (ttsDraft.provider == TtsProvider.OPENAI_COMPATIBLE && settings.gapGptApiKey.isBlank())
    val lastVoiceFailed = voiceDispatchLogs.firstOrNull()?.success == false

    val status = when {
        missingRequiredKey -> SettingsHealthStatus.RED
        !autoVoiceReply || lastVoiceFailed -> SettingsHealthStatus.YELLOW
        else -> SettingsHealthStatus.GREEN
    }
    val statusLabel = when {
        missingRequiredKey -> "بدون کلید صوت"
        !autoVoiceReply -> "خاموش"
        lastVoiceFailed -> "خطای اخیر"
        else -> "فعال"
    }
    val subtitle = "گوینده: ${ttsDraft.effectiveVoiceName()} • ${ttsDraft.provider.faLabel} • سرعت ${"%.2f".format(ttsDraft.effectiveSpeed())}x"

    SettingsCardFrame(
        cardId = "voice",
        title = "۳. صدا و گوینده فروشگاه",
        subtitle = subtitle,
        icon = Icons.Default.RecordVoiceOver,
        status = status,
        statusLabel = statusLabel,
        expanded = expanded,
        onToggleExpand = onToggleExpand,
        isBusy = isBusy,
        feedback = feedback,
        saveButtonLabel = "ذخیره صدا",
        testButtonLabel = "تست صدا",
        onSave = {
            onSaveDefaultTtsConfig(ttsDraft)
            val updated = settings.clearedSecretsCopyForPartialSave().copy(
                autoVoiceReplyEnabled = autoVoiceReply,
                ttsProvider = ttsDraft.provider.name,
                ttsModel = ttsDraft.effectiveModel(),
                ttsVoiceName = ttsDraft.effectiveVoiceName(),
                ttsStyleInstruction = ttsDraft.effectiveStyleInstruction(),
                ttsSpeed = ttsDraft.effectiveSpeed(),
                ttsAllowFallback = ttsDraft.allowFallback
            )
            onSaveSettings(updated, false, emptySet())
            feedback = SettingsCardFeedback(
                true,
                "گوینده پیش‌فرض (${ttsDraft.effectiveVoiceName()}) و وضعیت ویس خودکار ذخیره شد."
            )
        },
        onTest = {
            onPreviewTtsVoice(ttsDraft) { ok, msg ->
                feedback = SettingsCardFeedback(ok, msg)
            }
        }
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "ارسال خودکار ویس فارسی همراه پاسخ‌ها",
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f)
            )
            Switch(
                checked = autoVoiceReply,
                onCheckedChange = { autoVoiceReply = it },
                modifier = Modifier.testTag("settings_auto_voice_switch")
            )
        }

        VoiceSettingsSection(
            config = ttsDraft,
            onConfigChange = { ttsDraft = it },
            dynamicGeminiModels = dynamicGeminiTtsModels,
            isLoadingGeminiModels = isLoadingGeminiTtsModels,
            onRefreshGeminiModels = onRefreshGeminiTtsModels,
            onPreviewVoice = { cfg, cb ->
                onPreviewTtsVoice(cfg) { ok, msg ->
                    feedback = SettingsCardFeedback(ok, msg)
                    cb(ok, msg)
                }
            },
            onSaveDefaultVoice = { cfg ->
                ttsDraft = cfg
                onSaveDefaultTtsConfig(cfg)
                feedback = SettingsCardFeedback(true, "تنظیمات گوینده «${cfg.effectiveVoiceName()}» ذخیره شد.")
            },
            voiceDispatchLogs = voiceDispatchLogs
        )
    }
}
