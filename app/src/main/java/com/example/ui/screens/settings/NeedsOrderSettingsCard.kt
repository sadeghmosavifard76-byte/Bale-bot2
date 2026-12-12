package com.example.ui.screens.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AssignmentTurnedIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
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
import com.example.ai.NeedsDiscoverySettings
import com.example.ai.NeedsDiscoveryStep
import com.example.ai.NeedsQuestionTemplate
import com.example.data.model.BotSettings
import kotlin.math.roundToInt

/**
 * Card 6 of 9: نیازسنجی و ثبت سفارش
 * Configures Needs Discovery (enabled, max questions, editable prompts), smart catalog photo replies, and inline order buttons.
 */
@Composable
fun NeedsOrderSettingsCard(
    settings: BotSettings,
    productsCount: Int,
    expanded: Boolean,
    onToggleExpand: () -> Unit,
    isBusy: Boolean,
    onSaveSettings: (BotSettings, Boolean, Set<String>) -> Unit,
    onSaveNeedsDiscoverySettings: (NeedsDiscoverySettings) -> Unit
) {
    val initialNeeds = remember(
        settings.needsDiscoveryEnabled,
        settings.needsDiscoveryMaxQuestions,
        settings.needsDiscoveryQuestionsJson
    ) {
        NeedsDiscoverySettings.fromSettings(settings)
    }

    var needsEnabled by remember(initialNeeds) { mutableStateOf(initialNeeds.enabled) }
    var maxQuestions by remember(initialNeeds) { mutableIntStateOf(initialNeeds.effectiveMaxQuestions()) }
    var smartPhotoReply by remember(settings.smartCatalogPhotoReplyEnabled) {
        mutableStateOf(settings.smartCatalogPhotoReplyEnabled)
    }
    var inlineButtons by remember(settings.inlineButtonsEnabled) {
        mutableStateOf(settings.inlineButtonsEnabled)
    }
    val questionTexts = remember(initialNeeds) {
        mutableStateMapOf<NeedsDiscoveryStep, String>().apply {
            NeedsDiscoveryStep.orderedSteps.forEach { step ->
                put(step, initialNeeds.templateFor(step).questionTextFa)
            }
        }
    }
    var feedback by remember { mutableStateOf<SettingsCardFeedback?>(null) }

    val status = when {
        productsCount == 0 -> SettingsHealthStatus.RED
        !needsEnabled || !inlineButtons -> SettingsHealthStatus.YELLOW
        else -> SettingsHealthStatus.GREEN
    }
    val statusLabel = when {
        productsCount == 0 -> "کاتالوگ خالی"
        !needsEnabled -> "نیازسنجی خاموش"
        else -> "حداکثر $maxQuestions سؤال"
    }
    val subtitle = "نیازسنجی ${if (needsEnabled) "فعال ($maxQuestions سؤال)" else "خاموش"} • دکمه شیشه‌ای ${if (inlineButtons) "روشن" else "خاموش"} • $productsCount محصول"

    fun buildNeedsConfig(): NeedsDiscoverySettings = NeedsDiscoverySettings(
        enabled = needsEnabled,
        maxQuestionsBeforeRecommendation = maxQuestions,
        questions = NeedsDiscoveryStep.orderedSteps.map { step ->
            val orig = initialNeeds.templateFor(step)
            NeedsQuestionTemplate(
                step = step,
                questionTextFa = questionTexts[step].orEmpty().trim().ifBlank { orig.questionTextFa },
                quickOptions = orig.quickOptions
            )
        }
    )

    SettingsCardFrame(
        cardId = "needs_order",
        title = "۶. نیازسنجی و ثبت سفارش",
        subtitle = subtitle,
        icon = Icons.Default.AssignmentTurnedIn,
        status = status,
        statusLabel = statusLabel,
        expanded = expanded,
        onToggleExpand = onToggleExpand,
        isBusy = isBusy,
        feedback = feedback,
        saveButtonLabel = "ذخیره نیازسنجی",
        testButtonLabel = "تست جریان سفارش",
        onSave = {
            val cfg = buildNeedsConfig()
            onSaveNeedsDiscoverySettings(cfg)
            val updated = settings.clearedSecretsCopyForPartialSave().copy(
                needsDiscoveryEnabled = cfg.enabled,
                needsDiscoveryMaxQuestions = cfg.effectiveMaxQuestions(),
                needsDiscoveryQuestionsJson = cfg.toQuestionsJson(),
                smartCatalogPhotoReplyEnabled = smartPhotoReply,
                inlineButtonsEnabled = inlineButtons
            )
            onSaveSettings(updated, false, emptySet())
            feedback = SettingsCardFeedback(true, "تنظیمات نیازسنجی، دکمه‌های شیشه‌ای و ارسال عکس محصول ذخیره شد.")
        },
        onTest = {
            val cfg = buildNeedsConfig()
            val firstQuestion = cfg.templateFor(NeedsDiscoveryStep.PRODUCT_RECIPIENT).questionTextFa
            feedback = if (productsCount == 0) {
                SettingsCardFeedback(false, "کاتالوگ محصولی ندارد؛ ابتدا حداقل چند محصول اضافه کنید تا پیشنهاد هوشمند کار کند.")
            } else {
                SettingsCardFeedback(
                    true,
                    "جریان سفارش آماده است ($productsCount محصول). سؤال اول نیازسنجی: «${firstQuestion.take(70)}»"
                )
            }
        }
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "نیازسنجی هوشمند قبل از پیشنهاد محصول",
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f)
            )
            Switch(
                checked = needsEnabled,
                onCheckedChange = { needsEnabled = it },
                modifier = Modifier.testTag("settings_needs_enabled_switch")
            )
        }

        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = "حداکثر تعداد سؤالات نیازسنجی پیش از پیشنهاد: $maxQuestions سؤال",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold
            )
            Slider(
                value = maxQuestions.toFloat(),
                onValueChange = { maxQuestions = it.roundToInt().coerceIn(NeedsDiscoverySettings.MIN_QUESTIONS, NeedsDiscoverySettings.MAX_QUESTIONS) },
                valueRange = NeedsDiscoverySettings.MIN_QUESTIONS.toFloat()..NeedsDiscoverySettings.MAX_QUESTIONS.toFloat(),
                steps = (NeedsDiscoverySettings.MAX_QUESTIONS - NeedsDiscoverySettings.MIN_QUESTIONS - 1).coerceAtLeast(0),
                modifier = Modifier.testTag("settings_needs_max_questions_slider")
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "ارسال خودکار عکس محصول هنگام پیشنهاد",
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.weight(1f)
            )
            Switch(
                checked = smartPhotoReply,
                onCheckedChange = { smartPhotoReply = it },
                modifier = Modifier.testTag("settings_smart_photo_switch")
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "دکمه‌های شیشه‌ای ثبت سفارش، سایز و پرداخت",
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.weight(1f)
            )
            Switch(
                checked = inlineButtons,
                onCheckedChange = { inlineButtons = it },
                modifier = Modifier.testTag("settings_inline_buttons_switch")
            )
        }

        Text(
            text = "متن سؤالات کلیدی نیازسنجی:",
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Bold
        )
        NeedsDiscoveryStep.orderedSteps.take(3).forEach { step ->
            OutlinedTextField(
                value = questionTexts[step].orEmpty(),
                onValueChange = { questionTexts[step] = it },
                label = { Text(step.titleFa) },
                minLines = 1,
                maxLines = 2,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("settings_needs_q_${step.code}")
            )
        }
    }
}
