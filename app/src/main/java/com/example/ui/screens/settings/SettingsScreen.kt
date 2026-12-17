package com.example.ui.screens.settings

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.Backup
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudQueue
import androidx.compose.material.icons.filled.CloudSync
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Storefront
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.UnfoldLess
import androidx.compose.material.icons.filled.UnfoldMore
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.R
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
import com.example.data.local.database.entities.SyncConflictEntity
import com.example.data.local.database.entities.SyncStateEntity
import com.example.data.model.ActiveResponderBannerInfo
import com.example.data.model.AiProvider
import com.example.data.model.BaleWebhookStatus
import com.example.data.model.BotSettings
import com.example.data.model.ChannelMonitorStatus
import com.example.data.model.PaymentLink
import com.example.data.model.ResponderMode
import com.example.data.remote.ChannelPostTemplateConfig
import com.example.service.PollingServiceState
import com.example.ui.components.CompactWrappingChipGroup
import com.example.ui.components.ResponderModeSettingsCard
import com.example.ui.components.WrappingChipLabel

enum class SettingsGroupKey(val labelFa: String, val tagSuffix: String) {
    ALL("همه گروه‌ها", "all"),
    CONNECTIONS("اتصالات", "connections"),
    SALES("فروش و پاسخ", "sales"),
    MEDIA("صدا و تصویر", "media"),
    BACKUP("پشتیبان‌گیری", "backup")
}

private data class SettingsCardMeta(
    val id: String,
    val group: SettingsGroupKey,
    val isAdvanced: Boolean,
    val searchTokens: String
)

private val ALL_SETTINGS_CARDS = listOf(
    // Group 1: اتصالات (بله، سرور، هوش مصنوعی)
    SettingsCardMeta("bot_server_connection", SettingsGroupKey.CONNECTIONS, false, "اتصال به سرور ربات بله آدرس https کلید مدیر تست اتصال server api"),
    SettingsCardMeta("bale_connection", SettingsGroupKey.CONNECTIONS, false, "اتصال ربات بله توکن وبهوک webhook polling کانال ادمین منو دستورات کیبورد پایین bot token"),
    SettingsCardMeta("ai_persona", SettingsGroupKey.CONNECTIONS, false, "هوش مصنوعی شخصیت فروشنده مدل متن gemini gapgpt openai claude رله ایران فروشگاه پیام خوش آمد"),
    // Group 2: فروش و پاسخگویی
    SettingsCardMeta("responder_mode", SettingsGroupKey.SALES, false, "پاسخگو سرور گوشی خودکار failover تکراری پاسخگویی"),
    SettingsCardMeta("payment", SettingsGroupKey.SALES, false, "پرداخت درگاه کارت به کارت زرین پال آیدی پی اسنپ پی ترب پی دیجی پی کیف پول بله لینک"),
    SettingsCardMeta("channel_publish", SettingsGroupKey.SALES, false, "انتشار کانال دکمه شیشه ای سفارش کاتالوگ پرسش ربات خودکار زمان بندی قالب پست channel publish"),
    // Group 3: صدا و تصویر
    SettingsCardMeta("voice", SettingsGroupKey.MEDIA, false, "صدا ویس گوینده tts صوتی سرعت لحن پیش نمایش voice gemini gapgpt"),
    SettingsCardMeta("image_generation", SettingsGroupKey.MEDIA, false, "تصویرسازی مدل تصویر listmodels استودیو عکس پوستر image"),
    // Group 4: پشتیبان‌گیری
    SettingsCardMeta("backup", SettingsGroupKey.BACKUP, false, "پشتیبان گیری بکاپ json html ابری بازیابی دانلود ذخیره همگام سازی کامل"),
    // Advanced Settings (Collapsed by default)
    SettingsCardMeta("group_assistant", SettingsGroupKey.SALES, true, "گروه دستیار تیم فروشنده ادمین مجاز آمار فروش یادگیری مکالمه حریم خصوصی group"),
    SettingsCardMeta("needs_order", SettingsGroupKey.SALES, true, "نیازسنجی ثبت سفارش سوال دکمه شیشه ای عکس محصول کاتالوگ"),
    SettingsCardMeta("crm_followup", SettingsGroupKey.SALES, true, "crm پیگیری خودکار workmanager یادآور تولد شمسی فاصله زمانی"),
    SettingsCardMeta("knowledge_base", SettingsGroupKey.SALES, true, "پایگاه دانش آموزش ربات پوشه knowledge matcher قوانین")
)

/**
 * Tab 5 — Settings Screen organized into 4 clean groups + collapsed "تنظیمات پیشرفته":
 * 1) اتصالات (بله، سرور، هوش مصنوعی)
 * 2) فروش و پاسخگویی (پاسخگو، پرداخت، انتشار کانال)
 * 3) صدا و تصویر
 * 4) پشتیبان‌گیری و همگام‌سازی کامل
 * + تنظیمات پیشرفته (جمع‌شده به طور پیش‌فرض)
 */
@OptIn(ExperimentalLayoutApi::class)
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
    onClose: (() -> Unit)? = null,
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
    onTestServerConnection: (String, String, (Boolean, String) -> Unit) -> Unit = { _, _, cb -> cb(false, "نامشخص") },
    activeResponderBanner: ActiveResponderBannerInfo = settings.resolveActiveResponderBanner(false),
    onSelectResponderMode: (ResponderMode) -> Unit = {},
    serverSyncState: SyncStateEntity = SyncStateEntity(),
    syncOutboxPendingCount: Int = 0,
    unresolvedConflicts: List<SyncConflictEntity> = emptyList(),
    isServerSyncing: Boolean = false,
    onSyncServerNow: () -> Unit = {},
    onSyncAllSnapshotToServer: () -> Unit = {},
    onOpenConflictsDialog: () -> Unit = {},
    onSignOut: (() -> Unit)? = null
) {
    if (onClose != null) {
        BackHandler(onBack = onClose)
    }

    var searchQuery by remember { mutableStateOf("") }
    var selectedGroup by rememberSaveable { mutableStateOf(SettingsGroupKey.ALL) }
    var advancedExpanded by rememberSaveable { mutableStateOf(false) }

    val expandedState = remember {
        mutableStateMapOf<String, Boolean>().apply {
            put("bot_server_connection", !settings.isServerConfigured)
            put("bale_connection", settings.botToken.isBlank() && !settings.isServerConfigured)
        }
    }

    val normalizedQuery = remember(searchQuery) { searchQuery.trim().lowercase() }
    val matchingCardIds = remember(normalizedQuery, selectedGroup) {
        ALL_SETTINGS_CARDS.filter { meta ->
            val groupMatch = selectedGroup == SettingsGroupKey.ALL || meta.group == selectedGroup
            val queryMatch = normalizedQuery.isEmpty() || meta.searchTokens.lowercase().contains(normalizedQuery)
            groupMatch && queryMatch
        }.map { it.id }.toSet()
    }

    val showAdvancedEffective = advancedExpanded || normalizedQuery.isNotEmpty()
    val anyExpanded = matchingCardIds.any { expandedState[it] == true }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .testTag("settings_screen_root"),
        contentAlignment = Alignment.TopCenter
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 680.dp)
                .fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Optional Back header + Quick Search & Expand/Collapse bar
            item(key = "settings_search_header") {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            if (onClose != null) {
                                IconButton(
                                    onClick = onClose,
                                    modifier = Modifier.testTag("settings_back_btn")
                                ) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                        contentDescription = "بازگشت"
                                    )
                                }
                            }
                            Column {
                                Text(
                                    text = "تنظیمات بازویار",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = "۴ گروه اصلی + تنظیمات پیشرفته",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        TextButton(
                            onClick = {
                                val nextVal = !anyExpanded
                                matchingCardIds.forEach { expandedState[it] = nextVal }
                            },
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("settings_toggle_all_btn")
                        ) {
                            Icon(
                                imageVector = if (anyExpanded) Icons.Default.UnfoldLess else Icons.Default.UnfoldMore,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(if (anyExpanded) "بستن کارت‌ها" else "باز کردن")
                        }
                    }

                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        placeholder = { Text("جست‌وجو در تنظیمات (سرور، توکن، صدا، زرین‌پال، گروه…)") },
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

                    // 4-group + All filter chips (wrapping cleanly on 360dp / large font)
                    CompactWrappingChipGroup(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("settings_group_filter_chips")
                    ) {
                        SettingsGroupKey.entries.forEach { group ->
                            FilterChip(
                                selected = selectedGroup == group,
                                onClick = { selectedGroup = group },
                                label = { WrappingChipLabel(group.labelFa) },
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("settings_group_chip_${group.tagSuffix}")
                            )
                        }
                    }
                }
            }

            if (matchingCardIds.isEmpty()) {
                item(key = "settings_empty_search") {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "هیچ تنظیماتی با عبارت «$searchQuery» پیدا نشد.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(16.dp)
                        )
                    }
                }
            }

            // =========================================================================
            // GROUP 1: اتصالات (بله، سرور، هوش مصنوعی)
            // =========================================================================
            val showConnectionsGroup = selectedGroup == SettingsGroupKey.ALL || selectedGroup == SettingsGroupKey.CONNECTIONS
            val hasConnCards = "bot_server_connection" in matchingCardIds ||
                "bale_connection" in matchingCardIds ||
                "ai_persona" in matchingCardIds
            if (showConnectionsGroup && hasConnCards) {
                item(key = "group_header_connections") {
                    SettingsGroupBanner(
                        numberBadge = "۱",
                        title = "اتصالات (سرور، بله، هوش مصنوعی)",
                        subtitle = "آدرس HTTPS سرور، توکن بله، GapGPT و رله اختصاصی بدون نیاز به فیلترشکن",
                        icon = Icons.Default.CloudQueue,
                        testTagName = "settings_group_connections"
                    )
                }

                if ("bot_server_connection" in matchingCardIds) {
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

                if ("bale_connection" in matchingCardIds) {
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

                if ("ai_persona" in matchingCardIds) {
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
            }

            // =========================================================================
            // GROUP 2: فروش و پاسخگویی
            // =========================================================================
            val showSalesGroup = selectedGroup == SettingsGroupKey.ALL || selectedGroup == SettingsGroupKey.SALES
            val hasPrimarySales = "responder_mode" in matchingCardIds ||
                "payment" in matchingCardIds ||
                "channel_publish" in matchingCardIds
            if (showSalesGroup && hasPrimarySales) {
                item(key = "group_header_sales") {
                    SettingsGroupBanner(
                        numberBadge = "۲",
                        title = "فروش و پاسخگویی",
                        subtitle = "انتخاب پاسخگو (سرور/گوشی/خودکار)، درگاه‌های پرداخت و انتشار در کانال",
                        icon = Icons.Default.Storefront,
                        testTagName = "settings_group_sales"
                    )
                }

                if ("responder_mode" in matchingCardIds) {
                    item(key = "responder_mode") {
                        ResponderModeSettingsCard(
                            settings = settings,
                            activeBanner = activeResponderBanner,
                            onSelectMode = onSelectResponderMode
                        )
                    }
                }

                if ("payment" in matchingCardIds) {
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

                if ("channel_publish" in matchingCardIds) {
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
            }

            // =========================================================================
            // GROUP 3: صدا و تصویر
            // =========================================================================
            val showMediaGroup = selectedGroup == SettingsGroupKey.ALL || selectedGroup == SettingsGroupKey.MEDIA
            val hasMediaCards = "voice" in matchingCardIds || "image_generation" in matchingCardIds
            if (showMediaGroup && hasMediaCards) {
                item(key = "group_header_media") {
                    SettingsGroupBanner(
                        numberBadge = "۳",
                        title = "صدا و تصویر",
                        subtitle = "تنظیم گوینده فارسی (TTS)، رله صوتی محلی و مدل‌های تولید تصویر استودیو",
                        icon = Icons.Default.GraphicEq,
                        testTagName = "settings_group_media"
                    )
                }

                if ("voice" in matchingCardIds) {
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

                if ("image_generation" in matchingCardIds) {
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
            }

            // =========================================================================
            // GROUP 4: پشتیبان‌گیری و همگام‌سازی کامل
            // =========================================================================
            val showBackupGroup = selectedGroup == SettingsGroupKey.ALL || selectedGroup == SettingsGroupKey.BACKUP
            if (showBackupGroup && "backup" in matchingCardIds) {
                item(key = "group_header_backup") {
                    SettingsGroupBanner(
                        numberBadge = "۴",
                        title = "پشتیبان‌گیری و همگام‌سازی",
                        subtitle = "خروجی JSON بدون اطلاعات محرمانه، بازیابی امن و ارسال کامل به سرور",
                        icon = Icons.Default.Backup,
                        testTagName = "settings_group_backup"
                    )
                }

                item(key = "server_sync_actions_card") {
                    SettingsServerSyncActionsCard(
                        settings = settings,
                        syncState = serverSyncState,
                        pendingOutboxCount = syncOutboxPendingCount,
                        unresolvedConflictsCount = unresolvedConflicts.size,
                        isSyncing = isServerSyncing,
                        onSyncNow = onSyncServerNow,
                        onPushAllSnapshot = onSyncAllSnapshotToServer,
                        onOpenConflicts = onOpenConflictsDialog
                    )
                }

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

                if (onSignOut != null) {
                    item(key = "settings_sign_out_card") {
                        OutlinedButton(
                            onClick = onSignOut,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .testTag("settings_sign_out_btn")
                        ) {
                            Icon(Icons.AutoMirrored.Filled.Logout, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(if (isSignedInCloud) stringResource(R.string.sign_out) else "ورود با حساب گوگل (اختیاری)")
                        }
                    }
                }
            }

            // =========================================================================
            // ADVANCED SETTINGS (Collapsed by default)
            // =========================================================================
            val hasAdvancedMatches = ALL_SETTINGS_CARDS.any { it.isAdvanced && it.id in matchingCardIds }
            if (hasAdvancedMatches || normalizedQuery.isEmpty()) {
                item(key = "settings_advanced_toggle_header") {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 52.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .clickable { advancedExpanded = !advancedExpanded }
                            .testTag("settings_advanced_toggle")
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                modifier = Modifier.weight(1f),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Tune,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary
                                )
                                Column {
                                    Text(
                                        text = "تنظیمات پیشرفته (گروه، نیازسنجی، پیگیری، عیب‌یابی)",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Text(
                                        text = if (showAdvancedEffective) "برای خلوت شدن می‌توانید ببندید" else "برای نمایش تنظیمات تخصصی ضربه بزنید",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            Icon(
                                imageVector = if (showAdvancedEffective) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                                contentDescription = if (showAdvancedEffective) "بستن تنظیمات پیشرفته" else "باز کردن تنظیمات پیشرفته"
                            )
                        }
                    }
                }

                if (showAdvancedEffective) {
                    if ("group_assistant" in matchingCardIds) {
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

                    if ("needs_order" in matchingCardIds) {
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

                    if ("crm_followup" in matchingCardIds) {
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

                    if ("knowledge_base" in matchingCardIds) {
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
                }
            }

            item(key = "settings_bottom_spacer") {
                Spacer(Modifier.height(24.dp))
            }
        }
    }
}

@Composable
private fun SettingsGroupBanner(
    numberBadge: String,
    title: String,
    subtitle: String,
    icon: ImageVector,
    testTagName: String
) {
    Surface(
        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.42f),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier
            .fillMaxWidth()
            .testTag(testTagName)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Surface(
                color = MaterialTheme.colorScheme.primary,
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.size(32.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Text(
                        text = numberBadge,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onPrimary
                    )
                }
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SettingsServerSyncActionsCard(
    settings: BotSettings,
    syncState: SyncStateEntity,
    pendingOutboxCount: Int,
    unresolvedConflictsCount: Int,
    isSyncing: Boolean,
    onSyncNow: () -> Unit,
    onPushAllSnapshot: () -> Unit,
    onOpenConflicts: () -> Unit
) {
    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("settings_server_sync_actions_card")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(Icons.Default.CloudSync, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "همگام‌سازی دوطرفه با سرور (۱۳ بخش)",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = if (settings.isServerConfigured) {
                            "صف انتظار: $pendingOutboxCount مورد • تعارض: $unresolvedConflictsCount مورد"
                        } else {
                            "سرور تنظیم نشده است — همه داده‌ها امن روی گوشی (Room) نگهداری می‌شوند."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            if (syncState.lastSyncErrorFa.isNotBlank()) {
                Text(
                    text = "${syncState.lastSyncErrorFa} (راهکار: اتصال سرور و کلید مدیر را بررسی و دوباره همگام‌سازی کنید.)",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
            }

            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = onSyncNow,
                    enabled = settings.isServerConfigured && !isSyncing,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("settings_sync_now_btn")
                ) {
                    if (isSyncing) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onPrimary
                        )
                    } else {
                        Icon(Icons.Default.Sync, contentDescription = null, modifier = Modifier.size(18.dp))
                    }
                    Spacer(Modifier.width(6.dp))
                    Text("همگام‌سازی الان")
                }

                OutlinedButton(
                    onClick = onPushAllSnapshot,
                    enabled = settings.isServerConfigured && !isSyncing,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("settings_full_snapshot_sync_btn")
                ) {
                    Text("ارسال کامل همه داده‌ها به سرور")
                }

                if (unresolvedConflictsCount > 0) {
                    OutlinedButton(
                        onClick = onOpenConflicts,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("settings_open_conflicts_btn")
                    ) {
                        Icon(Icons.Default.WarningAmber, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("حل $unresolvedConflictsCount تعارض")
                    }
                }
            }
        }
    }
}
