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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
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
import androidx.compose.ui.unit.dp
import com.example.data.local.database.entities.CustomerNeedProfileEntity
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private data class NeedFieldDisplayRow(
    val label: String,
    val value: String,
    val source: String,
    val updatedAt: Long
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CustomerNeedProfileCard(
    chatId: String,
    profile: CustomerNeedProfileEntity?,
    onSaveManualEdit: (
        recipient: String,
        consumerGender: String,
        ageGroup: String,
        productType: String,
        usage: String,
        priority: String,
        colorAndMatching: String,
        sizeAndFootWidth: String,
        carrySize: String,
        budget: String,
        neededBy: String
    ) -> Unit
) {
    var showEditDialog by remember { mutableStateOf(false) }

    val rows = remember(profile) {
        if (profile == null) emptyList() else listOf(
            NeedFieldDisplayRow("برای چه کسی", profile.recipient, profile.recipientSource, profile.recipientUpdatedAt),
            NeedFieldDisplayRow("جنسیت مصرف‌کننده", profile.consumerGender, profile.consumerGenderSource, profile.consumerGenderUpdatedAt),
            NeedFieldDisplayRow("رده سنی", profile.ageGroup, profile.ageGroupSource, profile.ageGroupUpdatedAt),
            NeedFieldDisplayRow("نوع محصول", profile.productType, profile.productTypeSource, profile.productTypeUpdatedAt),
            NeedFieldDisplayRow("کاربرد", profile.usage, profile.usageSource, profile.usageUpdatedAt),
            NeedFieldDisplayRow("اولویت", profile.priority, profile.prioritySource, profile.priorityUpdatedAt),
            NeedFieldDisplayRow("رنگ و ست", profile.colorAndMatching, profile.colorAndMatchingSource, profile.colorAndMatchingUpdatedAt),
            NeedFieldDisplayRow("سایز و پهنای پا", profile.sizeAndFootWidth, profile.sizeAndFootWidthSource, profile.sizeAndFootWidthUpdatedAt),
            NeedFieldDisplayRow("اندازه وسایل / لپ‌تاپ", profile.carrySize, profile.carrySizeSource, profile.carrySizeUpdatedAt),
            NeedFieldDisplayRow("بودجه", profile.budget, profile.budgetSource, profile.budgetUpdatedAt),
            NeedFieldDisplayRow("زمان نیاز", profile.neededBy, profile.neededBySource, profile.neededByUpdatedAt)
        ).filter { it.value.isNotBlank() }
    }

    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
        ),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("crm_need_profile_card_$chatId")
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Psychology,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = "پروفایل نیازسنجی مشتری (${rows.size}/۱۱)",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                TextButton(
                    onClick = { showEditDialog = true },
                    modifier = Modifier.testTag("crm_edit_need_profile_btn")
                ) {
                    Icon(Icons.Default.Edit, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("ویرایش", style = MaterialTheme.typography.labelMedium)
                }
            }

            if (profile != null && (profile.questionsAskedCount > 0 || profile.firstRecommendationSent || profile.browsingOnly)) {
                val statusBits = buildList {
                    if (profile.questionsAskedCount > 0) add("سؤال پرسیده‌شده: ${profile.questionsAskedCount}")
                    if (profile.firstRecommendationSent) add("پیشنهاد اولیه ارسال شد")
                    if (profile.browsingOnly) add("حالت عجله / مشاهده پرفروش‌ها")
                }
                Text(
                    text = statusBits.joinToString(" • "),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            if (rows.isEmpty()) {
                Text(
                    text = "هنوز اطلاعات نیازسنجی برای این مشتری ثبت نشده است. با ادامه گفتگو به‌صورت خودکار پر می‌شود یا می‌توانید دستی ثبت کنید.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    rows.forEach { row ->
                        val sourceLabel = CustomerNeedProfileEntity.sourceLabelFa(row.source)
                        val timeText = formatShortEpochTime(row.updatedAt)
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.surface
                        ) {
                            Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)) {
                                Text(
                                    text = "${row.label}: ${row.value}",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = if (timeText.isNotEmpty()) "$sourceLabel • $timeText" else sourceLabel,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showEditDialog) {
        EditCustomerNeedProfileDialog(
            initial = profile ?: CustomerNeedProfileEntity(chatId = chatId),
            onDismiss = { showEditDialog = false },
            onSave = { recipient, gender, age, prodType, usage, priority, color, size, carry, budget, neededBy ->
                onSaveManualEdit(recipient, gender, age, prodType, usage, priority, color, size, carry, budget, neededBy)
                showEditDialog = false
            }
        )
    }
}

@Composable
private fun EditCustomerNeedProfileDialog(
    initial: CustomerNeedProfileEntity,
    onDismiss: () -> Unit,
    onSave: (
        recipient: String,
        consumerGender: String,
        ageGroup: String,
        productType: String,
        usage: String,
        priority: String,
        colorAndMatching: String,
        sizeAndFootWidth: String,
        carrySize: String,
        budget: String,
        neededBy: String
    ) -> Unit
) {
    var recipient by remember(initial) { mutableStateOf(initial.recipient) }
    var consumerGender by remember(initial) { mutableStateOf(initial.consumerGender) }
    var ageGroup by remember(initial) { mutableStateOf(initial.ageGroup) }
    var productType by remember(initial) { mutableStateOf(initial.productType) }
    var usage by remember(initial) { mutableStateOf(initial.usage) }
    var priority by remember(initial) { mutableStateOf(initial.priority) }
    var colorAndMatching by remember(initial) { mutableStateOf(initial.colorAndMatching) }
    var sizeAndFootWidth by remember(initial) { mutableStateOf(initial.sizeAndFootWidth) }
    var carrySize by remember(initial) { mutableStateOf(initial.carrySize) }
    var budget by remember(initial) { mutableStateOf(initial.budget) }
    var neededBy by remember(initial) { mutableStateOf(initial.neededBy) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = "ویرایش پروفایل نیازسنجی مشتری",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 480.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "هر فیلدی که تغییر دهید با برچسب «ویرایش مدیر» و زمان ثبت ذخیره می‌شود و ربات دیگر آن را از مشتری نمی‌پرسد.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                NeedEditTextField("برای چه کسی (خودش / هدیه)", recipient, { recipient = it }, "need_edit_recipient")
                NeedEditTextField("جنسیت مصرف‌کننده (مردانه / زنانه / مشترک)", consumerGender, { consumerGender = it }, "need_edit_gender")
                NeedEditTextField("رده سنی (اختیاری)", ageGroup, { ageGroup = it }, "need_edit_age")
                NeedEditTextField("نوع محصول (مثلاً کیف دوشی، کفش مجلسی)", productType, { productType = it }, "need_edit_product_type")
                NeedEditTextField("کاربرد (روزمره، اداری، مجلسی، مهمانی، سفر، دانشگاه، اسپرت، هدیه)", usage, { usage = it }, "need_edit_usage")
                NeedEditTextField("اولویت (راحتی، رسمی بودن، دوام، سبکی، جاداری)", priority, { priority = it }, "need_edit_priority")
                NeedEditTextField("رنگ و ست", colorAndMatching, { colorAndMatching = it }, "need_edit_color")
                NeedEditTextField("سایز و پهنای پا (برای کفش)", sizeAndFootWidth, { sizeAndFootWidth = it }, "need_edit_size")
                NeedEditTextField("اندازه وسایل (مثلاً لپ‌تاپ ۱۵ اینچ، مدارک A4)", carrySize, { carrySize = it }, "need_edit_carry_size")
                NeedEditTextField("بودجه مدنظر", budget, { budget = it }, "need_edit_budget")
                NeedEditTextField("زمان نیاز (مثلاً فوری، هفته آینده)", neededBy, { neededBy = it }, "need_edit_needed_by")
                Spacer(Modifier.height(4.dp))
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onSave(
                        recipient, consumerGender, ageGroup, productType, usage, priority,
                        colorAndMatching, sizeAndFootWidth, carrySize, budget, neededBy
                    )
                },
                modifier = Modifier.testTag("crm_save_need_profile_btn")
            ) {
                Text("ذخیره در CRM")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("انصراف")
            }
        }
    )
}

@Composable
private fun NeedEditTextField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    tag: String
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label, style = MaterialTheme.typography.labelSmall) },
        singleLine = true,
        modifier = Modifier
            .fillMaxWidth()
            .testTag(tag)
    )
}

private fun formatShortEpochTime(epochMs: Long): String {
    if (epochMs <= 0L) return ""
    return runCatching {
        SimpleDateFormat("MM/dd HH:mm", Locale.US).format(Date(epochMs))
    }.getOrDefault("")
}
