package org.mewx.wenku8.data.media

import android.os.SystemClock
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.EOFException
import java.io.IOException
import java.io.InterruptedIOException
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.ProtocolException
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.CancellationException
import javax.net.ssl.SSLException

enum class ImageAssetCategory {
    COVER,
    ILLUSTRATION,
}

enum class ImageLoadFailureKind {
    /**
     * Fast transport / DNS / TLS / HTTP 5xx / CF 403 / non-image captive-portal failures that
     * strongly indicate route blockage rather than a merely slow network.
     */
    FAST_TRANSPORT_FAILURE,

    /**
     * Socket connect/read timeout after the bounded direct-media timeout window.
     */
    TIMEOUT_FAILURE,

    /**
     * Failures that must NEVER trigger a network-optimization prompt (404/410 missing asset,
     * request cancelled on scroll/navigation, offline mode, local bitmap corruption).
     */
    IGNORED,
}

data class ImageNetworkOptimizationPrompt(
    val category: ImageAssetCategory,
    val failedAssetCount: Int,
    val autoOptimizeAlreadyEnabled: Boolean,
    val createdAtMonoMs: Long,
    val promptId: Long,
)

/**
 * Event-driven global cover & illustration health monitor (Option A+).
 *
 * Tracks distinct canonical cover/illustration keys rather than single retries or local cache hits:
 * - **Slow-network immunity**: Any genuine network load success (`fromNetwork = true`) for a
 *   category clears its failure burst, immediately dismisses any active prompt for that category,
 *   and suppresses prompts for [recentSuccessSuppressionWindowMs] (`60s`).
 * - **Local-cache non-masking**: Disk/memory/offline cache hits (`fromNetwork = false`) remove the
 *   asset from `inFlight`, but do NOT suppress failures on uncached covers/illustrations.
 * - **Global-only thresholds**:
 *   - Covers (`COVER`): triggers when `fastFailedKeys >= 3` OR `allFailedKeys >= 4` without
 *     waiting for `inFlightKeys.isEmpty()`, preventing scroll-queue deadlocks in `LazyColumn`.
 *   - Illustrations (`ILLUSTRATION`): triggers only when `inFlightKeys.isEmpty()` AND
 *     `allFailedKeys >= 2` (never on a single failed illustration).
 * - **Session dismissal & network transitions**: Dismissing the prompt silences further prompts
 *   for the current network session until [onNetworkTransition] (e.g. Wi-Fi <-> cellular switch).
 */
class ImageLoadHealthMonitor(
    private val isOnlineProvider: () -> Boolean,
    private val isAutoOptimizeEnabledProvider: () -> Boolean,
    private val isOptimizationAvailableProvider: () -> Boolean = { true },
    private val isDiagnosticsRunningProvider: () -> Boolean = { false },
    private val monoClockMs: () -> Long = { SystemClock.elapsedRealtime() },
    private val recentSuccessSuppressionWindowMs: Long = DEFAULT_RECENT_SUCCESS_WINDOW_MS,
    private val promptCooldownMs: Long = DEFAULT_PROMPT_COOLDOWN_MS,
    private val failureBurstStaleWindowMs: Long = DEFAULT_FAILURE_BURST_STALE_WINDOW_MS,
) {
    private data class CategoryWindowState(
        val inFlightKeys: MutableSet<String> = linkedSetOf(),
        val fastFailedKeys: MutableSet<String> = linkedSetOf(),
        val allFailedKeys: MutableSet<String> = linkedSetOf(),
        var lastNetworkSuccessMonoMs: Long? = null,
        var lastFailureMonoMs: Long? = null,
    ) {
        fun clearFailures() {
            fastFailedKeys.clear()
            allFailedKeys.clear()
            lastFailureMonoMs = null
        }

        fun resetAll() {
            inFlightKeys.clear()
            clearFailures()
            lastNetworkSuccessMonoMs = null
        }
    }

    private val stateLock = Any()
    private val categoryStates = mapOf(
        ImageAssetCategory.COVER to CategoryWindowState(),
        ImageAssetCategory.ILLUSTRATION to CategoryWindowState(),
    )
    private var dismissedInCurrentNetworkSession: Boolean = false
    private var lastPromptShownMonoMs: Long? = null
    private var promptSequence: Long = 0L

    private val _activePrompt = MutableStateFlow<ImageNetworkOptimizationPrompt?>(null)
    val activePrompt: StateFlow<ImageNetworkOptimizationPrompt?> = _activePrompt.asStateFlow()

    fun onLoadStarted(url: String) {
        val (category, canonicalKey) = classifyAsset(url) ?: return
        onLoadStarted(category, canonicalKey)
    }

    fun onLoadStarted(category: ImageAssetCategory, canonicalKey: String) {
        if (canonicalKey.isBlank()) return
        synchronized(stateLock) {
            categoryStates.getValue(category).inFlightKeys.add(canonicalKey)
        }
    }

    fun onLoadCancelled(url: String) {
        val (category, canonicalKey) = classifyAsset(url) ?: return
        onLoadCancelled(category, canonicalKey)
    }

    fun onLoadCancelled(category: ImageAssetCategory, canonicalKey: String) {
        if (canonicalKey.isBlank()) return
        synchronized(stateLock) {
            categoryStates.getValue(category).inFlightKeys.remove(canonicalKey)
        }
    }

    fun onLoadSucceeded(url: String, fromNetwork: Boolean) {
        val (category, canonicalKey) = classifyAsset(url) ?: return
        onLoadSucceeded(category, canonicalKey, fromNetwork)
    }

    fun onLoadSucceeded(
        category: ImageAssetCategory,
        canonicalKey: String,
        fromNetwork: Boolean,
    ) {
        if (canonicalKey.isBlank()) return
        val now = monoClockMs()
        synchronized(stateLock) {
            val state = categoryStates.getValue(category)
            state.inFlightKeys.remove(canonicalKey)
            state.fastFailedKeys.remove(canonicalKey)
            state.allFailedKeys.remove(canonicalKey)
            if (fromNetwork) {
                state.lastNetworkSuccessMonoMs = now
                state.clearFailures()
                if (_activePrompt.value?.category == category) {
                    _activePrompt.value = null
                }
            }
        }
    }

    fun onLoadFailed(url: String, failureKind: ImageLoadFailureKind) {
        val (category, canonicalKey) = classifyAsset(url) ?: return
        onLoadFailed(category, canonicalKey, failureKind)
    }

    fun onLoadFailed(
        category: ImageAssetCategory,
        canonicalKey: String,
        failureKind: ImageLoadFailureKind,
    ) {
        if (canonicalKey.isBlank()) return
        val now = monoClockMs()
        synchronized(stateLock) {
            val state = categoryStates.getValue(category)
            state.inFlightKeys.remove(canonicalKey)
            if (failureKind == ImageLoadFailureKind.IGNORED) {
                return
            }
            if (!isOnlineProvider()) {
                return
            }
            val previousFailureAt = state.lastFailureMonoMs
            if (previousFailureAt != null && (now - previousFailureAt) > failureBurstStaleWindowMs) {
                state.clearFailures()
            }
            state.lastFailureMonoMs = now
            state.allFailedKeys.add(canonicalKey)
            if (failureKind == ImageLoadFailureKind.FAST_TRANSPORT_FAILURE) {
                state.fastFailedKeys.add(canonicalKey)
            }
            evaluatePromptLocked(category, state, now)
        }
    }

    /**
     * User explicitly dismissed the prompt (close button, swipe, or timeout dismissal).
     * Suppresses all further prompts for this network session until [onNetworkTransition].
     */
    fun dismissCurrentPromptForSession() {
        synchronized(stateLock) {
            dismissedInCurrentNetworkSession = true
            _activePrompt.value = null
        }
    }

    /**
     * Called when the user taps the prompt's action (`开启优化` or `网络检测`).
     * Clears the active prompt and resets failure bursts so subsequent attempts on the new
     * route are evaluated cleanly (subject to [promptCooldownMs]).
     */
    fun onOptimizationActionTriggered() {
        synchronized(stateLock) {
            _activePrompt.value = null
            categoryStates.values.forEach { it.clearFailures() }
        }
    }

    /**
     * Called when an optimized route activates or Auto-Optimize is enabled externally (e.g.
     * from Profile or Network Diagnostics). Dismisses stale prompts and clears old failure bursts.
     */
    fun onRouteChangedOrAutoOptimizeToggled(enabled: Boolean) {
        synchronized(stateLock) {
            categoryStates.values.forEach { it.clearFailures() }
            val current = _activePrompt.value
            if (enabled || (current != null && current.autoOptimizeAlreadyEnabled != enabled)) {
                _activePrompt.value = null
            }
        }
    }

    /**
     * Called when Android switches active network (Wi-Fi <-> cellular or new network handle).
     * Resets session dismissal, cooldown, recent-success memory, and failure counters so the new
     * network is evaluated cleanly from scratch.
     */
    fun onNetworkTransition() {
        synchronized(stateLock) {
            dismissedInCurrentNetworkSession = false
            lastPromptShownMonoMs = null
            _activePrompt.value = null
            categoryStates.values.forEach { it.resetAll() }
        }
    }

    private fun evaluatePromptLocked(
        category: ImageAssetCategory,
        state: CategoryWindowState,
        now: Long,
    ) {
        if (!isOnlineProvider()) return
        if (!isOptimizationAvailableProvider()) return
        if (isDiagnosticsRunningProvider()) return
        if (dismissedInCurrentNetworkSession) return
        if (_activePrompt.value != null) return

        val lastPromptAt = lastPromptShownMonoMs
        if (lastPromptAt != null && (now - lastPromptAt) < promptCooldownMs) return

        val lastSuccessAt = state.lastNetworkSuccessMonoMs
        if (lastSuccessAt != null && (now - lastSuccessAt) < recentSuccessSuppressionWindowMs) return

        val thresholdMet = when (category) {
            ImageAssetCategory.COVER -> {
                state.fastFailedKeys.size >= COVER_FAST_FAILURE_THRESHOLD ||
                    state.allFailedKeys.size >= COVER_TOTAL_FAILURE_THRESHOLD
            }
            ImageAssetCategory.ILLUSTRATION -> {
                state.inFlightKeys.isEmpty() &&
                    state.allFailedKeys.size >= ILLUSTRATION_TOTAL_FAILURE_THRESHOLD
            }
        }
        if (!thresholdMet) return

        promptSequence += 1L
        lastPromptShownMonoMs = now
        _activePrompt.value = ImageNetworkOptimizationPrompt(
            category = category,
            failedAssetCount = state.allFailedKeys.size,
            autoOptimizeAlreadyEnabled = isAutoOptimizeEnabledProvider(),
            createdAtMonoMs = now,
            promptId = promptSequence,
        )
    }

    companion object {
        const val DEFAULT_RECENT_SUCCESS_WINDOW_MS: Long = 60_000L
        const val DEFAULT_PROMPT_COOLDOWN_MS: Long = 15L * 60_000L
        const val DEFAULT_FAILURE_BURST_STALE_WINDOW_MS: Long = 90_000L

        const val COVER_FAST_FAILURE_THRESHOLD: Int = 3
        const val COVER_TOTAL_FAILURE_THRESHOLD: Int = 4
        const val ILLUSTRATION_TOTAL_FAILURE_THRESHOLD: Int = 2

        /**
         * Classifies a Wenku8 image URL into `(category, canonicalKey)`.
         * Returns `null` for avatars, local files, or non-Wenku8 URLs.
         */
        fun classifyAsset(imageUrl: String): Pair<ImageAssetCategory, String>? {
            val trimmed = imageUrl.trim()
            if (!trimmed.startsWith("http://", ignoreCase = true) &&
                !trimmed.startsWith("https://", ignoreCase = true)
            ) {
                return null
            }
            WenkuImageRequests.extractCoverAidFromUrl(trimmed)?.let { aid ->
                return ImageAssetCategory.COVER to WenkuImageRequests.canonicalCoverCacheKey(aid)
            }
            WenkuImageRequests.canonicalIllustrationCacheKey(trimmed)?.let { key ->
                return ImageAssetCategory.ILLUSTRATION to key
            }
            return null
        }

        fun classifyHttpStatus(httpStatusCode: Int): ImageLoadFailureKind {
            return when (httpStatusCode) {
                404, 410 -> ImageLoadFailureKind.IGNORED
                403, 408, 429, in 500..599 -> ImageLoadFailureKind.FAST_TRANSPORT_FAILURE
                else -> ImageLoadFailureKind.IGNORED
            }
        }

        fun classifyThrowable(throwable: Throwable): ImageLoadFailureKind {
            var cursor: Throwable? = throwable
            var depth = 0
            while (cursor != null && depth < 8) {
                when (cursor) {
                    is CancellationException -> return ImageLoadFailureKind.IGNORED
                    is SocketTimeoutException,
                    is InterruptedIOException,
                    -> return ImageLoadFailureKind.TIMEOUT_FAILURE
                    is UnknownHostException,
                    is ConnectException,
                    is NoRouteToHostException,
                    is SSLException,
                    is SocketException,
                    is EOFException,
                    is ProtocolException,
                    -> return ImageLoadFailureKind.FAST_TRANSPORT_FAILURE
                }
                cursor = cursor.cause
                depth++
            }
            if (throwable is IOException) {
                return ImageLoadFailureKind.FAST_TRANSPORT_FAILURE
            }
            return ImageLoadFailureKind.IGNORED
        }
    }
}
