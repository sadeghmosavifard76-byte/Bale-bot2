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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.CloudSync
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.DriveFileMove
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.crm.JalaliCalendarUtil
import com.example.data.local.FolderedKnowledgeEntry
import com.example.data.local.KnowledgeItemSyncRecord
import com.example.data.local.KnowledgeSyncStatus
import com.example.data.local.database.entities.KnowledgeFolderEntity
import com.example.ui.theme.atelierColors

/**
 * Stage 9 UI: «آموزش ربات — پایگاه دانش پوشه‌بندی‌شده»
 * Supports text & voice-to-text manager training, AI folder auto-classification, custom folder creation,
 * version & Jalali date badges, plus view/edit/move/toggle/delete and Bale bot server sync.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun FolderedKnowledgeSection(
    folders: List<KnowledgeFolderEntity>,
    entries: List<FolderedKnowledgeEntry>,
    lastStatus: String,
    isRecordingVoice: Boolean,
    isBusy: Boolean,
    onIngestText: (String, String?) -> Unit,
    onStartVoiceTraining: () -> Unit,
    onStopVoiceTraining: (String?) -> Unit,
    onCancelVoiceTraining: () -> Unit,
    onCreateFolder: (String) -> Unit,
    onEditItem: (String, String, String, String, String) -> Unit,
    onMoveItem: (String, String) -> Unit,
    onToggleItem: (String, Boolean) -> Unit,
    onDeleteItem: (String) -> Unit,
    syncStatuses: Map<String, KnowledgeItemSyncRecord> = emptyMap(),
    pendingSyncCount: Int = 0,
    onSyncAllToServer: () -> Unit = {}
) {
    var selectedFilterFolderId by remember { mutableStateOf<String?>(null) }
    var targetFolderForNew by remember { mutableStateOf<String?>(null) }
    var trainingInput by remember { mutableStateOf("") }
    var showNewFolderDialog by remember { mutableStateOf(false) }
    var editingEntry by remember { mutableStateOf<FolderedKnowledgeEntry?>(null) }
    var movingEntry by remember { mutableStateOf<FolderedKnowledgeEntry?>(null) }

    val visibleEntries = remember(entries, selectedFilterFolderId) {
        if (selectedFilterFolderId == null) entries
        else entries.filter { it.item.folderId == selectedFilterFolderId }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("foldered_knowledge_section"),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Training composer card (Text + Voice)
        Card(
            shape = RoundedCornerShape(18.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "آموزش ربات (پایگاه دانش پوشه‌بندی‌شده)",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold
                    )
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        FilledTonalButton(
                            onClick = onSyncAllToServer,
                            enabled = !isBusy,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("kb_sync_all_btn")
                        ) {
                            Icon(Icons.Default.CloudSync, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(
                                if (pendingSyncCount > 0) "ارسال همه ($pendingSyncCount در انتظار)"
                                else "ارسال همه"
                            )
                        }
                        TextButton(
                            onClick = { showNewFolderDialog = true },
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("kb_create_folder_btn")
                        ) {
                            Icon(Icons.Default.CreateNewFolder, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("پوشه جدید")
                        }
                    }
                }

                OutlinedTextField(
                    value = trainingInput,
                    onValueChange = { trainingInput = it },
                    label = { Text("متن آموزش جدید (قانون، قیمت، ارسال، گارانتی، نگهداری چرم…)") },
                    minLines = 2,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("kb_training_input")
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = {
                            val clean = trainingInput.trim()
                            if (clean.isNotBlank()) {
                                onIngestText(clean, targetFolderForNew)
                                trainingInput = ""
                            }
                        },
                        enabled = trainingInput.trim().length >= 4 && !isBusy,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("kb_submit_text_btn")
                    ) {
                        Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("ثبت و دسته‌بندی با AI")
                    }

                    if (isRecordingVoice) {
                        FilledTonalButton(
                            onClick = { onStopVoiceTraining(targetFolderForNew) },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.testTag("kb_stop_voice_btn")
                        ) {
                            Icon(Icons.Default.Stop, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("توقف و تبدیل ویس")
                        }
                        TextButton(onClick = onCancelVoiceTraining) { Text("لغو") }
                    } else {
                        OutlinedButton(
                            onClick = onStartVoiceTraining,
                            enabled = !isBusy,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.testTag("kb_start_voice_btn")
                        ) {
                            Icon(Icons.Default.Mic, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("آموزش صوتی")
                        }
                    }
                }

                if (lastStatus.isNotBlank()) {
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.6f),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = lastStatus,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
                        )
                    }
                }
            }
        }

        // Folder filter chips
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            FilterChip(
                selected = selectedFilterFolderId == null,
                onClick = {
                    selectedFilterFolderId = null
                    targetFolderForNew = null
                },
                label = { Text("همه پوشه‌ها (${entries.size})") }
            )
            folders.forEach { folder ->
                val count = entries.count { it.item.folderId == folder.id }
                FilterChip(
                    selected = selectedFilterFolderId == folder.id,
                    onClick = {
                        selectedFilterFolderId = folder.id
                        targetFolderForNew = folder.id
                    },
                    leadingIcon = {
                        Icon(Icons.Default.Folder, contentDescription = null, modifier = Modifier.size(15.dp))
                    },
                    label = { Text("${folder.name} ($count)", style = MaterialTheme.typography.labelSmall) }
                )
            }
        }

        // Items list
        if (visibleEntries.isEmpty()) {
            Surface(
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = "هنوز آموزشی در این پوشه ثبت نشده است. متن یا ویس آموزش را بالا وارد کنید تا خودکار دسته‌بندی و نسخه‌بندی شود.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(16.dp)
                )
            }
        } else {
            visibleEntries.forEach { entry ->
                val item = entry.item
                val jalali = remember(item.updatedAtEpochMs) {
                    JalaliCalendarUtil.epochMsToJalali(item.updatedAtEpochMs).format()
                }
                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    val syncRecord = syncStatuses[item.id]
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(
                                    text = item.title,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold
                                )
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Text(
                                        text = "پوشه: ${entry.folderName} • نسخه v${item.version} • $jalali",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                    KnowledgeSyncStatusPill(
                                        record = syncRecord,
                                        testTag = "kb_sync_status_${item.id}"
                                    )
                                }
                            }
                            Switch(
                                checked = item.enabled,
                                onCheckedChange = { onToggleItem(item.id, it) }
                            )
                        }
                        if (syncRecord?.status == KnowledgeSyncStatus.ERROR && syncRecord.lastErrorFa.isNotBlank()) {
                            Text(
                                text = syncRecord.lastErrorFa,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.error
                            )
                        }
                        Text(
                            text = item.content,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End
                        ) {
                            IconButton(onClick = { editingEntry = entry }) {
                                Icon(Icons.Default.Edit, contentDescription = "ویرایش آموزش", modifier = Modifier.size(18.dp))
                            }
                            IconButton(onClick = { movingEntry = entry }) {
                                Icon(Icons.Default.DriveFileMove, contentDescription = "جابه‌جایی پوشه", modifier = Modifier.size(18.dp))
                            }
                            IconButton(onClick = { onDeleteItem(item.id) }) {
                                Icon(
                                    Icons.Default.DeleteOutline,
                                    contentDescription = "حذف آموزش",
                                    tint = MaterialTheme.colorScheme.error,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showNewFolderDialog) {
        var folderName by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showNewFolderDialog = false },
            title = { Text("ساخت پوشه دانش جدید") },
            text = {
                OutlinedTextField(
                    value = folderName,
                    onValueChange = { folderName = it },
                    label = { Text("نام پوشه (مثلاً خرید عمده یا سفارشی‌دوزی)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (folderName.trim().isNotBlank()) {
                            onCreateFolder(folderName.trim())
                            showNewFolderDialog = false
                        }
                    }
                ) { Text("ساخت") }
            },
            dismissButton = {
                TextButton(onClick = { showNewFolderDialog = false }) { Text("بستن") }
            }
        )
    }

    editingEntry?.let { entry ->
        var title by remember(entry) { mutableStateOf(entry.item.title) }
        var content by remember(entry) { mutableStateOf(entry.item.content) }
        var keywords by remember(entry) { mutableStateOf(entry.item.keywords) }
        AlertDialog(
            onDismissRequest = { editingEntry = null },
            title = { Text("ویرایش آموزش (نسخه جدید v${entry.item.version + 1})") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = title,
                        onValueChange = { title = it },
                        label = { Text("عنوان") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = content,
                        onValueChange = { content = it },
                        label = { Text("متن آموزش") },
                        minLines = 3,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = keywords,
                        onValueChange = { keywords = it },
                        label = { Text("کلمات کلیدی (با کاما)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        onEditItem(entry.item.id, title, content, entry.item.folderId, keywords)
                        editingEntry = null
                    }
                ) { Text("ذخیره نسخه جدید") }
            },
            dismissButton = {
                TextButton(onClick = { editingEntry = null }) { Text("انصراف") }
            }
        )
    }

    movingEntry?.let { entry ->
        AlertDialog(
            onDismissRequest = { movingEntry = null },
            title = { Text("انتقال «${entry.item.title}» به پوشه دیگر") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    folders.forEach { folder ->
                        OutlinedButton(
                            onClick = {
                                onMoveItem(entry.item.id, folder.id)
                                movingEntry = null
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(folder.name)
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { movingEntry = null }) { Text("بستن") }
            }
        )
    }
}

@Composable
fun KnowledgeSyncStatusPill(
    record: KnowledgeItemSyncRecord?,
    testTag: String = ""
) {
    val status = record?.status ?: KnowledgeSyncStatus.PENDING
    val atelier = MaterialTheme.atelierColors
    val (bgColor, fgColor, icon) = when (status) {
        KnowledgeSyncStatus.SENT -> Triple(
            atelier.success.copy(alpha = 0.14f),
            atelier.success,
            Icons.Default.CloudDone
        )
        KnowledgeSyncStatus.PENDING -> Triple(
            MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.7f),
            MaterialTheme.colorScheme.onTertiaryContainer,
            Icons.Default.Schedule
        )
        KnowledgeSyncStatus.ERROR -> Triple(
            MaterialTheme.colorScheme.errorContainer,
            MaterialTheme.colorScheme.error,
            Icons.Default.ErrorOutline
        )
    }

    Surface(
        color = bgColor,
        shape = RoundedCornerShape(99.dp),
        modifier = if (testTag.isNotBlank()) Modifier.testTag(testTag) else Modifier
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = status.faLabel,
                tint = fgColor,
                modifier = Modifier.size(13.dp)
            )
            Text(
                text = status.faLabel,
                style = MaterialTheme.typography.labelSmall,
                color = fgColor,
                fontWeight = FontWeight.Bold
            )
        }
    }
}
