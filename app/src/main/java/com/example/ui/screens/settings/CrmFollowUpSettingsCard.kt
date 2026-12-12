package com.example.ui.screens.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ScheduleSend
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.crm.FollowUpSettings
import com.example.data.model.BotSettings
import kotlin.math.roundToInt

/**
 * Card 7 of 9: CRM و پیگیری خودکار
 * Configures automated WorkManager follow-up chain (up to 7 reminders + editable intervals) and Jalali birthday reminders.
 */
@Composable
fun CrmFollowUpSettingsCard(
    settings: BotSettings,
    activeFollowUpCount: Int,
    pendingFinancialCount: Int,
    expanded: Boolean,
    onToggleExpand: () -> Unit,
    isBusy: Boolean,
    onSaveFollowUpSettings: (FollowUpSettings) -> Unit
) {
    val initial = remember(
        settings.followUpEnabled,
        settings.followUpMaxCount,
        settings.followUpIntervalsMinutesCsv,
        settings.birthdayReminderEnabled,
        settings.birthdayReminderDaysBefore
    ) {
        FollowUpSettings.fromSettings(settings)
    }

    var followUpEnabled by remember(initial) { mutableStateOf(initial.enabled) }
    var maxReminders by remember(initial) { mutableIntStateOf(initial.effectiveMaxReminders()) }
    var intervalsCsv by remember(initial) { mutableStateOf(initial.toIntervalsCsv()) }
    var birthdayEnabled by remember(initial) { mutableStateOf(initial.birthdayReminderEnabled) }
    var birthdayDaysBefore by remember(initial) { mutableIntStateOf(initial.effectiveBirthdayDaysBefore()) }
    var feedback by remember { mutableStateOf<SettingsCardFeedback?>(null) }

    val parsedIntervals = remember(intervalsCsv) { FollowUpSettings.parseIntervalsCsv(intervalsCsv) }

    val status = when {
        !followUpEnabled && !birthdayEnabled -> SettingsHealthStatus.YELLOW
        pendingFinancialCount > 0 && !followUpEnabled -> SettingsHealthStatus.YELLOW
        else -> SettingsHealthStatus.GREEN
    }
    val statusLabel = when {
        followUpEnabled -> "تا $maxReminders یادآوری"
        birthdayEnabled -> "فقط تولد"
        else -> "خاموش"
    }
    val subtitle = "$activeFollowUpCount صف پیگیری فعال • $pendingFinancialCount پرونده مالی باز • یادآور تولد ${if (birthdayEnabled) "روشن" else "خاموش"}"

    fun buildConfig(): FollowUpSettings = FollowUpSettings(
        enabled = followUpEnabled,
        maxReminders = maxReminders,
        intervalsMinutes = FollowUpSettings.parseIntervalsCsv(intervalsCsv),
        birthdayReminderEnabled = birthdayEnabled,
        birthdayDaysBefore = birthdayDaysBefore
    )

    SettingsCardFrame(
        cardId = "crm_followup",
        title = "۷. CRM و پیگیری خودکار",
        subtitle = subtitle,
        icon = Icons.Default.ScheduleSend,
        status = status,
        statusLabel = statusLabel,
        expanded = expanded,
        onToggleExpand = onToggleExpand,
        isBusy = isBusy,
        feedback = feedback,
        saveButtonLabel = "ذخیره پیگیری",
        testButtonLabel = "تست زمان‌بندی",
        onSave = {
            val cfg = buildConfig()
            intervalsCsv = cfg.toIntervalsCsv()
            onSaveFollowUpSettings(cfg)
            feedback = SettingsCardFeedback(
                true,
                "زنجیره پیگیری (${cfg.effectiveMaxReminders()} مرحله با WorkManager) و یادآور تولد شمسی ذخیره شد."
            )
        },
        onTest = {
            val cfg = buildConfig()
            val humanSchedule = cfg.effectiveIntervalsMinutes()
                .take(cfg.effectiveMaxReminders())
                .joinToString(" ← ") { FollowUpSettings.formatMinutesFa(it) }
            feedback = SettingsCardFeedback(
                true,
                "برنامه زمان‌بندی معتبر است ($activeFollowUpCount مشتری در صف): $humanSchedule"
            )
        }
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "پیگیری خودکار مشتریان بی‌پاسخ (WorkManager)",
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f)
            )
            Switch(
                checked = followUpEnabled,
                onCheckedChange = { followUpEnabled = it },
                modifier = Modifier.testTag("settings_followup_enabled_switch")
            )
        }

        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = "حداکثر تعداد یادآوری‌ها: $maxReminders پیام (توقف فوری با پاسخ یا خرید)",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold
            )
            Slider(
                value = maxReminders.toFloat(),
                onValueChange = { maxReminders = it.roundToInt().coerceIn(FollowUpSettings.MIN_REMINDERS, FollowUpSettings.MAX_REMINDERS) },
                valueRange = FollowUpSettings.MIN_REMINDERS.toFloat()..FollowUpSettings.MAX_REMINDERS.toFloat(),
                steps = FollowUpSettings.MAX_REMINDERS - FollowUpSettings.MIN_REMINDERS - 1,
                modifier = Modifier.testTag("settings_followup_max_slider")
            )
        }

        OutlinedTextField(
            value = intervalsCsv,
            onValueChange = { intervalsCsv = it },
            label = { Text("فواصل زمانی به دقیقه (جدا شده با ویرگول)") },
            placeholder = { Text("5,30,180,1440,2880,5760,10080") },
            singleLine = true,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("settings_followup_intervals_input")
        )

        Surface(
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
            shape = RoundedCornerShape(10.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(
                text = "پیش‌نمایش فواصل: ${parsedIntervals.take(maxReminders).joinToString(" • ") { FollowUpSettings.formatMinutesFa(it) }}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(10.dp)
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "یادآور تولد شمسی با رضایت مشتری",
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f)
            )
            Switch(
                checked = birthdayEnabled,
                onCheckedChange = { birthdayEnabled = it },
                modifier = Modifier.testTag("settings_birthday_enabled_switch")
            )
        }

        if (birthdayEnabled) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = "ارسال پیام تبریک و پیشنهاد هدیه: $birthdayDaysBefore روز قبل از تولد",
                    style = MaterialTheme.typography.labelMedium
                )
                Slider(
                    value = birthdayDaysBefore.toFloat(),
                    onValueChange = {
                        birthdayDaysBefore = it.roundToInt().coerceIn(
                            FollowUpSettings.MIN_BIRTHDAY_DAYS_BEFORE,
                            FollowUpSettings.MAX_BIRTHDAY_DAYS_BEFORE
                        )
                    },
                    valueRange = FollowUpSettings.MIN_BIRTHDAY_DAYS_BEFORE.toFloat()..FollowUpSettings.MAX_BIRTHDAY_DAYS_BEFORE.toFloat(),
                    modifier = Modifier.testTag("settings_birthday_days_slider")
                )
            }
        }
    }
}
