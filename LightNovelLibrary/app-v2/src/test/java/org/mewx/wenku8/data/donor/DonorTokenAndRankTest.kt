package org.mewx.wenku8.data.donor

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.Signature
import java.security.spec.ECGenParameterSpec
import java.security.spec.X509EncodedKeySpec

/**
 * Pure-JVM tests for `WK8-DONOR-1` ECDSA P-256 verification (including cross-platform golden
 * vectors), Base64URL/DER/P1363 codecs, base-3 badge rank decomposition, and flavor entry modes.
 */
class DonorTokenAndRankTest {

    @Test
    fun `production k1 public key loads cleanly and matches expected SHA-256 fingerprint`() {
        val spki = DonorCryptoCodec.base64DecodeFlexible(DonorTokenVerifier.PRODUCTION_PUBLIC_KEY_K1_SPKI_BASE64)
        assertNotNull(spki)
        assertEquals(
            "231aec1ae354fcf8d82ce34bcbb42e44467cc6adf50c0f8a91137933e9fe1c98",
            DonorCryptoCodec.sha256Hex(spki!!),
        )
        assertNotNull(DonorTokenVerifier.production())
    }

    @Test
    fun `verifies cross-platform golden WK8-DONOR-1 token and device PoP vectors`() {
        // Test-only ECDSA P-256 golden vectors verifying WebCrypto <-> Android JCA interoperability.
        val serverPubSpkiB64 =
            "MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAEwAHH/dE7l3D1d4f4lmByoutkLi1SLCGGiSmEwLdfxE1bVaHkPslgyZUYNDjxdRn4XraJf3CaLNrNV8yxDarW7w=="
        val devicePubSpkiB64Url =
            "MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAEPPQRXkU6syjsLaAT1JcVPjGZ9kUe07te4uSvYYu6luMylOpnPNPx6ctJAuMN0g6LhnBh68Mcy2Av4QliS_q59Q"
        val deviceFpHex =
            "055852c9bd546f1b877ed74049ebd2088f1307fecbe9cfa1304dfd744afcabae"
        val goldenToken =
            "wk8d1.test-k1.eyJ2IjoxLCJkaWQiOjQyLCJlbSI6InQqKipAZXhhbXBsZS5jb20iLCJzcnYiOjUsImFjdCI6MiwibWF4Ijo3LCJpbnN0IjoiMDU1ODUyYzliZDU0NmYxYjg3N2VkNzQwNDllYmQyMDg4ZjEzMDdmZWNiZTljZmExMzA0ZGZkNzQ0YWZjYWJhZSIsImlhdCI6MTc5NjEwMDAwMDAwMCwiZXhwIjoxNzk4NjkyMDAwMDAwfQ.lct3Ds_qEnDmZQR-fKlU1I2SRaq0yuGsLGVJrgMZUnbvJlxwqkeKOZM6v-WEu_gJOzA4KcFaRDB9S_mApkID6g"

        val verifier = DonorTokenVerifier.fromSpkiBase64Map(mapOf("test-k1" to serverPubSpkiB64))
        val result = verifier.verify(
            token = goldenToken,
            expectedDeviceFingerprintHex = deviceFpHex,
            currentEpochMs = 1_796_200_000_000L,
            highWaterMarkEpochMs = 1_796_150_000_000L,
        )
        assertTrue(result is DonorTokenVerifyResult.Valid)
        val valid = result as DonorTokenVerifyResult.Valid
        assertEquals("test-k1", valid.keyId)
        assertEquals(42L, valid.payload.donorId)
        assertEquals("t***@example.com", valid.payload.maskedEmail)
        assertEquals(5, valid.payload.serverCount)
        assertEquals(2, valid.payload.activeDevices)
        assertEquals(7, valid.payload.maxDevices)
        assertEquals(deviceFpHex, valid.payload.deviceFingerprintHex)

        // Verify device PoP golden vectors using p1363ToDer
        val deviceSpkiBytes = DonorCryptoCodec.base64UrlDecodeStrict(devicePubSpkiB64Url)!!
        assertEquals(deviceFpHex, DonorCryptoCodec.sha256Hex(deviceSpkiBytes))
        val devicePub = KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(deviceSpkiBytes))

        val activateSigDer = DonorCryptoCodec.p1363ToDer(
            DonorCryptoCodec.base64UrlDecodeStrict(
                "Cavzic76n0OpoddgL9uM4Z8h0b7l2w--CucUCt84UVNnzmuif54Kcw19i2JuHNYFWkakBqTyya3lU0buY_rJyA",
            )!!,
        )!!
        assertTrue(
            Signature.getInstance("SHA256withECDSA").apply {
                initVerify(devicePub)
                update("activate|tester@example.com|482910|1796100000000".toByteArray(Charsets.UTF_8))
            }.verify(activateSigDer),
        )

        val renewSigDer = DonorCryptoCodec.p1363ToDer(
            DonorCryptoCodec.base64UrlDecodeStrict(
                "ePZwizQuvvjVjbHTeMgs_IBSPeFwPOPN3IlRq57grrkQHxLahwaChSLZn3aSFDdWxC_x8bKva3nfG86sGsxIzw",
            )!!,
        )!!
        assertTrue(
            Signature.getInstance("SHA256withECDSA").apply {
                initVerify(devicePub)
                update(
                    "renew|42|$deviceFpHex|1796186400000|00112233445566778899aabbccddeeff".toByteArray(
                        Charsets.UTF_8,
                    ),
                )
            }.verify(renewSigDer),
        )
    }

    @Test
    fun `rejects tampered, mismatched-device, expired, clock-rolled-back, and malformed tokens`() {
        val kp = KeyPairGenerator.getInstance("EC").apply {
            initialize(ECGenParameterSpec("secp256r1"))
        }.generateKeyPair()
        val verifier = DonorTokenVerifier(mapOf("k1" to kp.public))
        val fp = "a".repeat(64)

        fun mint(json: String, kid: String = "k1"): String {
            val payloadB64 = DonorCryptoCodec.base64UrlEncode(json.toByteArray(Charsets.UTF_8))
            val input = "${DonorTokenVerifier.TOKEN_DOMAIN_SEPARATOR}|$kid|$payloadB64".toByteArray(Charsets.UTF_8)
            val derSig = Signature.getInstance("SHA256withECDSA").apply {
                initSign(kp.private)
                update(input)
            }.sign()
            val p1363 = DonorCryptoCodec.derToP1363(derSig)!!
            return "wk8d1.$kid.$payloadB64.${DonorCryptoCodec.base64UrlEncode(p1363)}"
        }

        val validJson =
            """{"v":1,"did":7,"em":"a***@b.com","srv":3,"act":1,"max":7,"inst":"$fp","iat":1000,"exp":5000}"""
        val validToken = mint(validJson)

        assertTrue(verifier.verify(validToken, fp, currentEpochMs = 2000L) is DonorTokenVerifyResult.Valid)

        // Device mismatch
        assertEquals(
            DonorTokenVerifyResult.Invalid("device_mismatch"),
            verifier.verify(validToken, "b".repeat(64), currentEpochMs = 2000L),
        )

        // Expired by wall clock
        assertEquals(
            DonorTokenVerifyResult.Invalid("lease_expired"),
            verifier.verify(validToken, fp, currentEpochMs = 5001L),
        )

        // Clock rollback defeated by monotonic high-water mark
        assertEquals(
            DonorTokenVerifyResult.Invalid("lease_expired"),
            verifier.verify(validToken, fp, currentEpochMs = 2000L, highWaterMarkEpochMs = 6000L),
        )

        // Tampered payload
        val parts = validToken.split('.')
        val tamperedPayload = DonorCryptoCodec.base64UrlEncode(
            validJson.replace("\"srv\":3", "\"srv\":99").toByteArray(Charsets.UTF_8),
        )
        assertEquals(
            DonorTokenVerifyResult.Invalid("bad_signature"),
            verifier.verify("wk8d1.k1.$tamperedPayload.${parts[3]}", fp, currentEpochMs = 2000L),
        )

        // Format / kid / encoding errors
        assertEquals(DonorTokenVerifyResult.Invalid("malformed_format"), verifier.verify("bad", fp, 2000L))
        assertEquals(DonorTokenVerifyResult.Invalid("invalid_kid"), verifier.verify("wk8d1.bad kid.aa.bb", fp, 2000L))
        assertEquals(DonorTokenVerifyResult.Invalid("unknown_kid"), verifier.verify("wk8d1.k99.aa.bb", fp, 2000L))
        assertEquals(DonorTokenVerifyResult.Invalid("invalid_encoding"), verifier.verify("wk8d1.k1.a.bb", fp, 2000L))

        // Signed invalid JSON & invalid schema
        assertEquals(
            DonorTokenVerifyResult.Invalid("invalid_payload_json"),
            verifier.verify(mint("not-json"), fp, 2000L),
        )
        assertEquals(
            DonorTokenVerifyResult.Invalid("invalid_payload_schema"),
            verifier.verify(
                mint("""{"v":2,"did":7,"em":"a***@b.com","srv":3,"act":1,"max":7,"inst":"$fp","iat":1000,"exp":5000}"""),
                fp,
                2000L,
            ),
        )
    }

    @Test
    fun `base64url and P1363 DER conversions round-trip strictly`() {
        for (len in 0..7) {
            val sample = ByteArray(len) { (it * 53 + 17).toByte() }
            val encoded = DonorCryptoCodec.base64UrlEncode(sample)
            if (len == 0) {
                assertEquals("", encoded)
            } else {
                assertArrayEquals(sample, DonorCryptoCodec.base64UrlDecodeStrict(encoded))
            }
        }
        assertNull(DonorCryptoCodec.base64UrlDecodeStrict(""))
        assertNull(DonorCryptoCodec.base64UrlDecodeStrict("a"))
        assertNull(DonorCryptoCodec.base64UrlDecodeStrict("ab=="))
        assertNull(DonorCryptoCodec.base64UrlDecodeStrict("AB")) // non-canonical trailing bits

        // Edge-case P1363 with leading zeros and MSB=1
        val edgeP1363 = ByteArray(64)
        edgeP1363[31] = 0x7F
        edgeP1363[32] = 0x80.toByte()
        edgeP1363[63] = 0x01
        val der = DonorCryptoCodec.p1363ToDer(edgeP1363)!!
        assertArrayEquals(edgeP1363, DonorCryptoCodec.derToP1363(der))
        assertNull(DonorCryptoCodec.p1363ToDer(ByteArray(63)))
        assertNull(DonorCryptoCodec.derToP1363(ByteArray(4)))
    }

    @Test
    fun `decomposes server counts into base-3 star moon sun crown progression`() {
        assertEquals(DonorBadgeRank(0, 0, 0, 0, 0), DonorBadgeRank.fromServerCount(0))
        assertTrue(DonorBadgeRank.fromServerCount(-5).isEmpty)

        assertEquals(DonorBadgeRank(1, 0, 0, 0, 1), DonorBadgeRank.fromServerCount(1))
        assertEquals(listOf(DonorEmblemKind.STAR), DonorBadgeRank.fromServerCount(1).toOrderedEmblems())

        assertEquals(DonorBadgeRank(2, 0, 0, 0, 2), DonorBadgeRank.fromServerCount(2))
        assertEquals(DonorBadgeRank(3, 0, 0, 1, 0), DonorBadgeRank.fromServerCount(3))
        assertEquals(DonorBadgeRank(5, 0, 0, 1, 2), DonorBadgeRank.fromServerCount(5))
        assertEquals(DonorBadgeRank(6, 0, 0, 2, 0), DonorBadgeRank.fromServerCount(6))
        assertEquals(DonorBadgeRank(9, 0, 1, 0, 0), DonorBadgeRank.fromServerCount(9))

        // 10 Servers -> 1 Sun + 1 Star
        val rank10 = DonorBadgeRank.fromServerCount(10)
        assertEquals(DonorBadgeRank(10, 0, 1, 0, 1), rank10)
        assertEquals(listOf(DonorEmblemKind.SUN, DonorEmblemKind.STAR), rank10.toOrderedEmblems())
        assertFalse(rank10.useCompactCrownCounter)

        // 27 Servers -> 1 Crown
        val rank27 = DonorBadgeRank.fromServerCount(27)
        assertEquals(DonorBadgeRank(27, 1, 0, 0, 0), rank27)
        assertEquals(DonorVisualTier.STAR, DonorBadgeRank.fromServerCount(1).highestTier)
        assertEquals(DonorVisualTier.MOON, DonorBadgeRank.fromServerCount(3).highestTier)
        assertEquals(DonorVisualTier.SUN, DonorBadgeRank.fromServerCount(9).highestTier)
        assertEquals(DonorVisualTier.CROWN, rank27.highestTier)

        // 40 Servers -> 1 Crown + 1 Sun + 1 Moon + 1 Star
        val rank40 = DonorBadgeRank.fromServerCount(40)
        assertEquals(
            listOf(
                DonorEmblemKind.CROWN,
                DonorEmblemKind.SUN,
                DonorEmblemKind.MOON,
                DonorEmblemKind.STAR,
            ),
            rank40.toOrderedEmblems(),
        )

        // > 4 crowns collapses into compact crown counter
        val rank140 = DonorBadgeRank.fromServerCount(27 * 5 + 9 + 1)
        assertTrue(rank140.useCompactCrownCounter)
        assertEquals(5, rank140.crowns)
        assertEquals(listOf(DonorEmblemKind.SUN, DonorEmblemKind.STAR), rank140.toNonCrownEmblems())
    }

    @Test
    fun `resolves DonorEntryMode flags accurately`() {
        assertEquals(DonorEntryMode.VISIBLE, DonorEntryMode.fromConfigValue("visible"))
        assertTrue(DonorEntryMode.VISIBLE.isDirectVisibleEntry)
        assertFalse(DonorEntryMode.VISIBLE.isNeutralCopyOnly)
        assertFalse(DonorEntryMode.VISIBLE.isHiddenGestureEnabled)

        assertEquals(DonorEntryMode.HIDDEN_GESTURE, DonorEntryMode.fromConfigValue("hidden"))
        assertFalse(DonorEntryMode.HIDDEN_GESTURE.isDirectVisibleEntry)
        assertTrue(DonorEntryMode.HIDDEN_GESTURE.isNeutralCopyOnly)
        assertTrue(DonorEntryMode.HIDDEN_GESTURE.isHiddenGestureEnabled)

        assertEquals(DonorEntryMode.NEUTRAL_VISIBLE, DonorEntryMode.fromConfigValue("neutral_visible"))
        assertTrue(DonorEntryMode.NEUTRAL_VISIBLE.isDirectVisibleEntry)
        assertTrue(DonorEntryMode.NEUTRAL_VISIBLE.isNeutralCopyOnly)

        assertEquals(DonorEntryMode.DISABLED, DonorEntryMode.fromConfigValue("disabled"))
        assertEquals(DonorEntryMode.DISABLED, DonorEntryMode.fromConfigValue("unknown"))
        assertFalse(DonorEntryMode.DISABLED.isEnabled)
    }
}
