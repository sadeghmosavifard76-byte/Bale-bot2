package com.example.ui.screens

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.MovieFilter
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.R
import android.graphics.Bitmap
import com.example.data.local.FolderedKnowledgeEntry
import com.example.data.local.database.entities.KnowledgeFolderEntity
import com.example.data.model.AiTrainingItem
import com.example.data.model.AutoReplyRule
import com.example.data.model.BotContact
import com.example.data.model.BotSettings
import com.example.data.model.ContentDraft
import com.example.data.model.CrmCustomerThread
import com.example.data.model.LeatherProduct
import com.example.data.model.MessageTemplate
import com.example.studio.PostTemplate
import com.example.studio.PostTone
import com.example.ui.AiChatMessage
import com.example.ui.AiStreamState
import com.example.ui.StudioImageState
import com.example.ui.StudioPostState
import com.example.ui.components.AtelierEmptyState
import com.example.ui.components.AtelierPrimaryButton
import com.example.ui.components.FolderedKnowledgeSection
import com.example.ui.components.HeroBanner
import com.example.ui.components.leatherStitchBorder

/**
 * Tab 4 — Intelligence & Content Hub:
 * 0: AI Consultant + AI Knowledge Training
 * 1: Auto-Replies, 5 Bazoyar Control Switches & Simulator
 * 2: Message Templates (Room table: message_templates)
 * 3: Content Studio (AI Post + Poster + Drafts)
 */
@Composable
fun IntelligenceHubScreen(
    shopName: String,
    botSettings: BotSettings = BotSettings(),
    isLiveAutoResponderActive: Boolean = false,
    onToggleLiveAutoResponder: (Boolean) -> Unit = {},
    onUpdateAutoReplyToggles: (Boolean?, Boolean?, Boolean?, Boolean?) -> Unit = { _, _, _, _ -> },
    messages: List<AiChatMessage>,
    streamState: AiStreamState,
    contacts: List<BotContact>,
    crmThreads: List<CrmCustomerThread>,
    products: List<LeatherProduct>,
    trainingItems: List<AiTrainingItem>,
    rules: List<AutoReplyRule>,
    templates: List<MessageTemplate>,
    contentDrafts: List<ContentDraft>,
    studioPostState: StudioPostState,
    studioImageState: StudioImageState,
    isBusy: Boolean,
    onSendPrompt: (String, Uri?) -> Unit,
    onExpandResponse: (AiChatMessage) -> Unit,
    onRunSellerCoaching: () -> Unit,
    onSpeakAdvice: (String) -> Unit,
    onSendVoiceAdviceToBale: (String, String, String, String) -> Unit,
    onSendTextWithPhotoToBale: (String, String, String, String, LeatherProduct?, Uri?) -> Unit,
    onSaveAsAutoReply: (String, String, String) -> Unit,
    onSaveTrainingItem: (AiTrainingItem) -> Unit,
    onToggleTrainingItem: (String, Boolean) -> Unit,
    onDeleteTrainingItem: (String) -> Unit,
    onClearChat: () -> Unit,
    onSaveRule: (AutoReplyRule) -> Unit,
    onToggleRule: (String, Boolean) -> Unit,
    onDeleteRule: (String) -> Unit,
    onTestMessage: (String) -> AutoReplyRule?,
    onSaveTemplate: (MessageTemplate) -> Unit,
    onDeleteTemplate: (String) -> Unit,
    onGenerateStudioPost: (PostTemplate, PostTone, String, LeatherProduct?) -> Unit,
    onGenerateStudioImage: (String, String) -> Unit,
    onClearStudioImage: () -> Unit,
    onSaveContentDraft: (ContentDraft) -> Unit,
    onDeleteContentDraft: (String) -> Unit,
    onReportAiContent: (String) -> Unit,
    onPublishStudioToBale: (String, String, String, Boolean, Boolean, Bitmap?, String) -> Unit,
    playingAudioKey: String? = null,
    knowledgeFolders: List<KnowledgeFolderEntity> = emptyList(),
    folderedKnowledgeEntries: List<FolderedKnowledgeEntry> = emptyList(),
    knowledgeLastStatus: String = "",
    isRecordingKnowledgeVoice: Boolean = false,
    onIngestKnowledgeText: (String, String?) -> Unit = { _, _ -> },
    onStartKnowledgeVoice: () -> Unit = {},
    onStopKnowledgeVoice: (String?) -> Unit = {},
    onCancelKnowledgeVoice: () -> Unit = {},
    onCreateKnowledgeFolder: (String) -> Unit = {},
    onEditKnowledgeItem: (String, String, String, String, String) -> Unit = { _, _, _, _, _ -> },
    onMoveKnowledgeItem: (String, String) -> Unit = { _, _ -> },
    onToggleKnowledgeItem: (String, Boolean) -> Unit = { _, _ -> },
    onDeleteKnowledgeItem: (String) -> Unit = {}
) {
    var selectedSubTab by rememberSaveable { mutableIntStateOf(0) }

    BackHandler(enabled = selectedSubTab != 0) {
        selectedSubTab = 0
    }

    Column(modifier = Modifier.fillMaxSize()) {
        LazyRow(
            modifier = Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            item {
                FilterChip(
                    selected = selectedSubTab == 0,
                    onClick = { selectedSubTab = 0 },
                    label = { Text(stringResource(R.string.intel_tab_ai)) },
                    leadingIcon = { Icon(Icons.Default.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp)) },
                    modifier = Modifier.testTag("intel_subtab_ai")
                )
            }
            item {
                FilterChip(
                    selected = selectedSubTab == 1,
                    onClick = { selectedSubTab = 1 },
                    label = { Text("${stringResource(R.string.intel_tab_autoreply)} (${rules.size})") },
                    leadingIcon = { Icon(Icons.Default.Bolt, contentDescription = null, modifier = Modifier.size(16.dp)) },
                    modifier = Modifier.testTag("intel_subtab_autoreply")
                )
            }
            item {
                FilterChip(
                    selected = selectedSubTab == 2,
                    onClick = { selectedSubTab = 2 },
                    label = { Text("${stringResource(R.string.intel_tab_templates)} (${templates.size})") },
                    leadingIcon = { Icon(Icons.Default.Description, contentDescription = null, modifier = Modifier.size(16.dp)) },
                    modifier = Modifier.testTag("intel_subtab_templates")
                )
            }
            item {
                FilterChip(
                    selected = selectedSubTab == 3,
                    onClick = { selectedSubTab = 3 },
                    label = { Text(stringResource(R.string.intel_tab_studio)) },
                    leadingIcon = { Icon(Icons.Default.MovieFilter, contentDescription = null, modifier = Modifier.size(16.dp)) },
                    modifier = Modifier.testTag("intel_subtab_studio")
                )
            }
            item {
                FilterChip(
                    selected = selectedSubTab == 4,
                    onClick = { selectedSubTab = 4 },
                    label = { Text("آموزش ربات (${folderedKnowledgeEntries.size})") },
                    leadingIcon = { Icon(Icons.Default.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp)) },
                    modifier = Modifier.testTag("intel_subtab_knowledge")
                )
            }
        }

        Box(modifier = Modifier.weight(1f).fillMaxSize()) {
            when (selectedSubTab) {
                0 -> AiConsultantScreen(
                    messages = messages,
                    streamState = streamState,
                    contacts = contacts,
                    crmThreads = crmThreads,
                    products = products,
                    trainingItems = trainingItems,
                    onSendPrompt = onSendPrompt,
                    onExpandResponse = onExpandResponse,
                    onRunSellerCoaching = onRunSellerCoaching,
                    onSpeakAdvice = onSpeakAdvice,
                    onSendVoiceAdviceToBale = onSendVoiceAdviceToBale,
                    onSendTextWithPhotoToBale = onSendTextWithPhotoToBale,
                    onSaveAsAutoReply = onSaveAsAutoReply,
                    onSaveTrainingItem = onSaveTrainingItem,
                    onToggleTrainingItem = onToggleTrainingItem,
                    onDeleteTrainingItem = onDeleteTrainingItem,
                    onClearChat = onClearChat,
                    playingAudioKey = playingAudioKey
                )
                1 -> AutoReplyScreen(
                    rules = rules,
                    botSettings = botSettings,
                    isLiveAutoResponderActive = isLiveAutoResponderActive,
                    onToggleLiveAutoResponder = onToggleLiveAutoResponder,
                    onUpdateAutoReplyToggles = onUpdateAutoReplyToggles,
                    onSaveRule = onSaveRule,
                    onToggleRule = onToggleRule,
                    onDeleteRule = onDeleteRule,
                    onTestMessage = onTestMessage
                )
                2 -> MessageTemplatesPanel(
                    templates = templates,
                    onSaveTemplate = onSaveTemplate,
                    onDeleteTemplate = onDeleteTemplate
                )
                3 -> ContentStudioScreen(
                    shopName = shopName,
                    products = products,
                    contacts = contacts,
                    drafts = contentDrafts,
                    postState = studioPostState,
                    imageState = studioImageState,
                    isBusy = isBusy,
                    onGeneratePost = onGenerateStudioPost,
                    onGenerateImage = onGenerateStudioImage,
                    onClearImage = onClearStudioImage,
                    onSaveDraft = onSaveContentDraft,
                    onDeleteDraft = onDeleteContentDraft,
                    onReportAiContent = onReportAiContent,
                    onPublishToBale = onPublishStudioToBale
                )
                else -> LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    item {
                        FolderedKnowledgeSection(
                            folders = knowledgeFolders,
                            entries = folderedKnowledgeEntries,
                            lastStatus = knowledgeLastStatus,
                            isRecordingVoice = isRecordingKnowledgeVoice,
                            isBusy = isBusy,
                            onIngestText = onIngestKnowledgeText,
                            onStartVoiceTraining = onStartKnowledgeVoice,
                            onStopVoiceTraining = onStopKnowledgeVoice,
                            onCancelVoiceTraining = onCancelKnowledgeVoice,
                            onCreateFolder = onCreateKnowledgeFolder,
                            onEditItem = onEditKnowledgeItem,
                            onMoveItem = onMoveKnowledgeItem,
                            onToggleItem = onToggleKnowledgeItem,
                            onDeleteItem = onDeleteKnowledgeItem
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MessageTemplatesPanel(
    templates: List<MessageTemplate>,
    onSaveTemplate: (MessageTemplate) -> Unit,
    onDeleteTemplate: (String) -> Unit
) {
    val clipboard = LocalClipboardManager.current
    var showAddDialog by remember { mutableStateOf(false) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            HeroBanner(
                badge = "دیتابیس آفلاین Room",
                title = "قالب‌های آماده پیام بله",
                subtitle = "متن‌های پرتکرار خوش‌آمدگویی، پیگیری سفارش، ارسال کد رهگیری و معرفی محصولات چرم را ذخیره و با یک لمس کپی کنید.",
                icon = Icons.Default.Description
            )
        }
        item {
            AtelierPrimaryButton(
                text = "افزودن قالب پیام جدید",
                icon = Icons.Default.Add,
                onClick = { showAddDialog = true },
                modifier = Modifier.fillMaxWidth().testTag("add_message_template_btn")
            )
        }

        if (templates.isEmpty()) {
            item {
                AtelierEmptyState(
                    title = "هنوز قالب پیامی ذخیره نشده است",
                    description = "با زدن دکمه بالا می‌توانید پیام‌های پرتکرار پاسخ به مشتریان را ذخیره کنید.",
                    icon = Icons.Default.Description
                )
            }
        } else {
            items(templates, key = { it.id }) { tpl ->
                Card(
                    modifier = Modifier.fillMaxWidth().leatherStitchBorder(cornerRadius = 20.dp),
                    shape = MaterialTheme.shapes.medium,
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(tpl.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                                Surface(
                                    color = MaterialTheme.colorScheme.secondaryContainer,
                                    shape = MaterialTheme.shapes.small
                                ) {
                                    Text(
                                        text = tpl.category,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                    )
                                }
                            }
                            Row {
                                IconButton(
                                    onClick = { clipboard.setText(AnnotatedString(tpl.body)) },
                                    modifier = Modifier.testTag("copy_template_${tpl.id}")
                                ) {
                                    Icon(Icons.Default.ContentCopy, contentDescription = "کپی متن قالب")
                                }
                                IconButton(
                                    onClick = { onDeleteTemplate(tpl.id) },
                                    modifier = Modifier.testTag("delete_template_${tpl.id}")
                                ) {
                                    Icon(
                                        Icons.Default.DeleteOutline,
                                        contentDescription = "حذف قالب",
                                        tint = MaterialTheme.colorScheme.error
                                    )
                                }
                            }
                        }
                        Text(
                            text = tpl.body,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }

    if (showAddDialog) {
        var title by remember { mutableStateOf("") }
        var category by remember { mutableStateOf("فروش و پیگیری") }
        var body by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showAddDialog = false },
            title = { Text("قالب پیام جدید") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = title,
                        onValueChange = { title = it },
                        label = { Text("عنوان قالب (مثلاً: پیگیری سفارش)") },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = category,
                        onValueChange = { category = it },
                        label = { Text("دسته‌بندی") },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = body,
                        onValueChange = { body = it },
                        label = { Text("متن آماده پیام") },
                        modifier = Modifier.fillMaxWidth(),
                        minLines = 3
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        onSaveTemplate(MessageTemplate(title = title, category = category, body = body))
                        showAddDialog = false
                    },
                    enabled = title.isNotBlank() && body.isNotBlank(),
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text("ذخیره قالب")
                }
            },
            dismissButton = {
                TextButton(onClick = { showAddDialog = false }) { Text(stringResource(R.string.action_close)) }
            }
        )
    }
}
