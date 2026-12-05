package com.example.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.data.model.BotSettings
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.botSettingsDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "charmyar_bale_bot_prefs"
)

class BotPreferencesRepository(private val context: Context) {
    private object Keys {
        val BOT_TOKEN = stringPreferencesKey("bot_token")
        val BOT_USERNAME = stringPreferencesKey("bot_username")
        val BOT_DISPLAY_NAME = stringPreferencesKey("bot_display_name")
        val SHOP_NAME = stringPreferencesKey("shop_name")
        val PAYMENT_PROVIDER_TOKEN = stringPreferencesKey("payment_provider_token")
        val DEFAULT_CARD_OR_GATEWAY = stringPreferencesKey("default_card_or_gateway")
        val WELCOME_MESSAGE = stringPreferencesKey("welcome_message")
        val AI_AUTO_ASSIST = booleanPreferencesKey("ai_auto_assist")
    }

    val settingsFlow: Flow<BotSettings> = context.applicationContext.botSettingsDataStore.data.map { prefs ->
        BotSettings(
            botToken = prefs[Keys.BOT_TOKEN].orEmpty(),
            botUsername = prefs[Keys.BOT_USERNAME].orEmpty(),
            botDisplayName = prefs[Keys.BOT_DISPLAY_NAME].orEmpty(),
            shopName = prefs[Keys.SHOP_NAME] ?: "چرم‌سرای اصیل",
            paymentProviderToken = prefs[Keys.PAYMENT_PROVIDER_TOKEN].orEmpty(),
            defaultCardOrGateway = prefs[Keys.DEFAULT_CARD_OR_GATEWAY].orEmpty(),
            welcomeMessage = prefs[Keys.WELCOME_MESSAGE]
                ?: "سلام! به فروشگاه کیف، کفش و محصولات چرم طبیعی خوش آمدید. برای دریافت کاتالوگ، مشاوره سایز یا لینک پرداخت پیام بدهید.",
            aiAutoAssistEnabled = prefs[Keys.AI_AUTO_ASSIST] ?: true
        )
    }

    suspend fun saveSettings(settings: BotSettings) {
        context.applicationContext.botSettingsDataStore.edit { prefs ->
            prefs[Keys.BOT_TOKEN] = settings.botToken.trim()
            prefs[Keys.BOT_USERNAME] = settings.botUsername.trim()
            prefs[Keys.BOT_DISPLAY_NAME] = settings.botDisplayName.trim()
            prefs[Keys.SHOP_NAME] = settings.shopName.trim().ifBlank { "چرم‌سرای اصیل" }
            prefs[Keys.PAYMENT_PROVIDER_TOKEN] = settings.paymentProviderToken.trim()
            prefs[Keys.DEFAULT_CARD_OR_GATEWAY] = settings.defaultCardOrGateway.trim()
            prefs[Keys.WELCOME_MESSAGE] = settings.welcomeMessage.trim()
            prefs[Keys.AI_AUTO_ASSIST] = settings.aiAutoAssistEnabled
        }
    }
}
