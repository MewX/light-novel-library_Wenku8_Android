package org.mewx.wenku8.tts

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mewx.wenku8.api.Wenku8API
import org.mewx.wenku8.data.local.db.dao.OrderedChapterWithVolume
import org.mewx.wenku8.data.local.preferences.Wenku8UserPreferences
import org.mewx.wenku8.reader.engine.ChapterAst
import org.mewx.wenku8.reader.engine.WenkuChapterParser
import org.mewx.wenku8.ui.reader.ReaderTtsUiState
import org.mewx.wenku8.ui.reader.SpeechEngineAdapter

@OptIn(ExperimentalCoroutinesApi::class)
class TtsPlaybackCoordinatorTest {

    private fun chapterAst(cid: Int, title: String, body: String): ChapterAst = WenkuChapterParser.parse(
        rawChapterText = "$title\n\n　　$body",
        aid = 777,
        vid = 10,
        cid = cid,
        volumeTitle = "第一卷",
        chapterTitle = title,
    )

    @Test
    fun backgroundAutoContinue_advancesChaptersPersistsProgressAndManagesWakeLockAndService() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val adapter = CoordinatorFakeSpeechAdapter()
        val wakeLock = FakeWakeLockController()
        val fgsBridge = FakeForegroundServiceBridge()
        val ch1 = chapterAst(101, "第一章 黎明", "第一段正文。")
        val ch2 = chapterAst(102, "第二章 黄昏", "第二章正文。")
        val loader = FakeBackgroundChapterLoader(
            chapters = listOf(
                OrderedChapterWithVolume(777, 10, 0, "第一卷", 101, 0, "第一章 黎明", false) to ch1,
                OrderedChapterWithVolume(777, 10, 0, "第一卷", 102, 1, "第二章 黄昏", false) to ch2,
            ),
        )
        val prefsFlow = MutableStateFlow(Wenku8UserPreferences())

        val coordinator = TtsPlaybackCoordinator(
            engineAdapter = adapter,
            chapterLoader = loader,
            wakeLockController = wakeLock,
            foregroundServiceBridge = fgsBridge,
            preferencesFlow = prefsFlow,
            mainDispatcher = dispatcher,
            elapsedRealtimeClockMs = { testScheduler.currentTime + 1_000L },
            progressPersistThrottleMs = 0L,
            pausedServiceIdleTimeoutMs = 60_000L,
        )

        coordinator.startReadingSession(
            ast = ch1,
            startFromBlockIndex = 0,
            appLanguage = Wenku8API.AppLanguage.SC,
            novelTitle = "异世界旅途",
        )
        runCurrent()

        assertTrue(coordinator.uiState.value.isSpeaking)
        assertEquals(101, coordinator.uiState.value.activeCid)
        assertTrue(wakeLock.isHeld)
        assertTrue(fgsBridge.startRequests >= 1)
        assertNull(coordinator.uiState.value.backgroundPlaybackNotice)

        // Finish both utterances in Chapter 1 -> automatically loads & starts Chapter 2 purely in background!
        repeat(2) {
            adapter.completeActive()
            runCurrent()
        }
        assertEquals(102, coordinator.uiState.value.activeCid)
        assertTrue(coordinator.uiState.value.isSpeaking)
        assertTrue(adapter.spokenTexts.last().contains("第二章"))
        assertTrue(loader.persistedProgress.any { it.second == 102 })

        // Becoming noisy (Bluetooth / headphone unplug) pauses playback & releases WakeLock immediately!
        coordinator.onAudioBecomingNoisy()
        runCurrent()
        assertFalse(coordinator.uiState.value.isSpeaking)
        assertFalse(wakeLock.isHeld)

        // Idle timeout while paused tears down the foreground service cleanly without losing session state.
        advanceTimeBy(61_000L)
        runCurrent()
        assertTrue(fgsBridge.stopRequests >= 1)
        assertTrue(coordinator.uiState.value.isSessionOpen)

        // Option A exit for matching novel stops and dismisses session completely.
        coordinator.stopIfSessionMatchesNovel(aid = 777)
        runCurrent()
        assertFalse(coordinator.uiState.value.isSessionOpen)
        assertFalse(wakeLock.isHeld)

        coordinator.shutdown()
    }

    @Test
    fun mediaSkipChapterMode_navigatesPrevAndNextChapters_andLivePreferencesUpdateImmediately() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val adapter = CoordinatorFakeSpeechAdapter()
        val ch1 = chapterAst(101, "第一章", "第一段。")
        val ch2 = chapterAst(102, "第二章", "第二段。")
        val loader = FakeBackgroundChapterLoader(
            chapters = listOf(
                OrderedChapterWithVolume(777, 10, 0, "第一卷", 101, 0, "第一章", false) to ch1,
                OrderedChapterWithVolume(777, 10, 0, "第一卷", 102, 1, "第二章", false) to ch2,
            ),
        )
        val prefsFlow = MutableStateFlow(
            Wenku8UserPreferences(ttsMediaSkipAction = TtsMediaSkipAction.CHAPTER),
        )

        val coordinator = TtsPlaybackCoordinator(
            engineAdapter = adapter,
            chapterLoader = loader,
            preferencesFlow = prefsFlow,
            initialPreferences = prefsFlow.value,
            mainDispatcher = dispatcher,
            elapsedRealtimeClockMs = { testScheduler.currentTime + 1_000L },
        )

        coordinator.startReadingSession(ch1, 0, Wenku8API.AppLanguage.SC, novelTitle = "测试书")
        runCurrent()
        assertEquals(101, coordinator.uiState.value.activeCid)

        // Media Next in CHAPTER mode jumps straight to Chapter 2!
        coordinator.skipByMediaAction(forward = true)
        runCurrent()
        assertEquals(102, coordinator.uiState.value.activeCid)
        assertTrue(coordinator.uiState.value.isSpeaking)

        // Media Previous in CHAPTER mode jumps back to Chapter 1!
        coordinator.skipByMediaAction(forward = false)
        runCurrent()
        assertEquals(101, coordinator.uiState.value.activeCid)
        assertTrue(coordinator.uiState.value.isSpeaking)

        // Live preference update from TTS Settings (speech rate + switching back to SENTENCE) applies immediately!
        prefsFlow.value = prefsFlow.value.copy(
            ttsSpeechRate = 1.75f,
            ttsMediaSkipAction = TtsMediaSkipAction.SENTENCE,
        )
        runCurrent()
        assertEquals(1.75f, coordinator.uiState.value.speechRate, 0.001f)
        coordinator.skipByMediaAction(forward = true)
        runCurrent()
        assertEquals(101, coordinator.uiState.value.activeCid)
        assertEquals(1, coordinator.uiState.value.activeUtteranceIndex)

        // Audition mutual exclusion pauses background playback cleanly.
        coordinator.pauseForAudition()
        runCurrent()
        assertFalse(coordinator.uiState.value.isSpeaking)

        coordinator.shutdown()
    }

    @Test
    fun permissionOrSystemRestriction_degradesGracefullyWithoutCrashingPlayback() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val adapter = CoordinatorFakeSpeechAdapter()
        val deniedBridge = FakeForegroundServiceBridge(
            nextOutcome = TtsForegroundStartOutcome.MISSING_PERMISSION,
        )
        val ch1 = chapterAst(101, "第一章", "无权限测试段落。")

        val coordinator = TtsPlaybackCoordinator(
            engineAdapter = adapter,
            foregroundServiceBridge = deniedBridge,
            mainDispatcher = dispatcher,
            elapsedRealtimeClockMs = { testScheduler.currentTime + 1_000L },
        )

        coordinator.startReadingSession(ch1, 0, Wenku8API.AppLanguage.SC, novelTitle = "权限测试")
        runCurrent()

        // Playback still works in foreground while surfacing a clear non-crashing background notice!
        assertTrue(coordinator.uiState.value.isSpeaking)
        assertNotNull(coordinator.uiState.value.backgroundPlaybackNotice)
        assertTrue(coordinator.uiState.value.backgroundPlaybackNotice!!.contains("权限"))

        // Once system restriction clears on next resume, the notice clears automatically.
        deniedBridge.nextOutcome = TtsForegroundStartOutcome.STARTED
        coordinator.pausePlayback()
        runCurrent()
        coordinator.resumePlayback()
        runCurrent()
        assertTrue(coordinator.uiState.value.isSpeaking)
        assertNull(coordinator.uiState.value.backgroundPlaybackNotice)

        coordinator.shutdown()
    }
}

private class FakeWakeLockController : TtsWakeLockController {
    var isHeld: Boolean = false
    override fun acquireOrRenew() {
        isHeld = true
    }

    override fun release() {
        isHeld = false
    }
}

private class FakeForegroundServiceBridge(
    var nextOutcome: TtsForegroundStartOutcome = TtsForegroundStartOutcome.STARTED,
) : TtsForegroundServiceBridge {
    var startRequests: Int = 0
    var stopRequests: Int = 0
    var lastState: ReaderTtsUiState? = null

    override fun ensureServiceStartedForPlayback(): TtsForegroundStartOutcome {
        startRequests++
        return nextOutcome
    }

    override fun onPlaybackStateChanged(state: ReaderTtsUiState) {
        lastState = state
    }

    override fun stopServiceIfRunning() {
        stopRequests++
    }
}

private class FakeBackgroundChapterLoader(
    private val chapters: List<Pair<OrderedChapterWithVolume, ChapterAst>>,
) : TtsBackgroundChapterLoader {
    val persistedProgress = ArrayList<Triple<Int, Int, Int>>() // (aid, cid, blockIndex)

    override suspend fun peekAdjacentChapterMeta(
        aid: Int,
        currentCid: Int,
        direction: Int,
    ): OrderedChapterWithVolume? {
        val idx = chapters.indexOfFirst { it.first.cid == currentCid }
        if (idx < 0) return null
        val step = if (direction >= 0) 1 else -1
        return chapters.getOrNull(idx + step)?.first
    }

    override suspend fun loadAdjacentSpeakableChapter(
        aid: Int,
        currentCid: Int,
        direction: Int,
        appLanguage: Wenku8API.AppLanguage,
    ): TtsAdjacentChapterResult {
        val idx = chapters.indexOfFirst { it.first.cid == currentCid }
        val isForward = direction >= 0
        if (idx < 0) return TtsAdjacentChapterResult.ReachedBookBoundary(isEndOfBook = isForward)
        val step = if (isForward) 1 else -1
        val target = chapters.getOrNull(idx + step)
            ?: return TtsAdjacentChapterResult.ReachedBookBoundary(isEndOfBook = isForward)
        return TtsAdjacentChapterResult.Loaded(target.first, target.second)
    }

    override suspend fun persistTtsProgress(
        aid: Int,
        novelTitle: String,
        vid: Int,
        volumeTitle: String,
        cid: Int,
        chapterTitle: String,
        blockIndex: Int,
        totalBlocks: Int,
        appLanguage: Wenku8API.AppLanguage,
    ) {
        persistedProgress.add(Triple(aid, cid, blockIndex))
    }
}

private class CoordinatorFakeSpeechAdapter : SpeechEngineAdapter {
    val spokenTexts = ArrayList<String>()
    private var activeUtteranceId: String? = null
    private var onDone: ((String) -> Unit)? = null

    override fun initialize(
        appLanguage: Wenku8API.AppLanguage,
        onInitialized: (Boolean) -> Unit,
        onUtteranceStarted: (String) -> Unit,
        onUtteranceDone: (String) -> Unit,
        onUtteranceError: (String) -> Unit,
    ) {
        onDone = onUtteranceDone
        onInitialized(true)
    }

    override fun initializeConfigured(
        appLanguage: Wenku8API.AppLanguage,
        config: TtsPlaybackConfig,
        excludedEnginePackages: Set<String>,
        onInitialized: (TtsInitResult) -> Unit,
        onUtteranceStarted: (String) -> Unit,
        onUtteranceDone: (String) -> Unit,
        onUtteranceError: (String) -> Unit,
    ) {
        onDone = onUtteranceDone
        onInitialized(
            TtsInitResult(
                success = true,
                activeEnginePackage = KnownTtsEngineCatalog.GOOGLE_TTS_PACKAGE,
                activeEngineLabel = "Google 语音识别与合成",
            ),
        )
    }

    override fun setSpeechRate(rate: Float) = Unit

    override fun speakFlush(text: String, utteranceId: String): Boolean {
        activeUtteranceId = utteranceId
        spokenTexts.add(text)
        return true
    }

    fun completeActive() {
        val id = activeUtteranceId ?: return
        onDone?.invoke(id)
    }

    override fun stop() {
        activeUtteranceId = null
    }

    override fun shutdown() {
        activeUtteranceId = null
    }
}
