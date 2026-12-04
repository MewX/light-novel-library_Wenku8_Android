package org.mewx.wenku8.data.update

import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.IntentSenderRequest
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow

/**
 * Typed failure classification for standalone APK (`default` flavor) updates so the UI can
 * surface actionable copy alongside a browser release-page fallback.
 */
enum class DirectUpdateFailureReason {
    CHECK_FAILED,
    DOWNLOAD_FAILED,
    BINARY_UNAVAILABLE,
    INSUFFICIENT_STORAGE,
    SIGNATURE_MISMATCH,
    INSTALL_LAUNCH_FAILED,
}

/**
 * Channel-agnostic UI state for Wenku8 `:app-v2` application updates.
 *
 * - On the `playstore` flavor, states are driven exclusively by Google Play In-App Updates
 *   (`AppUpdateType.FLEXIBLE`) with zero external APK links.
 * - On the `default` flavor, states are driven by `ServerNoticeAndUpdateRepository` (`/update.json`
 *   with `/version` fallback) plus in-app resumable APK downloads over Cloudflare acceleration and
 *   browser release-page fallback (`https://wenku8.app/`).
 */
sealed interface AppUpdateUiState {
    data object Idle : AppUpdateUiState

    data object Checking : AppUpdateUiState

    data class UpToDate(
        val currentVersionCode: Int,
    ) : AppUpdateUiState

    data class UpdateAvailable(
        val currentVersionCode: Int,
        val targetVersionCode: Int,
        val isPlayStoreManaged: Boolean,
        val downloadPageUrl: String? = null,
        val versionName: String? = null,
        val sizeBytes: Long? = null,
        val releaseNotesSc: String? = null,
        val releaseNotesTc: String? = null,
        val supportsInAppDownload: Boolean = false,
    ) : AppUpdateUiState

    data class Downloading(
        val bytesDownloaded: Long,
        val totalBytes: Long,
    ) : AppUpdateUiState {
        val progressFraction: Float?
            get() = if (totalBytes > 0L) {
                (bytesDownloaded.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f)
            } else {
                null
            }
    }

    data object ReadyToInstall : AppUpdateUiState

    data class Failed(
        val canOpenPlayStoreFallback: Boolean,
        val fallbackDownloadPageUrl: String? = null,
        val failureReason: DirectUpdateFailureReason = DirectUpdateFailureReason.CHECK_FAILED,
    ) : AppUpdateUiState
}

/**
 * One-shot update prompt surfaced once the user is on the root home shell (never interrupting
 * an active Reader or deep-linked screen).
 */
sealed interface AppUpdateAutoPrompt {
    val targetVersionCode: Int

    data class PlayStoreFlexible(
        override val targetVersionCode: Int,
    ) : AppUpdateAutoPrompt

    data class DirectDownloadDialog(
        val currentVersionCode: Int,
        override val targetVersionCode: Int,
        val downloadPageUrl: String,
        val versionName: String? = null,
        val sizeBytes: Long? = null,
        val releaseNotesSc: String? = null,
        val releaseNotesTc: String? = null,
        val supportsInAppDownload: Boolean = false,
    ) : AppUpdateAutoPrompt

    /**
     * Triggered when the relay responds with HTTP `426 Upgrade Required` (`SCHEME_RETIRED` or
     * `VERSION_TOO_OLD`). Surfaces a channel-aware upgrade prompt without interrupting offline
     * reading of already-downloaded books.
     */
    data class RequiredUpgradeDialog(
        val currentVersionCode: Int,
        override val targetVersionCode: Int,
        val minVersionName: String? = null,
        val isPlayStoreChannel: Boolean,
        val downloadPageUrl: String? = null,
        val supportsInAppDownload: Boolean = false,
    ) : AppUpdateAutoPrompt

    /**
     * Surfaced on Android 8.0+ (`default` flavor only) when the user taps install for a verified
     * downloaded APK but `REQUEST_INSTALL_PACKAGES` is not yet granted or blocked by device policy.
     */
    data class InstallPermissionRequired(
        val restrictedByDevicePolicy: Boolean = false,
        val fallbackDownloadPageUrl: String? = null,
        override val targetVersionCode: Int = 0,
    ) : AppUpdateAutoPrompt
}

/**
 * Unified application update coordinator implemented separately per distribution flavor
 * (`playstore` vs `default`) via Gradle flavor source sets.
 */
interface AppUpdateCoordinator {
    val uiState: StateFlow<AppUpdateUiState>
    val pendingAutoPrompt: StateFlow<AppUpdateAutoPrompt?>
    val showProfileUpdateBadge: StateFlow<Boolean>
    val isPlayStoreChannel: Boolean

    /**
     * Optional one-shot string-resource notices (e.g. user returned from Settings without granting
     * unknown-sources permission) surfaced via Snackbar without re-opening Settings in a loop.
     */
    val transientNoticeEvent: SharedFlow<Int>
        get() = EMPTY_NOTICE_FLOW

    /**
     * Checks for an app update.
     * - Silent checks (`isUserInitiated = false`) obey [AUTO_CHECK_INTERVAL_MS] throttling and
     *   never surface transient failures or up-to-date notices.
     * - Manual checks (`isUserInitiated = true`) bypass throttling and dismissed-version state.
     */
    suspend fun checkForUpdate(isUserInitiated: Boolean)

    /**
     * Reconciles any in-progress or completed Flexible update when the host Activity resumes
     * (e.g. Play background download completed while the app was backgrounded, or user granted
     * Android 8+ install permission and returned to the app).
     */
    suspend fun onHostResumed()

    /**
     * Launches the Play Flexible In-App Update flow using [launcher].
     * Always returns `false` on non-Play flavors.
     */
    fun startFlexibleUpdate(launcher: ActivityResultLauncher<IntentSenderRequest>): Boolean

    /**
     * Starts an in-app background APK download on the `default` flavor when a validated release
     * manifest is available (or fetches the manifest on demand for HTTP 426 upgrades).
     * Always returns `false` on the `playstore` flavor.
     */
    fun startDirectUpdateDownload(): Boolean = false

    /**
     * Cancels any active in-app APK download on the `default` flavor and restores the prior
     * [AppUpdateUiState.UpdateAvailable] state.
     */
    fun cancelUpdateDownload() {}

    /**
     * Opens system Settings (`ACTION_MANAGE_UNKNOWN_APP_SOURCES`) on Android 8.0+ (`default`
     * flavor) and persists a short-lived marker so returning to the app automatically launches the
     * package installer even if Android recreates the process after permission toggle.
     */
    fun openInstallPermissionSettings(): Boolean = false

    /**
     * Processes the Activity result returned from Play's Flexible In-App Update sheet.
     */
    suspend fun onUpdateFlowResult(resultCode: Int)

    /**
     * Completes a downloaded update (restarts & installs on Play; checks permission and launches
     * system PackageInstaller on `default`).
     */
    fun completeUpdate()

    /**
     * Dismisses the currently pending prompt. When [suppressForThisVersion] is `true`, persists
     * the target version code so future cold starts do not auto-prompt again for the same release.
     */
    suspend fun dismissAutoPrompt(suppressForThisVersion: Boolean = true)

    /**
     * Clears the Profile navigation badge once the user visits the Profile tab.
     */
    fun clearProfileUpdateBadge()

    /**
     * Called when `/v2/api` returns HTTP `426 Upgrade Required` (`SCHEME_RETIRED` / `VERSION_TOO_OLD`).
     */
    fun onServerUpgradeRequired(minVersionCode: Int?, minVersionName: String?) {}

    /**
     * Called when `/v2/api` returns `X-WK8-Update-Hint: 1` (deprecated encryption scheme).
     */
    fun onServerUpdateHint(minVersionCode: Int?) {}

    /**
     * Releases any platform listeners or in-flight update jobs attached to the coordinator.
     */
    fun dispose()

    companion object {
        const val AUTO_CHECK_INTERVAL_MS: Long = 24L * 60L * 60L * 1000L
        const val PLAY_STORE_MARKET_URI_PREFIX: String = "market://details?id="
        const val PLAY_STORE_WEB_URL_PREFIX: String = "https://play.google.com/store/apps/details?id="
        private val EMPTY_NOTICE_FLOW: SharedFlow<Int> = MutableSharedFlow<Int>().asSharedFlow()
    }
}
