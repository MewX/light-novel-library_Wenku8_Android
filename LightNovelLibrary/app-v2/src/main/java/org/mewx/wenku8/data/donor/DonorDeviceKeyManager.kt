package org.mewx.wenku8.data.donor

import android.annotation.SuppressLint
import android.content.Context
import android.os.Build
import android.provider.Settings
import java.io.File
import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.SecureRandom
import java.security.Signature
import java.security.spec.ECGenParameterSpec
import java.security.spec.PKCS8EncodedKeySpec
import java.security.spec.X509EncodedKeySpec
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Provides a persistent per-device ECDSA P-256 identity key used to bind verified leases to this
 * installation and sign Proof-of-Possession challenges.
 */
interface DonorDeviceKeyProvider {
    fun getPublicKeySpkiBytes(): ByteArray
    fun getPublicKeySpkiBase64Url(): String = DonorCryptoCodec.base64UrlEncode(getPublicKeySpkiBytes())
    fun getDeviceFingerprintHex(): String = DonorCryptoCodec.sha256Hex(getPublicKeySpkiBytes())
    fun signProofOfPossessionP1363(messageUtf8: ByteArray): ByteArray

    /**
     * Audits any pre-existing key file on disk without generating a new key. If a foreign-device
     * copy or tampered key file is detected, deletes it immediately and returns `true`.
     */
    fun purgeForeignKeyIfPresent(): Boolean = false
}

/**
 * Per-device ECDSA P-256 key manager stored in an app-private `0600` file (`filesDir/donor_device.key`),
 * sealed with AES-256-GCM using a strictly local key derived from OTA-stable device characteristics
 * (`ANDROID_ID`, package name, and static hardware identifiers).
 *
 * Design properties:
 * - **Zero Android Keystore / TEE dependency**: avoids OEM Keymaster quirks, broken TEE HALs on
 *   unlocked/E-Ink devices, and ROM OTA Keystore wipes.
 * - **100% local device binding**: device attributes are hashed locally to derive the AES-256-GCM
 *   unsealing key and are never transmitted or persisted in plaintext.
 * - **Automatic clone / copy detection**: if `donor_device.key` (alone or together with
 *   `donor_entitlement.json`) is copied to another device or tampered with on disk, AES-256-GCM
 *   authentication immediately fails, the foreign file is deleted and replaced with a fresh keypair
 *   for this device, and any copied entitlement lease fails fingerprint verification and is wiped.
 */
class AndroidDonorDeviceKeyManager(
    private val filesDir: File,
    private val deviceBindingMaterialProvider: () -> String,
    private val random: SecureRandom = SecureRandom(),
) : DonorDeviceKeyProvider {

    private val lock = Any()
    @Volatile
    private var cachedKeyPair: KeyPair? = null

    override fun getPublicKeySpkiBytes(): ByteArray = synchronized(lock) {
        loadOrCreateSealedKeyPair().public.encoded
    }

    override fun signProofOfPossessionP1363(messageUtf8: ByteArray): ByteArray = synchronized(lock) {
        val pair = loadOrCreateSealedKeyPair()
        val derSig = Signature.getInstance("SHA256withECDSA").apply {
            initSign(pair.private)
            update(messageUtf8)
        }.sign()
        DonorCryptoCodec.derToP1363(derSig)
            ?: throw IllegalStateException("Failed to encode ECDSA P-256 signature")
    }

    override fun purgeForeignKeyIfPresent(): Boolean = synchronized(lock) {
        cleanupLegacyKeyFile()
        val keyFile = File(filesDir, KEY_FILE_NAME)
        if (!keyFile.isFile) return false
        val bindingKey = deriveLocalBindingKey(deviceBindingMaterialProvider())
        try {
            val unsealed = runCatching { readAndUnsealKeyPair(keyFile, bindingKey) }.getOrNull()
            if (unsealed != null) {
                cachedKeyPair = unsealed
                return false
            }
            cachedKeyPair = null
            keyFile.delete()
            return true
        } finally {
            bindingKey.fill(0)
        }
    }

    private fun loadOrCreateSealedKeyPair(): KeyPair {
        cachedKeyPair?.let { return it }
        cleanupLegacyKeyFile()
        val bindingKey = deriveLocalBindingKey(deviceBindingMaterialProvider())
        val keyFile = File(filesDir, KEY_FILE_NAME)
        try {
            if (keyFile.isFile && keyFile.length() > 0L) {
                val unsealed = runCatching { readAndUnsealKeyPair(keyFile, bindingKey) }.getOrNull()
                if (unsealed != null) {
                    cachedKeyPair = unsealed
                    return unsealed
                }
                // Foreign-device copy, tampered content, or corrupt file: delete immediately.
                keyFile.delete()
            }
            val generated = generateP256KeyPair()
            writeSealedKeyPairAtomically(keyFile, generated, bindingKey)
            cachedKeyPair = generated
            return generated
        } finally {
            bindingKey.fill(0)
        }
    }

    private fun cleanupLegacyKeyFile() {
        val legacy = File(filesDir, LEGACY_FALLBACK_KEY_FILE_NAME)
        if (legacy.exists()) {
            runCatching { legacy.delete() }
        }
    }

    private fun generateP256KeyPair(): KeyPair {
        val kpg = KeyPairGenerator.getInstance("EC")
        kpg.initialize(ECGenParameterSpec("secp256r1"), random)
        return kpg.generateKeyPair()
    }

    private fun readAndUnsealKeyPair(file: File, bindingKey: ByteArray): KeyPair {
        val lines = file.readText(Charsets.UTF_8).trim().lines()
        require(lines.size == 4 && lines[0] == KEY_FILE_VERSION) { "Unsupported device key file format" }
        val iv = DonorCryptoCodec.base64DecodeFlexible(lines[1])
            ?: throw IllegalArgumentException("Invalid IV encoding")
        require(iv.size == GCM_IV_BYTES) { "Invalid IV length" }
        val ciphertext = DonorCryptoCodec.base64DecodeFlexible(lines[2])
            ?: throw IllegalArgumentException("Invalid ciphertext encoding")
        val pubBytes = DonorCryptoCodec.base64DecodeFlexible(lines[3])
            ?: throw IllegalArgumentException("Invalid public key encoding")

        val aad = buildAad(pubBytes)
        val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
        cipher.init(
            Cipher.DECRYPT_MODE,
            SecretKeySpec(bindingKey, "AES"),
            GCMParameterSpec(GCM_TAG_BITS, iv),
        )
        cipher.updateAAD(aad)
        val privBytes = cipher.doFinal(ciphertext)
        try {
            val kf = KeyFactory.getInstance("EC")
            val priv = kf.generatePrivate(PKCS8EncodedKeySpec(privBytes))
            val pub = kf.generatePublic(X509EncodedKeySpec(pubBytes))
            return KeyPair(pub, priv)
        } finally {
            privBytes.fill(0)
        }
    }

    private fun writeSealedKeyPairAtomically(file: File, pair: KeyPair, bindingKey: ByteArray) {
        filesDir.mkdirs()
        val pubBytes = pair.public.encoded
        val privBytes = pair.private.encoded
        val iv = ByteArray(GCM_IV_BYTES).also { random.nextBytes(it) }
        val ciphertext = try {
            val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
            cipher.init(
                Cipher.ENCRYPT_MODE,
                SecretKeySpec(bindingKey, "AES"),
                GCMParameterSpec(GCM_TAG_BITS, iv),
            )
            cipher.updateAAD(buildAad(pubBytes))
            cipher.doFinal(privBytes)
        } finally {
            privBytes.fill(0)
        }

        val payload = buildString {
            append(KEY_FILE_VERSION).append('\n')
            append(DonorCryptoCodec.base64UrlEncode(iv)).append('\n')
            append(DonorCryptoCodec.base64UrlEncode(ciphertext)).append('\n')
            append(DonorCryptoCodec.base64UrlEncode(pubBytes)).append('\n')
        }
        val tmp = File(filesDir, "$KEY_FILE_NAME.tmp")
        tmp.writeText(payload, Charsets.UTF_8)
        tmp.setReadable(false, false)
        tmp.setReadable(true, true)
        tmp.setWritable(false, false)
        tmp.setWritable(true, true)
        if (!tmp.renameTo(file)) {
            file.delete()
            check(tmp.renameTo(file)) { "Unable to persist device key" }
        }
    }

    private fun deriveLocalBindingKey(deviceMaterial: String): ByteArray {
        val digest = MessageDigest.getInstance("SHA-256")
        digest.update(BINDING_KDF_DOMAIN)
        digest.update(deviceMaterial.toByteArray(Charsets.UTF_8))
        return digest.digest()
    }

    private fun buildAad(pubSpkiBytes: ByteArray): ByteArray {
        val out = ByteArray(AAD_PREFIX.size + pubSpkiBytes.size)
        System.arraycopy(AAD_PREFIX, 0, out, 0, AAD_PREFIX.size)
        System.arraycopy(pubSpkiBytes, 0, out, AAD_PREFIX.size, pubSpkiBytes.size)
        return out
    }

    companion object {
        const val KEY_FILE_NAME: String = "donor_device.key"
        const val LEGACY_FALLBACK_KEY_FILE_NAME: String = "donor_device_fallback.key"
        private const val KEY_FILE_VERSION: String = "v2"
        private const val AES_GCM_TRANSFORMATION: String = "AES/GCM/NoPadding"
        private const val GCM_IV_BYTES: Int = 12
        private const val GCM_TAG_BITS: Int = 128
        private val BINDING_KDF_DOMAIN: ByteArray =
            "wk8-donor-device-bind-v2|".toByteArray(Charsets.UTF_8)
        private val AAD_PREFIX: ByteArray =
            "wk8-donor-key-v2|".toByteArray(Charsets.UTF_8)

        fun create(context: Context): AndroidDonorDeviceKeyManager {
            val appContext = context.applicationContext
            return AndroidDonorDeviceKeyManager(
                filesDir = appContext.filesDir,
                deviceBindingMaterialProvider = { readLocalDeviceBindingMaterial(appContext) },
            )
        }

        /**
         * Collects strictly local, permission-free, OS-OTA-stable device characteristics to seal
         * `donor_device.key` to this physical installation. Excludes OS version / build fingerprint
         * so system OTA upgrades do not invalidate local verification. Never leaves the device.
         */
        @SuppressLint("HardwareIds")
        internal fun readLocalDeviceBindingMaterial(context: Context): String {
            val androidId = runCatching {
                Settings.Secure.getString(context.contentResolver, Settings.Secure.ANDROID_ID)
            }.getOrNull().orEmpty().trim()
            val pkg = runCatching { context.packageName }.getOrNull().orEmpty().trim()
            val brand = runCatching { Build.BRAND }.getOrNull().orEmpty().trim()
            val manufacturer = runCatching { Build.MANUFACTURER }.getOrNull().orEmpty().trim()
            val model = runCatching { Build.MODEL }.getOrNull().orEmpty().trim()
            val device = runCatching { Build.DEVICE }.getOrNull().orEmpty().trim()
            val hardware = runCatching { Build.HARDWARE }.getOrNull().orEmpty().trim()
            val board = runCatching { Build.BOARD }.getOrNull().orEmpty().trim()
            return listOf(androidId, pkg, brand, manufacturer, model, device, hardware, board)
                .joinToString(separator = "|")
        }
    }
}

/**
 * Pure-JVM in-memory ECDSA P-256 key provider for unit and Robolectric tests.
 */
class InMemoryDonorDeviceKeyProvider(
    private val keyPair: KeyPair = generateEphemeralP256Pair(),
) : DonorDeviceKeyProvider {
    override fun getPublicKeySpkiBytes(): ByteArray = keyPair.public.encoded

    override fun signProofOfPossessionP1363(messageUtf8: ByteArray): ByteArray {
        val der = Signature.getInstance("SHA256withECDSA").apply {
            initSign(keyPair.private)
            update(messageUtf8)
        }.sign()
        return DonorCryptoCodec.derToP1363(der)
            ?: throw IllegalStateException("Failed to encode ECDSA P-256 signature")
    }

    companion object {
        fun generateEphemeralP256Pair(): KeyPair {
            val kpg = KeyPairGenerator.getInstance("EC")
            kpg.initialize(ECGenParameterSpec("secp256r1"))
            return kpg.generateKeyPair()
        }
    }
}
