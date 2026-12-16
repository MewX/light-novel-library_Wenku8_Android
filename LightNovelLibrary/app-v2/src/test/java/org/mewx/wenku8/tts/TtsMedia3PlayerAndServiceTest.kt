package org.mewx.wenku8.tts

import android.app.Notification
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.media.AudioManager
import android.media.session.MediaSession as PlatformMediaSession
import android.net.Uri
import android.os.Build
import android.os.Looper
import android.view.KeyEvent
import androidx.annotation.OptIn
import androidx.core.app.ServiceCompat
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.util.BitmapLoader
import androidx.media3.common.util.UnstableApi
import androidx.test.core.app.ApplicationProvider
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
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
        TtsPlaybackService.testBitmapLoaderOverride = null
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
            assertEquals(
                "https://img.wenku8.com/image/0/500/500s.jpg",
                player.mediaMetadata.artworkUri?.toString(),
            )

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
        val fakeArtworkLoader = RecordingCoverBitmapLoader()
        TtsPlaybackService.testBitmapLoaderOverride = fakeArtworkLoader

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
            assertEquals(
                "TtsPlaybackService must register its MediaSession via addSession() so Media3 posts MediaStyle controls",
                1,
                service.sessions.size,
            )
            assertTrue(
                "Media3 MediaNotificationManager must connect and mark playback ongoing",
                service.isPlaybackOngoing,
            )
            assertFalse(
                "Service must remain in foreground while actively speaking",
                shadowService.isForegroundStopped,
            )
            val playingNotification = shadowService.lastForegroundNotification
            assertNotNull(
                "Service must promote to foreground immediately for Android 15-17 WIU",
                playingNotification,
            )
            assertEquals(TtsPlaybackService.TTS_NOTIFICATION_ID, shadowService.lastForegroundNotificationId)
            val platformToken = extractMediaSessionToken(playingNotification!!)
            assertNotNull(
                "Foreground notification must carry android.mediaSession MediaSession.Token for Android 13-17 media controls",
                platformToken,
            )
            assertNotNull(
                "Foreground notification should carry the composed book cover largeIcon",
                playingNotification.getLargeIcon(),
            )
            assertEquals(
                listOf("https://img.wenku8.com/image/0/500/500s.jpg"),
                fakeArtworkLoader.requestedUris,
            )
            assertEquals(
                "DefaultMediaNotificationProvider must attach Previous, Play/Pause, and Next controls",
                3,
                playingNotification.actions?.size ?: 0,
            )
            assertEquals(
                "第一章 晨曦",
                playingNotification.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString(),
            )
            assertTrue(
                playingNotification.extras.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty().contains("星辰之书"),
            )
            val pauseLabel = playingNotification.actions[1].title?.toString()
            assertTrue(coordinator.uiState.value.isSpeaking)

            // Advancing to next utterance refreshes MediaStyle notification progress metadata automatically.
            coordinator.skipNext()
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            val expectedProgress =
                "${coordinator.uiState.value.activeUtteranceIndex + 1}/${coordinator.uiState.value.totalUtterances}"
            assertEquals("2/3", expectedProgress)
            val nextUtteranceNotif = shadowService.lastForegroundNotification!!
            assertTrue(
                "Notification subtitle should reflect updated utterance index ($expectedProgress), was: " +
                    nextUtteranceNotif.extras.getCharSequence(Notification.EXTRA_TEXT),
                nextUtteranceNotif.extras.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()
                    .contains(expectedProgress),
            )
            // Media3's CacheBitmapLoader must reuse the composed cover across utterances in the same book.
            assertEquals(1, fakeArtworkLoader.requestedUris.size)

            // Tapping the notification's Next action PendingIntent routes end-to-end through
            // MediaSessionService.onStartCommand -> MediaSession -> TtsMedia3Player -> Coordinator!
            val nextActionIntent = Shadows.shadowOf(nextUtteranceNotif.actions[2].actionIntent).savedIntent
            service.onStartCommand(nextActionIntent, 0, 2)
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            assertEquals(2, coordinator.uiState.value.activeUtteranceIndex)

            // Tapping the notification's Previous action PendingIntent steps back cleanly!
            val prevActionIntent = Shadows.shadowOf(
                shadowService.lastForegroundNotification!!.actions[0].actionIntent,
            ).savedIntent
            service.onStartCommand(prevActionIntent, 0, 3)
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            assertEquals(1, coordinator.uiState.value.activeUtteranceIndex)

            // Tapping the notification's Pause action PendingIntent pauses playback and flips button to Play!
            val pauseActionIntent = Shadows.shadowOf(
                shadowService.lastForegroundNotification!!.actions[1].actionIntent,
            ).savedIntent
            service.onStartCommand(pauseActionIntent, 0, 4)
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            assertFalse(coordinator.uiState.value.isSpeaking)
            val pausedByButtonNotif = shadowService.lastForegroundNotification!!
            assertEquals(3, pausedByButtonNotif.actions?.size ?: 0)
            assertTrue(
                "Center notification control should switch from Pause to Play when paused",
                pausedByButtonNotif.actions[1].title?.toString() != pauseLabel,
            )

            // Tapping the notification's Play action PendingIntent resumes playback and flips button back to Pause!
            val playActionIntent = Shadows.shadowOf(pausedByButtonNotif.actions[1].actionIntent).savedIntent
            service.onStartCommand(playActionIntent, 0, 5)
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            assertTrue(coordinator.uiState.value.isSpeaking)
            assertEquals(pauseLabel, shadowService.lastForegroundNotification!!.actions[1].title?.toString())

            // Re-delivering ACTION_START_FOREGROUND_TTS while Media3 already owns the foreground
            // notification must refresh via Media3 without wiping the 3 media control buttons.
            service.onStartCommand(startIntent, 0, 6)
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            val refreshedNotif = shadowService.lastForegroundNotification!!
            assertEquals(3, refreshedNotif.actions?.size ?: 0)
            assertNotNull(extractMediaSessionToken(refreshedNotif))

            // Swiping app from recents while actively speaking keeps TTS playing!
            service.onTaskRemoved(Intent())
            assertTrue(coordinator.uiState.value.isSpeaking)

            // Disconnecting headphones / Bluetooth (`ACTION_AUDIO_BECOMING_NOISY`) pauses TTS immediately
            // and flips the MediaStyle notification center action from Pause to Play!
            val context = ApplicationProvider.getApplicationContext<Context>()
            context.sendBroadcast(Intent(AudioManager.ACTION_AUDIO_BECOMING_NOISY))
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            assertFalse(coordinator.uiState.value.isSpeaking)
            val pausedNotif = shadowService.lastForegroundNotification!!
            assertEquals(3, pausedNotif.actions?.size ?: 0)
            assertTrue(
                "Center notification control should switch from Pause to Play on becoming noisy",
                pausedNotif.actions[1].title?.toString() != pauseLabel,
            )

            // Swiping app from recents once paused dismisses session & stops service cleanly.
            service.onTaskRemoved(Intent())
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            assertFalse(coordinator.uiState.value.isSessionOpen)
        } finally {
            controller.destroy()
            coordinator.shutdown()
        }
        assertTrue(
            "Session must be removed from MediaSessionService onDestroy",
            service.sessions.isEmpty(),
        )
    }

    @Suppress("DEPRECATION")
    private fun extractMediaSessionToken(notification: Notification): PlatformMediaSession.Token? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            notification.extras.getParcelable(
                Notification.EXTRA_MEDIA_SESSION,
                PlatformMediaSession.Token::class.java,
            )
        } else {
            notification.extras.getParcelable(Notification.EXTRA_MEDIA_SESSION)
        }

    @Test
    fun ttsPlaybackService_showsMediaControlsDuringAsyncTtsInitAndAfterInitCompletes() {
        val adapter = DeferrableInitSpeechAdapter(autoCompleteInit = false)
        val ch1 = sampleAst(501, "第一章 晨曦")
        val coordinator = TtsPlaybackCoordinator(
            engineAdapter = adapter,
            mainDispatcher = Dispatchers.Main.immediate,
            elapsedRealtimeClockMs = { 5_000L },
        )
        TtsPlaybackService.testCoordinatorOverride = coordinator
        TtsPlaybackService.testBitmapLoaderOverride = RecordingCoverBitmapLoader()

        val controller = Robolectric.buildService(TtsPlaybackService::class.java)
        val service = controller.create().get()
        try {
            // Mirrors real-device flow: startReadingSession enters STATE_BUFFERING before TTS onInit fires.
            coordinator.startReadingSession(ch1, 0, Wenku8API.AppLanguage.SC, novelTitle = "星辰之书")
            val startIntent = Intent(service, TtsPlaybackService::class.java).apply {
                action = TtsPlaybackService.ACTION_START_FOREGROUND_TTS
            }
            service.onStartCommand(startIntent, 0, 1)
            Shadows.shadowOf(Looper.getMainLooper()).idle()

            val shadowService = Shadows.shadowOf(service)
            assertTrue(coordinator.uiState.value.isInitializing)
            assertTrue(service.isPlaybackOngoing)
            val bufferingNotif = shadowService.lastForegroundNotification!!
            assertNotNull(extractMediaSessionToken(bufferingNotif))
            assertEquals(3, bufferingNotif.actions?.size ?: 0)
            assertEquals("第一章 晨曦", bufferingNotif.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString())

            // Once async TTS IPC onInit completes, MediaStyle controls remain active in STATE_READY.
            adapter.finishInitSuccess()
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            assertFalse(coordinator.uiState.value.isInitializing)
            assertTrue(coordinator.uiState.value.isSpeaking)
            val readyNotif = shadowService.lastForegroundNotification!!
            assertNotNull(extractMediaSessionToken(readyNotif))
            assertEquals(3, readyNotif.actions?.size ?: 0)
            assertFalse(shadowService.isForegroundStopped)
        } finally {
            controller.destroy()
            coordinator.shutdown()
        }
    }

    @Test
    fun ttsPlaybackService_promotesSynchronouslyWhenIsPlaybackOngoingRemainsTrueAfterDetach() {
        val adapter = DeferrableInitSpeechAdapter(autoCompleteInit = true)
        val ch1 = sampleAst(501, "第一章 晨曦")
        val coordinator = TtsPlaybackCoordinator(
            engineAdapter = adapter,
            mainDispatcher = Dispatchers.Main.immediate,
            elapsedRealtimeClockMs = { 5_000L },
        )
        TtsPlaybackService.testCoordinatorOverride = coordinator
        TtsPlaybackService.testBitmapLoaderOverride = RecordingCoverBitmapLoader()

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
            assertTrue("Media3 should mark playback ongoing after initial FGS start", service.isPlaybackOngoing)
            assertFalse(shadowService.isForegroundStopped)

            // Simulate Media3's pause/user-engaged timeout calling stopForeground(DETACH):
            // Service leaves foreground while Media3's sticky `isPlaybackOngoing` stays true (#280).
            coordinator.pausePlayback()
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            ServiceCompat.stopForeground(service, ServiceCompat.STOP_FOREGROUND_DETACH)
            assertTrue(shadowService.isForegroundStopped)
            assertTrue(
                "Media3 1.11.1 keeps sticky isPlaybackOngoing=true after stopForeground(DETACH)",
                service.isPlaybackOngoing,
            )

            // Background resume delivers ACTION_START_FOREGROUND_TTS while isPlaybackOngoing is
            // already true: startForeground() MUST be invoked SYNCHRONOUSLY before Looper.idle()
            // so Android 12–17 never throws ForegroundServiceDidNotStartInTimeException!
            coordinator.resumePlayback()
            service.onStartCommand(startIntent, 0, 2)
            assertFalse(
                "Service must promote to foreground synchronously inside onStartCommand before Looper drains",
                shadowService.isForegroundStopped,
            )
            val syncNotif = shadowService.lastForegroundNotification
            assertNotNull(syncNotif)
            assertEquals(TtsPlaybackService.TTS_NOTIFICATION_ID, shadowService.lastForegroundNotificationId)
            assertEquals(
                "Warm synchronous promotion should reuse cached Media3 notification with 3 controls",
                3,
                syncNotif!!.actions?.size ?: 0,
            )

            // Once main looper drains, Media3 refreshes notification cleanly with 3 controls & token.
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            assertFalse(shadowService.isForegroundStopped)
            val refreshedNotif = shadowService.lastForegroundNotification!!
            assertEquals(3, refreshedNotif.actions?.size ?: 0)
            assertNotNull(extractMediaSessionToken(refreshedNotif))
        } finally {
            controller.destroy()
            coordinator.shutdown()
        }
    }

    @Test
    fun ttsPlaybackService_actionMediaButton_promotesSynchronouslyWhenPausedAndStopsWhenSessionClosed() {
        val adapter = DeferrableInitSpeechAdapter(autoCompleteInit = true)
        val ch1 = sampleAst(501, "第一章 晨曦")
        val coordinator = TtsPlaybackCoordinator(
            engineAdapter = adapter,
            mainDispatcher = Dispatchers.Main.immediate,
            elapsedRealtimeClockMs = { 5_000L },
        )
        TtsPlaybackService.testCoordinatorOverride = coordinator
        TtsPlaybackService.testBitmapLoaderOverride = RecordingCoverBitmapLoader()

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
            // Pause and detach from foreground to mirror a paused notification after timeout.
            coordinator.pausePlayback()
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            val playActionIntent = Shadows.shadowOf(
                shadowService.lastForegroundNotification!!.actions[1].actionIntent,
            ).savedIntent
            assertEquals(Intent.ACTION_MEDIA_BUTTON, playActionIntent.action)
            ServiceCompat.stopForeground(service, ServiceCompat.STOP_FOREGROUND_DETACH)
            assertTrue(shadowService.isForegroundStopped)

            // Delivering Media3's PendingIntent.getForegroundService(ACTION_MEDIA_BUTTON) must
            // promote synchronously BEFORE Looper drains, then resume playback cleanly.
            service.onStartCommand(playActionIntent, 0, 2)
            assertFalse(
                "ACTION_MEDIA_BUTTON must call startForeground synchronously before async handler runs",
                shadowService.isForegroundStopped,
            )
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            assertTrue(coordinator.uiState.value.isSpeaking)
            assertFalse(shadowService.isForegroundStopped)

            // Now close the session completely and simulate a stale ACTION_MEDIA_BUTTON tap:
            // must still satisfy startForeground synchronously, then stop foreground & stopSelf!
            coordinator.stopAndDismiss()
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            ServiceCompat.stopForeground(service, ServiceCompat.STOP_FOREGROUND_REMOVE)
            val staleMediaIntent = Intent(Intent.ACTION_MEDIA_BUTTON).apply {
                putExtra(Intent.EXTRA_KEY_EVENT, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_PLAY))
            }
            service.onStartCommand(staleMediaIntent, 0, 3)
            assertFalse(
                "Stale ACTION_MEDIA_BUTTON must still promote synchronously to satisfy FGS contract",
                shadowService.isForegroundStopped,
            )
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            assertTrue(
                "Stale ACTION_MEDIA_BUTTON on closed session must tear down foreground notification cleanly",
                shadowService.isForegroundStopped,
            )
            assertTrue(shadowService.isStoppedBySelf)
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

@OptIn(UnstableApi::class)
private class RecordingCoverBitmapLoader : BitmapLoader {
    val requestedUris = mutableListOf<String>()

    override fun supportsMimeType(mimeType: String): Boolean = mimeType.startsWith("image/")

    override fun decodeBitmap(data: ByteArray): ListenableFuture<Bitmap> =
        Futures.immediateFuture(makeComposedSample())

    override fun loadBitmap(uri: Uri): ListenableFuture<Bitmap> {
        requestedUris.add(uri.toString())
        return Futures.immediateFuture(makeComposedSample())
    }

    private fun makeComposedSample(): Bitmap {
        val raw = Bitmap.createBitmap(200, 300, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.rgb(70, 130, 210))
        }
        return try {
            TtsMediaArtworkComposer.composePlayerBackdrop(raw)
        } finally {
            raw.recycle()
        }
    }
}
