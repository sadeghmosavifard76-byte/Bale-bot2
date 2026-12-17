package com.example.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.ai.NeedsDiscoverySettings
import com.example.ai.TtsCatalog
import com.example.ai.TtsConfig
import com.example.ai.TtsProvider
import com.example.crm.FollowUpSettings
import com.example.data.model.AiProvider
import com.example.data.model.BotSettings
import com.example.data.model.ResponderMode
import com.google.firebase.FirebaseApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

private val Context.botSettingsDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "charmyar_bale_bot_prefs"
)

/**
 * Stores ONLY non-sensitive app preferences in DataStore (including saved Bale polling offset & AI model choice).
 * Sensitive credentials (botToken, paymentProviderToken, geminiApiKey) are stored strictly in
 * AES-GCM encrypted SecretStore and automatically migrated out of legacy DataStore keys on first run.
 */
class BotPreferencesRepository(
    private val context: Context,
    private val secretStore: SecretStore = SecretStore(context)
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private object Keys {
        // Legacy keys — migrated out of DataStore into encrypted SecretStore and removed immediately
        val LEGACY_BOT_TOKEN = stringPreferencesKey("bot_token")
        val LEGACY_PAYMENT_PROVIDER_TOKEN = stringPreferencesKey("payment_provider_token")
        val LEGACY_GEMINI_API_KEY = stringPreferencesKey("gemini_api_key")
        val LEGACY_CARD_NUMBER = stringPreferencesKey("card_number")
        val LEGACY_CARD_OWNER_NAME = stringPreferencesKey("card_owner_name")

        // Non-sensitive preferences kept in DataStore
        val BOT_USERNAME = stringPreferencesKey("bot_username")
        val BOT_DISPLAY_NAME = stringPreferencesKey("bot_display_name")
        val SHOP_NAME = stringPreferencesKey("shop_name")
        val DEFAULT_CARD_OR_GATEWAY = stringPreferencesKey("default_card_or_gateway")
        val SNAPP_PAY_URL = stringPreferencesKey("snapp_pay_url")
        val TOROB_PAY_URL = stringPreferencesKey("torob_pay_url")
        val DIGI_PAY_URL = stringPreferencesKey("digi_pay_url")
        val ZARINPAL_MANUAL_URL = stringPreferencesKey("zarinpal_manual_url")
        val IDPAY_MANUAL_URL = stringPreferencesKey("idpay_manual_url")
        val GW_BALE_WALLET_ENABLED = booleanPreferencesKey("gw_bale_wallet_enabled")
        val GW_SNAPP_PAY_ENABLED = booleanPreferencesKey("gw_snapp_pay_enabled")
        val GW_TOROB_PAY_ENABLED = booleanPreferencesKey("gw_torob_pay_enabled")
        val GW_DIGI_PAY_ENABLED = booleanPreferencesKey("gw_digi_pay_enabled")
        val GW_ZARINPAL_ENABLED = booleanPreferencesKey("gw_zarinpal_enabled")
        val GW_IDPAY_ENABLED = booleanPreferencesKey("gw_idpay_enabled")
        val GW_CUSTOM_LINK_ENABLED = booleanPreferencesKey("gw_custom_link_enabled")
        val GW_CARD_TO_CARD_ENABLED = booleanPreferencesKey("gw_card_to_card_enabled")
        val WELCOME_MESSAGE = stringPreferencesKey("welcome_message")
        val AI_AUTO_ASSIST = booleanPreferencesKey("ai_auto_assist")
        val AUTO_VOICE_REPLY = booleanPreferencesKey("auto_voice_reply")
        val LIVE_AUTO_POLLING = booleanPreferencesKey("live_auto_polling")
        val LOCAL_MODE_ENABLED = booleanPreferencesKey("local_mode_enabled")
        val AI_PRIMARY_MODEL = stringPreferencesKey("ai_primary_model")
        val AI_IMAGE_MODEL = stringPreferencesKey("ai_image_model")
        val CACHED_IMAGE_MODELS_CSV = stringPreferencesKey("cached_image_models_csv")
        val AI_THINKING_LEVEL = stringPreferencesKey("ai_thinking_level")
        val LAST_BALE_UPDATE_OFFSET = longPreferencesKey("last_bale_update_offset")
        val BROADCAST_RATE_LIMIT_MS = longPreferencesKey("broadcast_rate_limit_ms")
        val POLLING_STATUS_NOTE = stringPreferencesKey("polling_status_note")
        val CUSTOM_RULES_ENABLED = booleanPreferencesKey("custom_rules_enabled")
        val SMART_CATALOG_PHOTO_REPLY = booleanPreferencesKey("smart_catalog_photo_reply")
        val INLINE_BUTTONS_ENABLED = booleanPreferencesKey("inline_buttons_enabled")
        val AUTO_SEND_PAYMENT_INFO = booleanPreferencesKey("auto_send_payment_info")
        val WEBSITE_API_URL = stringPreferencesKey("website_api_url")
        val PRODUCT_SOURCE_CHANNELS = stringPreferencesKey("product_source_channels")
        val AUTO_IMPORT_CHANNEL_PRODUCTS = booleanPreferencesKey("auto_import_channel_products")
        val AI_PROVIDER = stringPreferencesKey("ai_provider")
        val GEMINI_BASE_URL = stringPreferencesKey("gemini_base_url")
        val ALLOW_FOREIGN_AI_FAILOVER = booleanPreferencesKey("allow_foreign_ai_failover")
        val GAPGPT_BASE_URL = stringPreferencesKey("gapgpt_base_url")
        val GAPGPT_MODEL = stringPreferencesKey("gapgpt_model")
        val TTS_PROVIDER = stringPreferencesKey("tts_provider")
        val TTS_MODEL = stringPreferencesKey("tts_model")
        val TTS_VOICE_NAME = stringPreferencesKey("tts_voice_name")
        val TTS_STYLE_INSTRUCTION = stringPreferencesKey("tts_style_instruction")
        val TTS_SPEED = floatPreferencesKey("tts_speed")
        val TTS_ALLOW_FALLBACK = booleanPreferencesKey("tts_allow_fallback")
        val NEEDS_DISCOVERY_ENABLED = booleanPreferencesKey("needs_discovery_enabled")
        val NEEDS_DISCOVERY_MAX_QUESTIONS = intPreferencesKey("needs_discovery_max_questions")
        val NEEDS_DISCOVERY_QUESTIONS_JSON = stringPreferencesKey("needs_discovery_questions_json")
        val FOLLOW_UP_ENABLED = booleanPreferencesKey("follow_up_enabled")
        val FOLLOW_UP_MAX_COUNT = intPreferencesKey("follow_up_max_count")
        val FOLLOW_UP_INTERVALS_CSV = stringPreferencesKey("follow_up_intervals_csv")
        val BIRTHDAY_REMINDER_ENABLED = booleanPreferencesKey("birthday_reminder_enabled")
        val BIRTHDAY_REMINDER_DAYS_BEFORE = intPreferencesKey("birthday_reminder_days_before")
        val PERSISTENT_KEYBOARD_JSON = stringPreferencesKey("persistent_keyboard_json")
        val MINI_APP_URL = stringPreferencesKey("mini_app_url")
        val CHANNEL_POST_BUTTONS_JSON = stringPreferencesKey("channel_post_buttons_json")
        val AUTO_PUBLISH_CHANNEL_PRODUCTS = booleanPreferencesKey("auto_publish_channel_products")
        val PUBLISH_TARGET_CHANNEL = stringPreferencesKey("publish_target_channel")
        val BOT_SERVER_URL = stringPreferencesKey("bot_server_url")
        val RESPONDER_MODE = stringPreferencesKey("responder_mode")
    }

    init {
        scope.launch {
            migrateLegacySecretsOutOfDataStore()
        }
    }

    private suspend fun migrateLegacySecretsOutOfDataStore() {
        runCatching {
            val prefs = context.applicationContext.botSettingsDataStore.data.firstOrNull() ?: return
            val legacyBot = prefs[Keys.LEGACY_BOT_TOKEN].orEmpty()
            val legacyProvider = prefs[Keys.LEGACY_PAYMENT_PROVIDER_TOKEN].orEmpty()
            val legacyGemini = prefs[Keys.LEGACY_GEMINI_API_KEY].orEmpty()
            val legacyCard = prefs[Keys.LEGACY_CARD_NUMBER].orEmpty()
            val legacyCardOwner = prefs[Keys.LEGACY_CARD_OWNER_NAME].orEmpty()

            if (legacyBot.isNotBlank() || legacyProvider.isNotBlank() || legacyGemini.isNotBlank() ||
                legacyCard.isNotBlank() || legacyCardOwner.isNotBlank()
            ) {
                val existing = secretStore.readNow()
                secretStore.save(
                    existing.copy(
                        botToken = existing.botToken.ifBlank { legacyBot },
                        paymentProviderToken = existing.paymentProviderToken.ifBlank { legacyProvider },
                        geminiApiKey = existing.geminiApiKey.ifBlank { legacyGemini },
                        cardNumber = existing.cardNumber.ifBlank { legacyCard },
                        cardOwnerName = existing.cardOwnerName.ifBlank { legacyCardOwner }
                    )
                )
                context.applicationContext.botSettingsDataStore.edit { mutable ->
                    mutable.remove(Keys.LEGACY_BOT_TOKEN)
                    mutable.remove(Keys.LEGACY_PAYMENT_PROVIDER_TOKEN)
                    mutable.remove(Keys.LEGACY_GEMINI_API_KEY)
                    mutable.remove(Keys.LEGACY_CARD_NUMBER)
                    mutable.remove(Keys.LEGACY_CARD_OWNER_NAME)
                }
            }
        }
    }

    val localModeFlow: Flow<Boolean> = context.applicationContext.botSettingsDataStore.data.map { prefs ->
        prefs[Keys.LOCAL_MODE_ENABLED] ?: false
    }

    suspend fun getSavedBaleOffset(): Long? {
        val v = context.applicationContext.botSettingsDataStore.data.firstOrNull()?.get(Keys.LAST_BALE_UPDATE_OFFSET) ?: 0L
        return if (v > 0L) v else null
    }

    val pollingStatusNoteFlow: Flow<String> = context.applicationContext.botSettingsDataStore.data.map { prefs ->
        prefs[Keys.POLLING_STATUS_NOTE].orEmpty()
    }

    suspend fun savePollingStatusNote(note: String) {
        context.applicationContext.botSettingsDataStore.edit { prefs ->
            prefs[Keys.POLLING_STATUS_NOTE] = note.trim()
        }
    }

    val cachedImageModelsFlow: Flow<List<String>> = context.applicationContext.botSettingsDataStore.data.map { prefs ->
        prefs[Keys.CACHED_IMAGE_MODELS_CSV].orEmpty()
            .split(',')
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .distinct()
    }

    suspend fun saveCachedImageModels(models: List<String>) {
        val clean = models.map { it.trim() }.filter { it.isNotBlank() }.distinct()
        context.applicationContext.botSettingsDataStore.edit { prefs ->
            prefs[Keys.CACHED_IMAGE_MODELS_CSV] = clean.joinToString(",")
        }
    }

    suspend fun saveAiImageModel(modelId: String) {
        context.applicationContext.botSettingsDataStore.edit { prefs ->
            prefs[Keys.AI_IMAGE_MODEL] = modelId.trim()
        }
    }

    suspend fun saveBroadcastRateLimitMs(delayMs: Long) {
        context.applicationContext.botSettingsDataStore.edit { prefs ->
            prefs[Keys.BROADCAST_RATE_LIMIT_MS] = delayMs.coerceIn(150L, 5_000L)
        }
    }

    suspend fun saveBaleOffset(nextOffset: Long) {
        if (nextOffset <= 0L) return
        context.applicationContext.botSettingsDataStore.edit { prefs ->
            val current = prefs[Keys.LAST_BALE_UPDATE_OFFSET] ?: 0L
            if (nextOffset > current) {
                prefs[Keys.LAST_BALE_UPDATE_OFFSET] = nextOffset
            }
        }
    }

    val settingsFlow: Flow<BotSettings> = combine(
        context.applicationContext.botSettingsDataStore.data,
        secretStore.credentialsFlow
    ) { prefs, secrets ->
        BotSettings(
            botToken = secrets.botToken,
            botUsername = prefs[Keys.BOT_USERNAME].orEmpty(),
            botDisplayName = prefs[Keys.BOT_DISPLAY_NAME].orEmpty(),
            shopName = prefs[Keys.SHOP_NAME] ?: "بازویار",
            paymentProviderToken = secrets.paymentProviderToken,
            defaultCardOrGateway = prefs[Keys.DEFAULT_CARD_OR_GATEWAY].orEmpty(),
            cardNumber = secrets.cardNumber,
            cardOwnerName = secrets.cardOwnerName,
            snappPayUrl = prefs[Keys.SNAPP_PAY_URL].orEmpty(),
            torobPayUrl = prefs[Keys.TOROB_PAY_URL].orEmpty(),
            digiPayUrl = prefs[Keys.DIGI_PAY_URL].orEmpty(),
            zarinpalMerchantId = secrets.zarinpalMerchantId,
            idpayApiKey = secrets.idpayApiKey,
            zarinpalManualUrl = prefs[Keys.ZARINPAL_MANUAL_URL].orEmpty(),
            idpayManualUrl = prefs[Keys.IDPAY_MANUAL_URL].orEmpty(),
            baleWalletEnabled = prefs[Keys.GW_BALE_WALLET_ENABLED] ?: true,
            snappPayEnabled = prefs[Keys.GW_SNAPP_PAY_ENABLED] ?: true,
            torobPayEnabled = prefs[Keys.GW_TOROB_PAY_ENABLED] ?: true,
            digiPayEnabled = prefs[Keys.GW_DIGI_PAY_ENABLED] ?: true,
            zarinpalEnabled = prefs[Keys.GW_ZARINPAL_ENABLED] ?: true,
            idpayEnabled = prefs[Keys.GW_IDPAY_ENABLED] ?: true,
            customLinkEnabled = prefs[Keys.GW_CUSTOM_LINK_ENABLED] ?: true,
            cardToCardEnabled = prefs[Keys.GW_CARD_TO_CARD_ENABLED] ?: true,
            welcomeMessage = prefs[Keys.WELCOME_MESSAGE]
                ?: "سلام! به فروشگاه محصولات چرم طبیعی خوش آمدید. برای دریافت کاتالوگ، مشاوره سایز یا لینک پرداخت پیام بدهید.",
            aiAutoAssistEnabled = prefs[Keys.AI_AUTO_ASSIST] ?: true,
            autoVoiceReplyEnabled = prefs[Keys.AUTO_VOICE_REPLY] ?: true,
            liveAutoPollingEnabled = prefs[Keys.LIVE_AUTO_POLLING] ?: false,
            customRulesEnabled = prefs[Keys.CUSTOM_RULES_ENABLED] ?: true,
            smartCatalogPhotoReplyEnabled = prefs[Keys.SMART_CATALOG_PHOTO_REPLY] ?: true,
            inlineButtonsEnabled = prefs[Keys.INLINE_BUTTONS_ENABLED] ?: true,
            autoSendPaymentInfoEnabled = prefs[Keys.AUTO_SEND_PAYMENT_INFO] ?: true,
            websiteApiUrl = prefs[Keys.WEBSITE_API_URL].orEmpty(),
            websiteApiKey = secrets.websiteApiKey,
            websiteApiSecret = secrets.websiteApiSecret,
            productSourceChannels = prefs[Keys.PRODUCT_SOURCE_CHANNELS].orEmpty(),
            autoImportChannelProductsEnabled = prefs[Keys.AUTO_IMPORT_CHANNEL_PRODUCTS] ?: true,
            geminiApiKey = secrets.geminiApiKey,
            geminiApiBaseUrl = prefs[Keys.GEMINI_BASE_URL]?.ifBlank { BotSettings.DEFAULT_GEMINI_BASE_URL }
                ?: BotSettings.DEFAULT_GEMINI_BASE_URL,
            aiPrimaryModel = prefs[Keys.AI_PRIMARY_MODEL] ?: DEFAULT_AI_MODEL,
            aiImageModel = prefs[Keys.AI_IMAGE_MODEL].orEmpty(),
            aiThinkingLevel = com.example.ai.AiThinkingLevel.fromRaw(prefs[Keys.AI_THINKING_LEVEL]).name,
            aiProvider = prefs[Keys.AI_PROVIDER] ?: com.example.data.model.AiProvider.GAPGPT.name,
            allowForeignAiFailover = prefs[Keys.ALLOW_FOREIGN_AI_FAILOVER] ?: false,
            gapGptApiKey = secrets.gapGptApiKey,
            gapGptBaseUrl = prefs[Keys.GAPGPT_BASE_URL]?.ifBlank { BotSettings.DEFAULT_GAPGPT_BASE_URL }
                ?: BotSettings.DEFAULT_GAPGPT_BASE_URL,
            gapGptModel = prefs[Keys.GAPGPT_MODEL]?.ifBlank { BotSettings.DEFAULT_GAPGPT_MODEL }
                ?: BotSettings.DEFAULT_GAPGPT_MODEL,
            ttsProvider = run {
                val firebaseReady = isFirebaseReady()
                val storedRaw = prefs[Keys.TTS_PROVIDER]?.takeIf { it.isNotBlank() }
                val storedProv = storedRaw?.let { TtsProvider.fromRaw(it) }
                if (storedProv != null && !(storedProv == TtsProvider.FIREBASE_GEMINI && !firebaseReady)) {
                    storedProv.name
                } else {
                    TtsCatalog.inferInitialProvider(
                        aiProvider = AiProvider.fromRaw(prefs[Keys.AI_PROVIDER]),
                        hasGeminiKey = secrets.geminiApiKey.isNotBlank(),
                        isFirebaseReady = firebaseReady
                    ).name
                }
            },
            ttsModel = run {
                val firebaseReady = isFirebaseReady()
                val storedProv = prefs[Keys.TTS_PROVIDER]?.takeIf { it.isNotBlank() }?.let { TtsProvider.fromRaw(it) }
                val resolvedProv = if (storedProv != null && !(storedProv == TtsProvider.FIREBASE_GEMINI && !firebaseReady)) {
                    storedProv
                } else {
                    TtsCatalog.inferInitialProvider(
                        aiProvider = AiProvider.fromRaw(prefs[Keys.AI_PROVIDER]),
                        hasGeminiKey = secrets.geminiApiKey.isNotBlank(),
                        isFirebaseReady = firebaseReady
                    )
                }
                prefs[Keys.TTS_MODEL]?.takeIf { it.isNotBlank() } ?: TtsCatalog.defaultModelFor(resolvedProv)
            },
            ttsVoiceName = run {
                val firebaseReady = isFirebaseReady()
                val storedProv = prefs[Keys.TTS_PROVIDER]?.takeIf { it.isNotBlank() }?.let { TtsProvider.fromRaw(it) }
                val resolvedProv = if (storedProv != null && !(storedProv == TtsProvider.FIREBASE_GEMINI && !firebaseReady)) {
                    storedProv
                } else {
                    TtsCatalog.inferInitialProvider(
                        aiProvider = AiProvider.fromRaw(prefs[Keys.AI_PROVIDER]),
                        hasGeminiKey = secrets.geminiApiKey.isNotBlank(),
                        isFirebaseReady = firebaseReady
                    )
                }
                prefs[Keys.TTS_VOICE_NAME]?.takeIf { it.isNotBlank() } ?: TtsCatalog.defaultVoiceFor(resolvedProv)
            },
            ttsStyleInstruction = prefs[Keys.TTS_STYLE_INSTRUCTION]?.takeIf { it.isNotBlank() }
                ?: TtsCatalog.DEFAULT_STYLE_INSTRUCTION,
            ttsSpeed = (prefs[Keys.TTS_SPEED] ?: TtsCatalog.DEFAULT_SPEED)
                .coerceIn(TtsCatalog.MIN_SPEED, TtsCatalog.MAX_SPEED),
            ttsAllowFallback = prefs[Keys.TTS_ALLOW_FALLBACK] ?: false,
            needsDiscoveryEnabled = prefs[Keys.NEEDS_DISCOVERY_ENABLED] ?: true,
            needsDiscoveryMaxQuestions = (prefs[Keys.NEEDS_DISCOVERY_MAX_QUESTIONS]
                ?: NeedsDiscoverySettings.DEFAULT_MAX_QUESTIONS)
                .coerceIn(NeedsDiscoverySettings.MIN_QUESTIONS, NeedsDiscoverySettings.MAX_QUESTIONS),
            needsDiscoveryQuestionsJson = prefs[Keys.NEEDS_DISCOVERY_QUESTIONS_JSON].orEmpty(),
            followUpEnabled = prefs[Keys.FOLLOW_UP_ENABLED] ?: true,
            followUpMaxCount = (prefs[Keys.FOLLOW_UP_MAX_COUNT] ?: FollowUpSettings.DEFAULT_MAX_REMINDERS)
                .coerceIn(FollowUpSettings.MIN_REMINDERS, FollowUpSettings.MAX_REMINDERS),
            followUpIntervalsMinutesCsv = prefs[Keys.FOLLOW_UP_INTERVALS_CSV]?.takeIf { it.isNotBlank() }
                ?: FollowUpSettings.DEFAULT_INTERVALS_CSV,
            birthdayReminderEnabled = prefs[Keys.BIRTHDAY_REMINDER_ENABLED] ?: true,
            birthdayReminderDaysBefore = (prefs[Keys.BIRTHDAY_REMINDER_DAYS_BEFORE]
                ?: FollowUpSettings.DEFAULT_BIRTHDAY_DAYS_BEFORE)
                .coerceIn(FollowUpSettings.MIN_BIRTHDAY_DAYS_BEFORE, FollowUpSettings.MAX_BIRTHDAY_DAYS_BEFORE),
            persistentKeyboardJson = prefs[Keys.PERSISTENT_KEYBOARD_JSON].orEmpty(),
            miniAppUrl = prefs[Keys.MINI_APP_URL].orEmpty(),
            broadcastRateLimitMs = prefs[Keys.BROADCAST_RATE_LIMIT_MS] ?: DEFAULT_BROADCAST_RATE_LIMIT_MS,
            channelPostButtonsJson = prefs[Keys.CHANNEL_POST_BUTTONS_JSON].orEmpty(),
            autoPublishChannelProductsEnabled = prefs[Keys.AUTO_PUBLISH_CHANNEL_PRODUCTS] ?: false,
            publishTargetChannel = prefs[Keys.PUBLISH_TARGET_CHANNEL].orEmpty(),
            botServerUrl = prefs[Keys.BOT_SERVER_URL].orEmpty(),
            serverAdminKey = secrets.serverAdminKey,
            responderMode = ResponderMode.fromRaw(prefs[Keys.RESPONDER_MODE]).name
        )
    }

    suspend fun saveSettings(
        settings: BotSettings,
        explicitlyClearedSecrets: Set<String> = emptySet()
    ) {
        // Tokens & financial secrets go ONLY to AES-256-GCM encrypted SecretStore (never plain DataStore or Room).
        // If an encrypted field is left blank without an explicit delete action, preserve the existing stored secret!
        val existing = secretStore.readNow()
        fun resolveSecret(newValue: String, existingValue: String, key: String): String {
            if (key in explicitlyClearedSecrets) return ""
            val trimmed = newValue.trim()
            return if (trimmed.isNotEmpty()) trimmed else existingValue
        }

        secretStore.save(
            SecretCredentials(
                botToken = resolveSecret(settings.botToken, existing.botToken, SecretStore.KEY_BOT_TOKEN),
                paymentProviderToken = resolveSecret(settings.paymentProviderToken, existing.paymentProviderToken, SecretStore.KEY_PROVIDER_TOKEN),
                geminiApiKey = resolveSecret(settings.geminiApiKey, existing.geminiApiKey, SecretStore.KEY_GEMINI_KEY),
                cardNumber = resolveSecret(settings.cardNumber, existing.cardNumber, SecretStore.KEY_CARD_NUMBER),
                cardOwnerName = resolveSecret(settings.cardOwnerName, existing.cardOwnerName, SecretStore.KEY_CARD_OWNER),
                zarinpalMerchantId = resolveSecret(settings.zarinpalMerchantId, existing.zarinpalMerchantId, SecretStore.KEY_ZARINPAL_MERCHANT),
                idpayApiKey = resolveSecret(settings.idpayApiKey, existing.idpayApiKey, SecretStore.KEY_IDPAY_KEY),
                websiteApiKey = resolveSecret(settings.websiteApiKey, existing.websiteApiKey, SecretStore.KEY_WEBSITE_API_KEY),
                websiteApiSecret = resolveSecret(settings.websiteApiSecret, existing.websiteApiSecret, SecretStore.KEY_WEBSITE_API_SECRET),
                gapGptApiKey = resolveSecret(settings.gapGptApiKey, existing.gapGptApiKey, SecretStore.KEY_GAPGPT_KEY),
                serverAdminKey = resolveSecret(settings.serverAdminKey, existing.serverAdminKey, SecretStore.KEY_SERVER_ADMIN_KEY)
            )
        )
        // Non-sensitive preferences go to DataStore
        context.applicationContext.botSettingsDataStore.edit { prefs ->
            prefs.remove(Keys.LEGACY_BOT_TOKEN)
            prefs.remove(Keys.LEGACY_PAYMENT_PROVIDER_TOKEN)
            prefs.remove(Keys.LEGACY_GEMINI_API_KEY)
            prefs.remove(Keys.LEGACY_CARD_NUMBER)
            prefs.remove(Keys.LEGACY_CARD_OWNER_NAME)
            prefs[Keys.BOT_USERNAME] = settings.botUsername.trim()
            prefs[Keys.BOT_DISPLAY_NAME] = settings.botDisplayName.trim()
            prefs[Keys.SHOP_NAME] = settings.shopName.trim().ifBlank { "بازویار" }
            prefs[Keys.DEFAULT_CARD_OR_GATEWAY] = settings.defaultCardOrGateway.trim()
            prefs[Keys.SNAPP_PAY_URL] = settings.snappPayUrl.trim()
            prefs[Keys.TOROB_PAY_URL] = settings.torobPayUrl.trim()
            prefs[Keys.DIGI_PAY_URL] = settings.digiPayUrl.trim()
            prefs[Keys.ZARINPAL_MANUAL_URL] = settings.zarinpalManualUrl.trim()
            prefs[Keys.IDPAY_MANUAL_URL] = settings.idpayManualUrl.trim()
            prefs[Keys.GW_BALE_WALLET_ENABLED] = settings.baleWalletEnabled
            prefs[Keys.GW_SNAPP_PAY_ENABLED] = settings.snappPayEnabled
            prefs[Keys.GW_TOROB_PAY_ENABLED] = settings.torobPayEnabled
            prefs[Keys.GW_DIGI_PAY_ENABLED] = settings.digiPayEnabled
            prefs[Keys.GW_ZARINPAL_ENABLED] = settings.zarinpalEnabled
            prefs[Keys.GW_IDPAY_ENABLED] = settings.idpayEnabled
            prefs[Keys.GW_CUSTOM_LINK_ENABLED] = settings.customLinkEnabled
            prefs[Keys.GW_CARD_TO_CARD_ENABLED] = settings.cardToCardEnabled
            prefs[Keys.WELCOME_MESSAGE] = settings.welcomeMessage.trim()
            prefs[Keys.AI_AUTO_ASSIST] = settings.aiAutoAssistEnabled
            prefs[Keys.AUTO_VOICE_REPLY] = settings.autoVoiceReplyEnabled
            prefs[Keys.LIVE_AUTO_POLLING] = settings.liveAutoPollingEnabled
            prefs[Keys.CUSTOM_RULES_ENABLED] = settings.customRulesEnabled
            prefs[Keys.SMART_CATALOG_PHOTO_REPLY] = settings.smartCatalogPhotoReplyEnabled
            prefs[Keys.INLINE_BUTTONS_ENABLED] = settings.inlineButtonsEnabled
            prefs[Keys.AUTO_SEND_PAYMENT_INFO] = settings.autoSendPaymentInfoEnabled
            prefs[Keys.WEBSITE_API_URL] = settings.websiteApiUrl.trim()
            prefs[Keys.PRODUCT_SOURCE_CHANNELS] = settings.productSourceChannels.trim()
            prefs[Keys.AUTO_IMPORT_CHANNEL_PRODUCTS] = settings.autoImportChannelProductsEnabled
            prefs[Keys.AI_PRIMARY_MODEL] = settings.aiPrimaryModel.ifBlank { DEFAULT_AI_MODEL }
            prefs[Keys.AI_IMAGE_MODEL] = settings.aiImageModel.trim()
            prefs[Keys.AI_THINKING_LEVEL] = settings.aiThinkingLevelEnum().name
            prefs[Keys.AI_PROVIDER] = settings.aiProviderEnum().name
            prefs[Keys.GEMINI_BASE_URL] = settings.geminiApiBaseUrl.trim().trimEnd('/').ifBlank { BotSettings.DEFAULT_GEMINI_BASE_URL }
            prefs[Keys.ALLOW_FOREIGN_AI_FAILOVER] = settings.allowForeignAiFailover
            prefs[Keys.GAPGPT_BASE_URL] = settings.gapGptBaseUrl.trim().trimEnd('/').ifBlank { BotSettings.DEFAULT_GAPGPT_BASE_URL }
            prefs[Keys.GAPGPT_MODEL] = settings.gapGptModel.trim().ifBlank { BotSettings.DEFAULT_GAPGPT_MODEL }
            val ttsProv = settings.ttsProviderEnum()
            prefs[Keys.TTS_PROVIDER] = ttsProv.name
            prefs[Keys.TTS_MODEL] = settings.ttsModel.trim().ifBlank { TtsCatalog.defaultModelFor(ttsProv) }
            prefs[Keys.TTS_VOICE_NAME] = settings.ttsVoiceName.trim().ifBlank { TtsCatalog.defaultVoiceFor(ttsProv) }
            prefs[Keys.TTS_STYLE_INSTRUCTION] = settings.ttsStyleInstruction.trim().ifBlank { TtsCatalog.DEFAULT_STYLE_INSTRUCTION }
            prefs[Keys.TTS_SPEED] = settings.ttsSpeed.coerceIn(TtsCatalog.MIN_SPEED, TtsCatalog.MAX_SPEED)
            prefs[Keys.TTS_ALLOW_FALLBACK] = settings.ttsAllowFallback
            prefs[Keys.NEEDS_DISCOVERY_ENABLED] = settings.needsDiscoveryEnabled
            prefs[Keys.NEEDS_DISCOVERY_MAX_QUESTIONS] = settings.needsDiscoveryMaxQuestions.coerceIn(
                NeedsDiscoverySettings.MIN_QUESTIONS,
                NeedsDiscoverySettings.MAX_QUESTIONS
            )
            prefs[Keys.NEEDS_DISCOVERY_QUESTIONS_JSON] = settings.needsDiscoveryQuestionsJson.trim()
            prefs[Keys.FOLLOW_UP_ENABLED] = settings.followUpEnabled
            prefs[Keys.FOLLOW_UP_MAX_COUNT] = settings.followUpMaxCount.coerceIn(
                FollowUpSettings.MIN_REMINDERS,
                FollowUpSettings.MAX_REMINDERS
            )
            prefs[Keys.FOLLOW_UP_INTERVALS_CSV] = settings.followUpIntervalsMinutesCsv.trim()
                .ifBlank { FollowUpSettings.DEFAULT_INTERVALS_CSV }
            prefs[Keys.BIRTHDAY_REMINDER_ENABLED] = settings.birthdayReminderEnabled
            prefs[Keys.BIRTHDAY_REMINDER_DAYS_BEFORE] = settings.birthdayReminderDaysBefore.coerceIn(
                FollowUpSettings.MIN_BIRTHDAY_DAYS_BEFORE,
                FollowUpSettings.MAX_BIRTHDAY_DAYS_BEFORE
            )
            prefs[Keys.PERSISTENT_KEYBOARD_JSON] = settings.persistentKeyboardJson.trim()
            if (com.example.util.FeatureFlags.MINI_APP_ENABLED) {
                prefs[Keys.MINI_APP_URL] = settings.miniAppUrl.trim()
            }
            prefs[Keys.BROADCAST_RATE_LIMIT_MS] = settings.broadcastRateLimitMs.coerceIn(150L, 5_000L)
            prefs[Keys.CHANNEL_POST_BUTTONS_JSON] = settings.channelPostButtonsJson.trim()
            prefs[Keys.AUTO_PUBLISH_CHANNEL_PRODUCTS] = settings.autoPublishChannelProductsEnabled
            prefs[Keys.PUBLISH_TARGET_CHANNEL] = settings.publishTargetChannel.trim()
            prefs[Keys.BOT_SERVER_URL] = settings.botServerUrl.trim().trimEnd('/')
            prefs[Keys.RESPONDER_MODE] = settings.responderModeEnum().name
        }
    }

    suspend fun saveResponderMode(mode: ResponderMode) {
        context.applicationContext.botSettingsDataStore.edit { prefs ->
            prefs[Keys.RESPONDER_MODE] = mode.name
            prefs[Keys.LIVE_AUTO_POLLING] = (mode == ResponderMode.PHONE)
        }
    }

    private fun isFirebaseReady(): Boolean = runCatching {
        FirebaseApp.getApps(context.applicationContext).isNotEmpty()
    }.getOrDefault(false)

    /** Saves ONLY the channel post button template, target channel, and explicit auto-publish switch. */
    suspend fun saveChannelPostTemplateConfig(config: com.example.data.remote.ChannelPostTemplateConfig) {
        context.applicationContext.botSettingsDataStore.edit { prefs ->
            prefs[Keys.CHANNEL_POST_BUTTONS_JSON] = config.toButtonsJson()
            prefs[Keys.AUTO_PUBLISH_CHANNEL_PRODUCTS] = config.autoPublishNewProductsEnabled
            prefs[Keys.PUBLISH_TARGET_CHANNEL] = config.defaultTargetChannel.trim()
        }
    }

    /** Saves ONLY the unified TTS speaker/voice configuration without touching secrets or other settings. */
    suspend fun saveTtsConfig(config: TtsConfig) {
        context.applicationContext.botSettingsDataStore.edit { prefs ->
            prefs[Keys.TTS_PROVIDER] = config.provider.name
            prefs[Keys.TTS_MODEL] = config.effectiveModel()
            prefs[Keys.TTS_VOICE_NAME] = config.effectiveVoiceName()
            prefs[Keys.TTS_STYLE_INSTRUCTION] = config.effectiveStyleInstruction()
            prefs[Keys.TTS_SPEED] = config.effectiveSpeed()
            prefs[Keys.TTS_ALLOW_FALLBACK] = config.allowFallback
        }
    }

    /** Saves ONLY the Stage 6 customer needs discovery settings without touching secrets or other preferences. */
    suspend fun saveNeedsDiscoverySettings(config: NeedsDiscoverySettings) {
        context.applicationContext.botSettingsDataStore.edit { prefs ->
            prefs[Keys.NEEDS_DISCOVERY_ENABLED] = config.enabled
            prefs[Keys.NEEDS_DISCOVERY_MAX_QUESTIONS] = config.effectiveMaxQuestions()
            prefs[Keys.NEEDS_DISCOVERY_QUESTIONS_JSON] = config.toQuestionsJson()
        }
    }

    /** Saves ONLY the Stage 8 automated follow-up and Jalali birthday reminder settings. */
    suspend fun saveFollowUpSettings(config: FollowUpSettings) {
        context.applicationContext.botSettingsDataStore.edit { prefs ->
            prefs[Keys.FOLLOW_UP_ENABLED] = config.enabled
            prefs[Keys.FOLLOW_UP_MAX_COUNT] = config.effectiveMaxReminders()
            prefs[Keys.FOLLOW_UP_INTERVALS_CSV] = config.toIntervalsCsv()
            prefs[Keys.BIRTHDAY_REMINDER_ENABLED] = config.birthdayReminderEnabled
            prefs[Keys.BIRTHDAY_REMINDER_DAYS_BEFORE] = config.effectiveBirthdayDaysBefore()
        }
    }

    /** Restores non-sensitive settings from JSON backup without touching secrets or financial credentials. */
    suspend fun restoreNonSensitiveSettings(
        shopName: String,
        welcomeMessage: String,
        defaultGateway: String,
        cardNumber: String = "",
        cardOwnerName: String = "",
        snappPayUrl: String,
        torobPayUrl: String,
        digiPayUrl: String,
        aiAutoAssist: Boolean,
        autoVoiceReply: Boolean
    ) {
        val validDefaultGateway = com.example.util.BackupPaymentUrlValidator.requireValidOptional(
            defaultGateway,
            "لینک درگاه پیش‌فرض"
        )
        val validSnappPayUrl = com.example.util.BackupPaymentUrlValidator.requireValidOptional(
            snappPayUrl,
            "لینک پرداخت اسنپ‌پی"
        )
        val validTorobPayUrl = com.example.util.BackupPaymentUrlValidator.requireValidOptional(
            torobPayUrl,
            "لینک پرداخت ترب‌پی"
        )
        val validDigiPayUrl = com.example.util.BackupPaymentUrlValidator.requireValidOptional(
            digiPayUrl,
            "لینک پرداخت دیجی‌پی"
        )
        context.applicationContext.botSettingsDataStore.edit { prefs ->
            if (shopName.isNotBlank()) prefs[Keys.SHOP_NAME] = shopName.trim()
            if (welcomeMessage.isNotBlank()) prefs[Keys.WELCOME_MESSAGE] = welcomeMessage.trim()
            prefs[Keys.DEFAULT_CARD_OR_GATEWAY] = validDefaultGateway
            prefs[Keys.SNAPP_PAY_URL] = validSnappPayUrl
            prefs[Keys.TOROB_PAY_URL] = validTorobPayUrl
            prefs[Keys.DIGI_PAY_URL] = validDigiPayUrl
            prefs[Keys.AI_AUTO_ASSIST] = aiAutoAssist
            prefs[Keys.AUTO_VOICE_REPLY] = autoVoiceReply
        }
        // Explicitly ignore cardNumber/cardOwnerName from plaintext backups; users enter financial data encrypted only.
    }

    suspend fun setLocalModeEnabled(enabled: Boolean) {
        context.applicationContext.botSettingsDataStore.edit { prefs ->
            prefs[Keys.LOCAL_MODE_ENABLED] = enabled
        }
    }

    companion object {
        const val DEFAULT_AI_MODEL = "gemini-4-hydrogen"
        const val DEFAULT_BROADCAST_RATE_LIMIT_MS = 500L
    }
}
