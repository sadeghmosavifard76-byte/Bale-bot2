package com.example.ui.screens.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FolderSpecial
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.ai.KnowledgeMatcher
import com.example.data.local.FolderedKnowledgeEntry
import com.example.data.local.database.entities.KnowledgeFolderEntity

/**
 * Card 8 of 9: پایگاه دانش
 * Displays foldered Room Knowledge Base health, quick text training ingestion, and live KnowledgeMatcher query testing.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun KnowledgeBaseSettingsCard(
    folders: List<KnowledgeFolderEntity>,
    entries: List<FolderedKnowledgeEntry>,
    lastStatus: String,
    expanded: Boolean,
    onToggleExpand: () -> Unit,
    isBusy: Boolean,
    onIngestKnowledgeText: (String, String?) -> Unit
) {
    var quickNote by remember { mutableStateOf("") }
    var targetFolderId by remember { mutableStateOf<String?>(null) }
    var testQuery by remember { mutableStateOf("شرایط ارسال و گارانتی چرم چطوریه؟") }
    var feedback by remember { mutableStateOf<SettingsCardFeedback?>(null) }

    val activeEntries = remember(entries) { entries.filter { it.item.enabled } }
    val status = when {
        folders.isEmpty() -> SettingsHealthStatus.RED
        activeEntries.isEmpty() -> SettingsHealthStatus.YELLOW
        else -> SettingsHealthStatus.GREEN
    }
    val statusLabel = when {
        folders.isEmpty() -> "بدون پوشه"
        activeEntries.isEmpty() -> "بدون آموزش فعال"
        else -> "${activeEntries.size} دانش فعال"
    }
    val subtitle = "${folders.size} پوشه تخصصی • ${activeEntries.size} مورد فعال تزریق‌شونده به پرامپت فروشنده"

    SettingsCardFrame(
        cardId = "knowledge_base",
        title = "۸. پایگاه دانش پوشه‌بندی‌شده",
        subtitle = subtitle,
        icon = Icons.Default.FolderSpecial,
        status = status,
        statusLabel = statusLabel,
        expanded = expanded,
        onToggleExpand = onToggleExpand,
        isBusy = isBusy,
        feedback = feedback,
        saveButtonLabel = "ثبت آموزش",
        testButtonLabel = "تست تطبیق دانش",
        onSave = {
            if (quickNote.trim().isBlank()) {
                feedback = SettingsCardFeedback(false, "متن آموزش جدید را وارد کنید تا هوش مصنوعی آن را پوشه‌بندی و نسخه‌گذاری کند.")
            } else {
                onIngestKnowledgeText(quickNote.trim(), targetFolderId)
                quickNote = ""
                feedback = SettingsCardFeedback(true, "آموزش برای دسته‌بندی خودکار، ادغام تکراری‌ها و به‌روزرسانی نسخه ارسال شد.")
            }
        },
        onTest = {
            val matches = KnowledgeMatcher.selectRelevantFolderedItems(
                customerMessage = testQuery,
                intent = null,
                entries = activeEntries,
                maxItems = 3
            )
            feedback = if (matches.isEmpty()) {
                SettingsCardFeedback(
                    false,
                    "هیچ آیتم فعالی با پرسش نمونه تطبیق نداشت. یک آموزش جدید ثبت کنید یا از تب «هوش و محتوا ← آموزش ربات» پوشه‌ها را کامل کنید."
                )
            } else {
                val summary = matches.joinToString(" | ") { "[${it.folderName} v${it.item.version}] ${it.item.title}" }
                SettingsCardFeedback(true, "${matches.size} آیتم مرتبط پیدا شد و به پرامپت تزریق می‌شود: $summary")
            }
        }
    ) {
        if (lastStatus.isNotBlank()) {
            Surface(
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = lastStatus,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(10.dp)
                )
            }
        }

        if (folders.isNotEmpty()) {
            Text(
                text = "پوشه مقصد (خالی = تشخیص خودکار AI):",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                FilterChip(
                    selected = targetFolderId == null,
                    onClick = { targetFolderId = null },
                    label = { Text("خودکار AI") }
                )
                folders.forEach { folder ->
                    val count = activeEntries.count { it.item.folderId == folder.id }
                    FilterChip(
                        selected = targetFolderId == folder.id,
                        onClick = { targetFolderId = folder.id },
                        label = { Text("${folder.name} ($count)") }
                    )
                }
            }
        }

        OutlinedTextField(
            value = quickNote,
            onValueChange = { quickNote = it },
            label = { Text("آموزش سریع جدید برای ربات") },
            placeholder = { Text("مثلاً: ارسال سفارش‌های بالای ۳ میلیون تومان رایگان است و ۲۴ ساعته با تیپاکس ارسال می‌شود.") },
            minLines = 2,
            maxLines = 4,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("settings_kb_quick_note_input")
        )

        OutlinedTextField(
            value = testQuery,
            onValueChange = { testQuery = it },
            label = { Text("پرسش نمونه مشتری برای تست KnowledgeMatcher") },
            singleLine = true,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("settings_kb_test_query_input")
        )
    }
}
