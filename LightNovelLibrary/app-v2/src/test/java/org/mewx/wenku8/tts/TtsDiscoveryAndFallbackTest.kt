package org.mewx.wenku8.tts

import android.content.Context
import android.media.AudioAttributes
import android.os.Bundle
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.mewx.wenku8.api.Wenku8API
import org.mewx.wenku8.ui.reader.AndroidTextToSpeechEngineAdapter
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.util.Locale
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class TtsDiscoveryAndFallbackTest {

    private fun sampleEngines(): List<TtsEngineDescriptor> = listOf(
        KnownTtsEngineCatalog.describe(KnownTtsEngineCatalog.PICO_TTS_PACKAGE, isSystemDefault = true),
        KnownTtsEngineCatalog.describe("com.xiaomi.mibrain.speech"),
        KnownTtsEngineCatalog.describe(KnownTtsEngineCatalog.SHERPA_TTS_PACKAGE),
        KnownTtsEngineCatalog.describe(KnownTtsEngineCatalog.GOOGLE_TTS_PACKAGE),
        KnownTtsEngineCatalog.describe(KnownTtsEngineCatalog.MULTI_TTS_PACKAGE),
    )

    @Test
    fun fallbackOrder_prioritizesPreferredThenExplicitFallbackThenCatalogAndDemotesPico() {
        val order = TtsEngineDiscovery.buildFallbackOrder(
            installedEngines = sampleEngines(),
            preferredEnginePackage = "com.xiaomi.mibrain.speech",
            fallbackEnginePackage = KnownTtsEngineCatalog.MULTI_TTS_PACKAGE,
            autoFallbackEnabled = true,
        )

        assertEquals(
            listOf(
                "com.xiaomi.mibrain.speech",
                KnownTtsEngineCatalog.MULTI_TTS_PACKAGE,
                KnownTtsEngineCatalog.GOOGLE_TTS_PACKAGE,
                KnownTtsEngineCatalog.SHERPA_TTS_PACKAGE,
                KnownTtsEngineCatalog.PICO_TTS_PACKAGE,
            ),
            order.map { it.packageName },
        )
    }

    @Test
    fun fallbackOrder_whenAutoFallbackDisabled_stopsAtPreferredEngine() {
        val order = TtsEngineDiscovery.buildFallbackOrder(
            installedEngines = sampleEngines(),
            preferredEnginePackage = KnownTtsEngineCatalog.GOOGLE_TTS_PACKAGE,
            fallbackEnginePackage = KnownTtsEngineCatalog.SHERPA_TTS_PACKAGE,
            autoFallbackEnabled = false,
        )
        assertEquals(listOf(KnownTtsEngineCatalog.GOOGLE_TTS_PACKAGE), order.map { it.packageName })

        // Missing preferred engine with auto-fallback OFF returns empty instead of silently switching.
        val missingOrder = TtsEngineDiscovery.buildFallbackOrder(
            installedEngines = sampleEngines(),
            preferredEnginePackage = "com.uninstalled.tts",
            autoFallbackEnabled = false,
        )
        assertTrue(missingOrder.isEmpty())
    }

    @Test
    fun fallbackOrder_excludesPreviouslyFailedPackagesToPreventLoops() {
        val order = TtsEngineDiscovery.buildFallbackOrder(
            installedEngines = sampleEngines(),
            preferredEnginePackage = KnownTtsEngineCatalog.GOOGLE_TTS_PACKAGE,
            autoFallbackEnabled = true,
            excludedPackages = setOf(
                KnownTtsEngineCatalog.GOOGLE_TTS_PACKAGE,
                KnownTtsEngineCatalog.SHERPA_TTS_PACKAGE,
            ),
        )
        assertFalse(order.any { it.packageName == KnownTtsEngineCatalog.GOOGLE_TTS_PACKAGE })
        assertFalse(order.any { it.packageName == KnownTtsEngineCatalog.SHERPA_TTS_PACKAGE })
        assertEquals(KnownTtsEngineCatalog.MULTI_TTS_PACKAGE, order.first().packageName)
        assertEquals(KnownTtsEngineCatalog.PICO_TTS_PACKAGE, order.last().packageName)
    }

    @Test
    fun voiceFormatter_formatsHumanReadableLabelsAndFallsBackOfflineWhenDisconnected() {
        val voices = listOf(
            TtsVoiceFormatter.describeVoiceFields("cmn-cn-x-ccd-network", "zh-CN", isNetworkRequired = true, qualityScore = 500),
            TtsVoiceFormatter.describeVoiceFields("cmn-cn-x-ccc-local", "zh-CN", isNetworkRequired = false, qualityScore = 400),
            TtsVoiceFormatter.describeVoiceFields("cmn-tw-x-ctc-local", "zh-TW", isNetworkRequired = false, qualityScore = 400),
            TtsVoiceFormatter.describeVoiceFields("en-us-x-sfg-local", "en-US", isNetworkRequired = false, qualityScore = 400),
        )

        assertTrue(voices[0].isChinese)
        assertTrue(voices[0].displayLabel.contains("简体中文"))
        assertTrue(voices[0].displayLabel.contains("在线"))
        assertTrue(voices[1].displayLabel.contains("离线"))
        assertTrue(voices[1].displayLabel.contains("ccc"))
        assertTrue(voices[2].displayLabel.contains("繁體中文"))
        assertFalse(voices[3].isChinese)

        // When online, user's preferred network voice is respected.
        val onlinePick = TtsVoiceFormatter.selectBestVoice(
            voices = voices,
            preferredVoiceName = "cmn-cn-x-ccd-network",
            appLanguage = Wenku8API.AppLanguage.SC,
            isNetworkAvailable = true,
        )
        assertEquals("cmn-cn-x-ccd-network", onlinePick?.name)

        // When offline, network-only preferred voice gracefully falls back to best offline Chinese voice!
        val offlinePick = TtsVoiceFormatter.selectBestVoice(
            voices = voices,
            preferredVoiceName = "cmn-cn-x-ccd-network",
            appLanguage = Wenku8API.AppLanguage.SC,
            isNetworkAvailable = false,
        )
        assertEquals("cmn-cn-x-ccc-local", offlinePick?.name)

        // Traditional Chinese prefers zh-TW offline voice.
        val tcPick = TtsVoiceFormatter.selectBestVoice(
            voices = voices,
            preferredVoiceName = "",
            appLanguage = Wenku8API.AppLanguage.TC,
            isNetworkAvailable = false,
        )
        assertEquals("cmn-tw-x-ctc-local", tcPick?.name)
    }

    @Test
    fun voiceFormatter_describeVoice_toleratesNullElementsInAndroidVoiceFeaturesSet() {
        val featuresWithNullAndFemale = java.util.HashSet<String?>().apply {
            add(null)
            add("gender=female")
        }
        val femaleVoice = Voice(
            "vivo-tts-voice-female",
            Locale.SIMPLIFIED_CHINESE,
            Voice.QUALITY_HIGH,
            Voice.LATENCY_NORMAL,
            false,
            featuresWithNullAndFemale,
        )
        val femaleDescriptor = TtsVoiceFormatter.describeVoice(femaleVoice)
        assertEquals("vivo-tts-voice-female", femaleDescriptor.name)
        assertEquals(TtsVoiceGender.FEMALE, femaleDescriptor.gender)
        assertTrue(femaleDescriptor.isChinese)

        val featuresOnlyNull = java.util.HashSet<String?>().apply {
            add(null)
        }
        val opaqueVoice = Voice(
            "vivo-tts-voice-opaque",
            Locale.SIMPLIFIED_CHINESE,
            Voice.QUALITY_NORMAL,
            Voice.LATENCY_NORMAL,
            false,
            featuresOnlyNull,
        )
        val opaqueDescriptor = TtsVoiceFormatter.describeVoice(opaqueVoice)
        assertEquals("vivo-tts-voice-opaque", opaqueDescriptor.name)
        assertEquals(TtsVoiceGender.UNKNOWN, opaqueDescriptor.gender)
    }

    @Test
    fun localeChain_providesOrderedTcAndScFallbacks() {
        val tcChain = TtsVoiceFormatter.preferredLocaleChain(Wenku8API.AppLanguage.TC)
        assertEquals("zh-TW", tcChain[0].toLanguageTag())
        assertEquals("zh-HK", tcChain[1].toLanguageTag())
        assertEquals("zh-CN", tcChain[2].toLanguageTag())

        val scChain = TtsVoiceFormatter.preferredLocaleChain(Wenku8API.AppLanguage.SC)
        assertEquals("zh-CN", scChain[0].toLanguageTag())
        assertEquals("zh", scChain[1].toLanguageTag())
    }

    @Test
    fun channelGuidance_playStoreHasZeroExternalSideloadUrlsAndGuidesToGoogleTts() {
        val noEnginesPlay = TtsSystemIntents.buildChannelGuidanceOptions(
            isPlayStoreChannel = true,
            installedEngines = emptyList(),
            diagnosticReason = TtsDiagnosticReason.NO_ENGINE_INSTALLED,
            manufacturer = "Xiaomi",
        )
        assertTrue(noEnginesPlay.isNotEmpty())
        assertTrue(
            "Play Store channel must never emit external sideload URLs",
            noEnginesPlay.none { it.action is TtsGuidanceAction.OpenExternalFreeUrl },
        )
        assertTrue(
            noEnginesPlay.any {
                it.action == TtsGuidanceAction.OpenPlayStoreApp(KnownTtsEngineCatalog.GOOGLE_TTS_PACKAGE)
            },
        )

        // Once Google TTS is installed, Play Store card offers Voice Data Download + update + Play search
        // and STILL emits zero external sideload URLs.
        val withGooglePlay = TtsSystemIntents.buildChannelGuidanceOptions(
            isPlayStoreChannel = true,
            installedEngines = listOf(KnownTtsEngineCatalog.describe(KnownTtsEngineCatalog.GOOGLE_TTS_PACKAGE)),
            diagnosticReason = TtsDiagnosticReason.MISSING_CHINESE_DATA,
            manufacturer = "Google",
        )
        assertTrue(withGooglePlay.none { it.action is TtsGuidanceAction.OpenExternalFreeUrl })
        assertTrue(
            withGooglePlay.any {
                it.action == TtsGuidanceAction.OpenInstallVoiceData(KnownTtsEngineCatalog.GOOGLE_TTS_PACKAGE)
            },
        )
        assertTrue(
            withGooglePlay.any {
                it.id == "play_vox_sherpa" &&
                    it.action is TtsGuidanceAction.OpenPlayStoreSearch &&
                    it.subtitle.contains("可在 Google Play 商店搜索获取")
            },
        )
        assertTrue(
            withGooglePlay.any {
                it.action is TtsGuidanceAction.OpenPlayStoreSearch
            },
        )
    }

    @Test
    fun channelGuidance_defaultChannelRecommendsOpenSourceOfflineFreeEnginesAndOemPaths() {
        val defaultItems = TtsSystemIntents.buildChannelGuidanceOptions(
            isPlayStoreChannel = false,
            installedEngines = emptyList(),
            diagnosticReason = TtsDiagnosticReason.NO_ENGINE_INSTALLED,
            manufacturer = "HUAWEI",
        )
        assertTrue(defaultItems.any { it.id == "default_sherpa_tts" })
        assertTrue(defaultItems.any { it.id == "default_vox_sherpa" })
        assertTrue(defaultItems.any { it.id == "default_tts_server" })
        assertTrue(defaultItems.any { it.action == TtsGuidanceAction.OpenSystemTtsSettings })

        val huaweiOem = TtsSystemIntents.buildOemGuidance("HUAWEI")
        assertTrue(huaweiOem.brandLabel.contains("华为"))
        assertNotNull(huaweiOem.backgroundKeepAliveHint)
        val xiaomiOem = TtsSystemIntents.buildOemGuidance("Xiaomi")
        assertTrue(xiaomiOem.brandLabel.contains("小米"))
        val samsungOem = TtsSystemIntents.buildOemGuidance("samsung")
        assertTrue(samsungOem.brandLabel.contains("三星"))
        assertTrue(samsungOem.backgroundKeepAliveHint.contains("不受限制"))
        assertTrue(samsungOem.backgroundKeepAliveHint.contains("休眠"))
    }

    @Test
    fun androidTtsAdapter_offloadsStopShutdownAndBinderCommandsOffMainThreadInFifoOrder() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val mainThreadId = Thread.currentThread().id
        val commandExecutor = Executors.newSingleThreadExecutor { runnable ->
            Thread(runnable, "test-tts-cmd").apply { isDaemon = true }
        }
        val teardownExecutor = Executors.newSingleThreadExecutor { runnable ->
            Thread(runnable, "test-tts-teardown").apply { isDaemon = true }
        }
        val createdInstances = CopyOnWriteArrayList<FakeBlockingTextToSpeech>()

        try {
            val adapter = AndroidTextToSpeechEngineAdapter(
                appContext = context,
                commandExecutor = commandExecutor,
                teardownExecutor = teardownExecutor,
                textToSpeechFactory = { ctx, listener, _ ->
                    FakeBlockingTextToSpeech(ctx, listener).also { createdInstances.add(it) }
                },
            )

            val initLatch = CountDownLatch(1)
            val initResultRef = AtomicReference<TtsInitResult?>(null)
            val errorUtterances = CopyOnWriteArrayList<String>()

            adapter.initializeConfigured(
                appLanguage = Wenku8API.AppLanguage.SC,
                config = TtsPlaybackConfig(),
                onInitialized = { result ->
                    initResultRef.set(result)
                    initLatch.countDown()
                },
                onUtteranceStarted = {},
                onUtteranceDone = {},
                onUtteranceError = { errorUtterances.add(it) },
            )

            // Drain Main Looper ticks while background commandExecutor finishes init config.
            val deadlineNs = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
            while (initLatch.count > 0 && System.nanoTime() < deadlineNs) {
                Shadows.shadowOf(Looper.getMainLooper()).idle()
                Thread.sleep(10)
            }
            assertTrue("Adapter initialization should complete cleanly", initLatch.await(1, TimeUnit.SECONDS))
            assertTrue(requireNotNull(initResultRef.get()).success)
            val firstTts = createdInstances.single()
            assertTrue("Post-init language/config Binder calls must run off main thread", firstTts.allCallerThreadIds.none { it == mainThreadId })

            // 1. Block `TextToSpeech.stop()` on a latch to simulate a stalled OEM Binder IPC.
            //    `adapter.stop()` MUST return on main thread immediately without blocking!
            val stopEntered = CountDownLatch(1)
            val releaseStop = CountDownLatch(1)
            firstTts.blockOnStopEntered = stopEntered
            firstTts.blockOnStopRelease = releaseStop

            val startNs = System.nanoTime()
            adapter.stop()
            val stopReturnMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNs)
            assertTrue("adapter.stop() must return immediately without blocking main thread (took ${stopReturnMs}ms)", stopReturnMs < 500L)
            assertTrue("Background executor should enter TextToSpeech.stop()", stopEntered.await(3, TimeUnit.SECONDS))
            assertNotEquals(mainThreadId, firstTts.lastStopThreadId.get())

            // Queue ordered commands behind the stalled stop(), then release the stall.
            firstTts.recordedEvents.clear()
            adapter.setSpeechRate(1.25f)
            adapter.setPitch(1.1f)
            assertTrue(adapter.speakFlush("第一句测试", "utt_1"))
            adapter.stop()
            val shutdownDone = CountDownLatch(1)
            firstTts.onShutdownComplete = shutdownDone

            // Calling shutdown() while stop() is still blocked must also return immediately!
            val shutdownStartNs = System.nanoTime()
            adapter.shutdown()
            val shutdownReturnMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - shutdownStartNs)
            assertTrue("adapter.shutdown() must return immediately without blocking main thread", shutdownReturnMs < 500L)
            assertFalse("speakFlush after shutdown must immediately return false", adapter.speakFlush("已关闭", "utt_after"))

            // Release the stalled Binder stop and confirm FIFO completion + safe shutdown on captured ref.
            releaseStop.countDown()
            assertTrue("Captured stale TTS instance must finish shutdown on background thread", shutdownDone.await(3, TimeUnit.SECONDS))
            assertTrue("Every TextToSpeech Binder call must execute off the main thread", firstTts.allCallerThreadIds.none { it == mainThreadId })
            assertEquals(1, firstTts.shutdownCount.get())
            assertTrue("Shutdown must occur last in FIFO order: ${firstTts.recordedEvents}", firstTts.recordedEvents.last() == "shutdown")

            // 2. Re-initialize a fresh instance and verify FIFO speak + async error callback on TextToSpeech.ERROR.
            val initLatch2 = CountDownLatch(1)
            adapter.initializeConfigured(
                appLanguage = Wenku8API.AppLanguage.SC,
                config = TtsPlaybackConfig(),
                onInitialized = { initLatch2.countDown() },
                onUtteranceStarted = {},
                onUtteranceDone = {},
                onUtteranceError = { errorUtterances.add(it) },
            )
            val deadline2 = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
            while (initLatch2.count > 0 && System.nanoTime() < deadline2) {
                Shadows.shadowOf(Looper.getMainLooper()).idle()
                Thread.sleep(10)
            }
            assertTrue(initLatch2.await(1, TimeUnit.SECONDS))
            val secondTts = createdInstances.last()
            secondTts.recordedEvents.clear()
            secondTts.nextSpeakResult = TextToSpeech.ERROR

            val speakObserved = CountDownLatch(1)
            secondTts.onSpeakComplete = speakObserved
            adapter.setSpeechRate(1.5f)
            adapter.setPitch(0.95f)
            assertTrue(adapter.speakFlush("触发错误回调", "utt_err"))
            assertTrue(speakObserved.await(3, TimeUnit.SECONDS))

            val errorWaitDeadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(3)
            while (!errorUtterances.contains("utt_err") && System.nanoTime() < errorWaitDeadline) {
                Thread.sleep(10)
            }
            assertTrue("Async speak ERROR must notify onUtteranceError", errorUtterances.contains("utt_err"))
            assertEquals(listOf("setSpeechRate", "setPitch", "speak:utt_err"), secondTts.recordedEvents)

            val secondShutdownDone = CountDownLatch(1)
            secondTts.onShutdownComplete = secondShutdownDone
            adapter.shutdown()
            assertTrue(secondShutdownDone.await(3, TimeUnit.SECONDS))
            assertEquals(1, firstTts.shutdownCount.get())
            assertEquals(1, secondTts.shutdownCount.get())
        } finally {
            commandExecutor.shutdownNow()
            teardownExecutor.shutdownNow()
        }
    }

    private class FakeBlockingTextToSpeech(
        context: Context,
        listener: OnInitListener,
    ) : TextToSpeech(context, listener) {
        val recordedEvents = CopyOnWriteArrayList<String>()
        val allCallerThreadIds = CopyOnWriteArrayList<Long>()
        val shutdownCount = AtomicInteger(0)
        val lastStopThreadId = AtomicReference<Long>(0L)
        @Volatile var blockOnStopEntered: CountDownLatch? = null
        @Volatile var blockOnStopRelease: CountDownLatch? = null
        @Volatile var onShutdownComplete: CountDownLatch? = null
        @Volatile var onSpeakComplete: CountDownLatch? = null
        @Volatile var nextSpeakResult: Int = SUCCESS
        private val stopBlockedOnce = AtomicBoolean(false)

        init {
            listener.onInit(SUCCESS)
        }

        private fun recordThread() {
            allCallerThreadIds.add(Thread.currentThread().id)
        }

        override fun setLanguage(loc: Locale?): Int {
            recordThread()
            return LANG_COUNTRY_AVAILABLE
        }

        override fun getDefaultEngine(): String {
            recordThread()
            return KnownTtsEngineCatalog.GOOGLE_TTS_PACKAGE
        }

        override fun getVoices(): MutableSet<Voice> {
            recordThread()
            return mutableSetOf()
        }

        override fun setAudioAttributes(audioAttributes: AudioAttributes?): Int {
            recordThread()
            return SUCCESS
        }

        override fun setSpeechRate(speechRate: Float): Int {
            recordThread()
            recordedEvents.add("setSpeechRate")
            return SUCCESS
        }

        override fun setPitch(pitch: Float): Int {
            recordThread()
            recordedEvents.add("setPitch")
            return SUCCESS
        }

        override fun setOnUtteranceProgressListener(listener: UtteranceProgressListener?): Int {
            recordThread()
            return SUCCESS
        }

        override fun speak(
            text: CharSequence?,
            queueMode: Int,
            params: Bundle?,
            utteranceId: String?,
        ): Int {
            recordThread()
            recordedEvents.add("speak:$utteranceId")
            val result = nextSpeakResult
            onSpeakComplete?.countDown()
            return result
        }

        override fun stop(): Int {
            recordThread()
            lastStopThreadId.set(Thread.currentThread().id)
            if (stopBlockedOnce.compareAndSet(false, true)) {
                val entered = blockOnStopEntered
                val release = blockOnStopRelease
                if (entered != null && release != null) {
                    entered.countDown()
                    release.await(5, TimeUnit.SECONDS)
                }
            }
            recordedEvents.add("stop")
            return SUCCESS
        }

        override fun shutdown() {
            recordThread()
            shutdownCount.incrementAndGet()
            recordedEvents.add("shutdown")
            onShutdownComplete?.countDown()
        }
    }
}
