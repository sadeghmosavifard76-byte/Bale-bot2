package com.example.di

import android.content.Context
import android.graphics.BitmapFactory
import android.net.Uri
import com.example.ai.AiRequestConfig
import com.example.ai.ChannelProductAiExtractor
import com.example.ai.KnowledgeOrganizerEngine
import com.example.ai.LeatherAiRepository
import com.example.ai.VoiceDispatchLogEntry
import com.example.crm.BirthdayReminderEngine
import com.example.crm.FollowUpEngine
import com.example.data.local.BotPreferencesRepository
import com.example.data.local.ChannelPublishStore
import com.example.data.local.ChatOrderStateStore
import com.example.data.local.ChatVoicePreferenceStore
import com.example.data.local.CrmStore
import com.example.data.local.CustomerNeedProfileStore
import com.example.data.local.CustomerOrderStore
import com.example.data.local.FinanceCrmFollowUpStore
import com.example.data.local.GroupManagementStore
import com.example.data.local.KnowledgeBaseStore
import com.example.data.local.KnowledgeServerSyncStore
import com.example.data.local.OfflineOutboundQueueStore
import com.example.data.local.OfflineQueueFlushResult
import com.example.data.local.PendingChannelProductStore
import com.example.data.local.SecretStore
import com.example.data.local.VoiceAudioHelper
import com.example.data.local.database.CharmYarDatabase
import com.example.service.BaleGroupAssistantEngine
import com.example.service.BirthdayReminderWorker
import com.example.service.KnowledgeServerSyncCoordinator
import com.example.service.NetworkConnectivityMonitor
import com.example.service.ServerSyncCoordinator
import com.example.service.ServerSyncWorker
import com.example.util.PiiEncryptor
import com.example.data.local.database.entities.ProcessedUpdateEntity
import com.example.data.model.AutoReplyRule
import com.example.data.model.BaleChannelPost
import com.example.data.model.BotSettings
import com.example.data.model.IncomingBaleMessage
import com.example.data.model.LeatherProduct
import com.example.data.remote.BaleBotService
import com.example.data.remote.BotServerApiClient
import com.example.data.remote.OutboundGuard
import com.example.data.repository.OfflineFirstShopRepository
import com.example.data.repository.ShopDataSource
import com.example.data.repository.ShopRepository
import com.example.service.BaleAutoResponderEngine
import com.example.service.ChannelProductPublisher
import com.example.util.BackupManager
import com.example.util.SecretMasker
import com.google.firebase.FirebaseApp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

data class BaleSyncResult(
    val processedMessages: List<IncomingBaleMessage>,
    val ruleReplies: Int,
    val aiReplies: Int,
    val lastAiError: String?,
    val importedChannelDrafts: Int = 0
)

/**
 * Centralized Dependency Injection container shared across ViewModels and Background Services.
 * Room (9 tables) is the offline-first single source of truth; Firestore is optional cloud sync.
 */
class AppContainer(context: Context) {

    private val appContext = context.applicationContext

    val database: CharmYarDatabase by lazy {
        CharmYarDatabase.getInstance(appContext)
    }

    val secretStore: SecretStore by lazy {
        SecretStore(appContext)
    }

    val preferencesRepository: BotPreferencesRepository by lazy {
        BotPreferencesRepository(appContext, secretStore)
    }

    val outboundGuard: OutboundGuard by lazy {
        OutboundGuard()
    }

    val offlineOutboundQueueStore: OfflineOutboundQueueStore by lazy {
        OfflineOutboundQueueStore(appContext)
    }

    val baleService: BaleBotService by lazy {
        BaleBotService(
            outboundGuard = outboundGuard,
            offlineQueueEnqueue = { chatId, text, replyMarkupJson, menuTag, errorFa ->
                offlineOutboundQueueStore.enqueue(
                    chatId = chatId,
                    text = text,
                    replyMarkupJson = replyMarkupJson,
                    menuTag = menuTag,
                    sourceTag = "BALE_OUTBOUND",
                    lastErrorFa = errorFa
                )
            }
        )
    }

    suspend fun flushOfflineOutboundQueue(
        settingsOverride: BotSettings? = null
    ): OfflineQueueFlushResult {
        val settings = settingsOverride
            ?: preferencesRepository.settingsFlow.firstOrNull()
            ?: BotSettings()
        if (settings.botToken.isBlank()) {
            return OfflineQueueFlushResult(0, 0, offlineOutboundQueueStore.currentCount, false)
        }
        return offlineOutboundQueueStore.flushTo(
            token = settings.botToken,
            baleService = baleService
        )
    }

    val aiRepository: LeatherAiRepository by lazy {
        LeatherAiRepository()
    }

    val pendingChannelProductStore: PendingChannelProductStore by lazy {
        PendingChannelProductStore(appContext)
    }

    val channelPublishStore: ChannelPublishStore by lazy {
        ChannelPublishStore(appContext)
    }

    val channelProductPublisher: ChannelProductPublisher by lazy {
        ChannelProductPublisher(
            appContext = appContext,
            baleService = baleService,
            outboundGuard = outboundGuard,
            publishStore = channelPublishStore
        )
    }

    val channelProductAiExtractor: ChannelProductAiExtractor by lazy {
        ChannelProductAiExtractor(aiRepository)
    }

    val crmStore: CrmStore by lazy {
        CrmStore(appContext, database.botMessageDao())
    }

    val voiceAudioHelper: VoiceAudioHelper by lazy {
        VoiceAudioHelper(appContext).also { helper ->
            runCatching { helper.cleanupOldMediaFiles() }
        }
    }

    val broadcastEngine: com.example.service.BroadcastEngine by lazy {
        com.example.service.BroadcastEngine(
            sender = com.example.service.BroadcastEngine.createBaleSender(
                context = appContext,
                baleService = baleService,
                tokenProvider = { secretStore.readNow().botToken }
            )
        )
    }

    private val cloudShopRepository: ShopRepository? by lazy {
        runCatching {
            if (FirebaseApp.getApps(appContext).isNotEmpty()) ShopRepository(appContext) else null
        }.getOrNull()
    }

    val offlineFirstShopRepository: OfflineFirstShopRepository by lazy {
        OfflineFirstShopRepository(
            context = appContext,
            db = database,
            cloudRepositoryProvider = { if (!activeUseLocalStore) cloudShopRepository else null }
        )
    }

    val backupManager: BackupManager by lazy {
        BackupManager(database, preferencesRepository)
    }

    @Volatile
    private var activeUseLocalStore: Boolean = true

    fun setActiveStoreMode(useLocal: Boolean) {
        activeUseLocalStore = useLocal
    }

    fun isLocalOnlyMode(): Boolean = activeUseLocalStore

    fun activeShopRepository(): ShopDataSource = offlineFirstShopRepository

    private val _voiceDispatchLogs = MutableStateFlow<List<VoiceDispatchLogEntry>>(emptyList())
    val voiceDispatchLogs: StateFlow<List<VoiceDispatchLogEntry>> = _voiceDispatchLogs.asStateFlow()

    fun recordVoiceDispatch(entry: VoiceDispatchLogEntry) {
        _voiceDispatchLogs.value = (listOf(entry) + _voiceDispatchLogs.value).take(30)
    }

    val chatVoicePreferenceStore: ChatVoicePreferenceStore by lazy {
        ChatVoicePreferenceStore(database.chatPreferenceDao())
    }

    val chatOrderStateStore: ChatOrderStateStore by lazy {
        ChatOrderStateStore(database.chatOrderStateDao())
    }

    val customerNeedProfileStore: CustomerNeedProfileStore by lazy {
        CustomerNeedProfileStore(database.customerNeedProfileDao())
    }

    val piiEncryptor: PiiEncryptor by lazy {
        PiiEncryptor()
    }

    val customerOrderStore: CustomerOrderStore by lazy {
        CustomerOrderStore(
            customerDao = database.customerDao(),
            orderDao = database.orderDao(),
            encryptor = piiEncryptor
        )
    }

    val financeCrmFollowUpStore: FinanceCrmFollowUpStore by lazy {
        FinanceCrmFollowUpStore(
            financialEventDao = database.financialEventDao(),
            crmMetaDao = database.crmCustomerMetaDao(),
            followUpDao = database.followUpScheduleDao()
        )
    }

    val followUpEngine: FollowUpEngine by lazy {
        FollowUpEngine(
            store = financeCrmFollowUpStore,
            baleService = baleService,
            aiRepository = aiRepository,
            crmStore = crmStore,
            needProfileStore = customerNeedProfileStore,
            appContext = appContext
        )
    }

    val birthdayReminderEngine: BirthdayReminderEngine by lazy {
        BirthdayReminderEngine(
            customerOrderStore = customerOrderStore,
            financeCrmStore = financeCrmFollowUpStore,
            baleService = baleService,
            aiRepository = aiRepository,
            crmStore = crmStore
        )
    }

    init {
        runCatching { BirthdayReminderWorker.schedulePeriodic(appContext) }
        runCatching { ServerSyncWorker.schedulePeriodic(appContext) }
    }

    val knowledgeBaseStore: KnowledgeBaseStore by lazy {
        KnowledgeBaseStore(
            folderDao = database.knowledgeFolderDao(),
            itemDao = database.knowledgeItemDao()
        )
    }

    val botServerApiClient: BotServerApiClient by lazy {
        BotServerApiClient()
    }

    val knowledgeServerSyncStore: KnowledgeServerSyncStore by lazy {
        KnowledgeServerSyncStore(appContext)
    }

    val connectivityMonitor: NetworkConnectivityMonitor by lazy {
        NetworkConnectivityMonitor(appContext).also { it.start() }
    }

    val knowledgeServerSyncCoordinator: KnowledgeServerSyncCoordinator by lazy {
        KnowledgeServerSyncCoordinator(
            syncStore = knowledgeServerSyncStore,
            apiClient = botServerApiClient,
            knowledgeBaseStore = knowledgeBaseStore,
            legacyItemsProvider = {
                offlineFirstShopRepository.observeAiKnowledge().firstOrNull().orEmpty()
            },
            settingsProvider = {
                preferencesRepository.settingsFlow.firstOrNull() ?: BotSettings()
            },
            isOnlineProvider = { connectivityMonitor.refreshNow() }
        )
    }

    val serverSyncCoordinator: ServerSyncCoordinator by lazy {
        ServerSyncCoordinator(
            appContext = appContext,
            database = database,
            apiClient = botServerApiClient,
            preferencesRepository = preferencesRepository,
            knowledgeBaseStore = knowledgeBaseStore,
            groupManagementStore = groupManagementStore,
            legacyKnowledgeCoordinator = knowledgeServerSyncCoordinator,
            isOnlineProvider = { connectivityMonitor.refreshNow() }
        )
    }

    val knowledgeOrganizerEngine: KnowledgeOrganizerEngine by lazy {
        KnowledgeOrganizerEngine(
            store = knowledgeBaseStore,
            aiRepository = aiRepository
        )
    }

    val groupManagementStore: GroupManagementStore by lazy {
        GroupManagementStore(appContext)
    }

    val groupAssistantEngine: BaleGroupAssistantEngine by lazy {
        BaleGroupAssistantEngine(
            baleService = baleService,
            groupStore = groupManagementStore,
            customerOrderStore = customerOrderStore,
            knowledgeBaseStore = knowledgeBaseStore,
            onKnowledgeItemUpserted = { item ->
                serverSyncCoordinator.enqueueKnowledgeItemUpsert(item)
                knowledgeServerSyncCoordinator.syncFolderedItemUpsert(item)
            }
        )
    }

    val autoResponderEngine: BaleAutoResponderEngine by lazy {
        BaleAutoResponderEngine(
            baleService = baleService,
            aiRepository = aiRepository,
            shopRepositoryProvider = { offlineFirstShopRepository },
            crmStore = crmStore,
            voiceAudioHelper = voiceAudioHelper,
            appContext = appContext,
            onVoiceLog = ::recordVoiceDispatch,
            chatVoicePreferenceStore = chatVoicePreferenceStore,
            chatOrderStateStore = chatOrderStateStore,
            customerNeedProfileStore = customerNeedProfileStore,
            customerOrderStore = customerOrderStore,
            financeCrmFollowUpStore = financeCrmFollowUpStore,
            followUpEngine = followUpEngine,
            knowledgeBaseStore = knowledgeBaseStore,
            groupAssistantEngine = groupAssistantEngine
        )
    }

    private data class PendingAutoReplyRetry(
        val message: IncomingBaleMessage,
        val attempts: Int = 1,
        val queuedAtMs: Long = System.currentTimeMillis()
    )

    private data class PendingVoiceRetry(
        val updateId: Long,
        val chatId: String,
        val senderName: String,
        val senderUsername: String,
        val voiceScript: String,
        val attempts: Int = 1,
        val queuedAtMs: Long = System.currentTimeMillis()
    )

    private val syncMutex = Mutex()
    private val pendingAutoReplyRetries = LinkedHashMap<Long, PendingAutoReplyRetry>()
    private val pendingVoiceRetries = LinkedHashMap<Long, PendingVoiceRetry>()
    @Volatile
    private var lastUpdateOffset: Long? = null

    private suspend fun tryClaimUpdate(
        updateId: Long,
        callbackId: String? = null,
        nowMs: Long = System.currentTimeMillis()
    ): Boolean {
        val dao = database.processedUpdateDao()
        if (dao.existsByUpdateId(updateId)) return false
        val cleanCallbackId = callbackId?.trim()?.takeIf { it.isNotEmpty() }
        if (cleanCallbackId != null && dao.existsByCallbackId(cleanCallbackId)) return false
        val insertedRowId = dao.insertIgnore(
            ProcessedUpdateEntity(
                updateId = updateId,
                callbackId = cleanCallbackId,
                processedAtEpochMs = nowMs
            )
        )
        return insertedRowId != -1L
    }

    companion object {
        private const val PROCESSED_UPDATE_RETENTION_MS = 7L * 24L * 60L * 60L * 1000L
        private const val RETRY_EXPIRY_MS = 15L * 60_000L
    }

    /**
     * Single deduplicated Bale polling entry-point shared between BalePollingService and CharmYarViewModel.
     */
    suspend fun syncBaleUpdates(
        autoRespondMatches: Boolean,
        settingsOverride: BotSettings? = null,
        rulesOverride: List<AutoReplyRule>? = null,
        productsOverride: List<LeatherProduct>? = null,
        pollTimeoutSeconds: Int = 0
    ): Result<BaleSyncResult> = syncMutex.withLock {
        val settings = settingsOverride
            ?: preferencesRepository.settingsFlow.firstOrNull()
            ?: BotSettings()
        val token = settings.botToken
        if (token.isBlank()) {
            return Result.failure(IllegalStateException("توکن ربات بله تنظیم نشده است."))
        }

        if (lastUpdateOffset == null) {
            val savedOffset = preferencesRepository.getSavedBaleOffset() ?: 0L
            val maxStored = crmStore.getMaxIncomingUpdateId() ?: 0L
            val candidate = maxOf(savedOffset, if (maxStored > 0L) maxStored + 1L else 0L)
            if (candidate > 0L) {
                lastUpdateOffset = candidate
            }
        }

        var batchRes = baleService.getUpdatesBatch(
            token = token,
            offset = lastUpdateOffset,
            timeoutSeconds = pollTimeoutSeconds
        ).toKotlinResult()
        val initialErrMsg = batchRes.exceptionOrNull()?.message.orEmpty().lowercase()
        if (batchRes.isFailure && ("webhook" in initialErrMsg || "وبهوک" in initialErrMsg || "409" in initialErrMsg)) {
            // Automatically clear stale webhook blocking getUpdates and retry once
            val cleared = baleService.deleteWebhook(token)
            if (cleared.isSuccess) {
                batchRes = baleService.getUpdatesBatch(
                    token = token,
                    offset = lastUpdateOffset,
                    timeoutSeconds = pollTimeoutSeconds
                ).toKotlinResult()
            }
        }
        val batch = batchRes.getOrElse { return Result.failure(it) }
        val updates = batch.messages
        val callbacks = batch.callbackQueries
        val channelPosts = batch.channelPosts
        val myChatMembers = batch.myChatMemberUpdates

        if (batch.nextOffset != null) {
            lastUpdateOffset = batch.nextOffset
            preferencesRepository.saveBaleOffset(batch.nextOffset)
        }

        // Prune processed updates older than 7 days and expired retry entries (> 15 minutes old)
        val nowMs = System.currentTimeMillis()
        runCatching {
            database.processedUpdateDao().pruneOlderThan(nowMs - PROCESSED_UPDATE_RETENTION_MS)
        }
        pendingAutoReplyRetries.entries.removeAll { (_, entry) ->
            nowMs - entry.queuedAtMs > RETRY_EXPIRY_MS
        }
        pendingVoiceRetries.entries.removeAll { (_, entry) ->
            nowMs - entry.queuedAtMs > RETRY_EXPIRY_MS
        }

        if (myChatMembers.isNotEmpty()) {
            for (memberUpdate in myChatMembers.sortedBy { it.updateId }) {
                if (!tryClaimUpdate(updateId = memberUpdate.updateId, callbackId = null, nowMs = nowMs)) continue
                groupManagementStore.recordMyChatMemberUpdate(memberUpdate)
            }
        }

        if (updates.isEmpty() && callbacks.isEmpty() && channelPosts.isEmpty() &&
            (!autoRespondMatches || (pendingAutoReplyRetries.isEmpty() && pendingVoiceRetries.isEmpty()))
        ) {
            return Result.success(
                BaleSyncResult(
                    processedMessages = emptyList(),
                    ruleReplies = 0,
                    aiReplies = 0,
                    lastAiError = null,
                    importedChannelDrafts = 0
                )
            )
        }

        val rules = rulesOverride ?: runCatching {
            offlineFirstShopRepository.observeAutoReplies().firstOrNull().orEmpty()
        }.getOrDefault(emptyList())
        val products = productsOverride ?: runCatching {
            offlineFirstShopRepository.observeProducts().firstOrNull().orEmpty()
        }.getOrDefault(emptyList())
        val training = runCatching {
            offlineFirstShopRepository.observeAiKnowledge().firstOrNull().orEmpty()
        }.getOrDefault(emptyList())
        val paymentLinks = runCatching {
            offlineFirstShopRepository.observePaymentLinks().firstOrNull().orEmpty()
        }.getOrDefault(emptyList())

        var ruleReplies = 0
        var aiReplies = 0
        var importedDrafts = 0
        var lastAiErr: String? = null
        val processed = mutableListOf<IncomingBaleMessage>()

        for (cb in callbacks) {
            if (!tryClaimUpdate(updateId = cb.updateId, callbackId = cb.id, nowMs = nowMs)) continue
            if (autoRespondMatches) {
                val handled = autoResponderEngine.handleCallbackQuery(cb, settings, products, paymentLinks)
                if (handled) ruleReplies++
            }
        }

        if (channelPosts.isNotEmpty()) {
            val configuredChannels = settings.sourceChannelList()
            val checkedChannelsThisBatch = HashSet<String>()
            for (post in channelPosts.sortedBy { it.updateId }) {
                if (!tryClaimUpdate(updateId = post.updateId, callbackId = null, nowMs = nowMs)) continue

                // Lazily refresh getChatMember admin status for discovered/active channels
                val chLookup = post.chatId.ifBlank { post.channelUsername }
                if (chLookup.isNotBlank() && checkedChannelsThisBatch.add(chLookup)) {
                    val existingSt = pendingChannelProductStore.channelStatuses.value.firstOrNull {
                        (post.chatId.isNotBlank() && it.resolvedChatId == post.chatId) ||
                            (post.channelUsername.isNotBlank() && it.channelUsername.equals(post.channelUsername, ignoreCase = true))
                    }
                    val needsAdminCheck = existingSt == null ||
                        existingSt.isBotAdmin == null ||
                        (nowMs - existingSt.lastAdminCheckEpochMs) > 10 * 60_000L
                    if (needsAdminCheck) {
                        runCatching {
                            baleService.checkBotAdminInChannel(token, chLookup).onSuccess { checkRes ->
                                pendingChannelProductStore.recordAdminCheck(checkRes)
                            }
                        }
                    }
                }

                // Regular channel_post respects autoImport toggle; manual forward-to-import ALWAYS runs
                if (!post.isForwarded && !settings.autoImportChannelProductsEnabled) {
                    pendingChannelProductStore.recordPostRejected(
                        post = post,
                        reasonFa = "استخراج خودکار پست‌های کانال خاموش است (برای ورود دستی، پست را فوروارد کنید یا سوئیچ را روشن کنید)."
                    )
                    continue
                }

                val matches = channelProductAiExtractor.matchesConfiguredChannel(post, configuredChannels)
                if (!matches) {
                    val label = post.channelTitle.ifBlank {
                        post.channelUsername.takeIf { it.isNotBlank() }?.let { "@$it" } ?: post.chatId
                    }
                    pendingChannelProductStore.recordPostRejected(
                        post = post,
                        reasonFa = "کانال «$label» با کانال‌های هدف تنظیم‌شده (${configuredChannels.joinToString("، ")}) مطابقت ندارد."
                    )
                    continue
                }
                if (ingestSingleChannelPost(post, token, settings)) {
                    importedDrafts++
                }
            }
        }

        // Retry voice-only failures (text was already sent — NEVER re-send text!)
        if (autoRespondMatches && pendingVoiceRetries.isNotEmpty()) {
            val voiceSnapshot = pendingVoiceRetries.values.toList()
            for (voiceEntry in voiceSnapshot) {
                val voiceRes = autoResponderEngine.retryPendingVoiceReply(
                    chatId = voiceEntry.chatId,
                    senderName = voiceEntry.senderName,
                    senderUsername = voiceEntry.senderUsername,
                    voiceScript = voiceEntry.voiceScript,
                    settings = settings
                )
                if (voiceRes.isSuccess) {
                    pendingVoiceRetries.remove(voiceEntry.updateId)
                } else {
                    lastAiErr = SecretMasker.safeMessage(voiceRes.exceptionOrNull(), "خطا در ارسال ویس")
                    if (voiceEntry.attempts >= 2) {
                        pendingVoiceRetries.remove(voiceEntry.updateId)
                    } else {
                        pendingVoiceRetries[voiceEntry.updateId] = voiceEntry.copy(
                            attempts = voiceEntry.attempts + 1
                        )
                    }
                }
            }
        }

        // Retry recent incoming messages whose text reply was NOT sent yet
        if (autoRespondMatches && pendingAutoReplyRetries.isNotEmpty()) {
            val retrySnapshot = pendingAutoReplyRetries.values.toList()
            for (retryEntry in retrySnapshot) {
                val incoming = retryEntry.message
                val sellerAlreadyReplied = crmStore.threads.value
                    .firstOrNull { it.chatId == incoming.chatId }
                    ?.messages
                    ?.any { it.fromSeller && it.dateEpochSeconds >= incoming.dateEpochSeconds } == true
                if (sellerAlreadyReplied) {
                    pendingAutoReplyRetries.remove(incoming.updateId)
                    continue
                }
                val outcome = autoResponderEngine.handleIncomingMessage(
                    incoming = incoming,
                    settings = settings,
                    rules = rules,
                    products = products,
                    trainingItems = training,
                    autoRespondEnabled = true,
                    paymentLinks = paymentLinks
                )
                val textDelivered = outcome.textSent || outcome.repliedByRule || outcome.repliedByAi
                if (textDelivered) {
                    if (outcome.repliedByRule) ruleReplies++
                    if (outcome.repliedByAi) aiReplies++
                    pendingAutoReplyRetries.remove(incoming.updateId)
                    if (!outcome.voiceErrorNote.isNullOrBlank()) {
                        lastAiErr = outcome.voiceErrorNote
                        if (!outcome.pendingVoiceScript.isNullOrBlank() && pendingVoiceRetries.size < 10) {
                            pendingVoiceRetries[incoming.updateId] = PendingVoiceRetry(
                                updateId = incoming.updateId,
                                chatId = incoming.chatId,
                                senderName = incoming.senderName,
                                senderUsername = incoming.senderUsername,
                                voiceScript = outcome.pendingVoiceScript,
                                attempts = 1,
                                queuedAtMs = nowMs
                            )
                        }
                    }
                    processed.add(outcome.updatedMessage)
                    crmStore.upsertMessages(listOf(outcome.updatedMessage))
                } else {
                    if (outcome.errorNote != null) lastAiErr = outcome.errorNote
                    if (retryEntry.attempts >= 2) {
                        pendingAutoReplyRetries.remove(incoming.updateId)
                    } else {
                        pendingAutoReplyRetries[incoming.updateId] = retryEntry.copy(
                            attempts = retryEntry.attempts + 1
                        )
                    }
                }
            }
        }

        for (incoming in updates.sortedBy { it.updateId }) {
            val isFresh = tryClaimUpdate(updateId = incoming.updateId, callbackId = null, nowMs = nowMs)
            if (!isFresh) continue
            val isTeamGroupChat = incoming.isGroupChat() &&
                groupManagementStore.getGroupConfig(incoming.chatId)?.isEffectiveTeamAssistant() == true
            if (!isTeamGroupChat) {
                crmStore.upsertMessages(listOf(incoming))
            }
            if (autoRespondMatches) {
                val outcome = autoResponderEngine.handleIncomingMessage(
                    incoming = incoming,
                    settings = settings,
                    rules = rules,
                    products = products,
                    trainingItems = training,
                    autoRespondEnabled = true,
                    paymentLinks = paymentLinks
                )
                if (outcome.repliedByRule) ruleReplies++
                if (outcome.repliedByAi) aiReplies++
                val textDelivered = outcome.textSent || outcome.repliedByRule || outcome.repliedByAi
                if (textDelivered) {
                    // Text was delivered: NEVER enqueue for full text retry.
                    // If voice failed, enqueue ONLY the voice note for retry.
                    if (!outcome.voiceErrorNote.isNullOrBlank()) {
                        lastAiErr = outcome.voiceErrorNote
                        if (!outcome.pendingVoiceScript.isNullOrBlank() && pendingVoiceRetries.size < 10) {
                            pendingVoiceRetries[incoming.updateId] = PendingVoiceRetry(
                                updateId = incoming.updateId,
                                chatId = incoming.chatId,
                                senderName = incoming.senderName,
                                senderUsername = incoming.senderUsername,
                                voiceScript = outcome.pendingVoiceScript,
                                attempts = 1,
                                queuedAtMs = nowMs
                            )
                        }
                    }
                } else if (outcome.errorNote != null) {
                    lastAiErr = outcome.errorNote
                    if (pendingAutoReplyRetries.size < 10) {
                        pendingAutoReplyRetries[incoming.updateId] = PendingAutoReplyRetry(
                            message = incoming,
                            attempts = 1,
                            queuedAtMs = nowMs
                        )
                    }
                }
                processed.add(outcome.updatedMessage)
                if (!isTeamGroupChat) {
                    crmStore.upsertMessages(listOf(outcome.updatedMessage))
                }
            } else {
                processed.add(incoming)
            }
        }

        if (autoRespondMatches && settings.followUpEnabled) {
            runCatching {
                followUpEngine.processDueFollowUps(
                    settings = settings,
                    catalogProducts = products
                )
            }
        }

        return Result.success(
            BaleSyncResult(
                processedMessages = processed,
                ruleReplies = ruleReplies,
                aiReplies = aiReplies,
                lastAiError = lastAiErr,
                importedChannelDrafts = importedDrafts
            )
        )
    }

    private suspend fun ingestSingleChannelPost(
        post: BaleChannelPost,
        token: String,
        settings: BotSettings
    ): Boolean {
        val channelLabel = post.channelTitle.ifBlank { post.channelUsername.ifBlank { post.chatId } }

        if (post.text.isBlank() && post.photoFileId.isNullOrBlank() && post.photoDownloadUrl.isNullOrBlank()) {
            pendingChannelProductStore.recordPostRejected(
                post = post,
                reasonFa = "پست فاقد متن/کپشن و عکس قابل استخراج بود."
            )
            return false
        }

        if (!post.isEdited && pendingChannelProductStore.hasSeenPost(post.chatId, post.messageId)) {
            pendingChannelProductStore.recordPostRejected(
                post = post,
                reasonFa = "این پست قبلاً بررسی یا در صف تأیید ثبت شده است (تکراری)."
            )
            return false
        }

        pendingChannelProductStore.recordChannelPostReceived(post)

        var localPhotoUri: String? = null
        var photoBitmap: android.graphics.Bitmap? = null
        val photoFileId = post.photoFileId
        if (!photoFileId.isNullOrBlank()) {
            val dlResult = baleService.downloadFileBytes(token = token, fileId = photoFileId).toKotlinResult()
            val dl = dlResult.getOrNull()
            if (dl != null && dl.isNotEmpty()) {
                val savedFile = withContext(Dispatchers.IO) {
                    voiceAudioHelper.saveDownloadedMedia(
                        prefix = "bale_ch_${post.messageId}",
                        extension = "jpg",
                        bytes = dl
                    )
                }
                localPhotoUri = Uri.fromFile(savedFile).toString()
                photoBitmap = withContext(Dispatchers.IO) {
                    runCatching {
                        val opts = BitmapFactory.Options().apply { inSampleSize = 2 }
                        BitmapFactory.decodeByteArray(dl, 0, dl.size, opts)
                    }.getOrNull()
                }
            } else if (dlResult.isFailure) {
                pendingChannelProductStore.recordChannelError(
                    channelLabel = channelLabel,
                    errorMessageFa = "خطا در دانلود عکس پست #${post.messageId}: ${SecretMasker.safeMessage(dlResult.exceptionOrNull(), "خطای دریافت فایل")}"
                )
            }
        }

        val draft = try {
            channelProductAiExtractor.extractProductDraft(
                post = post,
                shopName = settings.shopName,
                aiConfig = AiRequestConfig.fromSettings(settings),
                localPhotoUri = localPhotoUri,
                attachedBitmap = photoBitmap,
                forceIncludeAsProduct = post.isForwarded
            )
        } catch (e: Exception) {
            pendingChannelProductStore.recordPostRejected(
                post = post,
                reasonFa = "خطا در تحلیل هوش مصنوعی: ${SecretMasker.safeMessage(e, "خطای پردازش")}"
            )
            return false
        }

        return if (draft != null) {
            pendingChannelProductStore.upsertPending(draft)
            pendingChannelProductStore.recordChannelPostReceived(post, extractedProductTitle = draft.title)
            true
        } else {
            pendingChannelProductStore.recordPostRejected(
                post = post,
                reasonFa = "پست به عنوان معرفی محصول تشخیص داده نشد (اطلاعیه یا پیام غیرفروشی)."
            )
            pendingChannelProductStore.markPostSeen(post.chatId, post.messageId)
            false
        }
    }
}
