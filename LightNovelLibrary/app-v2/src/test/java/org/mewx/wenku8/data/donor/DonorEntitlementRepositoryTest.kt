package org.mewx.wenku8.data.donor

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.mewx.wenku8.api.Wenku8API
import org.mewx.wenku8.data.remote.transport.RelayPostResult
import org.mewx.wenku8.data.remote.transport.WenkuTransport
import java.net.URLDecoder
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.Signature
import java.security.spec.ECGenParameterSpec
import java.security.spec.X509EncodedKeySpec

@OptIn(ExperimentalCoroutinesApi::class)
class DonorEntitlementRepositoryTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private class FakeDonorTransport(
        override var isEndpointConfigured: Boolean = true,
        var handler: (Map<String, String>) -> RelayPostResult = { RelayPostResult.NetworkFailure("unhandled") },
    ) : WenkuTransport {
        val capturedQueries = mutableListOf<Map<String, String>>()

        override suspend fun postSealedAction(
            rawActionQuery: String,
            isIdempotentReadOnly: Boolean,
        ): RelayPostResult {
            val params = rawActionQuery.split('&').associate { pair ->
                val idx = pair.indexOf('=')
                val k = URLDecoder.decode(pair.substring(0, idx), "UTF-8")
                val v = URLDecoder.decode(pair.substring(idx + 1), "UTF-8")
                k to v
            }
            capturedQueries.add(params)
            return handler(params)
        }
    }

    private fun generateServerKeyPair() = KeyPairGenerator.getInstance("EC").apply {
        initialize(ECGenParameterSpec("secp256r1"))
    }.generateKeyPair()

    private fun signToken(
        serverPrivateKey: java.security.PrivateKey,
        donorId: Long,
        maskedEmail: String,
        serverCount: Int,
        activeDevices: Int,
        deviceFp: String,
        iatMs: Long,
        expMs: Long,
    ): String {
        val json = """{"v":1,"did":$donorId,"em":"$maskedEmail","srv":$serverCount,"act":$activeDevices,"max":7,"inst":"$deviceFp","iat":$iatMs,"exp":$expMs}"""
        val payloadB64 = DonorCryptoCodec.base64UrlEncode(json.toByteArray(Charsets.UTF_8))
        val signingInput = "${DonorTokenVerifier.TOKEN_DOMAIN_SEPARATOR}|k1|$payloadB64".toByteArray(Charsets.UTF_8)
        val der = Signature.getInstance("SHA256withECDSA").apply {
            initSign(serverPrivateKey)
            update(signingInput)
        }.sign()
        val p1363 = DonorCryptoCodec.derToP1363(der)!!
        return "wk8d1.k1.$payloadB64.${DonorCryptoCodec.base64UrlEncode(p1363)}"
    }

    @Test
    fun `requestOtp respects SC and TC app language and maps all error outcomes`() = runTest {
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        val serverKp = generateServerKeyPair()
        val transport = FakeDonorTransport()
        val repo = DonorEntitlementRepository(
            transport = transport,
            store = DonorEntitlementStore(tempFolder.newFolder("s1")),
            keyProvider = InMemoryDonorDeviceKeyProvider(),
            tokenVerifier = DonorTokenVerifier(mapOf("k1" to serverKp.public)),
            ioDispatcher = dispatcher,
        )

        // Client-side email format check before network
        assertEquals(RequestOtpOutcome.InvalidEmail, repo.requestOtp("not-an-email"))
        assertTrue(transport.capturedQueries.isEmpty())

        // Success with TC language
        transport.handler = { RelayPostResult.Success("""{"ok":true,"cooldownSec":60}""".toByteArray()) }
        assertEquals(
            RequestOtpOutcome.Sent(60),
            repo.requestOtp("Reader@Example.com", Wenku8API.AppLanguage.TC),
        )
        assertEquals("mewx_donor", transport.capturedQueries.last()["action"])
        assertEquals("request_otp", transport.capturedQueries.last()["do"])
        assertEquals("tc", transport.capturedQueries.last()["lang"])

        // Error codes
        val codeToExpected = listOf(
            """{"ok":false,"code":"INVALID_EMAIL"}""" to RequestOtpOutcome.InvalidEmail,
            """{"ok":false,"code":"OTP_COOLDOWN","retryAfterSec":42}""" to RequestOtpOutcome.Cooldown(42),
            """{"ok":false,"code":"OTP_DAILY_LIMIT"}""" to RequestOtpOutcome.DailyLimitReached,
            """{"ok":false,"code":"EMAIL_SEND_FAILED"}""" to RequestOtpOutcome.EmailDeliveryFailed,
        )
        for ((json, expected) in codeToExpected) {
            transport.handler = { RelayPostResult.Success(json.toByteArray()) }
            assertEquals(expected, repo.requestOtp("a@b.com", Wenku8API.AppLanguage.SC))
        }

        transport.handler = { RelayPostResult.RateLimited }
        assertEquals(RequestOtpOutcome.RateLimited, repo.requestOtp("a@b.com"))

        transport.handler = { RelayPostResult.UpgradeRequired(110, "2.2.0") }
        assertEquals(RequestOtpOutcome.UpgradeRequired, repo.requestOtp("a@b.com"))

        transport.isEndpointConfigured = false
        assertEquals(RequestOtpOutcome.UnavailableStub, repo.requestOtp("a@b.com"))
    }

    @Test
    fun `full lifecycle verifyOtp offline restore 24h renewal eviction and logout`() = runTest {
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        val serverKp = generateServerKeyPair()
        val verifier = DonorTokenVerifier(mapOf("k1" to serverKp.public))
        val keyProvider = InMemoryDonorDeviceKeyProvider()
        val dir = tempFolder.newFolder("lifecycle")
        val store = DonorEntitlementStore(dir)
        val transport = FakeDonorTransport()
        var nowMs = 1_800_000_000_000L
        val ttlMs = 30L * 24 * 60 * 60 * 1000

        val repo = DonorEntitlementRepository(
            transport = transport,
            store = store,
            keyProvider = keyProvider,
            tokenVerifier = verifier,
            clockMs = { nowMs },
            ioDispatcher = dispatcher,
        )

        // 0. Unverified users trigger zero network requests on both 24h & 15m renew hooks
        assertEquals(RenewLeaseOutcome.NotVerified, repo.renewIfDue(force = false))
        assertEquals(
            RenewLeaseOutcome.NotVerified,
            repo.renewIfDue(
                force = true,
                minIntervalMs = DonorEntitlementRepository.PROFILE_ENTRY_REFRESH_INTERVAL_MS,
            ),
        )
        assertTrue(transport.capturedQueries.isEmpty())

        // 1. verifyOtp sends real PoP signature verifiable with device SPKI
        transport.handler = { params ->
            assertEquals("verify_otp", params["do"])
            val pubBytes = DonorCryptoCodec.base64UrlDecodeStrict(params["pub_spki"]!!)!!
            val pubKey = KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(pubBytes))
            val sigDer = DonorCryptoCodec.p1363ToDer(DonorCryptoCodec.base64UrlDecodeStrict(params["pop_sig"]!!)!!)!!
            val msg = "activate|mewx@example.com|482910|${params["ts_ms"]}".toByteArray(Charsets.UTF_8)
            assertTrue(
                Signature.getInstance("SHA256withECDSA").apply {
                    initVerify(pubKey)
                    update(msg)
                }.verify(sigDer),
            )
            val token = signToken(
                serverPrivateKey = serverKp.private,
                donorId = 34L,
                maskedEmail = "m***@example.com",
                serverCount = 3,
                activeDevices = 1,
                deviceFp = DonorCryptoCodec.sha256Hex(pubBytes),
                iatMs = nowMs,
                expMs = nowMs + ttlMs,
            )
            RelayPostResult.Success(
                """{"ok":true,"token":"$token","serverTimeMs":$nowMs,"evictedOldestDevice":false}""".toByteArray(),
            )
        }

        val verifyOutcome = repo.verifyOtp("MewX@Example.com", "482910", "Pixel 9")
        assertTrue(verifyOutcome is VerifyOtpOutcome.Activated)
        val verified = (verifyOutcome as VerifyOtpOutcome.Activated).state
        assertEquals(3, verified.serverCount)
        assertTrue(repo.isVerifiedNow())

        // 2. Cold-start offline restore (zero network calls!)
        val offlineTransport = FakeDonorTransport(isEndpointConfigured = false)
        val coldRepo = DonorEntitlementRepository(
            transport = offlineTransport,
            store = DonorEntitlementStore(dir),
            keyProvider = keyProvider,
            tokenVerifier = verifier,
            clockMs = { nowMs + 60_000L },
            ioDispatcher = dispatcher,
        )
        assertTrue(coldRepo.isVerifiedNow())
        assertEquals(3, (coldRepo.state.value as DonorEntitlementState.Verified).serverCount)
        assertTrue(offlineTransport.capturedQueries.isEmpty())

        // 3. Within 24h, silent renewIfDue(force = false) is throttled,
        //    while Profile-entry 15m refresh window triggers cleanly after 2h
        nowMs += 2L * 60 * 60 * 1000
        assertEquals(RenewLeaseOutcome.SkippedNotDue, repo.renewIfDue(force = false))
        transport.handler = { params ->
            assertEquals("renew", params["do"])
            val token = signToken(
                serverPrivateKey = serverKp.private,
                donorId = 34L,
                maskedEmail = "m***@example.com",
                serverCount = 6,
                activeDevices = 2,
                deviceFp = keyProvider.getDeviceFingerprintHex(),
                iatMs = nowMs,
                expMs = nowMs + ttlMs,
            )
            RelayPostResult.Success("""{"ok":true,"token":"$token","serverTimeMs":$nowMs}""".toByteArray())
        }
        val profileRefreshed = repo.renewIfDue(
            force = false,
            minIntervalMs = DonorEntitlementRepository.PROFILE_ENTRY_REFRESH_INTERVAL_MS,
            failureBackoffMs = DonorEntitlementRepository.PROFILE_ENTRY_FAILURE_BACKOFF_MS,
        )
        assertTrue(profileRefreshed is RenewLeaseOutcome.Refreshed)
        assertEquals(6, (repo.state.value as DonorEntitlementState.Verified).serverCount)

        // Immediately re-entering Profile within 15m is throttled
        assertEquals(
            RenewLeaseOutcome.SkippedNotDue,
            repo.renewIfDue(
                force = false,
                minIntervalMs = DonorEntitlementRepository.PROFILE_ENTRY_REFRESH_INTERVAL_MS,
                failureBackoffMs = DonorEntitlementRepository.PROFILE_ENTRY_FAILURE_BACKOFF_MS,
            ),
        )

        // 4. After 24h, renew succeeds and updates serverCount from 3 -> 10
        nowMs += 24L * 60 * 60 * 1000
        transport.handler = { params ->
            assertEquals("renew", params["do"])
            val token = signToken(
                serverPrivateKey = serverKp.private,
                donorId = 34L,
                maskedEmail = "m***@example.com",
                serverCount = 10,
                activeDevices = 2,
                deviceFp = keyProvider.getDeviceFingerprintHex(),
                iatMs = nowMs,
                expMs = nowMs + ttlMs,
            )
            RelayPostResult.Success("""{"ok":true,"token":"$token","serverTimeMs":$nowMs}""".toByteArray())
        }
        val renewed = repo.renewIfDue(force = false)
        assertTrue(renewed is RenewLeaseOutcome.Refreshed)
        assertEquals(10, (repo.state.value as DonorEntitlementState.Verified).serverCount)

        // 5. Transient network error on force refresh keeps offline lease intact
        transport.handler = { RelayPostResult.NetworkFailure("offline") }
        assertEquals(RenewLeaseOutcome.NetworkError, repo.renewIfDue(force = true))
        assertTrue(repo.isVerifiedNow())

        // 6. DEVICE_EVICTED clears local lease and sets notice event
        transport.handler = {
            RelayPostResult.Success("""{"ok":false,"code":"DEVICE_EVICTED","serverTimeMs":$nowMs}""".toByteArray())
        }
        assertEquals(RenewLeaseOutcome.DeviceEvicted, repo.renewIfDue(force = true))
        assertFalse(repo.isVerifiedNow())
        assertEquals(DonorNoticeEvent.DEVICE_EVICTED, repo.noticeEvent.value)
        assertNull(store.load())
        repo.dismissNoticeEvent()
        assertNull(repo.noticeEvent.value)

        // 7. Re-activate and test logoutDevice
        transport.handler = {
            val token = signToken(
                serverPrivateKey = serverKp.private,
                donorId = 34L,
                maskedEmail = "m***@example.com",
                serverCount = 10,
                activeDevices = 1,
                deviceFp = keyProvider.getDeviceFingerprintHex(),
                iatMs = nowMs,
                expMs = nowMs + ttlMs,
            )
            RelayPostResult.Success("""{"ok":true,"token":"$token","serverTimeMs":$nowMs}""".toByteArray())
        }
        assertTrue(repo.verifyOtp("mewx@example.com", "654321") is VerifyOtpOutcome.Activated)
        transport.handler = { params ->
            assertEquals("logout", params["do"])
            RelayPostResult.Success("""{"ok":true}""".toByteArray())
        }
        repo.logoutDevice()
        assertFalse(repo.isVerifiedNow())
        assertNull(store.load())
    }

    @Test
    fun `AndroidDonorDeviceKeyManager persists fallback software key across restarts`() {
        val dir = tempFolder.newFolder("fallback_key")
        val km1 = AndroidDonorDeviceKeyManager(dir)
        val fp1 = km1.getDeviceFingerprintHex()
        val sig1 = km1.signProofOfPossessionP1363("hello".toByteArray())
        assertEquals(64, sig1.size)

        // New instance pointing at same directory loads the identical keypair
        val km2 = AndroidDonorDeviceKeyManager(dir)
        assertEquals(fp1, km2.getDeviceFingerprintHex())
        val pub = KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(km2.getPublicKeySpkiBytes()))
        val der = DonorCryptoCodec.p1363ToDer(sig1)!!
        assertNotNull(der)
        assertTrue(
            Signature.getInstance("SHA256withECDSA").apply {
                initVerify(pub)
                update("hello".toByteArray())
            }.verify(der),
        )
    }
}
