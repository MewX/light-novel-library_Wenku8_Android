package org.mewx.wenku8.data.media

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import coil3.decode.DataSource
import coil3.disk.DiskCache
import coil3.network.HttpException
import coil3.network.NetworkResponse
import coil3.request.ErrorResult
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.ColorImage
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Path.Companion.toOkioPath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.mewx.wenku8.ui.reader.ArtbookImageFileResolver
import org.mewx.wenku8.ui.reader.ArtbookImageResolutionResult
import org.mewx.wenku8.ui.reader.shouldPreferSystemDnsOnArtbookRetry
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.CancellationException

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ImageLoadHealthMonitorAndRetryTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun coverFastTransportFailures_triggerAtThreeEvenWhileOtherCoversStayInFlight() {
        var nowMs = 1_000L
        val monitor = ImageLoadHealthMonitor(
            isOnlineProvider = { true },
            isAutoOptimizeEnabledProvider = { false },
            monoClockMs = { nowMs },
        )

        // Simulate LazyColumn queueing 6 covers concurrently
        for (aid in 101..106) {
            monitor.onLoadStarted("https://img.wenku8.com/image/0/$aid/${aid}s.jpg")
        }

        // First two fast transport failures do not prompt yet
        monitor.onLoadFailed("https://img.wenku8.com/image/0/101/101s.jpg", ImageLoadFailureKind.FAST_TRANSPORT_FAILURE)
        monitor.onLoadFailed("https://img.wenku8.com/image/0/102/102s.jpg", ImageLoadFailureKind.FAST_TRANSPORT_FAILURE)
        assertNull(monitor.activePrompt.value)

        // Duplicate failure for the same canonical cover (different scheme/mirror) must NOT count twice
        monitor.onLoadFailed("http://img.wenku8.cn/image/0/102/102s.jpg", ImageLoadFailureKind.FAST_TRANSPORT_FAILURE)
        assertNull(monitor.activePrompt.value)

        // 3rd distinct cover fast failure triggers immediately WITHOUT waiting for covers 104..106 inFlight to drain!
        monitor.onLoadFailed("https://img.wenku8.com/image/0/103/103s.jpg", ImageLoadFailureKind.FAST_TRANSPORT_FAILURE)
        val prompt = monitor.activePrompt.value
        assertNotNull(prompt)
        assertEquals(ImageAssetCategory.COVER, prompt!!.category)
        assertEquals(3, prompt.failedAssetCount)
        assertFalse(prompt.autoOptimizeAlreadyEnabled)
    }

    @Test
    fun coverTimeoutFailures_requireFourDistinctCovers_andReflectAutoOptimizeFlag() {
        var nowMs = 5_000L
        val monitor = ImageLoadHealthMonitor(
            isOnlineProvider = { true },
            isAutoOptimizeEnabledProvider = { true },
            monoClockMs = { nowMs },
        )

        monitor.onLoadFailed("https://img.wenku8.com/image/0/201/201s.jpg", ImageLoadFailureKind.TIMEOUT_FAILURE)
        monitor.onLoadFailed("https://img.wenku8.com/image/0/202/202s.jpg", ImageLoadFailureKind.TIMEOUT_FAILURE)
        monitor.onLoadFailed("https://img.wenku8.com/image/0/203/203s.jpg", ImageLoadFailureKind.TIMEOUT_FAILURE)
        assertNull("3 timeouts alone should wait for 4th distinct cover before prompting", monitor.activePrompt.value)

        monitor.onLoadFailed("https://img.wenku8.com/image/0/204/204s.jpg", ImageLoadFailureKind.TIMEOUT_FAILURE)
        val prompt = monitor.activePrompt.value
        assertNotNull(prompt)
        assertEquals(ImageAssetCategory.COVER, prompt!!.category)
        assertEquals(4, prompt.failedAssetCount)
        assertTrue(prompt.autoOptimizeAlreadyEnabled)
    }

    @Test
    fun slowNetworkImmunity_singleNetworkSuccessSuppressesPromptForSixtySecondsAndAutoDismissesActivePrompt() {
        var nowMs = 10_000L
        val monitor = ImageLoadHealthMonitor(
            isOnlineProvider = { true },
            isAutoOptimizeEnabledProvider = { false },
            monoClockMs = { nowMs },
        )

        // 1. One cover succeeds over the network -> slow network, NOT blocked
        monitor.onLoadSucceeded("https://img.wenku8.com/image/0/300/300s.jpg", fromNetwork = true)

        // Even if 5 other covers time out or fail within 60s, no prompt appears
        nowMs += 30_000L
        for (aid in 301..305) {
            monitor.onLoadFailed("https://img.wenku8.com/image/0/$aid/${aid}s.jpg", ImageLoadFailureKind.FAST_TRANSPORT_FAILURE)
        }
        assertNull("Recent network success must suppress prompts for 60s", monitor.activePrompt.value)

        // 2. Once 60s window expires, fresh failures DO trigger the prompt
        nowMs += 31_000L
        for (aid in 311..313) {
            monitor.onLoadFailed("https://img.wenku8.com/image/0/$aid/${aid}s.jpg", ImageLoadFailureKind.FAST_TRANSPORT_FAILURE)
        }
        assertNotNull(monitor.activePrompt.value)

        // 3. As soon as ANY cover succeeds over network, active prompt auto-dismisses immediately!
        monitor.onLoadSucceeded("https://img.wenku8.com/image/0/314/314s.jpg", fromNetwork = true)
        assertNull("Network recovery must auto-dismiss active prompt immediately", monitor.activePrompt.value)
    }

    @Test
    fun localDiskCacheHits_doNotMaskUncachedNetworkFailures() {
        val monitor = ImageLoadHealthMonitor(
            isOnlineProvider = { true },
            isAutoOptimizeEnabledProvider = { false },
            monoClockMs = { 20_000L },
        )

        // Bookshelf loads 10 cached covers from disk/memory (fromNetwork = false)
        for (aid in 1..10) {
            monitor.onLoadStarted("https://img.wenku8.com/image/0/$aid/${aid}s.jpg")
            monitor.onLoadSucceeded("https://img.wenku8.com/image/0/$aid/${aid}s.jpg", fromNetwork = false)
        }

        // User opens Latest tab where 3 uncached covers fail over network -> MUST trigger!
        monitor.onLoadFailed("https://img.wenku8.com/image/0/501/501s.jpg", ImageLoadFailureKind.FAST_TRANSPORT_FAILURE)
        monitor.onLoadFailed("https://img.wenku8.com/image/0/502/502s.jpg", ImageLoadFailureKind.FAST_TRANSPORT_FAILURE)
        monitor.onLoadFailed("https://img.wenku8.com/image/0/503/503s.jpg", ImageLoadFailureKind.FAST_TRANSPORT_FAILURE)
        assertNotNull("Local cache hits must NOT mask uncached network failures", monitor.activePrompt.value)
    }

    @Test
    fun illustrations_requireGlobalFailureWithNoInFlight_neverTriggerOnSingleFailedImage() {
        val monitor = ImageLoadHealthMonitor(
            isOnlineProvider = { true },
            isAutoOptimizeEnabledProvider = { false },
            monoClockMs = { 30_000L },
        )

        // Single illustration failing MUST NEVER prompt (global failures only)
        val illus1 = "https://pic.wenku8.com/pictures/3/3770/141001/1.jpg"
        val illus2 = "https://pic.777743.xyz/3/3770/141001/2.jpg"
        val illus3 = "https://pic.wenku8.cn/pictures/3/3770/141001/3.jpg"

        monitor.onLoadStarted(illus1)
        monitor.onLoadFailed(illus1, ImageLoadFailureKind.FAST_TRANSPORT_FAILURE)
        assertNull("Single failed illustration must never trigger prompt", monitor.activePrompt.value)

        // Start illus2 and illus3; illus2 fails while illus3 is still in-flight -> wait!
        monitor.onLoadStarted(illus2)
        monitor.onLoadStarted(illus3)
        monitor.onLoadFailed(illus2, ImageLoadFailureKind.TIMEOUT_FAILURE)
        assertNull("Must wait while another illustration is still in-flight", monitor.activePrompt.value)

        // When illus3 also fails and in-flight drains to 0 -> global illustration failure triggers!
        monitor.onLoadFailed(illus3, ImageLoadFailureKind.TIMEOUT_FAILURE)
        val prompt = monitor.activePrompt.value
        assertNotNull(prompt)
        assertEquals(ImageAssetCategory.ILLUSTRATION, prompt!!.category)
        assertEquals(3, prompt.failedAssetCount)
    }

    @Test
    fun ignoredFailures_offline404CancellationDiagnosticsRunningAndNonWenku_neverTriggerPrompt() {
        var online = false
        var diagnosticsRunning = false
        val monitor = ImageLoadHealthMonitor(
            isOnlineProvider = { online },
            isAutoOptimizeEnabledProvider = { false },
            isDiagnosticsRunningProvider = { diagnosticsRunning },
            monoClockMs = { 40_000L },
        )

        // 1. Device offline -> never prompt
        for (aid in 1..5) {
            monitor.onLoadFailed("https://img.wenku8.com/image/0/$aid/${aid}s.jpg", ImageLoadFailureKind.FAST_TRANSPORT_FAILURE)
        }
        assertNull(monitor.activePrompt.value)

        // 2. Online, but 404/410 and cancellation are IGNORED
        online = true
        assertEquals(ImageLoadFailureKind.IGNORED, ImageLoadHealthMonitor.classifyHttpStatus(404))
        assertEquals(ImageLoadFailureKind.IGNORED, ImageLoadHealthMonitor.classifyHttpStatus(410))
        assertEquals(ImageLoadFailureKind.FAST_TRANSPORT_FAILURE, ImageLoadHealthMonitor.classifyHttpStatus(502))
        assertEquals(ImageLoadFailureKind.FAST_TRANSPORT_FAILURE, ImageLoadHealthMonitor.classifyHttpStatus(403))
        assertEquals(ImageLoadFailureKind.IGNORED, ImageLoadHealthMonitor.classifyThrowable(CancellationException()))
        assertEquals(ImageLoadFailureKind.TIMEOUT_FAILURE, ImageLoadHealthMonitor.classifyThrowable(SocketTimeoutException("read timed out")))
        assertEquals(ImageLoadFailureKind.FAST_TRANSPORT_FAILURE, ImageLoadHealthMonitor.classifyThrowable(UnknownHostException("dns")))

        for (aid in 1..5) {
            monitor.onLoadStarted("https://img.wenku8.com/image/0/$aid/${aid}s.jpg")
            monitor.onLoadCancelled("https://img.wenku8.com/image/0/$aid/${aid}s.jpg")
            monitor.onLoadFailed("https://img.wenku8.com/image/0/$aid/${aid}s.jpg", ImageLoadFailureKind.IGNORED)
        }
        assertNull(monitor.activePrompt.value)

        // 3. Avatars & unrelated hosts are ignored
        assertNull(ImageLoadHealthMonitor.classifyAsset("https://avatar.wenku8.com/avatar.php?uid=1"))
        assertNull(ImageLoadHealthMonitor.classifyAsset("https://example.com/banner.jpg"))

        // 4. Already comparing/running diagnostics -> suppress prompt
        diagnosticsRunning = true
        for (aid in 11..15) {
            monitor.onLoadFailed("https://img.wenku8.com/image/0/$aid/${aid}s.jpg", ImageLoadFailureKind.FAST_TRANSPORT_FAILURE)
        }
        assertNull(monitor.activePrompt.value)
    }

    @Test
    fun sessionDismissal_persistsOnSameNetwork_andResetsOnNetworkTransitionAndCooldown() {
        var nowMs = 100_000L
        val monitor = ImageLoadHealthMonitor(
            isOnlineProvider = { true },
            isAutoOptimizeEnabledProvider = { false },
            monoClockMs = { nowMs },
        )

        for (aid in 1..3) {
            monitor.onLoadFailed("https://img.wenku8.com/image/0/$aid/${aid}s.jpg", ImageLoadFailureKind.FAST_TRANSPORT_FAILURE)
        }
        assertNotNull(monitor.activePrompt.value)

        // User dismisses -> stays silent even hours later on the SAME network
        monitor.dismissCurrentPromptForSession()
        assertNull(monitor.activePrompt.value)

        nowMs += 30L * 60_000L
        for (aid in 10..15) {
            monitor.onLoadFailed("https://img.wenku8.com/image/0/$aid/${aid}s.jpg", ImageLoadFailureKind.FAST_TRANSPORT_FAILURE)
        }
        assertNull("Dismissed prompt must never re-appear on the same network session", monitor.activePrompt.value)

        // Network switch (Wi-Fi -> 5G) resets dismissal & cooldown
        monitor.onNetworkTransition()
        for (aid in 20..22) {
            monitor.onLoadFailed("https://img.wenku8.com/image/0/$aid/${aid}s.jpg", ImageLoadFailureKind.FAST_TRANSPORT_FAILURE)
        }
        val promptAfterSwitch = monitor.activePrompt.value
        assertNotNull("Network transition must re-enable detection cleanly", promptAfterSwitch)

        // User accepts optimization action -> clears prompt; cooldown prevents immediate re-prompt within 15m
        monitor.onOptimizationActionTriggered()
        assertNull(monitor.activePrompt.value)
        nowMs += 5L * 60_000L
        for (aid in 30..33) {
            monitor.onLoadFailed("https://img.wenku8.com/image/0/$aid/${aid}s.jpg", ImageLoadFailureKind.FAST_TRANSPORT_FAILURE)
        }
        assertNull("15-minute cooldown must prevent rapid re-prompting", monitor.activePrompt.value)

        // After 15 minutes pass, new burst can prompt again
        nowMs += 11L * 60_000L
        for (aid in 40..42) {
            monitor.onLoadFailed("https://img.wenku8.com/image/0/$aid/${aid}s.jpg", ImageLoadFailureKind.FAST_TRANSPORT_FAILURE)
        }
        assertNotNull(monitor.activePrompt.value)
    }

    @Test
    fun staleFailureBurstExpiresAfterNinetySecondsOfInactivity() {
        var nowMs = 1_000L
        val monitor = ImageLoadHealthMonitor(
            isOnlineProvider = { true },
            isAutoOptimizeEnabledProvider = { false },
            monoClockMs = { nowMs },
        )

        monitor.onLoadFailed("https://img.wenku8.com/image/0/1/1s.jpg", ImageLoadFailureKind.FAST_TRANSPORT_FAILURE)
        monitor.onLoadFailed("https://img.wenku8.com/image/0/2/2s.jpg", ImageLoadFailureKind.FAST_TRANSPORT_FAILURE)
        assertNull(monitor.activePrompt.value)

        // 95 seconds pass -> earlier two isolated failures expire and do NOT combine with a later single failure
        nowMs += 95_000L
        monitor.onLoadFailed("https://img.wenku8.com/image/0/3/3s.jpg", ImageLoadFailureKind.FAST_TRANSPORT_FAILURE)
        assertNull("Expired failures from >90s ago must not sum with a new isolated failure", monitor.activePrompt.value)
    }

    @Test
    fun coilHealthEventListener_tracksNetworkVsDiskAndSelfHealsCorruptDiskCache() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val cacheDir = tempFolder.newFolder("coil_self_heal")
        val diskCache = DiskCache.Builder()
            .directory(cacheDir.toOkioPath())
            .maxSizeBytes(4L * 1024L * 1024L)
            .build()
        try {
            val monitor = ImageLoadHealthMonitor(
                isOnlineProvider = { true },
                isAutoOptimizeEnabledProvider = { false },
                monoClockMs = { 50_000L },
            )
            val factory = WenkuCoilHealthEventListener.Factory(
                healthMonitor = monitor,
                diskCacheProvider = { diskCache },
            )

            // Seed a poisoned HTML entry inside Coil DiskCache for cover 901
            val url1 = "https://img.wenku8.com/image/0/901/901s.jpg"
            val req1 = WenkuImageRequests.buildCoverImageRequest(context, 901, url1)!!
            val editor = diskCache.openEditor(req1.diskCacheKey!!)!!
            editor.data.toFile().writeText("<html>Captive Portal</html>")
            editor.commit()
            assertNotNull(diskCache.openSnapshot(req1.diskCacheKey!!)?.also { it.close() })

            // Simulate Coil failing to decode cover 901 -> MUST evict poisoned DiskCache entry AND report fast failure
            val l1 = factory.create(req1)
            l1.onStart(req1)
            l1.onError(req1, ErrorResult(image = null, request = req1, throwable = IllegalStateException("Unable to decode image")))
            assertNull(
                "Corrupt DiskCache entry must be self-healed on Coil decode error",
                diskCache.openSnapshot(req1.diskCacheKey!!)?.also { it.close() },
            )

            // Cover 902 fails with HTTP 503; Cover 903 fails with UnknownHostException -> 3 fast failures -> prompt!
            val req2 = WenkuImageRequests.buildCoverImageRequest(context, 902, "https://img.wenku8.com/image/0/902/902s.jpg")!!
            val l2 = factory.create(req2)
            l2.onStart(req2)
            l2.onError(req2, ErrorResult(image = null, request = req2, throwable = HttpException(NetworkResponse(code = 503))))

            val req3 = WenkuImageRequests.buildCoverImageRequest(context, 903, "https://img.wenku8.com/image/0/903/903s.jpg")!!
            val l3 = factory.create(req3)
            l3.onStart(req3)
            l3.onError(req3, ErrorResult(image = null, request = req3, throwable = UnknownHostException("blocked")))

            assertNotNull("3 Coil cover failures must trigger global prompt", monitor.activePrompt.value)

            // Disk cache hit (DataSource.DISK) must NOT dismiss the prompt
            val req4 = WenkuImageRequests.buildCoverImageRequest(context, 904, "https://img.wenku8.com/image/0/904/904s.jpg")!!
            val l4 = factory.create(req4)
            l4.onStart(req4)
            l4.onSuccess(req4, SuccessResult(image = ColorImage(0), request = req4, dataSource = DataSource.DISK))
            assertNotNull("Disk hit must not dismiss active network failure prompt", monitor.activePrompt.value)

            // Genuine network success (DataSource.NETWORK) MUST auto-dismiss immediately!
            val req5 = WenkuImageRequests.buildCoverImageRequest(context, 905, "https://img.wenku8.com/image/0/905/905s.jpg")!!
            val l5 = factory.create(req5)
            l5.onStart(req5)
            l5.onSuccess(req5, SuccessResult(image = ColorImage(0), request = req5, dataSource = DataSource.NETWORK))
            assertNull("Network success must auto-dismiss active prompt", monitor.activePrompt.value)
        } finally {
            diskCache.shutdown()
        }
    }

    @Test
    fun viewportAwareImageRetryState_reloadsOnlyVisibleFailedSlots_andPreservesCanonicalCacheKeys() {
        val context = ApplicationProvider.getApplicationContext<Context>()

        // 1. Coil ImageRequest equality distinguishes retryEpoch while keeping identical cache keys
        val reqEpoch0 = WenkuImageRequests.buildCoverImageRequest(context, 1306, "https://img.wenku8.com/image/1/1306/1306s.jpg", retryEpoch = 0L)!!
        val reqEpoch1 = WenkuImageRequests.buildCoverImageRequest(context, 1306, "https://img.wenku8.com/image/1/1306/1306s.jpg", retryEpoch = 1L)!!
        assertNotEquals("Bumping retryEpoch must produce a distinct ImageRequest for Coil AsyncImage", reqEpoch0, reqEpoch1)
        assertEquals(reqEpoch0.memoryCacheKey, reqEpoch1.memoryCacheKey)
        assertEquals(reqEpoch0.diskCacheKey, reqEpoch1.diskCacheKey)

        // 2. Visible already-succeeded slot NEVER reloads when route epoch bumps
        val succeededSlot = ViewportAwareImageRetryState(initialEpoch = 0L)
        succeededSlot.updateViewportVisibility(true)
        succeededSlot.onLoadSuccess()
        succeededSlot.onRouteEpochObserved(1L)
        assertEquals(0L, succeededSlot.appliedEpoch)

        // 3. Visible failed slot reloads IMMEDIATELY when route epoch bumps
        val visibleFailedSlot = ViewportAwareImageRetryState(initialEpoch = 0L)
        visibleFailedSlot.updateViewportVisibility(true)
        visibleFailedSlot.onLoadError()
        assertEquals(0L, visibleFailedSlot.appliedEpoch)
        visibleFailedSlot.onRouteEpochObserved(1L)
        assertEquals(1L, visibleFailedSlot.appliedEpoch)
        assertFalse(visibleFailedSlot.hasFailed)

        // 4. Off-screen failed slot NEVER reloads while off-screen, then reloads immediately upon entering viewport
        val offscreenFailedSlot = ViewportAwareImageRetryState(initialEpoch = 0L)
        offscreenFailedSlot.updateViewportVisibility(false)
        offscreenFailedSlot.onLoadError()
        offscreenFailedSlot.onRouteEpochObserved(2L)
        assertEquals("Off-screen failed slot must NOT reload while hidden", 0L, offscreenFailedSlot.appliedEpoch)
        offscreenFailedSlot.updateViewportVisibility(true)
        assertEquals("Off-screen failed slot must reload once scrolled/swiped into view", 2L, offscreenFailedSlot.appliedEpoch)

        // 5. In-flight race: route bumps while request is still running on old route, then old request fails -> retries!
        val inFlightRaceSlot = ViewportAwareImageRetryState(initialEpoch = 0L)
        inFlightRaceSlot.updateViewportVisibility(true)
        inFlightRaceSlot.onLoadingStarted()
        inFlightRaceSlot.onRouteEpochObserved(3L)
        assertEquals("Do not interrupt an in-flight request before it settles", 0L, inFlightRaceSlot.appliedEpoch)
        inFlightRaceSlot.onLoadError()
        assertEquals("Stale in-flight failure on visible slot must immediately retry on newer route", 3L, inFlightRaceSlot.appliedEpoch)
    }

    @Test
    fun artbookRetryPolicy_andResolverHealthReporting_behaveAccurately() = runBlocking {
        // Bug 5 regression check:
        // - Manual retry on SAME failed route epoch bypasses that pinned edge (`preferSystemDns = true`)
        assertTrue(
            shouldPreferSystemDnsOnArtbookRetry(
                isUserRetry = true,
                isAutoRouteRetry = false,
                lastFailedRouteEpoch = 1L,
                currentRouteEpoch = 1L,
            ),
        )
        // - Manual retry AFTER optimization activated a NEW route epoch uses the new preferred edge (`preferSystemDns = false`)
        assertFalse(
            shouldPreferSystemDnsOnArtbookRetry(
                isUserRetry = true,
                isAutoRouteRetry = false,
                lastFailedRouteEpoch = 0L,
                currentRouteEpoch = 1L,
            ),
        )
        assertFalse(
            shouldPreferSystemDnsOnArtbookRetry(
                isUserRetry = true,
                isAutoRouteRetry = false,
                lastFailedRouteEpoch = 1L,
                currentRouteEpoch = 2L,
            ),
        )
        // - Automatic route-epoch retry ALWAYS uses the newly activated preferred edge (`preferSystemDns = false`)
        assertFalse(
            shouldPreferSystemDnsOnArtbookRetry(
                isUserRetry = true,
                isAutoRouteRetry = true,
                lastFailedRouteEpoch = 1L,
                currentRouteEpoch = 1L,
            ),
        )

        // Resolver health reporting check: HTTP 404 ignored, 2 timeouts trigger global illustration prompt
        val context = ApplicationProvider.getApplicationContext<Context>()
        val emptyAssetRoot = tempFolder.newFolder("artbook_health_assets")
        val monitor = ImageLoadHealthMonitor(
            isOnlineProvider = { true },
            isAutoOptimizeEnabledProvider = { false },
            monoClockMs = { 70_000L },
        )

        val notFoundFactory = OkHttpClient.Builder()
            .addInterceptor { chain ->
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_2)
                    .code(404)
                    .message("Not Found")
                    .body("".toResponseBody())
                    .build()
            }
            .build()
        val timeoutFactory = OkHttpClient.Builder()
            .addInterceptor { _ ->
                throw SocketTimeoutException("read timed out")
            }
            .build()

        // Two 404s must NOT trigger optimization prompt
        for (i in 1..2) {
            val res = ArtbookImageFileResolver.resolveWithDiagnostics(
                context = context,
                imageUrl = "https://pic.wenku8.com/pictures/3/3770/141001/404_$i.jpg",
                assetRoots = listOf(emptyAssetRoot),
                forceNetworkRefresh = true,
                callFactoryOverride = notFoundFactory,
                offlineCheckOverride = { false },
                imageLoadHealthMonitor = monitor,
            )
            assertTrue(res is ArtbookImageResolutionResult.Failure)
        }
        assertNull("HTTP 404 illustrations must never trigger optimization prompt", monitor.activePrompt.value)

        // Two real timeouts DO trigger global illustration prompt
        for (i in 1..2) {
            val res = ArtbookImageFileResolver.resolveWithDiagnostics(
                context = context,
                imageUrl = "https://pic.wenku8.com/pictures/3/3770/141001/timeout_$i.jpg",
                assetRoots = listOf(emptyAssetRoot),
                forceNetworkRefresh = true,
                callFactoryOverride = timeoutFactory,
                offlineCheckOverride = { false },
                imageLoadHealthMonitor = monitor,
            )
            assertTrue(res is ArtbookImageResolutionResult.Failure)
        }
        assertEquals(ImageAssetCategory.ILLUSTRATION, monitor.activePrompt.value?.category)
    }

    @Test
    fun captivePortalWifi_suppressesOptimizationPrompt_andTransitionsCleanlyAfterPortalSignIn() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as android.net.ConnectivityManager
        val activeNetwork = cm.activeNetwork
        assertNotNull(activeNetwork)

        val captiveCaps = org.robolectric.shadows.ShadowNetworkCapabilities.newInstance()
        val shadowCaps = org.robolectric.Shadows.shadowOf(captiveCaps)
        shadowCaps.addTransportType(android.net.NetworkCapabilities.TRANSPORT_WIFI)
        shadowCaps.addCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET)
        shadowCaps.addCapability(android.net.NetworkCapabilities.NET_CAPABILITY_CAPTIVE_PORTAL)
        org.robolectric.Shadows.shadowOf(cm).setNetworkCapabilities(activeNetwork, captiveCaps)

        val networkMonitor = org.mewx.wenku8.data.remote.diagnostics.DiagnosticsNetworkMonitor(context)
        val captiveSnapshot = networkMonitor.currentSnapshot()
        assertTrue(captiveSnapshot.isConnected)
        assertTrue(captiveSnapshot.isCaptivePortal)
        assertFalse(
            "Captive portal Wi-Fi must not be treated as usable for Cloudflare route optimization",
            captiveSnapshot.isUsableForOptimizationPrompt,
        )

        val healthMonitor = ImageLoadHealthMonitor(
            isOnlineProvider = { networkMonitor.currentSnapshot().isUsableForOptimizationPrompt },
            isAutoOptimizeEnabledProvider = { false },
            monoClockMs = { 120_000L },
        )

        // While stuck behind captive portal login page, cover failures must NOT prompt Cloudflare optimization!
        for (aid in 1..4) {
            healthMonitor.onLoadFailed(
                "https://img.wenku8.com/image/0/$aid/${aid}s.jpg",
                ImageLoadFailureKind.FAST_TRANSPORT_FAILURE,
            )
        }
        assertNull("Captive portal failures must not suggest network optimization", healthMonitor.activePrompt.value)

        // User signs into Wi-Fi portal -> NET_CAPABILITY_CAPTIVE_PORTAL clears -> genuine transition detected!
        shadowCaps.removeCapability(android.net.NetworkCapabilities.NET_CAPABILITY_CAPTIVE_PORTAL)
        val signedInSnapshot = networkMonitor.currentSnapshot()
        assertFalse(signedInSnapshot.isCaptivePortal)
        assertTrue(signedInSnapshot.isUsableForOptimizationPrompt)
        assertTrue(
            "Clearing NET_CAPABILITY_CAPTIVE_PORTAL must register as a network transition",
            signedInSnapshot.hasTransitionedFrom(captiveSnapshot),
        )

        healthMonitor.onNetworkTransition()
        for (aid in 10..12) {
            healthMonitor.onLoadFailed(
                "https://img.wenku8.com/image/0/$aid/${aid}s.jpg",
                ImageLoadFailureKind.FAST_TRANSPORT_FAILURE,
            )
        }
        assertNotNull("After portal login, real route blockage should prompt normally", healthMonitor.activePrompt.value)
    }
}
