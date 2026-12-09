package com.example.di

import android.content.Context
import com.example.ai.LeatherAiRepository
import com.example.data.local.BotPreferencesRepository
import com.example.data.local.CrmStore
import com.example.data.local.SecretStore
import com.example.data.local.VoiceAudioHelper
import com.example.data.local.database.CharmYarDatabase
import com.example.data.model.AutoReplyRule
import com.example.data.model.BotSettings
import com.example.data.model.IncomingBaleMessage
import com.example.data.model.LeatherProduct
import com.example.data.remote.BaleBotService
import com.example.data.repository.OfflineFirstShopRepository
import com.example.data.repository.ShopDataSource
import com.example.data.repository.ShopRepository
import com.example.service.BaleAutoResponderEngine
import com.example.util.BackupManager
import com.google.firebase.FirebaseApp
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.Collections

data class BaleSyncResult(
    val processedMessages: List<IncomingBaleMessage>,
    val ruleReplies: Int,
    val aiReplies: Int,
    val lastAiError: String?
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

    val baleService: BaleBotService by lazy {
        BaleBotService()
    }

    val aiRepository: LeatherAiRepository by lazy {
        LeatherAiRepository()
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

    val autoResponderEngine: BaleAutoResponderEngine by lazy {
        BaleAutoResponderEngine(
            baleService = baleService,
            aiRepository = aiRepository,
            shopRepositoryProvider = { offlineFirstShopRepository },
            crmStore = crmStore,
            voiceAudioHelper = voiceAudioHelper
        )
    }

    private val syncMutex = Mutex()
    private val processedUpdateIds: MutableSet<Long> = Collections.synchronizedSet(HashSet())
    @Volatile
    private var lastUpdateOffset: Long? = null

    /**
     * Single deduplicated Bale polling entry-point shared between BalePollingService and CharmYarViewModel.
     */
    suspend fun syncBaleUpdates(
        autoRespondMatches: Boolean,
        settingsOverride: BotSettings? = null,
        rulesOverride: List<AutoReplyRule>? = null,
        productsOverride: List<LeatherProduct>? = null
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

        val batchRes = baleService.getUpdatesBatch(token = token, offset = lastUpdateOffset).toKotlinResult()
        val batch = batchRes.getOrElse { return Result.failure(it) }
        val updates = batch.messages
        val callbacks = batch.callbackQueries

        if (batch.nextOffset != null) {
            lastUpdateOffset = batch.nextOffset
            preferencesRepository.saveBaleOffset(batch.nextOffset)
        }

        if (updates.isEmpty() && callbacks.isEmpty()) {
            return Result.success(
                BaleSyncResult(
                    processedMessages = emptyList(),
                    ruleReplies = 0,
                    aiReplies = 0,
                    lastAiError = null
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

        var ruleReplies = 0
        var aiReplies = 0
        var lastAiErr: String? = null
        val processed = mutableListOf<IncomingBaleMessage>()

        for (cb in callbacks) {
            if (processedUpdateIds.add(cb.updateId) && autoRespondMatches) {
                val handled = autoResponderEngine.handleCallbackQuery(cb, settings, products)
                if (handled) ruleReplies++
            }
        }

        for (incoming in updates.sortedBy { it.updateId }) {
            val isFresh = processedUpdateIds.add(incoming.updateId)
            crmStore.upsertMessages(listOf(incoming))
            if (isFresh && autoRespondMatches) {
                val outcome = autoResponderEngine.handleIncomingMessage(
                    incoming = incoming,
                    settings = settings,
                    rules = rules,
                    products = products,
                    trainingItems = training,
                    autoRespondEnabled = true
                )
                if (outcome.repliedByRule) ruleReplies++
                if (outcome.repliedByAi) aiReplies++
                if (outcome.errorNote != null) lastAiErr = outcome.errorNote
                processed.add(outcome.updatedMessage)
                crmStore.upsertMessages(listOf(outcome.updatedMessage))
            } else {
                processed.add(incoming)
            }
        }

        return Result.success(
            BaleSyncResult(
                processedMessages = processed,
                ruleReplies = ruleReplies,
                aiReplies = aiReplies,
                lastAiError = lastAiErr
            )
        )
    }
}
