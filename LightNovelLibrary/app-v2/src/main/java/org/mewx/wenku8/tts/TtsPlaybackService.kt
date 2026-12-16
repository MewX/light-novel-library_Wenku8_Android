package org.mewx.wenku8.tts

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import androidx.annotation.OptIn
import androidx.annotation.VisibleForTesting
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.media3.common.util.BitmapLoader
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.CommandButton
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaNotification
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import androidx.media3.session.MediaStyleNotificationHelper
import com.google.common.collect.ImmutableList
import org.mewx.wenku8.MainActivity
import org.mewx.wenku8.R
import org.mewx.wenku8.Wenku8V2Application
import org.mewx.wenku8.ui.reader.ReaderTtsUiState

/**
 * Permission-safe runtime queries for notification and battery-optimization state so UI guidance
 * and playback code never throw on OEM ROMs or stripped test environments.
 */
object TtsPermissionHelper {
    fun areNotificationsEnabled(context: Context): Boolean = runCatching {
        NotificationManagerCompat.from(context.applicationContext).areNotificationsEnabled()
    }.getOrDefault(true)

    fun isIgnoringBatteryOptimizations(context: Context): Boolean = runCatching {
        val pm = context.applicationContext.getSystemService(Context.POWER_SERVICE) as? PowerManager
            ?: return false
        pm.isIgnoringBatteryOptimizations(context.applicationContext.packageName)
    }.getOrDefault(false)
}

/**
 * Production [TtsForegroundServiceBridge] that starts/stops [TtsPlaybackService] while catching
 * `ForegroundServiceStartNotAllowedException` (`IllegalStateException`) and `SecurityException`
 * so restricted environments degrade cleanly to foreground playback instead of crashing.
 */
class AndroidTtsForegroundServiceBridge(
    private val appContext: Context,
) : TtsForegroundServiceBridge {

    override fun ensureServiceStartedForPlayback(): TtsForegroundStartOutcome {
        val intent = Intent(appContext, TtsPlaybackService::class.java).apply {
            action = TtsPlaybackService.ACTION_START_FOREGROUND_TTS
        }
        return try {
            ContextCompat.startForegroundService(appContext, intent)
            TtsForegroundStartOutcome.STARTED
        } catch (_: SecurityException) {
            TtsForegroundStartOutcome.MISSING_PERMISSION
        } catch (_: IllegalStateException) {
            // Includes API 31+ ForegroundServiceStartNotAllowedException.
            TtsForegroundStartOutcome.BLOCKED_BY_SYSTEM_RESTRICTION
        } catch (_: RuntimeException) {
            TtsForegroundStartOutcome.BLOCKED_BY_SYSTEM_RESTRICTION
        }
    }

    override fun stopServiceIfRunning() {
        runCatching {
            appContext.stopService(Intent(appContext, TtsPlaybackService::class.java))
        }
    }
}

/**
 * Media3 [MediaSessionService] hosting `foregroundServiceType="mediaPlayback"` for continuous
 * screen-off and background TTS reading (`#265`, `#267`).
 *
 * - Provides lock-screen and notification media controls (with Android 13–17 `MediaStyle`
 *   runtime `POST_NOTIFICATIONS` exemption).
 * - Preserves Android 15–17 While-In-Use (WIU) audio privileges by promoting to foreground
 *   promptly inside [onStartCommand] with `FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK`.
 * - Listens to [AudioManager.ACTION_AUDIO_BECOMING_NOISY] so unplugging headphones or
 *   disconnecting Bluetooth immediately pauses speech instead of blasting through the speaker.
 * - Handles missing permissions or OS foreground-start restrictions safely without crashing.
 */
@OptIn(UnstableApi::class)
class TtsPlaybackService : MediaSessionService() {

    private var ttsPlayer: TtsMedia3Player? = null
    private var mediaSession: MediaSession? = null
    private var artworkBitmapLoader: TtsCoverArtworkBitmapLoader? = null
    private var noisyReceiverRegistered: Boolean = false
    private var boundCoordinator: TtsPlaybackCoordinator? = null
    private var lastMedia3Notification: Notification? = null
    private val mainHandler = Handler(Looper.getMainLooper())
    private var pendingInactiveMediaButtonStopRunnable: Runnable? = null

    private val becomingNoisyReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY) {
                boundCoordinator?.onAudioBecomingNoisy()
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        ensureNotificationChannel()

        val notificationProvider = DefaultMediaNotificationProvider.Builder(this)
            .setNotificationId(TTS_NOTIFICATION_ID)
            .setChannelId(TTS_NOTIFICATION_CHANNEL_ID)
            .setChannelName(R.string.tts_notification_channel_name)
            .build()
            .apply {
                setSmallIcon(R.drawable.ic_notification_tts)
            }
        setMediaNotificationProvider(
            CachingMediaNotificationProvider(
                delegate = notificationProvider,
                onNotificationBuilt = { built ->
                    if (built.notificationId == TTS_NOTIFICATION_ID) {
                        lastMedia3Notification = built.notification
                    }
                },
            ),
        )
        setListener(
            object : Listener {
                override fun onForegroundServiceStartNotAllowedException() {
                    boundCoordinator?.onForegroundPromotionDenied(isMissingPermission = false)
                }
            },
        )

        val coordinator = resolveCoordinator()
        boundCoordinator = coordinator
        if (coordinator != null) {
            val appContainer = (application as? Wenku8V2Application)?.appContainer
            val coverUrlProvider: (Int) -> String = { aid ->
                appContainer?.wenkuApiClient?.resolveCoverUrl(aid)
                    ?.takeIf { it.isNotBlank() }
                    ?: TtsMedia3Player.defaultCoverUrlForAid(aid)
            }
            val player = TtsMedia3Player(Looper.getMainLooper(), coordinator, coverUrlProvider)
            ttsPlayer = player
            val bitmapLoader = testBitmapLoaderOverride
                ?: TtsCoverArtworkBitmapLoader(applicationContext).also { artworkBitmapLoader = it }
            val session = MediaSession.Builder(this, player)
                .setId(MEDIA_SESSION_ID)
                .setSessionActivity(buildReturnToReaderPendingIntent())
                .setBitmapLoader(bitmapLoader)
                .build()
            mediaSession = session
            // Register with MediaSessionService immediately so MediaNotificationManager connects
            // its internal MediaController and posts DefaultMediaNotificationProvider's full
            // MediaStyle notification (Play/Pause + Prev/Next controls + platform MediaSession token).
            addSession(session)
        }

        registerBecomingNoisyReceiver()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val result = super.onStartCommand(intent, flags, startId)
        when (intent?.action) {
            ACTION_START_FOREGROUND_TTS -> {
                cancelPendingInactiveMediaButtonStop()
                val state = boundCoordinator?.uiState?.value
                val stillActive = state?.isPlaybackActiveForForegroundService == true
                if (!stillActive) {
                    lastMedia3Notification = null
                    // Satisfy startForegroundService() contract before immediately tearing down.
                    promoteToForegroundSafely(state, preferCachedMediaNotification = false)
                    runCatching {
                        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
                    }
                    stopSelf(startId)
                } else {
                    // Always satisfy startForegroundService() synchronously FIRST, even when
                    // Media3's sticky `isPlaybackOngoing` is already true (Media3 1.11.1 does not
                    // reset `startedInForeground` after `stopForeground(DETACH)`, and
                    // `triggerNotificationUpdate()` executes asynchronously) (#280).
                    val media3AlreadyConnected = isPlaybackOngoing
                    promoteToForegroundSafely(
                        state = state,
                        preferCachedMediaNotification = media3AlreadyConnected,
                    )
                    // Only ask Media3 to refresh when its internal MediaController has already
                    // connected; calling `triggerNotificationUpdate()` before initial connection
                    // causes Media3's `MediaNotificationManager` to call `removeNotification()`.
                    if (media3AlreadyConnected) {
                        runCatching { triggerNotificationUpdate() }
                    }
                }
            }

            Intent.ACTION_MEDIA_BUTTON -> {
                // Media3's DefaultActionFactory dispatches paused-state Play/Prev/Next actions via
                // PendingIntent.getForegroundService(ACTION_MEDIA_BUTTON) and posts handling
                // asynchronously to the session handler. Promote synchronously here so Android's
                // 5s FGS deadline can never expire if playback fails to become ongoing (#280).
                val state = boundCoordinator?.uiState?.value
                val sessionOpen = state?.isSessionOpen == true
                promoteToForegroundSafely(
                    state = state,
                    preferCachedMediaNotification = isPlaybackOngoing && sessionOpen,
                )
                if (!sessionOpen) {
                    scheduleInactiveMediaButtonStop(startId)
                }
            }
        }
        return result
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = mediaSession

    override fun onTaskRemoved(rootIntent: Intent?) {
        val active = boundCoordinator?.uiState?.value?.isPlaybackActiveForForegroundService == true
        if (!active) {
            boundCoordinator?.stopAndDismiss()
            stopSelf()
        }
    }

    override fun onDestroy() {
        cancelPendingInactiveMediaButtonStop()
        lastMedia3Notification = null
        unregisterBecomingNoisyReceiver()
        clearListener()
        mediaSession?.let { session ->
            if (isSessionAdded(session)) {
                removeSession(session)
            }
            session.release()
        }
        mediaSession = null
        artworkBitmapLoader?.close()
        artworkBitmapLoader = null
        ttsPlayer?.release()
        ttsPlayer = null
        boundCoordinator = null
        super.onDestroy()
    }

    private fun resolveCoordinator(): TtsPlaybackCoordinator? {
        testCoordinatorOverride?.let { return it }
        return (application as? Wenku8V2Application)?.appContainer?.ttsPlaybackCoordinator
    }

    private fun buildReturnToReaderPendingIntent(): PendingIntent {
        val openIntent = Intent(this, MainActivity::class.java).apply {
            action = ACTION_OPEN_ACTIVE_TTS_READER
            putExtra(EXTRA_OPEN_ACTIVE_TTS_READER, true)
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        return PendingIntent.getActivity(this, SESSION_ACTIVITY_REQUEST_CODE, openIntent, flags)
    }

    private fun ensureNotificationChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        runCatching {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            if (nm.getNotificationChannel(TTS_NOTIFICATION_CHANNEL_ID) == null) {
                val channel = NotificationChannel(
                    TTS_NOTIFICATION_CHANNEL_ID,
                    getString(R.string.tts_notification_channel_name),
                    NotificationManager.IMPORTANCE_LOW,
                ).apply {
                    setShowBadge(false)
                }
                nm.createNotificationChannel(channel)
            }
        }
    }

    private fun scheduleInactiveMediaButtonStop(startId: Int) {
        cancelPendingInactiveMediaButtonStop()
        val stopRunnable = Runnable {
            pendingInactiveMediaButtonStopRunnable = null
            val latest = boundCoordinator?.uiState?.value
            if (latest?.isSessionOpen != true && latest?.isPlaybackActiveForForegroundService != true) {
                lastMedia3Notification = null
                runCatching {
                    ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
                }
                stopSelf(startId)
            }
        }
        pendingInactiveMediaButtonStopRunnable = stopRunnable
        mainHandler.post(stopRunnable)
    }

    private fun cancelPendingInactiveMediaButtonStop() {
        pendingInactiveMediaButtonStopRunnable?.let { mainHandler.removeCallbacks(it) }
        pendingInactiveMediaButtonStopRunnable = null
    }

    /**
     * Immediately satisfies Android 12–17's `startForegroundService()` contract on
     * [TTS_NOTIFICATION_ID], preferring the latest Media3 notification during warm resumes to avoid
     * control-button flicker, or falling back to a lightweight `MediaStyle` bootstrap notification
     * using the exact same ID and platform [MediaSession] token (preserving Android 13–17
     * `POST_NOTIFICATIONS` media exemption), while catching `SecurityException` and
     * `ForegroundServiceStartNotAllowedException` cleanly.
     */
    private fun promoteToForegroundSafely(
        state: ReaderTtsUiState?,
        preferCachedMediaNotification: Boolean = false,
    ) {
        val notification = if (preferCachedMediaNotification) {
            lastMedia3Notification ?: buildBootstrapForegroundNotification(state)
        } else {
            buildBootstrapForegroundNotification(state)
        }

        val foregroundServiceType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
        } else {
            0
        }
        try {
            ServiceCompat.startForeground(
                this,
                TTS_NOTIFICATION_ID,
                notification,
                foregroundServiceType,
            )
        } catch (_: SecurityException) {
            boundCoordinator?.onForegroundPromotionDenied(isMissingPermission = true)
        } catch (_: IllegalStateException) {
            // Includes API 31+ ForegroundServiceStartNotAllowedException.
            boundCoordinator?.onForegroundPromotionDenied(isMissingPermission = false)
        }
    }

    private fun buildBootstrapForegroundNotification(state: ReaderTtsUiState?): Notification {
        val title = state?.chapterTitle?.takeIf { it.isNotBlank() }
            ?: state?.novelTitle?.takeIf { it.isNotBlank() }
            ?: getString(R.string.tts_notification_default_title)
        val text = state?.currentSnippet?.takeIf { it.isNotBlank() }
            ?: getString(R.string.tts_notification_preparing)
        val builder = NotificationCompat.Builder(this, TTS_NOTIFICATION_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification_tts)
            .setContentTitle(title)
            .setContentText(text)
            .setContentIntent(buildReturnToReaderPendingIntent())
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_TRANSPORT)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            builder.setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
        }
        mediaSession?.let { session ->
            builder.setStyle(MediaStyleNotificationHelper.MediaStyle(session))
        }
        return builder.build()
    }

    private class CachingMediaNotificationProvider(
        private val delegate: MediaNotification.Provider,
        private val onNotificationBuilt: (MediaNotification) -> Unit,
    ) : MediaNotification.Provider {
        override fun createNotification(
            mediaSession: MediaSession,
            mediaButtonPreferences: ImmutableList<CommandButton>,
            actionFactory: MediaNotification.ActionFactory,
            onNotificationChangedCallback: MediaNotification.Provider.Callback,
        ): MediaNotification {
            val wrappedCallback = MediaNotification.Provider.Callback { updated ->
                onNotificationBuilt(updated)
                onNotificationChangedCallback.onNotificationChanged(updated)
            }
            return delegate.createNotification(
                mediaSession,
                mediaButtonPreferences,
                actionFactory,
                wrappedCallback,
            ).also(onNotificationBuilt)
        }

        override fun handleCustomCommand(
            session: MediaSession,
            action: String,
            extras: Bundle,
        ): Boolean = delegate.handleCustomCommand(session, action, extras)

        override fun getNotificationChannelInfo(): MediaNotification.Provider.NotificationChannelInfo =
            delegate.getNotificationChannelInfo()
    }

    private fun registerBecomingNoisyReceiver() {
        if (noisyReceiverRegistered) return
        runCatching {
            ContextCompat.registerReceiver(
                this,
                becomingNoisyReceiver,
                IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY),
                ContextCompat.RECEIVER_NOT_EXPORTED,
            )
            noisyReceiverRegistered = true
        }
    }

    private fun unregisterBecomingNoisyReceiver() {
        if (!noisyReceiverRegistered) return
        runCatching { unregisterReceiver(becomingNoisyReceiver) }
        noisyReceiverRegistered = false
    }

    companion object {
        const val ACTION_START_FOREGROUND_TTS = "org.mewx.wenku8.action.START_FOREGROUND_TTS"
        const val ACTION_OPEN_ACTIVE_TTS_READER = "org.mewx.wenku8.action.OPEN_ACTIVE_TTS_READER"
        const val EXTRA_OPEN_ACTIVE_TTS_READER = "extra_open_active_tts_reader"

        const val TTS_NOTIFICATION_CHANNEL_ID = "wenku8_tts_playback"
        const val TTS_NOTIFICATION_ID = 26501
        private const val MEDIA_SESSION_ID = "wenku8_tts_session"
        private const val SESSION_ACTIVITY_REQUEST_CODE = 26502

        @VisibleForTesting
        @Volatile
        internal var testCoordinatorOverride: TtsPlaybackCoordinator? = null

        @VisibleForTesting
        @Volatile
        internal var testBitmapLoaderOverride: BitmapLoader? = null
    }
}
