package com.example.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.ai.AiRequestConfig
import com.example.ai.LeatherAiRepository
import com.example.ai.NeedsDiscoverySettings
import com.example.ai.TtsCatalog
import com.example.ai.TtsConfig
import com.example.ai.VoiceDispatchLogEntry
import com.example.crm.FollowUpSettings
import com.example.data.local.BotPreferencesRepository
import com.example.data.local.CrmStore
import com.example.data.local.CustomerRecord
import com.example.data.local.FolderedKnowledgeEntry
import com.example.data.local.OrderRecord
import com.example.data.local.VoiceAudioHelper
import com.example.data.local.database.entities.CrmCustomerMetaEntity
import com.example.data.local.database.entities.CustomerNeedProfileEntity
import com.example.data.local.database.entities.FinancialEventEntity
import com.example.data.local.database.entities.FollowUpScheduleEntity
import com.example.data.local.database.entities.KnowledgeFolderEntity
import com.example.data.local.database.entities.KnowledgeItemEntity
import com.example.data.local.database.entities.OrderEntity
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
import com.example.data.model.RuleCategory
import com.example.data.model.formatToman
import com.example.data.remote.BaleBotService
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
import com.example.studio.ContentPolicyGuard
import com.example.studio.PostTemplate
import com.example.studio.PostTone
import com.example.studio.PosterExportHelper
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

    val channelStatuses: StateFlow<List<ChannelMonitorStatus>> =
        appContainer.pendingChannelProductStore.channelStatuses

    val channelLogs: StateFlow<List<ChannelExtractionLogEntry>> =
        appContainer.pendingChannelProductStore.extractionLogs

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
        preferencesRepository.settingsFlow
    ) { running, settings ->
        running || (settings.liveAutoPollingEnabled && settings.botToken.isNotBlank())
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000L),
        initialValue = BalePollingService.isRunning.value
    )

    val pollingServiceState: StateFlow<PollingServiceState> = combine(
        BalePollingService.serviceState,
        preferencesRepository.pollingStatusNoteFlow
    ) { svc, persistedNote ->
        if (svc.statusNoteFa.isBlank() && persistedNote.isNotBlank()) {
            svc.copy(
                statusNoteFa = persistedNote,
                workManagerFallbackActive = svc.workManagerFallbackActive || persistedNote.contains("WorkManager")
            )
        } else {
            svc
        }
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000L),
        initialValue = BalePollingService.serviceState.value
    )

    val broadcastState: StateFlow<BroadcastEngineState> = appContainer.broadcastEngine.state

    private val _recordedVoicePreviewPath = MutableStateFlow<String?>(null)
    val recordedVoicePreviewPath: StateFlow<String?> = _recordedVoicePreviewPath.asStateFlow()

    private val _snackbarMessage = MutableStateFlow<String?>(null)
    val snackbarMessage: StateFlow<String?> = _snackbarMessage.asStateFlow()

    private val _incomingMessages = MutableStateFlow<List<IncomingBaleMessage>>(emptyList())
    val incomingMessages: StateFlow<List<IncomingBaleMessage>> = _incomingMessages.asStateFlow()

    private val _isFetchingUpdates = MutableStateFlow(false)
    val isFetchingUpdates: StateFlow<Boolean> = _isFetchingUpdates.asStateFlow()

    private val _isRecordingVoice = MutableStateFlow(false)
    val isRecordingVoice: StateFlow<Boolean> = _isRecordingVoice.asStateFlow()

    private val _playingAudioKey = MutableStateFlow<String?>(null)
    val playingAudioKey: StateFlow<String?> = _playingAudioKey.asStateFlow()

    val voiceDispatchLogs: StateFlow<List<VoiceDispatchLogEntry>> = appContainer.voiceDispatchLogs

    private val _dynamicGeminiTtsModels = MutableStateFlow<List<String>>(emptyList())
    val dynamicGeminiTtsModels: StateFlow<List<String>> = _dynamicGeminiTtsModels.asStateFlow()

    private val _isLoadingGeminiTtsModels = MutableStateFlow(false)
    val isLoadingGeminiTtsModels: StateFlow<Boolean> = _isLoadingGeminiTtsModels.asStateFlow()

    private val _customerAnalysisMap = MutableStateFlow<Map<String, String>>(emptyMap())
    val customerAnalysisMap: StateFlow<Map<String, String>> = _customerAnalysisMap.asStateFlow()

    private val _webhookStatus = MutableStateFlow<BaleWebhookStatus?>(null)
    val webhookStatus: StateFlow<BaleWebhookStatus?> = _webhookStatus.asStateFlow()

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
            preferencesRepository.settingsFlow
                .map { it.liveAutoPollingEnabled && it.botToken.isNotBlank() }
                .distinctUntilChanged()
                .collectLatest { shouldRun ->
                    if (shouldRun) {
                        BalePollingService.start(appContext)
                    } else if (BalePollingService.isRunning.value) {
                        BalePollingService.stop(appContext)
                    }
                }
        }
    }

    override fun onCleared() {
        voiceAudioHelper.stopPlayback()
        if (_isRecordingVoice.value) {
            voiceAudioHelper.stopRecording(discard = true)
            _isRecordingVoice.value = false
        }
        super.onCleared()
    }

    fun setLiveAutoPolling(enabled: Boolean) {
        viewModelScope.launch {
            val current = botSettings.value
            if (enabled && current.botToken.isBlank()) {
                showNotice("برای روشن کردن پاسخگوی خودکار، ابتدا توکن ربات بله را در تنظیمات (⚙️) ذخیره کنید.")
                return@launch
            }
            val updated = current.copy(
                liveAutoPollingEnabled = enabled,
                aiAutoAssistEnabled = if (enabled) true else current.aiAutoAssistEnabled
            )
            preferencesRepository.saveSettings(updated)
            if (enabled) {
                preferencesRepository.savePollingStatusNote("")
                BalePollingService.start(appContext)
                showNotice("سرویس پس‌زمینه پاسخگوی خودکار AI روشن شد! (در اندروید ۱۵ پس از سقف ۶ ساعته dataSync، ادامه پایش خودکار به WorkManager سپرده می‌شود).")
            } else {
                preferencesRepository.savePollingStatusNote("")
                BalePollingService.stop(appContext)
                showNotice("سرویس پس‌زمینه پاسخگوی خودکار متوقف شد.")
            }
        }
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
            shopRepository.saveProduct(product)
                .onSuccess { showNotice("محصول با موفقیت در کاتالوگ ذخیره شد.") }
                .onFailure { showNotice("خطا در ذخیره محصول: ${SecretMasker.safeMessage(it)}") }
        }
    }

    fun deleteProduct(productId: String) {
        viewModelScope.launch {
            shopRepository.deleteProduct(productId)
                .onSuccess { showNotice("محصول از کاتالوگ حذف شد.") }
                .onFailure { showNotice("خطا در حذف محصول: ${SecretMasker.safeMessage(it)}") }
        }
    }

    fun seedStarterTemplates() {
        viewModelScope.launch {
            _isBusyAction.value = true
            shopRepository.seedStarterLeatherTemplates()
                .onSuccess { showNotice("۲۰ مدل نمونه محصول چرم و ۴ قانون پاسخ خودکار به کاتالوگ اضافه شد.") }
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
            val token = botSettings.value.botToken
            if (token.isBlank()) {
                showNotice("ابتدا توکن ربات بله را در تنظیمات ربات وارد کنید.")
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
            val payUrl = product.paymentUrl?.takeIf { it.isNotBlank() }
            val img = product.imageUrl?.trim().orEmpty()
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
                    crmStore.appendOutgoing(
                        chatId = resolvedChatId,
                        customerName = "مشتری $resolvedChatId",
                        customerUsername = "",
                        text = caption,
                        replySource = "SELLER_MANUAL",
                        photoUrl = product.imageUrl
                    )
                    showNotice("کارت محصول با موفقیت به چت $resolvedChatId در بله ارسال شد.")
                }
                .onFailure { showNotice("خطا در ارسال به بله: ${SecretMasker.safeMessage(it)}") }
        }
    }

    // --- Auto-Replies ---
    fun saveAutoReply(rule: AutoReplyRule) {
        viewModelScope.launch {
            shopRepository.saveAutoReply(rule)
                .onSuccess { showNotice("قانون پاسخ خودکار ذخیره شد.") }
                .onFailure { showNotice("خطا در ذخیره قانون: ${SecretMasker.safeMessage(it)}") }
        }
    }

    fun toggleAutoReply(ruleId: String, active: Boolean) {
        viewModelScope.launch {
            shopRepository.toggleAutoReply(ruleId, active)
                .onFailure { showNotice("خطا در تغییر وضعیت: ${SecretMasker.safeMessage(it)}") }
        }
    }

    fun deleteAutoReply(ruleId: String) {
        viewModelScope.launch {
            shopRepository.deleteAutoReply(ruleId)
                .onSuccess { showNotice("قانون پاسخ خودکار حذف شد.") }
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
                .onSuccess { showNotice("فاکتور و روش پرداخت با موفقیت ثبت شد.") }
                .onFailure { showNotice("خطا در ثبت لینک پرداخت: ${SecretMasker.safeMessage(it)}") }
        }
    }

    fun markPaymentStatus(linkId: String, status: PaymentStatus) {
        viewModelScope.launch {
            shopRepository.updatePaymentStatus(linkId, status)
                .onSuccess {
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
                .onSuccess { showNotice("رکورد لینک پرداخت حذف شد.") }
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
            shopRepository.addContact(contact)
                .onSuccess { showNotice("مخاطب/کانال بله ذخیره شد.") }
                .onFailure { showNotice("خطا در ذخیره مخاطب: ${SecretMasker.safeMessage(it)}") }
        }
    }

    fun deleteContact(contactId: String) {
        viewModelScope.launch {
            shopRepository.deleteContact(contactId)
                .onSuccess { showNotice("مخاطب حذف شد.") }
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
            val token = botSettings.value.botToken
            if (token.isBlank()) {
                showNotice("برای ارسال پیام انبوه واقعی در بله، ابتدا توکن ربات را در تنظیمات وارد کنید.")
                return@launch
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

            preferencesRepository.saveBroadcastRateLimitMs(rateLimitDelayMs)
            val request = BroadcastRequest(
                title = title.ifBlank { "کمپین پیام انبوه بله" },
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
                shopRepository.logBroadcastCampaign(outcome.campaignLog)
                if (voiceFile != null && voiceFile.absolutePath == _recordedVoicePreviewPath.value) {
                    _recordedVoicePreviewPath.value = null
                    voiceAudioHelper.consumePendingPreviewFile()
                }
                val failHint = outcome.failureReasons.entries.firstOrNull()?.let { (id, reason) ->
                    " | علت ($id): $reason"
                }.orEmpty()
                showNotice("ارسال انبوه پایان یافت: ${outcome.campaignLog.deliveredCount} موفق، ${outcome.campaignLog.failedCount} ناموفق.$failHint")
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
                shopRepository.logBroadcastCampaign(outcome.campaignLog)
                val failHint = outcome.failureReasons.entries.firstOrNull()?.let { (id, reason) ->
                    " | علت ($id): $reason"
                }.orEmpty()
                showNotice("ادامه ارسال انبوه تکمیل شد: ${outcome.campaignLog.deliveredCount} موفق، ${outcome.campaignLog.failedCount} ناموفق.$failHint")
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
            val token = botSettings.value.botToken
            if (token.isBlank()) {
                showNotice("توکن ربات بله تنظیم نشده است.")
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
                    crmStore.appendOutgoing(
                        chatId = chatId,
                        customerName = customerName,
                        customerUsername = customerUsername,
                        text = finalCaption,
                        replySource = "SELLER_MANUAL",
                        photoUrl = product?.imageUrl ?: galleryUri?.toString()
                    )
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

    fun startVoiceRecording() {
        voiceAudioHelper.startRecording()
            .onSuccess {
                _recordedVoicePreviewPath.value = null
                _isRecordingVoice.value = true
                showNotice("ضبط صدا (AAC/M4A) شروع شد… برای توقف و پیش‌شنود دکمه توقف را بزنید.")
            }
            .onFailure {
                _isRecordingVoice.value = false
                showNotice("امکان ضبط صدا نیست: ${SecretMasker.safeMessage(it, "دسترسی میکروفون را بررسی کنید.")}")
            }
    }

    fun stopVoiceRecordingForPreview() {
        val file = voiceAudioHelper.stopRecordingForPreview()
        _isRecordingVoice.value = false
        if (file == null) {
            _recordedVoicePreviewPath.value = null
            showNotice("صدای ضبط‌شده خیلی کوتاه بود؛ لطفاً دوباره ضبط کنید.")
        } else {
            _recordedVoicePreviewPath.value = file.absolutePath
            showNotice("ویس ضبط شد! می‌توانید پیش‌شنود بگیرید و سپس ارسال کنید.")
        }
    }

    fun discardVoicePreview() {
        voiceAudioHelper.discardRecordedPreview()
        if (_playingAudioKey.value == "voice_preview") {
            _playingAudioKey.value = null
        }
        _recordedVoicePreviewPath.value = null
    }

    fun cancelVoiceRecording() {
        voiceAudioHelper.stopRecording(discard = true)
        _isRecordingVoice.value = false
        _recordedVoicePreviewPath.value = null
    }

    fun sendRecordedVoicePreviewToBale(
        chatId: String,
        customerName: String,
        customerUsername: String,
        caption: String = ""
    ) {
        val audioFile = voiceAudioHelper.consumePendingPreviewFile()
        _recordedVoicePreviewPath.value = null
        if (audioFile == null) {
            showNotice("فایل صوتی آماده ارسال وجود ندارد.")
            return
        }
        dispatchVoiceFileToBale(chatId, customerName, customerUsername, audioFile, caption)
    }

    fun stopAndSendVoiceToBale(
        chatId: String,
        customerName: String,
        customerUsername: String,
        caption: String = ""
    ) {
        val audioFile = voiceAudioHelper.stopRecording(discard = false)
        _isRecordingVoice.value = false
        _recordedVoicePreviewPath.value = null
        if (audioFile == null) {
            showNotice("صدای ضبط‌شده خیلی کوتاه بود؛ لطفاً دوباره ضبط کنید.")
            return
        }
        dispatchVoiceFileToBale(chatId, customerName, customerUsername, audioFile, caption)
    }

    private fun dispatchVoiceFileToBale(
        chatId: String,
        customerName: String,
        customerUsername: String,
        audioFile: File,
        caption: String
    ) {
        viewModelScope.launch {
            val token = botSettings.value.botToken
            if (token.isBlank()) {
                showNotice("ابتدا توکن ربات بله را در تنظیمات وارد کنید.")
                return@launch
            }
            _isBusyAction.value = true
            val res = baleService.sendVoiceFile(
                token = token,
                chatId = chatId,
                audioFile = audioFile,
                caption = caption.trim()
            )
            _isBusyAction.value = false
            res.onSuccess {
                crmStore.appendOutgoing(
                    chatId = chatId,
                    customerName = customerName,
                    customerUsername = customerUsername,
                    text = caption.ifBlank { "🎤 پیام صوتی ارسال‌شده توسط فروشنده" },
                    replySource = "VOICE",
                    voiceFilePath = audioFile.absolutePath
                )
                showNotice("پیام صوتی با موفقیت در بله ارسال شد.")
            }.onFailure {
                showNotice("خطا در ارسال صوت به بله: ${SecretMasker.safeMessage(it)}")
            }
        }
    }

    fun togglePlayAudio(key: String, source: String) {
        if (_playingAudioKey.value == key) {
            voiceAudioHelper.stopPlayback()
            _playingAudioKey.value = null
            return
        }
        _playingAudioKey.value = key
        voiceAudioHelper.playUrlOrFile(
            source = source,
            onComplete = { _playingAudioKey.value = null },
            onError = { err ->
                _playingAudioKey.value = null
                showNotice(err)
            }
        )
    }

    fun refreshGeminiTtsModels(apiKeyOverride: String? = null) {
        viewModelScope.launch {
            val effectiveKey = apiKeyOverride?.trim().takeIf { !it.isNullOrBlank() }
                ?: botSettings.value.geminiApiKey
            if (effectiveKey.isBlank()) {
                showNotice("برای دریافت پویا از ListModels، کلید اختصاصی Gemini را در تنظیمات وارد کنید.")
                return@launch
            }
            _isLoadingGeminiTtsModels.value = true
            val res = aiRepository.fetchAvailableGeminiTtsModels(effectiveKey)
            _isLoadingGeminiTtsModels.value = false
            res.onSuccess { models ->
                _dynamicGeminiTtsModels.value = models
                if (models.isNotEmpty()) {
                    showNotice("${models.size} مدل صوتی Gemini از ListModels دریافت شد.")
                } else {
                    showNotice("مدل صوتی جدیدی غیر از فهرست پیش‌فرض در ListModels یافت نشد.")
                }
            }.onFailure { err ->
                showNotice(SecretMasker.safeMessage(err, "خطا در دریافت مدل‌های صوتی Gemini"))
            }
        }
    }

    fun previewTtsVoice(
        draftTts: TtsConfig,
        geminiKeyOverride: String = "",
        gapGptKeyOverride: String = "",
        gapGptBaseUrlOverride: String = "",
        onStatus: (Boolean, String) -> Unit
    ) {
        viewModelScope.launch {
            val previewKey = "tts_preview"
            if (_playingAudioKey.value == previewKey) {
                voiceAudioHelper.stopPlayback()
                _playingAudioKey.value = null
            }
            val currentSettings = botSettings.value
            val strictDraft = draftTts.copy(allowFallback = false)
            val previewAiConfig = AiRequestConfig.fromSettings(currentSettings).copy(
                customGeminiApiKey = geminiKeyOverride.trim().ifBlank { currentSettings.geminiApiKey },
                gapGptApiKey = gapGptKeyOverride.trim().ifBlank { currentSettings.gapGptApiKey },
                gapGptBaseUrl = gapGptBaseUrlOverride.trim().ifBlank { currentSettings.gapGptBaseUrl },
                ttsConfig = strictDraft
            )

            onStatus(false, "در حال تولید پیش‌نمایش با گوینده ${strictDraft.effectiveVoiceName()}…")
            val synthRes = voiceAudioHelper.synthesizePersianSpeechToFile(
                text = TtsCatalog.PREVIEW_SENTENCE_FA,
                cloudSynthesizer = { cleanText ->
                    aiRepository.synthesizePersianSpeech(
                        text = cleanText,
                        aiConfig = previewAiConfig,
                        ttsOverride = strictDraft
                    )
                },
                allowDeviceTtsFallback = false
            )
            val synthFile = synthRes.getOrNull()
            if (synthFile == null) {
                val errMsg = SecretMasker.safeMessage(
                    synthRes.exceptionOrNull(),
                    "تولید پیش‌نمایش صوتی ناموفق بود."
                )
                appContainer.recordVoiceDispatch(
                    VoiceDispatchLogEntry(
                        provider = strictDraft.provider.name,
                        model = strictDraft.effectiveModel(),
                        voiceName = strictDraft.effectiveVoiceName(),
                        format = "none",
                        success = false,
                        detailFa = "خطا در پیش‌نمایش صدا: $errMsg"
                    )
                )
                onStatus(false, errMsg)
                return@launch
            }

            Log.i(
                "VoiceDispatch",
                "preview | provider=${synthFile.provider.name} | model=${synthFile.model} | voiceName=${synthFile.voiceName} | format=${synthFile.format}"
            )
            appContainer.recordVoiceDispatch(
                VoiceDispatchLogEntry(
                    provider = synthFile.provider.name,
                    model = synthFile.model,
                    voiceName = synthFile.voiceName,
                    format = synthFile.format,
                    success = true,
                    detailFa = "پیش‌نمایش موفق صدا (${synthFile.format})"
                )
            )
            _playingAudioKey.value = previewKey
            onStatus(true, "در حال پخش: ${synthFile.voiceName} (${synthFile.model} • ${synthFile.format})")
            voiceAudioHelper.playUrlOrFile(
                source = synthFile.file.absolutePath,
                onComplete = {
                    if (_playingAudioKey.value == previewKey) _playingAudioKey.value = null
                    onStatus(true, "پخش پیش‌نمایش با گوینده ${synthFile.voiceName} کامل شد.")
                },
                onError = { err ->
                    if (_playingAudioKey.value == previewKey) _playingAudioKey.value = null
                    onStatus(false, err)
                }
            )
        }
    }

    fun saveDefaultTtsConfig(config: TtsConfig) {
        viewModelScope.launch {
            preferencesRepository.saveTtsConfig(config)
            showNotice("گوینده «${config.effectiveVoiceName()}» (${config.effectiveModel()}) به‌عنوان گوینده پیش‌فرض ذخیره شد.")
        }
    }

    fun speakAiText(text: String) {
        viewModelScope.launch {
            val key = "tts_${text.hashCode()}"
            if (_playingAudioKey.value == key) {
                voiceAudioHelper.stopPlayback()
                _playingAudioKey.value = null
                return@launch
            }
            _playingAudioKey.value = key
            val settings = botSettings.value
            val aiConfig = AiRequestConfig.fromSettings(settings)
            val synthRes = voiceAudioHelper.synthesizePersianSpeechToFile(
                text = text,
                cloudSynthesizer = { cleanText ->
                    aiRepository.synthesizePersianSpeech(cleanText, aiConfig)
                },
                allowDeviceTtsFallback = false
            )
            val synthFile = synthRes.getOrNull()
            if (synthFile != null) {
                voiceAudioHelper.playUrlOrFile(
                    source = synthFile.file.absolutePath,
                    onComplete = {
                        if (_playingAudioKey.value == key) _playingAudioKey.value = null
                    },
                    onError = { err ->
                        if (_playingAudioKey.value == key) _playingAudioKey.value = null
                        showNotice(err)
                    }
                )
                return@launch
            }

            if (settings.ttsAllowFallback) {
                val ok = voiceAudioHelper.speakShortAdvice(text) {
                    if (_playingAudioKey.value == key) {
                        _playingAudioKey.value = null
                    }
                }
                if (ok) return@launch
            }

            _playingAudioKey.value = null
            val reason = SecretMasker.safeMessage(
                synthRes.exceptionOrNull(),
                "تبدیل متن فارسی به صوت ناموفق بود. تنظیمات بخش «صدا و گوینده» را بررسی کنید."
            )
            showNotice(reason)
        }
    }

    fun sendAiTextAsVoiceToBale(
        chatId: String,
        customerName: String,
        customerUsername: String,
        text: String
    ) {
        viewModelScope.launch {
            val settings = botSettings.value
            val token = settings.botToken
            if (token.isBlank()) {
                showNotice("ابتدا توکن ربات بله را تنظیم کنید.")
                return@launch
            }
            _isBusyAction.value = true
            val aiConfig = AiRequestConfig.fromSettings(settings)
            val ttsCfg = TtsConfig.fromSettings(settings)
            val synthRes = voiceAudioHelper.synthesizePersianSpeechToFile(
                text = text,
                cloudSynthesizer = { cleanText ->
                    aiRepository.synthesizePersianSpeech(cleanText, aiConfig)
                },
                allowDeviceTtsFallback = false
            )
            val synthFile = synthRes.getOrNull()
            if (synthFile == null) {
                _isBusyAction.value = false
                val errMsg = SecretMasker.safeMessage(
                    synthRes.exceptionOrNull(),
                    "تبدیل متن فارسی به فایل صوتی ناموفق بود؛ تنظیمات بخش «صدا و گوینده» را بررسی کنید."
                )
                Log.w(
                    "VoiceDispatch",
                    "manual_send | provider=${ttsCfg.provider.name} | model=${ttsCfg.effectiveModel()} | voiceName=${ttsCfg.effectiveVoiceName()} | status=ERROR | $errMsg"
                )
                appContainer.recordVoiceDispatch(
                    VoiceDispatchLogEntry(
                        provider = ttsCfg.provider.name,
                        model = ttsCfg.effectiveModel(),
                        voiceName = ttsCfg.effectiveVoiceName(),
                        format = "none",
                        success = false,
                        detailFa = "خطا در ارسال دستی ویس: $errMsg"
                    )
                )
                showNotice(errMsg)
                return@launch
            }
            val res = baleService.sendVoiceFile(
                token = token,
                chatId = chatId,
                audioFile = synthFile.file,
                caption = text.take(280)
            )
            _isBusyAction.value = false
            res.onSuccess {
                Log.i(
                    "VoiceDispatch",
                    "manual_send | provider=${synthFile.provider.name} | model=${synthFile.model} | voiceName=${synthFile.voiceName} | format=${synthFile.format} | chunks=${synthFile.chunkCount}"
                )
                appContainer.recordVoiceDispatch(
                    VoiceDispatchLogEntry(
                        provider = synthFile.provider.name,
                        model = synthFile.model,
                        voiceName = synthFile.voiceName,
                        format = synthFile.format,
                        success = true,
                        detailFa = "ارسال دستی موفق ویس (${synthFile.chunkCount} بخش)"
                    )
                )
                crmStore.appendOutgoing(
                    chatId = chatId,
                    customerName = customerName,
                    customerUsername = customerUsername,
                    text = "🎙 $text",
                    replySource = "VOICE",
                    voiceFilePath = synthFile.file.absolutePath
                )
                showNotice("مشاوره صوتی فارسی با گوینده ${synthFile.voiceName} در بله ارسال شد.")
            }.onFailure { err ->
                val sendErr = SecretMasker.safeMessage(err)
                appContainer.recordVoiceDispatch(
                    VoiceDispatchLogEntry(
                        provider = synthFile.provider.name,
                        model = synthFile.model,
                        voiceName = synthFile.voiceName,
                        format = synthFile.format,
                        success = false,
                        detailFa = "خطا در ارسال ویس به بله: $sendErr"
                    )
                )
                showNotice("خطا در ارسال صوت به بله: $sendErr")
            }
        }
    }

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
            offlineShopRepository.saveAiKnowledge(item)
                .onSuccess { showNotice("دانش جدید در دیتابیس محلی هوش مصنوعی ذخیره شد.") }
                .onFailure { showNotice("خطا در ذخیره دانش AI: ${SecretMasker.safeMessage(it)}") }
        }
    }

    fun toggleAiTrainingItem(itemId: String, enabled: Boolean) {
        viewModelScope.launch {
            offlineShopRepository.toggleAiKnowledge(itemId, enabled)
        }
    }

    fun deleteAiTrainingItem(itemId: String) {
        viewModelScope.launch {
            offlineShopRepository.deleteAiKnowledge(itemId)
                .onSuccess { showNotice("مورد آموزشی حذف شد.") }
                .onFailure { showNotice("خطا در حذف مورد آموزشی: ${SecretMasker.safeMessage(it)}") }
        }
    }

    // --- Message Templates CRUD (Room table: message_templates) ---
    fun saveMessageTemplate(template: MessageTemplate) {
        viewModelScope.launch {
            offlineShopRepository.saveMessageTemplate(template)
                .onSuccess { showNotice("قالب پیام جدید ذخیره شد.") }
                .onFailure { showNotice("خطا در ذخیره قالب پیام: ${SecretMasker.safeMessage(it)}") }
        }
    }

    fun deleteMessageTemplate(templateId: String) {
        viewModelScope.launch {
            offlineShopRepository.deleteMessageTemplate(templateId)
                .onSuccess { showNotice("قالب پیام حذف شد.") }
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

    fun restoreBackupFromUri(uri: Uri) {
        viewModelScope.launch {
            _isBusyAction.value = true
            appContainer.backupManager.restoreFromUri(appContext, uri)
                .onSuccess { summary ->
                    showNotice("بازیابی کامل شد: ${summary.restoredRecords} رکورد از نسخه ${summary.schemaVersion} وارد شد.")
                }
                .onFailure {
                    showNotice("خطا در بازیابی پشتیبان: ${SecretMasker.safeMessage(it)}")
                }
            _isBusyAction.value = false
        }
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
                showNotice("تنظیمات ربات، مدل هوش مصنوعی و درگاه‌ها ذخیره شد.")
            }
        }
    }

    fun testGatewayLink(rawUrl: String, onResult: (Boolean, String) -> Unit) {
        viewModelScope.launch {
            val normalized = com.example.finance.PaymentUrlNormalizer.normalize(rawUrl)
            if (normalized == null) {
                onResult(false, "فرمت لینک نامعتبر است (مثال: zarinp.al/yourshop).")
                return@launch
            }
            val result = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                runCatching {
                    val client = okhttp3.OkHttpClient.Builder()
                        .connectTimeout(8, java.util.concurrent.TimeUnit.SECONDS)
                        .readTimeout(8, java.util.concurrent.TimeUnit.SECONDS)
                        .followRedirects(true)
                        .build()
                    val headReq = okhttp3.Request.Builder()
                        .url(normalized)
                        .head()
                        .header("User-Agent", "CharmYarBot/1.0")
                        .build()
                    client.newCall(headReq).execute().use { resp ->
                        if (resp.code == 405 || resp.code == 403 || resp.code == 501) {
                            val getReq = okhttp3.Request.Builder()
                                .url(normalized)
                                .get()
                                .header("User-Agent", "CharmYarBot/1.0")
                                .build()
                            client.newCall(getReq).execute().use { getResp ->
                                val ok = getResp.code in 200..399
                                ok to if (ok) {
                                    "لینک معتبر و در دسترس است (کد ${getResp.code}) — $normalized"
                                } else {
                                    "پاسخ غیرمنتظره از سرور درگاه (کد ${getResp.code})"
                                }
                            }
                        } else {
                            val ok = resp.code in 200..399
                            ok to if (ok) {
                                "لینک معتبر و در دسترس است (کد ${resp.code}) — $normalized"
                            } else {
                                "پاسخ غیرمنتظره از سرور درگاه (کد ${resp.code})"
                            }
                        }
                    }
                }.getOrElse { err ->
                    false to "خطا در بررسی لینک: ${SecretMasker.safeMessage(err, "عدم دسترسی به سرور درگاه")}"
                }
            }
            onResult(result.first, result.second)
        }
    }

    fun registerDefaultBaleCommands() {
        viewModelScope.launch {
            val token = botSettings.value.botToken
            if (token.isBlank()) {
                showNotice("ابتدا توکن ربات بله را وارد کنید.")
                return@launch
            }
            val commands = listOf(
                BaleBotCommandSpec("start", "شروع و نمایش منوی فروشگاه چرم طبیعی"),
                BaleBotCommandSpec("catalog", "مشاهده کاتالوگ کیف و کفش چرم"),
                BaleBotCommandSpec("sizes", "راهنمای انتخاب سایز کفش و کمربند"),
                BaleBotCommandSpec("care", "اصول نگهداری و واکس چرم طبیعی"),
                BaleBotCommandSpec("pay", "دریافت لینک پرداخت و اقساط"),
                BaleBotCommandSpec("ai", "مشاوره هوشمند خرید چرم طبیعی")
            )
            baleService.setMyCommands(token, commands)
                .onSuccess { showNotice("۶ دستور منوی ربات بله با موفقیت ثبت شد.") }
                .onFailure { showNotice("خطا در ثبت دستورات بله: ${SecretMasker.safeMessage(it)}") }
        }
    }

    fun refreshWebhookInfo() {
        viewModelScope.launch {
            val token = botSettings.value.botToken
            if (token.isBlank()) return@launch
            baleService.getWebhookInfo(token)
                .onSuccess { _webhookStatus.value = it }
                .onFailure { showNotice("خطا در دریافت وضعیت وبهوک: ${SecretMasker.safeMessage(it)}") }
        }
    }

    fun updateWebhook(url: String) {
        viewModelScope.launch {
            val token = botSettings.value.botToken
            if (token.isBlank()) {
                showNotice("ابتدا توکن ربات بله را وارد کنید.")
                return@launch
            }
            val result = if (url.isBlank()) {
                baleService.deleteWebhook(token)
            } else {
                baleService.setWebhook(token, url)
            }
            result
                .onSuccess {
                    showNotice(if (url.isBlank()) "وبهوک حذف شد (حالت دریافت خودکار پیام فعال است)." else "وبهوک بله تنظیم شد.")
                    refreshWebhookInfo()
                }
                .onFailure { showNotice("خطا در تنظیم وبهوک: ${SecretMasker.safeMessage(it)}") }
        }
    }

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
                            val saveRes = shopRepository.saveProduct(product)
                            if (saveRes.isSuccess) imported++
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
                    val res = shopRepository.saveProduct(
                        product.copy(imageUrl = Uri.fromFile(savedFile).toString())
                    )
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
            preferencesRepository.saveSettings(
                current.copy(
                    customRulesEnabled = customRulesEnabled ?: current.customRulesEnabled,
                    smartCatalogPhotoReplyEnabled = smartCatalogPhotoReplyEnabled ?: current.smartCatalogPhotoReplyEnabled,
                    inlineButtonsEnabled = inlineButtonsEnabled ?: current.inlineButtonsEnabled,
                    autoSendPaymentInfoEnabled = autoSendPaymentInfoEnabled ?: current.autoSendPaymentInfoEnabled
                )
            )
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
            preferencesRepository.saveSettings(
                current.copy(
                    aiAutoAssistEnabled = aiAutoAssistEnabled ?: current.aiAutoAssistEnabled,
                    autoVoiceReplyEnabled = autoVoiceReplyEnabled ?: current.autoVoiceReplyEnabled,
                    customRulesEnabled = customRulesEnabled ?: current.customRulesEnabled,
                    smartCatalogPhotoReplyEnabled = smartCatalogPhotoReplyEnabled ?: current.smartCatalogPhotoReplyEnabled,
                    inlineButtonsEnabled = inlineButtonsEnabled ?: current.inlineButtonsEnabled,
                    autoSendPaymentInfoEnabled = autoSendPaymentInfoEnabled ?: current.autoSendPaymentInfoEnabled,
                    autoImportChannelProductsEnabled = autoImportChannelProductsEnabled ?: current.autoImportChannelProductsEnabled
                )
            )
        }
    }

    // --- Bale Channel Product Source & AI Approval Queue ---
    fun saveProductSourceChannels(rawChannels: String, autoImportEnabled: Boolean) {
        viewModelScope.launch {
            val current = botSettings.value
            val normalized = rawChannels.trim()
            preferencesRepository.saveSettings(
                current.copy(
                    productSourceChannels = normalized,
                    autoImportChannelProductsEnabled = autoImportEnabled
                )
            )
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
            val clean = channelIdOrUsername.trim()
                .removePrefix("https://ble.ir/")
                .removePrefix("http://ble.ir/")
                .removePrefix("ble.ir/")
                .trimEnd('/')
            if (clean.isBlank()) {
                val msg = "شناسه کانال (مثلاً @my_leather_channel یا عدد chat_id) را وارد کنید."
                onResult(false, msg)
                return@launch
            }
            val queryId = if (clean.startsWith("@") || clean.startsWith("-") || clean.all(Char::isDigit)) {
                clean
            } else {
                "@$clean"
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

    fun scanBaleChannelsForProducts() {
        viewModelScope.launch {
            val settings = botSettings.value
            if (settings.botToken.isBlank()) {
                showNotice("برای اسکن کانال‌های بله، ابتدا توکن ربات را در تنظیمات (⚙️) وارد کنید.")
                return@launch
            }
            _isBusyAction.value = true
            try {
                appContainer.syncBaleUpdates(
                    autoRespondMatches = isLiveAutoResponderActive.value,
                    settingsOverride = settings.copy(autoImportChannelProductsEnabled = true),
                    rulesOverride = currentAutoReplies(),
                    productsOverride = currentProducts()
                ).onSuccess { sync ->
                    if (sync.importedChannelDrafts > 0) {
                        showNotice("${sync.importedChannelDrafts} محصول جدید از کانال بله شناسایی و توسط هوش مصنوعی تکمیل شد. برای ورود به کاتالوگ تایید بزنید.")
                    } else {
                        showNotice("پست محصول جدیدی از کانال بله در صف نبود. مطمئن شوید ربات ادمین کانال است یا متن پست را در «تحلیل فوری با AI» وارد کنید.")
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
                val productToSave = editedProduct ?: draft.toLeatherProduct()
                shopRepository.saveProduct(productToSave)
                    .onSuccess {
                        appContainer.pendingChannelProductStore.removePending(draft.id)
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
                    val res = shopRepository.saveProduct(draft.toLeatherProduct())
                    if (res.isSuccess) {
                        appContainer.pendingChannelProductStore.removePending(draft.id)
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
                    }
                }
            }.onSuccess {
                showNotice("وضعیت رویداد مالی به «${FinancialEventEntity.financeStatusLabelFa(newStatus)}» تغییر کرد.")
            }.onFailure { err ->
                showNotice("خطا در تغییر وضعیت مالی: ${SecretMasker.safeMessage(err)}")
            }
        }
    }

    fun approveReceiptAndMarkPaid(event: FinancialEventEntity, notifyCustomerInBale: Boolean = true) {
        viewModelScope.launch {
            _isBusyAction.value = true
            runCatching {
                appContainer.financeCrmFollowUpStore.approveReceiptAndMarkPaid(event.id)
                appContainer.followUpEngine.stopOnPurchaseCompleted(event.chatId)

                val linkedOrder = ordersList.value.firstOrNull {
                    (event.orderCode.isNotBlank() && it.orderCode == event.orderCode) ||
                        (it.chatId == event.chatId && it.status == OrderEntity.STATUS_CONFIRMED_AWAITING_PAYMENT)
                }
                if (linkedOrder != null) {
                    appContainer.customerOrderStore.updateOrderStatus(linkedOrder.id, OrderEntity.STATUS_PAID)
                }

                val settings = botSettings.value
                if (notifyCustomerInBale && settings.botToken.isNotBlank() && event.chatId.isNotBlank()) {
                    val msg = buildString {
                        append("✅ پرداخت شما توسط فروشگاه ${settings.shopName} تأیید شد!\n")
                        if (event.customerCode.isNotBlank()) append("🔖 کد مشتری: ${event.customerCode}\n")
                        if (event.productTitle.isNotBlank()) append("👜 محصول: ${event.productTitle}\n")
                        if (event.trackingCode.isNotBlank()) append("🧾 کد پیگیری: ${event.trackingCode}\n")
                        append("سفارش شما وارد مرحله آماده‌سازی و ارسال شد. سپاس از خرید شما 🌿")
                    }
                    baleService.sendMessage(
                        token = settings.botToken,
                        chatId = event.chatId,
                        text = msg,
                        bypassDedupe = false
                    ).onSuccess {
                        crmStore.appendOutgoing(
                            chatId = event.chatId,
                            customerName = event.customerName.ifBlank { "مشتری بله" },
                            customerUsername = "",
                            text = msg,
                            replySource = "SELLER_MANUAL"
                        )
                    }
                }
            }.onSuccess {
                _isBusyAction.value = false
                showNotice("رسید تأیید شد و وضعیت به «پرداخت‌شده» تغییر کرد.")
            }.onFailure { err ->
                _isBusyAction.value = false
                showNotice("خطا در تأیید رسید: ${SecretMasker.safeMessage(err)}")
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
                showNotice("پیگیری خودکار برای این مشتری متوقف شد.")
            }.onFailure { err ->
                showNotice("خطا در توقف پیگیری: ${SecretMasker.safeMessage(err)}")
            }
        }
    }

    fun saveFollowUpSettings(config: FollowUpSettings) {
        viewModelScope.launch {
            preferencesRepository.saveFollowUpSettings(config)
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
        val audioFile = voiceAudioHelper.stopRecording(discard = false)
        _isRecordingVoice.value = false
        _recordedVoicePreviewPath.value = null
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
                    val msg = "آیتم «${updated.title}» با نسخه v${updated.version} ذخیره شد."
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
                showNotice("آیتم دانش به پوشه جدید منتقل شد.")
            }.onFailure { err ->
                showNotice("خطا در جابه‌جایی: ${SecretMasker.safeMessage(err)}")
            }
        }
    }

    fun toggleKnowledgeItem(id: String, enabled: Boolean) {
        viewModelScope.launch {
            runCatching {
                appContainer.knowledgeBaseStore.toggleItem(id, enabled)
            }
        }
    }

    fun deleteKnowledgeItem(id: String) {
        viewModelScope.launch {
            runCatching {
                appContainer.knowledgeBaseStore.deleteItem(id)
            }.onSuccess {
                showNotice("آیتم از پایگاه دانش حذف شد.")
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
