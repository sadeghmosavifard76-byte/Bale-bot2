package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.RecordVoiceOver
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.ai.TtsCatalog
import com.example.ai.TtsConfig
import com.example.ai.TtsProvider
import com.example.ai.VoiceDispatchLogEntry
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Unified «صدا» (Voice & Speaker) settings UI used in both the Settings hub and BotSettingsDialog.
 * Covers:
 * - Provider selector (Firebase AI Logic, Direct Gemini API Key, GapGPT/OpenAI)
 * - Model selector (dynamic Gemini ListModels + OpenAI gpt-4o-mini-tts / tts-1)
 * - Full speaker catalog (30 Gemini Prebuilt Voices / 11 OpenAI Voices) with search
 * - Style instruction input (default: «فارسی معیار، گرم، مطمئن، با سرعت طبیعی؛ یک فروشنده حرفه‌ای چرم»)
 * - Speed slider (0.75x .. 1.35x)
 * - Optional «اجازه سرویس پشتیبان» switch (default OFF)
 * - «پیش‌نمایش» button using fixed Persian leather price sentence
 * - «ذخیره به‌عنوان گوینده پیش‌فرض» button
 * - Live panel telemetry log (provider, model, voiceName, format, status)
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun VoiceSettingsSection(
    config: TtsConfig,
    onConfigChange: (TtsConfig) -> Unit,
    dynamicGeminiModels: List<String> = emptyList(),
    isLoadingGeminiModels: Boolean = false,
    onRefreshGeminiModels: () -> Unit = {},
    onPreviewVoice: (TtsConfig, (Boolean, String) -> Unit) -> Unit = { _, _ -> },
    onSaveDefaultVoice: (TtsConfig) -> Unit = {},
    voiceDispatchLogs: List<VoiceDispatchLogEntry> = emptyList(),
    showSaveDefaultButton: Boolean = true,
    showDispatchLog: Boolean = true
) {
    var voiceSearchQuery by remember { mutableStateOf("") }
    var showAllGeminiVoices by remember(config.provider) { mutableStateOf(false) }
    var previewStatus by remember { mutableStateOf<Pair<Boolean, String>?>(null) }
    var isPreviewBusy by remember { mutableStateOf(false) }

    val availableModels = remember(config.provider, dynamicGeminiModels) {
        TtsCatalog.modelsFor(config.provider, dynamicGeminiModels)
    }
    val allVoices = remember(config.provider) {
        TtsCatalog.voicesFor(config.provider)
    }
    val filteredVoices = remember(allVoices, voiceSearchQuery) {
        val q = voiceSearchQuery.trim()
        if (q.isEmpty()) {
            allVoices
        } else {
            allVoices.filter {
                it.voiceId.contains(q, ignoreCase = true) ||
                    it.titleFa.contains(q, ignoreCase = true) ||
                    it.toneFa.contains(q, ignoreCase = true)
            }
        }
    }
    val selectedVoiceOption = remember(allVoices, config.voiceName) {
        allVoices.firstOrNull { it.voiceId.equals(config.effectiveVoiceName(), ignoreCase = true) }
            ?: allVoices.first()
    }

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // Active speaker summary banner
        Surface(
            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
            shape = RoundedCornerShape(14.dp),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.25f)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier.padding(12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.RecordVoiceOver,
                    contentDescription = "گوینده فعال",
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(22.dp)
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "گوینده قفل‌شده: ${selectedVoiceOption.titleFa}",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "${config.provider.faLabel} • مدل: ${config.effectiveModel()} • سرعت: ${"%.2f".format(config.effectiveSpeed())}x",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        // 1) Provider selector
        Text(
            text = "۱. سرویس‌دهنده تولید صدا (TTS):",
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold
        )
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            TtsProvider.entries.forEach { providerOption ->
                FilterChip(
                    selected = config.provider == providerOption,
                    onClick = {
                        if (config.provider != providerOption) {
                            previewStatus = null
                            val sameFamily = config.provider.isGeminiFamily == providerOption.isGeminiFamily
                            onConfigChange(
                                config.copy(
                                    provider = providerOption,
                                    model = TtsCatalog.defaultModelFor(providerOption),
                                    voiceName = if (sameFamily) {
                                        config.effectiveVoiceName()
                                    } else {
                                        TtsCatalog.defaultVoiceFor(providerOption)
                                    }
                                )
                            )
                        }
                    },
                    label = { Text(providerOption.faLabel, style = MaterialTheme.typography.labelSmall) },
                    modifier = Modifier.testTag("tts_provider_chip_${providerOption.name.lowercase()}")
                )
            }
        }
        Text(
            text = "در حالت محلی (بدون ورود با گوگل)، در صورت انتخاب Firebase صدا به‌طور خودکار به رله Gemini یا GapGPT هدایت می‌شود.",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        // 2) Model selector + ListModels refresh for Gemini
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "۲. مدل صوتی:",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold
            )
            if (config.provider.isGeminiFamily) {
                TextButton(
                    onClick = onRefreshGeminiModels,
                    enabled = !isLoadingGeminiModels,
                    modifier = Modifier.testTag("tts_refresh_models_btn")
                ) {
                    if (isLoadingGeminiModels) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(14.dp),
                            strokeWidth = 2.dp
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Default.Refresh,
                            contentDescription = "دریافت مدل‌های Gemini از ListModels",
                            modifier = Modifier.size(16.dp)
                        )
                    }
                    Spacer(Modifier.width(4.dp))
                    Text("بروزرسانی (ListModels)", style = MaterialTheme.typography.labelSmall)
                }
            }
        }
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            availableModels.forEach { modelOpt ->
                FilterChip(
                    selected = config.effectiveModel().equals(modelOpt.modelId, ignoreCase = true),
                    onClick = {
                        previewStatus = null
                        onConfigChange(config.copy(model = modelOpt.modelId))
                    },
                    label = { Text(modelOpt.titleFa, style = MaterialTheme.typography.labelSmall) },
                    modifier = Modifier.testTag("tts_model_chip_${modelOpt.modelId}")
                )
            }
        }

        // 3) Speaker catalog (30 Gemini / 11 OpenAI)
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = if (config.provider.isGeminiFamily) {
                    "۳. انتخاب گوینده (${allVoices.size} صدای رسمی Gemini):"
                } else {
                    "۳. انتخاب گوینده (${allVoices.size} صدای OpenAI):"
                },
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold
            )
            if (config.provider.isGeminiFamily && voiceSearchQuery.isBlank()) {
                TextButton(
                    onClick = { showAllGeminiVoices = !showAllGeminiVoices },
                    modifier = Modifier.testTag("tts_toggle_all_voices_btn")
                ) {
                    Text(
                        text = if (showAllGeminiVoices) "نمایش خلاصه" else "نمایش همه ۳۰ صدا",
                        style = MaterialTheme.typography.labelSmall
                    )
                }
            }
        }

        if (config.provider.isGeminiFamily) {
            OutlinedTextField(
                value = voiceSearchQuery,
                onValueChange = { voiceSearchQuery = it },
                placeholder = { Text("جستجوی نام گوینده (مثلاً Kore، Aoede، Sulafat…)") },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, modifier = Modifier.size(18.dp)) },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("tts_voice_search_input")
            )
        }

        val displayedVoices = remember(filteredVoices, showAllGeminiVoices, voiceSearchQuery, config.voiceName, config.provider) {
            if (!config.provider.isGeminiFamily || showAllGeminiVoices || voiceSearchQuery.isNotBlank()) {
                filteredVoices
            } else {
                val base = filteredVoices.take(10).toMutableList()
                val activeId = config.effectiveVoiceName()
                if (base.none { it.voiceId.equals(activeId, ignoreCase = true) }) {
                    filteredVoices.firstOrNull { it.voiceId.equals(activeId, ignoreCase = true) }?.let {
                        base.add(0, it)
                    }
                }
                base
            }
        }

        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            displayedVoices.forEach { voiceOpt ->
                val isSelected = config.effectiveVoiceName().equals(voiceOpt.voiceId, ignoreCase = true)
                FilterChip(
                    selected = isSelected,
                    onClick = {
                        previewStatus = null
                        onConfigChange(config.copy(voiceName = voiceOpt.voiceId))
                    },
                    label = {
                        Text(
                            text = voiceOpt.voiceId,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal
                        )
                    },
                    modifier = Modifier.testTag("tts_voice_chip_${voiceOpt.voiceId.lowercase()}")
                )
            }
        }
        Text(
            text = "ویژگی صدای انتخابی (${selectedVoiceOption.titleFa}): ${selectedVoiceOption.toneFa}",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        // 4) Style instruction
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "۴. دستور لحن گوینده:",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold
            )
            TextButton(
                onClick = {
                    onConfigChange(config.copy(styleInstruction = TtsCatalog.DEFAULT_STYLE_INSTRUCTION))
                },
                modifier = Modifier.testTag("tts_reset_style_btn")
            ) {
                Icon(Icons.Default.RestartAlt, contentDescription = "بازگردانی لحن پیش‌فرض", modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("لحن پیش‌فرض", style = MaterialTheme.typography.labelSmall)
            }
        }
        OutlinedTextField(
            value = config.styleInstruction,
            onValueChange = { onConfigChange(config.copy(styleInstruction = it)) },
            label = { Text("دستورالعمل لحن و شخصیت فروشنده") },
            placeholder = { Text(TtsCatalog.DEFAULT_STYLE_INSTRUCTION) },
            minLines = 2,
            maxLines = 4,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("tts_style_instruction_input")
        )

        // 5) Speed slider
        val displaySpeed = ((config.effectiveSpeed() * 20f).roundToInt() / 20f)
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "۵. سرعت خوانش:",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = "${"%.2f".format(displaySpeed)}x — ${TtsCatalog.speedHintFa(displaySpeed)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            Slider(
                value = displaySpeed,
                onValueChange = { raw ->
                    val snapped = ((raw * 20f).roundToInt() / 20f)
                        .coerceIn(TtsCatalog.MIN_SPEED, TtsCatalog.MAX_SPEED)
                    onConfigChange(config.copy(speed = snapped))
                },
                valueRange = TtsCatalog.MIN_SPEED..TtsCatalog.MAX_SPEED,
                steps = 11,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("tts_speed_slider")
            )
        }

        // 6) Optional fallback switch (default OFF)
        Surface(
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(
                    modifier = Modifier.weight(1f).padding(end = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = "اجازه سرویس پشتیبان (اختیاری)",
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = if (config.allowFallback) {
                            "فعال: در صورت خطای مدل یا سرویس اصلی، به‌طور خودکار مدل/سرویس پشتیبان امتحان می‌شود."
                        } else {
                            "خاموش (توصیه‌شده): صدای گوینده ثابت می‌ماند؛ در صورت خطای سرویس صوتی فقط متن ارسال و خطا ثبت می‌شود."
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = config.allowFallback,
                    onCheckedChange = { onConfigChange(config.copy(allowFallback = it)) },
                    modifier = Modifier.testTag("tts_allow_fallback_switch")
                )
            }
        }

        // 7) Preview box + Preview & Save Default actions
        Surface(
            color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.35f),
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = "جمله ثابت تست صدا:",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary
                )
                Text(
                    text = "«${TtsCatalog.PREVIEW_SENTENCE_FA}»",
                    style = MaterialTheme.typography.bodySmall
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilledTonalButton(
                        onClick = {
                            isPreviewBusy = true
                            previewStatus = null
                            onPreviewVoice(config) { ok, msg ->
                                isPreviewBusy = false
                                previewStatus = ok to msg
                            }
                        },
                        enabled = !isPreviewBusy,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("tts_preview_btn")
                    ) {
                        if (isPreviewBusy) {
                            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                        } else {
                            Icon(Icons.Default.PlayArrow, contentDescription = "پیش‌نمایش صدا", modifier = Modifier.size(18.dp))
                        }
                        Spacer(Modifier.width(4.dp))
                        Text("پیش‌نمایش", maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }

                    if (showSaveDefaultButton) {
                        Button(
                            onClick = { onSaveDefaultVoice(config) },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .weight(1.3f)
                                .heightIn(min = 48.dp)
                                .testTag("save_default_tts_voice_btn")
                        ) {
                            Icon(Icons.Default.Save, contentDescription = "ذخیره گوینده پیش‌فرض", modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(
                                text = "ذخیره به‌عنوان گوینده پیش‌فرض",
                                style = MaterialTheme.typography.labelMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
                previewStatus?.let { (ok, msg) ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = if (ok) Icons.Default.CheckCircle else Icons.Default.ErrorOutline,
                            contentDescription = null,
                            tint = if (ok) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = msg,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (ok) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
                        )
                    }
                }
            }
        }

        // 8) Voice dispatch telemetry & error log in panel
        if (showDispatchLog) {
            HorizontalDivider()
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.GraphicEq,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp)
                )
                Text(
                    text = "گزارش ارسال و خطاهای صوتی (provider / model / voiceName):",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold
                )
            }
            if (voiceDispatchLogs.isEmpty()) {
                Text(
                    text = "هنوز پیام صوتی یا پیش‌نمایشی ثبت نشده است. با زدن دکمه «پیش‌نمایش» گزارش زنده اینجا نمایش داده می‌شود.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                val timeFmt = remember { SimpleDateFormat("HH:mm:ss", Locale.US) }
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    voiceDispatchLogs.take(8).forEach { entry ->
                        Card(
                            shape = RoundedCornerShape(10.dp),
                            colors = CardDefaults.cardColors(
                                containerColor = if (entry.success) {
                                    MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
                                } else {
                                    MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.45f)
                                }
                            ),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "${entry.voiceName} • ${entry.model} (${entry.provider})",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = if (entry.success) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Text(
                                        text = "${timeFmt.format(Date(entry.timestampEpochMs))} • ${entry.format}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Text(
                                    text = entry.detailFa,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
