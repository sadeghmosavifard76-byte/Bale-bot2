package com.example.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Cake
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.ScheduleSend
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.crm.FollowUpSettings
import kotlin.math.roundToInt

/**
 * Settings dialog for Stage 8:
 * - Automated Follow-Up chain (enable/disable, max reminder count 1..7, editable 7 intervals in minutes)
 * - Jalali Birthday Reminder (enable/disable, days-before window 0..14)
 */
@Composable
fun FollowUpSettingsDialog(
    initial: FollowUpSettings,
    onDismiss: () -> Unit,
    onSave: (FollowUpSettings) -> Unit
) {
    var followUpEnabled by remember { mutableStateOf(initial.enabled) }
    var maxReminders by remember { mutableIntStateOf(initial.effectiveMaxReminders()) }
    val intervalInputs = remember {
        mutableStateListOf<String>().apply {
            addAll(initial.effectiveIntervalsMinutes().map { it.toString() })
        }
    }
    var birthdayEnabled by remember { mutableStateOf(initial.birthdayReminderEnabled) }
    var birthdayDaysBefore by remember { mutableIntStateOf(initial.effectiveBirthdayDaysBefore()) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Default.ScheduleSend, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Text("تنظیمات پیگیری خودکار و یادآور تولد", fontWeight = FontWeight.Bold)
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // Automated Follow-Up toggle
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("پیگیری خودکار هوشمند (WorkManager)", fontWeight = FontWeight.Bold)
                        Text(
                            "ارسال پیام‌های غیرتکراری و صادقانه با عبور از OutboundGuard تا زمان پاسخ یا خرید مشتری.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = followUpEnabled,
                        onCheckedChange = { followUpEnabled = it },
                        modifier = Modifier.testTag("followup_enabled_switch")
                    )
                }

                if (followUpEnabled) {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = "حداکثر تعداد یادآوری: $maxReminders مرحله",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold
                            )
                            Slider(
                                value = maxReminders.toFloat(),
                                onValueChange = { maxReminders = it.roundToInt().coerceIn(1, 7) },
                                valueRange = 1f..7f,
                                steps = 5,
                                modifier = Modifier.testTag("followup_max_count_slider")
                            )

                            Text(
                                text = "فواصل زمانی هر مرحله (بر حسب دقیقه):",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                            for (i in 0 until maxReminders) {
                                val minutesVal = intervalInputs[i].toLongOrNull()
                                    ?: FollowUpSettings.DEFAULT_INTERVALS_MINUTES[i]
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text(
                                        text = "مرحله ${i + 1}",
                                        style = MaterialTheme.typography.labelMedium,
                                        modifier = Modifier.width(56.dp)
                                    )
                                    OutlinedTextField(
                                        value = intervalInputs[i],
                                        onValueChange = { raw ->
                                            intervalInputs[i] = raw.filter { it.isDigit() }.take(5)
                                        },
                                        singleLine = true,
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                        suffix = { Text("دقیقه") },
                                        modifier = Modifier
                                            .weight(1f)
                                            .testTag("followup_interval_input_$i")
                                    )
                                    Text(
                                        text = FollowUpSettings.formatMinutesFa(minutesVal.coerceAtLeast(1L)),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.width(64.dp)
                                    )
                                }
                            }

                            OutlinedButton(
                                onClick = {
                                    maxReminders = FollowUpSettings.DEFAULT_MAX_REMINDERS
                                    FollowUpSettings.DEFAULT_INTERVALS_MINUTES.forEachIndexed { idx, minVal ->
                                        intervalInputs[idx] = minVal.toString()
                                    }
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .testTag("followup_reset_defaults_btn")
                            ) {
                                Icon(Icons.Default.RestartAlt, contentDescription = null)
                                Spacer(Modifier.width(6.dp))
                                Text("بازگردانی به پیش‌فرض (۵د، ۳۰د، ۳س، ۱ر، ۲ر، ۴ر، ۷ر)")
                            }
                        }
                    }
                }

                HorizontalDivider()

                // Jalali Birthday Reminder section
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(Icons.Default.Cake, contentDescription = null, tint = MaterialTheme.colorScheme.tertiary)
                        Column {
                            Text("یادآور و تبریک تولد شمسی", fontWeight = FontWeight.Bold)
                            Text(
                                "فقط برای مشتریانی که تاریخ تولد و اجازه ارسال پیام داده‌اند.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    Switch(
                        checked = birthdayEnabled,
                        onCheckedChange = { birthdayEnabled = it },
                        modifier = Modifier.testTag("birthday_reminder_switch")
                    )
                }

                if (birthdayEnabled) {
                    Column {
                        Text(
                            text = if (birthdayDaysBefore == 0) {
                                "زمان ارسال: دقیقاً در روز تولد"
                            } else {
                                "زمان ارسال: $birthdayDaysBefore روز قبل از تولد شمسی"
                            },
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.tertiary
                        )
                        Slider(
                            value = birthdayDaysBefore.toFloat(),
                            onValueChange = { birthdayDaysBefore = it.roundToInt().coerceIn(0, 14) },
                            valueRange = 0f..14f,
                            steps = 13,
                            modifier = Modifier.testTag("birthday_days_before_slider")
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val parsedIntervals = intervalInputs.mapIndexed { idx, s ->
                        s.toLongOrNull()?.coerceIn(
                            FollowUpSettings.MIN_INTERVAL_MINUTES,
                            FollowUpSettings.MAX_INTERVAL_MINUTES
                        ) ?: FollowUpSettings.DEFAULT_INTERVALS_MINUTES[idx]
                    }
                    onSave(
                        FollowUpSettings(
                            enabled = followUpEnabled,
                            maxReminders = maxReminders,
                            intervalsMinutes = parsedIntervals,
                            birthdayReminderEnabled = birthdayEnabled,
                            birthdayDaysBefore = birthdayDaysBefore
                        )
                    )
                },
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("save_followup_settings_btn")
            ) {
                Text("ذخیره تنظیمات")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("انصراف")
            }
        }
    )
}
