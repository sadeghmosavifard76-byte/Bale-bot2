package com.example.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.data.model.BotSettings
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
        val WELCOME_MESSAGE = stringPreferencesKey("welcome_message")
        val AI_AUTO_ASSIST = booleanPreferencesKey("ai_auto_assist")
        val AUTO_VOICE_REPLY = booleanPreferencesKey("auto_voice_reply")
        val LIVE_AUTO_POLLING = booleanPreferencesKey("live_auto_polling")
        val LOCAL_MODE_ENABLED = booleanPreferencesKey("local_mode_enabled")
        val AI_PRIMARY_MODEL = stringPreferencesKey("ai_primary_model")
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
        val GAPGPT_BASE_URL = stringPreferencesKey("gapgpt_base_url")
        val GAPGPT_MODEL = stringPreferencesKey("gapgpt_model")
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
            welcomeMessage = prefs[Keys.WELCOME_MESSAGE]
                ?: "سلام! به فروشگاه محصولات چرم طبیعی خوش آمدید. برای دریافت کاتالوگ، مشاوره سایز یا لینک پرداخت پیام بدهید.",
            aiAutoAssistEnabled = prefs[Keys.AI_AUTO_ASSIST] ?: true,
            autoVoiceReplyEnabled = prefs[Keys.AUTO_VOICE_REPLY] ?: false,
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
            aiPrimaryModel = prefs[Keys.AI_PRIMARY_MODEL] ?: DEFAULT_AI_MODEL,
            aiProvider = prefs[Keys.AI_PROVIDER] ?: com.example.data.model.AiProvider.FIREBASE_GEMINI.name,
            gapGptApiKey = secrets.gapGptApiKey,
            gapGptBaseUrl = prefs[Keys.GAPGPT_BASE_URL]?.ifBlank { BotSettings.DEFAULT_GAPGPT_BASE_URL }
                ?: BotSettings.DEFAULT_GAPGPT_BASE_URL,
            gapGptModel = prefs[Keys.GAPGPT_MODEL]?.ifBlank { BotSettings.DEFAULT_GAPGPT_MODEL }
                ?: BotSettings.DEFAULT_GAPGPT_MODEL,
            broadcastRateLimitMs = prefs[Keys.BROADCAST_RATE_LIMIT_MS] ?: DEFAULT_BROADCAST_RATE_LIMIT_MS
        )
    }

    suspend fun saveSettings(settings: BotSettings) {
        // Tokens & financial secrets go ONLY to AES-256-GCM encrypted SecretStore (never plain DataStore or Room)
        secretStore.save(
            SecretCredentials(
                botToken = settings.botToken,
                paymentProviderToken = settings.paymentProviderToken,
                geminiApiKey = settings.geminiApiKey,
                cardNumber = settings.cardNumber,
                cardOwnerName = settings.cardOwnerName,
                zarinpalMerchantId = settings.zarinpalMerchantId,
                idpayApiKey = settings.idpayApiKey,
                websiteApiKey = settings.websiteApiKey,
                websiteApiSecret = settings.websiteApiSecret,
                gapGptApiKey = settings.gapGptApiKey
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
            prefs[Keys.AI_PROVIDER] = settings.aiProviderEnum().name
            prefs[Keys.GAPGPT_BASE_URL] = settings.gapGptBaseUrl.trim().trimEnd('/').ifBlank { BotSettings.DEFAULT_GAPGPT_BASE_URL }
            prefs[Keys.GAPGPT_MODEL] = settings.gapGptModel.trim().ifBlank { BotSettings.DEFAULT_GAPGPT_MODEL }
            prefs[Keys.BROADCAST_RATE_LIMIT_MS] = settings.broadcastRateLimitMs.coerceIn(150L, 5_000L)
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
        context.applicationContext.botSettingsDataStore.edit { prefs ->
            if (shopName.isNotBlank()) prefs[Keys.SHOP_NAME] = shopName.trim()
            if (welcomeMessage.isNotBlank()) prefs[Keys.WELCOME_MESSAGE] = welcomeMessage.trim()
            prefs[Keys.DEFAULT_CARD_OR_GATEWAY] = defaultGateway.trim()
            prefs[Keys.SNAPP_PAY_URL] = snappPayUrl.trim()
            prefs[Keys.TOROB_PAY_URL] = torobPayUrl.trim()
            prefs[Keys.DIGI_PAY_URL] = digiPayUrl.trim()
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
