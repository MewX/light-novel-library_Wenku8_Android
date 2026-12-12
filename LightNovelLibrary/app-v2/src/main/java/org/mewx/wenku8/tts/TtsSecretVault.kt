package org.mewx.wenku8.tts

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import java.util.concurrent.ConcurrentHashMap
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Isolated credential storage contract for user-supplied BYOK / self-hosted TTS keys (`#201`).
 *
 * Security invariants:
 * - Secrets MUST NEVER be persisted in Preferences DataStore, Room, `.wk8backup.zip`,
 *   network diagnostics, or analytics events.
 * - Backing SharedPreferences (`wenku8_tts_secrets_v1.xml`) is excluded from Android Auto Backup
 *   and Device-to-Device transfer via `backup_rules.xml` & `data_extraction_rules.xml`.
 */
interface TtsSecretStore {
    fun getSecret(key: String): String

    fun putSecret(key: String, value: String)

    fun hasSecret(key: String): Boolean = getSecret(key).isNotBlank()

    fun clearSecret(key: String)

    fun clearAll()

    companion object {
        const val KEY_OPENAI_API_KEY = "openai_api_key"
        const val KEY_AZURE_SUBSCRIPTION_KEY = "azure_subscription_key"
        const val KEY_LEGADO_AUTH_HEADER = "legado_auth_header"
    }
}

/** Deterministic, zero-disk-I/O store used in JVM / Robolectric unit tests. */
class InMemoryTtsSecretStore(
    initialSecrets: Map<String, String> = emptyMap(),
) : TtsSecretStore {
    private val map = ConcurrentHashMap<String, String>().apply {
        initialSecrets.forEach { (k, v) ->
            if (v.isNotBlank()) put(k, v.trim())
        }
    }

    override fun getSecret(key: String): String = map[key].orEmpty()

    override fun putSecret(key: String, value: String) {
        val trimmed = value.trim()
        if (trimmed.isEmpty()) {
            map.remove(key)
        } else {
            map[key] = trimmed
        }
    }

    override fun clearSecret(key: String) {
        map.remove(key)
    }

    override fun clearAll() {
        map.clear()
    }
}

/**
 * Android Keystore (`AES/GCM/NoPadding`, 256-bit) encrypted secret vault for TTS API credentials.
 *
 * When running on a real Android device (API 24+), every secret is encrypted with a hardware-backed
 * or TEE-bound AES-GCM key and stored as `v1:<Base64(iv12 || ciphertext+tag)>` in a private
 * SharedPreferences file excluded from cloud backup & D2D transfer.
 *
 * If the AndroidKeyStore provider is unavailable (for example in JVM / Robolectric test sandboxes),
 * secrets stay strictly in volatile process memory and are NEVER written to disk in plaintext.
 */
class AndroidKeystoreTtsSecretVault(
    context: Context,
) : TtsSecretStore {

    private val appContext = context.applicationContext
    private val prefs by lazy {
        appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    }
    private val memoryFallback = ConcurrentHashMap<String, String>()
    private val lock = Any()

    override fun getSecret(key: String): String = synchronized(lock) {
        memoryFallback[key]?.let { return it }
        val encoded = prefs.getString(key, null).orEmpty()
        if (encoded.isBlank() || !encoded.startsWith(CIPHER_PREFIX)) {
            return ""
        }
        val secretKey = loadOrCreateKeystoreKeyOrNull() ?: return ""
        return runCatching {
            val raw = Base64.decode(encoded.removePrefix(CIPHER_PREFIX), Base64.NO_WRAP)
            if (raw.size <= GCM_IV_LENGTH_BYTES) {
                prefs.edit().remove(key).apply()
                return ""
            }
            val iv = raw.copyOfRange(0, GCM_IV_LENGTH_BYTES)
            val ciphertext = raw.copyOfRange(GCM_IV_LENGTH_BYTES, raw.size)
            val cipher = Cipher.getInstance(CIPHER_TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, secretKey, GCMParameterSpec(GCM_TAG_LENGTH_BITS, iv))
            String(cipher.doFinal(ciphertext), Charsets.UTF_8)
        }.getOrElse {
            // Corrupted entry or wiped Keystore after OS credential reset — discard safely.
            prefs.edit().remove(key).apply()
            ""
        }
    }

    override fun putSecret(key: String, value: String) {
        synchronized(lock) {
            val trimmed = value.trim()
            if (trimmed.isEmpty()) {
                clearSecret(key)
                return
            }
            val secretKey = loadOrCreateKeystoreKeyOrNull()
            if (secretKey == null) {
                // Never persist plaintext to disk when AndroidKeyStore is absent (e.g., Robolectric).
                memoryFallback[key] = trimmed
                return
            }
            runCatching {
                val cipher = Cipher.getInstance(CIPHER_TRANSFORMATION)
                cipher.init(Cipher.ENCRYPT_MODE, secretKey)
                val iv = cipher.iv
                val encrypted = cipher.doFinal(trimmed.toByteArray(Charsets.UTF_8))
                val combined = ByteArray(iv.size + encrypted.size)
                System.arraycopy(iv, 0, combined, 0, iv.size)
                System.arraycopy(encrypted, 0, combined, iv.size, encrypted.size)
                val encoded = CIPHER_PREFIX + Base64.encodeToString(combined, Base64.NO_WRAP)
                prefs.edit().putString(key, encoded).apply()
                memoryFallback.remove(key)
            }.onFailure {
                memoryFallback[key] = trimmed
            }
        }
    }

    override fun clearSecret(key: String) {
        synchronized(lock) {
            memoryFallback.remove(key)
            prefs.edit().remove(key).apply()
        }
    }

    override fun clearAll() {
        synchronized(lock) {
            memoryFallback.clear()
            prefs.edit().clear().apply()
        }
    }

    private fun loadOrCreateKeystoreKeyOrNull(): SecretKey? = runCatching {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        (keyStore.getKey(KEY_ALIAS, null) as? SecretKey) ?: run {
            val generator = KeyGenerator.getInstance(
                KeyProperties.KEY_ALGORITHM_AES,
                ANDROID_KEYSTORE,
            )
            val spec = KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
            generator.init(spec)
            generator.generateKey()
        }
    }.getOrNull()

    companion object {
        const val PREFS_NAME = "wenku8_tts_secrets_v1"
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val KEY_ALIAS = "wenku8_tts_secret_vault_aes_gcm_v1"
        private const val CIPHER_TRANSFORMATION = "AES/GCM/NoPadding"
        private const val CIPHER_PREFIX = "v1:"
        private const val GCM_IV_LENGTH_BYTES = 12
        private const val GCM_TAG_LENGTH_BITS = 128
    }
}
