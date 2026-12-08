package org.mewx.wenku8.tts

import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.os.Looper
import androidx.annotation.OptIn
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.mewx.wenku8.api.Wenku8API
import org.mewx.wenku8.data.local.db.dao.OrderedChapterWithVolume
import org.mewx.wenku8.data.local.preferences.Wenku8UserPreferences
import org.mewx.wenku8.reader.engine.ChapterAst
import org.mewx.wenku8.reader.engine.WenkuChapterParser
import org.mewx.wenku8.ui.reader.SpeechEngineAdapter
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.io.File

@OptIn(UnstableApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class TtsMedia3PlayerAndServiceTest {

    @After
    fun tearDown() {
        TtsPlaybackService.testCoordinatorOverride = null
    }

    private fun sampleAst(cid: Int, title: String): ChapterAst = WenkuChapterParser.parse(
        rawChapterText = "$title\n\n　　第一段话。\n\n　　第二段话。",
        aid = 500,
        vid = 50,
        cid = cid,
        volumeTitle = "第一卷",
        chapterTitle = title,
    )

    @Test
    fun media3Player_projectsBufferingReadyTransientFocusLossAndPrevNextActionsAccurately() {
        val adapter = DeferrableInitSpeechAdapter()
        val focus = MediaTestAudioFocusController()
        val ch1 = sampleAst(501, "第一章 晨曦")
        val ch2 = sampleAst(502, "第二章 夜幕")
        val prefsFlow = MutableStateFlow(
            Wenku8UserPreferences(ttsMediaSkipAction = TtsMediaSkipAction.SENTENCE),
        )
        val loader = SimpleMemoryChapterLoader(
            listOf(
                OrderedChapterWithVolume(500, 50, 0, "第一卷", 501, 0, "第一章 晨曦", false) to ch1,
                OrderedChapterWithVolume(500, 50, 0, "第一卷", 502, 1, "第二章 夜幕", false) to ch2,
            ),
        )
        val coordinator = TtsPlaybackCoordinator(
            engineAdapter = adapter,
            audioFocusController = focus,
            chapterLoader = loader,
            preferencesFlow = prefsFlow,
            initialPreferences = prefsFlow.value,
            mainDispatcher = Dispatchers.Main.immediate,
            elapsedRealtimeClockMs = { 5_000L },
        )
        val player = TtsMedia3Player(Looper.getMainLooper(), coordinator)

        try {
            // Initially idle with empty playlist.
            assertEquals(Player.STATE_IDLE, player.playbackState)
            assertFalse(player.playWhenReady)

            // 1. Immediately upon starting (BEFORE async TTS onInit completes), player reports
            // STATE_BUFFERING + playWhenReady=true so Android 15-17 WIU FGS promotion runs synchronously!
            coordinator.startReadingSession(ch1, 0, Wenku8API.AppLanguage.SC, novelTitle = "星辰之书")
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            assertEquals(Player.STATE_BUFFERING, player.playbackState)
            assertTrue(player.playWhenReady)
            assertEquals(3, player.mediaItemCount)
            assertEquals(TtsMedia3Player.CURRENT_PLAYLIST_INDEX, player.currentMediaItemIndex)
            assertEquals("第一章 晨曦", player.mediaMetadata.title?.toString())

            // 2. Once TTS onInit succeeds -> STATE_READY + playWhenReady=true.
            adapter.finishInitSuccess()
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            assertEquals(Player.STATE_READY, player.playbackState)
            assertTrue(player.playWhenReady)
            assertEquals(Player.PLAYBACK_SUPPRESSION_REASON_NONE, player.playbackSuppressionReason)

            // 3. Transient audio focus loss -> keeps playWhenReady=true with TRANSIENT_AUDIO_FOCUS_LOSS
            // suppression reason so MediaSessionService stays foreground for Android 17 background GAIN!
            focus.emit(TtsAudioFocusEvent.LOSS_TRANSIENT)
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            assertTrue(player.playWhenReady)
            assertEquals(
                Player.PLAYBACK_SUPPRESSION_REASON_TRANSIENT_AUDIO_FOCUS_LOSS,
                player.playbackSuppressionReason,
            )

            // Focus GAIN restores active playback cleanly.
            focus.emit(TtsAudioFocusEvent.GAIN)
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            assertEquals(Player.PLAYBACK_SUPPRESSION_REASON_NONE, player.playbackSuppressionReason)
            assertTrue(coordinator.uiState.value.isSpeaking)

            // 4. Lock-screen Next/Previous in SENTENCE mode moves utterance index.
            player.seekToNext()
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            assertEquals(1, coordinator.uiState.value.activeUtteranceIndex)
            player.seekToPrevious()
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            assertEquals(0, coordinator.uiState.value.activeUtteranceIndex)

            // 5. Switch setting to CHAPTER mode -> Lock-screen Next/Previous jumps chapters!
            prefsFlow.value = prefsFlow.value.copy(ttsMediaSkipAction = TtsMediaSkipAction.CHAPTER)
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            player.seekToNext()
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            assertEquals(502, coordinator.uiState.value.activeCid)
            assertEquals("第二章 夜幕", player.mediaMetadata.title?.toString())

            // 6. Pause, speed change, and stop commands route cleanly.
            player.playbackParameters = PlaybackParameters(1.5f, 1.1f)
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            assertEquals(1.5f, coordinator.uiState.value.speechRate, 0.01f)
            assertEquals(1.1f, coordinator.uiState.value.pitch, 0.01f)

            player.pause()
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            assertFalse(player.playWhenReady)
            assertFalse(coordinator.uiState.value.isSpeaking)

            player.stop()
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            assertEquals(Player.STATE_IDLE, player.playbackState)
            assertFalse(coordinator.uiState.value.isSessionOpen)
        } finally {
            player.release()
            coordinator.shutdown()
        }
    }

    @Test
    fun ttsPlaybackService_promotesToForeground_pausesOnBecomingNoisy_andHonorsTaskRemoved() {
        val adapter = DeferrableInitSpeechAdapter(autoCompleteInit = true)
        val ch1 = sampleAst(501, "第一章 晨曦")
        val coordinator = TtsPlaybackCoordinator(
            engineAdapter = adapter,
            mainDispatcher = Dispatchers.Main.immediate,
            elapsedRealtimeClockMs = { 5_000L },
        )
        TtsPlaybackService.testCoordinatorOverride = coordinator

        val controller = Robolectric.buildService(TtsPlaybackService::class.java)
        val service = controller.create().get()
        try {
            coordinator.startReadingSession(ch1, 0, Wenku8API.AppLanguage.SC, novelTitle = "星辰之书")
            val startIntent = Intent(service, TtsPlaybackService::class.java).apply {
                action = TtsPlaybackService.ACTION_START_FOREGROUND_TTS
            }
            service.onStartCommand(startIntent, 0, 1)
            Shadows.shadowOf(Looper.getMainLooper()).idle()

            val shadowService = Shadows.shadowOf(service)
            assertNotNull(
                "Service must promote to foreground immediately for Android 15-17 WIU",
                shadowService.lastForegroundNotification,
            )
            assertEquals(TtsPlaybackService.TTS_NOTIFICATION_ID, shadowService.lastForegroundNotificationId)
            assertTrue(coordinator.uiState.value.isSpeaking)

            // Swiping app from recents while actively speaking keeps TTS playing!
            service.onTaskRemoved(Intent())
            assertTrue(coordinator.uiState.value.isSpeaking)

            // Disconnecting headphones / Bluetooth (`ACTION_AUDIO_BECOMING_NOISY`) pauses TTS immediately!
            val context = ApplicationProvider.getApplicationContext<Context>()
            context.sendBroadcast(Intent(AudioManager.ACTION_AUDIO_BECOMING_NOISY))
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            assertFalse(coordinator.uiState.value.isSpeaking)

            // Swiping app from recents once paused dismisses session & stops service cleanly.
            service.onTaskRemoved(Intent())
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            assertFalse(coordinator.uiState.value.isSessionOpen)
        } finally {
            controller.destroy()
            coordinator.shutdown()
        }
    }

    @Test
    fun manifest_declaresForegroundMediaPlaybackServiceAndPermissions() {
        val manifest = File("src/main/AndroidManifest.xml").readText()
        assertTrue(manifest.contains("android.permission.FOREGROUND_SERVICE"))
        assertTrue(manifest.contains("android.permission.FOREGROUND_SERVICE_MEDIA_PLAYBACK"))
        assertTrue(manifest.contains("android.permission.WAKE_LOCK"))
        assertTrue(manifest.contains("android.permission.POST_NOTIFICATIONS"))
        assertTrue(manifest.contains("android:name=\".tts.TtsPlaybackService\""))
        assertTrue(manifest.contains("android:foregroundServiceType=\"mediaPlayback\""))
        assertTrue(manifest.contains("androidx.media3.session.MediaSessionService"))
    }
}

private class DeferrableInitSpeechAdapter(
    private val autoCompleteInit: Boolean = false,
) : SpeechEngineAdapter {
    private var pendingInit: ((TtsInitResult) -> Unit)? = null
    private var onDone: ((String) -> Unit)? = null

    override fun initialize(
        appLanguage: Wenku8API.AppLanguage,
        onInitialized: (Boolean) -> Unit,
        onUtteranceStarted: (String) -> Unit,
        onUtteranceDone: (String) -> Unit,
        onUtteranceError: (String) -> Unit,
    ) {
        onDone = onUtteranceDone
        if (autoCompleteInit) onInitialized(true)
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
        pendingInit = onInitialized
        if (autoCompleteInit) finishInitSuccess()
    }

    fun finishInitSuccess() {
        val cb = pendingInit
        pendingInit = null
        cb?.invoke(
            TtsInitResult(
                success = true,
                activeEnginePackage = KnownTtsEngineCatalog.GOOGLE_TTS_PACKAGE,
                activeEngineLabel = "Google 语音识别与合成",
            ),
        )
    }

    override fun setSpeechRate(rate: Float) = Unit
    override fun speakFlush(text: String, utteranceId: String): Boolean = true
    override fun stop() = Unit
    override fun shutdown() = Unit
}

private class MediaTestAudioFocusController : TtsAudioFocusController {
    override var hasFocus: Boolean = false
    private var listener: ((TtsAudioFocusEvent) -> Unit)? = null

    override fun requestFocus(onFocusChanged: (TtsAudioFocusEvent) -> Unit): Boolean {
        listener = onFocusChanged
        hasFocus = true
        return true
    }

    override fun abandonFocus() {
        hasFocus = false
        listener = null
    }

    fun emit(event: TtsAudioFocusEvent) {
        when (event) {
            TtsAudioFocusEvent.GAIN -> hasFocus = true
            TtsAudioFocusEvent.LOSS, TtsAudioFocusEvent.LOSS_TRANSIENT -> hasFocus = false
        }
        listener?.invoke(event)
    }
}

private class SimpleMemoryChapterLoader(
    private val chapters: List<Pair<OrderedChapterWithVolume, ChapterAst>>,
) : TtsBackgroundChapterLoader {
    override suspend fun loadAdjacentSpeakableChapter(
        aid: Int,
        currentCid: Int,
        direction: Int,
        appLanguage: Wenku8API.AppLanguage,
    ): TtsAdjacentChapterResult {
        val idx = chapters.indexOfFirst { it.first.cid == currentCid }
        val step = if (direction >= 0) 1 else -1
        val target = chapters.getOrNull(idx + step)
            ?: return TtsAdjacentChapterResult.ReachedBookBoundary(direction >= 0)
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
    ) = Unit
}
