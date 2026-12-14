package com.example.ui.screens.settings

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Keyboard
import androidx.compose.material.icons.filled.RestartAlt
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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.remote.PersistentKeyboardAction
import com.example.data.remote.PersistentKeyboardButtonConfig
import com.example.data.remote.PersistentKeyboardConfig

/**
 * Stage 11: Settings editor + live Bale-style preview for the persistent bottom ReplyKeyboardMarkup.
 * Hosted inside Card 1 («اتصال ربات بله»).
 */
@Composable
fun PersistentKeyboardEditorSection(
    config: PersistentKeyboardConfig,
    onConfigChange: (PersistentKeyboardConfig) -> Unit,
    modifier: Modifier = Modifier
) {
    var previewVoiceEnabled by remember { mutableStateOf(true) }
    var showButtonEditor by remember { mutableStateOf(false) }

    val sortedButtons = remember(config.buttons) {
        config.buttons.sortedWith(compareBy<PersistentKeyboardButtonConfig> { it.row }.thenBy { it.order })
    }
    val previewRows = remember(config, previewVoiceEnabled) {
        config.buildRows(voiceEnabled = previewVoiceEnabled)
    }

    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = modifier
            .fillMaxWidth()
            .testTag("settings_persistent_kb_section")
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Header + master switch
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Keyboard,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp)
                    )
                    Column {
                        Text(
                            text = "کیبورد پایین ثابت بله (ReplyKeyboard)",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "بدون مینی‌اپ • بعد از /start نمایش داده می‌شود و فقط هنگام تغییر به‌روز می‌شود.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Switch(
                    checked = config.enabled,
                    onCheckedChange = { onConfigChange(config.copy(enabled = it)) },
                    modifier = Modifier.testTag("settings_persistent_kb_master_switch")
                )
            }

            // Live Bale-style preview
            Surface(
                color = MaterialTheme.colorScheme.surface,
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("settings_persistent_kb_preview")
            ) {
                Column(
                    modifier = Modifier.padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "پیش‌نمایش ظاهر کیبورد در بله",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            FilterChip(
                                selected = previewVoiceEnabled,
                                onClick = { previewVoiceEnabled = true },
                                label = { Text("صدای فعال", style = MaterialTheme.typography.labelSmall) },
                                modifier = Modifier.testTag("settings_kb_preview_voice_on")
                            )
                            FilterChip(
                                selected = !previewVoiceEnabled,
                                onClick = { previewVoiceEnabled = false },
                                label = { Text("صدای خاموش", style = MaterialTheme.typography.labelSmall) },
                                modifier = Modifier.testTag("settings_kb_preview_voice_off")
                            )
                        }
                    }

                    if (!config.enabled || previewRows.isEmpty()) {
                        Text(
                            text = "کیبورد پایین غیرفعال است یا هیچ دکمه‌ای روشن نیست.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 10.dp)
                        )
                    } else {
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.65f),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(8.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                previewRows.forEach { rowLabels ->
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        rowLabels.forEach { label ->
                                            Surface(
                                                color = MaterialTheme.colorScheme.surface,
                                                shape = RoundedCornerShape(8.dp),
                                                tonalElevation = 1.dp,
                                                border = BorderStroke(
                                                    width = 0.75.dp,
                                                    color = MaterialTheme.colorScheme.outlineVariant
                                                ),
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .height(40.dp)
                                            ) {
                                                Row(
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .padding(horizontal = 6.dp),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.Center
                                                ) {
                                                    Text(
                                                        text = label,
                                                        style = MaterialTheme.typography.labelSmall,
                                                        fontWeight = FontWeight.Medium,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis,
                                                        textAlign = TextAlign.Center
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Expand/collapse button editor + Reset to defaults
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = { showButtonEditor = !showButtonEditor },
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("settings_kb_toggle_editor_btn"),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Text(if (showButtonEditor) "بستن ویرایش دکمه‌ها" else "ویرایش متن، ترتیب و دکمه‌ها (${sortedButtons.count { it.enabled }}/${sortedButtons.size})")
                }
                OutlinedButton(
                    onClick = { onConfigChange(PersistentKeyboardConfig()) },
                    modifier = Modifier
                        .height(48.dp)
                        .testTag("settings_kb_reset_defaults_btn"),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.RestartAlt,
                        contentDescription = "بازگشت به پیش‌فرض",
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(4.dp))
                    Text("پیش‌فرض")
                }
            }

            if (showButtonEditor) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    sortedButtons.forEachIndexed { index, button ->
                        PersistentKeyboardButtonRowEditor(
                            button = button,
                            canMoveUp = index > 0,
                            canMoveDown = index < sortedButtons.lastIndex,
                            onMoveUp = { onConfigChange(config.moveButton(button.action, -1)) },
                            onMoveDown = { onConfigChange(config.moveButton(button.action, +1)) },
                            onToggleEnabled = { checked ->
                                onConfigChange(config.updateButton(button.action) { it.copy(enabled = checked) })
                            },
                            onChangeRow = { newRow ->
                                onConfigChange(config.updateButton(button.action) { it.copy(row = newRow) })
                            },
                            onLabelChange = { newText ->
                                onConfigChange(config.updateButton(button.action) { it.copy(labelFa = newText) })
                            },
                            onSecondaryLabelChange = { newText ->
                                onConfigChange(
                                    config.updateButton(button.action) { it.copy(secondaryLabelFa = newText) }
                                )
                            }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PersistentKeyboardButtonRowEditor(
    button: PersistentKeyboardButtonConfig,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onToggleEnabled: (Boolean) -> Unit,
    onChangeRow: (Int) -> Unit,
    onLabelChange: (String) -> Unit,
    onSecondaryLabelChange: (String) -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("settings_kb_btn_card_${button.action.id}")
    ) {
        Column(
            modifier = Modifier.padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "${button.action.defaultLabelFa} (ردیف ${button.row + 1})",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = button.action.descriptionFa,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = onMoveUp,
                        enabled = canMoveUp,
                        modifier = Modifier.testTag("settings_kb_btn_up_${button.action.id}")
                    ) {
                        Icon(
                            imageVector = Icons.Default.ArrowUpward,
                            contentDescription = "انتقال به بالا"
                        )
                    }
                    IconButton(
                        onClick = onMoveDown,
                        enabled = canMoveDown,
                        modifier = Modifier.testTag("settings_kb_btn_down_${button.action.id}")
                    ) {
                        Icon(
                            imageVector = Icons.Default.ArrowDownward,
                            contentDescription = "انتقال به پایین"
                        )
                    }
                    Switch(
                        checked = button.enabled,
                        onCheckedChange = onToggleEnabled,
                        modifier = Modifier.testTag("settings_kb_btn_switch_${button.action.id}")
                    )
                }
            }

            // Row selector (ردیف ۱ تا ۴)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "ردیف:",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                for (rowIdx in 0..3) {
                    FilterChip(
                        selected = button.row == rowIdx,
                        onClick = { onChangeRow(rowIdx) },
                        label = { Text("${rowIdx + 1}", style = MaterialTheme.typography.labelSmall) },
                        modifier = Modifier.testTag("settings_kb_btn_row_${button.action.id}_$rowIdx")
                    )
                }
            }

            OutlinedTextField(
                value = button.labelFa,
                onValueChange = onLabelChange,
                label = {
                    Text(
                        if (button.action == PersistentKeyboardAction.VOICE_TOGGLE) {
                            "متن دکمه هنگام فعال بودن ویس"
                        } else {
                            "متن دکمه"
                        }
                    )
                },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("settings_kb_btn_label_${button.action.id}")
            )

            if (button.action == PersistentKeyboardAction.VOICE_TOGGLE) {
                OutlinedTextField(
                    value = button.secondaryLabelFa,
                    onValueChange = onSecondaryLabelChange,
                    label = { Text("متن دکمه هنگام خاموش بودن ویس") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("settings_kb_btn_secondary_label_${button.action.id}")
                )
            }
        }
    }
}
