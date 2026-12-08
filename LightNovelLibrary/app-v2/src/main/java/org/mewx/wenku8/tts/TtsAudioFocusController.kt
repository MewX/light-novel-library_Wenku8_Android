package org.mewx.wenku8.tts

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Build

enum class TtsAudioFocusEvent {
    GAIN,
    LOSS,
    LOSS_TRANSIENT,
}

/** Injectable audio-focus boundary so both real devices and Robolectric tests run deterministically. */
interface TtsAudioFocusController {
    val hasFocus: Boolean
        get() = false

    fun requestFocus(onFocusChanged: (TtsAudioFocusEvent) -> Unit): Boolean
    fun abandonFocus()
}

object NoOpTtsAudioFocusController : TtsAudioFocusController {
    override val hasFocus: Boolean = true
    override fun requestFocus(onFocusChanged: (TtsAudioFocusEvent) -> Unit): Boolean = true
    override fun abandonFocus() = Unit
}

/**
 * Manages Android [AudioManager] media-speech focus across API 24–37 so incoming phone calls,
 * voice messages, or competing audio players pause TTS cleanly.
 *
 * Session-scoped holding:
 * - While focus is already held, subsequent [requestFocus] calls update the listener and return
 *   `true` WITHOUT abandoning & re-requesting focus from [AudioManager]. Re-requesting focus on
 *   every utterance triggers Android 15–17 (`targetSdk >= 35`) `AUDIOFOCUS_REQUEST_FAILED` when
 *   the screen turns off or the app is backgrounded, and causes inter-sentence focus churn.
 * - On [AudioManager.AUDIOFOCUS_LOSS_TRANSIENT] / `CAN_DUCK`, the focus request is kept registered
 *   so the system can still deliver [AudioManager.AUDIOFOCUS_GAIN] when the interruption ends.
 * - On permanent [AudioManager.AUDIOFOCUS_LOSS], the held flag is cleared so the next explicit
 *   resume acquires a fresh focus grant.
 */
class AndroidTtsAudioFocusController(
    appContext: Context,
) : TtsAudioFocusController {

    private val audioManager =
        appContext.applicationContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager

    private var activeFocusRequest: AudioFocusRequest? = null
    private var legacyListener: AudioManager.OnAudioFocusChangeListener? = null
    private var currentCallback: ((TtsAudioFocusEvent) -> Unit)? = null
    private var focusHeld: Boolean = false

    override val hasFocus: Boolean
        get() = focusHeld

    override fun requestFocus(onFocusChanged: (TtsAudioFocusEvent) -> Unit): Boolean {
        val manager = audioManager ?: return true
        currentCallback = onFocusChanged

        // Already hold an active OS focus grant for this playback session -> reuse without churn.
        if (focusHeld && (activeFocusRequest != null || legacyListener != null)) {
            return true
        }

        // Release any stale/expired handle before requesting a fresh grant.
        releaseFocusHandles(manager)

        val listener = AudioManager.OnAudioFocusChangeListener { change ->
            when (change) {
                AudioManager.AUDIOFOCUS_GAIN -> {
                    focusHeld = true
                    currentCallback?.invoke(TtsAudioFocusEvent.GAIN)
                }
                AudioManager.AUDIOFOCUS_LOSS -> {
                    focusHeld = false
                    currentCallback?.invoke(TtsAudioFocusEvent.LOSS)
                }
                AudioManager.AUDIOFOCUS_LOSS_TRANSIENT,
                AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK,
                -> {
                    focusHeld = false
                    currentCallback?.invoke(TtsAudioFocusEvent.LOSS_TRANSIENT)
                }
            }
        }
        legacyListener = listener

        val result = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val attrs = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                .build()
            val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                .setAudioAttributes(attrs)
                .setAcceptsDelayedFocusGain(false)
                .setWillPauseWhenDucked(true)
                .setOnAudioFocusChangeListener(listener)
                .build()
            activeFocusRequest = req
            runCatching { manager.requestAudioFocus(req) }
                .getOrDefault(AudioManager.AUDIOFOCUS_REQUEST_GRANTED)
        } else {
            @Suppress("DEPRECATION")
            runCatching {
                manager.requestAudioFocus(
                    listener,
                    AudioManager.STREAM_MUSIC,
                    AudioManager.AUDIOFOCUS_GAIN,
                )
            }.getOrDefault(AudioManager.AUDIOFOCUS_REQUEST_GRANTED)
        }
        val granted = result == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        focusHeld = granted
        if (!granted) {
            releaseFocusHandles(manager)
        }
        return granted
    }

    override fun abandonFocus() {
        focusHeld = false
        currentCallback = null
        val manager = audioManager ?: return
        releaseFocusHandles(manager)
    }

    private fun releaseFocusHandles(manager: AudioManager) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            activeFocusRequest?.let { req ->
                runCatching { manager.abandonAudioFocusRequest(req) }
            }
            activeFocusRequest = null
        } else {
            legacyListener?.let { listener ->
                @Suppress("DEPRECATION")
                runCatching { manager.abandonAudioFocus(listener) }
            }
        }
        legacyListener = null
    }
}
