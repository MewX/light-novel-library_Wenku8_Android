package org.mewx.wenku8.tts

import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.SimpleBasePlayer
import androidx.media3.common.util.UnstableApi
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import org.mewx.wenku8.api.Wenku8API
import org.mewx.wenku8.data.media.WenkuImageUrlPolicy
import org.mewx.wenku8.ui.reader.ReaderTtsUiState
import java.util.Locale

/**
 * Lightweight Media3 [SimpleBasePlayer] adapter that projects [TtsPlaybackCoordinator]'s live
 * [ReaderTtsUiState] into a standard Media3 [Player] state machine (no `ExoPlayer` required).
 *
 * Key Android 15–17 / Media3 invariants:
 * - While TTS is initializing or loading the next chapter (`isInitializing == true`), reports
 *   `STATE_BUFFERING` + `playWhenReady = true` so `MediaSessionService` promotes to foreground
 *   immediately on user tap (preserving While-In-Use privileges).
 * - While paused transiently for a phone call or navigation prompt (`isPausedByTransientAudioFocus`),
 *   keeps `playWhenReady = true` with `PLAYBACK_SUPPRESSION_REASON_TRANSIENT_AUDIO_FOCUS_LOSS`
 *   so `MediaSessionService` stays in the foreground and Android 17 permits background resume on
 *   `AUDIOFOCUS_GAIN`.
 * - Exposes a 3-slot virtual playlist `[prev, current, next]` (`currentMediaItemIndex = 1`) when
 *   a session is open so lock-screen, notification, and Bluetooth AVRCP Previous/Next buttons are
 *   always enabled and routed through [TtsPlaybackCoordinator.skipByMediaAction] (honoring the
 *   user's Sentence vs. Chapter preference).
 */
@OptIn(UnstableApi::class)
class TtsMedia3Player(
    looper: Looper,
    private val coordinator: TtsPlaybackCoordinator,
    private val coverUrlProvider: (aid: Int) -> String = ::defaultCoverUrlForAid,
) : SimpleBasePlayer(looper) {

    private val looperHandler = Handler(looper)
    private var released: Boolean = false

    private val coordinatorListener: (ReaderTtsUiState) -> Unit = {
        if (!released) {
            if (Looper.myLooper() == applicationLooper) {
                if (!released) invalidateState()
            } else {
                looperHandler.post {
                    if (!released) invalidateState()
                }
            }
        }
    }

    init {
        coordinator.addStateListener(coordinatorListener)
    }

    override fun getState(): State {
        val tts = coordinator.uiState.value
        val playbackState = when {
            !tts.isSessionOpen -> STATE_IDLE
            tts.isInitializing -> STATE_BUFFERING
            else -> STATE_READY
        }
        val playWhenReady = tts.isPlaybackActiveForForegroundService
        val suppressionReason = if (tts.isPausedByTransientAudioFocus) {
            PLAYBACK_SUPPRESSION_REASON_TRANSIENT_AUDIO_FOCUS_LOSS
        } else {
            PLAYBACK_SUPPRESSION_REASON_NONE
        }

        val audioAttributes = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_SPEECH)
            .build()

        val commands = Player.Commands.Builder()
            .addAll(
                COMMAND_PLAY_PAUSE,
                COMMAND_PREPARE,
                COMMAND_STOP,
                COMMAND_SEEK_TO_PREVIOUS,
                COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM,
                COMMAND_SEEK_TO_NEXT,
                COMMAND_SEEK_TO_NEXT_MEDIA_ITEM,
                COMMAND_SEEK_TO_MEDIA_ITEM,
                COMMAND_GET_CURRENT_MEDIA_ITEM,
                COMMAND_GET_METADATA,
                COMMAND_GET_TIMELINE,
                COMMAND_GET_AUDIO_ATTRIBUTES,
                COMMAND_SET_SPEED_AND_PITCH,
                COMMAND_RELEASE,
            )
            .build()

        val stateBuilder = State.Builder()
            .setAvailableCommands(commands)
            .setPlaybackState(playbackState)
            .setPlayWhenReady(playWhenReady, PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST)
            .setPlaybackSuppressionReason(suppressionReason)
            .setAudioAttributes(audioAttributes)
            .setPlaybackParameters(PlaybackParameters(tts.speechRate, tts.pitch))

        if (tts.isSessionOpen) {
            val coverUrl = if (tts.activeAid > 0) {
                runCatching { coverUrlProvider(tts.activeAid) }.getOrDefault("")
            } else {
                ""
            }
            val currentMetadata = buildMediaMetadata(tts, coverUrl)
            val prevItem = MediaItemData.Builder("wenku8_tts_prev")
                .setMediaItem(MediaItem.Builder().setMediaId("wenku8_tts_prev").build())
                .build()
            val currentItem = MediaItemData.Builder("wenku8_tts_${tts.activeAid}_${tts.activeCid}")
                .setMediaItem(
                    MediaItem.Builder()
                        .setMediaId("wenku8_tts_${tts.activeAid}_${tts.activeCid}")
                        .setMediaMetadata(currentMetadata)
                        .build(),
                )
                .setMediaMetadata(currentMetadata)
                .setIsDynamic(true)
                .build()
            val nextItem = MediaItemData.Builder("wenku8_tts_next")
                .setMediaItem(MediaItem.Builder().setMediaId("wenku8_tts_next").build())
                .build()

            stateBuilder
                .setPlaylist(listOf(prevItem, currentItem, nextItem))
                .setPlaylistMetadata(currentMetadata)
                .setCurrentMediaItemIndex(CURRENT_PLAYLIST_INDEX)
        } else {
            stateBuilder.setPlaylist(emptyList())
        }

        return stateBuilder.build()
    }

    override fun handlePrepare(): ListenableFuture<*> {
        // TTS playback is prepared/started via coordinator.startReadingSession/resumePlayback.
        return Futures.immediateVoidFuture()
    }

    override fun handleSetPlayWhenReady(playWhenReady: Boolean): ListenableFuture<*> {
        if (playWhenReady) {
            coordinator.resumePlayback()
        } else {
            coordinator.pausePlayback()
        }
        return Futures.immediateVoidFuture()
    }

    override fun handleStop(): ListenableFuture<*> {
        coordinator.stopAndDismiss()
        return Futures.immediateVoidFuture()
    }

    override fun handleSeek(
        mediaItemIndex: Int,
        positionMs: Long,
        seekCommand: Int,
    ): ListenableFuture<*> {
        when (seekCommand) {
            COMMAND_SEEK_TO_PREVIOUS,
            COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM,
            -> coordinator.skipByMediaAction(forward = false)

            COMMAND_SEEK_TO_NEXT,
            COMMAND_SEEK_TO_NEXT_MEDIA_ITEM,
            -> coordinator.skipByMediaAction(forward = true)

            COMMAND_SEEK_TO_MEDIA_ITEM -> {
                if (mediaItemIndex < CURRENT_PLAYLIST_INDEX) {
                    coordinator.skipByMediaAction(forward = false)
                } else if (mediaItemIndex > CURRENT_PLAYLIST_INDEX) {
                    coordinator.skipByMediaAction(forward = true)
                }
            }
        }
        return Futures.immediateVoidFuture()
    }

    override fun handleSetPlaybackParameters(
        playbackParameters: PlaybackParameters,
    ): ListenableFuture<*> {
        coordinator.setSpeechRate(playbackParameters.speed)
        coordinator.setPitch(playbackParameters.pitch)
        return Futures.immediateVoidFuture()
    }

    override fun handleRelease(): ListenableFuture<*> {
        released = true
        coordinator.removeStateListener(coordinatorListener)
        looperHandler.removeCallbacksAndMessages(null)
        return Futures.immediateVoidFuture()
    }

    companion object {
        internal const val CURRENT_PLAYLIST_INDEX = 1

        internal fun defaultCoverUrlForAid(aid: Int): String {
            if (aid <= 0) return ""
            val fromApi = runCatching { Wenku8API.getCoverURL(aid).orEmpty().trim() }.getOrDefault("")
            val raw = fromApi.ifBlank {
                "https://img.wenku8.com/image/${aid / 1000}/$aid/${aid}s.jpg"
            }
            return WenkuImageUrlPolicy.upgradeToHttpsIfSupported(raw)
        }

        internal fun buildMediaMetadata(
            tts: ReaderTtsUiState,
            coverUrl: String = "",
        ): MediaMetadata {
            val title = tts.chapterTitle.ifBlank {
                tts.novelTitle.ifBlank { "语音朗读" }
            }
            val progressTag = if (tts.totalUtterances > 0) {
                "${tts.activeUtteranceIndex + 1}/${tts.totalUtterances}"
            } else {
                ""
            }
            val timerTag = when {
                tts.stopAfterCurrentChapter -> "本章止"
                tts.sleepTimerRemainingSec > 0 -> {
                    val m = tts.sleepTimerRemainingSec / 60
                    val s = tts.sleepTimerRemainingSec % 60
                    String.format(Locale.US, "%d:%02d", m, s)
                }
                else -> ""
            }
            val subtitleParts = buildList {
                if (tts.novelTitle.isNotBlank() && tts.novelTitle != title) {
                    add(tts.novelTitle)
                }
                if (progressTag.isNotEmpty()) add(progressTag)
                if (timerTag.isNotEmpty()) add(timerTag)
            }
            val artist = subtitleParts.joinToString(" · ").ifBlank {
                tts.currentSnippet.ifBlank { "轻小说文库" }
            }
            val builder = MediaMetadata.Builder()
                .setTitle(title)
                .setDisplayTitle(title)
                .setArtist(artist)
                .setSubtitle(tts.currentSnippet.ifBlank { artist })
                .setAlbumTitle(tts.novelTitle.ifBlank { title })
            val normalizedCover = coverUrl.trim()
            if (normalizedCover.isNotEmpty()) {
                builder.setArtworkUri(Uri.parse(normalizedCover))
            }
            return builder.build()
        }
    }
}
