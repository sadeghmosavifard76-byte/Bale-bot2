package com.example.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.AddPhotoAlternate
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Forum
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.Inbox
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.Photo
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import com.example.ui.components.CompactNavItem
import com.example.ui.components.CompactWrappingChipGroup
import com.example.ui.components.CompactWrappingTabBar
import com.example.ui.components.WrappingChipLabel
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import coil.compose.AsyncImage
import com.example.crm.CrmFolder
import com.example.crm.CrmIntelligence
import com.example.data.local.CustomerRecord
import com.example.data.local.database.entities.CrmCustomerMetaEntity
import com.example.data.local.database.entities.CustomerNeedProfileEntity
import com.example.data.local.database.entities.FollowUpScheduleEntity
import com.example.data.model.BotContact
import com.example.data.model.BroadcastCampaign
import com.example.data.model.ContactSegment
import com.example.data.model.CrmCustomerThread
import com.example.data.model.CrmLeadStage
import com.example.data.model.IncomingBaleMessage
import com.example.data.model.LeatherProduct
import com.example.service.BroadcastEngineState
import com.example.service.PollingServiceState
import com.example.ui.components.AtelierBannerHeader
import com.example.ui.components.leatherStitchBorder
import java.io.File

@Composable
fun BroadcastMediaScreen(
    contacts: List<BotContact>,
    broadcasts: List<BroadcastCampaign>,
    products: List<LeatherProduct>,
    crmThreads: List<CrmCustomerThread>,
    customerAnalysisMap: Map<String, String>,
    pollingServiceState: PollingServiceState,
    broadcastState: BroadcastEngineState,
    broadcastRateLimitMs: Long,
    isFetchingUpdates: Boolean,
    isLiveAutoResponderActive: Boolean,
    isRecordingVoice: Boolean,
    recordedVoicePreviewPath: String?,
    playingAudioKey: String?,
    isBusy: Boolean,
    onSetLiveAutoPolling: (Boolean) -> Unit,
    onLaunchBroadcast: (String, String, ContactSegment?, String, Uri?, String, String, File?, Long) -> Unit,
    onUpdateBroadcastRateLimit: (Long) -> Unit,
    onPauseBroadcast: () -> Unit,
    onResumeBroadcast: () -> Unit,
    onCancelBroadcast: () -> Unit,
    onFetchUpdates: (Boolean) -> Unit,
    onToggleStar: (String) -> Unit,
    onMarkRead: (String, Long) -> Unit,
    onMarkUnread: (String) -> Unit,
    onSendCrmReply: (String, String, String, String, LeatherProduct?, Uri?) -> Unit,
    onAiReplyToCustomer: (IncomingBaleMessage, Boolean) -> Unit,
    onAnalyzeCrmThread: (CrmCustomerThread) -> Unit,
    onStartVoiceRecording: () -> Unit,
    onStopVoiceRecordingForPreview: () -> Unit,
    onSendVoicePreview: (String, String, String, String) -> Unit,
    onDiscardVoicePreview: () -> Unit,
    onCancelVoiceRecording: () -> Unit,
    onTogglePlayAudio: (String, String) -> Unit,
    onAddContact: (BotContact) -> Unit,
    onDeleteContact: (String) -> Unit,
    onCheckChannelMembers: (String) -> Unit,
    customerNeedProfiles: Map<String, CustomerNeedProfileEntity> = emptyMap(),
    onSaveCustomerNeedProfile: (
        chatId: String,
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
    ) -> Unit = { _, _, _, _, _, _, _, _, _, _, _, _ -> },
    customersMap: Map<String, CustomerRecord> = emptyMap(),
    crmMetaMap: Map<String, CrmCustomerMetaEntity> = emptyMap(),
    followUpSchedulesMap: Map<String, FollowUpScheduleEntity> = emptyMap(),
    onSaveCrmMeta: (chatId: String, funnelStage: String, hotnessScore: Int, managerNotes: String, birthdayOptIn: Boolean) -> Unit = { _, _, _, _, _ -> },
    onStopFollowUp: (chatId: String) -> Unit = {},
    aiConsultantContent: (@Composable () -> Unit)? = null
) {
    var selectedSubTab by remember { mutableIntStateOf(0) }
    val unreadThreadsCount = remember(crmThreads) { crmThreads.count { it.isUnread } }

    BackHandler(enabled = selectedSubTab != 0) {
        selectedSubTab = 0
    }

    Column(modifier = Modifier.fillMaxSize()) {
        val tabItems = buildList {
            add(
                CompactNavItem(
                    id = "0",
                    label = if (unreadThreadsCount > 0) "صندوق جدید" else "صندوق و CRM",
                    icon = Icons.Default.Inbox,
                    badgeCount = if (unreadThreadsCount > 0) unreadThreadsCount else crmThreads.size,
                    testTag = "messaging_tab_crm"
                )
            )
            add(
                CompactNavItem(
                    id = "1",
                    label = "ارسال انبوه",
                    icon = Icons.AutoMirrored.Filled.Send,
                    testTag = "messaging_tab_broadcast"
                )
            )
            add(
                CompactNavItem(
                    id = "2",
                    label = "مخاطبین",
                    icon = Icons.Default.Groups,
                    badgeCount = contacts.size,
                    testTag = "messaging_tab_contacts"
                )
            )
            if (aiConsultantContent != null) {
                add(
                    CompactNavItem(
                        id = "3",
                        label = "مشاور AI",
                        icon = Icons.Default.AutoAwesome,
                        testTag = "chats_tab_ai"
                    )
                )
            }
        }
        CompactWrappingTabBar(
            items = tabItems,
            selectedId = selectedSubTab.toString(),
            onSelect = { selectedSubTab = it.toIntOrNull() ?: 0 },
            containerTag = "messaging_subtab_bar"
        )

        when (selectedSubTab) {
            0 -> CrmInboxTab(
                threads = crmThreads,
                products = products,
                customerAnalysisMap = customerAnalysisMap,
                pollingServiceState = pollingServiceState,
                isFetching = isFetchingUpdates,
                isLiveAutoActive = isLiveAutoResponderActive,
                isRecordingVoice = isRecordingVoice,
                recordedVoicePreviewPath = recordedVoicePreviewPath,
                playingAudioKey = playingAudioKey,
                isBusy = isBusy,
                onSetLiveAutoPolling = onSetLiveAutoPolling,
                onFetchUpdates = onFetchUpdates,
                onToggleStar = onToggleStar,
                onMarkRead = onMarkRead,
                onMarkUnread = onMarkUnread,
                onSendCrmReply = onSendCrmReply,
                onAiReplyToCustomer = onAiReplyToCustomer,
                onAnalyzeCrmThread = onAnalyzeCrmThread,
                onStartVoiceRecording = onStartVoiceRecording,
                onStopVoiceRecordingForPreview = onStopVoiceRecordingForPreview,
                onSendVoicePreview = onSendVoicePreview,
                onDiscardVoicePreview = onDiscardVoicePreview,
                onCancelVoiceRecording = onCancelVoiceRecording,
                onTogglePlayAudio = onTogglePlayAudio,
                customerNeedProfiles = customerNeedProfiles,
                onSaveCustomerNeedProfile = onSaveCustomerNeedProfile,
                customersMap = customersMap,
                crmMetaMap = crmMetaMap,
                followUpSchedulesMap = followUpSchedulesMap,
                onSaveCrmMeta = onSaveCrmMeta,
                onStopFollowUp = onStopFollowUp
            )
            1 -> BulkBroadcastTab(
                contacts = contacts,
                crmThreads = crmThreads,
                broadcasts = broadcasts,
                broadcastState = broadcastState,
                rateLimitMs = broadcastRateLimitMs,
                isRecordingVoice = isRecordingVoice,
                recordedVoicePreviewPath = recordedVoicePreviewPath,
                playingAudioKey = playingAudioKey,
                onLaunchBroadcast = onLaunchBroadcast,
                onUpdateRateLimit = onUpdateBroadcastRateLimit,
                onPauseBroadcast = onPauseBroadcast,
                onResumeBroadcast = onResumeBroadcast,
                onCancelBroadcast = onCancelBroadcast,
                onStartVoiceRecording = onStartVoiceRecording,
                onStopVoiceRecordingForPreview = onStopVoiceRecordingForPreview,
                onDiscardVoicePreview = onDiscardVoicePreview,
                onCancelVoiceRecording = onCancelVoiceRecording,
                onTogglePlayAudio = onTogglePlayAudio
            )
            2 -> ContactsManagerTab(
                contacts = contacts,
                onAddContact = onAddContact,
                onDeleteContact = onDeleteContact,
                onCheckChannelMembers = onCheckChannelMembers
            )
            3 -> aiConsultantContent?.invoke()
        }
    }
}

@Composable
private fun CrmInboxTab(
    threads: List<CrmCustomerThread>,
    products: List<LeatherProduct>,
    customerAnalysisMap: Map<String, String>,
    pollingServiceState: PollingServiceState,
    isFetching: Boolean,
    isLiveAutoActive: Boolean,
    isRecordingVoice: Boolean,
    recordedVoicePreviewPath: String?,
    playingAudioKey: String?,
    isBusy: Boolean,
    onSetLiveAutoPolling: (Boolean) -> Unit,
    onFetchUpdates: (Boolean) -> Unit,
    onToggleStar: (String) -> Unit,
    onMarkRead: (String, Long) -> Unit,
    onMarkUnread: (String) -> Unit,
    onSendCrmReply: (String, String, String, String, LeatherProduct?, Uri?) -> Unit,
    onAiReplyToCustomer: (IncomingBaleMessage, Boolean) -> Unit,
    onAnalyzeCrmThread: (CrmCustomerThread) -> Unit,
    onStartVoiceRecording: () -> Unit,
    onStopVoiceRecordingForPreview: () -> Unit,
    onSendVoicePreview: (String, String, String, String) -> Unit,
    onDiscardVoicePreview: () -> Unit,
    onCancelVoiceRecording: () -> Unit,
    onTogglePlayAudio: (String, String) -> Unit,
    customerNeedProfiles: Map<String, CustomerNeedProfileEntity> = emptyMap(),
    onSaveCustomerNeedProfile: (
        chatId: String,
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
    ) -> Unit = { _, _, _, _, _, _, _, _, _, _, _, _ -> },
    customersMap: Map<String, CustomerRecord> = emptyMap(),
    crmMetaMap: Map<String, CrmCustomerMetaEntity> = emptyMap(),
    followUpSchedulesMap: Map<String, FollowUpScheduleEntity> = emptyMap(),
    onSaveCrmMeta: (chatId: String, funnelStage: String, hotnessScore: Int, managerNotes: String, birthdayOptIn: Boolean) -> Unit = { _, _, _, _, _ -> },
    onStopFollowUp: (chatId: String) -> Unit = {}
) {
    var searchQuery by remember { mutableStateOf("") }
    var selectedFolder by remember { mutableStateOf(CrmFolder.ALL) }
    var activeChatId by remember { mutableStateOf<String?>(null) }

    val activeThread = remember(threads, activeChatId) {
        activeChatId?.let { id -> threads.firstOrNull { it.chatId == id } }
    }

    val folderCounts = remember(threads) {
        CrmFolder.entries.associateWith { folder ->
            CrmIntelligence.filterByFolder(threads, folder).size
        }
    }

    val filteredThreads = remember(threads, searchQuery, selectedFolder) {
        val folderItems = CrmIntelligence.filterByFolder(threads, selectedFolder)
        val q = searchQuery.trim().lowercase()
        if (q.isEmpty()) {
            folderItems
        } else {
            folderItems.filter { t ->
                val p = t.extractedProfile
                t.displayName.lowercase().contains(q) ||
                    t.username.lowercase().contains(q) ||
                    t.lastMessageText.lowercase().contains(q) ||
                    t.primaryTopic.faLabel.lowercase().contains(q) ||
                    p.phones.any { it.contains(q) } ||
                    p.sizes.any { it.contains(q) } ||
                    p.colors.any { it.lowercase().contains(q) } ||
                    p.products.any { it.lowercase().contains(q) }
            }
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Luxury Live Auto-Responder Control Banner
        item {
            AtelierBannerHeader(
                badge = if (isLiveAutoActive) "● سرویس پس‌زمینه پاسخگو فعال است" else "صندوق پیام ۶ پوشه‌ای و CRM هوشمند",
                title = "پرونده یکتای مشتریان و Lead Score",
                subtitle = "استخراج خودکار موبایل، سایز ۳۵ تا ۴۷، رنگ و روش پرداخت + پخش Media3 و ضبط AAC با پیش‌شنود.",
                icon = Icons.Default.Forum
            )
        }

        // Live Background Service + Android 15 dataSync/WorkManager transparent status card
        item {
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .leatherStitchBorder(cornerRadius = 18.dp),
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "سرویس پس‌زمینه پاسخگوی خودکار بله (dataSync)",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "بدون اینترنت پیامی از بله نمی‌رسد؛ روشن ماندن سرویس یعنی پس از وصل شدن اینترنت، دریافت پیام‌ها و ارسال صف پیام‌ها (با فیلتر ضدتکرار) خودکار ادامه می‌یابد.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        Switch(
                            checked = isLiveAutoActive,
                            onCheckedChange = onSetLiveAutoPolling,
                            modifier = Modifier.testTag("crm_live_auto_switch")
                        )
                    }

                    val hasPollingError = pollingServiceState.lastErrorFa.isNotBlank()
                    val isOfflineWhileRunning = pollingServiceState.running && !pollingServiceState.isNetworkAvailable
                    if (pollingServiceState.running ||
                        pollingServiceState.timedOutByAndroid15 ||
                        pollingServiceState.workManagerFallbackActive ||
                        pollingServiceState.statusNoteFa.isNotBlank() ||
                        pollingServiceState.queuedOutboundCount > 0 ||
                        hasPollingError
                    ) {
                        val containerColor = when {
                            pollingServiceState.timedOutByAndroid15 || hasPollingError || isOfflineWhileRunning ->
                                MaterialTheme.colorScheme.errorContainer
                            pollingServiceState.workManagerFallbackActive ->
                                MaterialTheme.colorScheme.secondaryContainer
                            else -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
                        }
                        val contentColor = when {
                            pollingServiceState.timedOutByAndroid15 || hasPollingError || isOfflineWhileRunning ->
                                MaterialTheme.colorScheme.onErrorContainer
                            pollingServiceState.workManagerFallbackActive ->
                                MaterialTheme.colorScheme.onSecondaryContainer
                            else -> MaterialTheme.colorScheme.onPrimaryContainer
                        }
                        Surface(
                            color = containerColor,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("polling_service_status_banner")
                        ) {
                            Column(
                                modifier = Modifier.padding(10.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Icon(
                                        imageVector = if (pollingServiceState.timedOutByAndroid15 || hasPollingError || isOfflineWhileRunning) Icons.Default.Info else Icons.Default.Shield,
                                        contentDescription = null,
                                        tint = contentColor,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    val queueSuffix = if (pollingServiceState.queuedOutboundCount > 0) {
                                        " | صف ارسال مجدد: ${pollingServiceState.queuedOutboundCount}"
                                    } else {
                                        ""
                                    }
                                    Text(
                                        text = when {
                                            pollingServiceState.timedOutByAndroid15 ->
                                                "سقف زمانی dataSync اندروید ۱۵ — ادامه با WorkManager$queueSuffix"
                                            isOfflineWhileRunning ->
                                                "اینترنت قطع است — سرویس زنده و در انتظار اتصال مجدد$queueSuffix"
                                            hasPollingError ->
                                                "هشدار پاسخگوی خودکار • بررسی‌شده: ${pollingServiceState.processedCount} | پاسخ‌داده‌شده: ${pollingServiceState.autoRepliedCount}$queueSuffix"
                                            pollingServiceState.workManagerFallbackActive ->
                                                "حالت پشتیبان WorkManager فعال است$queueSuffix"
                                            else ->
                                                "پایش زنده فعال • بررسی‌شده: ${pollingServiceState.processedCount} | پاسخ‌داده‌شده: ${pollingServiceState.autoRepliedCount}$queueSuffix"
                                        },
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = contentColor
                                    )
                                }
                                if (pollingServiceState.statusNoteFa.isNotBlank()) {
                                    Text(
                                        text = pollingServiceState.statusNoteFa,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = contentColor
                                    )
                                }
                            }
                        }
                    }

                    Button(
                        onClick = { onFetchUpdates(true) },
                        enabled = !isFetching,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("fetch_bale_updates_btn"),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        if (isFetching) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                color = MaterialTheme.colorScheme.onPrimary,
                                strokeWidth = 2.dp
                            )
                        } else {
                            Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                        }
                        Spacer(Modifier.width(8.dp))
                        Text("دریافت پیام‌ها و پاسخ خودکار همین الان")
                    }
                }
            }
        }

        // Search input
        item {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = { Text("جستجو در نام، موبایل، سایز، رنگ یا پیام مشتری…") },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                trailingIcon = {
                    if (searchQuery.isNotEmpty()) {
                        IconButton(onClick = { searchQuery = "" }) {
                            Icon(Icons.Default.Clear, contentDescription = "پاک کردن جستجو")
                        }
                    }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("crm_search_input"),
                singleLine = true,
                shape = RoundedCornerShape(16.dp)
            )
        }

        // Bazoyar CRM Insight Card: Most Frequent Customer Message Reasons (Page 7)
        if (threads.isNotEmpty()) {
            item {
                val topReasons = remember(threads) {
                    threads
                        .groupingBy { it.primaryTopic }
                        .eachCount()
                        .entries
                        .sortedByDescending { it.value }
                        .take(3)
                }
                val totalThreads = threads.size.coerceAtLeast(1)
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .leatherStitchBorder(cornerRadius = 18.dp)
                        .testTag("crm_top_reasons_card"),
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
                            Text(
                                text = "پرتکرارترین دلیل پیام مشتریان",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold
                            )
                            Surface(
                                color = MaterialTheme.colorScheme.tertiaryContainer,
                                shape = RoundedCornerShape(99.dp)
                            ) {
                                Text(
                                    text = "${threads.size} گفتگو",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onTertiaryContainer,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                )
                            }
                        }
                        topReasons.forEach { (topic, count) ->
                            val ratio = count.toFloat() / totalThreads.toFloat()
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        text = topic.faLabel,
                                        style = MaterialTheme.typography.bodySmall,
                                        fontWeight = FontWeight.Medium
                                    )
                                    Text(
                                        text = "$count مشتری (${(ratio * 100).toInt()}٪)",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.primary,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                                LinearProgressIndicator(
                                    progress = { ratio.coerceIn(0.05f, 1f) },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(6.dp)
                                        .clip(RoundedCornerShape(99.dp)),
                                    color = MaterialTheme.colorScheme.primary,
                                    trackColor = MaterialTheme.colorScheme.primaryContainer
                                )
                            }
                        }
                    }
                }
            }
        }

        // Six CRM Inbox Folders (wrapping grid, zero horizontal scroll)
        item {
            CompactWrappingChipGroup(
                horizontalSpacing = 6.dp,
                verticalSpacing = 4.dp,
                modifier = Modifier.testTag("crm_folders_wrap_group")
            ) {
                CrmFolder.entries.forEach { folder ->
                    val count = folderCounts[folder] ?: 0
                    FilterChip(
                        selected = selectedFolder == folder,
                        onClick = { selectedFolder = folder },
                        label = { WrappingChipLabel("${folder.faLabel} ($count)") },
                        modifier = Modifier.testTag("crm_folder_${folder.name.lowercase()}")
                    )
                }
            }
        }

        if (filteredThreads.isEmpty()) {
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            Icons.Default.Inbox,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(38.dp)
                        )
                        Text(
                            text = if (selectedFolder == CrmFolder.ALL && searchQuery.isBlank()) {
                                "هنوز پرونده مشتری ثبت نشده است"
                            } else {
                                "در پوشه «${selectedFolder.faLabel}» پرونده‌ای یافت نشد"
                            },
                            style = MaterialTheme.typography.titleSmall
                        )
                        Text(
                            "کلید سرویس پس‌زمینه را روشن کنید یا دکمه دریافت پیام‌ها را بزنید تا مشتریان بله با Lead Score و استخراج هوشمند اینجا ثبت شوند.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        } else {
            items(filteredThreads, key = { it.chatId }) { thread ->
                CrmCustomerCard(
                    thread = thread,
                    onToggleStar = { onToggleStar(thread.chatId) },
                    onClick = {
                        onMarkRead(thread.chatId, thread.lastMessageEpoch)
                        activeChatId = thread.chatId
                    }
                )
            }
        }
    }

    activeThread?.let { thread ->
        CrmThreadDetailDialog(
            thread = thread,
            products = products,
            aiAnalysis = customerAnalysisMap[thread.chatId],
            isBusy = isBusy,
            isRecordingVoice = isRecordingVoice,
            recordedVoicePreviewPath = recordedVoicePreviewPath,
            playingAudioKey = playingAudioKey,
            onDismiss = { activeChatId = null },
            onToggleStar = { onToggleStar(thread.chatId) },
            onMarkUnread = {
                onMarkUnread(thread.chatId)
                activeChatId = null
            },
            onAnalyzeCustomer = { onAnalyzeCrmThread(thread) },
            onSendReply = { text, product, uri ->
                onSendCrmReply(thread.chatId, thread.displayName, thread.username, text, product, uri)
            },
            onSendAiReply = { msg, voice ->
                onAiReplyToCustomer(msg, voice)
            },
            onStartVoiceRecording = onStartVoiceRecording,
            onStopVoiceRecordingForPreview = onStopVoiceRecordingForPreview,
            onSendVoicePreview = { caption ->
                onSendVoicePreview(thread.chatId, thread.displayName, thread.username, caption)
            },
            onDiscardVoicePreview = onDiscardVoicePreview,
            onCancelVoiceRecording = onCancelVoiceRecording,
            onTogglePlayAudio = onTogglePlayAudio,
            needProfile = customerNeedProfiles[thread.chatId],
            onSaveNeedProfile = { recipient, gender, age, prodType, usage, priority, color, size, carry, budget, neededBy ->
                onSaveCustomerNeedProfile(
                    thread.chatId,
                    recipient, gender, age, prodType, usage, priority,
                    color, size, carry, budget, neededBy
                )
            },
            customerCode = customersMap[thread.chatId]?.customerCode.orEmpty(),
            customerRecord = customersMap[thread.chatId],
            crmMeta = crmMetaMap[thread.chatId],
            followUpSchedule = followUpSchedulesMap[thread.chatId],
            onSaveCrmMeta = { stage, hotness, notes, birthdayOptIn ->
                onSaveCrmMeta(thread.chatId, stage, hotness, notes, birthdayOptIn)
            },
            onStopFollowUp = { onStopFollowUp(thread.chatId) }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CrmCustomerCard(
    thread: CrmCustomerThread,
    onToggleStar: () -> Unit,
    onClick: () -> Unit
) {
    val stageColor = when (thread.leadStage) {
        CrmLeadStage.HOT_LEAD -> MaterialTheme.colorScheme.error
        CrmLeadStage.REPEAT_VIP -> MaterialTheme.colorScheme.tertiary
        CrmLeadStage.INTERESTED -> MaterialTheme.colorScheme.secondary
        CrmLeadStage.NEW_INQUIRY -> MaterialTheme.colorScheme.primary
    }
    val scoreBg = when {
        thread.leadScore >= 70 -> MaterialTheme.colorScheme.errorContainer
        thread.leadScore >= 45 -> MaterialTheme.colorScheme.tertiaryContainer
        else -> MaterialTheme.colorScheme.primaryContainer
    }
    val scoreFg = when {
        thread.leadScore >= 70 -> MaterialTheme.colorScheme.onErrorContainer
        thread.leadScore >= 45 -> MaterialTheme.colorScheme.onTertiaryContainer
        else -> MaterialTheme.colorScheme.onPrimaryContainer
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .leatherStitchBorder(cornerRadius = 18.dp)
            .testTag("crm_customer_card_${thread.chatId}"),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (thread.isUnread) {
                MaterialTheme.colorScheme.surfaceContainerHigh
            } else {
                MaterialTheme.colorScheme.surface
            }
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = if (thread.isUnread) 2.dp else 1.dp)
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
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (thread.isUnread) {
                        Box(
                            modifier = Modifier
                                .size(10.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.primary)
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = thread.displayName,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = if (thread.isUnread) FontWeight.ExtraBold else FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "chat_id: ${thread.chatId}" +
                                if (thread.username.isNotBlank()) " • @${thread.username}" else "",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    Surface(
                        color = scoreBg,
                        shape = RoundedCornerShape(99.dp)
                    ) {
                        Text(
                            text = "امتیاز ${thread.leadScore}",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = scoreFg,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                        )
                    }
                    IconButton(
                        onClick = onToggleStar,
                        modifier = Modifier.testTag("crm_card_star_${thread.chatId}")
                    ) {
                        Icon(
                            imageVector = if (thread.isStarred) Icons.Default.Star else Icons.Default.StarBorder,
                            contentDescription = if (thread.isStarred) "حذف ستاره" else "ستاره‌دار کردن مشتری",
                            tint = if (thread.isStarred) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            // Stage + Topic + Unread + Media Indicators
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Surface(
                    color = stageColor.copy(alpha = 0.14f),
                    shape = RoundedCornerShape(99.dp)
                ) {
                    Text(
                        text = thread.leadStage.faLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = stageColor,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                    )
                }
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    shape = RoundedCornerShape(99.dp)
                ) {
                    Text(
                        text = "${thread.totalMessageCount} پیام • ${thread.primaryTopic.faLabel}",
                        style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                    )
                }
                if (thread.isUnread && thread.unreadCount > 0) {
                    Surface(
                        color = MaterialTheme.colorScheme.primary,
                        shape = RoundedCornerShape(99.dp)
                    ) {
                        Text(
                            text = "${thread.unreadCount} جدید",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                        )
                    }
                }
                if (thread.voiceCount > 0) {
                    Icon(
                        Icons.Default.Mic,
                        contentDescription = "دارای پیام صوتی",
                        tint = MaterialTheme.colorScheme.tertiary,
                        modifier = Modifier.size(16.dp)
                    )
                }
                if (thread.photoCount > 0) {
                    Icon(
                        Icons.Default.Photo,
                        contentDescription = "دارای عکس",
                        tint = MaterialTheme.colorScheme.secondary,
                        modifier = Modifier.size(16.dp)
                    )
                }
                if (thread.autoRepliedCount > 0) {
                    Icon(
                        Icons.Default.AutoAwesome,
                        contentDescription = "پاسخ خودکار داده شده",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }

            // Quick auto-extracted profile badges (phone, size, color, payment)
            val profile = thread.extractedProfile
            val extractedSummary = buildList {
                profile.phones.firstOrNull()?.let { add("📱 $it") }
                if (profile.sizes.isNotEmpty()) add("👟 سایز ${profile.sizes.joinToString("، ")}")
                profile.colors.firstOrNull()?.let { add("🎨 $it") }
                profile.paymentMethods.firstOrNull()?.let { add("💳 $it") }
            }
            if (extractedSummary.isNotEmpty()) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    extractedSummary.forEach { badge ->
                        Surface(
                            color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.7f),
                            shape = RoundedCornerShape(8.dp)
                        ) {
                            Text(
                                text = badge,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                            )
                        }
                    }
                }
            }

            Text(
                text = thread.lastMessageText,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )

            Text(
                text = "مشاهده پرونده کامل، مشاوره AI بستن فروش و ارسال متن/عکس/ویس ←",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.tertiary
            )
        }
    }
}

@Composable
private fun BulkBroadcastTab(
    contacts: List<BotContact>,
    crmThreads: List<CrmCustomerThread>,
    broadcasts: List<BroadcastCampaign>,
    broadcastState: BroadcastEngineState,
    rateLimitMs: Long,
    isRecordingVoice: Boolean,
    recordedVoicePreviewPath: String?,
    playingAudioKey: String?,
    onLaunchBroadcast: (String, String, ContactSegment?, String, Uri?, String, String, File?, Long) -> Unit,
    onUpdateRateLimit: (Long) -> Unit,
    onPauseBroadcast: () -> Unit,
    onResumeBroadcast: () -> Unit,
    onCancelBroadcast: () -> Unit,
    onStartVoiceRecording: () -> Unit,
    onStopVoiceRecordingForPreview: () -> Unit,
    onDiscardVoicePreview: () -> Unit,
    onCancelVoiceRecording: () -> Unit,
    onTogglePlayAudio: (String, String) -> Unit
) {
    val context = LocalContext.current
    var title by remember { mutableStateOf("") }
    var messageText by remember { mutableStateOf("") }
    var selectedSegment by remember { mutableStateOf<ContactSegment?>(null) }
    var extraChatIds by remember { mutableStateOf("") }
    var selectedPhotoUri by remember { mutableStateOf<Uri?>(null) }
    var photoUrlFallback by remember { mutableStateOf("") }
    var paymentUrl by remember { mutableStateOf("") }
    var showPreviewConfirmDialog by remember { mutableStateOf(false) }
    var showMicRationaleDialog by remember { mutableStateOf(false) }

    val rateLimitOptions = remember { listOf(300L, 500L, 1000L, 2000L) }

    // Zero-permission Android Photo Picker
    val photoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) selectedPhotoUri = uri
    }

    // Just-in-time RECORD_AUDIO launcher for optional voice broadcast
    val micPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) onStartVoiceRecording()
    }

    val deduplicatedRecipients = remember(contacts, selectedSegment, extraChatIds) {
        val savedIds = contacts
            .filter { selectedSegment == null || it.segmentEnum() == selectedSegment }
            .map { it.chatId.trim() }
        val extraIds = extraChatIds.split(",", "،", "\n", " ")
            .map { it.trim() }
            .filter { it.isNotEmpty() }
        (savedIds + extraIds).filter { it.isNotBlank() }.distinct()
    }

    val attachedVoiceFile = remember(recordedVoicePreviewPath) {
        recordedVoicePreviewPath?.let { File(it) }?.takeIf { it.exists() && it.length() > 0L }
    }

    val hasAnyContent = messageText.isNotBlank() ||
        selectedPhotoUri != null ||
        photoUrlFallback.isNotBlank() ||
        attachedVoiceFile != null

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Active / Paused Campaign Live Controller Card
        if (broadcastState.running || broadcastState.canResume || broadcastState.lastNoteFa.isNotBlank()) {
            item {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .leatherStitchBorder(cornerRadius = 18.dp)
                        .testTag("broadcast_live_status_card"),
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = if (broadcastState.paused) {
                            MaterialTheme.colorScheme.secondaryContainer
                        } else {
                            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f)
                        }
                    )
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = when {
                                broadcastState.running -> "در حال ارسال انبوه: ${broadcastState.title}"
                                broadcastState.canResume -> "ارسال انبوه متوقف‌شده (قابل ادامه بدون تکرار): ${broadcastState.title}"
                                else -> "وضعیت آخرین ارسال انبوه"
                            },
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold
                        )

                        if (broadcastState.total > 0) {
                            val ratio = ((broadcastState.sent + broadcastState.failed).toFloat() / broadcastState.total.toFloat())
                                .coerceIn(0f, 1f)
                            LinearProgressIndicator(
                                progress = { ratio },
                                modifier = Modifier.fillMaxWidth()
                            )
                            Text(
                                text = "موفق: ${broadcastState.sent} | ناموفق: ${broadcastState.failed} از ${broadcastState.total} | فاصله نرخ: ${broadcastState.rateLimitDelayMs}ms" +
                                    if (broadcastState.rateLimitHits > 0) " | رعایت ۴۲۹: ${broadcastState.rateLimitHits} بار" else "",
                                style = MaterialTheme.typography.bodySmall
                            )
                        }

                        if (broadcastState.lastNoteFa.isNotBlank()) {
                            Text(
                                text = broadcastState.lastNoteFa,
                                style = MaterialTheme.typography.bodySmall,
                                color = if (broadcastState.failed > 0 && !broadcastState.running) {
                                    MaterialTheme.colorScheme.error
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                }
                            )
                        }

                        if (broadcastState.failureReasons.isNotEmpty() && !broadcastState.running) {
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                broadcastState.failureReasons.entries.take(3).forEach { (target, reason) ->
                                    Text(
                                        text = "• $target: $reason",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.error
                                    )
                                }
                            }
                        }

                        if (broadcastState.running || broadcastState.canResume) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                if (broadcastState.running) {
                                    FilledTonalButton(
                                        onClick = onPauseBroadcast,
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(48.dp)
                                            .testTag("pause_broadcast_button"),
                                        shape = RoundedCornerShape(12.dp)
                                    ) {
                                        Icon(Icons.Default.Pause, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text("توقف موقت")
                                    }
                                } else if (broadcastState.canResume) {
                                    Button(
                                        onClick = onResumeBroadcast,
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(48.dp)
                                            .testTag("resume_broadcast_button"),
                                        shape = RoundedCornerShape(12.dp)
                                    ) {
                                        Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text("ادامه ارسال")
                                    }
                                }

                                OutlinedButton(
                                    onClick = onCancelBroadcast,
                                    modifier = Modifier
                                        .height(48.dp)
                                        .testTag("cancel_broadcast_button"),
                                    shape = RoundedCornerShape(12.dp)
                                ) {
                                    Icon(Icons.Default.Close, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("لغو")
                                }
                            }
                        }
                    }
                }
            }
        }

        // Campaign Composer Card
        item {
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .leatherStitchBorder(cornerRadius = 20.dp),
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "ارسال انبوه هوشمند (متن، عکس، ویس و دکمه پرداخت)",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    OutlinedTextField(
                        value = title,
                        onValueChange = { title = it },
                        label = { Text("عنوان کمپین (مثلاً جشنواره چرم طبیعی پاییز)") },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("broadcast_title_input"),
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = messageText,
                        onValueChange = { messageText = it },
                        label = { Text("متن پیام یا کپشن عکس/ویس") },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("broadcast_message_input"),
                        minLines = 3
                    )

                    // Photo Picker & Voice Attachment Row
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        FilledTonalButton(
                            onClick = {
                                photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                            },
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("pick_broadcast_photo_btn"),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Icon(Icons.Default.AddPhotoAlternate, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(
                                if (selectedPhotoUri != null) "تغییر عکس" else "عکس گالری",
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        if (!isRecordingVoice) {
                            FilledTonalButton(
                                onClick = {
                                    val granted = ContextCompat.checkSelfPermission(
                                        context,
                                        Manifest.permission.RECORD_AUDIO
                                    ) == PackageManager.PERMISSION_GRANTED
                                    if (granted) {
                                        onStartVoiceRecording()
                                    } else {
                                        showMicRationaleDialog = true
                                    }
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("record_broadcast_voice_btn"),
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Icon(Icons.Default.Mic, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(4.dp))
                                Text(
                                    if (attachedVoiceFile != null) "ضبط مجدد ویس" else "ضبط ویس",
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        } else {
                            Button(
                                onClick = onStopVoiceRecordingForPreview,
                                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("stop_broadcast_voice_btn"),
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Icon(Icons.Default.Stop, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("توقف ضبط")
                            }
                        }
                    }

                    if (isRecordingVoice) {
                        Surface(
                            color = MaterialTheme.colorScheme.errorContainer,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = "🔴 در حال ضبط پیام صوتی کمپین (AAC/M4A)…",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onErrorContainer
                                )
                                TextButton(onClick = onCancelVoiceRecording) {
                                    Text("انصراف")
                                }
                            }
                        }
                    }

                    // Voice Preview Card (Media3)
                    if (attachedVoiceFile != null) {
                        val previewKey = "broadcast_voice_preview"
                        val isPlaying = playingAudioKey == previewKey
                        Surface(
                            color = MaterialTheme.colorScheme.tertiaryContainer,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(
                                        Icons.Default.GraphicEq,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onTertiaryContainer
                                    )
                                    Text(
                                        text = "ویس کمپین آماده ارسال (${attachedVoiceFile.length() / 1024} KB)",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onTertiaryContainer
                                    )
                                }
                                Row {
                                    IconButton(onClick = { onTogglePlayAudio(previewKey, attachedVoiceFile.absolutePath) }) {
                                        Icon(
                                            imageVector = if (isPlaying) Icons.Default.Stop else Icons.Default.PlayArrow,
                                            contentDescription = if (isPlaying) "توقف پیش‌شنود" else "پخش پیش‌شنود ویس"
                                        )
                                    }
                                    IconButton(onClick = onDiscardVoicePreview) {
                                        Icon(Icons.Default.DeleteOutline, contentDescription = "حذف ویس کمپین")
                                    }
                                }
                            }
                        }
                    }

                    // Photo Preview or URL Fallback
                    if (selectedPhotoUri != null) {
                        Box(modifier = Modifier.fillMaxWidth()) {
                            AsyncImage(
                                model = selectedPhotoUri,
                                contentDescription = "پیش‌نمایش عکس کمپین",
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(160.dp)
                                    .clip(RoundedCornerShape(14.dp)),
                                contentScale = ContentScale.Crop
                            )
                            IconButton(
                                onClick = { selectedPhotoUri = null },
                                modifier = Modifier.align(Alignment.TopEnd)
                            ) {
                                Surface(shape = CircleShape, color = MaterialTheme.colorScheme.surface.copy(alpha = 0.85f)) {
                                    Icon(
                                        Icons.Default.Clear,
                                        contentDescription = "حذف عکس انتخاب‌شده",
                                        modifier = Modifier.padding(4.dp)
                                    )
                                }
                            }
                        }
                    } else {
                        OutlinedTextField(
                            value = photoUrlFallback,
                            onValueChange = { photoUrlFallback = it },
                            label = { Text("یا آدرس HTTPS عکس محصول (اختیاری)") },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true
                        )
                    }

                    OutlinedTextField(
                        value = paymentUrl,
                        onValueChange = { paymentUrl = it },
                        label = { Text("لینک دکمه شیشه‌ای پرداخت/سفارش (اختیاری)") },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true
                    )

                    // Target Segment Chips
                    Text(
                        text = "سگمنت مخاطبین هدف (${deduplicatedRecipients.size} گیرنده یکتا بدون تکرار):",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold
                    )
                    CompactWrappingChipGroup(horizontalSpacing = 6.dp, verticalSpacing = 4.dp) {
                        FilterChip(
                            selected = selectedSegment == null,
                            onClick = { selectedSegment = null },
                            label = { WrappingChipLabel("همه (${contacts.size})") }
                        )
                        ContactSegment.entries.forEach { seg ->
                            val segCount = contacts.count { it.segmentEnum() == seg }
                            FilterChip(
                                selected = selectedSegment == seg,
                                onClick = { selectedSegment = if (selectedSegment == seg) null else seg },
                                label = { WrappingChipLabel("${seg.faLabel} ($segCount)") },
                                modifier = Modifier.testTag("broadcast_segment_${seg.name.lowercase()}")
                            )
                        }
                    }

                    OutlinedTextField(
                        value = extraChatIds,
                        onValueChange = { extraChatIds = it },
                        label = { Text("شناسه‌های چت یا @کانال اضافی (با کاما جدا کنید)") },
                        supportingText = {
                            Text(
                                "برای کاربر شخصی از شناسه عددی chat_id (یا @آیدی مشتری موجود در CRM) و برای کانال از @آیدی کانال با مجوز «ارسال پیام» ربات استفاده کنید.",
                                style = MaterialTheme.typography.labelSmall
                            )
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("broadcast_extra_chatids_input"),
                        singleLine = true
                    )

                    if (crmThreads.isNotEmpty()) {
                        FilledTonalButton(
                            onClick = {
                                val existing = extraChatIds.split(",", "،", "\n", " ")
                                    .map { it.trim() }
                                    .filter { it.isNotEmpty() }
                                val merged = (existing + crmThreads.map { it.chatId.trim() })
                                    .filter { it.isNotBlank() }
                                    .distinct()
                                extraChatIds = merged.joinToString("، ")
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("broadcast_add_crm_customers_btn"),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Icon(Icons.Default.Groups, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("افزودن خودکار ${crmThreads.size} مشتری صندوق CRM با chat_id عددی")
                        }
                    }

                    // Configurable Rate Limiter
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            Icons.Default.Speed,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = "محدودکننده نرخ ارسال (Rate Limiter + رعایت خطای ۴۲۹):",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    CompactWrappingChipGroup(horizontalSpacing = 6.dp, verticalSpacing = 4.dp) {
                        rateLimitOptions.forEach { ms ->
                            FilterChip(
                                selected = rateLimitMs == ms,
                                onClick = { onUpdateRateLimit(ms) },
                                label = {
                                    WrappingChipLabel(
                                        when (ms) {
                                            300L -> "سریع (300ms)"
                                            500L -> "متعادل (500ms)"
                                            1000L -> "ایمن (1s)"
                                            else -> "بسیار ایمن (2s)"
                                        }
                                    )
                                },
                                modifier = Modifier.testTag("rate_limit_chip_$ms")
                            )
                        }
                    }

                    Button(
                        onClick = { showPreviewConfirmDialog = true },
                        enabled = !broadcastState.running && hasAnyContent && deduplicatedRecipients.isNotEmpty(),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp)
                            .testTag("send_broadcast_button"),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Icon(Icons.AutoMirrored.Filled.Send, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("پیش‌نمایش و تأیید ارسال انبوه (${deduplicatedRecipients.size} گیرنده)")
                    }
                }
            }
        }

        // Broadcast Logs History (Room table: broadcast_logs)
        if (broadcasts.isNotEmpty()) {
            item {
                Text(
                    text = "گزارش کمپین‌های ثبت‌شده (broadcast_logs)",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
            }
            items(broadcasts.sortedByDescending { it.createdAt?.seconds ?: 0L }, key = { it.id }) { bc ->
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = bc.title,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.weight(1f)
                            )
                            Surface(
                                color = MaterialTheme.colorScheme.secondaryContainer,
                                shape = RoundedCornerShape(99.dp)
                            ) {
                                Text(
                                    text = bc.statusEnum().faLabel,
                                    style = MaterialTheme.typography.labelSmall,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                )
                            }
                        }
                        if (bc.messageText.isNotBlank()) {
                            Text(bc.messageText, style = MaterialTheme.typography.bodySmall, maxLines = 2)
                        }
                        Text(
                            text = "سگمنت: ${bc.category} | موفق: ${bc.deliveredCount} | ناموفق: ${bc.failedCount} | کل: ${bc.recipientCount}" +
                                if (bc.hasPhoto) " | با رسانه" else "",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }

    // Preview & Confirm Dialog BEFORE dispatching bulk messages
    if (showPreviewConfirmDialog) {
        val attachments = buildList {
            if (messageText.isNotBlank()) add("متن پیام")
            if (selectedPhotoUri != null || photoUrlFallback.isNotBlank()) add("عکس محصول")
            if (attachedVoiceFile != null) add("ویس ضبط‌شده (AAC)")
            if (paymentUrl.isNotBlank()) add("دکمه شیشه‌ای پرداخت")
        }.joinToString(" + ")

        AlertDialog(
            onDismissRequest = { showPreviewConfirmDialog = false },
            title = { Text("پیش‌نمایش و تأیید ارسال انبوه", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "عنوان: ${title.ifBlank { "کمپین پیام انبوه بله" }}",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "سگمنت هدف: ${selectedSegment?.faLabel ?: "همه مخاطبین"}",
                        style = MaterialTheme.typography.bodySmall
                    )
                    Text(
                        text = "تعداد گیرندگان یکتا (بدون تکرار): ${deduplicatedRecipients.size} نفر/کانال",
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Text(
                        text = "محتوای ارسالی: $attachments",
                        style = MaterialTheme.typography.bodySmall
                    )
                    Text(
                        text = "نرخ ارسال: هر ${rateLimitMs}ms با رعایت خودکار خطای ۴۲۹ و قابلیت توقف/ادامه.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (messageText.isNotBlank()) {
                        HorizontalDivider()
                        Text(
                            text = messageText.take(240),
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 4,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        showPreviewConfirmDialog = false
                        onLaunchBroadcast(
                            title,
                            messageText,
                            selectedSegment,
                            extraChatIds,
                            selectedPhotoUri,
                            photoUrlFallback,
                            paymentUrl,
                            attachedVoiceFile,
                            rateLimitMs
                        )
                    },
                    modifier = Modifier.testTag("confirm_broadcast_dispatch_btn")
                ) {
                    Text("تأیید و شروع ارسال")
                }
            },
            dismissButton = {
                TextButton(onClick = { showPreviewConfirmDialog = false }) {
                    Text("انصراف")
                }
            }
        )
    }

    // Just-in-time Microphone Rationale Dialog for voice broadcasts
    if (showMicRationaleDialog) {
        AlertDialog(
            onDismissRequest = { showMicRationaleDialog = false },
            title = { Text("نیاز به دسترسی میکروفون", fontWeight = FontWeight.Bold) },
            text = {
                Text(
                    "برای ضبط پیام صوتی کمپین (AAC/M4A) و پیش‌شنود قبل از ارسال انبوه در بله، اجازه دسترسی به میکروفون لازم است. فایل صوتی فقط داخل حافظه امن خود اپلیکیشن ذخیره می‌شود."
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showMicRationaleDialog = false
                        micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                    }
                ) {
                    Text("اجازه می‌دهم")
                }
            },
            dismissButton = {
                TextButton(onClick = { showMicRationaleDialog = false }) {
                    Text("انصراف")
                }
            }
        )
    }
}

@Composable
private fun ContactsManagerTab(
    contacts: List<BotContact>,
    onAddContact: (BotContact) -> Unit,
    onDeleteContact: (String) -> Unit,
    onCheckChannelMembers: (String) -> Unit
) {
    var displayName by remember { mutableStateOf("") }
    var chatId by remember { mutableStateOf("") }
    var segment by remember { mutableStateOf(ContactSegment.VIP) }
    var notes by remember { mutableStateOf("") }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .leatherStitchBorder(cornerRadius = 18.dp),
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("افزودن مخاطب یا کانال بله", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    OutlinedTextField(
                        value = displayName,
                        onValueChange = { displayName = it },
                        label = { Text("نام مشتری یا عنوان کانال *") },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("contact_name_input"),
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = chatId,
                        onValueChange = { chatId = it },
                        label = { Text("شناسه چت (chat_id) یا @آیدی کانال *") },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("contact_chatid_input"),
                        singleLine = true
                    )
                    CompactWrappingChipGroup(horizontalSpacing = 6.dp, verticalSpacing = 4.dp) {
                        ContactSegment.entries.forEach { seg ->
                            FilterChip(
                                selected = segment == seg,
                                onClick = { segment = seg },
                                label = { WrappingChipLabel(seg.faLabel) }
                            )
                        }
                    }
                    OutlinedTextField(
                        value = notes,
                        onValueChange = { notes = it },
                        label = { Text("یادداشت (مثلاً سایز کفش ۴۲، علاقه‌مند به چرم عسلی)") },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true
                    )
                    Button(
                        onClick = {
                            onAddContact(
                                BotContact(
                                    chatId = chatId.trim(),
                                    displayName = displayName.trim(),
                                    segment = segment.name,
                                    notes = notes.trim()
                                )
                            )
                            displayName = ""
                            chatId = ""
                            notes = ""
                        },
                        enabled = displayName.isNotBlank() && chatId.isNotBlank(),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("add_contact_button"),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(Icons.Default.PersonAdd, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("ذخیره در لیست ارسال انبوه")
                    }
                }
            }
        }

        items(contacts, key = { it.id }) { contact ->
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(contact.displayName, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                        Text(
                            "${contact.chatId} • ${contact.segmentEnum().faLabel}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                        if (contact.notes.isNotBlank()) {
                            Text(
                                contact.notes,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    Row {
                        IconButton(onClick = { onCheckChannelMembers(contact.chatId) }) {
                            Icon(Icons.Default.Groups, contentDescription = "استعلام تعداد اعضا")
                        }
                        IconButton(onClick = { onDeleteContact(contact.id) }) {
                            Icon(
                                Icons.Default.Delete,
                                contentDescription = "حذف مخاطب",
                                tint = MaterialTheme.colorScheme.error
                            )
                        }
                    }
                }
            }
        }
    }
}
