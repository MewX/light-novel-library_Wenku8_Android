package org.mewx.wenku8.data.donor

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.ByteArrayOutputStream
import java.security.KeyFactory
import java.security.MessageDigest
import java.security.PublicKey
import java.security.Signature
import java.security.spec.X509EncodedKeySpec

/**
 * Verified claims embedded inside a signed `WK8-DONOR-1` offline lease token.
 */
@Serializable
data class DonorTokenPayload(
    @SerialName("v") val version: Int,
    @SerialName("did") val donorId: Long,
    @SerialName("em") val maskedEmail: String,
    @SerialName("srv") val serverCount: Int,
    @SerialName("act") val activeDevices: Int,
    @SerialName("max") val maxDevices: Int,
    @SerialName("inst") val deviceFingerprintHex: String,
    @SerialName("iat") val issuedAtMs: Long,
    @SerialName("exp") val expiresAtMs: Long,
)

/**
 * Typed result of offline `WK8-DONOR-1` signature, schema, device-binding, and lease verification.
 */
sealed interface DonorTokenVerifyResult {
    data class Valid(
        val keyId: String,
        val payload: DonorTokenPayload,
    ) : DonorTokenVerifyResult

    data class Invalid(val reason: String) : DonorTokenVerifyResult
}

/**
 * Pure JVM / JCA offline verifier for `WK8-DONOR-1` ECDSA P-256 lease tokens.
 *
 * Signature wire format is 64-byte IEEE P1363 `(r || s)` converted into ASN.1 DER for JCA
 * `SHA256withECDSA`, supporting Android API 24+ and standard host JVM 17 identically without
 * Android framework dependencies.
 */
class DonorTokenVerifier(
    private val publicKeysByKid: Map<String, PublicKey>,
) {
    fun verify(
        token: String,
        expectedDeviceFingerprintHex: String,
        currentEpochMs: Long,
        highWaterMarkEpochMs: Long = 0L,
    ): DonorTokenVerifyResult {
        val parts = token.split('.')
        if (parts.size != 4 || parts[0] != TOKEN_PREFIX) {
            return DonorTokenVerifyResult.Invalid("malformed_format")
        }
        val kid = parts[1]
        val payloadB64Url = parts[2]
        val sigB64Url = parts[3]

        if (!KID_REGEX.matches(kid)) {
            return DonorTokenVerifyResult.Invalid("invalid_kid")
        }
        val publicKey = publicKeysByKid[kid]
            ?: return DonorTokenVerifyResult.Invalid("unknown_kid")

        val payloadBytes = DonorCryptoCodec.base64UrlDecodeStrict(payloadB64Url)
            ?: return DonorTokenVerifyResult.Invalid("invalid_encoding")
        val sigP1363 = DonorCryptoCodec.base64UrlDecodeStrict(sigB64Url)
            ?: return DonorTokenVerifyResult.Invalid("invalid_encoding")
        if (sigP1363.size != ECDSA_P256_P1363_SIG_BYTES) {
            return DonorTokenVerifyResult.Invalid("invalid_encoding")
        }

        val derSig = DonorCryptoCodec.p1363ToDer(sigP1363)
            ?: return DonorTokenVerifyResult.Invalid("bad_signature")

        val signingInput = "$TOKEN_DOMAIN_SEPARATOR|$kid|$payloadB64Url".toByteArray(Charsets.UTF_8)
        val signatureValid = runCatching {
            Signature.getInstance("SHA256withECDSA").apply {
                initVerify(publicKey)
                update(signingInput)
            }.verify(derSig)
        }.getOrDefault(false)
        if (!signatureValid) {
            return DonorTokenVerifyResult.Invalid("bad_signature")
        }

        val payload = runCatching {
            val jsonText = payloadBytes.toString(Charsets.UTF_8)
            JSON.decodeFromString(DonorTokenPayload.serializer(), jsonText)
        }.getOrNull() ?: return DonorTokenVerifyResult.Invalid("invalid_payload_json")

        if (!isValidSchema(payload)) {
            return DonorTokenVerifyResult.Invalid("invalid_payload_schema")
        }
        if (!payload.deviceFingerprintHex.equals(expectedDeviceFingerprintHex, ignoreCase = false)) {
            return DonorTokenVerifyResult.Invalid("device_mismatch")
        }

        val effectiveNowMs = maxOf(currentEpochMs, highWaterMarkEpochMs)
        if (effectiveNowMs > payload.expiresAtMs) {
            return DonorTokenVerifyResult.Invalid("lease_expired")
        }
        return DonorTokenVerifyResult.Valid(keyId = kid, payload = payload)
    }

    private fun isValidSchema(p: DonorTokenPayload): Boolean {
        return p.version == 1 &&
            p.donorId > 0L &&
            p.maskedEmail.isNotEmpty() &&
            p.maskedEmail.length <= 256 &&
            p.serverCount >= 0 &&
            p.activeDevices >= 1 &&
            p.maxDevices >= 1 &&
            HEX64_REGEX.matches(p.deviceFingerprintHex) &&
            p.issuedAtMs > 0L &&
            p.expiresAtMs > p.issuedAtMs
    }

    companion object {
        const val TOKEN_PREFIX: String = "wk8d1"
        const val TOKEN_DOMAIN_SEPARATOR: String = "wk8-donor-token-v1"
        const val ECDSA_P256_P1363_SIG_BYTES: Int = 64
        const val PRODUCTION_KEY_ID_K1: String = "k1"

        /**
         * Read-only ECDSA P-256 verification public key (`kid = "k1"`, SPKI DER Base64).
         */
        const val PRODUCTION_PUBLIC_KEY_K1_SPKI_BASE64: String =
            "MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAElGiVSWMz2gv7213G7thwss2BioWdsDdD/sMxPeEw5pa4azCVLms6KQxXeMxP13q0H33KgCHBgiSKHF2U6neGuA=="

        private val KID_REGEX = Regex("^[A-Za-z0-9_-]{1,16}$")
        private val HEX64_REGEX = Regex("^[0-9a-f]{64}$")
        private val JSON = Json { ignoreUnknownKeys = false }

        fun fromSpkiBase64Map(spkiBase64ByKid: Map<String, String>): DonorTokenVerifier {
            val keys = buildMap<String, PublicKey> {
                val kf = KeyFactory.getInstance("EC")
                for ((kid, spkiB64) in spkiBase64ByKid) {
                    val der = DonorCryptoCodec.base64DecodeFlexible(spkiB64)
                        ?: throw IllegalArgumentException("Invalid SPKI Base64 for kid=$kid")
                    put(kid, kf.generatePublic(X509EncodedKeySpec(der)))
                }
            }
            return DonorTokenVerifier(keys)
        }

        fun production(): DonorTokenVerifier {
            return fromSpkiBase64Map(
                mapOf(PRODUCTION_KEY_ID_K1 to PRODUCTION_PUBLIC_KEY_K1_SPKI_BASE64),
            )
        }
    }
}

/**
 * Pure-Kotlin RFC 4648 Base64/Base64URL, hex, SHA-256, and ECDSA P-256 P1363 <-> ASN.1 DER codecs
 * compatible with Android API 24+ and standard JVM without API-level guards.
 */
object DonorCryptoCodec {
    private const val B64URL_ALPHABET =
        "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_"
    private val B64_DECODE_TABLE = IntArray(128) { -1 }.apply {
        for (i in 0 until 26) {
            this['A'.code + i] = i
            this['a'.code + i] = 26 + i
        }
        for (i in 0 until 10) {
            this['0'.code + i] = 52 + i
        }
        this['+'.code] = 62
        this['-'.code] = 62
        this['/'.code] = 63
        this['_'.code] = 63
    }
    private const val HEX_CHARS = "0123456789abcdef"

    fun sha256Hex(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        return bytesToHex(digest)
    }

    fun bytesToHex(bytes: ByteArray): String {
        val out = CharArray(bytes.size * 2)
        for (i in bytes.indices) {
            val v = bytes[i].toInt() and 0xFF
            out[i * 2] = HEX_CHARS[v ushr 4]
            out[i * 2 + 1] = HEX_CHARS[v and 0x0F]
        }
        return String(out)
    }

    fun base64UrlEncode(bytes: ByteArray): String {
        if (bytes.isEmpty()) return ""
        val sb = StringBuilder((bytes.size * 4 + 2) / 3)
        var i = 0
        while (i < bytes.size) {
            val b0 = bytes[i].toInt() and 0xFF
            val remaining = bytes.size - i
            if (remaining >= 3) {
                val b1 = bytes[i + 1].toInt() and 0xFF
                val b2 = bytes[i + 2].toInt() and 0xFF
                val n = (b0 shl 16) or (b1 shl 8) or b2
                sb.append(B64URL_ALPHABET[(n ushr 18) and 0x3F])
                sb.append(B64URL_ALPHABET[(n ushr 12) and 0x3F])
                sb.append(B64URL_ALPHABET[(n ushr 6) and 0x3F])
                sb.append(B64URL_ALPHABET[n and 0x3F])
                i += 3
            } else if (remaining == 2) {
                val b1 = bytes[i + 1].toInt() and 0xFF
                val n = (b0 shl 16) or (b1 shl 8)
                sb.append(B64URL_ALPHABET[(n ushr 18) and 0x3F])
                sb.append(B64URL_ALPHABET[(n ushr 12) and 0x3F])
                sb.append(B64URL_ALPHABET[(n ushr 6) and 0x3F])
                i += 2
            } else {
                val n = b0 shl 16
                sb.append(B64URL_ALPHABET[(n ushr 18) and 0x3F])
                sb.append(B64URL_ALPHABET[(n ushr 12) and 0x3F])
                i += 1
            }
        }
        return sb.toString()
    }

    /**
     * Strictly decodes unpadded canonical Base64URL (rejecting `+`, `/`, `=`, and non-zero trailing bits).
     */
    fun base64UrlDecodeStrict(input: String): ByteArray? {
        if (input.isEmpty() || input.length % 4 == 1) return null
        for (ch in input) {
            val code = ch.code
            val valid = (code in 'A'.code..'Z'.code) ||
                (code in 'a'.code..'z'.code) ||
                (code in '0'.code..'9'.code) ||
                ch == '-' || ch == '_'
            if (!valid) return null
        }
        val decoded = decodeUnpaddedCore(input) ?: return null
        return if (base64UrlEncode(decoded) == input) decoded else null
    }

    /**
     * Decodes standard Base64 or Base64URL with optional `=` padding (used for SPKI key loading).
     */
    fun base64DecodeFlexible(input: String): ByteArray? {
        val trimmed = input.trim().trimEnd('=')
        if (trimmed.isEmpty() || trimmed.length % 4 == 1) return null
        return decodeUnpaddedCore(trimmed)
    }

    private fun decodeUnpaddedCore(clean: String): ByteArray? {
        val out = ByteArrayOutputStream((clean.length * 3) / 4)
        var i = 0
        while (i < clean.length) {
            val rem = clean.length - i
            val c0 = lookupB64(clean[i])
            val c1 = lookupB64(clean[i + 1])
            if (c0 < 0 || c1 < 0) return null
            if (rem >= 4) {
                val c2 = lookupB64(clean[i + 2])
                val c3 = lookupB64(clean[i + 3])
                if (c2 < 0 || c3 < 0) return null
                val n = (c0 shl 18) or (c1 shl 12) or (c2 shl 6) or c3
                out.write((n ushr 16) and 0xFF)
                out.write((n ushr 8) and 0xFF)
                out.write(n and 0xFF)
                i += 4
            } else if (rem == 3) {
                val c2 = lookupB64(clean[i + 2])
                if (c2 < 0) return null
                val n = (c0 shl 18) or (c1 shl 12) or (c2 shl 6)
                out.write((n ushr 16) and 0xFF)
                out.write((n ushr 8) and 0xFF)
                i += 3
            } else {
                val n = (c0 shl 18) or (c1 shl 12)
                out.write((n ushr 16) and 0xFF)
                i += 2
            }
        }
        return out.toByteArray()
    }

    private fun lookupB64(ch: Char): Int {
        val code = ch.code
        return if (code < 128) B64_DECODE_TABLE[code] else -1
    }

    /**
     * Converts a 64-byte IEEE P1363 ECDSA P-256 signature `(r || s)` into ASN.1 DER `SEQUENCE`.
     */
    fun p1363ToDer(sigP1363: ByteArray): ByteArray? {
        if (sigP1363.size != 64) return null
        val rInt = toDerUnsignedInteger(sigP1363, 0, 32)
        val sInt = toDerUnsignedInteger(sigP1363, 32, 32)
        val bodyLen = 2 + rInt.size + 2 + sInt.size
        val out = ByteArray(2 + bodyLen)
        var pos = 0
        out[pos++] = 0x30
        out[pos++] = bodyLen.toByte()
        out[pos++] = 0x02
        out[pos++] = rInt.size.toByte()
        System.arraycopy(rInt, 0, out, pos, rInt.size)
        pos += rInt.size
        out[pos++] = 0x02
        out[pos++] = sInt.size.toByte()
        System.arraycopy(sInt, 0, out, pos, sInt.size)
        return out
    }

    /**
     * Converts a JCA ASN.1 DER ECDSA P-256 signature into a fixed 64-byte IEEE P1363 `(r || s)`.
     */
    fun derToP1363(der: ByteArray): ByteArray? {
        if (der.size < 8 || der[0].toInt() != 0x30) return null
        var pos = 1
        val seqLenByte = der[pos++].toInt() and 0xFF
        val seqLen = if (seqLenByte < 0x80) {
            seqLenByte
        } else if (seqLenByte == 0x81 && pos < der.size) {
            der[pos++].toInt() and 0xFF
        } else {
            return null
        }
        if (pos + seqLen != der.size) return null

        if (pos + 2 > der.size || der[pos++].toInt() != 0x02) return null
        val rLen = der[pos++].toInt() and 0xFF
        if (rLen <= 0 || pos + rLen > der.size) return null
        val rStart = pos
        pos += rLen

        if (pos + 2 > der.size || der[pos++].toInt() != 0x02) return null
        val sLen = der[pos++].toInt() and 0xFF
        if (sLen <= 0 || pos + sLen != der.size) return null
        val sStart = pos

        val out = ByteArray(64)
        if (!copyDerIntTo32Bytes(der, rStart, rLen, out, 0)) return null
        if (!copyDerIntTo32Bytes(der, sStart, sLen, out, 32)) return null
        return out
    }

    private fun toDerUnsignedInteger(src: ByteArray, offset: Int, length: Int): ByteArray {
        var firstNonZero = offset
        val end = offset + length
        while (firstNonZero < end - 1 && src[firstNonZero].toInt() == 0) {
            firstNonZero++
        }
        val sigLen = end - firstNonZero
        val needsLeadingZero = (src[firstNonZero].toInt() and 0x80) != 0
        val out = ByteArray(sigLen + if (needsLeadingZero) 1 else 0)
        System.arraycopy(src, firstNonZero, out, if (needsLeadingZero) 1 else 0, sigLen)
        return out
    }

    private fun copyDerIntTo32Bytes(
        der: ByteArray,
        start: Int,
        len: Int,
        dst: ByteArray,
        dstOffset: Int,
    ): Boolean {
        var s = start
        var l = len
        if (l > 1 && der[s].toInt() == 0) {
            s++
            l--
        }
        if (l > 32) return false
        System.arraycopy(der, s, dst, dstOffset + (32 - l), l)
        return true
    }
}
