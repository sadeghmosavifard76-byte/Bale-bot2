package com.example.ui.screens

import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Inventory2
import androidx.compose.material.icons.filled.MovieFilter
import androidx.compose.material.icons.filled.School
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.local.ChannelPublishLogEntry
import com.example.data.local.FolderedKnowledgeEntry
import com.example.data.local.KnowledgeItemSyncRecord
import com.example.data.local.ScheduledChannelPost
import com.example.data.local.database.entities.KnowledgeFolderEntity
import com.example.data.model.AutoReplyRule
import com.example.data.model.BotContact
import com.example.data.model.BotSettings
import com.example.data.model.ChannelExtractionLogEntry
import com.example.data.model.ChannelMonitorStatus
import com.example.data.model.ContentDraft
import com.example.data.model.LeatherProduct
import com.example.data.model.MessageTemplate
import com.example.data.model.PendingChannelProduct
import com.example.data.remote.ChannelPostButtonSpec
import com.example.data.remote.ChannelPostTemplateConfig
import com.example.studio.PostTemplate
import com.example.studio.PostTone
import com.example.ui.StudioImageState
import com.example.ui.StudioPostState
import com.example.ui.components.AtelierErrorState
import com.example.ui.components.AtelierLoadingState
import com.example.ui.components.CompactNavItem
import com.example.ui.components.CompactWrappingTabBar
import com.example.ui.components.FolderedKnowledgeSection
import com.example.ui.DataState

/**
 * Tab 3 — محصولات و آموزش (Bazoyar 5-Tab Spec):
 * 0: محصولات (Catalog, Photo Upload, Channel Import, Website API Sync, Publish to Channel)
 * 1: آموزش ربات (Foldered Knowledge Items, Voice/Text Training, Sync Status + Send All)
 * 2: پاسخ خودکار (Keyword Rules + Behavior Toggles + Simulator)
 * 3: قالب‌ها (Message Templates)
 * 4: استودیو (AI Post & Poster Studio)
 */
@Composable
fun CatalogAndKnowledgeHubScreen(
    productsState: DataState<List<LeatherProduct>>,
    products: List<LeatherProduct>,
    contacts: List<BotContact>,
    botSettings: BotSettings,
    pendingChannelProducts: List<PendingChannelProduct>,
    generatedCaption: String?,
    isBusy: Boolean,
    isLiveAutoResponderActive: Boolean,
    rules: List<AutoReplyRule>,
    templates: List<MessageTemplate>,
    contentDrafts: List<ContentDraft>,
    studioPostState: StudioPostState,
    studioImageState: StudioImageState,
    channelStatuses: List<ChannelMonitorStatus>,
    channelLogs: List<ChannelExtractionLogEntry>,
    channelPublishLogs: List<ChannelPublishLogEntry>,
    scheduledChannelPosts: List<ScheduledChannelPost>,
    knowledgeFolders: List<KnowledgeFolderEntity>,
    folderedKnowledgeEntries: List<FolderedKnowledgeEntry>,
    knowledgeLastStatus: String,
    isRecordingKnowledgeVoice: Boolean,
    knowledgeSyncStatuses: Map<String, KnowledgeItemSyncRecord>,
    pendingKnowledgeSyncCount: Int,
    onRetryProducts: () -> Unit,
    onToggleLiveAutoResponder: (Boolean) -> Unit,
    onUpdateAutoReplyToggles: (Boolean?, Boolean?, Boolean?, Boolean?) -> Unit,
    onSaveProduct: (LeatherProduct) -> Unit,
    onDeleteProduct: (String) -> Unit,
    onGenerateCaption: (LeatherProduct) -> Unit,
    onClearCaption: () -> Unit,
    onSendToBale: (LeatherProduct, String) -> Unit,
    onSyncWebsiteApi: (String, String, String) -> Unit,
    onAttachProductPhoto: (LeatherProduct, Uri) -> Unit,
    onSeedSampleProducts: () -> Unit,
    onSaveProductSourceChannels: (String, Boolean) -> Unit,
    onVerifyBaleChannel: (String, (Boolean, String) -> Unit) -> Unit,
    onScanBaleChannelsNow: () -> Unit,
    onRefreshChannelAdminStatuses: () -> Unit,
    onExtractFromChannelPost: (String, String, Uri?) -> Unit,
    onApprovePendingProduct: (PendingChannelProduct, LeatherProduct?) -> Unit,
    onApproveAllPendingProducts: () -> Unit,
    onRejectPendingProduct: (String) -> Unit,
    onPublishProductToChannel: (LeatherProduct, String, String, List<ChannelPostButtonSpec>) -> Unit,
    onScheduleProductToChannel: (LeatherProduct, String, String, List<ChannelPostButtonSpec>, Long) -> Unit,
    onCancelScheduledChannelPost: (String) -> Unit,
    onIngestKnowledgeText: (String, String?) -> Unit,
    onStartKnowledgeVoice: () -> Unit,
    onStopKnowledgeVoice: (String?) -> Unit,
    onCancelKnowledgeVoice: () -> Unit,
    onCreateKnowledgeFolder: (String) -> Unit,
    onEditKnowledgeItem: (String, String, String, String, String) -> Unit,
    onMoveKnowledgeItem: (String, String) -> Unit,
    onToggleKnowledgeItem: (String, Boolean) -> Unit,
    onDeleteKnowledgeItem: (String) -> Unit,
    onSyncAllKnowledgeToServer: () -> Unit,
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
    onPublishStudioToBale: (String, String, String, Boolean, Boolean, Bitmap?, String) -> Unit
) {
    var selectedSubTab by rememberSaveable { mutableIntStateOf(0) }

    BackHandler(enabled = selectedSubTab != 0) {
        selectedSubTab = 0
    }

    Column(modifier = Modifier.fillMaxSize()) {
        CompactWrappingTabBar(
            items = listOf(
                CompactNavItem(
                    id = "0",
                    label = "محصولات",
                    icon = Icons.Default.Inventory2,
                    badgeCount = pendingChannelProducts.size.takeIf { it > 0 } ?: products.size,
                    testTag = "catalog_subtab_products"
                ),
                CompactNavItem(
                    id = "1",
                    label = "آموزش ربات",
                    icon = Icons.Default.School,
                    badgeCount = folderedKnowledgeEntries.size,
                    testTag = "catalog_subtab_knowledge"
                ),
                CompactNavItem(
                    id = "2",
                    label = stringResource(R.string.intel_tab_autoreply),
                    icon = Icons.Default.Bolt,
                    badgeCount = rules.count { it.active },
                    testTag = "catalog_subtab_autoreply"
                ),
                CompactNavItem(
                    id = "3",
                    label = stringResource(R.string.intel_tab_templates),
                    icon = Icons.Default.Description,
                    badgeCount = templates.size,
                    testTag = "catalog_subtab_templates"
                ),
                CompactNavItem(
                    id = "4",
                    label = stringResource(R.string.intel_tab_studio),
                    icon = Icons.Default.MovieFilter,
                    testTag = "catalog_subtab_studio"
                )
            ),
            selectedId = selectedSubTab.toString(),
            onSelect = { selectedSubTab = it.toIntOrNull() ?: 0 },
            containerTag = "catalog_knowledge_subtab_bar"
        )

        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxSize()
        ) {
            when (selectedSubTab) {
                0 -> when (productsState) {
                    is DataState.Loading -> AtelierLoadingState(
                        message = stringResource(R.string.state_loading_default)
                    )
                    is DataState.Error -> AtelierErrorState(
                        message = productsState.message,
                        onRetry = onRetryProducts
                    )
                    is DataState.Success -> CatalogScreen(
                        products = productsState.data,
                        contacts = contacts,
                        pendingChannelProducts = pendingChannelProducts,
                        productSourceChannelsRaw = botSettings.productSourceChannels,
                        configuredSourceChannels = botSettings.sourceChannelList(),
                        autoImportChannelProductsEnabled = botSettings.autoImportChannelProductsEnabled,
                        generatedCaption = generatedCaption,
                        isBusy = isBusy,
                        websiteApiUrl = botSettings.websiteApiUrl,
                        hasWebsiteApiKey = botSettings.websiteApiKey.isNotBlank(),
                        onSaveProduct = onSaveProduct,
                        onDeleteProduct = onDeleteProduct,
                        onGenerateCaption = onGenerateCaption,
                        onClearCaption = onClearCaption,
                        onSendToBale = onSendToBale,
                        onSyncWebsiteApi = onSyncWebsiteApi,
                        onAttachProductPhoto = onAttachProductPhoto,
                        onSeedSampleProducts = onSeedSampleProducts,
                        onSaveProductSourceChannels = onSaveProductSourceChannels,
                        onVerifyBaleChannel = onVerifyBaleChannel,
                        onScanBaleChannelsNow = onScanBaleChannelsNow,
                        onRefreshChannelAdminStatuses = onRefreshChannelAdminStatuses,
                        onExtractFromChannelPost = onExtractFromChannelPost,
                        onApprovePendingProduct = onApprovePendingProduct,
                        onApproveAllPendingProducts = onApproveAllPendingProducts,
                        onRejectPendingProduct = onRejectPendingProduct,
                        channelStatuses = channelStatuses,
                        channelLogs = channelLogs,
                        shopName = botSettings.shopName,
                        channelPostTemplateConfig = botSettings.channelPostTemplateConfig(),
                        channelPublishLogs = channelPublishLogs,
                        scheduledChannelPosts = scheduledChannelPosts,
                        onPublishProductToChannel = onPublishProductToChannel,
                        onScheduleProductToChannel = onScheduleProductToChannel,
                        onCancelScheduledChannelPost = onCancelScheduledChannelPost
                    )
                }

                1 -> LazyColumn(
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
                            onDeleteItem = onDeleteKnowledgeItem,
                            syncStatuses = knowledgeSyncStatuses,
                            pendingSyncCount = pendingKnowledgeSyncCount,
                            onSyncAllToServer = onSyncAllKnowledgeToServer
                        )
                    }
                }

                2 -> AutoReplyScreen(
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

                3 -> MessageTemplatesPanel(
                    templates = templates,
                    onSaveTemplate = onSaveTemplate,
                    onDeleteTemplate = onDeleteTemplate
                )

                else -> ContentStudioScreen(
                    shopName = botSettings.shopName,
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
            }
        }
    }
}
