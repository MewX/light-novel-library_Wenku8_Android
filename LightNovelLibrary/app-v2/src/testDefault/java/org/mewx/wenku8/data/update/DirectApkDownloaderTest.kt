package org.mewx.wenku8.data.update

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.SocketEffect
import okhttp3.Call
import okhttp3.Dns
import okhttp3.OkHttpClient
import okhttp3.Request
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.mewx.wenku8.data.remote.transport.ActiveCloudflareEdgeRoute
import org.mewx.wenku8.data.remote.transport.CloudflareAcceleratedCallFactory
import org.mewx.wenku8.data.remote.transport.CloudflareEdgeRouteProvider
import org.mewx.wenku8.data.repository.AppUpdateReleaseInfo
import java.net.InetAddress
import java.security.MessageDigest
import java.util.Locale

@OptIn(ExperimentalCoroutinesApi::class)
class DirectApkDownloaderTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var server: MockWebServer

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
    }

    @After
    fun tearDown() {
        server.close()
    }

    private fun sha256Hex(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        return buildString(64) {
            for (b in digest) append(String.format(Locale.ROOT, "%02x", b))
        }
    }

    private fun testPayload(size: Int, seed: Int = 7): ByteArray = ByteArray(size) { idx ->
        ((idx * 31 + seed) and 0xFF).toByte()
    }

    @Test
    fun fullDownloadVerifiesSha256PrunesOlderApksAndReusesVerifiedCacheHit() = runTest(UnconfinedTestDispatcher()) {
        val updatesDir = tempFolder.newFolder("updates_full")
        // Seed an older APK that should be pruned once v113 succeeds
        val oldApk = DirectApkDownloader.apkFileForVersion(updatesDir, 112).apply { writeBytes(byteArrayOf(1, 2, 3)) }
        val payload = testPayload(256 * 1024)
        val expectedHash = sha256Hex(payload)

        server.enqueue(
            MockResponse.Builder()
                .code(200)
                .body(Buffer().write(payload))
                .setHeader("Content-Length", payload.size.toString())
                .addHeader("ETag", "\"etag-113\"")
                .build(),
        )

        val host = server.hostName.lowercase(Locale.ROOT)
        val downloader = DirectApkDownloader(
            callFactory = OkHttpClient.Builder().followRedirects(false).build(),
            updatesDirProvider = { updatesDir },
            allowedHosts = setOf(host),
            allowCleartextForTesting = true,
            availableSpaceBytesProvider = { 500L * 1024L * 1024L },
            monotonicClockMillis = { 1_000L },
            ioDispatcher = UnconfinedTestDispatcher(),
        )
        val release = AppUpdateReleaseInfo(
            versionCode = 113,
            versionName = "2.2.3",
            apkUrl = server.url("/releases/wenku8-v2.2.3.113.apk").toString(),
            sha256 = expectedHash,
            sizeBytes = payload.size.toLong(),
        )

        val progressEvents = mutableListOf<Pair<Long, Long>>()
        val outcome = downloader.downloadVerifiedApk(release) { downloaded, total ->
            progressEvents.add(downloaded to total)
        }

        assertTrue(outcome is DirectApkDownloadOutcome.Success)
        val success = outcome as DirectApkDownloadOutcome.Success
        assertEquals(113, success.versionCode)
        assertEquals(expectedHash, success.sha256)
        assertArrayEquals(payload, success.apkFile.readBytes())
        assertFalse("Older superseded APK should be cleaned up", oldApk.exists())
        assertTrue(progressEvents.isNotEmpty())
        assertEquals(payload.size.toLong() to payload.size.toLong(), progressEvents.last())
        assertEquals(1, server.requestCount)

        // Second invocation reuses verified APK on disk with ZERO network requests
        val cachedOutcome = downloader.downloadVerifiedApk(release) { _, _ -> }
        assertTrue(cachedOutcome is DirectApkDownloadOutcome.Success)
        assertEquals(1, server.requestCount)
    }

    @Test
    fun truncatedStreamResumesWithRangeAndIfRange206WithoutLosingBytes() = runTest(UnconfinedTestDispatcher()) {
        val updatesDir = tempFolder.newFolder("updates_resume")
        val payload = testPayload(180 * 1024, seed = 19)
        val splitOffset = 70 * 1024
        val firstChunk = payload.copyOfRange(0, splitOffset)
        val secondChunk = payload.copyOfRange(splitOffset, payload.size)
        val expectedHash = sha256Hex(payload)

        // Attempt 1: server declares full length but disconnects after `firstChunk`
        server.enqueue(
            MockResponse.Builder()
                .code(200)
                .body(Buffer().write(firstChunk))
                .setHeader("Content-Length", payload.size.toString())
                .addHeader("ETag", "\"etag-resume\"")
                .onResponseEnd(SocketEffect.CloseSocket())
                .build(),
        )
        // Attempt 2: server serves 206 Partial Content for remaining range
        server.enqueue(
            MockResponse.Builder()
                .code(206)
                .body(Buffer().write(secondChunk))
                .setHeader("Content-Length", secondChunk.size.toString())
                .addHeader("Content-Range", "bytes $splitOffset-${payload.size - 1}/${payload.size}")
                .addHeader("ETag", "\"etag-resume\"")
                .build(),
        )

        val host = server.hostName.lowercase(Locale.ROOT)
        val downloader = DirectApkDownloader(
            callFactory = OkHttpClient.Builder().followRedirects(false).build(),
            updatesDirProvider = { updatesDir },
            allowedHosts = setOf(host),
            allowCleartextForTesting = true,
            availableSpaceBytesProvider = { 500L * 1024L * 1024L },
            monotonicClockMillis = { 2_000L },
            ioDispatcher = UnconfinedTestDispatcher(),
        )
        val release = AppUpdateReleaseInfo(
            versionCode = 114,
            versionName = "2.2.4",
            apkUrl = server.url("/releases/wenku8-v2.2.4.114.apk").toString(),
            sha256 = expectedHash,
            sizeBytes = payload.size.toLong(),
        )

        val outcome = downloader.downloadVerifiedApk(release) { _, _ -> }
        assertTrue(outcome is DirectApkDownloadOutcome.Success)
        assertArrayEquals(payload, (outcome as DirectApkDownloadOutcome.Success).apkFile.readBytes())

        val req1 = server.takeRequest()
        assertEquals(null, req1.headers["Range"])
        val req2 = server.takeRequest()
        assertEquals("bytes=$splitOffset-", req2.headers["Range"])
        assertEquals("\"etag-resume\"", req2.headers["If-Range"])
    }

    @Test
    fun range416AndEtagChange200RestartCleanlyFromZero() = runTest(UnconfinedTestDispatcher()) {
        val updatesDir = tempFolder.newFolder("updates_416")
        val payload = testPayload(64 * 1024, seed = 41)
        val expectedHash = sha256Hex(payload)

        // Pre-seed a `.part` + `.meta` for the same version/hash with stale etag
        DirectApkDownloader.partFileForVersion(updatesDir, 115).writeBytes(payload.copyOfRange(0, 1024))
        DirectApkDownloader.metaFileForVersion(updatesDir, 115).writeText(
            "versionCode=115\nsha256=$expectedHash\nsizeBytes=${payload.size}\netag=\"stale-etag\"\n",
        )

        // Server rejects range with 416, then serves fresh 200 full body
        server.enqueue(MockResponse.Builder().code(416).build())
        server.enqueue(
            MockResponse.Builder()
                .code(200)
                .body(Buffer().write(payload))
                .setHeader("Content-Length", payload.size.toString())
                .addHeader("ETag", "\"fresh-etag\"")
                .build(),
        )

        val host = server.hostName.lowercase(Locale.ROOT)
        val downloader = DirectApkDownloader(
            callFactory = OkHttpClient.Builder().followRedirects(false).build(),
            updatesDirProvider = { updatesDir },
            allowedHosts = setOf(host),
            allowCleartextForTesting = true,
            availableSpaceBytesProvider = { 500L * 1024L * 1024L },
            monotonicClockMillis = { 3_000L },
            ioDispatcher = UnconfinedTestDispatcher(),
        )
        val release = AppUpdateReleaseInfo(
            versionCode = 115,
            apkUrl = server.url("/releases/wenku8-v2.2.5.115.apk").toString(),
            sha256 = expectedHash,
            sizeBytes = payload.size.toLong(),
        )

        val outcome = downloader.downloadVerifiedApk(release) { _, _ -> }
        assertTrue(outcome is DirectApkDownloadOutcome.Success)
        assertArrayEquals(payload, (outcome as DirectApkDownloadOutcome.Success).apkFile.readBytes())
        assertEquals(2, server.requestCount)
    }

    @Test
    fun allMirrors404ReturnsArtifactSupersededOrMissingAndDeletesPartFiles() = runTest(UnconfinedTestDispatcher()) {
        val updatesDir = tempFolder.newFolder("updates_404")
        val expectedHash = sha256Hex("dummy".toByteArray())
        val partFile = DirectApkDownloader.partFileForVersion(updatesDir, 113).apply { writeBytes(byteArrayOf(9, 9)) }
        val metaFile = DirectApkDownloader.metaFileForVersion(updatesDir, 113).apply {
            writeText("versionCode=113\nsha256=$expectedHash\nsizeBytes=1000\netag=\"e\"\n")
        }

        server.enqueue(MockResponse.Builder().code(404).build())
        server.enqueue(MockResponse.Builder().code(410).build())

        val host = server.hostName.lowercase(Locale.ROOT)
        val downloader = DirectApkDownloader(
            callFactory = OkHttpClient.Builder().followRedirects(false).build(),
            updatesDirProvider = { updatesDir },
            allowedHosts = setOf(host),
            allowCleartextForTesting = true,
            availableSpaceBytesProvider = { 500L * 1024L * 1024L },
            ioDispatcher = UnconfinedTestDispatcher(),
        )
        val release = AppUpdateReleaseInfo(
            versionCode = 113,
            apkUrl = server.url("/releases/primary-113.apk").toString(),
            apkMirrorUrls = listOf(server.url("/releases/mirror-113.apk").toString()),
            sha256 = expectedHash,
            sizeBytes = 1000L,
        )

        val outcome = downloader.downloadVerifiedApk(release) { _, _ -> }
        assertEquals(DirectApkDownloadOutcome.ArtifactSupersededOrMissing, outcome)
        assertFalse(partFile.exists())
        assertFalse(metaFile.exists())
    }

    @Test
    fun sha256MismatchDeletesCorruptFileAndReturnsArtifactSupersededOrMissing() = runTest(UnconfinedTestDispatcher()) {
        val updatesDir = tempFolder.newFolder("updates_bad_hash")
        val actualBytes = testPayload(8192, seed = 5)
        val wrongHash = sha256Hex(testPayload(8192, seed = 99))

        server.enqueue(
            MockResponse.Builder()
                .code(200)
                .body(Buffer().write(actualBytes))
                .setHeader("Content-Length", actualBytes.size.toString())
                .build(),
        )

        val host = server.hostName.lowercase(Locale.ROOT)
        val downloader = DirectApkDownloader(
            callFactory = OkHttpClient.Builder().followRedirects(false).build(),
            updatesDirProvider = { updatesDir },
            allowedHosts = setOf(host),
            allowCleartextForTesting = true,
            availableSpaceBytesProvider = { 500L * 1024L * 1024L },
            ioDispatcher = UnconfinedTestDispatcher(),
        )
        val release = AppUpdateReleaseInfo(
            versionCode = 116,
            apkUrl = server.url("/releases/wenku8-v2.2.6.116.apk").toString(),
            sha256 = wrongHash,
            sizeBytes = actualBytes.size.toLong(),
        )

        val outcome = downloader.downloadVerifiedApk(release) { _, _ -> }
        assertEquals(DirectApkDownloadOutcome.ArtifactSupersededOrMissing, outcome)
        assertFalse(DirectApkDownloader.apkFileForVersion(updatesDir, 116).exists())
        assertFalse(DirectApkDownloader.partFileForVersion(updatesDir, 116).exists())
    }

    @Test
    fun untrustedRedirectHostIsRejectedWithoutFollowing() = runTest(UnconfinedTestDispatcher()) {
        val updatesDir = tempFolder.newFolder("updates_redirect")
        server.enqueue(
            MockResponse.Builder()
                .code(302)
                .addHeader("Location", "https://evil.example.com/malicious.apk")
                .build(),
        )

        val host = server.hostName.lowercase(Locale.ROOT)
        val downloader = DirectApkDownloader(
            callFactory = OkHttpClient.Builder().followRedirects(false).build(),
            updatesDirProvider = { updatesDir },
            allowedHosts = setOf(host),
            allowCleartextForTesting = true,
            availableSpaceBytesProvider = { 500L * 1024L * 1024L },
            ioDispatcher = UnconfinedTestDispatcher(),
        )
        val release = AppUpdateReleaseInfo(
            versionCode = 117,
            apkUrl = server.url("/releases/wenku8-v2.2.7.117.apk").toString(),
            sha256 = sha256Hex("x".toByteArray()),
            sizeBytes = 100L,
        )

        val outcome = downloader.downloadVerifiedApk(release) { _, _ -> }
        assertTrue(outcome is DirectApkDownloadOutcome.NetworkFailure)
        assertEquals("untrusted_redirect_host", (outcome as DirectApkDownloadOutcome.NetworkFailure).debugReason)
        assertEquals(1, server.requestCount)
    }

    @Test
    fun insufficientStorageAbortsBeforeAnyNetworkCall() = runTest(UnconfinedTestDispatcher()) {
        val updatesDir = tempFolder.newFolder("updates_low_disk")
        val host = server.hostName.lowercase(Locale.ROOT)
        val downloader = DirectApkDownloader(
            callFactory = OkHttpClient.Builder().followRedirects(false).build(),
            updatesDirProvider = { updatesDir },
            allowedHosts = setOf(host),
            allowCleartextForTesting = true,
            availableSpaceBytesProvider = { 10L * 1024L * 1024L }, // Only 10 MiB free
            ioDispatcher = UnconfinedTestDispatcher(),
        )
        val release = AppUpdateReleaseInfo(
            versionCode = 118,
            apkUrl = server.url("/releases/wenku8-v2.2.8.118.apk").toString(),
            sha256 = sha256Hex("x".toByteArray()),
            sizeBytes = 12L * 1024L * 1024L,
        )

        val outcome = downloader.downloadVerifiedApk(release) { _, _ -> }
        assertEquals(DirectApkDownloadOutcome.InsufficientStorage, outcome)
        assertEquals(0, server.requestCount)
    }

    @Test
    fun cloudflarePinnedIpv6MidBodyStallBypassesIpv6AndResumesOnSystemDns() = runTest(UnconfinedTestDispatcher()) {
        val updatesDir = tempFolder.newFolder("updates_cf_stall")
        val payload = testPayload(96 * 1024, seed = 77)
        val split = 32 * 1024
        val expectedHash = sha256Hex(payload)

        // First attempt over "pinned IPv6" truncates mid-body; second attempt over System DNS sends Range and finishes!
        server.enqueue(
            MockResponse.Builder()
                .code(200)
                .body(Buffer().write(payload.copyOfRange(0, split)))
                .setHeader("Content-Length", payload.size.toString())
                .addHeader("ETag", "\"etag-cf\"")
                .onResponseEnd(SocketEffect.CloseSocket())
                .build(),
        )
        server.enqueue(
            MockResponse.Builder()
                .code(206)
                .body(Buffer().write(payload.copyOfRange(split, payload.size)))
                .setHeader("Content-Length", (payload.size - split).toString())
                .addHeader("Content-Range", "bytes $split-${payload.size - 1}/${payload.size}")
                .addHeader("ETag", "\"etag-cf\"")
                .build(),
        )

        // Bind a fake public-looking hostname `dl.wenku8.app` to local MockWebServer IP for both pinned & system DNS.
        // Use a fake 16-byte IPv6-mapped address (`::ffff:127.0.0.1`) so CloudflareAcceleratedCallFactory
        // treats the active edge route as IPv6 (`rawIpBytes.size == 16`) while connecting locally!
        val loopbackBytes = InetAddress.getByName("127.0.0.1").address
        val ipv4MappedV6Bytes = byteArrayOf(
            0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0xFF.toByte(), 0xFF.toByte(),
            loopbackBytes[0], loopbackBytes[1], loopbackBytes[2], loopbackBytes[3],
        )
        val cfFactory = CloudflareAcceleratedCallFactory(
            baseOkHttpClient = OkHttpClient.Builder().build(),
            edgeRouteProvider = CloudflareEdgeRouteProvider {
                ActiveCloudflareEdgeRoute(
                    generationId = 1L,
                    candidateId = "v6-test",
                    rawIpBytes = ipv4MappedV6Bytes,
                )
            },
            systemDns = Dns { listOf(InetAddress.getByAddress(it, loopbackBytes)) },
            monotonicClockMillis = { 10_000L },
        )

        val downloader = DirectApkDownloader(
            callFactory = cfFactory,
            updatesDirProvider = { updatesDir },
            allowedHosts = setOf("dl.wenku8.app"),
            allowCleartextForTesting = true,
            availableSpaceBytesProvider = { 500L * 1024L * 1024L },
            monotonicClockMillis = { 10_000L },
            ioDispatcher = UnconfinedTestDispatcher(),
        )
        val release = AppUpdateReleaseInfo(
            versionCode = 119,
            apkUrl = "http://dl.wenku8.app:${server.port}/releases/wenku8-v2.2.9.119.apk",
            sha256 = expectedHash,
            sizeBytes = payload.size.toLong(),
        )

        val outcome = downloader.downloadVerifiedApk(release) { _, _ -> }
        assertTrue(outcome is DirectApkDownloadOutcome.Success)
        assertTrue(
            "Mid-body stall on IPv6 pinned edge must engage IPv6 bulk bypass",
            cfFactory.isIpv6EdgeCurrentlyBypassed(),
        )
        assertArrayEquals(payload, (outcome as DirectApkDownloadOutcome.Success).apkFile.readBytes())
        assertEquals(2, server.requestCount)
    }

    @Test
    fun downloadTreatsCloudflareHtmlSpaFallbackAsSupersededOrMissing() = runTest(UnconfinedTestDispatcher()) {
        val updatesDir = tempFolder.newFolder("updates_spa_html")
        val htmlBody = "<!doctype html><html><body>Wenku8 SPA</body></html>"
        server.enqueue(
            MockResponse.Builder()
                .code(200)
                .setHeader("Content-Type", "text/html; charset=utf-8")
                .body(htmlBody)
                .build(),
        )
        server.enqueue(
            MockResponse.Builder()
                .code(200)
                .setHeader("Content-Type", "text/html; charset=utf-8")
                .body(htmlBody)
                .build(),
        )

        val downloader = DirectApkDownloader(
            callFactory = OkHttpClient.Builder().followRedirects(false).build(),
            updatesDirProvider = { updatesDir },
            allowedHosts = setOf(server.hostName.lowercase(Locale.ROOT)),
            allowCleartextForTesting = true,
            availableSpaceBytesProvider = { 500L * 1024L * 1024L },
            ioDispatcher = UnconfinedTestDispatcher(),
        )
        val release = AppUpdateReleaseInfo(
            versionCode = 120,
            apkUrl = server.url("/releases/primary-120.apk").toString(),
            apkMirrorUrls = listOf(server.url("/releases/mirror-120.apk").toString()),
            sha256 = "a".repeat(64),
            sizeBytes = 12_567_147L,
        )

        val outcome = downloader.downloadVerifiedApk(release) { _, _ -> }
        assertEquals(DirectApkDownloadOutcome.ArtifactSupersededOrMissing, outcome)
        assertEquals(2, server.requestCount)
        assertFalse(DirectApkDownloader.apkFileForVersion(updatesDir, 120).exists())
        assertFalse(DirectApkDownloader.partFileForVersion(updatesDir, 120).exists())
    }

    @Test
    fun evictedPartFileBeforePromoteRecoversOnRetryWithoutUncaughtException() = runTest(UnconfinedTestDispatcher()) {
        val updatesDir = tempFolder.newFolder("updates_evicted_part_retry")
        val payload = testPayload(64 * 1024, seed = 21)
        val expectedHash = sha256Hex(payload)

        // Attempt 1 downloads full payload, then `.part` vanishes right before promotion;
        // Attempt 2 re-downloads cleanly and succeeds.
        repeat(2) {
            server.enqueue(
                MockResponse.Builder()
                    .code(200)
                    .body(Buffer().write(payload))
                    .setHeader("Content-Length", payload.size.toString())
                    .build(),
            )
        }

        var promoteHookCalls = 0
        val downloader = DirectApkDownloader(
            callFactory = OkHttpClient.Builder().followRedirects(false).build(),
            updatesDirProvider = { updatesDir },
            allowedHosts = setOf(server.hostName.lowercase(Locale.ROOT)),
            allowCleartextForTesting = true,
            availableSpaceBytesProvider = { 500L * 1024L * 1024L },
            ioDispatcher = UnconfinedTestDispatcher(),
        ).apply {
            beforePromoteHookForTesting = { partFile, _ ->
                promoteHookCalls++
                if (promoteHookCalls == 1) {
                    assertTrue(partFile.delete())
                }
            }
        }
        val release = AppUpdateReleaseInfo(
            versionCode = 121,
            apkUrl = server.url("/releases/wenku8-v2.3.1.121.apk").toString(),
            sha256 = expectedHash,
            sizeBytes = payload.size.toLong(),
        )

        val outcome = downloader.downloadVerifiedApk(release) { _, _ -> }
        assertTrue("Downloader must recover cleanly on retry, was $outcome", outcome is DirectApkDownloadOutcome.Success)
        val success = outcome as DirectApkDownloadOutcome.Success
        assertArrayEquals(payload, success.apkFile.readBytes())
        assertEquals(2, promoteHookCalls)
        assertEquals(2, server.requestCount)
    }

    @Test
    fun persistentMissingPartFileDuringPromoteReturnsStructuredFailureInsteadOfCrashing() =
        runTest(UnconfinedTestDispatcher()) {
            val updatesDir = tempFolder.newFolder("updates_evicted_part_fail")
            val payload = testPayload(32 * 1024, seed = 33)
            val expectedHash = sha256Hex(payload)

            repeat(3) {
                server.enqueue(
                    MockResponse.Builder()
                        .code(200)
                        .body(Buffer().write(payload))
                        .setHeader("Content-Length", payload.size.toString())
                        .build(),
                )
            }

            val downloader = DirectApkDownloader(
                callFactory = OkHttpClient.Builder().followRedirects(false).build(),
                updatesDirProvider = { updatesDir },
                allowedHosts = setOf(server.hostName.lowercase(Locale.ROOT)),
                allowCleartextForTesting = true,
                availableSpaceBytesProvider = { 500L * 1024L * 1024L },
                ioDispatcher = UnconfinedTestDispatcher(),
            ).apply {
                beforePromoteHookForTesting = { partFile, _ ->
                    partFile.delete()
                }
            }
            val release = AppUpdateReleaseInfo(
                versionCode = 122,
                apkUrl = server.url("/releases/wenku8-v2.3.2.122.apk").toString(),
                sha256 = expectedHash,
                sizeBytes = payload.size.toLong(),
            )

            val outcome = downloader.downloadVerifiedApk(release) { _, _ -> }
            assertTrue("Expected NetworkFailure instead of uncaught NoSuchFileException, got $outcome", outcome is DirectApkDownloadOutcome.NetworkFailure)
            assertEquals("promote_io_error", (outcome as DirectApkDownloadOutcome.NetworkFailure).debugReason)
            assertEquals(3, server.requestCount)
        }

    @Test
    fun missingPartFileReusesAlreadyVerifiedFinalApkWithoutExtraNetworkCall() =
        runTest(UnconfinedTestDispatcher()) {
            val updatesDir = tempFolder.newFolder("updates_evicted_part_reuse_final")
            val payload = testPayload(24 * 1024, seed = 45)
            val expectedHash = sha256Hex(payload)

            server.enqueue(
                MockResponse.Builder()
                    .code(200)
                    .body(Buffer().write(payload))
                    .setHeader("Content-Length", payload.size.toString())
                    .build(),
            )

            val downloader = DirectApkDownloader(
                callFactory = OkHttpClient.Builder().followRedirects(false).build(),
                updatesDirProvider = { updatesDir },
                allowedHosts = setOf(server.hostName.lowercase(Locale.ROOT)),
                allowCleartextForTesting = true,
                availableSpaceBytesProvider = { 500L * 1024L * 1024L },
                ioDispatcher = UnconfinedTestDispatcher(),
            ).apply {
                beforePromoteHookForTesting = { partFile, finalApkFile ->
                    // Simulate another process/job already promoting finalApkFile and removing `.part`.
                    finalApkFile.writeBytes(payload)
                    partFile.delete()
                }
            }
            val release = AppUpdateReleaseInfo(
                versionCode = 123,
                apkUrl = server.url("/releases/wenku8-v2.3.3.123.apk").toString(),
                sha256 = expectedHash,
                sizeBytes = payload.size.toLong(),
            )

            val outcome = downloader.downloadVerifiedApk(release) { _, _ -> }
            assertTrue("Expected Success reusing verified finalApkFile, got $outcome", outcome is DirectApkDownloadOutcome.Success)
            assertArrayEquals(payload, (outcome as DirectApkDownloadOutcome.Success).apkFile.readBytes())
            assertEquals(1, server.requestCount)
        }

    @Test
    fun concurrentDownloadsForSameReleaseSerializeCleanlyAndReuseVerifiedApk() = runBlocking {
        val updatesDir = tempFolder.newFolder("updates_concurrent_mutex")
        val payload = testPayload(96 * 1024, seed = 55)
        val expectedHash = sha256Hex(payload)

        server.enqueue(
            MockResponse.Builder()
                .code(200)
                .body(Buffer().write(payload))
                .setHeader("Content-Length", payload.size.toString())
                .build(),
        )

        val firstCallStarted = CompletableDeferred<Unit>()
        val baseClient = OkHttpClient.Builder().followRedirects(false).build()
        val delayingCallFactory = Call.Factory { request: Request ->
            firstCallStarted.complete(Unit)
            Thread.sleep(60L)
            baseClient.newCall(request)
        }

        val downloader = DirectApkDownloader(
            callFactory = delayingCallFactory,
            updatesDirProvider = { updatesDir },
            allowedHosts = setOf(server.hostName.lowercase(Locale.ROOT)),
            allowCleartextForTesting = true,
            availableSpaceBytesProvider = { 500L * 1024L * 1024L },
            ioDispatcher = Dispatchers.IO,
        )
        val release = AppUpdateReleaseInfo(
            versionCode = 124,
            apkUrl = server.url("/releases/wenku8-v2.3.3.124.apk").toString(),
            sha256 = expectedHash,
            sizeBytes = payload.size.toLong(),
        )

        val job1 = async(Dispatchers.IO) { downloader.downloadVerifiedApk(release) { _, _ -> } }
        firstCallStarted.await()
        val job2 = async(Dispatchers.IO) { downloader.downloadVerifiedApk(release) { _, _ -> } }

        val outcome1 = job1.await()
        val outcome2 = job2.await()
        assertTrue(outcome1 is DirectApkDownloadOutcome.Success)
        assertTrue(outcome2 is DirectApkDownloadOutcome.Success)
        assertArrayEquals(payload, (outcome1 as DirectApkDownloadOutcome.Success).apkFile.readBytes())
        assertArrayEquals(payload, (outcome2 as DirectApkDownloadOutcome.Success).apkFile.readBytes())
        assertEquals(
            "Mutex serialization must allow second caller to reuse verified APK with 0 extra HTTP requests",
            1,
            server.requestCount,
        )
    }
}
