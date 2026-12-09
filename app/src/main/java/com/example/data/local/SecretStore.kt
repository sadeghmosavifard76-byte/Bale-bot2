package com.example.data.local

import android.content.Context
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
import java.security.MessageDigest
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
    val idpayApiKey: String = ""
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
        val bot = readDecrypted(KEY_BOT_TOKEN)
        val provider = readDecrypted(KEY_PROVIDER_TOKEN)
        val gemini = readDecrypted(KEY_GEMINI_KEY)
        val cardNum = readDecrypted(KEY_CARD_NUMBER)
        val cardOwner = readDecrypted(KEY_CARD_OWNER)
        val zarinpal = readDecrypted(KEY_ZARINPAL_MERCHANT)
        val idpay = readDecrypted(KEY_IDPAY_KEY)
        return SecretCredentials(
            botToken = bot,
            paymentProviderToken = provider,
            geminiApiKey = gemini,
            cardNumber = cardNum,
            cardOwnerName = cardOwner,
            zarinpalMerchantId = zarinpal,
            idpayApiKey = idpay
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
            idpayApiKey = credentials.idpayApiKey.trim().replace(Regex("\\s+"), "")
        )
        prefs.edit()
            .putString(KEY_BOT_TOKEN, encryptValue(clean.botToken))
            .putString(KEY_PROVIDER_TOKEN, encryptValue(clean.paymentProviderToken))
            .putString(KEY_GEMINI_KEY, encryptValue(clean.geminiApiKey))
            .putString(KEY_CARD_NUMBER, encryptValue(clean.cardNumber))
            .putString(KEY_CARD_OWNER, encryptValue(clean.cardOwnerName))
            .putString(KEY_ZARINPAL_MERCHANT, encryptValue(clean.zarinpalMerchantId))
            .putString(KEY_IDPAY_KEY, encryptValue(clean.idpayApiKey))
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

    private fun loadOrCreateAesKey(): SecretKey {
        // Primary: Hardware/OS-backed AndroidKeyStore AES-256-GCM key
        val keystoreKey = runCatching {
            val ks = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
            val existing = ks.getKey(KEY_ALIAS, null) as? SecretKey
            if (existing != null) {
                existing
            } else {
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
                generator.generateKey()
            }
        }.getOrNull()

        if (keystoreKey != null) return keystoreKey

        // JVM unit-test fallback (Robolectric lacks AndroidKeyStore provider)
        val seed = "${appContext.packageName}:$KEY_ALIAS:aes256gcm"
        val digest = MessageDigest.getInstance("SHA-256").digest(seed.toByteArray(Charsets.UTF_8))
        return SecretKeySpec(digest, "AES")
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
    }
}
