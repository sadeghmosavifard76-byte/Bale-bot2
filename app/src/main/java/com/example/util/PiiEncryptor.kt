package com.example.util

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import com.example.BuildConfig
import java.nio.charset.StandardCharsets
import java.security.KeyStore
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Thrown when AES-256-GCM PII encryption cannot be performed securely (e.g. Android Keystore
 * is unavailable or locked). Callers must NEVER overwrite existing encrypted values with empty
 * strings or store plaintext when this exception is thrown.
 */
class PiiEncryptionException(
    message: String = PiiEncryptor.MANAGER_ERROR_MESSAGE_FA,
    cause: Throwable? = null
) : IllegalStateException(message, cause)

/**
 * Explicit decryption result for encrypted PII fields so decryption failures are NEVER silently
 * turned into empty strings (`""`) and UI layers can display «غیرقابل خواندن».
 */
sealed interface PiiDecryptResult {
    data class Success(val value: String) : PiiDecryptResult
    data object Empty : PiiDecryptResult
    data class Unreadable(
        val displayLabelFa: String = PiiEncryptor.UNREADABLE_LABEL_FA,
        val cause: Throwable? = null
    ) : PiiDecryptResult

    val isUnreadable: Boolean
        get() = this is Unreadable

    fun valueOrEmpty(): String = when (this) {
        is Success -> value
        Empty, is Unreadable -> ""
    }

    fun displayTextOrEmpty(): String = when (this) {
        is Success -> value
        Empty -> ""
        is Unreadable -> displayLabelFa
    }
}

/**
 * AES-256-GCM field-level PII encryptor backed strictly by Android Keystore (`AndroidKeyStore`)
 * for encrypting customer mobile numbers, landlines, shipping addresses, and postal codes at rest.
 *
 * Security guarantees:
 * - No automatic in-memory fallback key exists. If Android Keystore is unavailable, [encrypt] throws
 *   [PiiEncryptionException] and [decrypt] returns [PiiDecryptResult.Unreadable].
 * - Ephemeral keys are permitted ONLY in JVM unit tests by explicitly passing [jvmTestKey] via the
 *   constructor, and are unconditionally rejected in release builds (`!BuildConfig.DEBUG`).
 */
class PiiEncryptor internal constructor(
    private val keyAlias: String,
    private val jvmTestKey: SecretKey?,
    private val isReleaseBuild: Boolean
) {
    constructor(
        keyAlias: String = DEFAULT_KEY_ALIAS,
        jvmTestKey: SecretKey? = null
    ) : this(
        keyAlias = keyAlias,
        jvmTestKey = jvmTestKey,
        isReleaseBuild = !BuildConfig.DEBUG
    )

    private val lock = Any()
    @Volatile
    private var cachedKey: SecretKey? = null

    /**
     * Encrypts [plainText] using AES-256-GCM.
     *
     * @throws PiiEncryptionException if Android Keystore is unavailable or encryption fails.
     */
    fun encrypt(plainText: String?): String {
        val value = plainText?.trim().orEmpty()
        if (value.isEmpty()) return ""
        if (value.startsWith(PREFIX)) return value
        return try {
            val key = getOrCreateKey()
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, key)
            val iv = cipher.iv
            val cipherBytes = cipher.doFinal(value.toByteArray(StandardCharsets.UTF_8))
            val ivB64 = Base64.encodeToString(iv, Base64.NO_WRAP)
            val ctB64 = Base64.encodeToString(cipherBytes, Base64.NO_WRAP)
            "$PREFIX$ivB64:$ctB64"
        } catch (e: PiiEncryptionException) {
            throw e
        } catch (e: Exception) {
            throw PiiEncryptionException(MANAGER_ERROR_MESSAGE_FA, e)
        }
    }

    /**
     * Decrypts [stored] and returns an explicit [PiiDecryptResult]:
     * - [PiiDecryptResult.Empty] for null/blank input
     * - [PiiDecryptResult.Success] for decrypted text (or legacy unprefixed text)
     * - [PiiDecryptResult.Unreadable] («غیرقابل خواندن») whenever decryption fails — never silent `""`
     */
    fun decrypt(stored: String?): PiiDecryptResult {
        val raw = stored?.trim().orEmpty()
        if (raw.isEmpty()) return PiiDecryptResult.Empty
        if (!raw.startsWith(PREFIX)) return PiiDecryptResult.Success(raw)
        return try {
            val payload = raw.removePrefix(PREFIX)
            val parts = payload.split(':')
            if (parts.size != 2 || parts[0].isBlank() || parts[1].isBlank()) {
                return PiiDecryptResult.Unreadable(UNREADABLE_LABEL_FA)
            }
            val iv = Base64.decode(parts[0], Base64.NO_WRAP)
            val ct = Base64.decode(parts[1], Base64.NO_WRAP)
            val key = getOrCreateKey()
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
            val plain = String(cipher.doFinal(ct), StandardCharsets.UTF_8)
            PiiDecryptResult.Success(plain)
        } catch (e: Exception) {
            PiiDecryptResult.Unreadable(UNREADABLE_LABEL_FA, e)
        }
    }

    private fun getOrCreateKey(): SecretKey {
        if (jvmTestKey != null) {
            if (isReleaseBuild) {
                throw PiiEncryptionException(
                    MANAGER_ERROR_MESSAGE_FA,
                    SecurityException("Temporary JVM test key is prohibited in release builds.")
                )
            }
            return jvmTestKey
        }
        cachedKey?.let { return it }
        synchronized(lock) {
            cachedKey?.let { return it }
            val key = try {
                loadOrCreateAndroidKeyStoreKey()
            } catch (e: Exception) {
                throw PiiEncryptionException(MANAGER_ERROR_MESSAGE_FA, e)
            }
            cachedKey = key
            return key
        }
    }

    private fun loadOrCreateAndroidKeyStoreKey(): SecretKey {
        val ks = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        val existing = ks.getKey(keyAlias, null) as? SecretKey
        if (existing != null) return existing
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        val spec = KeyGenParameterSpec.Builder(
            keyAlias,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        gen.init(spec)
        return gen.generateKey()
    }

    companion object {
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val DEFAULT_KEY_ALIAS = "charmyar_pii_aes_gcm_v1"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val GCM_TAG_BITS = 128
        const val PREFIX = "pii_enc_v1:"
        const val MANAGER_ERROR_MESSAGE_FA = "ذخیره‌ی امن ممکن نشد"
        const val UNREADABLE_LABEL_FA = "غیرقابل خواندن"

        /** Generates an ephemeral AES-256 key strictly for explicit injection in JVM unit tests. */
        fun generateJvmTestKey(): SecretKey {
            val bytes = ByteArray(32).also { SecureRandom().nextBytes(it) }
            return SecretKeySpec(bytes, "AES")
        }

        /** Creates a [PiiEncryptor] backed by an explicitly injected ephemeral key for JVM unit tests only. */
        fun forJvmTest(
            key: SecretKey = generateJvmTestKey(),
            keyAlias: String = DEFAULT_KEY_ALIAS
        ): PiiEncryptor = PiiEncryptor(
            keyAlias = keyAlias,
            jvmTestKey = key,
            isReleaseBuild = false
        )

        /** Simulates release-build enforcement (Keystore-only, rejecting any temporary test key) in unit tests. */
        internal fun forReleaseTest(
            keyAlias: String = DEFAULT_KEY_ALIAS,
            jvmTestKey: SecretKey? = null
        ): PiiEncryptor = PiiEncryptor(
            keyAlias = keyAlias,
            jvmTestKey = jvmTestKey,
            isReleaseBuild = true
        )
    }
}
