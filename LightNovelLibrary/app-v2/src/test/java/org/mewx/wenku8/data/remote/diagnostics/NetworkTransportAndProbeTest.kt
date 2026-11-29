package org.mewx.wenku8.data.remote.diagnostics

import android.content.ContentValues
import android.os.Looper
import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.SocketEffect
import okhttp3.Call
import okhttp3.ConnectionPool
import okhttp3.Dns
import okhttp3.Request
import okio.Buffer
import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.mewx.wenku8.api.SealedRequest
import org.mewx.wenku8.data.remote.transport.ActiveRelayRoute
import org.mewx.wenku8.data.remote.transport.PinnedRelayCandidate
import org.mewx.wenku8.data.remote.transport.RelayHttpTransport
import org.mewx.wenku8.data.remote.transport.RelayPostResult
import org.mewx.wenku8.data.remote.transport.RelayRouteProvider
import org.mewx.wenku8.data.remote.transport.WenkuSessionCookieStore
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.InetAddress
import java.net.Proxy
import java.net.SocketException
import java.net.UnknownHostException
import java.nio.charset.StandardCharsets
import java.security.cert.CertPathBuilderException
import java.security.cert.CertPathValidatorException
import java.security.cert.CertificateException
import java.security.cert.CertificateExpiredException
import java.security.cert.CertificateNotYetValidException
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import java.util.zip.GZIPOutputStream
import javax.net.ssl.SSLHandshakeException
import javax.net.ssl.SSLPeerUnverifiedException
import javax.net.ssl.SSLProtocolException

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class NetworkTransportAndProbeTest {

    @Test
    fun ipLiteralParserAcceptsPublicUnicastAndRejectsPrivateScopedOrMalformedInputs() {
        val cfIpv4 = IpLiteralParser.parseNumericIpBytes("104.16.132.229")
        assertNotNull(cfIpv4)
        assertArrayEquals(
            byteArrayOf(104.toByte(), 16.toByte(), 132.toByte(), 229.toByte()),
            cfIpv4,
        )

        val cfIpv6 = IpLiteralParser.parseNumericIpBytes("2606:4700::6810:84e5")
        assertNotNull(cfIpv6)
        assertEquals(16, cfIpv6!!.size)

        val pinned = IpLiteralParser.toPinnedInetAddress(
            relayHostname = "wenku8-relay.mewx.org",
            rawLiteral = "172.67.10.25",
        )
        assertNotNull(pinned)
        assertEquals("wenku8-relay.mewx.org", pinned!!.hostName)

        // Rejected private / special / malformed inputs
        val rejectedInputs = listOf(
            "",
            "Unknown",
            "wenku8-relay.mewx.org",
            "010.1.1.1",
            "256.0.0.1",
            "127.0.0.1",
            "0.0.0.0",
            "10.0.0.1",
            "100.64.1.1",
            "169.254.10.1",
            "172.16.0.1",
            "172.31.255.254",
            "192.168.1.1",
            "192.0.2.1",
            "198.18.0.1",
            "198.51.100.5",
            "203.0.113.9",
            "224.0.0.1",
            "255.255.255.255",
            "104.16.132.229:443",
            "104.16.132.0/24",
            "::",
            "::1",
            "::ffff:104.16.132.229",
            "64:ff9b::104.16.132.229",
            "fe80::1",
            "fe80::1%eth0",
            "fd00::1",
            "ff02::1",
            "2001:db8::1",
            "[2606:4700::1]",
            "2606::4700::1",
            ":2606:4700::1",
            "2606:4700::1:",
        )
        for (input in rejectedInputs) {
            assertNull("Expected rejection for '$input'", IpLiteralParser.parseNumericIpBytes(input))
        }

        // Loopback allowed ONLY when explicitly requested for local MockWebServer testing
        assertNotNull(IpLiteralParser.parseNumericIpBytes("127.0.0.1", requirePublicUnicast = false))
        assertNotNull(IpLiteralParser.parseNumericIpBytes("::1", requirePublicUnicast = false))
    }

    @Test
    fun diagnosticsEndpointConfigValidatesRelayBaseUrlAndRejectsStubOrUnsafeUris() {
        assertTrue(
            DiagnosticsEndpointConfig.parseAndValidate(null) is DiagnosticsEndpointResolution.Unavailable,
        )
        assertTrue(
            DiagnosticsEndpointConfig.parseAndValidate("Unknown") is DiagnosticsEndpointResolution.Unavailable,
        )
        assertTrue(
            DiagnosticsEndpointConfig.parseAndValidate("http://wenku8-relay.mewx.org/")
                is DiagnosticsEndpointResolution.Unavailable,
        )
        assertTrue(
            DiagnosticsEndpointConfig.parseAndValidate("https://user:pass@wenku8-relay.mewx.org/")
                is DiagnosticsEndpointResolution.Unavailable,
        )
        assertTrue(
            DiagnosticsEndpointConfig.parseAndValidate("https://wenku8-relay.mewx.org/?foo=1")
                is DiagnosticsEndpointResolution.Unavailable,
        )
        assertTrue(
            DiagnosticsEndpointConfig.parseAndValidate("https://wenku8-relay.mewx.org/#frag")
                is DiagnosticsEndpointResolution.Unavailable,
        )

        val withSlash = DiagnosticsEndpointConfig.parseAndValidate("https://wenku8-relay.mewx.org/")
            as DiagnosticsEndpointResolution.Available
        val withoutSlash = DiagnosticsEndpointConfig.parseAndValidate("https://wenku8-relay.mewx.org")
            as DiagnosticsEndpointResolution.Available

        assertEquals(
            "https://wenku8-relay.mewx.org/__diagnostics/latency",
            withSlash.endpoint.latencyProbeUrl,
        )
        assertEquals(
            "https://wenku8-relay.mewx.org/__diagnostics/latency",
            withoutSlash.endpoint.latencyProbeUrl,
        )
        assertEquals(
            "https://wenku8-relay.mewx.org/__diagnostics/ip-candidates",
            withSlash.endpoint.bootstrapManifestMirrorUrl,
        )
    }

    @Test
    fun probeJsonContractHandlesExplicitNullsAbsentKeysLiteralNullStringsAndWrongTypes() {
        val validNonce = "0123456789abcdef0123456789abcdef"

        // Explicit JSONObject.NULL fields must stay Kotlin null (never "null" or 0)
        val explicitNullJson = JSONObject()
            .put("schema", "wenku8-network-probe-v1")
            .put("nonce", validNonce)
            .put("endpointRole", "placed-relay")
            .put("ingressColo", JSONObject.NULL)
            .put("country", JSONObject.NULL)
            .put("asn", JSONObject.NULL)
            .put("clientIpFamily", "ipv6")
            .put("httpProtocol", "HTTP/2")
            .put("transportRttMs", JSONObject.NULL)
            .put("transportRttSource", JSONObject.NULL)
            .put("handlerElapsedMs", 0)
            .toString()

        val parsed = OkHttpProbeTransport.parseAndValidateProbeJson(explicitNullJson, validNonce)
        assertNotNull(parsed)
        assertNull(parsed!!.ingressColo)
        assertNull(parsed.country)
        assertNull(parsed.asn)
        assertNull(parsed.transportRttMs)
        assertEquals(IpAddressFamily.IPV6, parsed.clientIpFamily)
        assertEquals(0L, parsed.handlerElapsedMs)

        // Literal string "null" in location/colo is rejected
        val literalNullStringJson = JSONObject(explicitNullJson)
            .put("ingressColo", "null")
            .toString()
        assertNull(OkHttpProbeTransport.parseAndValidateProbeJson(literalNullStringJson, validNonce))

        // Zero RTT is rejected (RTT must be positive or null)
        val zeroRttJson = JSONObject(explicitNullJson)
            .put("transportRttMs", 0)
            .toString()
        assertNull(OkHttpProbeTransport.parseAndValidateProbeJson(zeroRttJson, validNonce))

        // Wrong type (boolean in numeric field) is rejected
        val wrongTypeJson = JSONObject(explicitNullJson)
            .put("asn", true)
            .toString()
        assertNull(OkHttpProbeTransport.parseAndValidateProbeJson(wrongTypeJson, validNonce))

        // Nonce mismatch is rejected
        assertNull(
            OkHttpProbeTransport.parseAndValidateProbeJson(
                explicitNullJson,
                "ffffffffffffffffffffffffffffffff",
            ),
        )
    }

    @Test
    fun okHttpProbeTransportDistinguishesColdVsReusedSocketAndMissingIpv6() = runBlocking {
        MockWebServer().use { server ->
            server.start(InetAddress.getByName("127.0.0.1"), 0)
            val endpoint = (
                DiagnosticsEndpointConfig.parseAndValidate(
                    rawBaseUrl = "http://wenku8-relay.mewx.org:${server.port}/",
                    allowCleartextForLocalTests = true,
                ) as DiagnosticsEndpointResolution.Available
                ).endpoint

            val fakeDns = Dns { host ->
                if (host == "wenku8-relay.mewx.org") {
                    listOf(
                        InetAddress.getByAddress(
                            host,
                            IpLiteralParser.parseNumericIpBytes("127.0.0.1", requirePublicUnicast = false)!!,
                        ),
                    )
                } else {
                    throw UnknownHostException(host)
                }
            }

            val nonce1 = "11111111111111111111111111111111"
            val nonce2 = "22222222222222222222222222222222"

            server.enqueue(
                MockResponse.Builder()
                    .code(200)
                    .addHeader("Set-Cookie", "PHPSESSID=should_be_ignored;")
                    .body("""{"schema":"wenku8-network-probe-v1","nonce":"$nonce1","ingressColo":"SYD","country":"AU","asn":13335,"clientIpFamily":"ipv4","httpProtocol":"HTTP/1.1","transportRttMs":18,"transportRttSource":"tcp","handlerElapsedMs":1}""")
                    .build(),
            )
            server.enqueue(
                MockResponse.Builder()
                    .code(200)
                    .body("""{"schema":"wenku8-network-probe-v1","nonce":"$nonce2","ingressColo":"SYD","country":"AU","asn":13335,"clientIpFamily":"ipv4","httpProtocol":"HTTP/1.1","transportRttMs":16,"transportRttSource":"tcp","handlerElapsedMs":0}""")
                    .build(),
            )
            server.enqueue(
                MockResponse.Builder()
                    .code(429)
                    .addHeader("Retry-After", "15")
                    .body("rate limited")
                    .build(),
            )

            val sharedPool = ConnectionPool(5, 60, TimeUnit.SECONDS)
            val probeTransport = OkHttpProbeTransport(systemDns = fakeDns)
            val arm = ProbeArmConfig(
                armId = "test-arm",
                dnsPolicy = ProbeDnsPolicy.SystemDefault,
                connectionPool = sharedPool,
            )

            // Sample #01: Cold connection
            val first = probeTransport.executeProbe(endpoint, arm, sampleIndex = 1, explicitNonce = nonce1)
            assertTrue(first.succeeded)
            assertFalse(first.connectionReused)
            assertEquals(1, first.connectAttemptCount)
            assertEquals("SYD", first.serverPayload?.ingressColo)
            assertEquals(IpAddressFamily.IPV4, first.localSocketFamily)

            val req1 = server.takeRequest()
            assertEquals("/__diagnostics/latency", req1.target)
            assertEquals("identity", req1.headers["Accept-Encoding"])
            assertNull(req1.headers["Cookie"])

            // Sample #02: Reused socket on same ConnectionPool (`connectionAcquired` without `connectStart`)
            val second = probeTransport.executeProbe(endpoint, arm, sampleIndex = 2, explicitNonce = nonce2)
            assertTrue(second.succeeded)
            assertTrue(second.connectionReused)
            assertEquals(0, second.connectAttemptCount)
            val req2 = server.takeRequest()
            assertNull("Probe transport must never send cookies", req2.headers["Cookie"])

            // Sample #03: HTTP 429 rate-limited with Retry-After
            val rateLimited = probeTransport.executeProbe(endpoint, arm, sampleIndex = 3)
            assertFalse(rateLimited.succeeded)
            assertEquals(429, rateLimited.httpStatusCode)
            assertEquals(15L, rateLimited.retryAfterSeconds)
            assertEquals(ProbeErrorCategory.HTTP_RATE_LIMITED, rateLimited.errorCategory)

            // Sample #04: IPv6-only against IPv4-only DNS -> ADDRESS_FAMILY_UNAVAILABLE (never 0 ms success)
            val ipv6Missing = probeTransport.executeProbe(
                endpoint = endpoint,
                armConfig = arm.copy(dnsPolicy = ProbeDnsPolicy.Ipv6Only),
                sampleIndex = 4,
            )
            assertFalse(ipv6Missing.succeeded)
            assertEquals(ProbeErrorCategory.ADDRESS_FAMILY_UNAVAILABLE, ipv6Missing.errorCategory)
        }
    }

    @Test
    fun relayHttpTransportSyncsPhpSessionGzipIsolatesPoolsAndEnforcesPreVsPostSendReplayBoundary() = runBlocking {
        MockWebServer().use { primaryServer ->
            MockWebServer().use { deadOrDroppingCandidateServer ->
                primaryServer.start(InetAddress.getByName("127.0.0.1"), 0)
                val sharedPort = primaryServer.port
                deadOrDroppingCandidateServer.start(InetAddress.getByName("127.0.0.2"), sharedPort)

                val cookieMemory = object : WenkuSessionCookieStore {
                    var session: String = ""
                    override fun getPhpSessionId(): String = session
                    override fun setPhpSessionId(sessionId: String) {
                        session = sessionId
                    }
                }

                val fakeSystemDns = Dns { host ->
                    if (host == "wenku8-relay.mewx.org") {
                        listOf(
                            InetAddress.getByAddress(
                                host,
                                IpLiteralParser.parseNumericIpBytes("127.0.0.1", requirePublicUnicast = false)!!,
                            ),
                        )
                    } else {
                        throw UnknownHostException(host)
                    }
                }

                val candidate127002Bytes =
                    IpLiteralParser.parseNumericIpBytes("127.0.0.2", requirePublicUnicast = false)!!
                val candidate127003UnboundBytes =
                    IpLiteralParser.parseNumericIpBytes("127.0.0.3", requirePublicUnicast = false)!!

                val currentGeneration = AtomicLong(1L)
                var activePinned: PinnedRelayCandidate? = null
                var fallbackCount = 0

                val routeControllerStub = object : RelayRouteProvider {
                    override fun currentRouteForHost(host: String): ActiveRelayRoute {
                        return ActiveRelayRoute(
                            generationId = currentGeneration.get(),
                            pinnedCandidate = activePinned,
                        )
                    }

                    override fun fallbackRouteAfterCandidateFailure(
                        failedGenerationId: Long,
                        failedCandidateId: String,
                        failureBeforeSend: Boolean,
                    ): ActiveRelayRoute {
                        fallbackCount += 1
                        activePinned = null
                        return ActiveRelayRoute(
                            generationId = currentGeneration.incrementAndGet(),
                            pinnedCandidate = null,
                        )
                    }
                }

                val endpointUrl = "http://wenku8-relay.mewx.org:$sharedPort/v2/api"
                var sealCounter = 0
                val sealedCookies = mutableListOf<String?>()
                val transport = RelayHttpTransport(
                    routeProvider = routeControllerStub,
                    sessionCookieStore = cookieMemory,
                    systemDns = fakeSystemDns,
                    endpointConfiguredResolver = { true },
                    allowedRelayHostsProvider = { setOf("wenku8-relay.mewx.org") },
                    requestSealer = { rawAction, cookieHeader ->
                        sealCounter += 1
                        sealedCookies += cookieHeader
                        SealedRequest(
                            endpointUrl,
                            "application/octet-stream",
                            mapOf("X-WK8-Proto" to "2"),
                            "ENV:$sealCounter:$rawAction".toByteArray(StandardCharsets.UTF_8),
                        )
                    },
                )

                val rawQuery = "action=book&aid=1306"

                // 1. Default route: gzipped response + Set-Cookie PHPSESSID round-trip
                val gzippedPayload = gzipUtf8("<metadata>ok-gzip</metadata>")
                primaryServer.enqueue(
                    MockResponse.Builder()
                        .code(200)
                        .addHeader("Content-Encoding", "gzip")
                        .addHeader("Set-Cookie", "PHPSESSID=sess_abc_999; path=/; HttpOnly")
                        .body(Buffer().write(gzippedPayload))
                        .build(),
                )

                val res1 = transport.postSealedAction(rawQuery, isIdempotentReadOnly = true)
                assertTrue(res1 is RelayPostResult.Success)
                assertEquals(
                    "<metadata>ok-gzip</metadata>",
                    String((res1 as RelayPostResult.Success).bodyBytes, StandardCharsets.UTF_8),
                )
                assertEquals("sess_abc_999", cookieMemory.session)
                val poolGen1 = transport.activeConnectionPoolForTesting()
                assertNotNull(poolGen1)

                val recorded1 = primaryServer.takeRequest()
                assertEquals("/v2/api", recorded1.target)
                assertEquals("2", recorded1.headers["X-WK8-Proto"])
                assertTrue(recorded1.headers["Content-Type"].orEmpty().startsWith("application/octet-stream"))
                assertEquals("ENV:1:$rawQuery", recorded1.body?.utf8())
                assertNull(recorded1.headers["Cookie"])
                assertNull(sealedCookies[0])

                // 2. Pre-send failure on unbound candidate 127.0.0.3 (connection refused BEFORE requestHeadersStart):
                //    Even a NON-idempotent mutation (`isIdempotentReadOnly = false`) safely falls back once
                //    and mints a FRESH sealed envelope!
                currentGeneration.set(2L)
                activePinned = PinnedRelayCandidate(
                    candidateId = "cf-dead-presend",
                    relayHost = "wenku8-relay.mewx.org",
                    rawIpBytes = candidate127003UnboundBytes,
                )
                primaryServer.enqueue(
                    MockResponse.Builder()
                        .code(200)
                        .body("1")
                        .build(),
                )

                val mutationPreSendFallback = transport.postSealedAction(
                    rawActionQuery = rawQuery,
                    isIdempotentReadOnly = false,
                )
                assertTrue(mutationPreSendFallback is RelayPostResult.Success)
                assertEquals("1", String((mutationPreSendFallback as RelayPostResult.Success).bodyBytes, StandardCharsets.UTF_8))
                assertEquals(1, fallbackCount)
                assertEquals("Retry must mint a fresh envelope", 3, sealCounter)
                val poolAfterFallback = transport.activeConnectionPoolForTesting()
                assertNotSame(poolGen1, poolAfterFallback)

                val recorded2 = primaryServer.takeRequest()
                assertEquals("PHPSESSID=sess_abc_999", recorded2.headers["Cookie"])
                assertEquals("PHPSESSID=sess_abc_999", sealedCookies.last())
                assertEquals("ENV:3:$rawQuery", recorded2.body?.utf8())

                // 3. Post-send failure (`onResponseStart(CloseSocket)` AFTER requestHeadersStart):
                //    3a. Mutation (`isIdempotentReadOnly = false`) MUST NOT replay on primaryServer!
                currentGeneration.set(10L)
                activePinned = PinnedRelayCandidate(
                    candidateId = "cf-drop-postsend",
                    relayHost = "wenku8-relay.mewx.org",
                    rawIpBytes = candidate127002Bytes,
                )
                deadOrDroppingCandidateServer.enqueue(
                    MockResponse.Builder()
                        .onResponseStart(SocketEffect.CloseSocket())
                        .build(),
                )
                val primaryCountBeforeMutationDrop = primaryServer.requestCount
                val mutationDroppedResult = transport.postSealedAction(
                    rawActionQuery = rawQuery,
                    isIdempotentReadOnly = false,
                )
                assertTrue(
                    "Ambiguous post-send mutation must never replay",
                    mutationDroppedResult is RelayPostResult.NetworkFailure,
                )
                assertEquals(primaryCountBeforeMutationDrop, primaryServer.requestCount)
                assertNull("Failed candidate must still be revoked for subsequent calls", activePinned)

                //    3b. Audited read-only (`isIdempotentReadOnly = true`) DOES replay once on primaryServer!
                currentGeneration.set(20L)
                activePinned = PinnedRelayCandidate(
                    candidateId = "cf-drop-readonly",
                    relayHost = "wenku8-relay.mewx.org",
                    rawIpBytes = candidate127002Bytes,
                )
                deadOrDroppingCandidateServer.enqueue(
                    MockResponse.Builder()
                        .onResponseStart(SocketEffect.CloseSocket())
                        .build(),
                )
                primaryServer.enqueue(
                    MockResponse.Builder()
                        .code(200)
                        .body("<result>replayed-readonly-ok</result>")
                        .build(),
                )
                val readOnlyReplayResult = transport.postSealedAction(
                    rawActionQuery = rawQuery,
                    isIdempotentReadOnly = true,
                )
                assertTrue(readOnlyReplayResult is RelayPostResult.Success)
                assertEquals(
                    "<result>replayed-readonly-ok</result>",
                    String((readOnlyReplayResult as RelayPostResult.Success).bodyBytes, StandardCharsets.UTF_8),
                )

                // 4. HTTP 500 application error on pinned candidate: does NOT rotate candidate IP or replay!
                currentGeneration.set(30L)
                activePinned = PinnedRelayCandidate(
                    candidateId = "cf-http-500",
                    relayHost = "wenku8-relay.mewx.org",
                    rawIpBytes = candidate127002Bytes,
                )
                val fallbacksBefore500 = fallbackCount
                deadOrDroppingCandidateServer.enqueue(
                    MockResponse.Builder()
                        .code(500)
                        .body("upstream error")
                        .build(),
                )
                val http500Result = transport.postSealedAction(
                    rawActionQuery = rawQuery,
                    isIdempotentReadOnly = true,
                )
                assertTrue(http500Result is RelayPostResult.NetworkFailure)
                assertEquals("HTTP 500 must not trigger candidate rotation", fallbacksBefore500, fallbackCount)
                assertEquals("cf-http-500", activePinned?.candidateId)
            }
        }
    }

    @Test
    fun legacyRelayWorker500FallsBackToColdGetAndReusesConnectionOnSubsequentSamples() = runBlocking {
        MockWebServer().use { server ->
            server.start(InetAddress.getByName("127.0.0.1"), 0)

            val endpoint = (
                DiagnosticsEndpointConfig.parseAndValidate(
                    rawBaseUrl = "http://wenku8-relay.mewx.org:${server.port}/",
                    allowCleartextForLocalTests = true,
                ) as DiagnosticsEndpointResolution.Available
                ).endpoint

            val fakeDns = Dns { host ->
                if (host == "wenku8-relay.mewx.org") {
                    listOf(
                        InetAddress.getByAddress(
                            host,
                            IpLiteralParser.parseNumericIpBytes("127.0.0.1", requirePublicUnicast = false)!!,
                        ),
                    )
                } else {
                    throw UnknownHostException(host)
                }
            }

            // Sample #01 preliminary POST /__diagnostics/latency -> Cloudflare Worker 500 ("Something went wrong....")
            server.enqueue(
                MockResponse.Builder()
                    .code(500)
                    .addHeader("cf-ray", "a5c236683ef3e7e8-SYD")
                    .addHeader("cf-placement", "remote-TPE")
                    .body("Something went wrong....")
                    .build(),
            )
            // Sample #01 automatic cold GET / -> 302 redirect on placed Worker
            server.enqueue(
                MockResponse.Builder()
                    .code(302)
                    .addHeader("Location", "https://buymeacoffee.com/mewx")
                    .addHeader("cf-ray", "a5c2473da8ad62aa-SYD")
                    .addHeader("cf-placement", "remote-TPE")
                    .build(),
            )
            // Sample #02 cached legacy GET / -> 302 on warm reused socket
            server.enqueue(
                MockResponse.Builder()
                    .code(302)
                    .addHeader("Location", "https://buymeacoffee.com/mewx")
                    .addHeader("cf-ray", "a5c2479999999999-SYD")
                    .addHeader("cf-placement", "remote-TPE")
                    .build(),
            )

            val nowMono = AtomicLong(50_000L)
            val sharedPool = ConnectionPool(5, 60, TimeUnit.SECONDS)
            val probeTransport = OkHttpProbeTransport(
                systemDns = fakeDns,
                monotonicClockMillis = { nowMono.addAndGet(12L) },
            )
            val arm = ProbeArmConfig(
                armId = "legacy-arm",
                dnsPolicy = ProbeDnsPolicy.SystemDefault,
                connectionPool = sharedPool,
            )

            val first = probeTransport.executeProbe(
                endpoint = endpoint,
                armConfig = arm,
                sampleIndex = 1,
                explicitNonce = "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa",
            )
            assertTrue("Legacy relay Worker must succeed via GET / fallback", first.succeeded)
            assertEquals(302, first.httpStatusCode)
            assertFalse("Sample #01 must measure a genuine cold socket after evicting preliminary POST", first.connectionReused)
            assertEquals(1, first.connectAttemptCount)
            assertEquals(OkHttpProbeTransport.LEGACY_RELAY_PROBE_SCHEMA_V1, first.serverPayload?.schema)
            assertEquals("SYD", first.serverPayload?.ingressColo)
            assertEquals("placed-relay:remote-TPE", first.serverPayload?.endpointRole)

            val reqPost = server.takeRequest()
            assertEquals("POST", reqPost.method)
            assertEquals("/__diagnostics/latency", reqPost.target)

            val reqGet1 = server.takeRequest()
            assertEquals("GET", reqGet1.method)
            assertEquals("/", reqGet1.target)
            assertNull(reqGet1.headers["Cookie"])

            val second = probeTransport.executeProbe(
                endpoint = endpoint,
                armConfig = arm,
                sampleIndex = 2,
                explicitNonce = "bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb",
            )
            assertTrue(second.succeeded)
            assertTrue("Sample #02 must reuse the warm keep-alive connection", second.connectionReused)
            assertEquals(0, second.connectAttemptCount)
            assertEquals("SYD", second.serverPayload?.ingressColo)

            val reqGet2 = server.takeRequest()
            assertEquals("GET", reqGet2.method)
            assertEquals("/", reqGet2.target)
            assertEquals("No second POST should be sent while legacy cache TTL is active", 3, server.requestCount)
        }

        // Verify a generic non-Cloudflare HTTP 500 without relay markers does NOT fallback to GET /
        MockWebServer().use { plain500Server ->
            plain500Server.start(InetAddress.getByName("127.0.0.1"), 0)
            val plainEndpoint = (
                DiagnosticsEndpointConfig.parseAndValidate(
                    rawBaseUrl = "http://mewx-android.wenku8.app:${plain500Server.port}/",
                    allowCleartextForLocalTests = true,
                ) as DiagnosticsEndpointResolution.Available
                ).endpoint
            val fakeDns2 = Dns { host ->
                listOf(
                    InetAddress.getByAddress(
                        host,
                        IpLiteralParser.parseNumericIpBytes("127.0.0.1", requirePublicUnicast = false)!!,
                    ),
                )
            }
            plain500Server.enqueue(
                MockResponse.Builder()
                    .code(500)
                    .body("plain origin internal error")
                    .build(),
            )
            val probeTransport2 = OkHttpProbeTransport(systemDns = fakeDns2)
            val failed = probeTransport2.executeProbe(
                endpoint = plainEndpoint,
                armConfig = ProbeArmConfig(),
                sampleIndex = 1,
            )
            assertFalse(failed.succeeded)
            assertEquals(500, failed.httpStatusCode)
            assertEquals(ProbeErrorCategory.HTTP_STATUS_ERROR, failed.errorCategory)
            assertEquals(1, plain500Server.requestCount)
        }
    }

    @Test
    fun mainThreadSafeCancelAndPoolEvictionOffloadWorkOffAndroidMainLooper() {
        // Robolectric unit tests execute on Android's Main Looper by default.
        assertSame(Looper.getMainLooper(), Looper.myLooper())

        var dispatchedCancelCount = 0
        var cancelRanInlineOnCaller = false
        val recordingExecutor = java.util.concurrent.Executor { runnable ->
            dispatchedCancelCount += 1
            val worker = Thread {
                // Must execute off the Android Main Looper!
                assertNotSame(Looper.getMainLooper(), Looper.myLooper())
                runnable.run()
            }
            worker.start()
            worker.join(2_000L)
        }

        val dummyClient = OkHttpProbeTransport.defaultSharedBaseOkHttpClient()
        val dummyCall: Call = dummyClient.newCall(
            Request.Builder().url("https://wenku8-relay.mewx.org/").build(),
        )
        OkHttpProbeTransport.cancelCallSafely(dummyCall, recordingExecutor)
        assertEquals(1, dispatchedCancelCount)
        assertTrue(dummyCall.isCanceled())
        assertFalse(cancelRanInlineOnCaller)

        var dispatchedEvictCount = 0
        val evictExecutor = java.util.concurrent.Executor { runnable ->
            dispatchedEvictCount += 1
            val worker = Thread {
                assertNotSame(Looper.getMainLooper(), Looper.myLooper())
                runnable.run()
            }
            worker.start()
            worker.join(2_000L)
        }
        val pool = ConnectionPool(5, 60, TimeUnit.SECONDS)
        OkHttpProbeTransport.evictPoolSafely(pool, evictExecutor)
        assertEquals(1, dispatchedEvictCount)
    }

    @Test
    fun relayHttpTransportHandlesZeroByteAndEmptyGzipBodiesWithoutTrippingFallback() = runBlocking {
        MockWebServer().use { server ->
            server.start(InetAddress.getByName("127.0.0.1"), 0)
            val port = server.port

            val cookieMemory = object : WenkuSessionCookieStore {
                override fun getPhpSessionId(): String = ""
                override fun setPhpSessionId(sessionId: String) = Unit
            }
            val fakeSystemDns = Dns { host ->
                if (host == "wenku8-relay.mewx.org") {
                    listOf(
                        InetAddress.getByAddress(
                            host,
                            IpLiteralParser.parseNumericIpBytes("127.0.0.1", requirePublicUnicast = false)!!,
                        ),
                    )
                } else {
                    throw UnknownHostException(host)
                }
            }

            var fallbackCount = 0
            val pinnedCandidate = PinnedRelayCandidate(
                candidateId = "cf-loopback",
                relayHost = "wenku8-relay.mewx.org",
                rawIpBytes = IpLiteralParser.parseNumericIpBytes("127.0.0.1", requirePublicUnicast = false)!!,
            )
            val routeProvider = object : RelayRouteProvider {
                override fun currentRouteForHost(host: String): ActiveRelayRoute {
                    return ActiveRelayRoute(generationId = 1L, pinnedCandidate = pinnedCandidate)
                }

                override fun fallbackRouteAfterCandidateFailure(
                    failedGenerationId: Long,
                    failedCandidateId: String,
                    failureBeforeSend: Boolean,
                ): ActiveRelayRoute {
                    fallbackCount += 1
                    return ActiveRelayRoute(generationId = 2L, pinnedCandidate = null)
                }
            }

            val endpointUrl = "http://wenku8-relay.mewx.org:$port/v2/api"
            val transport = RelayHttpTransport(
                routeProvider = routeProvider,
                sessionCookieStore = cookieMemory,
                systemDns = fakeSystemDns,
                endpointConfiguredResolver = { true },
                allowedRelayHostsProvider = { setOf("wenku8-relay.mewx.org") },
                requestSealer = { rawAction, _ ->
                    SealedRequest(
                        endpointUrl,
                        "application/octet-stream",
                        mapOf("X-WK8-Proto" to "2"),
                        rawAction.toByteArray(StandardCharsets.UTF_8),
                    )
                },
            )

            val rawQuery = "action=book&do=text&aid=4358&cid=183108"

            // 1. Upstream HTTP 200 with 0-byte body (exact relay behavior for aid=4358 cid=183108)
            server.enqueue(
                MockResponse.Builder()
                    .code(200)
                    .body(Buffer())
                    .build(),
            )
            val plainEmpty = transport.postSealedAction(rawQuery, isIdempotentReadOnly = true)
            assertTrue("HTTP 200 with 0 bytes must return Success(empty)", plainEmpty is RelayPostResult.Success)
            assertEquals(0, (plainEmpty as RelayPostResult.Success).bodyBytes.size)
            assertEquals(0, fallbackCount)

            // 2. HTTP 200 with Content-Encoding: gzip and a truly 0-byte raw stream (must NOT throw EOFException)
            server.enqueue(
                MockResponse.Builder()
                    .code(200)
                    .addHeader("Content-Encoding", "gzip")
                    .body(Buffer())
                    .build(),
            )
            val emptyRawGzip = transport.postSealedAction(rawQuery, isIdempotentReadOnly = true)
            assertTrue("Zero-byte stream with Content-Encoding: gzip must return Success(empty)", emptyRawGzip is RelayPostResult.Success)
            assertEquals(0, (emptyRawGzip as RelayPostResult.Success).bodyBytes.size)
            assertEquals(0, fallbackCount)

            // 3. HTTP 200 with Content-Encoding: gzip and a valid gzip-compressed empty string
            server.enqueue(
                MockResponse.Builder()
                    .code(200)
                    .addHeader("Content-Encoding", "gzip")
                    .body(Buffer().write(gzipUtf8("")))
                    .build(),
            )
            val validEmptyGzip = transport.postSealedAction(rawQuery, isIdempotentReadOnly = true)
            assertTrue("Valid empty gzip payload must decode to Success(empty)", validEmptyGzip is RelayPostResult.Success)
            assertEquals(0, (validEmptyGzip as RelayPostResult.Success).bodyBytes.size)
            assertEquals(0, fallbackCount)
            assertEquals(3, server.requestCount)
        }
    }

    @Test
    fun relayHttpTransportHandlesClockSkewRetry426UpgradeRequired403SoftHintAndNoRedirects(): Unit = runBlocking {
        MockWebServer().use { server ->
            server.start(InetAddress.getByName("127.0.0.1"), 0)
            val endpointUrl = "http://wenku8-relay.mewx.org:${server.port}/v2/api"

            val fakeSystemDns = Dns { host ->
                if (host == "wenku8-relay.mewx.org") {
                    listOf(
                        InetAddress.getByAddress(
                            host,
                            IpLiteralParser.parseNumericIpBytes("127.0.0.1", requirePublicUnicast = false)!!,
                        ),
                    )
                } else {
                    throw UnknownHostException(host)
                }
            }

            var fallbackCount = 0
            val pinnedCandidate = PinnedRelayCandidate(
                candidateId = "cf-control-check",
                relayHost = "wenku8-relay.mewx.org",
                rawIpBytes = IpLiteralParser.parseNumericIpBytes("127.0.0.1", requirePublicUnicast = false)!!,
            )
            val routeProvider = object : RelayRouteProvider {
                override fun currentRouteForHost(host: String): ActiveRelayRoute =
                    ActiveRelayRoute(generationId = 1L, pinnedCandidate = pinnedCandidate)

                override fun fallbackRouteAfterCandidateFailure(
                    failedGenerationId: Long,
                    failedCandidateId: String,
                    failureBeforeSend: Boolean,
                ): ActiveRelayRoute {
                    fallbackCount += 1
                    return ActiveRelayRoute(generationId = 2L, pinnedCandidate = null)
                }
            }

            var sealAttempt = 0
            val syncedServerTimes = mutableListOf<Long>()
            val upgradeSignals = mutableListOf<Pair<Int?, String?>>()
            val softHints = mutableListOf<Int?>()

            val transport = RelayHttpTransport(
                routeProvider = routeProvider,
                sessionCookieStore = org.mewx.wenku8.data.remote.transport.InMemorySessionCookieStore(),
                systemDns = fakeSystemDns,
                endpointConfiguredResolver = { true },
                allowedRelayHostsProvider = { setOf("wenku8-relay.mewx.org") },
                requestSealer = { rawAction, _ ->
                    sealAttempt += 1
                    SealedRequest(
                        endpointUrl,
                        "application/octet-stream",
                        mapOf("X-WK8-Proto" to "2"),
                        "ATTEMPT#$sealAttempt:$rawAction".toByteArray(StandardCharsets.UTF_8),
                    )
                },
                serverClockOffsetUpdater = { syncedServerTimes += it },
                onUpgradeRequired = { minCode, minName -> upgradeSignals += (minCode to minName) },
                onSoftUpdateHint = { minCode -> softHints += minCode },
            )

            // 1. 401 CLOCK_SKEW self-heals by syncing serverTimeMs and retrying ONCE with a fresh sealed envelope
            server.enqueue(
                MockResponse.Builder()
                    .code(401)
                    .body("""{"error":"CLOCK_SKEW","serverTimeMs":1780000001234}""")
                    .build(),
            )
            server.enqueue(
                MockResponse.Builder()
                    .code(200)
                    .addHeader("X-WK8-Update-Hint", "1")
                    .addHeader("X-WK8-Min-Version", "108")
                    .body("<ok>healed</ok>")
                    .build(),
            )
            val skewRes = transport.postSealedAction("action=book&aid=1", isIdempotentReadOnly = false)
            assertTrue(skewRes is RelayPostResult.Success)
            assertEquals("<ok>healed</ok>", String((skewRes as RelayPostResult.Success).bodyBytes, StandardCharsets.UTF_8))
            assertEquals(listOf(1780000001234L), syncedServerTimes)
            assertEquals(listOf<Int?>(108), softHints)
            assertEquals("Clock-skew retry must not rotate candidate IP", 0, fallbackCount)
            val reqA = server.takeRequest()
            val reqB = server.takeRequest()
            assertEquals("ATTEMPT#1:action=book&aid=1", reqA.body?.utf8())
            assertEquals("ATTEMPT#2:action=book&aid=1", reqB.body?.utf8())

            // 2. Two consecutive 401 CLOCK_SKEW responses stop after bounded 1 retry -> AuthRejected
            server.enqueue(
                MockResponse.Builder()
                    .code(401)
                    .body("""{"error":"CLOCK_SKEW","serverTimeMs":1780000009999}""")
                    .build(),
            )
            server.enqueue(
                MockResponse.Builder()
                    .code(401)
                    .body("""{"error":"CLOCK_SKEW","serverTimeMs":1780000010000}""")
                    .build(),
            )
            val boundedSkew = transport.postSealedAction("action=book&aid=2", isIdempotentReadOnly = true)
            assertEquals(RelayPostResult.AuthRejected, boundedSkew)
            assertEquals(0, fallbackCount)
            server.takeRequest()
            server.takeRequest()

            // 3. HTTP 426 Upgrade Required -> invokes callback, returns UpgradeRequired, NEVER rotates or retries
            server.enqueue(
                MockResponse.Builder()
                    .code(426)
                    .body("""{"error":"SCHEME_RETIRED","minVersionCode":105,"minVersionName":"2.0.5"}""")
                    .build(),
            )
            val upgradeRes = transport.postSealedAction("action=book&aid=3", isIdempotentReadOnly = true)
            assertEquals(RelayPostResult.UpgradeRequired(105, "2.0.5"), upgradeRes)
            assertEquals(listOf(105 to "2.0.5"), upgradeSignals)
            assertEquals("HTTP 426 must never trigger candidate IP rotation", 0, fallbackCount)
            server.takeRequest()

            // 4. HTTP 403 Forbidden -> AuthRejected without candidate rotation
            server.enqueue(MockResponse.Builder().code(403).body("""{"error":"AUTH_FAILED"}""").build())
            assertEquals(
                RelayPostResult.AuthRejected,
                transport.postSealedAction("action=book&aid=4", isIdempotentReadOnly = true),
            )
            assertEquals(0, fallbackCount)
            server.takeRequest()

            // 5. HTTP 302 Redirect -> followRedirects(false) refuses to leak sealed body/cookie to Location target
            server.enqueue(
                MockResponse.Builder()
                    .code(302)
                    .addHeader("Location", "http://127.0.0.1:${server.port}/evil")
                    .build(),
            )
            val redirectRes = transport.postSealedAction("action=book&aid=5", isIdempotentReadOnly = true)
            assertTrue(redirectRes is RelayPostResult.NetworkFailure)
            assertEquals(0, fallbackCount)
            server.takeRequest()
        }
    }

    @Test
    fun okHttpProbeTransportClassifiesGranularTlsFailuresAndSanitizesRootCauseType() {
        val hostnameMismatch = SSLPeerUnverifiedException(
            "Hostname mewx-android.wenku8.app not verified against 45.90.28.0",
        )
        assertEquals(
            ProbeErrorCategory.TLS_HOSTNAME_MISMATCH,
            OkHttpProbeTransport.classifyProbeIoException(
                error = hostnameMismatch,
                wasCanceled = false,
                sawRequestHeadersStart = false,
                sawConnectionAcquired = false,
            ),
        )
        assertEquals(
            "SSLPeerUnverifiedException",
            OkHttpProbeTransport.extractSafeRootCauseType(hostnameMismatch),
        )

        val untrustedAnchor = SSLHandshakeException("Handshake failed").apply {
            initCause(
                CertificateException(
                    CertPathValidatorException("Trust anchor for certification path not found"),
                ),
            )
        }
        assertEquals(
            ProbeErrorCategory.TLS_CERT_UNTRUSTED,
            OkHttpProbeTransport.classifyProbeIoException(
                error = untrustedAnchor,
                wasCanceled = false,
                sawRequestHeadersStart = false,
                sawConnectionAcquired = false,
            ),
        )
        assertEquals(
            "CertPathValidatorException",
            OkHttpProbeTransport.extractSafeRootCauseType(untrustedAnchor),
        )

        val untrustedBuilder = SSLHandshakeException("PKIX failure").apply {
            initCause(CertPathBuilderException("unable to find valid certification path"))
        }
        assertEquals(
            ProbeErrorCategory.TLS_CERT_UNTRUSTED,
            OkHttpProbeTransport.classifyProbeIoException(
                error = untrustedBuilder,
                wasCanceled = false,
                sawRequestHeadersStart = false,
                sawConnectionAcquired = false,
            ),
        )
        assertEquals(
            "CertPathBuilderException",
            OkHttpProbeTransport.extractSafeRootCauseType(untrustedBuilder),
        )

        // CertificateExpiredException / CertificateNotYetValidException must classify as TLS_CERT_TIME
        // even when nested inside CertPathValidatorException -> CertificateException!
        val expiredCert = SSLHandshakeException("Handshake failed").apply {
            initCause(
                CertPathValidatorException(
                    "Certificate expired",
                    CertificateExpiredException("NotAfter: 2025-01-01"),
                ),
            )
        }
        assertEquals(
            ProbeErrorCategory.TLS_CERT_TIME,
            OkHttpProbeTransport.classifyProbeIoException(
                error = expiredCert,
                wasCanceled = false,
                sawRequestHeadersStart = false,
                sawConnectionAcquired = false,
            ),
        )
        assertEquals(
            "CertificateExpiredException",
            OkHttpProbeTransport.extractSafeRootCauseType(expiredCert),
        )

        val notYetValidCert = SSLHandshakeException("Handshake failed").apply {
            initCause(CertificateNotYetValidException("NotBefore: 2030-01-01"))
        }
        assertEquals(
            ProbeErrorCategory.TLS_CERT_TIME,
            OkHttpProbeTransport.classifyProbeIoException(
                error = notYetValidCert,
                wasCanceled = false,
                sawRequestHeadersStart = false,
                sawConnectionAcquired = false,
            ),
        )
        assertEquals(
            "CertificateNotYetValidException",
            OkHttpProbeTransport.extractSafeRootCauseType(notYetValidCert),
        )

        val basicReasonExpired = SSLHandshakeException("Handshake failed").apply {
            initCause(
                CertPathValidatorException(
                    "expired",
                    null,
                    null,
                    -1,
                    CertPathValidatorException.BasicReason.EXPIRED,
                ),
            )
        }
        assertEquals(
            ProbeErrorCategory.TLS_CERT_TIME,
            OkHttpProbeTransport.classifyProbeIoException(
                error = basicReasonExpired,
                wasCanceled = false,
                sawRequestHeadersStart = false,
                sawConnectionAcquired = false,
            ),
        )

        val basicReasonNotYetValid = SSLHandshakeException("Handshake failed").apply {
            initCause(
                CertPathValidatorException(
                    "not yet valid",
                    null,
                    null,
                    -1,
                    CertPathValidatorException.BasicReason.NOT_YET_VALID,
                ),
            )
        }
        assertEquals(
            ProbeErrorCategory.TLS_CERT_TIME,
            OkHttpProbeTransport.classifyProbeIoException(
                error = basicReasonNotYetValid,
                wasCanceled = false,
                sawRequestHeadersStart = false,
                sawConnectionAcquired = false,
            ),
        )

        val resetDuringTls = SSLHandshakeException("Read error").apply {
            initCause(SocketException("Connection reset by peer"))
        }
        assertEquals(
            ProbeErrorCategory.TLS_FAILED,
            OkHttpProbeTransport.classifyProbeIoException(
                error = resetDuringTls,
                wasCanceled = false,
                sawRequestHeadersStart = false,
                sawConnectionAcquired = false,
            ),
        )
        assertEquals("SocketException", OkHttpProbeTransport.extractSafeRootCauseType(resetDuringTls))

        val protocolError = SSLProtocolException("SSL handshake aborted")
        assertEquals(
            ProbeErrorCategory.TLS_FAILED,
            OkHttpProbeTransport.classifyProbeIoException(
                error = protocolError,
                wasCanceled = false,
                sawRequestHeadersStart = false,
                sawConnectionAcquired = false,
            ),
        )
        assertEquals(
            "SSLProtocolException",
            OkHttpProbeTransport.extractSafeRootCauseType(protocolError),
        )

        // Anonymous exception class must not leak raw message or empty simpleName
        val anonymousIo = object : IOException("secret host 1.2.3.4") {}
        assertNull(OkHttpProbeTransport.extractSafeRootCauseType(anonymousIo))
    }

    @Test
    fun diagnosticsReportSummaryAndRedactedJsonStayConsistentAndPrivacySafe() {
        val vpnWifi = NetworkSnapshot(
            internalNetworkHandleKey = "wifi-secret-handle",
            isConnected = true,
            underlyingTransports = setOf(UnderlyingTransportKind.WIFI),
            isVpnActive = true,
            isMetered = false,
        )
        val failedSamples = listOf(
            ProbeSampleResult(
                sampleIndex = 1,
                armId = "default",
                candidateId = null,
                succeeded = false,
                httpStatusCode = null,
                retryAfterSeconds = null,
                errorCategory = ProbeErrorCategory.TLS_CERT_UNTRUSTED,
                fullResponseElapsedMs = 867L,
                responseHeadersStartMs = null,
                dnsDurationMs = 18L,
                tcpConnectDurationMs = 25L,
                tlsHandshakeDurationMs = 42L,
                connectionReused = false,
                connectAttemptCount = 2,
                observedProxyType = Proxy.Type.DIRECT,
                localSocketFamily = IpAddressFamily.IPV4,
                negotiatedProtocol = null,
                responseBodyBytesRead = 0,
                bodyComplete = false,
                serverPayload = null,
                observedEvents = listOf("callStart", "dnsStart", "dnsEnd(2)", "connectStart(DIRECT)", "secureConnectStart", "connectFailed"),
                errorCauseType = "CertPathValidatorException",
            ),
            ProbeSampleResult(
                sampleIndex = 2,
                armId = "default",
                candidateId = null,
                succeeded = false,
                httpStatusCode = null,
                retryAfterSeconds = null,
                errorCategory = ProbeErrorCategory.TLS_CERT_UNTRUSTED,
                fullResponseElapsedMs = 846L,
                responseHeadersStartMs = null,
                dnsDurationMs = 4L,
                tcpConnectDurationMs = 24L,
                tlsHandshakeDurationMs = 40L,
                connectionReused = false,
                connectAttemptCount = 1,
                observedProxyType = Proxy.Type.DIRECT,
                localSocketFamily = IpAddressFamily.IPV4,
                negotiatedProtocol = null,
                responseBodyBytesRead = 0,
                bodyComplete = false,
                serverPayload = null,
                observedEvents = listOf("callStart", "connectFailed"),
                errorCauseType = "CertPathValidatorException",
            ),
            ProbeSampleResult(
                sampleIndex = 3,
                armId = "default",
                candidateId = null,
                succeeded = false,
                httpStatusCode = null,
                retryAfterSeconds = null,
                errorCategory = ProbeErrorCategory.TLS_HOSTNAME_MISMATCH,
                fullResponseElapsedMs = 786L,
                responseHeadersStartMs = null,
                dnsDurationMs = 5L,
                tcpConnectDurationMs = 22L,
                tlsHandshakeDurationMs = 38L,
                connectionReused = false,
                connectAttemptCount = 1,
                observedProxyType = Proxy.Type.DIRECT,
                localSocketFamily = IpAddressFamily.IPV4,
                negotiatedProtocol = null,
                responseBodyBytesRead = 0,
                bodyComplete = false,
                serverPayload = null,
                observedEvents = listOf("callStart", "connectFailed"),
                errorCauseType = "SSLPeerUnverifiedException",
            ),
        )
        val failingReport = DiagnosticsReport(
            utcStartedAtIso = "2026-11-29T10:00:00Z",
            localTimezoneOffset = "+08:00",
            stopReason = DiagnosticsStopReason.COMPLETED,
            profileName = "quick_check_v1",
            appVersionName = "2.1.1",
            buildChannel = "github",
            androidApiLevel = 34,
            baselineNetwork = vpnWifi,
            networkTransitionInterrupted = false,
            targetHostname = "mewx-android.wenku8.app",
            endpointRole = "placed-relay",
            plannedSampleCount = 3,
            samples = failedSamples,
        )

        assertEquals(
            mapOf("tls_cert_untrusted" to 2, "tls_hostname_mismatch" to 1),
            failingReport.errorCounts,
        )
        assertEquals(
            listOf("CertPathValidatorException", "SSLPeerUnverifiedException"),
            failingReport.errorCauseTypes,
        )

        val jsonText = failingReport.toRedactedJsonString(optionalUserNote = "AdGuard + NextDNS")
        val json = JSONObject(jsonText)
        val summaryObj = json.getJSONObject("summary")
        val errorCountsJson = summaryObj.getJSONObject("errorCounts")
        assertEquals(2, errorCountsJson.getInt("tls_cert_untrusted"))
        assertEquals(1, errorCountsJson.getInt("tls_hostname_mismatch"))
        val samplesJson = json.getJSONArray("samples")
        assertEquals("CertPathValidatorException", samplesJson.getJSONObject(0).getString("errorCauseType"))
        assertEquals("SSLPeerUnverifiedException", samplesJson.getJSONObject(2).getString("errorCauseType"))
        assertFalse(jsonText.contains("wifi-secret-handle"))

        val plainSummary = failingReport.toPlainTextSummary(optionalUserNote = "AdGuard + NextDNS")
        assertTrue(plainSummary.contains("检测时间: 2026-11-29T10:00:00Z (+08:00)"))
        assertTrue(plainSummary.contains("应用版本: 2.1.1 (github) | Android API 34"))
        assertTrue(plainSummary.contains("目标主机: mewx-android.wenku8.app | 线路: 默认系统 DNS"))
        assertTrue(plainSummary.contains("网络环境: wifi | VPN=是 | 代理=否 | 计费=否"))
        assertTrue(plainSummary.contains("成功 / 尝试: 0 / 3 次 (结束原因: completed)"))
        assertTrue(
            plainSummary.contains(
                "失败分布: tls_cert_untrusted ×2, tls_hostname_mismatch ×1 (根因: CertPathValidatorException/SSLPeerUnverifiedException)",
            ),
        )
        assertTrue(plainSummary.contains("用户备注: AdGuard + NextDNS"))
        assertFalse(plainSummary.contains("wifi-secret-handle"))

        // Passing report: errorCounts is empty, summary omits 失败分布, shows pinned candidate, and
        // never leaks country/ASN on 1-tap copy without PreSharePrivacySheet.
        val passingReport = DiagnosticsReport(
            utcStartedAtIso = "2026-11-29T10:05:00Z",
            localTimezoneOffset = "+08:00",
            stopReason = DiagnosticsStopReason.COMPLETED,
            profileName = "quick_check_v1",
            appVersionName = "2.1.1",
            buildChannel = "github",
            androidApiLevel = 34,
            baselineNetwork = vpnWifi,
            networkTransitionInterrupted = false,
            targetHostname = "mewx-android.wenku8.app",
            endpointRole = "placed-relay",
            plannedSampleCount = 1,
            manifestRevision = "20261129-0430",
            activeCandidateId = "cf-v4-01",
            samples = listOf(
                ProbeSampleResult(
                    sampleIndex = 1,
                    armId = "pinned:cf-v4-01",
                    candidateId = "cf-v4-01",
                    succeeded = true,
                    httpStatusCode = 200,
                    retryAfterSeconds = null,
                    errorCategory = null,
                    fullResponseElapsedMs = 73L,
                    responseHeadersStartMs = 68L,
                    dnsDurationMs = null,
                    tcpConnectDurationMs = 20L,
                    tlsHandshakeDurationMs = 30L,
                    connectionReused = false,
                    connectAttemptCount = 1,
                    observedProxyType = Proxy.Type.DIRECT,
                    localSocketFamily = IpAddressFamily.IPV4,
                    negotiatedProtocol = "h2",
                    responseBodyBytesRead = 190,
                    bodyComplete = true,
                    serverPayload = ParsedServerProbePayload(
                        schema = OkHttpProbeTransport.PROBE_SCHEMA_V1,
                        nonce = "0123456789abcdef0123456789abcdef",
                        endpointRole = "placed-relay",
                        ingressColo = "KHH",
                        country = "TW",
                        asn = 3462L,
                        clientIpFamily = IpAddressFamily.IPV4,
                        httpProtocol = "HTTP/2",
                        transportRttMs = 15L,
                        transportRttSource = "tcp",
                        handlerElapsedMs = 1L,
                    ),
                    observedEvents = listOf("callStart", "callEnd"),
                ),
            ),
        )
        val passingSummary = passingReport.toPlainTextSummary()
        assertTrue(passingSummary.contains("目标主机: mewx-android.wenku8.app | 线路: 优选节点 cf-v4-01 (清单版本: 20261129-0430)"))
        assertTrue(passingSummary.contains("入境节点: KHH"))
        assertFalse(passingSummary.contains("失败分布"))
        assertFalse("1-tap plain summary must not disclose ASN", passingSummary.contains("3462"))
        assertFalse("1-tap plain summary must not disclose country code", passingSummary.contains("TW"))
        val passingJson = JSONObject(passingReport.toRedactedJsonString())
        assertEquals(0, passingJson.getJSONObject("summary").getJSONObject("errorCounts").length())
        assertTrue(passingJson.getJSONArray("samples").getJSONObject(0).isNull("errorCauseType"))
    }

    private fun gzipUtf8(text: String): ByteArray {
        val raw = ByteArrayOutputStream()
        GZIPOutputStream(raw).use { gzip ->
            gzip.write(text.toByteArray(StandardCharsets.UTF_8))
        }
        return raw.toByteArray()
    }
}
