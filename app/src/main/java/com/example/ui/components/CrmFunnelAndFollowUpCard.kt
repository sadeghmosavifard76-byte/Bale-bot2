package com.example.ui.components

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
import androidx.compose.material.icons.filled.Cake
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.LocalFireDepartment
import androidx.compose.material.icons.filled.NotificationsOff
import androidx.compose.material.icons.filled.ScheduleSend
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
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
import com.example.crm.JalaliCalendarUtil
import com.example.data.local.FinanceCrmFollowUpStore
import com.example.data.local.database.entities.CrmCustomerMetaEntity
import com.example.data.local.database.entities.FollowUpScheduleEntity
import kotlin.math.roundToInt

/**
 * Stage 8 Enriched CRM Profile & Automated Follow-Up Control Card inside CrmThreadDetailDialog:
 * - Sales funnel stage (مرحله قیف فروش)
 * - Lead hotness score (امتیاز داغی لید)
 * - Viewed products history (محصولات دیده‌شده)
 * - Manager notes (یادداشت مدیر)
 * - Customer birthday reminder permission (`birthdayOptIn`)
 * - Automated follow-up status + manual stop button («توقف پیگیری»)
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CrmFunnelAndFollowUpCard(
    chatId: String,
    crmMeta: CrmCustomerMetaEntity?,
    fallbackHotness: Int,
    followUpSchedule: FollowUpScheduleEntity?,
    onSaveCrmMeta: (funnelStage: String, hotnessScore: Int, managerNotes: String, birthdayOptIn: Boolean) -> Unit,
    onStopFollowUp: () -> Unit
) {
    var selectedStage by remember(chatId, crmMeta?.funnelStage) {
        mutableStateOf(crmMeta?.funnelStage ?: CrmCustomerMetaEntity.STAGE_NEW_LEAD)
    }
    var hotnessScore by remember(chatId, crmMeta?.hotnessScore, fallbackHotness) {
        mutableIntStateOf(crmMeta?.hotnessScore ?: fallbackHotness.coerceIn(0, 100))
    }
    var managerNotes by remember(chatId, crmMeta?.managerNotes) {
        mutableStateOf(crmMeta?.managerNotes.orEmpty())
    }
    var birthdayOptIn by remember(chatId, crmMeta?.birthdayOptIn) {
        mutableStateOf(crmMeta?.birthdayOptIn ?: false)
    }
    val viewedProducts = remember(crmMeta?.viewedProductsJson) {
        FinanceCrmFollowUpStore.parseStringListJson(crmMeta?.viewedProductsJson)
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("crm_funnel_meta_card"),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Icon(
                        Icons.Default.LocalFireDepartment,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = "قیف فروش، داغی لید و یادداشت مدیر",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold
                    )
                }
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer,
                    shape = RoundedCornerShape(99.dp)
                ) {
                    Text(
                        text = CrmCustomerMetaEntity.hotnessLabelFa(hotnessScore),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                    )
                }
            }

            // Sales Funnel Stage chips
            Text(
                text = "مرحله قیف فروش:",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                CrmCustomerMetaEntity.ALL_STAGES.forEach { stage ->
                    FilterChip(
                        selected = selectedStage == stage,
                        onClick = { selectedStage = stage },
                        label = {
                            Text(
                                text = CrmCustomerMetaEntity.stageLabelFa(stage),
                                style = MaterialTheme.typography.labelSmall
                            )
                        },
                        modifier = Modifier.testTag("crm_funnel_stage_${stage.lowercase()}")
                    )
                }
            }

            // Hotness slider
            Column {
                Text(
                    text = "امتیاز داغی لید: $hotnessScore از ۱۰۰",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Slider(
                    value = hotnessScore.toFloat(),
                    onValueChange = { hotnessScore = it.roundToInt().coerceIn(0, 100) },
                    valueRange = 0f..100f,
                    modifier = Modifier.testTag("crm_hotness_slider")
                )
            }

            // Viewed products
            if (viewedProducts.isNotEmpty()) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Icon(
                        Icons.Default.Visibility,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = "محصولات دیده‌شده (${viewedProducts.size}):",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                }
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    viewedProducts.forEach { prod ->
                        Surface(
                            color = MaterialTheme.colorScheme.secondaryContainer,
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Text(
                                text = "👜 $prod",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                    }
                }
            }

            // Manager notes
            OutlinedTextField(
                value = managerNotes,
                onValueChange = { managerNotes = it },
                label = { Text("یادداشت خصوصی مدیر") },
                placeholder = { Text("مثلاً: دنبال کیف اداری عسلی برای هفته آینده، حساس به کیفیت دوخت…") },
                minLines = 2,
                maxLines = 4,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("crm_manager_notes_input"),
                shape = RoundedCornerShape(12.dp)
            )

            // Birthday permission toggle
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        Icons.Default.Cake,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.tertiary,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = "اجازه ارسال پیام تبریک تولد شمسی",
                        style = MaterialTheme.typography.bodySmall
                    )
                }
                Switch(
                    checked = birthdayOptIn,
                    onCheckedChange = { birthdayOptIn = it },
                    modifier = Modifier.testTag("crm_birthday_opt_in_switch")
                )
            }

            Button(
                onClick = { onSaveCrmMeta(selectedStage, hotnessScore, managerNotes, birthdayOptIn) },
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .testTag("crm_save_meta_btn")
            ) {
                Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("ذخیره مرحله قیف و یادداشت مدیر")
            }

            // Automated Follow-up status & manual stop control
            if (followUpSchedule != null) {
                HorizontalDivider()
                val isActive = followUpSchedule.status == FollowUpScheduleEntity.STATUS_ACTIVE
                Surface(
                    color = if (isActive) {
                        MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.55f)
                    } else {
                        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
                    },
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                Icons.Default.ScheduleSend,
                                contentDescription = null,
                                tint = if (isActive) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = "پیگیری خودکار: ${FollowUpScheduleEntity.statusLabelFa(followUpSchedule.status)} (ارسال‌شده: ${followUpSchedule.sentCount})",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        if (isActive && followUpSchedule.nextDueEpochMs > 0L) {
                            Text(
                                text = "یادآوری بعدی: ${JalaliCalendarUtil.formatJalaliDateTime(followUpSchedule.nextDueEpochMs)}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Button(
                                onClick = onStopFollowUp,
                                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .testTag("crm_stop_followup_btn")
                            ) {
                                Icon(Icons.Default.NotificationsOff, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("توقف دستی پیگیری خودکار")
                            }
                        }
                    }
                }
            }
        }
    }
}
