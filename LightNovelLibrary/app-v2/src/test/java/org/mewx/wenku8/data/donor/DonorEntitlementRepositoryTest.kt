package org.mewx.wenku8.data.donor

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.mewx.wenku8.api.Wenku8API
import org.mewx.wenku8.data.remote.transport.RelayPostResult
import org.mewx.wenku8.data.remote.transport.WenkuTransport
import java.io.File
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
    fun `AndroidDonorDeviceKeyManager persists device-bound AES-GCM sealed key across restarts`() {
        val dir = tempFolder.newFolder("sealed_key")
        val legacyFile = File(dir, AndroidDonorDeviceKeyManager.LEGACY_FALLBACK_KEY_FILE_NAME).apply {
            writeText("stale-legacy")
        }
        val deviceAMaterial = "ssaid-device-a|org.mewx.wenku8|Xiaomi|Xiaomi|24031PN0DC|houji|qcom|pineapple"
        val km1 = AndroidDonorDeviceKeyManager(dir, deviceBindingMaterialProvider = { deviceAMaterial })
        val fp1 = km1.getDeviceFingerprintHex()
        val sig1 = km1.signProofOfPossessionP1363("hello".toByteArray())
        assertEquals(64, sig1.size)
        assertFalse("Legacy fallback key file should be cleaned up", legacyFile.exists())

        val keyFile = File(dir, AndroidDonorDeviceKeyManager.KEY_FILE_NAME)
        assertTrue(keyFile.isFile)
        val lines = keyFile.readText(Charsets.UTF_8).trim().lines()
        assertEquals(4, lines.size)
        assertEquals("v2", lines[0])

        // New instance on the same device loads the identical keypair
        val km2 = AndroidDonorDeviceKeyManager(dir, deviceBindingMaterialProvider = { deviceAMaterial })
        assertFalse(km2.purgeForeignKeyIfPresent())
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

    @Test
    fun `copied donor_device key and entitlement file on another device are immediately detected and wiped`() = runTest {
        val dirA = tempFolder.newFolder("device_a")
        val dirB = tempFolder.newFolder("device_b")
        // Same phone model, different ANDROID_ID (simulates root/backup clone onto another Xiaomi 14)
        val deviceAMaterial = "ssaid-phone-a|org.mewx.wenku8|Xiaomi|Xiaomi|24031PN0DC|houji|qcom|pineapple"
        val deviceBMaterial = "ssaid-phone-b|org.mewx.wenku8|Xiaomi|Xiaomi|24031PN0DC|houji|qcom|pineapple"

        val nowMs = 1_780_000_000_000L
        val ttlMs = 30L * 24 * 60 * 60 * 1000
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        val serverKp = generateServerKeyPair()
        val verifier = DonorTokenVerifier(mapOf("k1" to serverKp.public))
        val transport = FakeDonorTransport()

        // 1. Activate honestly on Device A
        val kmA = AndroidDonorDeviceKeyManager(dirA, deviceBindingMaterialProvider = { deviceAMaterial })
        val storeA = DonorEntitlementStore(dirA)
        val repoA = DonorEntitlementRepository(
            transport = transport,
            store = storeA,
            keyProvider = kmA,
            tokenVerifier = verifier,
            clockMs = { nowMs },
            ioDispatcher = dispatcher,
        )
        transport.handler = {
            val token = signToken(
                serverPrivateKey = serverKp.private,
                donorId = 34L,
                maskedEmail = "i***@mewx.org",
                serverCount = 5,
                activeDevices = 1,
                deviceFp = kmA.getDeviceFingerprintHex(),
                iatMs = nowMs,
                expMs = nowMs + ttlMs,
            )
            RelayPostResult.Success("""{"ok":true,"token":"$token","serverTimeMs":$nowMs}""".toByteArray())
        }
        assertTrue(repoA.verifyOtp("i@mewx.org", "123456") is VerifyOtpOutcome.Activated)
        val fpA = kmA.getDeviceFingerprintHex()

        // 2. Restart on Device A -> still Verified
        val repoARestart = DonorEntitlementRepository(
            transport = transport,
            store = DonorEntitlementStore(dirA),
            keyProvider = AndroidDonorDeviceKeyManager(dirA, deviceBindingMaterialProvider = { deviceAMaterial }),
            tokenVerifier = verifier,
            clockMs = { nowMs + 60_000L },
            ioDispatcher = dispatcher,
        )
        assertTrue(repoARestart.isVerifiedNow())

        // 3. Copy BOTH donor_device.key and donor_entitlement.json onto Device B
        File(dirA, AndroidDonorDeviceKeyManager.KEY_FILE_NAME)
            .copyTo(File(dirB, AndroidDonorDeviceKeyManager.KEY_FILE_NAME), overwrite = true)
        File(dirA, DonorEntitlementStore.ENTITLEMENT_FILE_NAME)
            .copyTo(File(dirB, DonorEntitlementStore.ENTITLEMENT_FILE_NAME), overwrite = true)

        val kmB = AndroidDonorDeviceKeyManager(dirB, deviceBindingMaterialProvider = { deviceBMaterial })
        val repoB = DonorEntitlementRepository(
            transport = transport,
            store = DonorEntitlementStore(dirB),
            keyProvider = kmB,
            tokenVerifier = verifier,
            clockMs = { nowMs + 60_000L },
            ioDispatcher = dispatcher,
        )
        // Cold start immediately detects foreign key, rotates key for Device B, and deletes copied lease
        assertFalse(repoB.isVerifiedNow())
        assertFalse(File(dirB, DonorEntitlementStore.ENTITLEMENT_FILE_NAME).exists())
        assertTrue(File(dirB, AndroidDonorDeviceKeyManager.KEY_FILE_NAME).exists())
        assertNotEquals(fpA, kmB.getDeviceFingerprintHex())

        // 4. Copy ONLY donor_device.key (without entitlement) onto a third device -> deleted on cold start
        val dirC = tempFolder.newFolder("device_c")
        val deviceCMaterial = "ssaid-boox-c|org.mewx.wenku8|ONYX|ONYX|Leaf3|Leaf3|rk356x|rk356x"
        val copiedKeyOnly = File(dirC, AndroidDonorDeviceKeyManager.KEY_FILE_NAME)
        File(dirA, AndroidDonorDeviceKeyManager.KEY_FILE_NAME).copyTo(copiedKeyOnly, overwrite = true)
        assertTrue(copiedKeyOnly.exists())
        val repoC = DonorEntitlementRepository(
            transport = transport,
            store = DonorEntitlementStore(dirC),
            keyProvider = AndroidDonorDeviceKeyManager(dirC, deviceBindingMaterialProvider = { deviceCMaterial }),
            tokenVerifier = verifier,
            clockMs = { nowMs + 60_000L },
            ioDispatcher = dispatcher,
        )
        assertFalse(repoC.isVerifiedNow())
        assertFalse("Foreign lone key file should be purged immediately on cold start", copiedKeyOnly.exists())
    }

    @Test
    fun `tampered donor_device key file is rejected by AES-GCM AAD and rotated`() {
        val dir = tempFolder.newFolder("tampered_key")
        val deviceMaterial = "ssaid-phone-t|org.mewx.wenku8|OnePlus|OnePlus|PJZ110|OP5D0DL1|qcom|sun"
        val km1 = AndroidDonorDeviceKeyManager(dir, deviceBindingMaterialProvider = { deviceMaterial })
        val originalFp = km1.getDeviceFingerprintHex()

        val keyFile = File(dir, AndroidDonorDeviceKeyManager.KEY_FILE_NAME)
        val lines = keyFile.readText(Charsets.UTF_8).trim().lines().toMutableList()
        // Flip a character in the authenticated ciphertext line
        val mutatedCiphertext = lines[2].toCharArray().apply {
            this[0] = if (this[0] == 'A') 'B' else 'A'
        }.concatToString()
        lines[2] = mutatedCiphertext
        keyFile.writeText(lines.joinToString("\n") + "\n", Charsets.UTF_8)

        val km2 = AndroidDonorDeviceKeyManager(dir, deviceBindingMaterialProvider = { deviceMaterial })
        val rotatedFp = km2.getDeviceFingerprintHex()
        assertNotEquals(originalFp, rotatedFp)

        // Also flip a byte in the public key SPKI line -> AES-GCM AAD must reject & rotate
        val lines2 = keyFile.readText(Charsets.UTF_8).trim().lines().toMutableList()
        lines2[3] = lines2[3].toCharArray().apply {
            this[2] = if (this[2] == 'A') 'B' else 'A'
        }.concatToString()
        keyFile.writeText(lines2.joinToString("\n") + "\n", Charsets.UTF_8)
        val km3 = AndroidDonorDeviceKeyManager(dir, deviceBindingMaterialProvider = { deviceMaterial })
        assertNotEquals(rotatedFp, km3.getDeviceFingerprintHex())
    }
}
