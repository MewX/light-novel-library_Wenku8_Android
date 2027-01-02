package org.mewx.wenku8.ui.detail

import android.app.Activity
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.os.Looper
import android.view.View
import android.widget.FrameLayout
import androidx.test.core.app.ApplicationProvider
import com.google.android.libraries.ads.mobile.sdk.banner.AdSize
import com.google.android.libraries.ads.mobile.sdk.banner.AdView
import com.google.android.libraries.ads.mobile.sdk.banner.BannerAd
import com.google.android.libraries.ads.mobile.sdk.banner.BannerAdEventCallback
import com.google.android.libraries.ads.mobile.sdk.banner.BannerAdRefreshCallback
import com.google.android.libraries.ads.mobile.sdk.banner.BannerAdRequest
import com.google.android.libraries.ads.mobile.sdk.common.PreloadCallback
import com.google.android.libraries.ads.mobile.sdk.common.PreloadConfiguration
import com.google.android.libraries.ads.mobile.sdk.common.ResponseInfo
import com.google.android.libraries.ads.mobile.sdk.common.VideoController
import com.google.android.libraries.ads.mobile.sdk.initialization.InitializationConfig
import kotlinx.coroutines.runBlocking
import org.chromium.net.impl.JavaCronetEngine
import org.chromium.net.impl.JavaCronetProvider
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mewx.wenku8.util.GoogleServicesHelper
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ServerSupportBannerPreloaderTest {

    private lateinit var appContext: Context
    private lateinit var activity: Activity
    private lateinit var fakeClient: FakeBannerPreloaderClient
    private var initCalls = 0
    private var fakeMonoClockMs = 10_000L

    @Before
    fun setUp() {
        appContext = ApplicationProvider.getApplicationContext()
        activity = Robolectric.buildActivity(Activity::class.java).create().get()
        initCalls = 0
        fakeMonoClockMs = 10_000L
        ServerSupportAdInitializer.resetForTests()
        ServerSupportAdInitializer.testInitAction = { _, onComplete ->
            initCalls += 1
            onComplete()
        }
        ServerSupportBannerPreloader.resetForTests()
        fakeClient = FakeBannerPreloaderClient()
        ServerSupportBannerPreloader.client = fakeClient
        ServerSupportBannerPreloader.isOnlineProvider = { true }
        ServerSupportBannerPreloader.isGmsReadyProvider = { true }
        ServerSupportBannerPreloader.isDebugBuildProvider = { false }
        ServerSupportBannerPreloader.monotonicTimeMsProvider = { fakeMonoClockMs }
        testBindPreloadedAdAction = null
        deferredAdTeardownPoster = null
    }

    @After
    fun tearDown() {
        testBindPreloadedAdAction = null
        deferredAdTeardownPoster = null
        GoogleServicesHelper.resetForTests()
        ServerSupportBannerPreloader.resetForTests()
        ServerSupportAdInitializer.resetForTests()
    }

    @Test
    fun ensurePreloading_strictlyFailClosedWithoutConsentOfflineOrNonGms() = runBlocking {
        // 1. Without consent: zero SDK init, zero preloader starts
        assertFalse(
            ServerSupportBannerPreloader.ensurePreloading(
                context = appContext,
                placement = InlineBannerPlacement.NOVEL_DETAIL_STANDARD,
                availableWidthDp = 380,
                canRequestAds = false,
            ),
        )
        assertEquals(0, initCalls)
        assertEquals(0, fakeClient.startCalls.size)

        // 2. Offline: zero SDK init, zero preloader starts
        ServerSupportBannerPreloader.isOnlineProvider = { false }
        assertFalse(
            ServerSupportBannerPreloader.ensurePreloading(
                context = appContext,
                placement = InlineBannerPlacement.NOVEL_DETAIL_STANDARD,
                availableWidthDp = 380,
                canRequestAds = true,
            ),
        )
        assertEquals(0, initCalls)
        assertEquals(0, fakeClient.startCalls.size)

        // 3. Non-GMS device: zero SDK init, zero preloader starts
        ServerSupportBannerPreloader.isOnlineProvider = { true }
        ServerSupportBannerPreloader.isGmsReadyProvider = { false }
        assertFalse(
            ServerSupportBannerPreloader.ensurePreloading(
                context = appContext,
                placement = InlineBannerPlacement.DISCOVERY_FEED_INLINE,
                availableWidthDp = 380,
                canRequestAds = true,
            ),
        )
        assertEquals(0, initCalls)
        assertEquals(0, fakeClient.startCalls.size)
    }

    @Test
    fun ensurePreloading_isIdempotentWithinWidthToleranceAndReconfiguresOnLargeWidthShift() = runBlocking {
        assertTrue(
            ServerSupportBannerPreloader.ensurePreloading(
                context = appContext,
                placement = InlineBannerPlacement.NOVEL_DETAIL_STANDARD,
                availableWidthDp = 380,
                canRequestAds = true,
            ),
        )
        assertEquals(1, initCalls)
        assertEquals(1, fakeClient.startCalls.size)
        val firstCall = fakeClient.startCalls.single()
        assertEquals(
            ServerSupportBannerPreloader.preloadIdFor(InlineBannerPlacement.NOVEL_DETAIL_STANDARD),
            firstCall.preloadId,
        )
        assertEquals(3, firstCall.config.bufferSize)
        val firstRequest = firstCall.config.request as BannerAdRequest
        assertEquals(ServerSupportAdConstants.PRODUCTION_BANNER_AD_UNIT_ID, firstRequest.adUnitId)
        assertEquals(380, firstRequest.adSize.width)

        // Small width delta (< 48dp): idempotent no-op
        assertTrue(
            ServerSupportBannerPreloader.ensurePreloading(
                context = appContext,
                placement = InlineBannerPlacement.NOVEL_DETAIL_STANDARD,
                availableWidthDp = 400,
                canRequestAds = true,
            ),
        )
        assertEquals(1, fakeClient.startCalls.size)
        assertEquals(0, fakeClient.destroyedIds.size)

        // Significant width shift (>= 48dp, e.g., rotation / tablet pane): destroys old & restarts
        assertTrue(
            ServerSupportBannerPreloader.ensurePreloading(
                context = appContext,
                placement = InlineBannerPlacement.NOVEL_DETAIL_STANDARD,
                availableWidthDp = 520,
                canRequestAds = true,
            ),
        )
        assertEquals(1, fakeClient.destroyedIds.size)
        assertEquals(2, fakeClient.startCalls.size)
        val secondRequest = fakeClient.startCalls.last().config.request as BannerAdRequest
        assertEquals(520, secondRequest.adSize.width)
    }

    @Test
    fun pollReadyAd_postReadingLargeStopsPreloaderImmediatelyToPreventCooldownRefill() = runBlocking {
        val placement = InlineBannerPlacement.NOVEL_DETAIL_POST_READING_LARGE
        val preloadId = ServerSupportBannerPreloader.preloadIdFor(placement)
        assertTrue(
            ServerSupportBannerPreloader.ensurePreloading(
                context = appContext,
                placement = placement,
                availableWidthDp = 380,
                canRequestAds = true,
            ),
        )
        val fakeAd = FakeBannerAd(ServerSupportAdConstants.PRODUCTION_POST_READING_LARGE_BANNER_AD_UNIT_ID)
        fakeClient.enqueueAd(preloadId, fakeAd)

        // Mismatched width skips polling stale-width creative
        assertNull(
            ServerSupportBannerPreloader.pollReadyAd(
                placement = placement,
                requestedWidthDp = 700,
                canRequestAds = true,
            ),
        )
        assertTrue(ServerSupportBannerPreloader.isPlacementPreloading(placement))

        // Matching width polls the ad AND tears down the one-shot preloader immediately
        val polled = ServerSupportBannerPreloader.pollReadyAd(
            placement = placement,
            requestedWidthDp = 380,
            canRequestAds = true,
        )
        assertSame(fakeAd, polled)
        assertFalse(ServerSupportBannerPreloader.isPlacementPreloading(placement))
        assertTrue(fakeClient.destroyedIds.contains(preloadId))
        assertEquals(0, ServerSupportBannerPreloader.readyCount(placement))
    }

    @Test
    fun consentRevocation_destroysAllBufferedPreloadersAndRecycledAdsImmediately() = runBlocking {
        ServerSupportBannerPreloader.ensurePreloading(
            context = appContext,
            placement = InlineBannerPlacement.NOVEL_DETAIL_STANDARD,
            availableWidthDp = 380,
            canRequestAds = true,
        )
        ServerSupportBannerPreloader.ensurePreloading(
            context = appContext,
            placement = InlineBannerPlacement.DISCOVERY_FEED_INLINE,
            availableWidthDp = 380,
            canRequestAds = true,
        )
        val recycledAd = FakeBannerAd(ServerSupportAdConstants.PRODUCTION_BANNER_AD_UNIT_ID)
        ServerSupportBannerPreloader.recycleUnimpressedAd(
            placement = InlineBannerPlacement.NOVEL_DETAIL_STANDARD,
            widthDp = 380,
            bannerAd = recycledAd,
        )

        assertTrue(ServerSupportBannerPreloader.isPlacementPreloading(InlineBannerPlacement.NOVEL_DETAIL_STANDARD))
        assertTrue(ServerSupportBannerPreloader.isPlacementPreloading(InlineBannerPlacement.DISCOVERY_FEED_INLINE))
        // Total global buffer cap: 3 + 2 + 1 = 6 (matches Next-Gen SDK's 6-ad cap)
        assertEquals(3, ServerSupportBannerPreloader.defaultBufferSizeFor(InlineBannerPlacement.NOVEL_DETAIL_STANDARD))
        assertEquals(2, ServerSupportBannerPreloader.defaultBufferSizeFor(InlineBannerPlacement.DISCOVERY_FEED_INLINE))
        assertEquals(1, ServerSupportBannerPreloader.defaultBufferSizeFor(InlineBannerPlacement.NOVEL_DETAIL_POST_READING_LARGE))
        assertEquals(2, fakeClient.startCalls.last().config.bufferSize)
        assertEquals(1, ServerSupportBannerPreloader.readyCount(InlineBannerPlacement.NOVEL_DETAIL_STANDARD))

        ServerSupportBannerPreloader.onConsentStateChanged(canRequestAds = false)

        assertEquals(1, fakeClient.destroyAllCalls)
        assertTrue(recycledAd.destroyed)
        assertFalse(ServerSupportBannerPreloader.isPlacementPreloading(InlineBannerPlacement.NOVEL_DETAIL_STANDARD))
        assertFalse(ServerSupportBannerPreloader.isPlacementPreloading(InlineBannerPlacement.DISCOVERY_FEED_INLINE))
        assertEquals(0, ServerSupportBannerPreloader.readyCount(InlineBannerPlacement.NOVEL_DETAIL_STANDARD))
    }

    @Test
    fun readyCountFlow_tracksPreloadFillPollExhaustAndRecycledUnimpressedAds() = runBlocking {
        val placement = InlineBannerPlacement.NOVEL_DETAIL_STANDARD
        val preloadId = ServerSupportBannerPreloader.preloadIdFor(placement)
        assertEquals(0, ServerSupportBannerPreloader.readyCountFlow(placement).value)

        ServerSupportBannerPreloader.ensurePreloading(
            context = appContext,
            placement = placement,
            availableWidthDp = 380,
            canRequestAds = true,
        )
        val ad1 = FakeBannerAd(ServerSupportAdConstants.PRODUCTION_BANNER_AD_UNIT_ID)
        val ad2 = FakeBannerAd(ServerSupportAdConstants.PRODUCTION_BANNER_AD_UNIT_ID)
        fakeClient.enqueueAd(preloadId, ad1)
        fakeClient.enqueueAd(preloadId, ad2)
        // Simulate SDK PreloadCallback.onAdPreloaded notification
        fakeClient.notifyPreloaded(preloadId)
        assertEquals(2, ServerSupportBannerPreloader.readyCountFlow(placement).value)
        assertTrue(ServerSupportBannerPreloader.isAdReady(placement, requestedWidthDp = 380))

        // Poll 1 ad -> readyCount drops to 1
        assertSame(ad1, ServerSupportBannerPreloader.pollReadyAd(placement, 380, canRequestAds = true))
        assertEquals(1, ServerSupportBannerPreloader.readyCountFlow(placement).value)

        // Recycle ad1 (unimpressed) -> readyCount returns to 2 and next poll returns ad1 first
        ServerSupportBannerPreloader.recycleUnimpressedAd(placement, 380, ad1)
        assertEquals(2, ServerSupportBannerPreloader.readyCountFlow(placement).value)
        assertSame(ad1, ServerSupportBannerPreloader.pollReadyAd(placement, 380, canRequestAds = true))
        assertEquals(1, ServerSupportBannerPreloader.readyCountFlow(placement).value)

        // Expired recycled ad is destroyed instead of returned
        ServerSupportBannerPreloader.recycleUnimpressedAd(placement, 380, ad1)
        fakeMonoClockMs += ServerSupportBannerPreloader.RECYCLED_AD_TTL_MS + 1_000L
        assertSame(ad2, ServerSupportBannerPreloader.pollReadyAd(placement, 380, canRequestAds = true))
        assertTrue(ad1.destroyed)
        assertEquals(0, ServerSupportBannerPreloader.readyCountFlow(placement).value)
    }

    @Test
    fun startHolderBannerLoad_usesPreloadedBannerImmediatelyWithoutLiveNetworkRequest() = runBlocking {
        val placement = InlineBannerPlacement.NOVEL_DETAIL_STANDARD
        val preloadId = ServerSupportBannerPreloader.preloadIdFor(placement)
        ServerSupportBannerPreloader.ensurePreloading(
            context = appContext,
            placement = placement,
            availableWidthDp = 380,
            canRequestAds = true,
        )
        val fakeBannerAd = FakeBannerAd(ServerSupportAdConstants.PRODUCTION_BANNER_AD_UNIT_ID)
        fakeClient.enqueueAd(preloadId, fakeBannerAd)

        var registeredActivity: Activity? = null
        var registeredAd: BannerAd? = null
        val stubAdView = AdView(activity)
        testBindPreloadedAdAction = { _, act, ad ->
            registeredActivity = act
            registeredAd = ad
            stubAdView
        }

        val holder = NovelDetailBannerAdHolder(
            initialPhase = BannerAdLoadPhase.Loading,
            placement = placement,
        )
        startHolderBannerLoad(
            holder = holder,
            context = appContext,
            hostContext = activity,
            availableWidthDp = 380,
            canRequestAds = true,
        )

        assertEquals(BannerAdLoadPhase.Loaded, holder.phase)
        assertFalse(holder.loadInProgress)
        assertEquals(380, holder.loadedWidthDp)
        assertSame(stubAdView, holder.adView)
        assertSame(activity, registeredActivity)
        assertSame(fakeBannerAd, registeredAd)
        assertNotNull(holder.adView)
        // Standard placement remains active so BannerAdPreloader refills the next visit's slot
        assertTrue(ServerSupportBannerPreloader.isPlacementPreloading(placement))
    }

    @Test
    fun bindPreloadedBannerToHolder_cacheHitDisplaysImmediately_cacheMissStaysCollapsed_andUnimpressedRecycles() = runBlocking {
        val placement = InlineBannerPlacement.NOVEL_DETAIL_STANDARD
        val preloadId = ServerSupportBannerPreloader.preloadIdFor(placement)
        ServerSupportBannerPreloader.ensurePreloading(
            context = appContext,
            placement = placement,
            availableWidthDp = 380,
            canRequestAds = true,
        )

        // 1. Cache miss: holder starts Collapsed and stays Collapsed (zero blank placeholder)
        val missHolder = NovelDetailBannerAdHolder(
            initialPhase = BannerAdLoadPhase.Collapsed,
            placement = placement,
        )
        assertFalse(
            bindPreloadedBannerToHolder(
                holder = missHolder,
                hostContext = activity,
                availableWidthDp = 380,
                canRequestAds = true,
            ),
        )
        assertEquals(BannerAdLoadPhase.Collapsed, missHolder.phase)
        assertFalse(missHolder.shouldRenderVisibleCard)
        assertNull(missHolder.adView)

        // 2. Cache hit: holder transitions synchronously to Loaded with zero Loading state
        val ad1 = FakeBannerAd(ServerSupportAdConstants.PRODUCTION_BANNER_AD_UNIT_ID)
        fakeClient.enqueueAd(preloadId, ad1)
        val stubAdView1 = AdView(activity)
        testBindPreloadedAdAction = { _, _, _ -> stubAdView1 }

        val hitHolder = NovelDetailBannerAdHolder(
            initialPhase = BannerAdLoadPhase.Collapsed,
            placement = placement,
        )
        assertTrue(
            bindPreloadedBannerToHolder(
                holder = hitHolder,
                hostContext = activity,
                availableWidthDp = 380,
                canRequestAds = true,
            ),
        )
        assertEquals(BannerAdLoadPhase.Loaded, hitHolder.phase)
        assertTrue(hitHolder.shouldRenderVisibleCard)
        assertSame(stubAdView1, hitHolder.adView)
        assertFalse(hitHolder.hasRecordedImpression)

        // 3. Disposing BEFORE onAdImpression recycles ad1 back for the next detail screen!
        hitHolder.destroy(markDisposed = true, recycleIfUnimpressed = true)
        assertFalse(ad1.destroyed)
        assertEquals(1, ServerSupportBannerPreloader.readyCount(placement))

        val nextHolder = NovelDetailBannerAdHolder(
            initialPhase = BannerAdLoadPhase.Collapsed,
            placement = placement,
        )
        val stubAdView2 = AdView(activity)
        testBindPreloadedAdAction = { _, _, _ -> stubAdView2 }
        assertTrue(
            bindPreloadedBannerToHolder(
                holder = nextHolder,
                hostContext = activity,
                availableWidthDp = 380,
                canRequestAds = true,
            ),
        )
        assertSame(ad1, nextHolder.boundBannerAd)

        // 4. Disposing AFTER onAdImpression does NOT recycle ad1
        ad1.adEventCallback?.onAdImpression()
        assertTrue(nextHolder.hasRecordedImpression)
        nextHolder.destroy(markDisposed = true, recycleIfUnimpressed = true)
        assertEquals(0, ServerSupportBannerPreloader.readyCount(placement))
    }

    @Test
    fun discoveryFeedInlineAdPool_latchesCacheDecisionsPreservesAcrossDetailReturnAndClearsOnRefresh() = runBlocking {
        val placement = InlineBannerPlacement.DISCOVERY_FEED_INLINE
        val preloadId = ServerSupportBannerPreloader.preloadIdFor(placement)
        ServerSupportBannerPreloader.ensurePreloading(
            context = appContext,
            placement = placement,
            availableWidthDp = 380,
            canRequestAds = true,
        )

        val pool = DiscoveryFeedInlineAdPool(
            initialPhase = BannerAdLoadPhase.Loading,
            maxCachedSlots = 4,
        )

        // 1. Slot 0 evaluated while cache is empty -> latches false (never inserts blank card)
        assertFalse(
            pool.resolveOrLatchPaginationAd(
                slotKey = "lastUpdate_slot_0",
                hostContext = activity,
                availableWidthDp = 380,
                canRequestAds = true,
            ),
        )
        assertNull(pool.getOrNull("lastUpdate_slot_0"))

        // Even after preloader fills later, slot 0 stays latched false (zero retroactive CLS!)
        val ad1 = FakeBannerAd(ServerSupportAdConstants.PRODUCTION_DISCOVERY_FEED_BANNER_AD_UNIT_ID)
        fakeClient.enqueueAd(preloadId, ad1)
        val stubAdView1 = AdView(activity)
        testBindPreloadedAdAction = { _, _, _ -> stubAdView1 }
        assertFalse(
            pool.resolveOrLatchPaginationAd(
                slotKey = "lastUpdate_slot_0",
                hostContext = activity,
                availableWidthDp = 380,
                canRequestAds = true,
            ),
        )

        // 2. Slot 1 evaluated when cache IS ready -> binds immediately as Loaded
        assertTrue(
            pool.resolveOrLatchPaginationAd(
                slotKey = "lastUpdate_slot_1",
                hostContext = activity,
                availableWidthDp = 380,
                canRequestAds = true,
            ),
        )
        val firstHolder = pool.getOrNull("lastUpdate_slot_1")
        assertNotNull(firstHolder)
        assertEquals(BannerAdLoadPhase.Loaded, firstHolder!!.phase)
        assertSame(stubAdView1, firstHolder.adView)

        // 3. Returning from NovelDetailScreen re-evaluates slot 1 -> reuses EXACT same holder & AdView
        // without polling another ad or refreshing!
        val ad2 = FakeBannerAd(ServerSupportAdConstants.PRODUCTION_DISCOVERY_FEED_BANNER_AD_UNIT_ID)
        fakeClient.enqueueAd(preloadId, ad2)
        assertTrue(
            pool.resolveOrLatchPaginationAd(
                slotKey = "lastUpdate_slot_1",
                hostContext = activity,
                availableWidthDp = 380,
                canRequestAds = true,
            ),
        )
        assertSame(firstHolder, pool.getOrNull("lastUpdate_slot_1"))
        assertSame(stubAdView1, pool.getOrNull("lastUpdate_slot_1")?.adView)
        // ad2 remains untouched in the preloader queue
        assertTrue(fakeClient.isAdAvailable(preloadId))

        // 4. Pull-to-refresh clears only `lastUpdate` decisions while keeping other sorts intact
        val otherSortSlot = pool.resolveOrLatchPaginationAd(
            slotKey = "weekVisit_slot_0",
            hostContext = activity,
            availableWidthDp = 380,
            canRequestAds = true,
        )
        assertTrue(otherSortSlot)
        val weekVisitHolder = pool.getOrNull("weekVisit_slot_0")
        assertNotNull(weekVisitHolder)

        pool.clearSort("lastUpdate")
        assertNull(pool.getOrNull("lastUpdate_slot_1"))
        assertSame(weekVisitHolder, pool.getOrNull("weekVisit_slot_0"))
    }

    @Test
    fun postReadingAdElevationTracker_remainingMsUntilPreloadEligible_tracksDurationAndCooldown() {
        val tracker = PostReadingAdElevationTracker()
        // No active session -> null
        assertNull(tracker.remainingMsUntilPreloadEligible(nowMonoMs = 1_000L))

        // Session started at t = 10_000 -> eligible at t = 10_000 + 10 min
        val start = 10_000L
        tracker.onReaderSessionStarted(aid = 42, nowMonoMs = start)
        assertEquals(
            10L * 60_000L,
            tracker.remainingMsUntilPreloadEligible(nowMonoMs = start),
        )
        assertEquals(
            3L * 60_000L,
            tracker.remainingMsUntilPreloadEligible(nowMonoMs = start + 7L * 60_000L),
        )
        assertEquals(
            0L,
            tracker.remainingMsUntilPreloadEligible(nowMonoMs = start + 10L * 60_000L),
        )

        // End qualifying session -> triggers 30-min cooldown from t = end
        val end = start + 10L * 60_000L
        val token = tracker.onReaderSessionEnded(nowMonoMs = end)
        assertNotNull(token)
        assertNull(tracker.remainingMsUntilPreloadEligible(nowMonoMs = end + 1_000L))

        // New session starts 5 min into the 30-min cooldown:
        // even after 10 min of reading, 15 min of cooldown still remains (total 25 min from start2).
        val start2 = end + 5L * 60_000L
        tracker.onReaderSessionStarted(aid = 42, nowMonoMs = start2)
        assertEquals(
            25L * 60_000L,
            tracker.remainingMsUntilPreloadEligible(nowMonoMs = start2),
        )
        assertEquals(
            15L * 60_000L,
            tracker.remainingMsUntilPreloadEligible(nowMonoMs = start2 + 10L * 60_000L),
        )
        assertEquals(
            0L,
            tracker.remainingMsUntilPreloadEligible(nowMonoMs = end + 30L * 60_000L),
        )
    }

    @Test
    fun postReadingAdElevationTracker_pausesInBackgroundAndExcludesBackgroundTime() {
        val tracker = PostReadingAdElevationTracker()
        val start = 10_000L
        // Idle / invalid-aid guards before any session starts
        assertFalse(tracker.hasActiveSessionFor(0))
        assertFalse(tracker.hasActiveSessionFor(42))
        assertEquals(0L, tracker.activeForegroundDurationMs(start))
        assertNull(tracker.onReaderSessionEnded(start))
        tracker.onReaderSessionStarted(aid = 0, nowMonoMs = start, isForeground = true)
        assertFalse(tracker.hasActiveSessionFor(0))
        tracker.onHostPaused(start)
        tracker.onHostResumed(start)

        tracker.onReaderSessionStarted(aid = 42, nowMonoMs = start, isForeground = true)
        assertTrue(tracker.hasActiveSessionFor(42))
        assertFalse(tracker.hasActiveSessionFor(99))
        // Redundant resume while already running is a no-op
        tracker.onHostResumed(start + 1_000L)

        // 4 minutes in foreground -> 6 minutes left
        val pauseAt = start + 4L * 60_000L
        assertEquals(4L * 60_000L, tracker.activeForegroundDurationMs(pauseAt))
        assertEquals(6L * 60_000L, tracker.remainingMsUntilPreloadEligible(pauseAt))

        // Host goes to background for 2 hours: preload timer pauses (`null`) & duration freezes at 4m
        tracker.onHostPaused(pauseAt)
        // Redundant pause while already paused is a no-op
        tracker.onHostPaused(pauseAt + 5_000L)
        val afterTwoHoursBg = pauseAt + 2L * 3_600_000L
        assertNull(tracker.remainingMsUntilPreloadEligible(afterTwoHoursBg))
        assertEquals(4L * 60_000L, tracker.activeForegroundDurationMs(afterTwoHoursBg))

        // Resuming after 2 hours still requires the remaining 6 minutes of foreground reading
        tracker.onHostResumed(afterTwoHoursBg)
        assertEquals(6L * 60_000L, tracker.remainingMsUntilPreloadEligible(afterTwoHoursBg))

        // 5 minutes later (9m total foreground): still below 10m threshold -> no elevation
        val afterFiveMoreMin = afterTwoHoursBg + 5L * 60_000L
        assertEquals(1L * 60_000L, tracker.remainingMsUntilPreloadEligible(afterFiveMoreMin))
        assertNull(tracker.onReaderSessionEnded(afterFiveMoreMin))
        assertFalse(tracker.hasActiveSessionFor(42))

        // Starting while NOT foreground does not count time until resumed
        val bgStart = afterFiveMoreMin + 1_000L
        tracker.onReaderSessionStarted(aid = 43, nowMonoMs = bgStart, isForeground = false)
        assertNull(tracker.remainingMsUntilPreloadEligible(bgStart + 15L * 60_000L))
        assertEquals(0L, tracker.activeForegroundDurationMs(bgStart + 15L * 60_000L))
        assertNull(tracker.onReaderSessionEnded(bgStart + 15L * 60_000L))

        // Split foreground reading across a background gap (4m + 2h bg + 6m = 10m) qualifies cleanly
        val splitStart = bgStart + 20L * 60_000L
        tracker.onReaderSessionStarted(aid = 44, nowMonoMs = splitStart, isForeground = true)
        tracker.onHostPaused(splitStart + 4L * 60_000L)
        val splitResume = splitStart + 4L * 60_000L + 2L * 3_600_000L
        tracker.onHostResumed(splitResume)
        val splitEnd = splitResume + 6L * 60_000L
        assertEquals(0L, tracker.remainingMsUntilPreloadEligible(splitEnd))
        val elevated = tracker.onReaderSessionEnded(splitEnd)
        assertNotNull(elevated)
        assertEquals(44, elevated!!.targetAid)

        // Recreation restoration carries prior foreground ms without losing progress
        val restoreStart = splitEnd + 31L * 60_000L
        tracker.onReaderSessionStarted(
            aid = 45,
            nowMonoMs = restoreStart,
            isForeground = true,
            initialAccumulatedForegroundMs = 7L * 60_000L,
        )
        assertEquals(3L * 60_000L, tracker.remainingMsUntilPreloadEligible(restoreStart))
        val restoredToken = tracker.onReaderSessionEnded(restoreStart + 3L * 60_000L)
        assertNotNull(restoredToken)
        assertEquals(45, restoredToken!!.targetAid)

        // resetActiveSession clears an active session without emitting a token
        val resetStart = restoreStart + 40L * 60_000L
        tracker.onReaderSessionStarted(aid = 46, nowMonoMs = resetStart, isForeground = true)
        assertTrue(tracker.hasActiveSessionFor(46))
        tracker.resetActiveSession()
        assertFalse(tracker.hasActiveSessionFor(46))
        assertEquals(0L, tracker.activeForegroundDurationMs(resetStart + 15L * 60_000L))
        assertNull(tracker.remainingMsUntilPreloadEligible(resetStart + 15L * 60_000L))
        assertNull(tracker.onReaderSessionEnded(resetStart + 15L * 60_000L))
    }

    @Test
    fun buildInitializationConfig_forcesJavaCronetFallbackAndRespectsBuildTypeAppId() {
        assertTrue(ServerSupportAdInitializer.shouldForceJavaCronetFallback())

        val debugConfig = ServerSupportAdInitializer.buildInitializationConfig(isDebugBuild = true)
        assertEquals(ServerSupportAdConstants.DEV_TEST_ADMOB_APP_ID, debugConfig.applicationId)
        assertTrue(debugConfig.mediationAdapterInitializationDisabled)
        assertTrue(debugConfig.extras.getBoolean(InitializationConfig.FORCE_CRONET_FALLBACK_KEY, false))

        val releaseConfig = ServerSupportAdInitializer.buildInitializationConfig(isDebugBuild = false)
        assertEquals(ServerSupportAdConstants.PRODUCTION_ADMOB_APP_ID, releaseConfig.applicationId)
        assertTrue(releaseConfig.mediationAdapterInitializationDisabled)
        assertTrue(releaseConfig.extras.getBoolean(InitializationConfig.FORCE_CRONET_FALLBACK_KEY, false))

        val nativeOverrideConfig = ServerSupportAdInitializer.buildInitializationConfig(
            isDebugBuild = false,
            forceJavaCronetFallback = false,
        )
        assertFalse(
            nativeOverrideConfig.extras.getBoolean(InitializationConfig.FORCE_CRONET_FALLBACK_KEY, false),
        )
    }

    @Test
    fun manifestCronetMetaDataHolder_disablesHttpFlagsAndJavaCronetProviderBuildsJavaEngine() {
        @Suppress("DEPRECATION")
        val serviceInfo = appContext.packageManager.getServiceInfo(
            ComponentName(appContext, "android.net.http.MetaDataHolder"),
            PackageManager.GET_META_DATA or PackageManager.MATCH_DISABLED_COMPONENTS,
        )
        assertFalse("MetaDataHolder must remain disabled", serviceInfo.enabled)
        assertFalse("MetaDataHolder must not be exported", serviceInfo.exported)
        val metaData = serviceInfo.metaData
        assertNotNull("MetaDataHolder must carry ReadHttpFlags metadata", metaData)
        assertTrue(metaData.containsKey("android.net.http.ReadHttpFlags"))
        assertFalse(metaData.getBoolean("android.net.http.ReadHttpFlags", true))

        val engine = JavaCronetProvider(appContext).createBuilder().build()
        try {
            assertTrue(
                "Expected pure-Java JavaCronetEngine instead of ${engine.javaClass.name}",
                engine is JavaCronetEngine,
            )
        } finally {
            engine.shutdown()
        }
    }

    @Test
    fun consentRevocationFromBackgroundThread_marshalsBannerAndPreloaderTeardownToMainLooper() = runBlocking {
        val placement = InlineBannerPlacement.NOVEL_DETAIL_STANDARD
        ServerSupportBannerPreloader.ensurePreloading(
            context = appContext,
            placement = placement,
            availableWidthDp = 380,
            canRequestAds = true,
        )
        val recycledAd = FakeBannerAd(ServerSupportAdConstants.PRODUCTION_BANNER_AD_UNIT_ID)
        ServerSupportBannerPreloader.recycleUnimpressedAd(placement, 380, recycledAd)

        val bgDone = CountDownLatch(1)
        val worker = Thread {
            try {
                ServerSupportBannerPreloader.onConsentStateChanged(canRequestAds = false)
            } finally {
                bgDone.countDown()
            }
        }
        worker.start()
        assertTrue(bgDone.await(5, TimeUnit.SECONDS))

        // Internal state clears synchronously (fail-closed), while WebView/SDK destroy waits for Main.
        assertFalse(ServerSupportBannerPreloader.isPlacementPreloading(placement))
        assertEquals(0, ServerSupportBannerPreloader.readyCount(placement))
        assertFalse(recycledAd.destroyed)
        assertEquals(0, fakeClient.destroyAllCalls)

        Shadows.shadowOf(Looper.getMainLooper()).idle()

        assertTrue(recycledAd.destroyed)
        assertTrue(recycledAd.destroyedOnMainThread)
        assertEquals(1, fakeClient.destroyAllCalls)
        assertTrue(fakeClient.lastDestroyAllOnMainThread)
    }

    @Test
    fun backgroundConsentRevocationFollowedByImmediateReenable_doesNotWipeNewPreloader() = runBlocking {
        val placement = InlineBannerPlacement.NOVEL_DETAIL_STANDARD
        ServerSupportBannerPreloader.ensurePreloading(
            context = appContext,
            placement = placement,
            availableWidthDp = 380,
            canRequestAds = true,
        )
        val staleRecycledAd = FakeBannerAd(ServerSupportAdConstants.PRODUCTION_BANNER_AD_UNIT_ID)
        ServerSupportBannerPreloader.recycleUnimpressedAd(placement, 380, staleRecycledAd)

        // Revoke consent on a background thread (posts teardown to Main, not drained yet).
        val bgDone = CountDownLatch(1)
        Thread {
            try {
                ServerSupportBannerPreloader.onConsentStateChanged(canRequestAds = false)
            } finally {
                bgDone.countDown()
            }
        }.start()
        assertTrue(bgDone.await(5, TimeUnit.SECONDS))

        // Immediately re-enable consent and restart preloading before the stale runnable drains.
        ServerSupportBannerPreloader.onConsentStateChanged(canRequestAds = true)
        assertTrue(
            ServerSupportBannerPreloader.ensurePreloading(
                context = appContext,
                placement = placement,
                availableWidthDp = 380,
                canRequestAds = true,
            ),
        )

        Shadows.shadowOf(Looper.getMainLooper()).idle()

        // Detached stale recycled ad is still freed on Main, while the new preloader is preserved.
        assertTrue(staleRecycledAd.destroyed)
        assertTrue(staleRecycledAd.destroyedOnMainThread)
        assertEquals(0, fakeClient.destroyAllCalls)
        assertTrue(ServerSupportBannerPreloader.isPlacementPreloading(placement))
    }

    @Test
    fun warmUpInBackground_initializesSdkOnceWhenGmsAvailable() = runBlocking {
        GoogleServicesHelper.setTestAvailabilityOverride { true }
        val initLatch = CountDownLatch(1)
        ServerSupportAdInitializer.testInitAction = { _, onComplete ->
            initCalls += 1
            onComplete()
            initLatch.countDown()
        }

        ServerSupportAdInitializer.warmUpInBackground(appContext, this)
        assertTrue(initLatch.await(5, TimeUnit.SECONDS))
        assertTrue(ServerSupportAdInitializer.hasStartedInitialization)
        assertEquals(1, initCalls)
    }

    @Test
    fun discoveryFeedInlineAdPool_lruEvictionDefersViewRemovalAndDestroyOutOfComposeSubcomposition() = runBlocking {
        val placement = InlineBannerPlacement.DISCOVERY_FEED_INLINE
        val preloadId = ServerSupportBannerPreloader.preloadIdFor(placement)
        ServerSupportBannerPreloader.ensurePreloading(
            context = appContext,
            placement = placement,
            availableWidthDp = 380,
            canRequestAds = true,
        )

        val ad0 = FakeBannerAd(ServerSupportAdConstants.PRODUCTION_DISCOVERY_FEED_BANNER_AD_UNIT_ID)
        val ad1 = FakeBannerAd(ServerSupportAdConstants.PRODUCTION_DISCOVERY_FEED_BANNER_AD_UNIT_ID)
        val ad2 = FakeBannerAd(ServerSupportAdConstants.PRODUCTION_DISCOVERY_FEED_BANNER_AD_UNIT_ID)
        val ad3 = FakeBannerAd(ServerSupportAdConstants.PRODUCTION_DISCOVERY_FEED_BANNER_AD_UNIT_ID)
        fakeClient.enqueueAd(preloadId, ad0)
        fakeClient.enqueueAd(preloadId, ad1)
        fakeClient.enqueueAd(preloadId, ad2)
        fakeClient.enqueueAd(preloadId, ad3)

        val viewsByAd = mapOf(
            ad0 to AdView(activity),
            ad1 to AdView(activity),
            ad2 to AdView(activity),
            ad3 to AdView(activity),
        )
        testBindPreloadedAdAction = { _, _, ad -> viewsByAd[ad] }

        val pool = DiscoveryFeedInlineAdPool(
            initialPhase = BannerAdLoadPhase.Loading,
            maxCachedSlots = 2,
        )
        assertTrue(pool.resolveOrLatchPaginationAd("lastUpdate_slot_0", activity, 380, canRequestAds = true))
        assertTrue(pool.resolveOrLatchPaginationAd("lastUpdate_slot_1", activity, 380, canRequestAds = true))

        val holder0 = requireNotNull(pool.getOrNull("lastUpdate_slot_0"))
        val holder1 = requireNotNull(pool.getOrNull("lastUpdate_slot_1"))
        val adView0 = requireNotNull(holder0.adView)
        val adView1 = requireNotNull(holder1.adView)

        // Simulate Compose's AndroidViewHolder hosting the live AdViews during subcomposition.
        val parent0 = FrameLayout(activity).also { it.addView(adView0) }
        val parent1 = FrameLayout(activity).also { it.addView(adView1) }
        // Mark slot 1 as impressed so we test BOTH unimpressed recycle (slot 0) and impressed destroy (slot 1).
        ad1.adEventCallback?.onAdImpression()
        assertTrue(holder1.hasRecordedImpression)

        // Adding slot 2 exceeds maxCachedSlots=2 and evicts slot 0 synchronously from the map,
        // while deferring ViewGroup.removeView() / AdView.destroy() / snapshot adView=null!
        assertTrue(pool.resolveOrLatchPaginationAd("lastUpdate_slot_2", activity, 380, canRequestAds = true))
        assertEquals(setOf("lastUpdate_slot_1", "lastUpdate_slot_2"), pool.activeSlotKeys())
        assertTrue("Evicted holder must immediately be marked disposed", holder0.isDisposed)
        assertSame(
            "Evicted AdView must NOT be detached from its parent ViewGroup synchronously during subcomposition",
            parent0,
            adView0.parent,
        )
        assertSame(
            "Evicted holder.adView snapshot state must NOT be mutated synchronously during subcomposition",
            adView0,
            holder0.adView,
        )

        // Draining Main Looper (post-composition) detaches AdView, clears holder.adView, and recycles unimpressed ad0!
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        assertNull("AdView must be detached after Main Looper drains", adView0.parent)
        assertNull("holder.adView must be cleared after Main Looper drains", holder0.adView)
        assertFalse("Unimpressed ad0 should be recycled rather than destroyed", ad0.destroyed)
        assertEquals(2, ServerSupportBannerPreloader.readyCount(placement)) // ad3 (preloaded) + ad0 (recycled)

        // Adding slot 3 evicts impressed slot 1: again deferred until Main Looper drains, and NOT recycled.
        assertTrue(pool.resolveOrLatchPaginationAd("lastUpdate_slot_3", activity, 380, canRequestAds = true))
        assertTrue(holder1.isDisposed)
        assertSame(parent1, adView1.parent)
        assertSame(adView1, holder1.adView)

        Shadows.shadowOf(Looper.getMainLooper()).idle()
        assertNull(adView1.parent)
        assertNull(holder1.adView)
    }

    @Test
    fun novelDetailBannerAdHolder_scheduleDeferredDestroyAndAttachedParentDestroy_deferViewRemoval() {
        val holder = NovelDetailBannerAdHolder(
            initialPhase = BannerAdLoadPhase.Loaded,
            placement = InlineBannerPlacement.NOVEL_DETAIL_STANDARD,
        )
        val bannerAd = FakeBannerAd(ServerSupportAdConstants.PRODUCTION_BANNER_AD_UNIT_ID)
        val adView = AdView(activity)
        val parent = FrameLayout(activity).also { it.addView(adView) }
        holder.boundBannerAd = bannerAd
        holder.adView = adView
        holder.loadedWidthDp = 380
        holder.hasRecordedImpression = true

        // Mirrors DisposableEffect.onDispose in rememberNovelDetailBannerAdHolder when switching novels
        // in NovelDetailTwoPaneScreen.
        holder.scheduleDeferredDestroy(markDisposed = true, recycleIfUnimpressed = true)
        assertTrue(holder.isDisposed)
        assertSame("DisposableEffect teardown must not detach AdView synchronously", parent, adView.parent)
        assertSame(adView, holder.adView)

        Shadows.shadowOf(Looper.getMainLooper()).idle()
        assertNull(adView.parent)
        assertNull(holder.adView)

        // Defense-in-depth: even a direct destroy() with an attached parent defers removeView().
        val directHolder = NovelDetailBannerAdHolder(
            initialPhase = BannerAdLoadPhase.Loaded,
            placement = InlineBannerPlacement.NOVEL_DETAIL_STANDARD,
        )
        val directAdView = AdView(activity)
        val directParent = FrameLayout(activity).also { it.addView(directAdView) }
        directHolder.adView = directAdView
        directHolder.destroy(markDisposed = true)
        assertTrue(directHolder.isDisposed)
        assertNull(directHolder.adView)
        assertSame(
            "Direct destroy() with attached parent must defer removeView() to next Main Looper turn",
            directParent,
            directAdView.parent,
        )
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        assertNull(directAdView.parent)
    }

    private data class RecordedStart(
        val preloadId: String,
        val config: PreloadConfiguration,
        val callback: PreloadCallback,
    )

    private class FakeBannerPreloaderClient : BannerPreloaderClient {
        val startCalls = mutableListOf<RecordedStart>()
        val destroyedIds = mutableListOf<String>()
        var destroyAllCalls = 0
        var lastDestroyAllOnMainThread = false
        private val queues = mutableMapOf<String, ArrayDeque<BannerAd>>()
        private val callbacks = mutableMapOf<String, PreloadCallback>()

        fun enqueueAd(preloadId: String, ad: BannerAd) {
            queues.getOrPut(preloadId) { ArrayDeque() }.addLast(ad)
        }

        fun notifyPreloaded(preloadId: String) {
            // Trigger ready-count refresh without needing a real ResponseInfo instance
            callbacks[preloadId]?.onAdsExhausted(preloadId)
        }

        override fun start(
            preloadId: String,
            config: PreloadConfiguration,
            callback: PreloadCallback,
        ): Boolean {
            startCalls.add(RecordedStart(preloadId, config, callback))
            callbacks[preloadId] = callback
            return true
        }

        override fun pollAd(preloadId: String): BannerAd? = queues[preloadId]?.removeFirstOrNull()

        override fun isAdAvailable(preloadId: String): Boolean = !queues[preloadId].isNullOrEmpty()

        override fun getNumAdsAvailable(preloadId: String): Int = queues[preloadId]?.size ?: 0

        override fun destroy(preloadId: String): Boolean {
            destroyedIds.add(preloadId)
            queues.remove(preloadId)
            callbacks.remove(preloadId)
            return true
        }

        override fun destroyAll() {
            destroyAllCalls += 1
            lastDestroyAllOnMainThread = Looper.myLooper() == Looper.getMainLooper()
            queues.clear()
            callbacks.clear()
        }
    }

    private class FakeBannerAd(
        override val adUnitId: String,
    ) : BannerAd {
        var destroyed = false
        var destroyedOnMainThread = false
        override var placementId: Long = 0L
        override var adEventCallback: BannerAdEventCallback? = null
        override var bannerAdRefreshCallback: BannerAdRefreshCallback? = null
        override val videoController: VideoController? = null

        override fun getResponseInfo(): ResponseInfo =
            throw UnsupportedOperationException("Not used in fake")

        override fun destroy() {
            destroyed = true
            destroyedOnMainThread = Looper.myLooper() == Looper.getMainLooper()
        }

        @Suppress("OVERRIDE_DEPRECATION")
        override fun getView(activity: Activity): View = View(activity)

        override fun getAdSize(): AdSize = AdSize.getInlineAdaptiveBannerAdSize(380, 120)

        override fun recordManualImpression() = Unit

        override fun isCollapsible(): Boolean = false
    }
}
