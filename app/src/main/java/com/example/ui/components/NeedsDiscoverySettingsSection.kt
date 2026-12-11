package com.example.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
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
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.ai.NeedsDiscoverySettings
import com.example.ai.NeedsDiscoveryStep
import com.example.ai.NeedsQuestionTemplate

/**
 * Full settings dialog for Stage 6 Customer Needs Discovery:
 * - Enable/disable toggle
 * - Max questions before first recommendation (1, 2, or 3)
 * - Edit question text and 3..5 quick-reply button labels for all 5 steps (with automatic «چیز دیگه» preview)
 * - Reset to defaults button
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun NeedsDiscoverySettingsDialog(
    initial: NeedsDiscoverySettings,
    onDismiss: () -> Unit,
    onSave: (NeedsDiscoverySettings) -> Unit
) {
    var enabled by remember(initial) { mutableStateOf(initial.enabled) }
    var maxQuestions by remember(initial) { mutableIntStateOf(initial.effectiveMaxQuestions()) }

    val questionTexts = remember(initial) {
        mutableStateMapOf<NeedsDiscoveryStep, String>().apply {
            NeedsDiscoveryStep.orderedSteps.forEach { step ->
                put(step, initial.templateFor(step).questionTextFa)
            }
        }
    }
    val optionsRawTexts = remember(initial) {
        mutableStateMapOf<NeedsDiscoveryStep, String>().apply {
            NeedsDiscoveryStep.orderedSteps.forEach { step ->
                put(step, initial.templateFor(step).normalizedOptions().joinToString("، "))
            }
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.95f)
                .heightIn(max = 720.dp),
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.background,
            tonalElevation = 6.dp
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                // Header
                Surface(
                    color = MaterialTheme.colorScheme.surface,
                    tonalElevation = 2.dp
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Psychology,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary
                            )
                            Text(
                                text = "تنظیمات نیازسنجی هوشمند مشتری",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        IconButton(onClick = onDismiss) {
                            Icon(Icons.Default.Close, contentDescription = "بستن تنظیمات نیازسنجی")
                        }
                    }
                }

                // Body
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    // 1) Enable / Disable Toggle
                    Card(
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "نیازسنجی هوشمند قبل از پیشنهاد محصول",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = "ربات در هر پیام فقط یک سؤال با ۳ تا ۵ دکمه آماده + «چیز دیگه» می‌پرسد و موارد معلوم را تکرار نمی‌کند.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Spacer(Modifier.width(8.dp))
                            Switch(
                                checked = enabled,
                                onCheckedChange = { enabled = it },
                                modifier = Modifier.testTag("needs_discovery_enabled_switch")
                            )
                        }
                    }

                    // 2) Max Questions Before Recommendation (1..3)
                    Card(
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = "حداکثر تعداد سؤال قبل از اولین پیشنهاد",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "پس از رسیدن به این سقف، ربات بلافاصله ۲ تا ۳ محصول واقعی کاتالوگ + ۱ مکمل را با دلیل دقیق پیشنهاد می‌دهد.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                listOf(1, 2, 3).forEach { count ->
                                    FilterChip(
                                        selected = maxQuestions == count,
                                        onClick = { maxQuestions = count },
                                        label = { Text("حداکثر $count سؤال") },
                                        modifier = Modifier.testTag("needs_max_questions_$count")
                                    )
                                }
                            }
                        }
                    }

                    // 3) Editable Question Texts & Quick Buttons for all 5 Steps
                    Text(
                        text = "ویرایش متن سؤال‌ها و دکمه‌های آماده (۳ تا ۵ گزینه، با ویرگول جدا کنید)",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )

                    NeedsDiscoveryStep.orderedSteps.forEachIndexed { idx, step ->
                        val qVal = questionTexts[step].orEmpty()
                        val rawOpts = optionsRawTexts[step].orEmpty()
                        val previewList = parseOptionsInput(rawOpts)

                        Card(
                            shape = RoundedCornerShape(16.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = "${idx + 1}. ${step.titleFa}",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = step.shortHintFa,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                OutlinedTextField(
                                    value = qVal,
                                    onValueChange = { questionTexts[step] = it },
                                    label = { Text("متن سؤال") },
                                    minLines = 2,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("needs_q_text_${step.code}")
                                )
                                OutlinedTextField(
                                    value = rawOpts,
                                    onValueChange = { optionsRawTexts[step] = it },
                                    label = { Text("دکمه‌های آماده (۳ تا ۵ گزینه، با «،» جدا کنید)") },
                                    minLines = 2,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("needs_q_opts_${step.code}")
                                )
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    previewList.forEach { label ->
                                        Surface(
                                            shape = RoundedCornerShape(8.dp),
                                            color = MaterialTheme.colorScheme.secondaryContainer
                                        ) {
                                            Text(
                                                text = label,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                            )
                                        }
                                    }
                                    Surface(
                                        shape = RoundedCornerShape(8.dp),
                                        color = MaterialTheme.colorScheme.tertiaryContainer
                                    ) {
                                        Text(
                                            text = NeedsDiscoverySettings.OTHER_BUTTON_LABEL,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onTertiaryContainer,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }

                    OutlinedButton(
                        onClick = {
                            val defaults = NeedsDiscoverySettings()
                            enabled = defaults.enabled
                            maxQuestions = defaults.effectiveMaxQuestions()
                            NeedsDiscoveryStep.orderedSteps.forEach { step ->
                                val tpl = defaults.templateFor(step)
                                questionTexts[step] = tpl.questionTextFa
                                optionsRawTexts[step] = tpl.normalizedOptions().joinToString("، ")
                            }
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("needs_discovery_reset_defaults_btn")
                    ) {
                        Icon(Icons.Default.RestartAlt, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text("بازگردانی متن سؤال‌ها و دکمه‌ها به پیش‌فرض")
                    }
                    Spacer(Modifier.height(4.dp))
                }

                HorizontalDivider()
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End)
                ) {
                    TextButton(onClick = onDismiss) {
                        Text("انصراف")
                    }
                    Button(
                        onClick = {
                            val builtTemplates = NeedsDiscoveryStep.orderedSteps.map { step ->
                                val fallback = NeedsDiscoverySettings.defaultTemplateFor(step)
                                val parsedOpts = parseOptionsInput(optionsRawTexts[step].orEmpty())
                                NeedsQuestionTemplate(
                                    step = step,
                                    questionTextFa = questionTexts[step].orEmpty().trim().ifBlank { fallback.questionTextFa },
                                    quickOptions = if (parsedOpts.isEmpty()) fallback.quickOptions else parsedOpts
                                ).let { it.copy(quickOptions = it.normalizedOptions()) }
                            }
                            onSave(
                                NeedsDiscoverySettings(
                                    enabled = enabled,
                                    maxQuestionsBeforeRecommendation = maxQuestions.coerceIn(
                                        NeedsDiscoverySettings.MIN_QUESTIONS,
                                        NeedsDiscoverySettings.MAX_QUESTIONS
                                    ),
                                    questions = builtTemplates
                                )
                            )
                        },
                        modifier = Modifier.testTag("needs_discovery_save_btn")
                    ) {
                        Text("ذخیره تنظیمات")
                    }
                }
            }
        }
    }
}

private fun parseOptionsInput(raw: String): List<String> = raw
    .split("،", ",", "\n", "|")
    .map { it.trim() }
    .filter { it.isNotEmpty() }
    .distinct()
    .take(5)
