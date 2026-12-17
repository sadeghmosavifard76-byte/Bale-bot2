package com.example.data.local

import android.content.Context
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import android.util.Log
import com.example.BuildConfig
import com.example.util.BaleTokenValidator
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.security.KeyStore
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

data class SecretCredentials(
    val botToken: String = "",
    val paymentProviderToken: String = "",
    val geminiApiKey: String = "",
    val cardNumber: String = "",
    val cardOwnerName: String = "",
    val zarinpalMerchantId: String = "",
    val idpayApiKey: String = "",
    val websiteApiKey: String = "",
    val websiteApiSecret: String = "",
    val gapGptApiKey: String = "",
    val serverAdminKey: String = ""
)

/**
 * Hardware/OS-backed encrypted credential store using Android Keystore AES-256-GCM.
 * Keeps all tokens strictly OUT of Room, plain DataStore, backups, logs, and JSON exports.
 * Automatically re-encrypts any legacy plaintext entries on first read.
 */
class SecretStore(context: Context) {

    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val cryptoKey: SecretKey by lazy { loadOrCreateAesKey() }

    private val _credentials = MutableStateFlow(readNow())
    val credentialsFlow: StateFlow<SecretCredentials> = _credentials.asStateFlow()

    fun readNow(): SecretCredentials {
        return SecretCredentials(
            botToken = readDecrypted(KEY_BOT_TOKEN),
            paymentProviderToken = readDecrypted(KEY_PROVIDER_TOKEN),
            geminiApiKey = readDecrypted(KEY_GEMINI_KEY),
            cardNumber = readDecrypted(KEY_CARD_NUMBER),
            cardOwnerName = readDecrypted(KEY_CARD_OWNER),
            zarinpalMerchantId = readDecrypted(KEY_ZARINPAL_MERCHANT),
            idpayApiKey = readDecrypted(KEY_IDPAY_KEY),
            websiteApiKey = readDecrypted(KEY_WEBSITE_API_KEY),
            websiteApiSecret = readDecrypted(KEY_WEBSITE_API_SECRET),
            gapGptApiKey = readDecrypted(KEY_GAPGPT_KEY),
            serverAdminKey = readDecrypted(KEY_SERVER_ADMIN_KEY)
        )
    }

    fun save(credentials: SecretCredentials) {
        val sanitizedBot = if (credentials.botToken.isBlank()) {
            ""
        } else {
            BaleTokenValidator.sanitize(credentials.botToken)
        }
        val clean = SecretCredentials(
            botToken = sanitizedBot,
            paymentProviderToken = credentials.paymentProviderToken.trim().replace(Regex("\\s+"), ""),
            geminiApiKey = credentials.geminiApiKey.trim().replace(Regex("\\s+"), ""),
            cardNumber = credentials.cardNumber.trim(),
            cardOwnerName = credentials.cardOwnerName.trim(),
            zarinpalMerchantId = credentials.zarinpalMerchantId.trim().replace(Regex("\\s+"), ""),
            idpayApiKey = credentials.idpayApiKey.trim().replace(Regex("\\s+"), ""),
            websiteApiKey = credentials.websiteApiKey.trim().replace(Regex("\\s+"), ""),
            websiteApiSecret = credentials.websiteApiSecret.trim().replace(Regex("\\s+"), ""),
            gapGptApiKey = credentials.gapGptApiKey.trim().replace(Regex("\\s+"), ""),
            serverAdminKey = credentials.serverAdminKey.trim().replace(Regex("[\\r\\n]+"), "")
        )
        prefs.edit()
            .putString(KEY_BOT_TOKEN, encryptValue(clean.botToken))
            .putString(KEY_PROVIDER_TOKEN, encryptValue(clean.paymentProviderToken))
            .putString(KEY_GEMINI_KEY, encryptValue(clean.geminiApiKey))
            .putString(KEY_CARD_NUMBER, encryptValue(clean.cardNumber))
            .putString(KEY_CARD_OWNER, encryptValue(clean.cardOwnerName))
            .putString(KEY_ZARINPAL_MERCHANT, encryptValue(clean.zarinpalMerchantId))
            .putString(KEY_IDPAY_KEY, encryptValue(clean.idpayApiKey))
            .putString(KEY_WEBSITE_API_KEY, encryptValue(clean.websiteApiKey))
            .putString(KEY_WEBSITE_API_SECRET, encryptValue(clean.websiteApiSecret))
            .putString(KEY_GAPGPT_KEY, encryptValue(clean.gapGptApiKey))
            .putString(KEY_SERVER_ADMIN_KEY, encryptValue(clean.serverAdminKey))
            .apply()
        _credentials.value = clean
    }

    fun isRawStoredValueEncrypted(keyName: String): Boolean {
        val stored = prefs.getString(keyName, "").orEmpty()
        return stored.isEmpty() || stored.startsWith(ENC_PREFIX)
    }

    fun clearAll() {
        prefs.edit().clear().apply()
        _credentials.value = SecretCredentials()
    }

    private fun readDecrypted(key: String): String {
        val stored = prefs.getString(key, "").orEmpty()
        if (stored.isBlank()) return ""
        return if (stored.startsWith(ENC_PREFIX)) {
            decryptValue(stored).orEmpty()
        } else {
            // Migrate legacy plaintext value immediately into AES-GCM encrypted storage
            val migrated = stored.trim()
            prefs.edit().putString(key, encryptValue(migrated)).apply()
            migrated
        }
    }

    private fun encryptValue(plainText: String): String {
        if (plainText.isBlank()) return ""
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, cryptoKey)
        val iv = cipher.iv
        val cipherBytes = cipher.doFinal(plainText.toByteArray(Charsets.UTF_8))
        val ivB64 = Base64.encodeToString(iv, Base64.NO_WRAP)
        val ctB64 = Base64.encodeToString(cipherBytes, Base64.NO_WRAP)
        return "$ENC_PREFIX$ivB64:$ctB64"
    }

    private fun decryptValue(encoded: String): String? {
        return runCatching {
            val body = encoded.removePrefix(ENC_PREFIX)
            val sep = body.indexOf(':')
            if (sep <= 0) return null
            val iv = Base64.decode(body.substring(0, sep), Base64.NO_WRAP)
            val ct = Base64.decode(body.substring(sep + 1), Base64.NO_WRAP)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, cryptoKey, GCMParameterSpec(GCM_TAG_BITS, iv))
            String(cipher.doFinal(ct), Charsets.UTF_8)
        }.onFailure { e ->
            if (BuildConfig.DEBUG) {
                Log.w(TAG, "Decryption failed for stored secret (${e.javaClass.simpleName})")
            }
        }.getOrNull()
    }

    private fun generateKeystoreAesKey(): SecretKey {
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        val spec = KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .setRandomizedEncryptionRequired(true)
            .build()
        generator.init(spec)
        return generator.generateKey()
    }

    private fun loadOrCreateAesKey(): SecretKey {
        // Primary: Hardware/OS-backed AndroidKeyStore AES-256-GCM key
        val keystoreKey = runCatching {
            val ks = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
            (ks.getKey(KEY_ALIAS, null) as? SecretKey) ?: generateKeystoreAesKey()
        }.getOrElse {
            // If keystore entry was corrupted on a real device, recreate it cleanly inside AndroidKeyStore
            runCatching {
                val ks = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
                if (ks.containsAlias(KEY_ALIAS)) ks.deleteEntry(KEY_ALIAS)
                generateKeystoreAesKey()
            }.getOrNull()
        }

        if (keystoreKey != null) return keystoreKey

        // Strictly limited to Robolectric JVM unit tests where AndroidKeyStore provider is unavailable;
        // uses a per-process CSPRNG key (never a static/predictable package-name hash).
        if (Build.FINGERPRINT.equals("robolectric", ignoreCase = true)) {
            return robolectricEphemeralKey
        }

        throw IllegalStateException("AndroidKeyStore unavailable for secure credential encryption")
    }

    companion object {
        private const val TAG = "SecretStore"
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val KEY_ALIAS = "charmyar_bale_master_aes_key_v1"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val GCM_TAG_BITS = 128
        private const val ENC_PREFIX = "enc_v1:"
        private const val PREFS_NAME = "charmyar_isolated_secrets"
        const val KEY_BOT_TOKEN = "sec_bot_token"
        const val KEY_PROVIDER_TOKEN = "sec_provider_token"
        const val KEY_GEMINI_KEY = "sec_gemini_key"
        const val KEY_CARD_NUMBER = "sec_card_number"
        const val KEY_CARD_OWNER = "sec_card_owner"
        const val KEY_ZARINPAL_MERCHANT = "sec_zarinpal_merchant"
        const val KEY_IDPAY_KEY = "sec_idpay_key"
        const val KEY_WEBSITE_API_KEY = "sec_website_api_key"
        const val KEY_WEBSITE_API_SECRET = "sec_website_api_secret"
        const val KEY_GAPGPT_KEY = "sec_gapgpt_api_key"
        const val KEY_SERVER_ADMIN_KEY = "sec_server_admin_key"

        private val robolectricEphemeralKey: SecretKey by lazy {
            val bytes = ByteArray(32).also { SecureRandom().nextBytes(it) }
            SecretKeySpec(bytes, "AES")
        }
    }
}
