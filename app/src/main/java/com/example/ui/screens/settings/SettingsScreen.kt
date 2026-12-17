package com.example.ui.screens.settings

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.UnfoldLess
import androidx.compose.material.icons.filled.UnfoldMore
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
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
import com.example.ai.TtsConfig
import com.example.ai.VoiceDispatchLogEntry
import com.example.crm.FollowUpSettings
import com.example.data.local.FolderedKnowledgeEntry
import com.example.data.local.GroupAdminEntry
import com.example.data.local.GroupBotConfig
import com.example.data.local.GroupBotMode
import com.example.data.local.PendingGroupLearning
import com.example.data.local.database.entities.KnowledgeFolderEntity
import com.example.data.model.AiProvider
import com.example.data.model.BaleWebhookStatus
import com.example.data.model.BotSettings
import com.example.data.model.ChannelMonitorStatus
import com.example.data.model.PaymentLink
import com.example.data.remote.ChannelPostTemplateConfig
import com.example.service.PollingServiceState

private data class SettingsCardMeta(
    val id: String,
    val searchTokens: String
)

private val ALL_SETTINGS_CARDS = listOf(
    SettingsCardMeta("bale_connection", "اتصال ربات بله توکن وبهوک webhook polling کانال ادمین منو دستورات کیبورد پایین دکمه ثابت reply keyboard bot token"),
    SettingsCardMeta("bot_server_connection", "اتصال به سرور ربات بله آدرس https کلید مدیر تست اتصال server api"),
    SettingsCardMeta("channel_publish", "انتشار کانال دکمه شیشه ای سفارش کاتالوگ پرسش ربات خودکار زمان بندی قالب پست channel publish"),
    SettingsCardMeta("group_assistant", "گروه دستیار تیم فروشنده ادمین مجاز آمار فروش یادگیری مکالمه حریم خصوصی group team assistant my_chat_member"),
    SettingsCardMeta("ai_persona", "هوش مصنوعی شخصیت فروشنده مدل متن gemini gapgpt openai claude فروشگاه پیام خوش آمد"),
    SettingsCardMeta("voice", "صدا ویس گوینده tts صوتی سرعت لحن پیش نمایش voice"),
    SettingsCardMeta("image_generation", "تصویرسازی مدل تصویر listmodels استودیو عکس پوستر image"),
    SettingsCardMeta("payment", "پرداخت درگاه کارت به کارت زرین پال آیدی پی اسنپ پی ترب پی دیجی پی کیف پول بله لینک"),
    SettingsCardMeta("needs_order", "نیازسنجی ثبت سفارش سوال دکمه شیشه ای عکس محصول کاتالوگ"),
    SettingsCardMeta("crm_followup", "crm پیگیری خودکار workmanager یادآور تولد شمسی فاصله زمانی"),
    SettingsCardMeta("knowledge_base", "پایگاه دانش آموزش ربات پوشه knowledge matcher قوانین"),
    SettingsCardMeta("backup", "پشتیبان گیری بکاپ json html ابری بازیابی دانلود ذخیره")
)

/**
 * Stage 10 redesigned full-screen RTL Settings Hub.
 * Replaces the crowded legacy BotSettingsDialog with 9 cleanly separated, searchable, expandable cards.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    settings: BotSettings,
    webhookStatus: BaleWebhookStatus?,
    pollingState: PollingServiceState,
    channelStatuses: List<ChannelMonitorStatus>,
    paymentLinks: List<PaymentLink>,
    productsCount: Int,
    contactsCount: Int,
    activeFollowUpCount: Int,
    pendingFinancialCount: Int,
    knowledgeFolders: List<KnowledgeFolderEntity>,
    knowledgeEntries: List<FolderedKnowledgeEntry>,
    knowledgeLastStatus: String,
    dynamicGeminiTtsModels: List<String>,
    isLoadingGeminiTtsModels: Boolean,
    voiceDispatchLogs: List<VoiceDispatchLogEntry>,
    cachedImageModels: List<String>,
    isLoadingImageModels: Boolean,
    imageModelsError: String?,
    isSignedInCloud: Boolean,
    isBusy: Boolean,
    onClose: () -> Unit,
    onSaveSettings: (BotSettings, Boolean, Set<String>) -> Unit,
    onToggleLivePolling: (Boolean) -> Unit,
    onRegisterCommands: () -> Unit,
    onRefreshWebhook: () -> Unit,
    onUpdateWebhook: (String) -> Unit,
    onVerifyChannel: (String, (Boolean, String) -> Unit) -> Unit,
    onTestAiConnection: (String, String, String, AiProvider, (Boolean, String) -> Unit) -> Unit,
    onRefreshGeminiTtsModels: () -> Unit,
    onPreviewTtsVoice: (TtsConfig, (Boolean, String) -> Unit) -> Unit,
    onSaveDefaultTtsConfig: (TtsConfig) -> Unit,
    onRefreshImageModels: ((Boolean, String) -> Unit) -> Unit,
    onSaveImageModel: (String) -> Unit,
    onTestGatewayLink: (String, (Boolean, String) -> Unit) -> Unit,
    onSaveNeedsDiscoverySettings: (NeedsDiscoverySettings) -> Unit,
    onSaveFollowUpSettings: (FollowUpSettings) -> Unit,
    onIngestKnowledgeText: (String, String?) -> Unit,
    onExportJsonBackup: () -> Unit,
    onRestoreJsonBackup: () -> Unit,
    onOpenHtmlExport: () -> Unit,
    onTriggerCloudSync: () -> Unit,
    onSaveChannelPostTemplateConfig: (ChannelPostTemplateConfig) -> Unit = {},
    managedGroups: List<GroupBotConfig> = emptyList(),
    definedGroupAdmins: List<GroupAdminEntry> = emptyList(),
    pendingGroupLearnings: List<PendingGroupLearning> = emptyList(),
    onAddOrUpdateManagedGroup: (String, String, GroupBotMode, Boolean, Boolean) -> Unit = { _, _, _, _, _ -> },
    onSetManagedGroupMode: (String, GroupBotMode, Boolean) -> Unit = { _, _, _ -> },
    onSetManagedGroupLearning: (String, Boolean) -> Unit = { _, _ -> },
    onRemoveManagedGroup: (String) -> Unit = {},
    onAddGroupAdmin: (String, String) -> Unit = { _, _ -> },
    onRemoveGroupAdmin: (String) -> Unit = {},
    onApproveGroupLearning: (String) -> Unit = {},
    onRejectGroupLearning: (String) -> Unit = {},
    pendingKnowledgeSyncCount: Int = 0,
    onTestServerConnection: (String, String, (Boolean, String) -> Unit) -> Unit = { _, _, cb -> cb(false, "نامشخص") }
) {
    BackHandler(onBack = onClose)

    var searchQuery by remember { mutableStateOf("") }
    val expandedState = remember {
        mutableStateMapOf<String, Boolean>().apply {
            put("bale_connection", settings.botToken.isBlank())
            put("bot_server_connection", !settings.isServerConfigured)
        }
    }

    val normalizedQuery = remember(searchQuery) { searchQuery.trim().lowercase() }
    val visibleCardIds = remember(normalizedQuery) {
        if (normalizedQuery.isEmpty()) {
            ALL_SETTINGS_CARDS.map { it.id }.toSet()
        } else {
            ALL_SETTINGS_CARDS
                .filter { meta -> meta.searchTokens.lowercase().contains(normalizedQuery) }
                .map { it.id }
                .toSet()
        }
    }

    val anyExpanded = visibleCardIds.any { expandedState[it] == true }

    Scaffold(
        modifier = Modifier
            .fillMaxSize()
            .testTag("settings_screen_root"),
        contentWindowInsets = WindowInsets.safeDrawing,
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = "تنظیمات بازویار",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "۱۲ بخش ماژولار با وضعیت زنده، تست و ذخیره مستقل",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                },
                navigationIcon = {
                    IconButton(
                        onClick = onClose,
                        modifier = Modifier.testTag("settings_back_btn")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "بازگشت"
                        )
                    }
                },
                actions = {
                    TextButton(
                        onClick = {
                            val nextVal = !anyExpanded
                            visibleCardIds.forEach { expandedState[it] = nextVal }
                        },
                        modifier = Modifier.testTag("settings_toggle_all_btn")
                    ) {
                        Icon(
                            imageVector = if (anyExpanded) Icons.Default.UnfoldLess else Icons.Default.UnfoldMore,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(if (anyExpanded) "بستن همه" else "باز کردن همه")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface
                )
            )
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentAlignment = Alignment.TopCenter
        ) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 680.dp),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // Top RTL search bar
                item(key = "settings_search_bar") {
                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        placeholder = { Text("جست‌وجو در تنظیمات (مثلاً: توکن، صدا، تصویر، زرین‌پال، پیگیری…)") },
                        leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                        trailingIcon = {
                            if (searchQuery.isNotEmpty()) {
                                IconButton(
                                    onClick = { searchQuery = "" },
                                    modifier = Modifier.testTag("settings_clear_search_btn")
                                ) {
                                    Icon(Icons.Default.Close, contentDescription = "پاک کردن جست‌وجو")
                                }
                            }
                        },
                        singleLine = true,
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("settings_search_input")
                    )
                }

                if (visibleCardIds.isEmpty()) {
                    item(key = "settings_empty_search") {
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(16.dp),
                                horizontalArrangement = Arrangement.Center
                            ) {
                                Text(
                                    text = "هیچ بخش تنظیماتی با عبارت «$searchQuery» پیدا نشد.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }

                if ("bale_connection" in visibleCardIds) {
                    item(key = "bale_connection") {
                        BaleConnectionSettingsCard(
                            settings = settings,
                            webhookStatus = webhookStatus,
                            pollingState = pollingState,
                            channelStatuses = channelStatuses,
                            expanded = expandedState["bale_connection"] == true,
                            onToggleExpand = {
                                expandedState["bale_connection"] = !(expandedState["bale_connection"] == true)
                            },
                            isBusy = isBusy,
                            onSaveSettings = onSaveSettings,
                            onToggleLivePolling = onToggleLivePolling,
                            onRegisterCommands = onRegisterCommands,
                            onRefreshWebhook = onRefreshWebhook,
                            onUpdateWebhook = onUpdateWebhook,
                            onVerifyChannel = onVerifyChannel
                        )
                    }
                }

                if ("bot_server_connection" in visibleCardIds) {
                    item(key = "bot_server_connection") {
                        ServerConnectionSettingsCard(
                            settings = settings,
                            pendingKnowledgeSyncCount = pendingKnowledgeSyncCount,
                            expanded = expandedState["bot_server_connection"] == true,
                            onToggleExpand = {
                                expandedState["bot_server_connection"] = !(expandedState["bot_server_connection"] == true)
                            },
                            isBusy = isBusy,
                            onSaveSettings = onSaveSettings,
                            onTestServerConnection = onTestServerConnection
                        )
                    }
                }

                if ("channel_publish" in visibleCardIds) {
                    item(key = "channel_publish") {
                        ChannelPublishSettingsCard(
                            settings = settings,
                            expanded = expandedState["channel_publish"] == true,
                            onToggleExpand = {
                                expandedState["channel_publish"] = !(expandedState["channel_publish"] == true)
                            },
                            isBusy = isBusy,
                            onSaveChannelPostTemplateConfig = onSaveChannelPostTemplateConfig,
                            onVerifyChannel = onVerifyChannel
                        )
                    }
                }

                if ("group_assistant" in visibleCardIds) {
                    item(key = "group_assistant") {
                        GroupAssistantSettingsCard(
                            managedGroups = managedGroups,
                            definedAdmins = definedGroupAdmins,
                            pendingLearnings = pendingGroupLearnings,
                            expanded = expandedState["group_assistant"] == true,
                            onToggleExpand = {
                                expandedState["group_assistant"] = !(expandedState["group_assistant"] == true)
                            },
                            isBusy = isBusy,
                            onAddOrUpdateGroup = onAddOrUpdateManagedGroup,
                            onSetGroupMode = onSetManagedGroupMode,
                            onSetGroupLearning = onSetManagedGroupLearning,
                            onRemoveGroup = onRemoveManagedGroup,
                            onAddAdmin = onAddGroupAdmin,
                            onRemoveAdmin = onRemoveGroupAdmin,
                            onApproveLearning = onApproveGroupLearning,
                            onRejectLearning = onRejectGroupLearning
                        )
                    }
                }

                if ("ai_persona" in visibleCardIds) {
                    item(key = "ai_persona") {
                        AiPersonaSettingsCard(
                            settings = settings,
                            expanded = expandedState["ai_persona"] == true,
                            onToggleExpand = {
                                expandedState["ai_persona"] = !(expandedState["ai_persona"] == true)
                            },
                            isBusy = isBusy,
                            onSaveSettings = onSaveSettings,
                            onTestAiConnection = onTestAiConnection
                        )
                    }
                }

                if ("voice" in visibleCardIds) {
                    item(key = "voice") {
                        VoiceSettingsCard(
                            settings = settings,
                            dynamicGeminiTtsModels = dynamicGeminiTtsModels,
                            isLoadingGeminiTtsModels = isLoadingGeminiTtsModels,
                            voiceDispatchLogs = voiceDispatchLogs,
                            expanded = expandedState["voice"] == true,
                            onToggleExpand = {
                                expandedState["voice"] = !(expandedState["voice"] == true)
                            },
                            isBusy = isBusy,
                            onSaveSettings = onSaveSettings,
                            onSaveDefaultTtsConfig = onSaveDefaultTtsConfig,
                            onRefreshGeminiTtsModels = onRefreshGeminiTtsModels,
                            onPreviewTtsVoice = onPreviewTtsVoice
                        )
                    }
                }

                if ("image_generation" in visibleCardIds) {
                    item(key = "image_generation") {
                        ImageGenerationSettingsCard(
                            settings = settings,
                            cachedImageModels = cachedImageModels,
                            isLoadingImageModels = isLoadingImageModels,
                            imageModelsError = imageModelsError,
                            expanded = expandedState["image_generation"] == true,
                            onToggleExpand = {
                                expandedState["image_generation"] = !(expandedState["image_generation"] == true)
                            },
                            isBusy = isBusy,
                            onRefreshImageModels = onRefreshImageModels,
                            onSaveImageModel = onSaveImageModel
                        )
                    }
                }

                if ("payment" in visibleCardIds) {
                    item(key = "payment") {
                        PaymentSettingsCard(
                            settings = settings,
                            paymentLinks = paymentLinks,
                            expanded = expandedState["payment"] == true,
                            onToggleExpand = {
                                expandedState["payment"] = !(expandedState["payment"] == true)
                            },
                            isBusy = isBusy,
                            onSaveSettings = onSaveSettings,
                            onTestGatewayLink = onTestGatewayLink
                        )
                    }
                }

                if ("needs_order" in visibleCardIds) {
                    item(key = "needs_order") {
                        NeedsOrderSettingsCard(
                            settings = settings,
                            productsCount = productsCount,
                            expanded = expandedState["needs_order"] == true,
                            onToggleExpand = {
                                expandedState["needs_order"] = !(expandedState["needs_order"] == true)
                            },
                            isBusy = isBusy,
                            onSaveSettings = onSaveSettings,
                            onSaveNeedsDiscoverySettings = onSaveNeedsDiscoverySettings
                        )
                    }
                }

                if ("crm_followup" in visibleCardIds) {
                    item(key = "crm_followup") {
                        CrmFollowUpSettingsCard(
                            settings = settings,
                            activeFollowUpCount = activeFollowUpCount,
                            pendingFinancialCount = pendingFinancialCount,
                            expanded = expandedState["crm_followup"] == true,
                            onToggleExpand = {
                                expandedState["crm_followup"] = !(expandedState["crm_followup"] == true)
                            },
                            isBusy = isBusy,
                            onSaveFollowUpSettings = onSaveFollowUpSettings
                        )
                    }
                }

                if ("knowledge_base" in visibleCardIds) {
                    item(key = "knowledge_base") {
                        KnowledgeBaseSettingsCard(
                            folders = knowledgeFolders,
                            entries = knowledgeEntries,
                            lastStatus = knowledgeLastStatus,
                            expanded = expandedState["knowledge_base"] == true,
                            onToggleExpand = {
                                expandedState["knowledge_base"] = !(expandedState["knowledge_base"] == true)
                            },
                            isBusy = isBusy,
                            onIngestKnowledgeText = onIngestKnowledgeText
                        )
                    }
                }

                if ("backup" in visibleCardIds) {
                    item(key = "backup") {
                        BackupSettingsCard(
                            isSignedInCloud = isSignedInCloud,
                            productsCount = productsCount,
                            contactsCount = contactsCount,
                            knowledgeCount = knowledgeEntries.size,
                            expanded = expandedState["backup"] == true,
                            onToggleExpand = {
                                expandedState["backup"] = !(expandedState["backup"] == true)
                            },
                            isBusy = isBusy,
                            onExportJsonBackup = onExportJsonBackup,
                            onRestoreJsonBackup = onRestoreJsonBackup,
                            onOpenHtmlExport = onOpenHtmlExport,
                            onTriggerCloudSync = onTriggerCloudSync
                        )
                    }
                }

                item(key = "settings_bottom_spacer") {
                    Spacer(Modifier.height(24.dp))
                }
            }
        }
    }
}
