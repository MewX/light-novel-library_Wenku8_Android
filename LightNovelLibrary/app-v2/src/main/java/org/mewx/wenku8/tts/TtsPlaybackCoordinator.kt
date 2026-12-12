package org.mewx.wenku8.tts

import android.content.Context
import android.os.PowerManager
import android.os.SystemClock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import org.mewx.wenku8.api.Wenku8API
import org.mewx.wenku8.data.local.preferences.Wenku8UserPreferences
import org.mewx.wenku8.reader.engine.ChapterAst
import org.mewx.wenku8.ui.reader.ReaderTtsController
import org.mewx.wenku8.ui.reader.ReaderTtsUiState
import org.mewx.wenku8.ui.reader.SpeechEngineAdapter

/** Outcome of requesting promotion of the `mediaPlayback` foreground service. */
enum class TtsForegroundStartOutcome {
    STARTED,
    BLOCKED_BY_SYSTEM_RESTRICTION,
    MISSING_PERMISSION,
}

/** Injectable bridge between [TtsPlaybackCoordinator] and the Android foreground `MediaSessionService`. */
interface TtsForegroundServiceBridge {
    fun ensureServiceStartedForPlayback(): TtsForegroundStartOutcome
    fun onPlaybackStateChanged(state: ReaderTtsUiState) = Unit
    fun stopServiceIfRunning() = Unit
}

object NoOpTtsForegroundServiceBridge : TtsForegroundServiceBridge {
    override fun ensureServiceStartedForPlayback(): TtsForegroundStartOutcome =
        TtsForegroundStartOutcome.STARTED
}

/** Injectable partial WakeLock boundary to prevent CPU deep-sleep stalls during TTS utterance gaps. */
interface TtsWakeLockController {
    fun acquireOrRenew()
    fun release()
}

object NoOpTtsWakeLockController : TtsWakeLockController {
    override fun acquireOrRenew() = Unit
    override fun release() = Unit
}

/**
 * Permission-safe Android `PARTIAL_WAKE_LOCK` wrapper with a hard per-acquire timeout ceiling so
 * an unexpected TTS stall can never hold the CPU awake indefinitely, and missing `WAKE_LOCK`
 * permission or OEM restrictions never crash playback.
 */
class AndroidTtsWakeLockController(
    appContext: Context,
    private val timeoutMs: Long = DEFAULT_WAKELOCK_SLICE_TIMEOUT_MS,
) : TtsWakeLockController {

    private val powerManager =
        appContext.applicationContext.getSystemService(Context.POWER_SERVICE) as? PowerManager
    private var wakeLock: PowerManager.WakeLock? = null

    @Synchronized
    override fun acquireOrRenew() {
        val pm = powerManager ?: return
        runCatching {
            val lock = wakeLock ?: pm.newWakeLock(
                PowerManager.PARTIAL_WAKE_LOCK,
                WAKELOCK_TAG,
            ).apply {
                setReferenceCounted(false)
                wakeLock = this
            }
            lock.acquire(timeoutMs)
        }
    }

    @Synchronized
    override fun release() {
        runCatching {
            val lock = wakeLock
            if (lock != null && lock.isHeld) {
                lock.release()
            }
        }
    }

    companion object {
        private const val WAKELOCK_TAG = "wenku8:tts_playback"
        const val DEFAULT_WAKELOCK_SLICE_TIMEOUT_MS = 15L * 60L * 1_000L // 15 min ceiling per slice
    }
}

/**
 * Process-scoped TTS playback coordinator decoupled from Compose UI lifecycle (`#265`, `#267`).
 *
 * Responsibilities:
 * - Owns the long-lived [ReaderTtsController] on an application-owned [CoroutineScope] so screen
 *   lock, switching to another app, or opening TTS Settings never disposes the active TTS session.
 * - Starts the `mediaPlayback` foreground service synchronously when playback begins while the
 *   Activity is visible (satisfying Android 15–17 WIU rules), while degrading gracefully without
 *   crashing if foreground-service or notification permissions are restricted.
 * - Drives background chapter transitions (auto-advancing at chapter end and handling Prev/Next
 *   chapter media buttons) via [TtsBackgroundChapterLoader] without relying on Compose `LaunchedEffect`.
 * - Persists spoken reading progress to Room in the background (throttled + flushed on pause/stop).
 * - Manages bounded `PARTIAL_WAKE_LOCK` acquisition/release and idle-pause service teardown.
 * - Coordinates audio-becoming-noisy pauses and mutual exclusion with TTS Settings voice previews.
 */
class TtsPlaybackCoordinator(
    engineAdapter: SpeechEngineAdapter,
    audioFocusController: TtsAudioFocusController = NoOpTtsAudioFocusController,
    private val chapterLoader: TtsBackgroundChapterLoader? = null,
    private val wakeLockController: TtsWakeLockController = NoOpTtsWakeLockController,
    private val foregroundServiceBridge: TtsForegroundServiceBridge = NoOpTtsForegroundServiceBridge,
    preferencesFlow: Flow<Wenku8UserPreferences>? = null,
    initialPreferences: Wenku8UserPreferences = Wenku8UserPreferences(),
    mainDispatcher: CoroutineDispatcher = Dispatchers.Main.immediate,
    private val elapsedRealtimeClockMs: (() -> Long)? = null,
    private val progressPersistThrottleMs: Long = DEFAULT_PROGRESS_PERSIST_THROTTLE_MS,
    private val pausedServiceIdleTimeoutMs: Long = DEFAULT_PAUSED_IDLE_TIMEOUT_MS,
) {
    private val coordinatorScope = CoroutineScope(SupervisorJob() + mainDispatcher)

    @Volatile
    private var latestAppLanguage: Wenku8API.AppLanguage = initialPreferences.appLanguage

    private var chapterTransitionJob: Job? = null
    private var pausedIdleTeardownJob: Job? = null
    private var lastPersistedCid: Int = 0
    private var lastPersistedBlockIndex: Int = -1
    private var lastPersistedAtMonoMs: Long = 0L
    private val stateListeners = LinkedHashSet<(ReaderTtsUiState) -> Unit>()

    // Granular non-PII GA4 session telemetry accumulators (#201).
    private var activeAnalyticsSessionStartMonoMs: Long = 0L
    private var activeAnalyticsUtterancesSpoken: Int = 0
    private var activeAnalyticsChaptersCrossed: Int = 0
    private var activeAnalyticsHadFallback: Boolean = false
    private var activeAnalyticsLastTrackedUtteranceKey: String = ""
    private var activeAnalyticsLastLoggedErrorKey: String = ""
    private var activeAnalyticsFallbackLogged: Boolean = false

    private val controller = ReaderTtsController(
        engineAdapter = engineAdapter,
        scope = coordinatorScope,
        audioFocusController = audioFocusController,
        initialConfig = initialPreferences.toTtsPlaybackConfig(),
        elapsedRealtimeClockMs = elapsedRealtimeClockMs,
        onChapterFinished = { completedCid ->
            handleChapterFinishedInBackground(completedCid)
        },
        onUtteranceProgressChanged = { aid, cid, blockIndex, totalBlocks ->
            scheduleBackgroundProgressPersist(
                aid = aid,
                cid = cid,
                blockIndex = blockIndex,
                totalBlocks = totalBlocks,
                force = false,
            )
        },
        onSkipPreviousChapterRequested = {
            skipAdjacentChapter(direction = -1, autoAdvanceFromChapterEnd = false)
        },
        onSkipNextChapterRequested = {
            skipAdjacentChapter(direction = +1, autoAdvanceFromChapterEnd = false)
        },
    )

    val uiState: StateFlow<ReaderTtsUiState> = controller.uiState

    init {
        if (preferencesFlow != null) {
            coordinatorScope.launch {
                preferencesFlow.collect { prefs ->
                    latestAppLanguage = prefs.appLanguage
                    controller.updateConfig(
                        newConfig = prefs.toTtsPlaybackConfig(),
                        appLanguage = prefs.appLanguage,
                    )
                }
            }
        }
        coordinatorScope.launch {
            controller.uiState.collect { state ->
                handleUiStateSideEffects(state)
            }
        }
    }

    fun addStateListener(listener: (ReaderTtsUiState) -> Unit) {
        synchronized(stateListeners) {
            stateListeners.add(listener)
        }
        listener(uiState.value)
    }

    fun removeStateListener(listener: (ReaderTtsUiState) -> Unit) {
        synchronized(stateListeners) {
            stateListeners.remove(listener)
        }
    }

    fun currentConfig(): TtsPlaybackConfig = controller.currentConfig()

    fun updateConfig(
        newConfig: TtsPlaybackConfig,
        appLanguage: Wenku8API.AppLanguage? = null,
    ) {
        if (appLanguage != null) {
            latestAppLanguage = appLanguage
        }
        controller.updateConfig(newConfig, appLanguage ?: latestAppLanguage)
    }

    /**
     * Starts speaking [ast] from [startFromBlockIndex]. Synchronously transitions controller state
     * to active/initializing BEFORE invoking [TtsForegroundServiceBridge.ensureServiceStartedForPlayback]
     * so `MediaSessionService` sees `STATE_BUFFERING`/`STATE_READY` + `playWhenReady = true`
     * immediately while the host Activity is still visible (Android 17 WIU requirement).
     */
    fun startReadingSession(
        ast: ChapterAst,
        startFromBlockIndex: Int,
        appLanguage: Wenku8API.AppLanguage,
        novelTitle: String = "",
        volumeTitle: String = ast.volumeTitle,
        chapterTitle: String = ast.chapterTitle,
        analyticsSource: String = "reader_toolbar",
    ) {
        latestAppLanguage = appLanguage
        cancelChapterTransition()
        cancelPausedIdleTeardown()
        val wasAlreadyOpen = uiState.value.isSessionOpen
        if (!wasAlreadyOpen) {
            beginTtsAnalyticsSession(analyticsSource)
        }
        controller.startChapter(
            ast = ast,
            startFromBlockIndex = startFromBlockIndex,
            appLanguage = appLanguage,
            novelTitle = novelTitle,
            volumeTitle = volumeTitle,
            chapterTitle = chapterTitle,
        )
        if (uiState.value.isPlaybackActiveForForegroundService) {
            ensureForegroundServiceAndWakeLock()
        }
    }

    fun togglePlayPause(appLanguage: Wenku8API.AppLanguage = latestAppLanguage) {
        latestAppLanguage = appLanguage
        val state = uiState.value
        if (!state.isSessionOpen) return
        if (state.isPlaybackActiveForForegroundService) {
            pausePlayback()
        } else {
            resumePlayback(appLanguage)
        }
    }

    fun pausePlayback() {
        cancelChapterTransition()
        flushCurrentProgressNow()
        controller.pausePlayback(abandonAudioFocus = true)
    }

    fun resumePlayback(appLanguage: Wenku8API.AppLanguage = latestAppLanguage) {
        latestAppLanguage = appLanguage
        if (!uiState.value.isSessionOpen) return
        cancelPausedIdleTeardown()
        controller.resumePlayback(appLanguage)
        if (uiState.value.isPlaybackActiveForForegroundService) {
            ensureForegroundServiceAndWakeLock()
        }
    }

    /** Called by `ACTION_AUDIO_BECOMING_NOISY` (Bluetooth disconnect / headphone unplug). */
    fun onAudioBecomingNoisy() {
        if (uiState.value.isPlaybackActiveForForegroundService) {
            pausePlayback()
        }
    }

    /**
     * Called right before TTS Settings plays an inline voice audition so two `TextToSpeech`
     * clients never collide on the same OEM/open-source engine.
     */
    fun pauseForAudition() {
        if (uiState.value.isPlaybackActiveForForegroundService) {
            pausePlayback()
        }
    }

    fun retryEngine(appLanguage: Wenku8API.AppLanguage = latestAppLanguage) {
        latestAppLanguage = appLanguage
        cancelPausedIdleTeardown()
        controller.retryEngine(appLanguage)
        if (uiState.value.isPlaybackActiveForForegroundService) {
            ensureForegroundServiceAndWakeLock()
        }
    }

    fun skipPrevious(appLanguage: Wenku8API.AppLanguage = latestAppLanguage) {
        latestAppLanguage = appLanguage
        cancelChapterTransition()
        cancelPausedIdleTeardown()
        controller.skipPrevious(appLanguage)
        if (uiState.value.isPlaybackActiveForForegroundService) {
            ensureForegroundServiceAndWakeLock()
        }
    }

    fun skipNext(appLanguage: Wenku8API.AppLanguage = latestAppLanguage) {
        latestAppLanguage = appLanguage
        cancelChapterTransition()
        cancelPausedIdleTeardown()
        controller.skipNext(appLanguage)
        if (uiState.value.isPlaybackActiveForForegroundService) {
            ensureForegroundServiceAndWakeLock()
        }
    }

    fun skipByMediaAction(
        forward: Boolean,
        appLanguage: Wenku8API.AppLanguage = latestAppLanguage,
    ) {
        latestAppLanguage = appLanguage
        if (!uiState.value.isSessionOpen) return
        cancelPausedIdleTeardown()
        controller.skipByMediaAction(forward = forward, appLanguage = appLanguage)
        if (uiState.value.isPlaybackActiveForForegroundService) {
            ensureForegroundServiceAndWakeLock()
        }
    }

    fun skipPreviousChapter(appLanguage: Wenku8API.AppLanguage = latestAppLanguage) {
        latestAppLanguage = appLanguage
        skipAdjacentChapter(direction = -1, autoAdvanceFromChapterEnd = false)
    }

    fun skipNextChapter(appLanguage: Wenku8API.AppLanguage = latestAppLanguage) {
        latestAppLanguage = appLanguage
        skipAdjacentChapter(direction = +1, autoAdvanceFromChapterEnd = false)
    }

    fun cycleSpeechRate(appLanguage: Wenku8API.AppLanguage = latestAppLanguage): Float {
        latestAppLanguage = appLanguage
        return controller.cycleSpeechRate(appLanguage)
    }

    fun setSpeechRate(rate: Float, appLanguage: Wenku8API.AppLanguage = latestAppLanguage) {
        latestAppLanguage = appLanguage
        controller.setSpeechRate(rate, appLanguage)
    }

    fun setPitch(pitch: Float, appLanguage: Wenku8API.AppLanguage = latestAppLanguage) {
        latestAppLanguage = appLanguage
        controller.setPitch(pitch, appLanguage)
    }

    fun setSleepTimer(minutes: Int) {
        controller.setSleepTimer(minutes)
    }

    fun clearFallbackNotice() {
        controller.clearFallbackNotice()
    }

    fun clearBackgroundPlaybackNotice() {
        controller.clearBackgroundPlaybackNotice()
    }

    /**
     * Called by [TtsPlaybackService] if promoting the service via `startForeground` is denied by
     * missing permission or Android 12–17 background start restrictions. Keeps foreground playback
     * running without crashing while surfacing an actionable notice.
     */
    fun onForegroundPromotionDenied(isMissingPermission: Boolean) {
        val msg = if (isMissingPermission) {
            "后台播放权限受限，亮屏期间仍可正常听读；如需息屏听读请检查系统权限设置"
        } else {
            "系统限制了后台服务启动，亮屏期间仍可正常听读；如需息屏听读请在系统电池设置中设为不受限制"
        }
        controller.setBackgroundPlaybackNotice(msg)
    }

    fun stopAndDismiss(endReason: String = "user_stop") {
        endTtsAnalyticsSession(endReason)
        cancelChapterTransition()
        cancelPausedIdleTeardown()
        flushCurrentProgressNow()
        controller.stopAndDismiss()
        wakeLockController.release()
        foregroundServiceBridge.stopServiceIfRunning()
    }

    /** Option A helper: stops TTS cleanly when the user explicitly exits the Reader back to Bookshelf/Detail. */
    fun stopIfSessionMatchesNovel(aid: Int) {
        val state = uiState.value
        if (state.isSessionOpen && (aid <= 0 || state.activeAid == aid || state.activeAid == 0)) {
            stopAndDismiss(endReason = "reader_exit")
        }
    }

    fun shutdown() {
        endTtsAnalyticsSession(endReason = "shutdown")
        cancelChapterTransition()
        cancelPausedIdleTeardown()
        controller.close()
        wakeLockController.release()
        foregroundServiceBridge.stopServiceIfRunning()
        synchronized(stateListeners) {
            stateListeners.clear()
        }
        coordinatorScope.cancel()
    }

    private fun ensureForegroundServiceAndWakeLock() {
        wakeLockController.acquireOrRenew()
        when (foregroundServiceBridge.ensureServiceStartedForPlayback()) {
            TtsForegroundStartOutcome.STARTED -> {
                if (uiState.value.backgroundPlaybackNotice != null) {
                    controller.clearBackgroundPlaybackNotice()
                }
            }
            TtsForegroundStartOutcome.MISSING_PERMISSION -> {
                controller.setBackgroundPlaybackNotice(
                    "后台播放权限受限，亮屏期间仍可正常听读；如需息屏听读请检查系统权限设置",
                )
            }
            TtsForegroundStartOutcome.BLOCKED_BY_SYSTEM_RESTRICTION -> {
                controller.setBackgroundPlaybackNotice(
                    "系统限制了后台服务启动，亮屏期间仍可正常听读；如需息屏听读请在系统电池设置中设为不受限制",
                )
            }
        }
    }

    private fun handleChapterFinishedInBackground(completedCid: Int) {
        val state = uiState.value
        if (!state.isSessionOpen || state.activeCid != completedCid) return
        if (chapterLoader == null) {
            // Fallback when running without a background loader (e.g. legacy UI-only test).
            controller.reportChapterTransitionEnded(
                message = "本章已朗读完毕",
                dismissSession = false,
            )
            return
        }
        skipAdjacentChapter(direction = +1, autoAdvanceFromChapterEnd = true)
    }

    private fun skipAdjacentChapter(
        direction: Int,
        autoAdvanceFromChapterEnd: Boolean,
    ) {
        val state = uiState.value
        val loader = chapterLoader
        if (!state.isSessionOpen || loader == null || state.activeAid <= 0 || state.activeCid <= 0) {
            return
        }
        cancelChapterTransition()
        cancelPausedIdleTeardown()

        val aid = state.activeAid
        val currentCid = state.activeCid
        val novelTitle = state.novelTitle
        val lang = latestAppLanguage

        wakeLockController.acquireOrRenew()
        chapterTransitionJob = coordinatorScope.launch {
            try {
                val previewMeta = loader.peekAdjacentChapterMeta(aid, currentCid, direction)
                if (previewMeta != null) {
                    controller.markChapterTransitionLoading(targetChapterTitle = previewMeta.chapterTitle)
                    ensureForegroundServiceAndWakeLock()
                }

                when (
                    val result = loader.loadAdjacentSpeakableChapter(
                        aid = aid,
                        currentCid = currentCid,
                        direction = direction,
                        appLanguage = lang,
                    )
                ) {
                    is TtsAdjacentChapterResult.Loaded -> {
                        val meta = result.chapterMeta
                        if (activeAnalyticsSessionStartMonoMs > 0L) {
                            activeAnalyticsChaptersCrossed += 1
                        }
                        controller.startChapter(
                            ast = result.ast,
                            startFromBlockIndex = 0,
                            appLanguage = lang,
                            novelTitle = novelTitle,
                            volumeTitle = meta.volumeTitle,
                            chapterTitle = meta.chapterTitle,
                        )
                        scheduleBackgroundProgressPersist(
                            aid = aid,
                            cid = meta.cid,
                            blockIndex = 0,
                            totalBlocks = result.ast.blocks.size,
                            force = true,
                        )
                        ensureForegroundServiceAndWakeLock()
                    }
                    is TtsAdjacentChapterResult.ReachedBookBoundary -> {
                        if (autoAdvanceFromChapterEnd) {
                            controller.reportChapterTransitionEnded(
                                message = "已朗读至本书末尾",
                                dismissSession = false,
                            )
                        } else if (result.isEndOfBook) {
                            controller.reportChapterTransitionEnded(
                                message = "已经是最后一章",
                                dismissSession = false,
                            )
                        } else {
                            // At first chapter and user pressed Prev Chapter -> restart current chapter cleanly.
                            controller.skipPrevious(lang)
                        }
                    }
                    is TtsAdjacentChapterResult.LoadFailed -> {
                        controller.reportChapterTransitionEnded(
                            message = result.message,
                            dismissSession = false,
                        )
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Throwable) {
                controller.reportChapterTransitionEnded(
                    message = "章节切换失败，请重试",
                    dismissSession = false,
                )
            }
        }
    }

    private fun handleUiStateSideEffects(state: ReaderTtsUiState) {
        trackTtsAnalyticsSideEffects(state)
        if (state.isPlaybackActiveForForegroundService) {
            cancelPausedIdleTeardown()
            wakeLockController.acquireOrRenew()
        } else {
            wakeLockController.release()
            if (state.isSessionOpen) {
                schedulePausedIdleTeardown()
            } else {
                cancelPausedIdleTeardown()
                foregroundServiceBridge.stopServiceIfRunning()
            }
        }
        foregroundServiceBridge.onPlaybackStateChanged(state)
        val snapshotListeners = synchronized(stateListeners) { stateListeners.toList() }
        for (listener in snapshotListeners) {
            runCatching { listener(state) }
        }
    }

    private fun schedulePausedIdleTeardown() {
        if (pausedServiceIdleTimeoutMs <= 0L) return
        if (pausedIdleTeardownJob?.isActive == true) return
        pausedIdleTeardownJob = coordinatorScope.launch {
            delay(pausedServiceIdleTimeoutMs)
            val current = uiState.value
            if (current.isSessionOpen && !current.isPlaybackActiveForForegroundService) {
                wakeLockController.release()
                foregroundServiceBridge.stopServiceIfRunning()
            }
        }
    }

    private fun cancelPausedIdleTeardown() {
        pausedIdleTeardownJob?.cancel()
        pausedIdleTeardownJob = null
    }

    private fun cancelChapterTransition() {
        chapterTransitionJob?.cancel()
        chapterTransitionJob = null
    }

    private fun beginTtsAnalyticsSession(source: String) {
        activeAnalyticsSessionStartMonoMs = currentMonotonicMs()
        activeAnalyticsUtterancesSpoken = 0
        activeAnalyticsChaptersCrossed = 0
        activeAnalyticsHadFallback = false
        activeAnalyticsLastTrackedUtteranceKey = ""
        activeAnalyticsLastLoggedErrorKey = ""
        activeAnalyticsFallbackLogged = false
        val cfg = controller.currentConfig()
        val primaryCategory = if (cfg.preferredEnginePackage.isNotBlank()) {
            KnownTtsEngineCatalog.describe(cfg.preferredEnginePackage).category.name
        } else {
            "auto"
        }
        org.mewx.wenku8.util.AnalyticsTracker.logTtsSessionStart(
            source = source,
            backendType = cfg.backendType.name,
            engineCategory = primaryCategory,
            mediaSkipAction = cfg.mediaSkipAction.name,
        )
    }

    private fun trackTtsAnalyticsSideEffects(state: ReaderTtsUiState) {
        if (!state.isSessionOpen) return
        if (state.isSpeaking && state.totalUtterances > 0) {
            val utteranceKey = "${state.activeCid}:${state.activeUtteranceIndex}"
            if (utteranceKey != activeAnalyticsLastTrackedUtteranceKey) {
                activeAnalyticsLastTrackedUtteranceKey = utteranceKey
                activeAnalyticsUtterancesSpoken += 1
            }
        }
        if (state.isFallbackActive && !activeAnalyticsFallbackLogged) {
            activeAnalyticsFallbackLogged = true
            activeAnalyticsHadFallback = true
            val cfg = controller.currentConfig()
            val fromCat = if (cfg.preferredEnginePackage.isNotBlank()) {
                KnownTtsEngineCatalog.describe(cfg.preferredEnginePackage).category.name
            } else {
                "auto"
            }
            val toCat = if (state.activeEnginePackage.isNotBlank()) {
                KnownTtsEngineCatalog.describe(state.activeEnginePackage).category.name
            } else {
                "unknown"
            }
            org.mewx.wenku8.util.AnalyticsTracker.logTtsEngineFallback(
                fromCategory = fromCat,
                toCategory = toCat,
                trigger = "auto_fallback",
            )
        }
        if (state.diagnosticReason != TtsDiagnosticReason.NONE) {
            val errKey = "${state.diagnosticReason.name}:${state.activeEnginePackage}"
            if (errKey != activeAnalyticsLastLoggedErrorKey) {
                activeAnalyticsLastLoggedErrorKey = errKey
                val engineCat = if (state.activeEnginePackage.isNotBlank()) {
                    KnownTtsEngineCatalog.describe(state.activeEnginePackage).category.name
                } else {
                    "none"
                }
                org.mewx.wenku8.util.AnalyticsTracker.logTtsEngineError(
                    diagnosticReason = state.diagnosticReason.name,
                    backendType = controller.currentConfig().backendType.name,
                    engineCategory = engineCat,
                )
            }
        }
    }

    private fun endTtsAnalyticsSession(endReason: String) {
        val startedAt = activeAnalyticsSessionStartMonoMs
        if (startedAt <= 0L) return
        val durationSec = ((currentMonotonicMs() - startedAt).coerceAtLeast(0L) / 1000L)
        org.mewx.wenku8.util.AnalyticsTracker.logTtsSessionEnd(
            durationSec = durationSec,
            utterancesSpoken = activeAnalyticsUtterancesSpoken,
            chaptersCrossed = activeAnalyticsChaptersCrossed,
            backendType = controller.currentConfig().backendType.name,
            hadFallback = activeAnalyticsHadFallback,
            endReason = endReason,
        )
        activeAnalyticsSessionStartMonoMs = 0L
        activeAnalyticsUtterancesSpoken = 0
        activeAnalyticsChaptersCrossed = 0
        activeAnalyticsHadFallback = false
        activeAnalyticsLastTrackedUtteranceKey = ""
        activeAnalyticsLastLoggedErrorKey = ""
        activeAnalyticsFallbackLogged = false
    }

    private fun currentMonotonicMs(): Long {
        elapsedRealtimeClockMs?.let { return it() }
        val sys = runCatching { SystemClock.elapsedRealtime() }.getOrDefault(0L)
        return if (sys > 0L) sys else System.currentTimeMillis()
    }

    private fun flushCurrentProgressNow() {
        val state = uiState.value
        if (!state.isSessionOpen || state.activeAid <= 0 || state.activeCid <= 0) return
        scheduleBackgroundProgressPersist(
            aid = state.activeAid,
            cid = state.activeCid,
            blockIndex = state.activeBlockIndex,
            totalBlocks = state.totalBlocks,
            force = true,
        )
    }

    private fun scheduleBackgroundProgressPersist(
        aid: Int,
        cid: Int,
        blockIndex: Int,
        totalBlocks: Int,
        force: Boolean,
    ) {
        val loader = chapterLoader ?: return
        if (aid <= 0 || cid <= 0) return
        val nowMs = currentMonotonicMs()
        val chapterChanged = cid != lastPersistedCid
        val blockChanged = blockIndex != lastPersistedBlockIndex
        if (!force && !chapterChanged && (!blockChanged || (nowMs - lastPersistedAtMonoMs) < progressPersistThrottleMs)) {
            return
        }
        lastPersistedCid = cid
        lastPersistedBlockIndex = blockIndex
        lastPersistedAtMonoMs = nowMs

        val stateSnapshot = uiState.value
        val lang = latestAppLanguage
        coordinatorScope.launch {
            loader.persistTtsProgress(
                aid = aid,
                novelTitle = stateSnapshot.novelTitle,
                vid = stateSnapshot.activeVid,
                volumeTitle = stateSnapshot.volumeTitle,
                cid = cid,
                chapterTitle = stateSnapshot.chapterTitle,
                blockIndex = blockIndex,
                totalBlocks = totalBlocks,
                appLanguage = lang,
            )
        }
    }

    companion object {
        const val DEFAULT_PROGRESS_PERSIST_THROTTLE_MS = 3_000L
        const val DEFAULT_PAUSED_IDLE_TIMEOUT_MS = 15L * 60L * 1_000L // 15 minutes paused -> stop FGS
    }
}
