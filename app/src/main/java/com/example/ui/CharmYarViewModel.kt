package com.example.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.ai.AiRequestConfig
import com.example.ai.ChannelProductAiExtractor
import com.example.ai.LeatherAiRepository
import com.example.ai.NeedsDiscoverySettings
import com.example.ai.TtsCatalog
import com.example.ai.TtsConfig
import com.example.ai.VoiceDispatchLogEntry
import com.example.crm.FollowUpSettings
import com.example.data.local.BotPreferencesRepository
import com.example.data.local.ChannelPublishLogEntry
import com.example.data.local.ChannelPublishStore
import com.example.data.local.CrmStore
import com.example.data.local.CustomerRecord
import com.example.data.local.FolderedKnowledgeEntry
import com.example.data.local.GroupAdminEntry
import com.example.data.local.GroupBotConfig
import com.example.data.local.GroupBotMode
import com.example.data.local.KnowledgeItemSyncRecord
import com.example.data.local.OrderRecord
import com.example.data.local.PendingGroupLearning
import com.example.data.local.ScheduledChannelPost
import com.example.data.local.VoiceAudioHelper
import com.example.data.local.database.entities.CrmCustomerMetaEntity
import com.example.data.local.database.entities.CustomerNeedProfileEntity
import com.example.data.local.database.entities.FinancialEventEntity
import com.example.data.local.database.entities.FollowUpScheduleEntity
import com.example.data.local.database.entities.KnowledgeFolderEntity
import com.example.data.local.database.entities.KnowledgeItemEntity
import com.example.data.local.database.entities.OrderEntity
import com.example.data.local.database.entities.SyncConflictEntity
import com.example.data.local.database.entities.SyncStateEntity
import com.example.data.model.ActiveResponderBannerInfo
import com.example.data.model.ActiveResponderStatus
import com.example.data.model.AiProvider
import com.example.data.model.AiTrainingItem
import com.example.data.model.AutoReplyRule
import com.example.data.model.BaleBotCommandSpec
import com.example.data.model.BaleChannelPost
import com.example.data.model.BaleWebhookStatus
import com.example.data.model.BotContact
import com.example.data.model.BotSettings
import com.example.data.model.BroadcastCampaign
import com.example.data.model.BroadcastStatus
import com.example.data.model.ChannelExtractionLogEntry
import com.example.data.model.ChannelMonitorStatus
import com.example.data.model.ContactSegment
import com.example.data.model.CrmCustomerThread
import com.example.data.model.IncomingBaleMessage
import com.example.data.model.LeatherProduct
import com.example.data.model.PendingChannelProduct
import com.example.data.model.MatchType
import com.example.data.model.MessageTemplate
import com.example.data.model.ContentDraft
import com.example.data.model.PaymentLink
import com.example.data.model.PaymentStatus
import com.example.data.model.ResponderMode
import com.example.data.model.RuleCategory
import com.example.data.model.formatToman
import com.example.data.remote.BaleBotService
import com.example.data.remote.ChannelPostButtonSpec
import com.example.data.remote.ChannelPostTemplateConfig
import com.example.data.remote.ServerOrderDto
import com.example.data.remote.ServerStatsDto
import com.example.data.repository.OfflineFirstShopRepository
import com.example.data.repository.ShopDataSource
import com.example.di.AppContainer
import com.example.finance.OrderLifecycleManager
import com.example.finance.OrderTransitionResult
import com.example.service.BaleAutoResponderEngine
import com.example.service.BalePollingService
import com.example.service.BroadcastEngine
import com.example.service.BroadcastEngineState
import com.example.service.BroadcastRecipientResolver
import com.example.service.BroadcastRequest
import com.example.service.PollingServiceState
import com.example.service.ScheduledChannelPublishWorker
import com.example.service.ServerBroadcastDispatchOutcome
import com.example.service.ServerMessageDispatchOutcome
import com.example.service.ServerSyncCoordinator
import com.example.service.ServerSyncWorker
import com.example.service.SyncCollection
import com.example.service.SyncRunSummary
import com.example.studio.ContentPolicyGuard
import com.example.studio.PostTemplate
import com.example.studio.PostTone
import com.example.studio.PosterExportHelper
import com.example.util.BackupRestorePreview
import com.example.util.BaleTokenValidator
import com.example.util.HtmlExporter
import com.example.util.SecretMasker
import com.example.util.TokenValidationResult
import java.io.File
import com.google.firebase.ai.type.Content
import com.google.firebase.ai.type.content
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID

private const val TAG = "CharmYarViewModel"

sealed interface DataState<out T> {
    data object Loading : DataState<Nothing>
    data class Success<T>(val data: T) : DataState<T>
    data class Error(val message: String) : DataState<Nothing>
}

data class AiChatMessage(
    val id: String,
    val fromUser: Boolean,
    val text: String,
    val hasImage: Boolean = false,
    val isError: Boolean = false,
    val isConcise: Boolean = true,
    val sourcePrompt: String = ""
)

sealed interface AiStreamState {
    data object Idle : AiStreamState
    data object Loading : AiStreamState
    data class Streaming(val partialText: String) : AiStreamState
    data class Error(val message: String) : AiStreamState
}

data class BroadcastProgress(
    val running: Boolean = false,
    val total: Int = 0,
    val sent: Int = 0,
    val failed: Int = 0
)

sealed interface StudioPostState {
    data object Idle : StudioPostState
    data object Generating : StudioPostState
    data class Ready(val text: String, val generatedByAi: Boolean = true) : StudioPostState
    data class Error(val message: String) : StudioPostState
}

sealed interface StudioImageState {
    data object Idle : StudioImageState
    data object Generating : StudioImageState
    data class Ready(val bitmap: Bitmap, val generatedByAi: Boolean = true) : StudioImageState
    data class Error(val message: String) : StudioImageState
}

sealed interface ServerStatsUiState {
    data object Idle : ServerStatsUiState
    data object Loading : ServerStatsUiState
    data object NotConfigured : ServerStatsUiState
    data class Ready(val stats: ServerStatsDto) : ServerStatsUiState
    data class Error(val message: String) : ServerStatsUiState
}

sealed interface ServerOrdersUiState {
    data object Idle : ServerOrdersUiState
    data object Loading : ServerOrdersUiState
    data object NotConfigured : ServerOrdersUiState
    data class Ready(val orders: List<ServerOrderDto>) : ServerOrdersUiState
    data class Error(val message: String) : ServerOrdersUiState
}

class CharmYarViewModel(
    private val appContext: Context,
    private val appContainer: AppContainer,
    private val offlineShopRepository: OfflineFirstShopRepository = appContainer.offlineFirstShopRepository,
    private val shopRepository: ShopDataSource = offlineShopRepository,
    private val aiRepository: LeatherAiRepository = appContainer.aiRepository,
    private val baleService: BaleBotService = appContainer.baleService,
    private val preferencesRepository: BotPreferencesRepository = appContainer.preferencesRepository,
    private val crmStore: CrmStore = appContainer.crmStore,
    private val voiceAudioHelper: VoiceAudioHelper = appContainer.voiceAudioHelper,
    private val autoResponder: BaleAutoResponderEngine = appContainer.autoResponderEngine
) : ViewModel() {

    private fun <T> Flow<List<T>>.toDataState(fallbackMessage: String): StateFlow<DataState<List<T>>> =
        map<List<T>, DataState<List<T>>> { DataState.Success(it) }
            .catch { error ->
                val firestoreError = generateSequence(error) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                if (firestoreError == null && error is CancellationException) throw error
                val root = firestoreError ?: error
                emit(DataState.Error(SecretMasker.safeMessage(root, fallbackMessage)))
            }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5000L),
                initialValue = DataState.Loading
            )

    val productsState: StateFlow<DataState<List<LeatherProduct>>> =
        shopRepository.observeProducts().toDataState("خطا در دریافت محصولات")

    val autoRepliesState: StateFlow<DataState<List<AutoReplyRule>>> =
        shopRepository.observeAutoReplies().toDataState("خطا در دریافت پاسخ‌های خودکار")

    val paymentLinksState: StateFlow<DataState<List<PaymentLink>>> =
        shopRepository.observePaymentLinks().toDataState("خطا در دریافت لینک‌های پرداخت")

    val broadcastsState: StateFlow<DataState<List<BroadcastCampaign>>> =
        shopRepository.observeBroadcasts().toDataState("خطا در دریافت گزارش پیام‌های انبوه")

    val contactsState: StateFlow<DataState<List<BotContact>>> =
        shopRepository.observeContacts().toDataState("خطا در دریافت لیست مخاطبین")

    val botSettings: StateFlow<BotSettings> = preferencesRepository.settingsFlow
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000L),
            initialValue = BotSettings()
        )

    val customerNeedProfiles: StateFlow<Map<String, CustomerNeedProfileEntity>> =
        appContainer.customerNeedProfileStore.observeAllAsMap()
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5000L),
                initialValue = emptyMap()
            )

    val customersMap: StateFlow<Map<String, CustomerRecord>> =
        appContainer.customerOrderStore.observeCustomersMap()
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5000L),
                initialValue = emptyMap()
            )

    val ordersList: StateFlow<List<OrderRecord>> =
        appContainer.customerOrderStore.observeAllOrders()
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5000L),
                initialValue = emptyList()
            )

    val financialEvents: StateFlow<List<FinancialEventEntity>> =
        appContainer.financeCrmFollowUpStore.observeFinancialEvents()
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5000L),
                initialValue = emptyList()
            )

    val crmMetaMap: StateFlow<Map<String, CrmCustomerMetaEntity>> =
        appContainer.financeCrmFollowUpStore.observeCrmMetaMap()
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5000L),
                initialValue = emptyMap()
            )

    val followUpSchedulesMap: StateFlow<Map<String, FollowUpScheduleEntity>> =
        appContainer.financeCrmFollowUpStore.observeFollowUpSchedulesMap()
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5000L),
                initialValue = emptyMap()
            )

    val aiTrainingItems: StateFlow<List<AiTrainingItem>> = offlineShopRepository.observeAiKnowledge()
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000L),
            initialValue = emptyList()
        )

    val knowledgeFolders: StateFlow<List<KnowledgeFolderEntity>> = appContainer.knowledgeBaseStore
        .observeFolders()
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000L),
            initialValue = emptyList()
        )

    val folderedKnowledgeEntries: StateFlow<List<FolderedKnowledgeEntry>> = appContainer.knowledgeBaseStore
        .observeEntries()
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000L),
            initialValue = emptyList()
        )

    private val _knowledgeLastStatus = MutableStateFlow("")
    val knowledgeLastStatus: StateFlow<String> = _knowledgeLastStatus.asStateFlow()

    val knowledgeSyncStatuses: StateFlow<Map<String, KnowledgeItemSyncRecord>> =
        appContainer.knowledgeServerSyncCoordinator.statuses

    val pendingKnowledgeSyncCount: StateFlow<Int> =
        appContainer.knowledgeServerSyncCoordinator.pendingOps
            .map { it.size }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5000L),
                initialValue = 0
            )

    private val _serverStatsState = MutableStateFlow<ServerStatsUiState>(ServerStatsUiState.Idle)
    val serverStatsState: StateFlow<ServerStatsUiState> = _serverStatsState.asStateFlow()

    private val _serverOrdersState = MutableStateFlow<ServerOrdersUiState>(ServerOrdersUiState.Idle)
    val serverOrdersState: StateFlow<ServerOrdersUiState> = _serverOrdersState.asStateFlow()

    val serverSyncState: StateFlow<SyncStateEntity> = appContainer.serverSyncCoordinator
        .observeSyncState()
        .map { it ?: SyncStateEntity() }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000L),
            initialValue = SyncStateEntity()
        )

    val syncOutboxPendingCount: StateFlow<Int> = appContainer.serverSyncCoordinator
        .observePendingCount()
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000L),
            initialValue = 0
        )

    val unresolvedSyncConflicts: StateFlow<List<SyncConflictEntity>> = appContainer.serverSyncCoordinator
        .observeUnresolvedConflicts()
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000L),
            initialValue = emptyList()
        )

    val isServerSyncing: StateFlow<Boolean> = appContainer.serverSyncCoordinator.isSyncing

    private val _lastServerSyncSummary = MutableStateFlow<SyncRunSummary?>(null)
    val lastServerSyncSummary: StateFlow<SyncRunSummary?> = _lastServerSyncSummary.asStateFlow()

    val channelStatuses: StateFlow<List<ChannelMonitorStatus>> =
        appContainer.pendingChannelProductStore.channelStatuses

    val channelLogs: StateFlow<List<ChannelExtractionLogEntry>> =
        appContainer.pendingChannelProductStore.extractionLogs

    val channelPublishLogs: StateFlow<List<ChannelPublishLogEntry>> =
        appContainer.channelPublishStore.publishLogs

    val scheduledChannelPosts: StateFlow<List<ScheduledChannelPost>> =
        appContainer.channelPublishStore.scheduledPosts

    val managedGroups: StateFlow<List<GroupBotConfig>> =
        appContainer.groupManagementStore.groups

    val definedGroupAdmins: StateFlow<List<GroupAdminEntry>> =
        appContainer.groupManagementStore.admins

    val pendingGroupLearnings: StateFlow<List<PendingGroupLearning>> =
        appContainer.groupManagementStore.pendingLearnings

    val cachedImageModels: StateFlow<List<String>> = preferencesRepository.cachedImageModelsFlow
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000L),
            initialValue = emptyList()
        )

    private val _isLoadingImageModels = MutableStateFlow(false)
    val isLoadingImageModels: StateFlow<Boolean> = _isLoadingImageModels.asStateFlow()

    private val _imageModelsError = MutableStateFlow<String?>(null)
    val imageModelsError: StateFlow<String?> = _imageModelsError.asStateFlow()

    val messageTemplates: StateFlow<List<MessageTemplate>> = offlineShopRepository.observeMessageTemplates()
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000L),
            initialValue = emptyList()
        )

    val contentDrafts: StateFlow<List<ContentDraft>> = offlineShopRepository.observeContentDrafts()
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000L),
            initialValue = emptyList()
        )

    private val _studioPostState = MutableStateFlow<StudioPostState>(StudioPostState.Idle)
    val studioPostState: StateFlow<StudioPostState> = _studioPostState.asStateFlow()

    private val _studioImageState = MutableStateFlow<StudioImageState>(StudioImageState.Idle)
    val studioImageState: StateFlow<StudioImageState> = _studioImageState.asStateFlow()

    val crmThreads: StateFlow<List<CrmCustomerThread>> = crmStore.threads

    val pendingChannelProducts: StateFlow<List<PendingChannelProduct>> =
        appContainer.pendingChannelProductStore.pendingProducts

    val isLiveAutoResponderActive: StateFlow<Boolean> = combine(
        BalePollingService.isRunning,
        preferencesRepository.settingsFlow,
        serverSyncState
    ) { running, settings, syncSt ->
        running || settings.isPhonePollingPermitted(syncSt.phoneFailoverActive)
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000L),
        initialValue = BalePollingService.isRunning.value
    )

    val activeResponderBanner: StateFlow<ActiveResponderBannerInfo> = combine(
        preferencesRepository.settingsFlow,
        serverSyncState
    ) { settings, syncSt ->
        settings.resolveActiveResponderBanner(syncSt.phoneFailoverActive)
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000L),
        initialValue = BotSettings().resolveActiveResponderBanner(false)
    )

    val pollingServiceState: StateFlow<PollingServiceState> = combine(
        BalePollingService.serviceState,
        preferencesRepository.pollingStatusNoteFlow,
        appContainer.offlineOutboundQueueStore.queuedMessages
    ) { svc, persistedNote, queued ->
        val base = svc.copy(queuedOutboundCount = queued.size)
        if (base.statusNoteFa.isBlank() && persistedNote.isNotBlank()) {
            base.copy(
                statusNoteFa = persistedNote,
                workManagerFallbackActive = base.workManagerFallbackActive || persistedNote.contains("WorkManager")
            )
        } else {
            base
        }
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000L),
        initialValue = BalePollingService.serviceState.value
    )

    val broadcastState: StateFlow<BroadcastEngineState> = appContainer.broadcastEngine.state

    private val voiceCoordinator = VoiceAndTtsCoordinator(
        scope = viewModelScope,
        botSettingsProvider = { botSettings.value },
        voiceAudioHelper = voiceAudioHelper,
        aiRepository = aiRepository,
        baleService = baleService,
        preferencesRepository = preferencesRepository,
        crmStore = crmStore,
        recordVoiceDispatch = { appContainer.recordVoiceDispatch(it) },
        setBusy = { _isBusyAction.value = it },
        showNotice = { showNotice(it) },
        dispatchViaServer = { targetChatId, captionText, mediaPath, asVoice ->
            appContainer.serverSyncCoordinator.dispatchMessageViaServer(
                settings = botSettings.value,
                chatId = targetChatId,
                text = captionText,
                localMediaPath = mediaPath,
                asVoice = asVoice
            )
        },
        onOutgoingMessageRecorded = { msg ->
            enqueueAndTriggerSync { enqueueMessageUpsert(msg) }
        }
    )

    private val gatewayWebhookCoordinator = GatewayAndWebhookCoordinator(
        scope = viewModelScope,
        botSettingsProvider = { botSettings.value },
        baleService = baleService,
        showNotice = { showNotice(it) }
    )

    val recordedVoicePreviewPath: StateFlow<String?> = voiceCoordinator.recordedVoicePreviewPath

    private val _snackbarMessage = MutableStateFlow<String?>(null)
    val snackbarMessage: StateFlow<String?> = _snackbarMessage.asStateFlow()

    private val _incomingMessages = MutableStateFlow<List<IncomingBaleMessage>>(emptyList())
    val incomingMessages: StateFlow<List<IncomingBaleMessage>> = _incomingMessages.asStateFlow()

    private val _isFetchingUpdates = MutableStateFlow(false)
    val isFetchingUpdates: StateFlow<Boolean> = _isFetchingUpdates.asStateFlow()

    val isRecordingVoice: StateFlow<Boolean> = voiceCoordinator.isRecordingVoice

    val playingAudioKey: StateFlow<String?> = voiceCoordinator.playingAudioKey

    val voiceDispatchLogs: StateFlow<List<VoiceDispatchLogEntry>> = appContainer.voiceDispatchLogs

    val dynamicGeminiTtsModels: StateFlow<List<String>> = voiceCoordinator.dynamicGeminiTtsModels

    val isLoadingGeminiTtsModels: StateFlow<Boolean> = voiceCoordinator.isLoadingGeminiTtsModels

    private val _customerAnalysisMap = MutableStateFlow<Map<String, String>>(emptyMap())
    val customerAnalysisMap: StateFlow<Map<String, String>> = _customerAnalysisMap.asStateFlow()

    val webhookStatus: StateFlow<BaleWebhookStatus?> = gatewayWebhookCoordinator.webhookStatus

    val broadcastProgress: StateFlow<BroadcastProgress> = appContainer.broadcastEngine.state
        .map { st ->
            BroadcastProgress(
                running = st.running,
                total = st.total,
                sent = st.sent,
                failed = st.failed
            )
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000L),
            initialValue = BroadcastProgress()
        )

    private val _aiMessages = MutableStateFlow<List<AiChatMessage>>(
        listOf(
            AiChatMessage(
                id = "welcome",
                fromUser = false,
                text = "سلام! من «استاد چرم‌یار» هستم. پاسخ‌ها کوتاه و کاربردی هستند (با دکمه «توضیح بیشتر» و پخش/ارسال صوتی). هم برای فروش بهتر شما پیشنهاد هوشمند می‌دهم و هم خرید و حدود قیمت کیف و کفش چرم طبیعی را به مشتریان مشاوره می‌دهم.",
                isConcise = false
            )
        )
    )
    val aiMessages: StateFlow<List<AiChatMessage>> = _aiMessages.asStateFlow()

    private val _aiStreamState = MutableStateFlow<AiStreamState>(AiStreamState.Idle)
    val aiStreamState: StateFlow<AiStreamState> = _aiStreamState.asStateFlow()

    private val _generatedCaption = MutableStateFlow<String?>(null)
    val generatedCaption: StateFlow<String?> = _generatedCaption.asStateFlow()

    private val _isBusyAction = MutableStateFlow(false)
    val isBusyAction: StateFlow<Boolean> = _isBusyAction.asStateFlow()

    private val aiHistory = mutableListOf<Content>()

    init {
        viewModelScope.launch {
            var previousFailover = false
            combine(
                preferencesRepository.settingsFlow,
                serverSyncState
            ) { settings, syncSt ->
                val failover = syncSt.phoneFailoverActive
                settings.isPhonePollingPermitted(failover) to failover
            }
                .distinctUntilChanged()
                .collectLatest { (shouldRun, failoverActive) ->
                    if (shouldRun) {
                        BalePollingService.start(appContext)
                    } else if (BalePollingService.isRunning.value) {
                        BalePollingService.stop(appContext)
                    }
                    if (previousFailover && !failoverActive) {
                        // Server recovered from failover -> immediately sync any phone-collected updates to server
                        val res = runCatching { appContainer.serverSyncCoordinator.syncNow() }.getOrNull()
                        if (res != null) _lastServerSyncSummary.value = res
                    }
                    previousFailover = failoverActive
                }
        }
        viewModelScope.launch {
            appContainer.customerOrderStore.securityNoticeEvents.collect { notice ->
                showNotice(notice)
            }
        }
        viewModelScope.launch {
            appContainer.connectivityMonitor.isOnline
                .collectLatest { online ->
                    if (online) {
                        val settings = preferencesRepository.settingsFlow.firstOrNull() ?: BotSettings()
                        runCatching { appContainer.flushOfflineOutboundQueue(settings) }
                        if (settings.isServerConfigured) {
                            val syncRes = runCatching {
                                appContainer.serverSyncCoordinator.syncNow(settings)
                            }.getOrNull()
                            if (syncRes != null) {
                                _lastServerSyncSummary.value = syncRes
                            }
                        } else {
                            val flushed = runCatching {
                                appContainer.knowledgeServerSyncCoordinator.flushPendingQueue()
                            }.getOrNull()
                            if (flushed != null && flushed.sentCount > 0) {
                                _knowledgeLastStatus.value = flushed.summaryFa
                                showNotice("اتصال برقرار شد: ${flushed.sentCount} مورد آموزش به سرور ارسال شد.")
                            }
                        }
                    }
                }
        }
        viewModelScope.launch {
            preferencesRepository.settingsFlow
                .map { it.isServerConfigured to it.botServerUrl }
                .distinctUntilChanged()
                .collectLatest { (configured, _) ->
                    if (configured) {
                        runCatching { ServerSyncWorker.enqueueImmediate(appContext) }
                        val summary = runCatching { appContainer.serverSyncCoordinator.syncNow() }.getOrNull()
                        if (summary != null) {
                            _lastServerSyncSummary.value = summary
                        }
                        refreshServerStatsAndOrders(silent = true)
                    } else {
                        _serverStatsState.value = ServerStatsUiState.NotConfigured
                        _serverOrdersState.value = ServerOrdersUiState.NotConfigured
                    }
                }
        }
    }

    private fun enqueueAndTriggerSync(block: suspend ServerSyncCoordinator.() -> Unit) {
        viewModelScope.launch {
            runCatching { appContainer.serverSyncCoordinator.block() }
            val currentSettings = preferencesRepository.settingsFlow.firstOrNull() ?: botSettings.value
            if (currentSettings.isServerConfigured && appContainer.connectivityMonitor.refreshNow()) {
                val res = runCatching { appContainer.serverSyncCoordinator.syncNow(currentSettings) }.getOrNull()
                if (res != null) {
                    _lastServerSyncSummary.value = res
                }
            }
        }
    }

    fun syncServerNow() {
        viewModelScope.launch {
            _isBusyAction.value = true
            try {
                val summary = appContainer.serverSyncCoordinator.syncNow()
                _lastServerSyncSummary.value = summary
                showNotice(summary.summaryFa)
                if (botSettings.value.isServerConfigured) {
                    refreshServerStatsAndOrders(silent = true)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                showNotice("خطا در همگام‌سازی: ${SecretMasker.safeMessage(e)}")
            } finally {
                _isBusyAction.value = false
            }
        }
    }

    fun syncAllSnapshotToServer() {
        viewModelScope.launch {
            _isBusyAction.value = true
            try {
                val summary = appContainer.serverSyncCoordinator.enqueueFullSnapshotAndSync()
                _lastServerSyncSummary.value = summary
                showNotice(summary.summaryFa)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                showNotice("خطا در همگام‌سازی کامل داده‌ها: ${SecretMasker.safeMessage(e)}")
            } finally {
                _isBusyAction.value = false
            }
        }
    }

    fun resolveConflictKeepPhone(conflictId: String) {
        viewModelScope.launch {
            appContainer.serverSyncCoordinator.resolveConflictKeepPhone(conflictId)
                .onSuccess {
                    val summary = runCatching { appContainer.serverSyncCoordinator.syncNow() }.getOrNull()
                    if (summary != null) _lastServerSyncSummary.value = summary
                    showNotice("نسخه گوشی برای ارسال به سرور انتخاب شد.")
                }
                .onFailure { showNotice("خطا در رفع تعارض: ${SecretMasker.safeMessage(it)}") }
        }
    }

    fun resolveConflictUseServer(conflictId: String) {
        viewModelScope.launch {
            appContainer.serverSyncCoordinator.resolveConflictUseServer(conflictId)
                .onSuccess { showNotice("نسخه سرور روی گوشی اعمال شد.") }
                .onFailure { showNotice("خطا در اعمال نسخه سرور: ${SecretMasker.safeMessage(it)}") }
        }
    }

    override fun onCleared() {
        voiceCoordinator.onCleared()
        super.onCleared()
    }

    fun setResponderMode(mode: ResponderMode) {
        viewModelScope.launch {
            val current = botSettings.value
            if (mode == ResponderMode.PHONE && current.botToken.isBlank()) {
                showNotice("برای پاسخ‌گویی دستی از گوشی، ابتدا توکن ربات بله را در بخش اتصالات وارد کنید.")
                return@launch
            }
            if (mode == ResponderMode.AUTO_FAILOVER && (current.botToken.isBlank() || !current.isServerConfigured)) {
                showNotice("برای پشتیبانی خودکار ۳ دقیقه‌ای، هم سرور و هم توکن ربات بله باید تنظیم شده باشند.")
                return@launch
            }
            preferencesRepository.saveResponderMode(mode)
            val updated = current.copy(
                responderMode = mode.name,
                liveAutoPollingEnabled = mode == ResponderMode.PHONE,
                aiAutoAssistEnabled = if (mode == ResponderMode.PHONE) true else current.aiAutoAssistEnabled
            )
            preferencesRepository.saveSettings(updated)
            preferencesRepository.savePollingStatusNote("")
            enqueueAndTriggerSync { enqueueSettingsCollections(updated) }

            val failover = serverSyncState.value.phoneFailoverActive
            if (updated.isPhonePollingPermitted(failover)) {
                BalePollingService.start(appContext)
            } else {
                BalePollingService.stop(appContext)
            }
            val msg = when (mode) {
                ResponderMode.SERVER -> "حالت سرور (پیش‌فرض) فعال شد؛ پاسخ‌گویی با سرور است و پایش مستقیم گوشی خاموش شد."
                ResponderMode.PHONE -> "حالت پاسخ‌گوی دستی گوشی روشن شد (مراقب پاسخ تکراری در صورت روشن بودن سرور باشید)."
                ResponderMode.AUTO_FAILOVER -> "حالت پشتیبانی خودکار (قطع بیش از ۳ دقیقه سرور) فعال شد."
            }
            showNotice(msg)
        }
    }

    fun setLiveAutoPolling(enabled: Boolean) {
        setResponderMode(if (enabled) ResponderMode.PHONE else ResponderMode.SERVER)
    }

    // --- CRM Thread Star / Read / Unread ---
    fun toggleThreadStar(chatId: String) {
        crmStore.toggleStar(chatId)
    }

    fun markThreadRead(chatId: String, latestEpoch: Long) {
        crmStore.markThreadRead(chatId, latestEpoch)
    }

    fun markThreadUnread(chatId: String) {
        crmStore.markThreadUnread(chatId)
        showNotice("گفتگو به عنوان خوانده‌نشده علامت‌گذاری شد.")
    }

    fun updateBroadcastRateLimit(delayMs: Long) {
        viewModelScope.launch {
            preferencesRepository.saveBroadcastRateLimitMs(delayMs)
            showNotice("فاصله ایمن ارسال انبوه روی ${delayMs} میلی‌ثانیه تنظیم شد.")
        }
    }

    fun clearSnackbar() {
        _snackbarMessage.value = null
    }

    fun clearGeneratedCaption() {
        _generatedCaption.value = null
    }

    private fun showNotice(msg: String) {
        _snackbarMessage.value = SecretMasker.sanitizeText(msg)
    }

    private fun currentProducts(): List<LeatherProduct> =
        (productsState.value as? DataState.Success)?.data.orEmpty()

    private fun currentAutoReplies(): List<AutoReplyRule> =
        (autoRepliesState.value as? DataState.Success)?.data.orEmpty()

    private fun currentPaymentLinks(): List<PaymentLink> =
        (paymentLinksState.value as? DataState.Success)?.data.orEmpty()

    private fun currentBroadcasts(): List<BroadcastCampaign> =
        (broadcastsState.value as? DataState.Success)?.data.orEmpty()

    private fun currentContacts(): List<BotContact> =
        (contactsState.value as? DataState.Success)?.data.orEmpty()

    // --- Products ---
    fun saveProduct(product: LeatherProduct) {
        viewModelScope.launch {
            val isNewProduct = product.id.isBlank()
            val effectiveProduct = if (isNewProduct) {
                product.copy(id = UUID.randomUUID().toString())
            } else {
                product
            }
            shopRepository.saveProduct(effectiveProduct)
                .onSuccess {
                    enqueueAndTriggerSync { enqueueProductUpsert(effectiveProduct) }
                    val settings = botSettings.value
                    val template = settings.channelPostTemplateConfig()
                    if (isNewProduct &&
                        settings.autoPublishChannelProductsEnabled &&
                        settings.botToken.isNotBlank() &&
                        template.defaultTargetChannel.isNotBlank()
                    ) {
                        val caption = ChannelPostTemplateConfig.buildDefaultPostText(effectiveProduct, settings.shopName)
                        val outcome = appContainer.channelProductPublisher.publishProductPost(
                            product = effectiveProduct,
                            channelTarget = template.defaultTargetChannel,
                            captionText = caption,
                            buttons = template.orderedButtons(),
                            settings = settings,
                            isScheduledRun = false,
                            isAutoPublish = true
                        )
                        showNotice("محصول ذخیره شد. ${outcome.messageFa}")
                    } else {
                        showNotice("محصول با موفقیت در کاتالوگ ذخیره شد.")
                    }
                }
                .onFailure { showNotice("خطا در ذخیره محصول: ${SecretMasker.safeMessage(it)}") }
        }
    }

    fun publishProductToChannel(
        product: LeatherProduct,
        channelTarget: String,
        captionText: String,
        buttons: List<ChannelPostButtonSpec>
    ) {
        viewModelScope.launch {
            _isBusyAction.value = true
            try {
                val outcome = appContainer.channelProductPublisher.publishProductPost(
                    product = product,
                    channelTarget = channelTarget,
                    captionText = captionText,
                    buttons = buttons,
                    settings = botSettings.value,
                    isScheduledRun = false,
                    isAutoPublish = false
                )
                showNotice(outcome.messageFa)
            } finally {
                _isBusyAction.value = false
            }
        }
    }

    fun scheduleProductToChannel(
        product: LeatherProduct,
        channelTarget: String,
        captionText: String,
        buttons: List<ChannelPostButtonSpec>,
        scheduledForEpochMs: Long
    ) {
        viewModelScope.launch {
            val cleanChannel = ChannelProductAiExtractor.normalizeChannelIdentifierForApi(channelTarget)
            if (cleanChannel.isBlank()) {
                showNotice("ابتدا آیدی یا شناسه کانال مقصد را وارد کنید.")
                return@launch
            }
            val nowMs = System.currentTimeMillis()
            val targetMs = scheduledForEpochMs.coerceAtLeast(nowMs + 60_000L)
            val buttonsJson = ChannelPostTemplateConfig(buttons = buttons).toButtonsJson()
            val entry = appContainer.channelPublishStore.enqueueScheduledPost(
                ScheduledChannelPost(
                    productId = product.id,
                    productTitle = product.title,
                    priceToman = product.priceToman,
                    imageUrl = product.imageUrl,
                    channelTarget = cleanChannel,
                    captionText = captionText.trim(),
                    buttonsJson = buttonsJson,
                    scheduledForEpochMs = targetMs
                )
            )
            ScheduledChannelPublishWorker.schedule(
                context = appContext,
                postId = entry.id,
                delayMs = (targetMs - nowMs).coerceAtLeast(10_000L)
            )
            showNotice("ارسال «${product.title}» به کانال $cleanChannel زمان‌بندی شد.")
        }
    }

    fun cancelScheduledChannelPost(postId: String) {
        appContainer.channelPublishStore.cancelScheduledPost(postId)
        ScheduledChannelPublishWorker.cancel(appContext, postId)
        showNotice("ارسال زمان‌بندی‌شده لغو شد.")
    }

    fun saveChannelPostTemplateConfig(config: ChannelPostTemplateConfig) {
        viewModelScope.launch {
            preferencesRepository.saveChannelPostTemplateConfig(config)
            val saved = preferencesRepository.settingsFlow.firstOrNull() ?: botSettings.value
            enqueueAndTriggerSync { enqueueSettingsCollections(saved) }
            val autoLabel = if (config.autoPublishNewProductsEnabled) "روشن" else "خاموش"
            showNotice("تنظیمات انتشار کانال و دکمه‌های شیشه‌ای ذخیره شد (ارسال خودکار: $autoLabel).")
        }
    }

    // --- Group Bot Mode, Allowlist, Admins & Learning Approval ---
    fun addOrUpdateManagedGroup(
        chatId: String,
        chatTitle: String,
        mode: GroupBotMode,
        isAuthorizedTeamGroup: Boolean,
        conversationLearningEnabled: Boolean
    ) {
        val cleanId = chatId.trim()
        if (cleanId.isBlank()) {
            showNotice("شناسه عددی گروه را وارد کنید.")
            return
        }
        val saved = appContainer.groupManagementStore.addOrUpdateGroupConfig(
            chatId = cleanId,
            chatTitle = chatTitle,
            mode = mode,
            isAuthorizedTeamGroup = isAuthorizedTeamGroup,
            conversationLearningEnabled = conversationLearningEnabled
        )
        enqueueAndTriggerSync { enqueueGroupConfigsSync() }
        showNotice("تنظیمات گروه «${saved.chatTitle}» ذخیره شد (حالت: ${saved.mode.faLabel}).")
    }

    fun setManagedGroupMode(chatId: String, mode: GroupBotMode, isAuthorizedTeamGroup: Boolean) {
        appContainer.groupManagementStore.setGroupModeAndAuthorization(
            chatId = chatId,
            mode = mode,
            isAuthorizedTeamGroup = isAuthorizedTeamGroup
        )
        enqueueAndTriggerSync { enqueueGroupConfigsSync() }
        val label = if (isAuthorizedTeamGroup && mode == GroupBotMode.TEAM_ASSISTANT) {
            "دستیار تیم (مجاز)"
        } else {
            "فروشنده (پیش‌فرض)"
        }
        showNotice("حالت گروه به «$label» تغییر کرد.")
    }

    fun setManagedGroupLearningEnabled(chatId: String, enabled: Boolean) {
        appContainer.groupManagementStore.setGroupConversationLearning(chatId, enabled)
        enqueueAndTriggerSync { enqueueGroupConfigsSync() }
        showNotice(
            if (enabled) "یادگیری از مکالمه گروه (با پاک‌سازی اطلاعات شخصی و تأیید مدیر) روشن شد."
            else "یادگیری از مکالمه گروه خاموش شد."
        )
    }

    fun removeManagedGroup(chatId: String) {
        appContainer.groupManagementStore.removeGroup(chatId)
        enqueueAndTriggerSync { enqueueDelete(SyncCollection.CHANNELS, "group_$chatId") }
        showNotice("گروه از فهرست حذف شد.")
    }

    fun addDefinedGroupAdmin(identifier: String, displayName: String) {
        val added = appContainer.groupManagementStore.addAdmin(identifier, displayName)
        if (added != null) {
            enqueueAndTriggerSync { enqueueGroupConfigsSync() }
            showNotice("ادمین «${added.displayName}» با مجوز دستور و آموزش به ربات اضافه شد.")
        } else {
            showNotice("شناسه کاربری یا @آیدی ادمین را وارد کنید.")
        }
    }

    fun removeDefinedGroupAdmin(adminId: String) {
        appContainer.groupManagementStore.removeAdmin(adminId)
        enqueueAndTriggerSync { enqueueGroupConfigsSync() }
        showNotice("ادمین از فهرست مجاز حذف شد.")
    }

    fun approvePendingGroupLearning(
        learningId: String,
        editedTitle: String? = null,
        editedContent: String? = null
    ) {
        viewModelScope.launch {
            val saved = appContainer.groupAssistantEngine.approvePendingLearning(
                learningId = learningId,
                editedTitle = editedTitle,
                editedContent = editedContent
            )
            if (saved != null) {
                showNotice("دانش گروه «${saved.title}» با تاریخ و منبع در پایگاه دانش ثبت شد.")
            } else {
                showNotice("ثبت دانش گروه انجام نشد.")
            }
        }
    }

    fun rejectPendingGroupLearning(learningId: String) {
        appContainer.groupAssistantEngine.rejectPendingLearning(learningId)
        showNotice("پیشنهاد یادگیری گروه رد شد.")
    }

    fun deleteProduct(productId: String) {
        viewModelScope.launch {
            shopRepository.deleteProduct(productId)
                .onSuccess {
                    enqueueAndTriggerSync { enqueueProductDelete(productId) }
                    showNotice("محصول از کاتالوگ حذف شد.")
                }
                .onFailure { showNotice("خطا در حذف محصول: ${SecretMasker.safeMessage(it)}") }
        }
    }

    fun seedStarterTemplates() {
        viewModelScope.launch {
            _isBusyAction.value = true
            shopRepository.seedStarterLeatherTemplates()
                .onSuccess {
                    enqueueAndTriggerSync {
                        appContainer.database.leatherProductDao().getAllOnce().forEach { enqueueProductUpsert(it.toDomain()) }
                        appContainer.database.autoReplyRuleDao().getAllOnce().forEach { enqueueAutoRuleUpsert(it.toDomain()) }
                    }
                    showNotice("۲۰ مدل نمونه محصول چرم و ۴ قانون پاسخ خودکار به کاتالوگ اضافه شد.")
                }
                .onFailure { showNotice("خطا در بارگذاری نمونه: ${SecretMasker.safeMessage(it)}") }
            _isBusyAction.value = false
        }
    }

    fun generateCaptionForProduct(product: LeatherProduct) {
        viewModelScope.launch {
            _isBusyAction.value = true
            try {
                val caption = aiRepository.generateProductSalesCaption(
                    shopName = botSettings.value.shopName,
                    product = product,
                    primaryModelName = botSettings.value.aiPrimaryModel,
                    customApiKey = botSettings.value.geminiApiKey,
                    aiConfig = com.example.ai.AiRequestConfig.fromSettings(botSettings.value),
                    trainingItems = aiTrainingItems.value
                )
                if (caption.isNotBlank()) {
                    _generatedCaption.value = caption
                } else {
                    showNotice("پاسخی از هوش مصنوعی دریافت نشد.")
                }
            } catch (e: TimeoutCancellationException) {
                showNotice("زمان تولید کپشن به پایان رسید؛ لطفاً دوباره تلاش کنید.")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val safeErr = SecretMasker.safeMessage(e)
                Log.e(TAG, "Caption generation failed: $safeErr")
                showNotice("خطا در تولید کپشن هوش مصنوعی: $safeErr")
            } finally {
                _isBusyAction.value = false
            }
        }
    }

    fun sendProductCardToBale(product: LeatherProduct, chatId: String) {
        viewModelScope.launch {
            val settings = botSettings.value
            val token = settings.botToken
            val preferServer = settings.responderModeEnum() == ResponderMode.SERVER && settings.isServerConfigured
            if (!preferServer && token.isBlank()) {
                showNotice("ابتدا توکن ربات بله یا سرور را در تنظیمات وارد کنید.")
                return@launch
            }
            val resolvedChatId = BroadcastRecipientResolver.normalizeSingleTarget(
                rawTarget = chatId,
                crmThreads = crmThreads.value,
                contacts = currentContacts()
            )
            val caption = buildString {
                append("👜 ${product.title}\n")
                append("دسته: ${product.categoryEnum().faLabel} | جنس: ${product.leatherTypeEnum().faLabel}\n")
                append("💰 قیمت: ${formatToman(product.priceToman)}\n")
                if (product.sizes.isNotBlank()) append("📏 سایز: ${product.sizes}\n")
                if (product.colors.isNotBlank()) append("🎨 رنگ: ${product.colors}\n")
                if (product.description.isNotBlank()) append("\n${product.description}")
            }
            val img = product.imageUrl?.trim().orEmpty()
            val localMediaPath = if (img.startsWith("file://") || img.startsWith("content://") || (img.isNotBlank() && File(img).exists())) img else ""
            if (preferServer) {
                when (val srvOut = appContainer.serverSyncCoordinator.dispatchMessageViaServer(
                    settings = settings,
                    chatId = resolvedChatId,
                    text = caption,
                    localMediaPath = localMediaPath,
                    asVoice = false
                )) {
                    is ServerMessageDispatchOutcome.Sent -> {
                        val msg = crmStore.appendOutgoing(
                            chatId = resolvedChatId,
                            customerName = "مشتری $resolvedChatId",
                            customerUsername = "",
                            text = caption,
                            replySource = "SELLER_MANUAL",
                            photoUrl = product.imageUrl
                        )
                        enqueueAndTriggerSync { enqueueMessageUpsert(msg) }
                        showNotice("کارت محصول از طریق سرور به چت $resolvedChatId ارسال شد.")
                        return@launch
                    }
                    is ServerMessageDispatchOutcome.FeatureUnsupported -> {
                        if (token.isBlank()) {
                            showNotice(srvOut.messageFa)
                            return@launch
                        }
                        showNotice("${srvOut.messageFa} ارسال مستقیم از گوشی انجام می‌شود…")
                    }
                    is ServerMessageDispatchOutcome.Failed -> {
                        showNotice(srvOut.messageFa)
                        return@launch
                    }
                }
            }
            val payUrl = product.paymentUrl?.takeIf { it.isNotBlank() }
            val result = when {
                img.startsWith("file://", ignoreCase = true) || img.startsWith("content://", ignoreCase = true) -> {
                    baleService.sendPhotoByUri(
                        context = appContext,
                        token = token,
                        chatId = resolvedChatId,
                        photoUri = Uri.parse(img),
                        caption = caption,
                        inlineButtonText = if (payUrl != null) "💳 خرید و پرداخت آنلاین" else null,
                        inlineButtonUrl = payUrl
                    )
                }
                img.startsWith("https://", ignoreCase = true) || img.startsWith("http://", ignoreCase = true) -> {
                    baleService.sendPhotoByUrl(
                        token = token,
                        chatId = resolvedChatId,
                        photoUrl = img,
                        caption = caption,
                        inlineButtonText = if (payUrl != null) "💳 خرید و پرداخت آنلاین" else null,
                        inlineButtonUrl = payUrl
                    )
                }
                else -> {
                    baleService.sendMessage(
                        token = token,
                        chatId = resolvedChatId,
                        text = caption,
                        inlineButtonText = if (payUrl != null) "💳 خرید و پرداخت آنلاین" else null,
                        inlineButtonUrl = payUrl
                    )
                }
            }
            result
                .onSuccess {
                    val msg = crmStore.appendOutgoing(
                        chatId = resolvedChatId,
                        customerName = "مشتری $resolvedChatId",
                        customerUsername = "",
                        text = caption,
                        replySource = "SELLER_MANUAL",
                        photoUrl = product.imageUrl
                    )
                    enqueueAndTriggerSync { enqueueMessageUpsert(msg) }
                    showNotice("کارت محصول با موفقیت به چت $resolvedChatId در بله ارسال شد.")
                }
                .onFailure { showNotice("خطا در ارسال به بله: ${SecretMasker.safeMessage(it)}") }
        }
    }

    // --- Auto-Replies ---
    fun saveAutoReply(rule: AutoReplyRule) {
        viewModelScope.launch {
            val effectiveRule = if (rule.id.isBlank()) {
                rule.copy(id = UUID.randomUUID().toString())
            } else {
                rule
            }
            shopRepository.saveAutoReply(effectiveRule)
                .onSuccess {
                    enqueueAndTriggerSync { enqueueAutoRuleUpsert(effectiveRule) }
                    showNotice("قانون پاسخ خودکار ذخیره شد.")
                }
                .onFailure { showNotice("خطا در ذخیره قانون: ${SecretMasker.safeMessage(it)}") }
        }
    }

    fun toggleAutoReply(ruleId: String, active: Boolean) {
        viewModelScope.launch {
            shopRepository.toggleAutoReply(ruleId, active)
                .onSuccess {
                    currentAutoReplies().firstOrNull { it.id == ruleId }?.let { rule ->
                        enqueueAndTriggerSync { enqueueAutoRuleUpsert(rule.copy(active = active)) }
                    }
                }
                .onFailure { showNotice("خطا در تغییر وضعیت: ${SecretMasker.safeMessage(it)}") }
        }
    }

    fun deleteAutoReply(ruleId: String) {
        viewModelScope.launch {
            shopRepository.deleteAutoReply(ruleId)
                .onSuccess {
                    enqueueAndTriggerSync { enqueueAutoRuleDelete(ruleId) }
                    showNotice("قانون پاسخ خودکار حذف شد.")
                }
                .onFailure { showNotice("خطا در حذف قانون: ${SecretMasker.safeMessage(it)}") }
        }
    }

    fun testAutoReplyInput(sampleCustomerMessage: String): AutoReplyRule? {
        val matched = currentAutoReplies().firstOrNull { it.matchesInput(sampleCustomerMessage) }
        if (matched != null) {
            viewModelScope.launch {
                shopRepository.incrementAutoReplyCount(matched.id)
            }
        }
        return matched
    }

    // --- Payment Links & Expanded Iranian Gateways ---
    fun createPaymentLink(link: PaymentLink) {
        viewModelScope.launch {
            shopRepository.createPaymentLink(link)
                .onSuccess { createdId ->
                    appContainer.database.paymentLinkDao().findById(createdId)?.toDomain()?.let { saved ->
                        enqueueAndTriggerSync { enqueuePaymentLinkUpsert(saved) }
                    }
                    showNotice("فاکتور و روش پرداخت با موفقیت ثبت شد.")
                }
                .onFailure { showNotice("خطا در ثبت لینک پرداخت: ${SecretMasker.safeMessage(it)}") }
        }
    }

    fun markPaymentStatus(linkId: String, status: PaymentStatus) {
        viewModelScope.launch {
            shopRepository.updatePaymentStatus(linkId, status)
                .onSuccess {
                    appContainer.database.paymentLinkDao().findById(linkId)?.toDomain()?.let { saved ->
                        enqueueAndTriggerSync { enqueuePaymentLinkUpsert(saved) }
                    }
                    if (status == PaymentStatus.PAID) {
                        val links = (paymentLinksState.value as? DataState.Success)?.data.orEmpty()
                        links.firstOrNull { it.id == linkId }?.let { recordPaidLifecycleHook(it) }
                    }
                    showNotice("وضعیت پرداخت به «${status.faLabel}» تغییر کرد.")
                }
                .onFailure { showNotice("خطا در تغییر وضعیت پرداخت: ${SecretMasker.safeMessage(it)}") }
        }
    }

    /**
     * Stage 9 Order Lifecycle Transition:
     * Enforces valid progression (PENDING -> PAID -> CONFIRMED -> SHIPPED),
     * persists status to Room, and automatically dispatches the unique tracking code
     * to the customer on Bale when entering CONFIRMED or SHIPPED.
     */
    fun advanceOrderStatus(
        order: PaymentLink,
        targetStatus: PaymentStatus,
        postalTrackingCode: String = ""
    ) {
        viewModelScope.launch {
            val validation = OrderLifecycleManager.validateTransition(order.statusEnum(), targetStatus)
            if (validation is OrderTransitionResult.Rejected) {
                showNotice(validation.reasonFa)
                return@launch
            }
            _isBusyAction.value = true
            val updateRes = shopRepository.updatePaymentStatus(order.id, targetStatus)
            if (updateRes.isFailure) {
                _isBusyAction.value = false
                showNotice("خطا در به‌روزرسانی وضعیت سفارش: ${SecretMasker.safeMessage(updateRes.exceptionOrNull())}")
                return@launch
            }
            appContainer.database.paymentLinkDao().findById(order.id)?.toDomain()?.let { saved ->
                enqueueAndTriggerSync { enqueuePaymentLinkUpsert(saved) }
            }
            if (targetStatus == PaymentStatus.PAID) {
                recordPaidLifecycleHook(order)
            }

            val settings = botSettings.value
            val updatedOrder = order.copy(status = targetStatus.name)
            if (OrderLifecycleManager.shouldAutoSendTrackingCode(targetStatus) &&
                settings.botToken.isNotBlank() &&
                order.customerChatId.isNotBlank()
            ) {
                val dispatchRes = autoResponder.dispatchOrderTrackingUpdate(
                    order = updatedOrder,
                    newStatus = targetStatus,
                    settings = settings,
                    postalTrackingCode = postalTrackingCode
                )
                _isBusyAction.value = false
                dispatchRes
                    .onSuccess {
                        showNotice("وضعیت سفارش به «${targetStatus.faLabel}» تغییر یافت و کد پیگیری (${order.trackingCode}) خودکار برای مشتری ارسال شد.")
                    }
                    .onFailure { err ->
                        showNotice("وضعیت سفارش ذخیره شد، اما ارسال خودکار کد رهگیری به بله ناموفق بود: ${SecretMasker.safeMessage(err)}")
                    }
            } else {
                _isBusyAction.value = false
                val extraHint = if (OrderLifecycleManager.shouldAutoSendTrackingCode(targetStatus) && order.customerChatId.isBlank()) {
                    " (شناسه چت بله مشتری ثبت نشده؛ کد پیگیری ${order.trackingCode} را دستی ارسال کنید)."
                } else ""
                showNotice("وضعیت سفارش به «${targetStatus.faLabel}» تغییر یافت.$extraHint")
            }
        }
    }

    fun deletePaymentLink(linkId: String) {
        viewModelScope.launch {
            shopRepository.deletePaymentLink(linkId)
                .onSuccess {
                    enqueueAndTriggerSync { enqueuePaymentLinkDelete(linkId) }
                    showNotice("رکورد لینک پرداخت حذف شد.")
                }
                .onFailure { showNotice("خطا در حذف: ${SecretMasker.safeMessage(it)}") }
        }
    }

    fun sendPaymentToBale(link: PaymentLink) {
        viewModelScope.launch {
            val settings = botSettings.value
            if (settings.botToken.isBlank()) {
                showNotice("ابتدا توکن ربات بله را در تنظیمات وارد کنید.")
                return@launch
            }
            if (link.customerChatId.isBlank()) {
                showNotice("شناسه چت بله مشتری برای این فاکتور ثبت نشده است.")
                return@launch
            }
            _isBusyAction.value = true
            val result = autoResponder.dispatchPaymentToBale(link, settings)
            _isBusyAction.value = false
            result
                .onSuccess { showNotice("فاکتور (${link.gatewayEnum().faLabel}) در بله برای مشتری ارسال شد.") }
                .onFailure { showNotice("خطا در ارسال فاکتور به بله: ${SecretMasker.safeMessage(it)}") }
        }
    }

    // --- Contacts & Broadcasts ---
    fun addContact(contact: BotContact) {
        viewModelScope.launch {
            val effectiveContact = if (contact.id.isBlank()) {
                contact.copy(id = contact.chatId.trim().ifBlank { UUID.randomUUID().toString() })
            } else {
                contact
            }
            shopRepository.addContact(effectiveContact)
                .onSuccess {
                    enqueueAndTriggerSync {
                        val existingCust = appContainer.database.customerDao().getByChatId(effectiveContact.chatId.trim())
                        if (existingCust != null) {
                            enqueueCustomerUpsert(
                                customer = existingCust,
                                meta = appContainer.database.crmCustomerMetaDao().getByChatId(existingCust.chatId),
                                segment = effectiveContact.segment
                            )
                        } else {
                            val payload = org.json.JSONObject().apply {
                                put("chatId", effectiveContact.chatId.trim())
                                put("fullName", effectiveContact.displayName.trim())
                                put("baleUsername", effectiveContact.username.trim())
                                put("segment", effectiveContact.segment)
                                put("managerNotes", effectiveContact.notes.trim())
                            }
                            enqueuePut(SyncCollection.CUSTOMERS, effectiveContact.chatId.trim(), payload)
                        }
                    }
                    showNotice("مخاطب/کانال بله ذخیره شد.")
                }
                .onFailure { showNotice("خطا در ذخیره مخاطب: ${SecretMasker.safeMessage(it)}") }
        }
    }

    fun deleteContact(contactId: String) {
        viewModelScope.launch {
            val existing = currentContacts().firstOrNull { it.id == contactId }
            shopRepository.deleteContact(contactId)
                .onSuccess {
                    val syncId = existing?.chatId?.ifBlank { contactId } ?: contactId
                    enqueueAndTriggerSync { enqueueDelete(SyncCollection.CUSTOMERS, syncId) }
                    showNotice("مخاطب حذف شد.")
                }
                .onFailure { showNotice("خطا در حذف مخاطب: ${SecretMasker.safeMessage(it)}") }
        }
    }

    fun checkChannelMembersCount(chatId: String) {
        viewModelScope.launch {
            val token = botSettings.value.botToken
            if (token.isBlank()) {
                showNotice("ابتدا توکن ربات بله را تنظیم کنید.")
                return@launch
            }
            baleService.getChatMembersCount(token, chatId)
                .onSuccess { count -> showNotice("تعداد اعضای $chatId در بله: $count نفر") }
                .onFailure { showNotice("خطا در استعلام اعضا: ${SecretMasker.safeMessage(it)}") }
        }
    }

    fun launchBroadcast(
        title: String,
        messageText: String,
        segmentFilter: ContactSegment?,
        extraChatIdsRaw: String,
        selectedPhotoUri: Uri?,
        photoUrlFallback: String,
        paymentUrl: String,
        voiceFile: File? = null,
        rateLimitDelayMs: Long = botSettings.value.broadcastRateLimitMs
    ) {
        viewModelScope.launch {
            val settings = botSettings.value
            val token = settings.botToken
            val preferServer = settings.responderModeEnum() == ResponderMode.SERVER && settings.isServerConfigured
            if (!preferServer && token.isBlank()) {
                showNotice("برای ارسال پیام انبوه واقعی در بله، ابتدا توکن ربات یا سرور را در تنظیمات وارد کنید.")
                return@launch
            }

            preferencesRepository.saveBroadcastRateLimitMs(rateLimitDelayMs)
            val resolvedCategory = segmentFilter?.name ?: "ALL"
            val campaignTitle = title.ifBlank { "کمپین پیام انبوه بله" }
            val localMediaPath = selectedPhotoUri?.toString()
                ?: voiceFile?.absolutePath
                ?: ""

            if (preferServer) {
                _isBusyAction.value = true
                val srvRes = appContainer.serverSyncCoordinator.dispatchBroadcastViaServer(
                    settings = settings,
                    title = campaignTitle,
                    messageText = messageText,
                    category = resolvedCategory,
                    localMediaPath = localMediaPath,
                    paymentUrl = paymentUrl,
                    rateLimitMs = rateLimitDelayMs.coerceIn(150L, 5_000L)
                )
                _isBusyAction.value = false
                when (srvRes) {
                    is ServerBroadcastDispatchOutcome.Dispatched -> {
                        val st = srvRes.status
                        val campaign = BroadcastCampaign(
                            id = st.id.ifBlank { UUID.randomUUID().toString() },
                            title = campaignTitle,
                            messageText = messageText,
                            category = segmentFilter?.faLabel ?: "همه مخاطبین",
                            hasPhoto = localMediaPath.isNotBlank() || photoUrlFallback.isNotBlank(),
                            paymentUrl = paymentUrl,
                            recipientCount = st.recipientCount,
                            deliveredCount = st.deliveredCount,
                            failedCount = st.failedCount,
                            status = st.status
                        )
                        shopRepository.logBroadcastCampaign(campaign)
                        enqueueAndTriggerSync { enqueueBroadcastUpsert(campaign) }
                        voiceCoordinator.consumePreviewIfMatches(voiceFile)
                        showNotice("ارسال گروهی در سرور ثبت شد (${st.deliveredCount} از ${st.recipientCount} تحویل‌شده).")
                        return@launch
                    }
                    is ServerBroadcastDispatchOutcome.FeatureUnsupported -> {
                        if (token.isBlank()) {
                            showNotice(srvRes.messageFa)
                            return@launch
                        }
                        showNotice("${srvRes.messageFa} ارسال گروهی از گوشی ادامه می‌یابد…")
                    }
                    is ServerBroadcastDispatchOutcome.Failed -> {
                        showNotice(srvRes.messageFa)
                        return@launch
                    }
                }
            }

            val savedIds = currentContacts()
                .filter { segmentFilter == null || it.segmentEnum() == segmentFilter }
                .map { it.chatId.trim() }
            val extraIds = extraChatIdsRaw.split(",", "،", "\n", " ")
                .map { it.trim() }
                .filter { it.isNotEmpty() }
            val recipients = BroadcastRecipientResolver.resolveRecipients(
                rawTargets = savedIds + extraIds,
                crmThreads = crmThreads.value,
                contacts = currentContacts()
            )

            if (recipients.isEmpty()) {
                showNotice("هیچ شناسه چت یا مخاطبی برای ارسال انبوه انتخاب نشده است.")
                return@launch
            }

            val request = BroadcastRequest(
                title = campaignTitle,
                messageText = messageText,
                segmentLabel = segmentFilter?.faLabel ?: "همه مخاطبین",
                recipients = recipients,
                photoUri = selectedPhotoUri,
                photoUrl = photoUrlFallback,
                voiceFile = voiceFile,
                paymentUrl = paymentUrl,
                rateLimitDelayMs = rateLimitDelayMs.coerceIn(150L, 5_000L)
            )
            val outcome = appContainer.broadcastEngine.startNewCampaign(request)
            if (outcome.completed && outcome.campaignLog != null) {
                val effectiveCampaign = if (outcome.campaignLog.id.isBlank()) {
                    outcome.campaignLog.copy(id = UUID.randomUUID().toString())
                } else {
                    outcome.campaignLog
                }
                shopRepository.logBroadcastCampaign(effectiveCampaign)
                enqueueAndTriggerSync { enqueueBroadcastUpsert(effectiveCampaign) }
                voiceCoordinator.consumePreviewIfMatches(voiceFile)
                val failHint = outcome.failureReasons.entries.firstOrNull()?.let { (id, reason) ->
                    " | علت ($id): $reason"
                }.orEmpty()
                showNotice("ارسال انبوه پایان یافت: ${effectiveCampaign.deliveredCount} موفق، ${effectiveCampaign.failedCount} ناموفق.$failHint")
            } else if (outcome.paused) {
                showNotice("ارسال انبوه موقتاً متوقف شد. هر زمان خواستید دکمه «ادامه ارسال» را بزنید.")
            }
        }
    }

    fun pauseBroadcast() {
        appContainer.broadcastEngine.requestPause()
    }

    fun resumeBroadcast() {
        viewModelScope.launch {
            val outcome = appContainer.broadcastEngine.resumeCampaign(botSettings.value.broadcastRateLimitMs)
            if (outcome.completed && outcome.campaignLog != null) {
                val effectiveCampaign = if (outcome.campaignLog.id.isBlank()) {
                    outcome.campaignLog.copy(id = UUID.randomUUID().toString())
                } else {
                    outcome.campaignLog
                }
                shopRepository.logBroadcastCampaign(effectiveCampaign)
                enqueueAndTriggerSync { enqueueBroadcastUpsert(effectiveCampaign) }
                val failHint = outcome.failureReasons.entries.firstOrNull()?.let { (id, reason) ->
                    " | علت ($id): $reason"
                }.orEmpty()
                showNotice("ادامه ارسال انبوه تکمیل شد: ${effectiveCampaign.deliveredCount} موفق، ${effectiveCampaign.failedCount} ناموفق.$failHint")
            }
        }
    }

    fun cancelBroadcast() {
        appContainer.broadcastEngine.requestCancel()
        if (!appContainer.broadcastEngine.state.value.running) {
            appContainer.broadcastEngine.resetSession()
            showNotice("صف ارسال انبوه پاک شد.")
        }
    }

    // --- Two-Way Bale Updates, CRM, Voice & Photo Replies ---
    fun fetchBaleUpdates(autoRespondMatches: Boolean = true) {
        viewModelScope.launch {
            val settings = botSettings.value
            if (settings.botToken.isBlank()) {
                showNotice("ابتدا توکن ربات بله را در تنظیمات ربات وارد کنید.")
                return@launch
            }
            _isFetchingUpdates.value = true
            appContainer.syncBaleUpdates(
                autoRespondMatches = autoRespondMatches,
                settingsOverride = settings,
                rulesOverride = currentAutoReplies(),
                productsOverride = currentProducts()
            ).onSuccess { sync ->
                if (sync.processedMessages.isNotEmpty()) {
                    _incomingMessages.value = (sync.processedMessages.reversed() + _incomingMessages.value)
                        .distinctBy { "${it.chatId}_${it.messageId}" }
                        .take(80)
                }
                val channelNote = if (sync.importedChannelDrafts > 0) {
                    " | ${sync.importedChannelDrafts} محصول جدید از کانال بله به صف تایید اضافه شد."
                } else ""
                val msg = when {
                    sync.processedMessages.isEmpty() && sync.importedChannelDrafts > 0 ->
                        "${sync.importedChannelDrafts} محصول جدید از کانال بله شناسایی و توسط هوش مصنوعی تکمیل شد (آماده تایید در تب کاتالوگ)."
                    sync.processedMessages.isEmpty() -> "پیام یا پست محصول جدیدی در صف ربات بله نبود."
                    sync.aiReplies > 0 || sync.ruleReplies > 0 ->
                        "${sync.processedMessages.size} پیام دریافت شد | پاسخ خودکار: ${sync.aiReplies} با AI و ${sync.ruleReplies} با قانون.$channelNote"
                    sync.lastAiError != null ->
                        "${sync.processedMessages.size} پیام دریافت شد. خطای پاسخ خودکار AI: ${sync.lastAiError}$channelNote"
                    else -> "${sync.processedMessages.size} پیام جدید در CRM (دیتابیس Room) ثبت شد.$channelNote"
                }
                showNotice(msg)
            }.onFailure { err ->
                showNotice("خطا در دریافت پیام‌های بله: ${SecretMasker.safeMessage(err)}")
            }
            _isFetchingUpdates.value = false
        }
    }

    fun sendTextWithProductPhotoToBale(
        chatId: String,
        customerName: String,
        customerUsername: String,
        replyText: String,
        product: LeatherProduct? = null,
        galleryUri: Uri? = null,
        matchedRuleId: String? = null
    ) {
        viewModelScope.launch {
            val settings = botSettings.value
            val token = settings.botToken
            val preferServer = settings.responderModeEnum() == ResponderMode.SERVER && settings.isServerConfigured
            if (!preferServer && token.isBlank()) {
                showNotice("توکن ربات بله یا سرور تنظیم نشده است.")
                return@launch
            }
            val cleanText = replyText.trim()
            if (cleanText.isBlank() && product == null && galleryUri == null) {
                showNotice("متن پاسخ یا عکس محصول را انتخاب کنید.")
                return@launch
            }

            val finalCaption = buildString {
                if (cleanText.isNotBlank()) append(cleanText)
                if (product != null) {
                    if (isNotEmpty()) append("\n\n")
                    append("👜 ${product.title} — ${formatToman(product.priceToman)}")
                    if (product.sizes.isNotBlank()) append("\n📏 سایز: ${product.sizes}")
                    if (product.colors.isNotBlank()) append(" | 🎨 رنگ: ${product.colors}")
                }
            }
            val payUrl = product?.paymentUrl?.takeIf { it.startsWith("http://") || it.startsWith("https://") }
            val btnLabel = if (payUrl != null) "💳 خرید و پرداخت" else null

            _isBusyAction.value = true
            val prodImg = product?.imageUrl?.trim().orEmpty()
            val localMediaPath = galleryUri?.toString()
                ?: if (prodImg.startsWith("file://") || prodImg.startsWith("content://") || (prodImg.isNotBlank() && File(prodImg).exists())) prodImg else ""

            if (preferServer) {
                val srvOut = appContainer.serverSyncCoordinator.dispatchMessageViaServer(
                    settings = settings,
                    chatId = chatId,
                    text = finalCaption,
                    localMediaPath = localMediaPath,
                    asVoice = false
                )
                when (srvOut) {
                    is ServerMessageDispatchOutcome.Sent -> {
                        _isBusyAction.value = false
                        if (!matchedRuleId.isNullOrBlank()) {
                            shopRepository.incrementAutoReplyCount(matchedRuleId)
                        }
                        val msg = crmStore.appendOutgoing(
                            chatId = chatId,
                            customerName = customerName,
                            customerUsername = customerUsername,
                            text = finalCaption,
                            replySource = "SELLER_MANUAL",
                            photoUrl = product?.imageUrl ?: galleryUri?.toString()
                        )
                        enqueueAndTriggerSync { enqueueMessageUpsert(msg) }
                        showNotice("پیام از طریق سرور برای مشتری ارسال شد.")
                        return@launch
                    }
                    is ServerMessageDispatchOutcome.FeatureUnsupported -> {
                        if (token.isBlank()) {
                            _isBusyAction.value = false
                            showNotice(srvOut.messageFa)
                            return@launch
                        }
                        showNotice("${srvOut.messageFa} ارسال مستقیم از گوشی انجام می‌شود…")
                    }
                    is ServerMessageDispatchOutcome.Failed -> {
                        _isBusyAction.value = false
                        showNotice(srvOut.messageFa)
                        return@launch
                    }
                }
            }

            val result = when {
                galleryUri != null -> baleService.sendPhotoByUri(
                    context = appContext,
                    token = token,
                    chatId = chatId,
                    photoUri = galleryUri,
                    caption = finalCaption,
                    inlineButtonText = btnLabel,
                    inlineButtonUrl = payUrl
                )
                prodImg.startsWith("file://", ignoreCase = true) || prodImg.startsWith("content://", ignoreCase = true) ->
                    baleService.sendPhotoByUri(
                        context = appContext,
                        token = token,
                        chatId = chatId,
                        photoUri = Uri.parse(prodImg),
                        caption = finalCaption,
                        inlineButtonText = btnLabel,
                        inlineButtonUrl = payUrl
                    )
                prodImg.startsWith("https://", ignoreCase = true) || prodImg.startsWith("http://", ignoreCase = true) ->
                    baleService.sendPhotoByUrl(
                        token = token,
                        chatId = chatId,
                        photoUrl = prodImg,
                        caption = finalCaption,
                        inlineButtonText = btnLabel,
                        inlineButtonUrl = payUrl
                    )
                else -> baleService.sendMessage(
                    token = token,
                    chatId = chatId,
                    text = finalCaption,
                    inlineButtonText = btnLabel,
                    inlineButtonUrl = payUrl
                )
            }
            _isBusyAction.value = false

            result
                .onSuccess {
                    if (!matchedRuleId.isNullOrBlank()) {
                        shopRepository.incrementAutoReplyCount(matchedRuleId)
                    }
                    val msg = crmStore.appendOutgoing(
                        chatId = chatId,
                        customerName = customerName,
                        customerUsername = customerUsername,
                        text = finalCaption,
                        replySource = "SELLER_MANUAL",
                        photoUrl = product?.imageUrl ?: galleryUri?.toString()
                    )
                    enqueueAndTriggerSync { enqueueMessageUpsert(msg) }
                    showNotice("پیام${if (galleryUri != null || !product?.imageUrl.isNullOrBlank()) " همراه با عکس" else ""} به مشتری ارسال شد.")
                }
                .onFailure { showNotice("خطا در ارسال پاسخ: ${SecretMasker.safeMessage(it)}") }
        }
    }

    fun replyToBaleMessage(
        chatId: String,
        replyText: String,
        photoUri: Uri? = null,
        matchedRuleId: String? = null
    ) {
        sendTextWithProductPhotoToBale(
            chatId = chatId,
            customerName = "مشتری $chatId",
            customerUsername = "",
            replyText = replyText,
            product = null,
            galleryUri = photoUri,
            matchedRuleId = matchedRuleId
        )
    }

    fun startVoiceRecording() = voiceCoordinator.startVoiceRecording()

    fun stopVoiceRecordingForPreview() = voiceCoordinator.stopVoiceRecordingForPreview()

    fun discardVoicePreview() = voiceCoordinator.discardVoicePreview()

    fun cancelVoiceRecording() = voiceCoordinator.cancelVoiceRecording()

    fun sendRecordedVoicePreviewToBale(
        chatId: String,
        customerName: String,
        customerUsername: String,
        caption: String = ""
    ) = voiceCoordinator.sendRecordedVoicePreviewToBale(chatId, customerName, customerUsername, caption)

    fun stopAndSendVoiceToBale(
        chatId: String,
        customerName: String,
        customerUsername: String,
        caption: String = ""
    ) = voiceCoordinator.stopAndSendVoiceToBale(chatId, customerName, customerUsername, caption)

    fun togglePlayAudio(key: String, source: String) = voiceCoordinator.togglePlayAudio(key, source)

    fun refreshGeminiTtsModels(apiKeyOverride: String? = null) =
        voiceCoordinator.refreshGeminiTtsModels(apiKeyOverride)

    fun previewTtsVoice(
        draftTts: TtsConfig,
        geminiKeyOverride: String = "",
        gapGptKeyOverride: String = "",
        gapGptBaseUrlOverride: String = "",
        onStatus: (Boolean, String) -> Unit
    ) = voiceCoordinator.previewTtsVoice(
        draftTts = draftTts,
        geminiKeyOverride = geminiKeyOverride,
        gapGptKeyOverride = gapGptKeyOverride,
        gapGptBaseUrlOverride = gapGptBaseUrlOverride,
        onStatus = onStatus
    )

    fun saveDefaultTtsConfig(config: TtsConfig) {
        voiceCoordinator.saveDefaultTtsConfig(config)
        enqueueAndTriggerSync {
            val saved = preferencesRepository.settingsFlow.firstOrNull() ?: botSettings.value
            enqueueSettingsCollections(saved)
        }
    }

    fun speakAiText(text: String) = voiceCoordinator.speakAiText(text)

    fun sendAiTextAsVoiceToBale(
        chatId: String,
        customerName: String,
        customerUsername: String,
        text: String
    ) = voiceCoordinator.sendAiTextAsVoiceToBale(chatId, customerName, customerUsername, text)

    fun generateAndSendAiReplyToCustomer(
        incoming: IncomingBaleMessage,
        alsoSendVoice: Boolean = false
    ) {
        viewModelScope.launch {
            val settings = botSettings.value
            if (settings.botToken.isBlank()) {
                showNotice("ابتدا توکن ربات بله را تنظیم کنید.")
                return@launch
            }
            _isBusyAction.value = true
            val effectiveSettings = settings.copy(
                aiAutoAssistEnabled = true,
                autoVoiceReplyEnabled = alsoSendVoice || settings.autoVoiceReplyEnabled
            )
            val outcome = autoResponder.handleIncomingMessage(
                incoming = incoming,
                settings = effectiveSettings,
                rules = emptyList(),
                products = currentProducts(),
                trainingItems = aiTrainingItems.value,
                autoRespondEnabled = true
            )
            _isBusyAction.value = false
            if (outcome.repliedByAi) {
                showNotice("پاسخ کوتاه و هوشمند AI برای ${incoming.senderName} ارسال شد.")
            } else {
                showNotice("خطا در پاسخ هوش مصنوعی: ${outcome.errorNote ?: "لطفاً کلید API و اتصال ${settings.aiProviderEnum().faLabel} را بررسی کنید."}")
            }
        }
    }

    fun analyzeCrmThread(thread: CrmCustomerThread) {
        viewModelScope.launch {
            _isBusyAction.value = true
            try {
                val analysis = aiRepository.analyzeCustomerThread(
                    shopName = botSettings.value.shopName,
                    products = currentProducts(),
                    thread = thread,
                    trainingItems = aiTrainingItems.value,
                    primaryModelName = botSettings.value.aiPrimaryModel,
                    customApiKey = botSettings.value.geminiApiKey,
                    aiConfig = com.example.ai.AiRequestConfig.fromSettings(botSettings.value)
                )
                if (analysis.isNotBlank()) {
                    _customerAnalysisMap.value = _customerAnalysisMap.value + (thread.chatId to analysis)
                    val firstSummaryLine = analysis.lineSequence()
                        .map { it.trim() }
                        .firstOrNull { it.length >= 10 }
                        ?.take(180)
                    if (!firstSummaryLine.isNullOrBlank()) {
                        crmStore.appendAiNote(thread.chatId, firstSummaryLine)
                    }
                } else {
                    showNotice("تحلیل خالی بود؛ دوباره امتحان کنید.")
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                showNotice("خطا در تحلیل مشتری: ${SecretMasker.safeMessage(e)}")
            } finally {
                _isBusyAction.value = false
            }
        }
    }

    // --- AI Training Knowledge Base CRUD (Room table: ai_knowledge) ---
    fun saveAiTrainingItem(item: AiTrainingItem) {
        viewModelScope.launch {
            val effectiveItem = if (item.id.isBlank()) {
                item.copy(id = "train_${UUID.randomUUID().toString().take(8)}")
            } else {
                item
            }
            offlineShopRepository.saveAiKnowledge(effectiveItem)
                .onSuccess {
                    enqueueAndTriggerSync {
                        val folderId = KnowledgeFolderEntity.mapCategoryToDefaultFolderId(
                            "${effectiveItem.category} ${effectiveItem.title}"
                        )
                        enqueueKnowledgeItemUpsert(
                            KnowledgeItemEntity(
                                id = effectiveItem.id,
                                folderId = folderId,
                                title = effectiveItem.title,
                                content = effectiveItem.content,
                                sourceType = KnowledgeItemEntity.SOURCE_TEXT,
                                enabled = effectiveItem.enabled
                            ),
                            folderSlug = effectiveItem.category
                        )
                    }
                    appContainer.knowledgeServerSyncCoordinator.syncLegacyItemUpsert(effectiveItem)
                    showNotice("دانش جدید در دیتابیس محلی و صف همگام‌سازی سرور ثبت شد.")
                }
                .onFailure { showNotice("خطا در ذخیره دانش AI: ${SecretMasker.safeMessage(it)}") }
        }
    }

    fun toggleAiTrainingItem(itemId: String, enabled: Boolean) {
        viewModelScope.launch {
            offlineShopRepository.toggleAiKnowledge(itemId, enabled)
                .onSuccess {
                    val existing = aiTrainingItems.value.firstOrNull { it.id == itemId }
                    if (existing != null) {
                        val toggled = existing.copy(enabled = enabled)
                        enqueueAndTriggerSync {
                            enqueueKnowledgeItemUpsert(
                                KnowledgeItemEntity(
                                    id = toggled.id,
                                    folderId = KnowledgeFolderEntity.mapCategoryToDefaultFolderId(
                                        "${toggled.category} ${toggled.title}"
                                    ),
                                    title = toggled.title,
                                    content = toggled.content,
                                    sourceType = KnowledgeItemEntity.SOURCE_TEXT,
                                    enabled = toggled.enabled
                                ),
                                folderSlug = toggled.category
                            )
                        }
                        appContainer.knowledgeServerSyncCoordinator.syncLegacyItemUpsert(toggled)
                    }
                }
        }
    }

    fun deleteAiTrainingItem(itemId: String) {
        viewModelScope.launch {
            offlineShopRepository.deleteAiKnowledge(itemId)
                .onSuccess {
                    enqueueAndTriggerSync { enqueueKnowledgeItemDelete(itemId) }
                    appContainer.knowledgeServerSyncCoordinator.syncItemDelete(itemId)
                    showNotice("مورد آموزشی حذف شد.")
                }
                .onFailure { showNotice("خطا در حذف مورد آموزشی: ${SecretMasker.safeMessage(it)}") }
        }
    }

    // --- Message Templates CRUD (Room table: message_templates) ---
    fun saveMessageTemplate(template: MessageTemplate) {
        viewModelScope.launch {
            val effective = if (template.id.isBlank()) {
                template.copy(id = "tpl_${UUID.randomUUID().toString().take(8)}")
            } else {
                template
            }
            offlineShopRepository.saveMessageTemplate(effective)
                .onSuccess {
                    enqueueAndTriggerSync { enqueueTemplateUpsert(effective) }
                    showNotice("قالب پیام جدید ذخیره شد.")
                }
                .onFailure { showNotice("خطا در ذخیره قالب پیام: ${SecretMasker.safeMessage(it)}") }
        }
    }

    fun deleteMessageTemplate(templateId: String) {
        viewModelScope.launch {
            offlineShopRepository.deleteMessageTemplate(templateId)
                .onSuccess {
                    enqueueAndTriggerSync { enqueueTemplateDelete(templateId) }
                    showNotice("قالب پیام حذف شد.")
                }
                .onFailure { showNotice("خطا در حذف قالب پیام: ${SecretMasker.safeMessage(it)}") }
        }
    }

    // --- Stage 9: Content Studio (AI Post, AI Image, Drafts CRUD, Policy-Guarded Publish) ---
    fun generateStudioPost(
        template: PostTemplate,
        tone: PostTone,
        topicOrNotes: String,
        selectedProduct: LeatherProduct?
    ) {
        viewModelScope.launch {
            _studioPostState.value = StudioPostState.Generating
            try {
                val text = aiRepository.generateStudioPost(
                    shopName = botSettings.value.shopName,
                    template = template,
                    tone = tone,
                    topicOrNotes = topicOrNotes,
                    selectedProduct = selectedProduct,
                    trainingItems = aiTrainingItems.value,
                    primaryModelName = botSettings.value.aiPrimaryModel,
                    customApiKey = botSettings.value.geminiApiKey,
                    aiConfig = com.example.ai.AiRequestConfig.fromSettings(botSettings.value)
                )
                if (text.isNotBlank()) {
                    _studioPostState.value = StudioPostState.Ready(text = text, generatedByAi = true)
                } else {
                    _studioPostState.value = StudioPostState.Error("مدل هوش مصنوعی متن خالی برگرداند.")
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val safeErr = SecretMasker.safeMessage(e, "خطا در تولید پست هوش مصنوعی.")
                _studioPostState.value = StudioPostState.Error(safeErr)
            }
        }
    }

    fun generateStudioImage(subjectPrompt: String, styleHint: String) {
        viewModelScope.launch {
            _studioImageState.value = StudioImageState.Generating
            try {
                val bitmap = aiRepository.generateLeatherStudioImage(
                    subjectPrompt = subjectPrompt,
                    styleHint = styleHint,
                    aiConfig = com.example.ai.AiRequestConfig.fromSettings(botSettings.value),
                    cachedImageModels = cachedImageModels.value
                )
                _studioImageState.value = StudioImageState.Ready(bitmap = bitmap, generatedByAi = true)
                showNotice("تصویر تبلیغاتی با هوش مصنوعی تولید شد. می‌توانید آن را در پوسترساز اعمال کنید.")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val safeErr = SecretMasker.safeMessage(e, "تصویرسازی هوش مصنوعی ناموفق بود.")
                _studioImageState.value = StudioImageState.Error(safeErr)
            }
        }
    }

    fun clearStudioImage() {
        _studioImageState.value = StudioImageState.Idle
    }

    fun saveContentDraft(draft: ContentDraft) {
        viewModelScope.launch {
            offlineShopRepository.saveContentDraft(draft)
                .onSuccess { showNotice("پیش‌نویس محتوا در دیتابیس محلی (content_drafts) ذخیره شد.") }
                .onFailure { showNotice("خطا در ذخیره پیش‌نویس: ${SecretMasker.safeMessage(it)}") }
        }
    }

    fun deleteContentDraft(draftId: String) {
        viewModelScope.launch {
            offlineShopRepository.deleteContentDraft(draftId)
                .onSuccess { showNotice("پیش‌نویس محتوا حذف شد.") }
                .onFailure { showNotice("خطا در حذف پیش‌نویس: ${SecretMasker.safeMessage(it)}") }
        }
    }

    fun reportAiContentIssue(reason: String) {
        showNotice("گزارش کیفیت/سیاست محتوای AI ثبت شد (${reason.take(60)}). انتشار این متن تا اصلاح دستی مسدود است.")
    }

    fun publishStudioContentToBale(
        targetChatId: String,
        title: String,
        body: String,
        isAiGenerated: Boolean,
        isFlaggedOrReported: Boolean,
        posterBitmap: Bitmap? = null,
        draftIdToMarkPublished: String = ""
    ) {
        viewModelScope.launch {
            val policy = ContentPolicyGuard.evaluateForPublish(
                title = title,
                body = body,
                isFlaggedOrReported = isFlaggedOrReported
            )
            if (!policy.allowed) {
                showNotice("انتشار مسدود شد: ${policy.blockedReasonsFa.first()}")
                return@launch
            }
            val token = botSettings.value.botToken
            if (token.isBlank()) {
                showNotice("برای انتشار در بله ابتدا توکن ربات را در تنظیمات ذخیره کنید.")
                return@launch
            }
            val cleanChatId = BroadcastRecipientResolver.normalizeSingleTarget(
                rawTarget = targetChatId,
                crmThreads = crmThreads.value,
                contacts = currentContacts()
            )
            if (cleanChatId.isBlank()) {
                showNotice("شناسه کانال یا مخاطب هدف در بله را انتخاب یا وارد کنید.")
                return@launch
            }

            val finalCaption = buildString {
                if (title.isNotBlank()) append("${title.trim()}\n\n")
                append(body.trim())
                if (isAiGenerated) {
                    append("\n\n✨ تولیدشده با هوش مصنوعی")
                }
            }

            _isBusyAction.value = true
            val result = if (posterBitmap != null) {
                val posterFile = withContext(Dispatchers.IO) {
                    PosterExportHelper.savePosterToInternalFile(appContext, posterBitmap, "publish_poster")
                }
                baleService.sendPhotoFile(
                    token = token,
                    chatId = cleanChatId,
                    photoFile = posterFile,
                    caption = finalCaption
                )
            } else {
                baleService.sendMessage(
                    token = token,
                    chatId = cleanChatId,
                    text = finalCaption
                )
            }
            _isBusyAction.value = false

            result
                .onSuccess {
                    offlineShopRepository.saveContentDraft(
                        ContentDraft(
                            id = draftIdToMarkPublished,
                            title = title.ifBlank { "پست منتشرشده" },
                            channel = cleanChatId,
                            body = body,
                            status = "PUBLISHED",
                            updatedAtEpochMs = System.currentTimeMillis()
                        )
                    )
                    showNotice("محتوا${if (posterBitmap != null) " همراه با پوستر" else ""} با موفقیت در $cleanChatId منتشر شد.")
                }
                .onFailure { err ->
                    showNotice("خطا در انتشار به بله: ${SecretMasker.safeMessage(err)}")
                }
        }
    }

    // --- SAF JSON Backup & Restore (Zero storage permissions, ZERO secrets exported) ---
    fun exportBackupToUri(uri: Uri) {
        viewModelScope.launch {
            _isBusyAction.value = true
            appContainer.backupManager.exportToUri(appContext, uri)
                .onSuccess { bytes ->
                    showNotice("فایل پشتیبان JSON بدون توکن با موفقیت ذخیره شد ($bytes کاراکتر).")
                }
                .onFailure {
                    showNotice("خطا در تهیه پشتیبان: ${SecretMasker.safeMessage(it)}")
                }
            _isBusyAction.value = false
        }
    }

    private val _pendingBackupRestorePreview = MutableStateFlow<BackupRestorePreview?>(null)
    val pendingBackupRestorePreview: StateFlow<BackupRestorePreview?> = _pendingBackupRestorePreview.asStateFlow()

    private val _backupRestoreError = MutableStateFlow<String?>(null)
    val backupRestoreError: StateFlow<String?> = _backupRestoreError.asStateFlow()

    fun restoreBackupFromUri(uri: Uri) {
        prepareBackupRestorePreviewFromUri(uri)
    }

    fun prepareBackupRestorePreviewFromUri(uri: Uri) {
        viewModelScope.launch {
            _isBusyAction.value = true
            _backupRestoreError.value = null
            appContainer.backupManager.previewFromUri(appContext, uri)
                .onSuccess { preview ->
                    _pendingBackupRestorePreview.value = preview
                }
                .onFailure { err ->
                    val message = SecretMasker.safeMessage(err)
                    _backupRestoreError.value = message
                    showNotice("خطا در بررسی پشتیبان: $message")
                }
            _isBusyAction.value = false
        }
    }

    fun confirmPendingBackupRestore() {
        val preview = _pendingBackupRestorePreview.value ?: return
        viewModelScope.launch {
            _isBusyAction.value = true
            appContainer.backupManager.applyPreview(preview)
                .onSuccess { summary ->
                    _pendingBackupRestorePreview.value = null
                    showNotice("بازیابی کامل شد: ${summary.restoredRecords} رکورد از نسخه ${summary.schemaVersion} وارد شد.")
                }
                .onFailure { err ->
                    val message = SecretMasker.safeMessage(err)
                    _pendingBackupRestorePreview.value = null
                    _backupRestoreError.value = message
                    showNotice("خطا در بازیابی پشتیبان: $message")
                }
            _isBusyAction.value = false
        }
    }

    fun dismissPendingBackupRestore() {
        _pendingBackupRestorePreview.value = null
    }

    fun clearBackupRestoreError() {
        _backupRestoreError.value = null
    }

    // --- Optional Firestore Cloud Sync (updatedAt conflict resolution) ---
    fun triggerCloudSync() {
        viewModelScope.launch {
            _isBusyAction.value = true
            offlineShopRepository.syncWithFirestore()
                .onSuccess { summary ->
                    showNotice("همگام‌سازی ابری انجام شد (دریافت: ${summary.pulledCount} | ارسال: ${summary.pushedCount}).")
                }
                .onFailure {
                    showNotice("همگام‌سازی ابری ناموفق بود: ${SecretMasker.safeMessage(it)}")
                }
            _isBusyAction.value = false
        }
    }

    // --- Bot Settings & Bale Management ---
    fun saveBotSettings(
        settings: BotSettings,
        verifyWithBale: Boolean,
        explicitlyClearedSecrets: Set<String> = emptySet()
    ) {
        viewModelScope.launch {
            val effectiveBotToken = when {
                com.example.data.local.SecretStore.KEY_BOT_TOKEN in explicitlyClearedSecrets -> ""
                settings.botToken.isNotBlank() -> settings.botToken
                else -> botSettings.value.botToken
            }
            val sanitizedSettings = if (effectiveBotToken.isNotBlank()) {
                when (val check = BaleTokenValidator.validate(effectiveBotToken)) {
                    is TokenValidationResult.Invalid -> {
                        showNotice(check.reasonFa)
                        return@launch
                    }
                    is TokenValidationResult.Valid -> settings.copy(botToken = check.sanitizedToken)
                }
            } else {
                settings.copy(botToken = "")
            }
            preferencesRepository.saveSettings(sanitizedSettings, explicitlyClearedSecrets)
            val savedSettings = preferencesRepository.settingsFlow.firstOrNull() ?: sanitizedSettings
            enqueueAndTriggerSync { enqueueSettingsCollections(savedSettings) }
            if (savedSettings.isServerConfigured) {
                viewModelScope.launch {
                    runCatching { appContainer.knowledgeServerSyncCoordinator.flushPendingQueue() }
                    refreshServerStatsAndOrders(silent = true)
                }
            }
            if (verifyWithBale && sanitizedSettings.botToken.isNotBlank()) {
                _isBusyAction.value = true
                baleService.getMe(sanitizedSettings.botToken)
                    .onSuccess { profile ->
                        preferencesRepository.saveSettings(
                            sanitizedSettings.copy(
                                botUsername = "@${profile.username}",
                                botDisplayName = profile.firstName
                            ),
                            explicitlyClearedSecrets
                        )
                        showNotice("اتصال به ربات بله @${profile.username} تأیید شد!")
                    }
                    .onFailure {
                        showNotice("تنظیمات ذخیره شد، اما تأیید توکن بله ناموفق بود: ${SecretMasker.safeMessage(it)}")
                    }
                _isBusyAction.value = false
            } else {
                showNotice("تنظیمات ربات، سرور، مدل هوش مصنوعی و درگاه‌ها ذخیره شد.")
            }
        }
    }

    // --- External Bale Bot Server Integration ---
    fun testBotServerConnection(
        baseUrl: String,
        adminKey: String,
        onResult: (Boolean, String) -> Unit
    ) {
        viewModelScope.launch {
            val res = appContainer.botServerApiClient.testHealth(baseUrl, adminKey)
            res.onSuccess { health ->
                onResult(health.ok, health.detailFa)
            }.onFailure { err ->
                onResult(false, SecretMasker.safeMessage(err, "خطا در تست اتصال به سرور."))
            }
        }
    }

    fun refreshServerStatsAndOrders(silent: Boolean = false) {
        viewModelScope.launch {
            val settings = preferencesRepository.settingsFlow.firstOrNull() ?: botSettings.value
            if (!settings.isServerConfigured) {
                _serverStatsState.value = ServerStatsUiState.NotConfigured
                _serverOrdersState.value = ServerOrdersUiState.NotConfigured
                if (!silent) {
                    showNotice("برای دریافت آمار و سفارش‌ها از سرور، ابتدا آدرس HTTPS و کلید مدیر را در تنظیمات «اتصال به سرور» وارد کنید.")
                }
                return@launch
            }
            _serverStatsState.value = ServerStatsUiState.Loading
            _serverOrdersState.value = ServerOrdersUiState.Loading

            val (statsRes, ordersRes) = coroutineScope {
                val statsDef = async {
                    appContainer.botServerApiClient.fetchStats(settings.botServerUrl, settings.serverAdminKey)
                }
                val ordersDef = async {
                    appContainer.botServerApiClient.fetchOrders(settings.botServerUrl, settings.serverAdminKey)
                }
                statsDef.await() to ordersDef.await()
            }

            statsRes.onSuccess { stats ->
                _serverStatsState.value = ServerStatsUiState.Ready(stats)
            }.onFailure { err ->
                val msg = SecretMasker.safeMessage(err, "خطا در دریافت آمار سرور.")
                _serverStatsState.value = ServerStatsUiState.Error(msg)
                if (!silent) showNotice(msg)
            }

            ordersRes.onSuccess { orders ->
                _serverOrdersState.value = ServerOrdersUiState.Ready(orders)
            }.onFailure { err ->
                val msg = SecretMasker.safeMessage(err, "خطا در دریافت سفارش‌های سرور.")
                _serverOrdersState.value = ServerOrdersUiState.Error(msg)
                if (!silent && statsRes.isSuccess) showNotice(msg)
            }
        }
    }

    fun syncAllKnowledgeToServer() {
        viewModelScope.launch {
            _isBusyAction.value = true
            try {
                val result = appContainer.knowledgeServerSyncCoordinator.syncAllExisting()
                _knowledgeLastStatus.value = result.summaryFa
                showNotice(result.summaryFa)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val msg = SecretMasker.safeMessage(e, "خطا در همگام‌سازی آموزش‌ها با سرور.")
                _knowledgeLastStatus.value = msg
                showNotice(msg)
            } finally {
                _isBusyAction.value = false
            }
        }
    }

    fun testGatewayLink(rawUrl: String, onResult: (Boolean, String) -> Unit) =
        gatewayWebhookCoordinator.testGatewayLink(rawUrl, onResult)

    fun registerDefaultBaleCommands() = gatewayWebhookCoordinator.registerDefaultBaleCommands()

    fun refreshWebhookInfo() = gatewayWebhookCoordinator.refreshWebhookInfo()

    fun updateWebhook(url: String) = gatewayWebhookCoordinator.updateWebhook(url)

    // --- AI Leather Sales Consultant (Concise + Expandable + Seller Coaching) ---
    private suspend fun decodeScaledBitmap(uri: Uri): Bitmap? = withContext(Dispatchers.IO) {
        try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            appContext.contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, bounds)
            }
            val maxDim = maxOf(bounds.outWidth, bounds.outHeight)
            var sampleSize = 1
            while (maxDim / sampleSize > 1024) {
                sampleSize *= 2
            }
            val opts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
            appContext.contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, opts)
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to decode attached image: ${SecretMasker.safeMessage(e)}")
            null
        }
    }

    fun sendAiConsultationMessage(
        prompt: String,
        attachedImageUri: Uri? = null,
        concise: Boolean = true
    ) {
        val cleanPrompt = prompt.trim()
        if (cleanPrompt.isEmpty() && attachedImageUri == null) return
        val finalPrompt = cleanPrompt.ifEmpty {
            "این تصویر محصول چرمی را بررسی کن، نوع چرم، حدود قیمت مناسب بازار و پیشنهاد فروش کوتاه ارائه بده."
        }

        val userMsgId = "u_${System.currentTimeMillis()}"
        _aiMessages.value = _aiMessages.value + AiChatMessage(
            id = userMsgId,
            fromUser = true,
            text = finalPrompt,
            hasImage = attachedImageUri != null
        )

        viewModelScope.launch {
            _aiStreamState.value = AiStreamState.Loading
            try {
                val bitmap = attachedImageUri?.let { decodeScaledBitmap(it) }
                val replyText = aiRepository.streamConsultation(
                    shopName = botSettings.value.shopName,
                    products = currentProducts(),
                    history = aiHistory.toList(),
                    userPrompt = finalPrompt,
                    attachedBitmap = bitmap,
                    primaryModelName = botSettings.value.aiPrimaryModel,
                    customApiKey = botSettings.value.geminiApiKey,
                    aiConfig = com.example.ai.AiRequestConfig.fromSettings(botSettings.value),
                    trainingItems = aiTrainingItems.value,
                    concise = concise,
                    onPartialText = { partial ->
                        _aiStreamState.value = AiStreamState.Streaming(partial)
                    }
                )
                if (replyText.isNotBlank()) {
                    aiHistory.add(content("user") { text(finalPrompt) })
                    aiHistory.add(content("model") { text(replyText) })
                    if (aiHistory.size > 12) {
                        repeat(2) { aiHistory.removeAt(0) }
                    }
                    _aiMessages.value = _aiMessages.value + AiChatMessage(
                        id = "m_${System.currentTimeMillis()}",
                        fromUser = false,
                        text = replyText,
                        isConcise = concise,
                        sourcePrompt = finalPrompt
                    )
                    _aiStreamState.value = AiStreamState.Idle
                } else {
                    _aiStreamState.value = AiStreamState.Error("مدل هوش مصنوعی پاسخ خالی برگرداند.")
                }
            } catch (e: TimeoutCancellationException) {
                _aiStreamState.value = AiStreamState.Error("زمان پاسخگویی به پایان رسید. لطفاً دوباره امتحان کنید.")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val safeErr = SecretMasker.safeMessage(e, "خطا در ارتباط با مشاور هوش مصنوعی.")
                Log.e(TAG, "AI consultation failed: $safeErr")
                _aiStreamState.value = AiStreamState.Error(safeErr)
            }
        }
    }

    fun expandAiResponse(previousReply: AiChatMessage) {
        val expandPrompt = buildString {
            append("توضیح کامل‌تر، دقیق‌تر و کاربردی‌تر درباره پاسخ قبلی بده")
            if (previousReply.sourcePrompt.isNotBlank()) {
                append(" (موضوع: ${previousReply.sourcePrompt.take(120)})")
            }
            append(":\n${previousReply.text.take(300)}")
        }
        sendAiConsultationMessage(prompt = expandPrompt, attachedImageUri = null, concise = false)
    }

    fun runSellerSalesCoaching() {
        viewModelScope.launch {
            _aiStreamState.value = AiStreamState.Loading
            _aiMessages.value = _aiMessages.value + AiChatMessage(
                id = "coach_q_${System.currentTimeMillis()}",
                fromUser = true,
                text = "بر اساس محصولات و مشتریان فعلی فروشگاه، بهترین پیشنهادهای هوشمند برای فروش بیشتر به من بده."
            )
            try {
                val coaching = aiRepository.generateSellerCoaching(
                    shopName = botSettings.value.shopName,
                    products = currentProducts(),
                    crmThreads = crmThreads.value,
                    trainingItems = aiTrainingItems.value,
                    primaryModelName = botSettings.value.aiPrimaryModel,
                    customApiKey = botSettings.value.geminiApiKey,
                    aiConfig = com.example.ai.AiRequestConfig.fromSettings(botSettings.value)
                )
                if (coaching.isNotBlank()) {
                    _aiMessages.value = _aiMessages.value + AiChatMessage(
                        id = "coach_a_${System.currentTimeMillis()}",
                        fromUser = false,
                        text = coaching,
                        isConcise = true,
                        sourcePrompt = "پیشنهاد هوشمند فروش برای مدیر فروشگاه"
                    )
                    _aiStreamState.value = AiStreamState.Idle
                } else {
                    _aiStreamState.value = AiStreamState.Error("پیشنهاد فروش دریافت نشد.")
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _aiStreamState.value = AiStreamState.Error(
                    SecretMasker.safeMessage(e, "خطا در تولید پیشنهاد فروش.")
                )
            }
        }
    }

    fun saveAiResponseAsAutoReply(title: String, keywords: String, replyText: String) {
        saveAutoReply(
            AutoReplyRule(
                title = title.ifBlank { "پاسخ هوشمند مشاور چرم" },
                keywords = keywords.ifBlank { "مشاوره، چرم طبیعی" },
                matchType = MatchType.CONTAINS.name,
                category = RuleCategory.SALES.name,
                replyText = replyText.take(1950),
                active = true,
                triggerCount = 0L
            )
        )
    }

    fun clearAiChat() {
        aiHistory.clear()
        _aiStreamState.value = AiStreamState.Idle
        _aiMessages.value = listOf(
            AiChatMessage(
                id = "welcome_reset",
                fromUser = false,
                text = "گفتگوی جدید با «استاد چرم‌یار» آغاز شد. سوال خرید، قیمت تقریبی یا پیشنهاد فروش خود را بپرسید.",
                isConcise = false
            )
        )
    }

    // --- HTML Export ---
    fun buildHtmlReport(): String {
        return HtmlExporter.generateDashboardHtml(
            settings = botSettings.value,
            products = currentProducts(),
            autoReplies = currentAutoReplies(),
            paymentLinks = currentPaymentLinks(),
            broadcasts = currentBroadcasts()
        )
    }

    // --- Website / WooCommerce API Catalog Sync (SSRF-protected HTTPS only) ---
    fun syncCatalogFromWebsiteApi(url: String, consumerKey: String, consumerSecret: String) {
        viewModelScope.launch {
            _isBusyAction.value = true
            try {
                val cleanUrl = url.trim()
                val updated = botSettings.value.copy(
                    websiteApiUrl = cleanUrl,
                    websiteApiKey = consumerKey.trim().ifBlank { botSettings.value.websiteApiKey },
                    websiteApiSecret = consumerSecret.trim().ifBlank { botSettings.value.websiteApiSecret }
                )
                preferencesRepository.saveSettings(updated)

                val syncService = com.example.data.network.WebsiteCatalogSyncService()
                when (val result = syncService.fetchProducts(
                    rawUrl = cleanUrl,
                    consumerKey = updated.websiteApiKey,
                    consumerSecret = updated.websiteApiSecret
                )) {
                    is com.example.data.network.WebsiteSyncResult.Success -> {
                        var imported = 0
                        for (product in result.products) {
                            val effective = if (product.id.isBlank()) product.copy(id = UUID.randomUUID().toString()) else product
                            val saveRes = shopRepository.saveProduct(effective)
                            if (saveRes.isSuccess) {
                                enqueueAndTriggerSync { enqueueProductUpsert(effective) }
                                imported++
                            }
                        }
                        _snackbarMessage.value = "$imported محصول با موفقیت از API سایت دریافت و ذخیره شد."
                    }
                    is com.example.data.network.WebsiteSyncResult.Error -> {
                        _snackbarMessage.value = result.messageFa
                    }
                }
            } finally {
                _isBusyAction.value = false
            }
        }
    }

    // --- Product Photo Picker (Zero-permission Photo Picker -> internal app storage) ---
    fun attachProductPhotoFromUri(product: LeatherProduct, uri: Uri) {
        viewModelScope.launch {
            _isBusyAction.value = true
            try {
                val savedFile = withContext(Dispatchers.IO) {
                    val bytes = appContext.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                        ?: return@withContext null
                    voiceAudioHelper.saveDownloadedMedia(
                        prefix = "prod_${product.id.take(10)}",
                        extension = "jpg",
                        bytes = bytes
                    )
                }
                if (savedFile != null) {
                    val updatedProduct = product.copy(imageUrl = Uri.fromFile(savedFile).toString())
                    val res = shopRepository.saveProduct(updatedProduct)
                    if (res.isSuccess) {
                        enqueueAndTriggerSync { enqueueProductUpsert(updatedProduct) }
                    }
                    _snackbarMessage.value = if (res.isSuccess) {
                        "عکس محصول ذخیره شد."
                    } else {
                        "خطا در ذخیره عکس محصول."
                    }
                } else {
                    _snackbarMessage.value = "خواندن تصویر انتخاب‌شده ناموفق بود."
                }
            } finally {
                _isBusyAction.value = false
            }
        }
    }

    // --- Bazoyar Auto-Reply Behavior Switches ---
    fun updateAutoReplyBehaviorToggles(
        customRulesEnabled: Boolean? = null,
        smartCatalogPhotoReplyEnabled: Boolean? = null,
        inlineButtonsEnabled: Boolean? = null,
        autoSendPaymentInfoEnabled: Boolean? = null
    ) {
        viewModelScope.launch {
            val current = botSettings.value
            val updated = current.copy(
                customRulesEnabled = customRulesEnabled ?: current.customRulesEnabled,
                smartCatalogPhotoReplyEnabled = smartCatalogPhotoReplyEnabled ?: current.smartCatalogPhotoReplyEnabled,
                inlineButtonsEnabled = inlineButtonsEnabled ?: current.inlineButtonsEnabled,
                autoSendPaymentInfoEnabled = autoSendPaymentInfoEnabled ?: current.autoSendPaymentInfoEnabled
            )
            preferencesRepository.saveSettings(updated)
            enqueueAndTriggerSync { enqueueSettingsCollections(updated) }
        }
    }

    // --- Bazoyar Per-Module Active/Inactive Status Toggles ---
    fun toggleBotModuleStatus(
        aiAutoAssistEnabled: Boolean? = null,
        autoVoiceReplyEnabled: Boolean? = null,
        customRulesEnabled: Boolean? = null,
        smartCatalogPhotoReplyEnabled: Boolean? = null,
        inlineButtonsEnabled: Boolean? = null,
        autoSendPaymentInfoEnabled: Boolean? = null,
        autoImportChannelProductsEnabled: Boolean? = null
    ) {
        viewModelScope.launch {
            val current = botSettings.value
            val updated = current.copy(
                aiAutoAssistEnabled = aiAutoAssistEnabled ?: current.aiAutoAssistEnabled,
                autoVoiceReplyEnabled = autoVoiceReplyEnabled ?: current.autoVoiceReplyEnabled,
                customRulesEnabled = customRulesEnabled ?: current.customRulesEnabled,
                smartCatalogPhotoReplyEnabled = smartCatalogPhotoReplyEnabled ?: current.smartCatalogPhotoReplyEnabled,
                inlineButtonsEnabled = inlineButtonsEnabled ?: current.inlineButtonsEnabled,
                autoSendPaymentInfoEnabled = autoSendPaymentInfoEnabled ?: current.autoSendPaymentInfoEnabled,
                autoImportChannelProductsEnabled = autoImportChannelProductsEnabled ?: current.autoImportChannelProductsEnabled
            )
            preferencesRepository.saveSettings(updated)
            enqueueAndTriggerSync { enqueueSettingsCollections(updated) }
        }
    }

    // --- Bale Channel Product Source & AI Approval Queue ---
    fun saveProductSourceChannels(rawChannels: String, autoImportEnabled: Boolean) {
        viewModelScope.launch {
            val current = botSettings.value
            val normalized = rawChannels.trim()
            val updated = current.copy(
                productSourceChannels = normalized,
                autoImportChannelProductsEnabled = autoImportEnabled
            )
            preferencesRepository.saveSettings(updated)
            enqueueAndTriggerSync { enqueueSettingsCollections(updated) }
            val count = current.copy(productSourceChannels = normalized).sourceChannelList().size
            showNotice(
                if (count > 0) {
                    "$count کانال بله برای دریافت خودکار محصول ذخیره شد."
                } else {
                    "فیلتر کانال پاک شد؛ ربات پست‌های تمام کانال‌هایی که ادمین آن‌هاست را بررسی می‌کند."
                }
            )
        }
    }

    fun verifyBaleChannelAccess(channelIdOrUsername: String, onResult: (Boolean, String) -> Unit) {
        viewModelScope.launch {
            val token = botSettings.value.botToken
            if (token.isBlank()) {
                val msg = "ابتدا توکن ربات بله را در تنظیمات (⚙️) ذخیره کنید."
                showNotice(msg)
                onResult(false, msg)
                return@launch
            }
            val queryId = ChannelProductAiExtractor.normalizeChannelIdentifierForApi(channelIdOrUsername)
            if (queryId.isBlank()) {
                val msg = "شناسه کانال (مثلاً @my_leather_channel، لینک ble.ir یا عدد chat_id) را وارد کنید."
                onResult(false, msg)
                return@launch
            }
            _isBusyAction.value = true
            try {
                baleService.checkBotAdminInChannel(token, queryId)
                    .onSuccess { checkResult ->
                        appContainer.pendingChannelProductStore.recordAdminCheck(checkResult)
                        val ok = checkResult.isBotAdmin != false && checkResult.chatId.isNotBlank()
                        showNotice(checkResult.detailFa)
                        onResult(ok, checkResult.detailFa)
                    }
                    .onFailure { err ->
                        val base = SecretMasker.safeMessage(
                            err,
                            "دسترسی به کانال ممکن نشد."
                        )
                        appContainer.pendingChannelProductStore.recordChannelError(queryId, base)
                        val msg = "$base\nراهنما: ۱) در @BotFather بله امکان عضویت ربات در کانال/گروه را فعال کنید. ۲) در تنظیمات کانال بله ربات را مدیر کنید و در صفحه «مجوز مدیر» حتماً «ارسال پیام» و «ارسال رسانه» را روشن کرده و دکمه «تایید» را بزنید."
                        showNotice(base)
                        onResult(false, msg)
                    }
            } finally {
                _isBusyAction.value = false
            }
        }
    }

    fun refreshChannelAdminStatuses() {
        viewModelScope.launch {
            val settings = botSettings.value
            if (settings.botToken.isBlank()) {
                showNotice("ابتدا توکن ربات بله را در تنظیمات (⚙️) ذخیره کنید.")
                return@launch
            }
            val targets = buildList {
                addAll(settings.sourceChannelList())
                appContainer.pendingChannelProductStore.channelStatuses.value.forEach { st ->
                    val candidate = st.resolvedChatId.ifBlank {
                        st.channelUsername.takeIf { it.isNotBlank() }?.let { "@$it" } ?: st.channelKey
                    }
                    if (candidate.isNotBlank()) add(candidate)
                }
            }.map { ChannelProductAiExtractor.normalizeChannelIdentifierForApi(it) }
                .filter { it.isNotBlank() }
                .distinct()

            if (targets.isEmpty()) {
                showNotice("هنوز کانالی تنظیم یا کشف نشده است. آیدی کانال را وارد کنید یا یک پست کانال را به ربات فوروارد کنید.")
                return@launch
            }
            _isBusyAction.value = true
            try {
                var adminCount = 0
                targets.forEach { target ->
                    baleService.checkBotAdminInChannel(settings.botToken, target)
                        .onSuccess { res ->
                            appContainer.pendingChannelProductStore.recordAdminCheck(res)
                            if (res.isBotAdmin == true) adminCount++
                        }
                        .onFailure { err ->
                            appContainer.pendingChannelProductStore.recordChannelError(
                                target,
                                SecretMasker.safeMessage(err, "خطا در بررسی وضعیت ادمین (getChatMember)")
                            )
                        }
                }
                showNotice("وضعیت ادمین ${targets.size} کانال با getChatMember بررسی شد ($adminCount کانال تأییدشده).")
            } finally {
                _isBusyAction.value = false
            }
        }
    }

    fun scanBaleChannelsForProducts() {
        viewModelScope.launch {
            val settings = botSettings.value
            if (settings.botToken.isBlank()) {
                showNotice("برای اسکن کانال‌های بله، ابتدا توکن ربات را در تنظیمات (⚙️) وارد کنید.")
                return@launch
            }
            _isBusyAction.value = true
            try {
                // Verify getChatMember admin status for configured & previously discovered channels
                val checkTargets = (
                    settings.sourceChannelList() +
                        appContainer.pendingChannelProductStore.channelStatuses.value.map { st ->
                            st.resolvedChatId.ifBlank { st.channelUsername.ifBlank { st.channelKey } }
                        }
                    ).map { ChannelProductAiExtractor.normalizeChannelIdentifierForApi(it) }
                    .filter { it.isNotBlank() }
                    .distinct()
                checkTargets.forEach { target ->
                    runCatching {
                        baleService.checkBotAdminInChannel(settings.botToken, target).onSuccess { res ->
                            appContainer.pendingChannelProductStore.recordAdminCheck(res)
                        }
                    }
                }

                appContainer.syncBaleUpdates(
                    autoRespondMatches = isLiveAutoResponderActive.value,
                    settingsOverride = settings.copy(autoImportChannelProductsEnabled = true),
                    rulesOverride = currentAutoReplies(),
                    productsOverride = currentProducts()
                ).onSuccess { sync ->
                    if (sync.importedChannelDrafts > 0) {
                        showNotice("${sync.importedChannelDrafts} محصول جدید از کانال/فوروارد بله شناسایی و توسط هوش مصنوعی تکمیل شد. برای ورود به کاتالوگ تایید بزنید.")
                    } else {
                        showNotice("پست محصول جدیدی در صف نبود. برای پست‌های قدیمی، پست کانال را به پی‌وی ربات فوروارد کنید و دوباره «اسکن کانال الان» را بزنید.")
                    }
                }.onFailure { err ->
                    showNotice("خطا در اسکن کانال بله: ${SecretMasker.safeMessage(err)}")
                }
            } finally {
                _isBusyAction.value = false
            }
        }
    }

    fun extractProductFromPastedChannelPost(
        channelLabel: String,
        postText: String,
        attachedPhotoUri: Uri? = null
    ) {
        viewModelScope.launch {
            val cleanText = postText.trim()
            if (cleanText.isBlank() && attachedPhotoUri == null) {
                showNotice("متن یا عکس پست کانال را وارد کنید.")
                return@launch
            }
            _isBusyAction.value = true
            try {
                var savedPhotoUri: String? = null
                var bitmap: Bitmap? = null
                if (attachedPhotoUri != null) {
                    bitmap = decodeScaledBitmap(attachedPhotoUri)
                    val savedFile = withContext(Dispatchers.IO) {
                        val bytes = appContext.contentResolver.openInputStream(attachedPhotoUri)?.use { it.readBytes() }
                            ?: return@withContext null
                        voiceAudioHelper.saveDownloadedMedia(
                            prefix = "ch_post_${System.currentTimeMillis() % 100000}",
                            extension = "jpg",
                            bytes = bytes
                        )
                    }
                    if (savedFile != null) {
                        savedPhotoUri = Uri.fromFile(savedFile).toString()
                    }
                }

                val cleanChannel = channelLabel.trim().ifBlank { "کانال بله" }
                val syntheticPost = BaleChannelPost(
                    updateId = System.currentTimeMillis(),
                    messageId = 0L,
                    chatId = cleanChannel,
                    channelUsername = cleanChannel.removePrefix("@"),
                    channelTitle = cleanChannel,
                    text = cleanText,
                    dateEpochSeconds = System.currentTimeMillis() / 1000L
                )

                val draft = appContainer.channelProductAiExtractor.extractProductDraft(
                    post = syntheticPost,
                    shopName = botSettings.value.shopName,
                    aiConfig = AiRequestConfig.fromSettings(botSettings.value),
                    localPhotoUri = savedPhotoUri,
                    attachedBitmap = bitmap,
                    forceIncludeAsProduct = true
                )

                if (draft != null) {
                    appContainer.pendingChannelProductStore.upsertPending(draft)
                    showNotice(
                        if (draft.aiCompleted) {
                            "محصول «${draft.title}» توسط هوش مصنوعی تشخیص و تکمیل شد! در صف تایید آماده است."
                        } else {
                            "محصول «${draft.title}» استخراج شد و در صف تایید قرار گرفت."
                        }
                    )
                } else {
                    showNotice("امکان استخراج محصول از این متن نبود.")
                }
            } finally {
                _isBusyAction.value = false
            }
        }
    }

    fun approvePendingChannelProduct(draft: PendingChannelProduct, editedProduct: LeatherProduct? = null) {
        viewModelScope.launch {
            _isBusyAction.value = true
            try {
                val baseProduct = editedProduct ?: draft.toLeatherProduct()
                val productToSave = if (baseProduct.id.isBlank()) baseProduct.copy(id = UUID.randomUUID().toString()) else baseProduct
                shopRepository.saveProduct(productToSave)
                    .onSuccess {
                        appContainer.pendingChannelProductStore.removePending(draft.id)
                        enqueueAndTriggerSync { enqueueProductUpsert(productToSave) }
                        showNotice("محصول «${productToSave.title}» تایید و به کاتالوگ اضافه شد.")
                    }
                    .onFailure { err ->
                        showNotice("خطا در افزودن محصول تاییدشده: ${SecretMasker.safeMessage(err)}")
                    }
            } finally {
                _isBusyAction.value = false
            }
        }
    }

    fun approveAllPendingChannelProducts() {
        viewModelScope.launch {
            val pending = pendingChannelProducts.value
            if (pending.isEmpty()) return@launch
            _isBusyAction.value = true
            try {
                var added = 0
                for (draft in pending) {
                    val raw = draft.toLeatherProduct()
                    val effective = if (raw.id.isBlank()) raw.copy(id = UUID.randomUUID().toString()) else raw
                    val res = shopRepository.saveProduct(effective)
                    if (res.isSuccess) {
                        appContainer.pendingChannelProductStore.removePending(draft.id)
                        enqueueAndTriggerSync { enqueueProductUpsert(effective) }
                        added++
                    }
                }
                showNotice("$added محصول از صف تایید کانال بله به کاتالوگ اضافه شد.")
            } finally {
                _isBusyAction.value = false
            }
        }
    }

    fun rejectPendingChannelProduct(draftId: String) {
        appContainer.pendingChannelProductStore.removePending(draftId)
        showNotice("پیش‌نویس محصول از صف تایید حذف شد.")
    }

    // --- Multi-Provider AI Connectivity Test ---
    fun testGapGptConnection(
        baseUrl: String,
        apiKey: String,
        selectedModel: String,
        provider: AiProvider = AiProvider.GAPGPT,
        onResult: (Boolean, String) -> Unit
    ) {
        viewModelScope.launch {
            _isBusyAction.value = true
            try {
                val res = aiRepository.testGapGptConnection(
                    baseUrl = baseUrl,
                    apiKey = apiKey,
                    selectedModel = selectedModel,
                    provider = provider
                )
                res.onSuccess { msg ->
                    showNotice(msg)
                    onResult(true, msg)
                }.onFailure { err ->
                    val safe = SecretMasker.safeMessage(err, "اتصال به ${provider.faLabel} ناموفق بود.")
                    showNotice(safe)
                    onResult(false, safe)
                }
            } finally {
                _isBusyAction.value = false
            }
        }
    }

    // --- Stage 6: Customer Needs Discovery CRM Edit & Settings ---
    fun saveManualCustomerNeedProfile(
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
    ) {
        viewModelScope.launch {
            appContainer.customerNeedProfileStore.saveManualCrmEdit(
                chatId = chatId,
                recipient = recipient,
                consumerGender = consumerGender,
                ageGroup = ageGroup,
                productType = productType,
                usage = usage,
                priority = priority,
                colorAndMatching = colorAndMatching,
                sizeAndFootWidth = sizeAndFootWidth,
                carrySize = carrySize,
                budget = budget,
                neededBy = neededBy
            )
            showNotice("پروفایل نیازسنجی مشتری در CRM ذخیره شد.")
        }
    }

    fun saveNeedsDiscoverySettings(config: NeedsDiscoverySettings) {
        viewModelScope.launch {
            preferencesRepository.saveNeedsDiscoverySettings(config)
            val saved = preferencesRepository.settingsFlow.firstOrNull() ?: botSettings.value
            enqueueAndTriggerSync { enqueueSettingsCollections(saved) }
            val statusLabel = if (config.enabled) "فعال (حداکثر ${config.effectiveMaxQuestions()} سؤال)" else "غیرفعال"
            showNotice("تنظیمات نیازسنجی مشتری ذخیره شد: $statusLabel")
        }
    }

    // --- Stage 8: Financial Events Ledger, Receipt Approval, Enriched CRM & Automated Follow-Up ---

    private suspend fun recordPaidLifecycleHook(order: PaymentLink) {
        runCatching {
            val customer = appContainer.customerOrderStore.getOrCreateCustomer(
                chatId = order.customerChatId,
                displayName = order.customerName
            )
            appContainer.financeCrmFollowUpStore.recordFinancialEvent(
                chatId = order.customerChatId,
                customerCode = customer.customerCode,
                customerName = customer.fullName.ifBlank { order.customerName },
                orderCode = order.trackingCode,
                productTitle = order.productName.ifBlank { order.title },
                amountToman = order.amountToman,
                gatewayType = order.gatewayEnum().faLabel,
                trackingCode = order.trackingCode,
                eventType = FinancialEventEntity.EVENT_PAYMENT_SUCCEEDED,
                financeStatus = FinancialEventEntity.STATUS_PAID,
                receiptApproved = true,
                note = "ثبت پرداخت موفق در بخش مالی"
            )
            appContainer.financeCrmFollowUpStore.updateFunnelStage(
                chatId = order.customerChatId,
                stage = CrmCustomerMetaEntity.STAGE_PAID_CUSTOMER,
                hotnessScore = 100,
                forceStage = true
            )
            appContainer.followUpEngine.stopOnPurchaseCompleted(order.customerChatId)
            appContainer.database.customerDao().getByChatId(order.customerChatId)?.let { cEnt ->
                val meta = appContainer.database.crmCustomerMetaDao().getByChatId(cEnt.chatId)
                appContainer.serverSyncCoordinator.enqueueCustomerUpsert(cEnt, meta)
            }
            appContainer.database.followUpScheduleDao().getByChatId(order.customerChatId)?.let { fEnt ->
                appContainer.serverSyncCoordinator.enqueueFollowUpUpsert(fEnt)
            }
        }
    }

    fun updateFinancialEventStatus(eventId: String, newStatus: String) {
        viewModelScope.launch {
            runCatching {
                appContainer.financeCrmFollowUpStore.updateFinancialStatus(eventId, newStatus)
                if (newStatus == FinancialEventEntity.STATUS_PAID) {
                    val event = financialEvents.value.firstOrNull { it.id == eventId }
                    if (event != null && event.chatId.isNotBlank()) {
                        appContainer.followUpEngine.stopOnPurchaseCompleted(event.chatId)
                        appContainer.financeCrmFollowUpStore.updateFunnelStage(
                            chatId = event.chatId,
                            stage = CrmCustomerMetaEntity.STAGE_PAID_CUSTOMER,
                            hotnessScore = 100,
                            forceStage = true
                        )
                        enqueueAndTriggerSync {
                            appContainer.database.customerDao().getByChatId(event.chatId)?.let { c ->
                                enqueueCustomerUpsert(c, appContainer.database.crmCustomerMetaDao().getByChatId(event.chatId))
                            }
                            appContainer.database.followUpScheduleDao().getByChatId(event.chatId)?.let { f ->
                                enqueueFollowUpUpsert(f)
                            }
                        }
                    }
                }
            }.onSuccess {
                showNotice("وضعیت رویداد مالی به «${FinancialEventEntity.financeStatusLabelFa(newStatus)}» تغییر کرد.")
            }.onFailure { err ->
                showNotice("خطا در تغییر وضعیت مالی: ${SecretMasker.safeMessage(err)}")
            }
        }
    }

    private val receiptReviewProcessor by lazy {
        com.example.finance.ReceiptReviewProcessor(
            financeCrmFollowUpStore = appContainer.financeCrmFollowUpStore,
            customerOrderStore = appContainer.customerOrderStore,
            followUpEngine = appContainer.followUpEngine,
            shopRepository = shopRepository,
            baleService = baleService,
            crmStore = crmStore
        )
    }

    fun approveReceiptAndMarkPaid(event: FinancialEventEntity, notifyCustomerInBale: Boolean = true) {
        viewModelScope.launch {
            _isBusyAction.value = true
            receiptReviewProcessor.approveReceiptAndMarkPaid(
                event = event,
                settings = botSettings.value,
                orders = ordersList.value,
                paymentLinks = currentPaymentLinks(),
                notifyCustomerInBale = notifyCustomerInBale
            ).onSuccess {
                _isBusyAction.value = false
                if (event.chatId.isNotBlank()) {
                    enqueueAndTriggerSync {
                        appContainer.database.orderDao().getAllOnce()
                            .filter { it.chatId == event.chatId }
                            .forEach { enqueueOrderUpsert(it) }
                        appContainer.database.paymentLinkDao().getAllOnce()
                            .filter { it.customerChatId == event.chatId }
                            .forEach { enqueuePaymentLinkUpsert(it.toDomain()) }
                        appContainer.database.customerDao().getByChatId(event.chatId)?.let { c ->
                            enqueueCustomerUpsert(c, appContainer.database.crmCustomerMetaDao().getByChatId(c.chatId))
                        }
                        appContainer.database.followUpScheduleDao().getByChatId(event.chatId)?.let { f ->
                            enqueueFollowUpUpsert(f)
                        }
                    }
                }
                showNotice("واریزی تأیید شد، وضعیت «پرداخت‌شده» ثبت گردید و پیام به مشتری ارسال شد.")
            }.onFailure { err ->
                _isBusyAction.value = false
                showNotice("خطا در تأیید واریزی: ${SecretMasker.safeMessage(err)}")
            }
        }
    }

    fun rejectReceipt(
        event: FinancialEventEntity,
        reason: String,
        notifyCustomerInBale: Boolean = true
    ) {
        viewModelScope.launch {
            _isBusyAction.value = true
            receiptReviewProcessor.rejectReceiptWithReason(
                event = event,
                reason = reason,
                settings = botSettings.value,
                notifyCustomerInBale = notifyCustomerInBale
            ).onSuccess {
                _isBusyAction.value = false
                if (event.chatId.isNotBlank()) {
                    enqueueAndTriggerSync {
                        appContainer.database.customerDao().getByChatId(event.chatId)?.let { c ->
                            enqueueCustomerUpsert(c, appContainer.database.crmCustomerMetaDao().getByChatId(c.chatId))
                        }
                    }
                }
                showNotice("رسید رد شد و دلیل آن برای مشتری ارسال گردید.")
            }.onFailure { err ->
                _isBusyAction.value = false
                showNotice("خطا در رد رسید: ${SecretMasker.safeMessage(err)}")
            }
        }
    }

    fun saveCrmMeta(
        chatId: String,
        funnelStage: String,
        hotnessScore: Int,
        managerNotes: String,
        birthdayOptIn: Boolean
    ) {
        viewModelScope.launch {
            runCatching {
                appContainer.financeCrmFollowUpStore.saveManagerNoteAndMeta(
                    chatId = chatId,
                    funnelStage = funnelStage,
                    hotnessScore = hotnessScore,
                    managerNotes = managerNotes,
                    birthdayOptIn = birthdayOptIn
                )
            }.onSuccess {
                enqueueAndTriggerSync {
                    val c = appContainer.database.customerDao().getByChatId(chatId)
                    val meta = appContainer.database.crmCustomerMetaDao().getByChatId(chatId)
                    if (c != null) {
                        enqueueCustomerUpsert(c, meta)
                    } else if (meta != null) {
                        val json = org.json.JSONObject()
                            .put("chatId", chatId)
                            .put("funnelStage", meta.funnelStage)
                            .put("hotnessScore", meta.hotnessScore)
                            .put("managerNotes", meta.managerNotes)
                            .put("birthdayOptIn", meta.birthdayOptIn)
                        enqueuePut(SyncCollection.CUSTOMERS, chatId, json)
                    }
                }
                showNotice("پروفایل CRM، مرحله قیف و یادداشت مدیر ذخیره شد.")
            }.onFailure { err ->
                showNotice("خطا در ذخیره پروفایل CRM: ${SecretMasker.safeMessage(err)}")
            }
        }
    }

    fun stopFollowUpManually(chatId: String) {
        viewModelScope.launch {
            runCatching {
                appContainer.followUpEngine.stopManually(chatId)
            }.onSuccess {
                enqueueAndTriggerSync {
                    appContainer.database.followUpScheduleDao().getByChatId(chatId)?.let { f ->
                        enqueueFollowUpUpsert(f)
                    }
                }
                showNotice("پیگیری خودکار برای این مشتری متوقف شد.")
            }.onFailure { err ->
                showNotice("خطا در توقف پیگیری: ${SecretMasker.safeMessage(err)}")
            }
        }
    }

    fun saveFollowUpSettings(config: FollowUpSettings) {
        viewModelScope.launch {
            preferencesRepository.saveFollowUpSettings(config)
            val saved = preferencesRepository.settingsFlow.firstOrNull() ?: botSettings.value
            enqueueAndTriggerSync { enqueueSettingsCollections(saved) }
            if (!config.enabled) {
                com.example.service.FollowUpWorker.cancelPending(appContext)
            } else {
                appContainer.followUpEngine.scheduleNextWorkerIfPossible()
            }
            if (config.birthdayReminderEnabled) {
                com.example.service.BirthdayReminderWorker.schedulePeriodic(appContext)
            } else {
                com.example.service.BirthdayReminderWorker.cancel(appContext)
            }
            val label = if (config.enabled) "فعال (حداکثر ${config.effectiveMaxReminders()} مرحله)" else "غیرفعال"
            showNotice("تنظیمات پیگیری خودکار و یادآور تولد ذخیره شد: $label")
        }
    }

    // =========================================================================
    // Stage 9: Foldered Knowledge Base & Dynamic Image Model Discovery
    // =========================================================================

    fun ensureDefaultKnowledgeFolders() {
        viewModelScope.launch {
            runCatching { appContainer.knowledgeBaseStore.ensureDefaultFolders() }
        }
    }

    fun ingestKnowledgeText(rawText: String, preferredFolderId: String? = null) {
        val clean = rawText.trim()
        if (clean.isBlank()) {
            showNotice("لطفاً متن آموزش ربات را وارد کنید.")
            return
        }
        viewModelScope.launch {
            _isBusyAction.value = true
            try {
                val outcome = appContainer.knowledgeOrganizerEngine.ingestTraining(
                    rawText = clean,
                    sourceType = KnowledgeItemEntity.SOURCE_TEXT,
                    preferredFolderId = preferredFolderId,
                    aiConfig = AiRequestConfig.fromSettings(botSettings.value)
                )
                enqueueAndTriggerSync {
                    enqueueKnowledgeFolderUpsert(outcome.folder)
                    enqueueKnowledgeItemUpsert(outcome.item, outcome.folder.slug)
                }
                appContainer.knowledgeServerSyncCoordinator.syncFolderedItemUpsert(
                    item = outcome.item,
                    folderSlug = outcome.folder.slug
                )
                _knowledgeLastStatus.value = outcome.summaryFa
                showNotice(outcome.summaryFa)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val err = SecretMasker.safeMessage(e, "خطا در ثبت آموزش در پایگاه دانش.")
                _knowledgeLastStatus.value = err
                showNotice(err)
            } finally {
                _isBusyAction.value = false
            }
        }
    }

    fun stopVoiceRecordingAndIngestKnowledge(preferredFolderId: String? = null) {
        val audioFile = voiceCoordinator.stopRecordingForExternalUse()
        if (audioFile == null || !audioFile.exists() || audioFile.length() < 256L) {
            showNotice("صدای ضبط‌شده کوتاه یا نامعتبر بود؛ لطفاً دوباره ضبط کنید.")
            return
        }
        viewModelScope.launch {
            _isBusyAction.value = true
            try {
                val audioBytes = withContext(Dispatchers.IO) { audioFile.readBytes() }
                val transcriptRes = aiRepository.transcribeCustomerVoice(
                    audioBytes = audioBytes,
                    mimeType = "audio/mp4",
                    aiConfig = AiRequestConfig.fromSettings(botSettings.value)
                )
                val transcript = transcriptRes.getOrElse { err ->
                    val msg = "تبدیل ویس آموزش به متن ناموفق بود: ${SecretMasker.safeMessage(err)}"
                    _knowledgeLastStatus.value = msg
                    showNotice(msg)
                    return@launch
                }.trim()
                if (transcript.isBlank()) {
                    showNotice("متنی از ویس استخراج نشد؛ لطفاً واضح‌تر صحبت کنید.")
                    return@launch
                }
                val outcome = appContainer.knowledgeOrganizerEngine.ingestTraining(
                    rawText = transcript,
                    sourceType = KnowledgeItemEntity.SOURCE_VOICE,
                    preferredFolderId = preferredFolderId,
                    aiConfig = AiRequestConfig.fromSettings(botSettings.value)
                )
                enqueueAndTriggerSync {
                    enqueueKnowledgeFolderUpsert(outcome.folder)
                    enqueueKnowledgeItemUpsert(outcome.item, outcome.folder.slug)
                }
                appContainer.knowledgeServerSyncCoordinator.syncFolderedItemUpsert(
                    item = outcome.item,
                    folderSlug = outcome.folder.slug
                )
                val fullSummary = "🎙️ متن استخراج‌شده: «${transcript.take(60)}»\n${outcome.summaryFa}"
                _knowledgeLastStatus.value = fullSummary
                showNotice(outcome.summaryFa)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val err = SecretMasker.safeMessage(e, "خطا در پردازش آموزش صوتی.")
                _knowledgeLastStatus.value = err
                showNotice(err)
            } finally {
                _isBusyAction.value = false
            }
        }
    }

    fun createKnowledgeFolder(name: String) {
        if (name.trim().isBlank()) return
        viewModelScope.launch {
            runCatching {
                appContainer.knowledgeBaseStore.createOrFindFolder(name)
            }.onSuccess { folder ->
                enqueueAndTriggerSync { enqueueKnowledgeFolderUpsert(folder) }
                val msg = "پوشه «${folder.name}» در پایگاه دانش آماده شد."
                _knowledgeLastStatus.value = msg
                showNotice(msg)
            }.onFailure { err ->
                showNotice("خطا در ساخت پوشه: ${SecretMasker.safeMessage(err)}")
            }
        }
    }

    fun editKnowledgeItem(
        id: String,
        title: String,
        content: String,
        folderId: String,
        keywords: String
    ) {
        viewModelScope.launch {
            runCatching {
                appContainer.knowledgeBaseStore.editItem(id, title, content, folderId, keywords)
            }.onSuccess { updated ->
                if (updated != null) {
                    enqueueAndTriggerSync { enqueueKnowledgeItemUpsert(updated) }
                    appContainer.knowledgeServerSyncCoordinator.syncFolderedItemUpsert(updated)
                    val msg = "آیتم «${updated.title}» با نسخه v${updated.version} ذخیره و همگام‌سازی شد."
                    _knowledgeLastStatus.value = msg
                    showNotice(msg)
                }
            }.onFailure { err ->
                showNotice("خطا در ویرایش دانش: ${SecretMasker.safeMessage(err)}")
            }
        }
    }

    fun moveKnowledgeItem(id: String, targetFolderId: String) {
        viewModelScope.launch {
            runCatching {
                appContainer.knowledgeBaseStore.moveItem(id, targetFolderId)
            }.onSuccess {
                appContainer.knowledgeBaseStore.getItemById(id)?.let { moved ->
                    enqueueAndTriggerSync { enqueueKnowledgeItemUpsert(moved) }
                    appContainer.knowledgeServerSyncCoordinator.syncFolderedItemUpsert(moved)
                }
                showNotice("آیتم دانش به پوشه جدید منتقل و به سرور ارسال شد.")
            }.onFailure { err ->
                showNotice("خطا در جابه‌جایی: ${SecretMasker.safeMessage(err)}")
            }
        }
    }

    fun toggleKnowledgeItem(id: String, enabled: Boolean) {
        viewModelScope.launch {
            runCatching {
                appContainer.knowledgeBaseStore.toggleItem(id, enabled)
            }.onSuccess {
                appContainer.knowledgeBaseStore.getItemById(id)?.let { toggled ->
                    enqueueAndTriggerSync { enqueueKnowledgeItemUpsert(toggled) }
                    appContainer.knowledgeServerSyncCoordinator.syncFolderedItemUpsert(toggled)
                }
            }
        }
    }

    fun deleteKnowledgeItem(id: String) {
        viewModelScope.launch {
            runCatching {
                appContainer.knowledgeBaseStore.deleteItem(id)
            }.onSuccess {
                enqueueAndTriggerSync { enqueueKnowledgeItemDelete(id) }
                appContainer.knowledgeServerSyncCoordinator.syncItemDelete(id)
                showNotice("آیتم از پایگاه دانش حذف و به سرور اعلام شد.")
            }
        }
    }

    fun refreshAvailableImageModels(
        settingsOverride: BotSettings? = null,
        onResult: (Boolean, String) -> Unit = { _, _ -> }
    ) {
        viewModelScope.launch {
            _isLoadingImageModels.value = true
            _imageModelsError.value = null
            try {
                val effectiveSettings = settingsOverride ?: botSettings.value
                val res = aiRepository.discoverAvailableImageModels(
                    AiRequestConfig.fromSettings(effectiveSettings)
                )
                res.onSuccess { models ->
                    preferencesRepository.saveCachedImageModels(models)
                    if (models.isEmpty()) {
                        val msg = "هیچ مدل تصویرسازی فعالی برای کلید/سرویس فعلی یافت نشد. ممکن است کلید شما دسترسی تصویرسازی نداشته باشد."
                        _imageModelsError.value = msg
                        showNotice(msg)
                        onResult(false, msg)
                    } else {
                        if (effectiveSettings.aiImageModel.isBlank()) {
                            preferencesRepository.saveAiImageModel(models.first())
                        }
                        val msg = "${models.size} مدل تصویرسازی شناسایی و کش شد: ${models.take(4).joinToString("، ")}"
                        _imageModelsError.value = null
                        showNotice(msg)
                        onResult(true, msg)
                    }
                }.onFailure { err ->
                    val msg = SecretMasker.safeMessage(err, "خطا در دریافت لیست مدل‌های تصویر.")
                    _imageModelsError.value = msg
                    showNotice(msg)
                    onResult(false, msg)
                }
            } finally {
                _isLoadingImageModels.value = false
            }
        }
    }

    fun saveSelectedImageModel(modelId: String) {
        viewModelScope.launch {
            preferencesRepository.saveAiImageModel(modelId)
            showNotice(
                if (modelId.isBlank()) "مدل تصویرسازی روی انتخاب خودکار از لیست کش‌شده قرار گرفت."
                else "مدل تصویرسازی روی «$modelId» ذخیره شد."
            )
        }
    }
}
