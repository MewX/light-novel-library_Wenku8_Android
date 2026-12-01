package org.mewx.wenku8.data.donor

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.io.File
import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.PrivateKey
import java.security.PublicKey
import java.security.Signature
import java.security.spec.ECGenParameterSpec
import java.security.spec.PKCS8EncodedKeySpec
import java.security.spec.X509EncodedKeySpec

/**
 * Provides a persistent per-device ECDSA P-256 identity key used to bind verified leases to this
 * installation and sign Proof-of-Possession challenges.
 */
interface DonorDeviceKeyProvider {
    fun getPublicKeySpkiBytes(): ByteArray
    fun getPublicKeySpkiBase64Url(): String = DonorCryptoCodec.base64UrlEncode(getPublicKeySpkiBytes())
    fun getDeviceFingerprintHex(): String = DonorCryptoCodec.sha256Hex(getPublicKeySpkiBytes())
    fun signProofOfPossessionP1363(messageUtf8: ByteArray): ByteArray
}

/**
 * Per-device ECDSA P-256 key manager backed by Android Keystore (`wk8_donor_device_key_v1`),
 * automatically falling back to an app-private file (`filesDir/donor_device_fallback.key`) on
 * devices or host-JVM environments where Android Keystore is unavailable.
 */
class AndroidDonorDeviceKeyManager(
    private val filesDir: File,
    private val keyAlias: String = KEYSTORE_ALIAS,
) : DonorDeviceKeyProvider {

    private val lock = Any()
    @Volatile
    private var cachedFallbackPair: KeyPair? = null

    override fun getPublicKeySpkiBytes(): ByteArray = synchronized(lock) {
        loadOrCreateAndroidKeystorePublicKey()?.encoded
            ?: loadOrCreateSoftwareFallbackPair().public.encoded
    }

    override fun signProofOfPossessionP1363(messageUtf8: ByteArray): ByteArray = synchronized(lock) {
        val privateKey = loadOrCreateAndroidKeystorePrivateKey()
            ?: loadOrCreateSoftwareFallbackPair().private
        val derSig = Signature.getInstance("SHA256withECDSA").apply {
            initSign(privateKey)
            update(messageUtf8)
        }.sign()
        DonorCryptoCodec.derToP1363(derSig)
            ?: throw IllegalStateException("Failed to encode ECDSA P-256 signature")
    }

    private fun loadOrCreateAndroidKeystorePublicKey(): PublicKey? {
        return runCatching {
            val ks = KeyStore.getInstance(ANDROID_KEYSTORE_PROVIDER).apply { load(null) }
            val existing = ks.getCertificate(keyAlias)?.publicKey
            if (existing != null) return existing
            generateAndroidKeystorePair().public
        }.getOrNull()
    }

    private fun loadOrCreateAndroidKeystorePrivateKey(): PrivateKey? {
        return runCatching {
            val ks = KeyStore.getInstance(ANDROID_KEYSTORE_PROVIDER).apply { load(null) }
            val existing = ks.getKey(keyAlias, null) as? PrivateKey
            if (existing != null) return existing
            generateAndroidKeystorePair().private
        }.getOrNull()
    }

    private fun generateAndroidKeystorePair(): KeyPair {
        val kpg = KeyPairGenerator.getInstance(
            KeyProperties.KEY_ALGORITHM_EC,
            ANDROID_KEYSTORE_PROVIDER,
        )
        val spec = KeyGenParameterSpec.Builder(
            keyAlias,
            KeyProperties.PURPOSE_SIGN,
        )
            .setAlgorithmParameterSpec(ECGenParameterSpec("secp256r1"))
            .setDigests(KeyProperties.DIGEST_SHA256)
            .build()
        kpg.initialize(spec)
        return kpg.generateKeyPair()
    }

    private fun loadOrCreateSoftwareFallbackPair(): KeyPair {
        cachedFallbackPair?.let { return it }
        val keyFile = File(filesDir, FALLBACK_KEY_FILE_NAME)
        if (keyFile.isFile && keyFile.length() > 0L) {
            val parsed = runCatching { readSoftwarePair(keyFile) }.getOrNull()
            if (parsed != null) {
                cachedFallbackPair = parsed
                return parsed
            }
        }
        val kpg = KeyPairGenerator.getInstance("EC")
        kpg.initialize(ECGenParameterSpec("secp256r1"))
        val generated = kpg.generateKeyPair()
        writeSoftwarePairAtomically(keyFile, generated)
        cachedFallbackPair = generated
        return generated
    }

    private fun readSoftwarePair(file: File): KeyPair {
        val lines = file.readText(Charsets.UTF_8).trim().lines()
        require(lines.size >= 2) { "Corrupt fallback device key file" }
        val privBytes = DonorCryptoCodec.base64DecodeFlexible(lines[0])
            ?: throw IllegalArgumentException("Invalid private key encoding")
        val pubBytes = DonorCryptoCodec.base64DecodeFlexible(lines[1])
            ?: throw IllegalArgumentException("Invalid public key encoding")
        val kf = KeyFactory.getInstance("EC")
        val priv = kf.generatePrivate(PKCS8EncodedKeySpec(privBytes))
        val pub = kf.generatePublic(X509EncodedKeySpec(pubBytes))
        return KeyPair(pub, priv)
    }

    private fun writeSoftwarePairAtomically(file: File, pair: KeyPair) {
        filesDir.mkdirs()
        val payload = buildString {
            append(DonorCryptoCodec.base64UrlEncode(pair.private.encoded))
            append('\n')
            append(DonorCryptoCodec.base64UrlEncode(pair.public.encoded))
            append('\n')
        }
        val tmp = File(filesDir, "$FALLBACK_KEY_FILE_NAME.tmp")
        tmp.writeText(payload, Charsets.UTF_8)
        tmp.setReadable(false, false)
        tmp.setReadable(true, true)
        tmp.setWritable(false, false)
        tmp.setWritable(true, true)
        if (!tmp.renameTo(file)) {
            file.delete()
            check(tmp.renameTo(file)) { "Unable to persist fallback device key" }
        }
    }

    companion object {
        const val ANDROID_KEYSTORE_PROVIDER: String = "AndroidKeyStore"
        const val KEYSTORE_ALIAS: String = "wk8_donor_device_key_v1"
        const val FALLBACK_KEY_FILE_NAME: String = "donor_device_fallback.key"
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
