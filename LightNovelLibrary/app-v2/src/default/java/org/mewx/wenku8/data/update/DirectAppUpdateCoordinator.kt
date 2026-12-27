package org.mewx.wenku8.data.update

import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.IntentSenderRequest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.mewx.wenku8.BuildConfig
import org.mewx.wenku8.R
import org.mewx.wenku8.data.local.preferences.UserPreferencesRepository
import org.mewx.wenku8.data.local.preferences.Wenku8UserPreferences
import org.mewx.wenku8.data.remote.diagnostics.AutoRoutingModeState
import org.mewx.wenku8.data.remote.diagnostics.RelayRouteController
import org.mewx.wenku8.data.repository.AppUpdateReleaseInfo
import org.mewx.wenku8.data.repository.AppVersionCheckResult
import org.mewx.wenku8.data.repository.ServerNoticeAndUpdateRepository
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Narrow routing adapter decoupled from [RelayRouteController] so unit tests can simulate
 * cold-start edge selection (`ComparingConnections` -> `OptimizedRouteActive`) and bootstrap
 * recovery deterministically.
 */
interface DirectUpdateRouteHelper {
    val routingUiState: StateFlow<AutoRoutingModeState>
    fun isAutoOptimizeEnabled(): Boolean
    fun hasActiveEdgeRoute(): Boolean
    suspend fun awaitEdgeRouteSettleIfComparing(maxWaitMs: Long)
    suspend fun ensureRouteAfterDirectFailure(): Boolean
}

internal class RelayRouteControllerDirectHelper(
    private val controller: RelayRouteController,
) : DirectUpdateRouteHelper {
    override val routingUiState: StateFlow<AutoRoutingModeState>
        get() = controller.uiState

    override fun isAutoOptimizeEnabled(): Boolean = controller.isAutoOptimizeEnabled()

    override fun hasActiveEdgeRoute(): Boolean = controller.currentActiveEdgeRouteOrNull() != null

    override suspend fun awaitEdgeRouteSettleIfComparing(maxWaitMs: Long) {
        controller.awaitEdgeRouteSettleIfComparing(maxWaitMs)
    }

    override suspend fun ensureRouteAfterDirectFailure(): Boolean =
        controller.ensureRouteAfterDirectFailure()
}

/**
 * Direct-distribution (`default` flavor) implementation of [AppUpdateCoordinator] providing a
 * Play-Flexible-equivalent in-app update experience:
 *
 * - Fetches structured `update.json` (falling back to `/version`) over Cloudflare network
 *   optimization, closing the cold-start `ComparingConnections` race and supporting one-shot
 *   `OptimizedRouteActive` retry + manual bootstrap recovery.
 * - Guards against manifest/binary desync via `HEAD` pre-flight validation (suppressing broken
 *   silent cold-start popups without burning 24h cooldown; degrading manual checks to release page).
 * - Downloads verified APKs asynchronously in the background with `Range` + `If-Range` resume,
 *   IPv6 stall failover, and one-shot automatic manifest rollover when a newer release supersedes
 *   an in-flight download (`404`/`410`/mismatch).
 * - Verifies SHA-256, package name, version upgrade, and matching signing certificate before
 *   entering [AppUpdateUiState.ReadyToInstall].
 * - Handles Android 8.0+ `REQUEST_INSTALL_PACKAGES` permission guidance, device-policy
 *   restrictions (`UserManager`), and Android 11+ permission-toggle process-kill recovery via a
 *   persisted `pending_install` marker.
 */
class DirectAppUpdateCoordinator(
    private val serverNoticeAndUpdateRepository: ServerNoticeAndUpdateRepository,
    private val userPreferencesRepository: UserPreferencesRepository,
    private val apkDownloader: DirectApkDownloadGateway? = null,
    private val platformBridge: DirectApkPlatformBridge? = null,
    private val routeHelper: DirectUpdateRouteHelper? = null,
    private val inAppDownloadEligibleFlow: StateFlow<Boolean> = MutableStateFlow(true),
    private val coordinatorScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val currentVersionCode: Int = BuildConfig.VERSION_CODE,
    private val clockEpochMs: () -> Long = System::currentTimeMillis,
    private val silentRouteWaitMs: Long = SILENT_ROUTE_SETTLE_WAIT_MS,
    private val manualRouteWaitMs: Long = MANUAL_ROUTE_SETTLE_WAIT_MS,
) : AppUpdateCoordinator {

    companion object {
        const val SILENT_ROUTE_SETTLE_WAIT_MS: Long = 5_000L
        const val MANUAL_ROUTE_SETTLE_WAIT_MS: Long = 3_000L
        private const val MAX_ROLLOVER_MANIFEST_RETRIES: Int = 1
    }

    private val _uiState = MutableStateFlow<AppUpdateUiState>(AppUpdateUiState.Idle)
    override val uiState: StateFlow<AppUpdateUiState> = _uiState.asStateFlow()

    private val _pendingAutoPrompt = MutableStateFlow<AppUpdateAutoPrompt?>(null)
    override val pendingAutoPrompt: StateFlow<AppUpdateAutoPrompt?> = _pendingAutoPrompt.asStateFlow()

    private val _showProfileUpdateBadge = MutableStateFlow(false)
    override val showProfileUpdateBadge: StateFlow<Boolean> = _showProfileUpdateBadge.asStateFlow()

    private val _transientNoticeEvent = MutableSharedFlow<Int>(extraBufferCapacity = 4)
    override val transientNoticeEvent: SharedFlow<Int> = _transientNoticeEvent.asSharedFlow()

    override val isPlayStoreChannel: Boolean = false

    @Volatile
    private var cachedReleaseInfo: AppUpdateReleaseInfo? = null

    @Volatile
    private var readyApkFile: File? = null

    @Volatile
    private var readyApkVersionCode: Int = 0

    @Volatile
    private var activeDownloadJob: Job? = null

    @Volatile
    private var routeRetryObserverJob: Job? = null

    @Volatile
    private var eligibilityObserverJob: Job? = null

    private val hasArmedSilentRouteRetry = AtomicBoolean(false)
    private val hasCleanedStaleOnStartup = AtomicBoolean(false)

    init {
        coordinatorScope.launch(ioDispatcher) {
            reconcileKnownUpdateFromPreferences()
            if (platformBridge != null) {
                reconcileDiskState(allowAutoInstallFromPendingMarker = false)
            }
        }
        eligibilityObserverJob = coordinatorScope.launch(ioDispatcher) {
            inAppDownloadEligibleFlow.drop(1).collect { eligible ->
                onInAppDownloadEligibilityChanged(eligible)
            }
        }
    }

    override suspend fun checkForUpdate(isUserInitiated: Boolean) {
        // Never overwrite an active download.
        if (_uiState.value is AppUpdateUiState.Downloading) {
            return
        }

        // On silent checks, if a verified newer APK is already ready on disk, preserve ReadyToInstall.
        reconcileDiskState(allowAutoInstallFromPendingMarker = false)
        if (!isUserInitiated && _uiState.value is AppUpdateUiState.ReadyToInstall) {
            return
        }

        if (!isUserInitiated) {
            val prefs = userPreferencesRepository.preferencesFlow.first()
            val nowMs = clockEpochMs()
            if (prefs.lastAutoUpdateCheckEpochMs > 0L &&
                nowMs - prefs.lastAutoUpdateCheckEpochMs in 0L until AppUpdateCoordinator.AUTO_CHECK_INTERVAL_MS
            ) {
                reconcileKnownUpdateFromPreferences(prefs)
                return
            }

            // Close cold-start race: let an in-flight edge-IP selection settle before issuing GET.
            routeHelper?.awaitEdgeRouteSettleIfComparing(silentRouteWaitMs)
            val hadActiveEdgeBeforeCheck = routeHelper?.hasActiveEdgeRoute() == true

            when (val result = serverNoticeAndUpdateRepository.checkForAppUpdate(currentVersionCode)) {
                is AppVersionCheckResult.UpdateAvailable -> {
                    // Guard against manifest/binary desync: if the manifest lists an APK URL that
                    // definitively returns 404/410 on every mirror, do NOT burn 24h cooldown or
                    // pop up a broken update dialog on cold start.
                    if (result.apkMissingOnServer) {
                        return
                    }
                    userPreferencesRepository.recordAutoUpdateCheck(nowMs)
                    val release = result.releaseInfo
                    userPreferencesRepository.recordKnownAvailableUpdate(
                        versionCode = result.latestVersionCode,
                        versionName = release?.versionName,
                    )
                    cachedReleaseInfo = release
                    val canDownloadInApp = canPerformInAppDownload(release)
                    _uiState.value = buildUpdateAvailableState(
                        currentCode = result.currentVersionCode,
                        targetCode = result.latestVersionCode,
                        downloadPageUrl = result.downloadPageUrl,
                        release = release,
                        supportsInAppDownload = canDownloadInApp,
                    )
                    // Keep update badge lit persistently until upgraded (decoupled from auto-dialog suppression).
                    _showProfileUpdateBadge.value = true
                    if (result.latestVersionCode > prefs.dismissedUpdateVersionCode) {
                        _pendingAutoPrompt.value = buildDirectDialogPrompt(
                            currentCode = result.currentVersionCode,
                            targetCode = result.latestVersionCode,
                            downloadPageUrl = result.downloadPageUrl,
                            release = release,
                            supportsInAppDownload = canDownloadInApp,
                        )
                    }
                }

                is AppVersionCheckResult.UpToDate -> {
                    userPreferencesRepository.recordAutoUpdateCheck(nowMs)
                    userPreferencesRepository.clearKnownAvailableUpdate()
                    _showProfileUpdateBadge.value = false
                }

                AppVersionCheckResult.NetworkOrParseFailure -> {
                    reconcileKnownUpdateFromPreferences(prefs)
                    // Silent cold-start checks swallow transient failures without burning cooldown.
                    // If Auto-Optimize is ON and no Cloudflare edge IP was active yet, arm a
                    // one-shot retry as soon as OptimizedRouteActive becomes ready!
                    if (routeHelper != null &&
                        routeHelper.isAutoOptimizeEnabled() &&
                        !hadActiveEdgeBeforeCheck
                    ) {
                        armOneShotSilentRetryWhenRouteOptimized()
                    }
                }
            }
            return
        }

        // Manual user-initiated check.
        val previousReadyApk = readyApkFile
        val previousReadyVersion = readyApkVersionCode
        _uiState.value = AppUpdateUiState.Checking
        routeHelper?.awaitEdgeRouteSettleIfComparing(manualRouteWaitMs)

        var result = serverNoticeAndUpdateRepository.checkForAppUpdate(currentVersionCode)
        if (result is AppVersionCheckResult.NetworkOrParseFailure &&
            routeHelper != null &&
            routeHelper.isAutoOptimizeEnabled() &&
            !routeHelper.hasActiveEdgeRoute()
        ) {
            if (routeHelper.ensureRouteAfterDirectFailure()) {
                result = serverNoticeAndUpdateRepository.checkForAppUpdate(currentVersionCode)
            }
        }

        when (result) {
            is AppVersionCheckResult.UpdateAvailable -> {
                val release = result.releaseInfo
                cachedReleaseInfo = release
                userPreferencesRepository.recordKnownAvailableUpdate(
                    versionCode = result.latestVersionCode,
                    versionName = release?.versionName,
                )
                // If user already downloaded this exact (or newer) version, keep ReadyToInstall!
                if (isInAppDownloadEligible() &&
                    previousReadyApk != null &&
                    previousReadyApk.isFile &&
                    previousReadyVersion >= result.latestVersionCode
                ) {
                    _uiState.value = AppUpdateUiState.ReadyToInstall
                    _showProfileUpdateBadge.value = true
                    _pendingAutoPrompt.value = null
                    return
                }

                val canDownloadInApp = !result.apkMissingOnServer && canPerformInAppDownload(release)
                _uiState.value = buildUpdateAvailableState(
                    currentCode = result.currentVersionCode,
                    targetCode = result.latestVersionCode,
                    downloadPageUrl = result.downloadPageUrl,
                    release = release,
                    supportsInAppDownload = canDownloadInApp,
                )
                _showProfileUpdateBadge.value = true
                _pendingAutoPrompt.value = buildDirectDialogPrompt(
                    currentCode = result.currentVersionCode,
                    targetCode = result.latestVersionCode,
                    downloadPageUrl = result.downloadPageUrl,
                    release = release,
                    supportsInAppDownload = canDownloadInApp,
                )
            }

            is AppVersionCheckResult.UpToDate -> {
                cachedReleaseInfo = null
                userPreferencesRepository.clearKnownAvailableUpdate()
                _uiState.value = AppUpdateUiState.UpToDate(result.currentVersionCode)
                _showProfileUpdateBadge.value = false
                _pendingAutoPrompt.value = null
            }

            AppVersionCheckResult.NetworkOrParseFailure -> {
                if (isInAppDownloadEligible() &&
                    previousReadyApk != null &&
                    previousReadyApk.isFile &&
                    previousReadyVersion > currentVersionCode
                ) {
                    _uiState.value = AppUpdateUiState.ReadyToInstall
                } else {
                    _uiState.value = AppUpdateUiState.Failed(
                        canOpenPlayStoreFallback = false,
                        fallbackDownloadPageUrl = ServerNoticeAndUpdateRepository.BLOG_DOWNLOAD_URL,
                        failureReason = DirectUpdateFailureReason.CHECK_FAILED,
                    )
                }
            }
        }
    }

    override suspend fun onHostResumed() {
        if (platformBridge == null) return
        reconcileDiskState(allowAutoInstallFromPendingMarker = true)
    }

    override fun startFlexibleUpdate(launcher: ActivityResultLauncher<IntentSenderRequest>): Boolean = false

    override fun startDirectUpdateDownload(): Boolean {
        if (!isInAppDownloadEligible()) return false
        val downloader = apkDownloader ?: return false
        val bridge = platformBridge ?: return false
        if (_uiState.value is AppUpdateUiState.Downloading) return true

        val initialRelease = cachedReleaseInfo
        val isDownloadableNow = canPerformInAppDownload(initialRelease)
        // Allow on-demand manifest fetch (e.g., when triggered from an HTTP 426 RequiredUpgradeDialog
        // before `checkForAppUpdate()` had populated `cachedReleaseInfo`).
        if (!isDownloadableNow && initialRelease != null) {
            return false
        }

        _pendingAutoPrompt.value = null
        val estimatedTotal = initialRelease?.sizeBytes?.coerceAtLeast(0L) ?: 0L
        _uiState.value = AppUpdateUiState.Downloading(
            bytesDownloaded = 0L,
            totalBytes = estimatedTotal,
        )

        val previousJob = activeDownloadJob
        previousJob?.cancel()
        activeDownloadJob = coordinatorScope.launch(ioDispatcher) {
            runDirectDownloadPipeline(
                downloader = downloader,
                bridge = bridge,
                initialRelease = initialRelease,
                previousJobToJoin = previousJob,
            )
        }
        return true
    }

    override fun cancelUpdateDownload() {
        val job = activeDownloadJob
        activeDownloadJob = null
        job?.cancel()
        if (_uiState.value is AppUpdateUiState.Downloading) {
            restoreUpdateAvailableOrIdle()
        }
    }

    override fun openInstallPermissionSettings(): Boolean {
        val bridge = platformBridge ?: return false
        _pendingAutoPrompt.value = null
        val targetCode = readyApkVersionCode.takeIf { it > currentVersionCode }
            ?: cachedReleaseInfo?.versionCode
            ?: 0
        if (targetCode > 0) {
            bridge.savePendingInstallMarker(
                versionCode = targetCode,
                requestedAtEpochMs = clockEpochMs(),
            )
        }
        val launched = bridge.launchInstallPermissionSettings()
        if (!launched) {
            bridge.clearPendingInstallMarker()
            _uiState.value = AppUpdateUiState.Failed(
                canOpenPlayStoreFallback = false,
                fallbackDownloadPageUrl = fallbackReleasePageUrl(),
                failureReason = DirectUpdateFailureReason.INSTALL_LAUNCH_FAILED,
            )
        }
        return launched
    }

    override suspend fun onUpdateFlowResult(resultCode: Int) = Unit

    override fun completeUpdate() {
        if (!isInAppDownloadEligible()) return
        val bridge = platformBridge ?: return
        var apkFile = readyApkFile
        var apkVersion = readyApkVersionCode
        if (apkFile == null || !apkFile.isFile) {
            val cached = bridge.findLatestVerifiedCachedApk(currentVersionCode)
            if (cached != null) {
                apkFile = cached.file
                apkVersion = cached.versionCode
                readyApkFile = apkFile
                readyApkVersionCode = apkVersion
            } else {
                readyApkFile = null
                readyApkVersionCode = 0
                _uiState.value = AppUpdateUiState.Failed(
                    canOpenPlayStoreFallback = false,
                    fallbackDownloadPageUrl = fallbackReleasePageUrl(),
                    failureReason = DirectUpdateFailureReason.BINARY_UNAVAILABLE,
                )
                return
            }
        }

        if (!bridge.canRequestPackageInstalls()) {
            val restrictedByPolicy = bridge.isUnknownSourcesRestrictedByPolicy()
            _pendingAutoPrompt.value = AppUpdateAutoPrompt.InstallPermissionRequired(
                restrictedByDevicePolicy = restrictedByPolicy,
                fallbackDownloadPageUrl = fallbackReleasePageUrl(),
                targetVersionCode = apkVersion,
            )
            return
        }

        bridge.clearPendingInstallMarker()
        val launched = bridge.launchPackageInstaller(apkFile)
        if (!launched) {
            _uiState.value = AppUpdateUiState.Failed(
                canOpenPlayStoreFallback = false,
                fallbackDownloadPageUrl = fallbackReleasePageUrl(),
                failureReason = DirectUpdateFailureReason.INSTALL_LAUNCH_FAILED,
            )
        }
    }

    override suspend fun dismissAutoPrompt(suppressForThisVersion: Boolean) {
        val currentPrompt = _pendingAutoPrompt.value
        _pendingAutoPrompt.value = null
        if (suppressForThisVersion &&
            currentPrompt != null &&
            currentPrompt !is AppUpdateAutoPrompt.InstallPermissionRequired &&
            currentPrompt.targetVersionCode > 0
        ) {
            userPreferencesRepository.setDismissedUpdateVersionCode(currentPrompt.targetVersionCode)
        }
    }

    override fun clearProfileUpdateBadge() {
        _showProfileUpdateBadge.value = false
    }

    override fun onServerUpgradeRequired(minVersionCode: Int?, minVersionName: String?) {
        val cached = cachedReleaseInfo
        val targetCode = maxOf(
            (minVersionCode ?: (currentVersionCode + 1)).coerceAtLeast(currentVersionCode + 1),
            cached?.versionCode ?: 0,
        )
        val downloadUrl = cached?.releasePageUrl ?: ServerNoticeAndUpdateRepository.BLOG_DOWNLOAD_URL
        // If we have an APK downloader wired and the user is eligible for in-app downloads, even
        // when `cached` isn't fetched yet we can fetch `update.json` on tap inside
        // `startDirectUpdateDownload()` — unless a prior manifest already proved it isn't supported.
        val supportsInApp = isInAppDownloadEligible() &&
            apkDownloader != null &&
            platformBridge != null &&
            (cached == null || cached.supportsInAppDownload)

        _showProfileUpdateBadge.value = true
        coordinatorScope.launch(ioDispatcher) {
            userPreferencesRepository.recordKnownAvailableUpdate(
                versionCode = targetCode,
                versionName = minVersionName ?: cached?.versionName,
            )
        }
        if (_uiState.value !is AppUpdateUiState.Downloading && _uiState.value !is AppUpdateUiState.ReadyToInstall) {
            _uiState.value = buildUpdateAvailableState(
                currentCode = currentVersionCode,
                targetCode = targetCode,
                downloadPageUrl = downloadUrl,
                release = cached,
                supportsInAppDownload = supportsInApp,
            )
        }
        if (_pendingAutoPrompt.value !is AppUpdateAutoPrompt.RequiredUpgradeDialog) {
            _pendingAutoPrompt.value = AppUpdateAutoPrompt.RequiredUpgradeDialog(
                currentVersionCode = currentVersionCode,
                targetVersionCode = targetCode,
                minVersionName = minVersionName ?: cached?.versionName,
                isPlayStoreChannel = false,
                downloadPageUrl = downloadUrl,
                supportsInAppDownload = supportsInApp,
            )
        }
    }

    override fun onServerUpdateHint(minVersionCode: Int?) {
        _showProfileUpdateBadge.value = true
        if (minVersionCode != null && minVersionCode > currentVersionCode) {
            coordinatorScope.launch(ioDispatcher) {
                userPreferencesRepository.recordKnownAvailableUpdate(versionCode = minVersionCode)
            }
        }
        if (_uiState.value is AppUpdateUiState.Idle || _uiState.value is AppUpdateUiState.UpToDate) {
            val targetCode = (minVersionCode ?: (currentVersionCode + 1)).coerceAtLeast(currentVersionCode + 1)
            val cached = cachedReleaseInfo
            _uiState.value = buildUpdateAvailableState(
                currentCode = currentVersionCode,
                targetCode = targetCode,
                downloadPageUrl = cached?.releasePageUrl ?: ServerNoticeAndUpdateRepository.BLOG_DOWNLOAD_URL,
                release = cached,
                supportsInAppDownload = canPerformInAppDownload(cached),
            )
        }
    }

    override fun dispose() {
        activeDownloadJob?.cancel()
        activeDownloadJob = null
        routeRetryObserverJob?.cancel()
        routeRetryObserverJob = null
        eligibilityObserverJob?.cancel()
        eligibilityObserverJob = null
    }

    private suspend fun runDirectDownloadPipeline(
        downloader: DirectApkDownloadGateway,
        bridge: DirectApkPlatformBridge,
        initialRelease: AppUpdateReleaseInfo?,
        previousJobToJoin: Job? = null,
    ) {
        val currentJob = currentCoroutineContext()[Job]
        try {
            previousJobToJoin?.join()
            routeHelper?.awaitEdgeRouteSettleIfComparing(manualRouteWaitMs)

            var activeRelease = initialRelease
            if (activeRelease == null) {
                // On-demand manifest fetch (e.g. triggered directly from HTTP 426 dialog).
                val fetched = serverNoticeAndUpdateRepository.checkForAppUpdate(currentVersionCode)
                if (fetched is AppVersionCheckResult.UpdateAvailable &&
                    !fetched.apkMissingOnServer &&
                    canPerformInAppDownload(fetched.releaseInfo)
                ) {
                    activeRelease = fetched.releaseInfo
                    cachedReleaseInfo = activeRelease
                } else {
                    _uiState.value = AppUpdateUiState.Failed(
                        canOpenPlayStoreFallback = false,
                        fallbackDownloadPageUrl = (fetched as? AppVersionCheckResult.UpdateAvailable)?.downloadPageUrl
                            ?: ServerNoticeAndUpdateRepository.BLOG_DOWNLOAD_URL,
                        failureReason = DirectUpdateFailureReason.BINARY_UNAVAILABLE,
                    )
                    return
                }
            }

            var manifestRolloverRetries = 0
            var bootstrapRecoveryAttempted = false

            while (true) {
                val targetRelease = activeRelease ?: break
                val outcome = downloader.downloadVerifiedApk(
                    releaseInfo = targetRelease,
                    onProgress = { downloaded, total ->
                        if (_uiState.value is AppUpdateUiState.Downloading) {
                            _uiState.value = AppUpdateUiState.Downloading(
                                bytesDownloaded = downloaded.coerceAtLeast(0L),
                                totalBytes = total.coerceAtLeast(0L),
                            )
                        }
                    },
                )

                when (outcome) {
                    is DirectApkDownloadOutcome.Success -> {
                        when (
                            bridge.verifyDownloadedApk(
                                apkFile = outcome.apkFile,
                                expectedVersionCode = targetRelease.versionCode,
                                currentVersionCode = currentVersionCode,
                            )
                        ) {
                            is ApkVerificationResult.Valid -> {
                                readyApkFile = outcome.apkFile
                                readyApkVersionCode = outcome.versionCode
                                _pendingAutoPrompt.value = null
                                _showProfileUpdateBadge.value = true
                                _uiState.value = AppUpdateUiState.ReadyToInstall
                                return
                            }

                            is ApkVerificationResult.Invalid -> {
                                runCatching { outcome.apkFile.delete() }
                                _uiState.value = AppUpdateUiState.Failed(
                                    canOpenPlayStoreFallback = false,
                                    fallbackDownloadPageUrl = targetRelease.releasePageUrl,
                                    failureReason = DirectUpdateFailureReason.SIGNATURE_MISMATCH,
                                )
                                return
                            }
                        }
                    }

                    DirectApkDownloadOutcome.ArtifactSupersededOrMissing -> {
                        // Edge case #1: a newer release superseded the in-flight artifact mid-download.
                        // Re-fetch `update.json` at most ONCE and seamlessly roll forward if a newer
                        // binary is available!
                        if (manifestRolloverRetries < MAX_ROLLOVER_MANIFEST_RETRIES) {
                            manifestRolloverRetries++
                            val refreshed = serverNoticeAndUpdateRepository.checkForAppUpdate(currentVersionCode)
                            if (refreshed is AppVersionCheckResult.UpdateAvailable &&
                                !refreshed.apkMissingOnServer &&
                                refreshed.releaseInfo != null &&
                                refreshed.releaseInfo.supportsInAppDownload &&
                                (refreshed.releaseInfo.versionCode > targetRelease.versionCode ||
                                    refreshed.releaseInfo.sha256 != targetRelease.sha256)
                            ) {
                                activeRelease = refreshed.releaseInfo
                                cachedReleaseInfo = refreshed.releaseInfo
                                _uiState.value = AppUpdateUiState.Downloading(
                                    bytesDownloaded = 0L,
                                    totalBytes = refreshed.releaseInfo.sizeBytes?.coerceAtLeast(0L) ?: 0L,
                                )
                                continue
                            }
                        }
                        _uiState.value = AppUpdateUiState.Failed(
                            canOpenPlayStoreFallback = false,
                            fallbackDownloadPageUrl = targetRelease.releasePageUrl,
                            failureReason = DirectUpdateFailureReason.BINARY_UNAVAILABLE,
                        )
                        return
                    }

                    DirectApkDownloadOutcome.InsufficientStorage -> {
                        _uiState.value = AppUpdateUiState.Failed(
                            canOpenPlayStoreFallback = false,
                            fallbackDownloadPageUrl = targetRelease.releasePageUrl,
                            failureReason = DirectUpdateFailureReason.INSUFFICIENT_STORAGE,
                        )
                        return
                    }

                    is DirectApkDownloadOutcome.NetworkFailure -> {
                        // If Auto-Optimize is ON and no edge route was active, recover an edge IP
                        // once and resume seamlessly from `.part` via HTTP Range!
                        if (!bootstrapRecoveryAttempted &&
                            routeHelper != null &&
                            routeHelper.isAutoOptimizeEnabled() &&
                            !routeHelper.hasActiveEdgeRoute()
                        ) {
                            bootstrapRecoveryAttempted = true
                            if (routeHelper.ensureRouteAfterDirectFailure()) {
                                continue
                            }
                        }
                        _uiState.value = AppUpdateUiState.Failed(
                            canOpenPlayStoreFallback = false,
                            fallbackDownloadPageUrl = targetRelease.releasePageUrl,
                            failureReason = DirectUpdateFailureReason.DOWNLOAD_FAILED,
                        )
                        return
                    }

                    DirectApkDownloadOutcome.Cancelled -> {
                        restoreUpdateAvailableOrIdle()
                        return
                    }
                }
            }
        } catch (_: CancellationException) {
            restoreUpdateAvailableOrIdle()
        } finally {
            if (activeDownloadJob === currentJob) {
                activeDownloadJob = null
            }
        }
    }

    private suspend fun reconcileKnownUpdateFromPreferences() {
        val prefs = userPreferencesRepository.preferencesFlow.first()
        reconcileKnownUpdateFromPreferences(prefs)
    }

    private suspend fun reconcileKnownUpdateFromPreferences(prefs: Wenku8UserPreferences) {
        val knownCode = prefs.lastKnownAvailableUpdateVersionCode
        if (knownCode <= 0) return
        if (knownCode <= currentVersionCode) {
            // App has been upgraded to (or past) the previously known release -> clear persisted flag.
            userPreferencesRepository.clearKnownAvailableUpdate()
            if (_uiState.value !is AppUpdateUiState.ReadyToInstall &&
                _uiState.value !is AppUpdateUiState.Downloading
            ) {
                _showProfileUpdateBadge.value = false
            }
            return
        }
        _showProfileUpdateBadge.value = true
        if (_uiState.value is AppUpdateUiState.Idle) {
            val cached = cachedReleaseInfo?.takeIf { it.versionCode >= knownCode }
            val supportsInApp = if (cached != null) {
                canPerformInAppDownload(cached)
            } else {
                isInAppDownloadEligible() && apkDownloader != null && platformBridge != null
            }
            _uiState.value = AppUpdateUiState.UpdateAvailable(
                currentVersionCode = currentVersionCode,
                targetVersionCode = cached?.versionCode ?: knownCode,
                isPlayStoreManaged = false,
                downloadPageUrl = cached?.releasePageUrl ?: ServerNoticeAndUpdateRepository.BLOG_DOWNLOAD_URL,
                versionName = cached?.versionName ?: prefs.lastKnownAvailableUpdateVersionName.ifBlank { null },
                sizeBytes = cached?.sizeBytes,
                releaseNotesSc = cached?.releaseNotesSc,
                releaseNotesTc = cached?.releaseNotesTc,
                supportsInAppDownload = supportsInApp,
            )
        }
    }

    private suspend fun reconcileDiskState(allowAutoInstallFromPendingMarker: Boolean) {
        val bridge = platformBridge ?: return
        withContext(ioDispatcher) {
            if (hasCleanedStaleOnStartup.compareAndSet(false, true)) {
                bridge.cleanupStaleArtifacts(
                    currentVersionCode = currentVersionCode,
                    nowEpochMs = clockEpochMs(),
                )
            }

            if (!isInAppDownloadEligible()) {
                if (_uiState.value is AppUpdateUiState.ReadyToInstall) {
                    restoreUpdateAvailableOrIdle()
                }
                return@withContext
            }

            if (_uiState.value !is AppUpdateUiState.Downloading) {
                val cached = bridge.findLatestVerifiedCachedApk(currentVersionCode)
                if (cached != null) {
                    readyApkFile = cached.file
                    readyApkVersionCode = cached.versionCode
                    if (_uiState.value !is AppUpdateUiState.ReadyToInstall) {
                        _uiState.value = AppUpdateUiState.ReadyToInstall
                        _showProfileUpdateBadge.value = true
                    }
                } else if (_uiState.value is AppUpdateUiState.ReadyToInstall) {
                    readyApkFile = null
                    readyApkVersionCode = 0
                    restoreUpdateAvailableOrIdle()
                }
            }

            if (!allowAutoInstallFromPendingMarker) return@withContext

            val marker = bridge.consumeFreshPendingInstallMarker(
                nowEpochMs = clockEpochMs(),
                maxAgeMs = AndroidDirectApkVerifierAndInstaller.PENDING_INSTALL_TTL_MS,
            ) ?: return@withContext

            val readyFile = readyApkFile
            if (readyFile == null || !readyFile.isFile || readyApkVersionCode < marker.versionCode) {
                return@withContext
            }

            if (bridge.canRequestPackageInstalls()) {
                _pendingAutoPrompt.value = null
                val launched = bridge.launchPackageInstaller(readyFile)
                if (!launched) {
                    _uiState.value = AppUpdateUiState.Failed(
                        canOpenPlayStoreFallback = false,
                        fallbackDownloadPageUrl = fallbackReleasePageUrl(),
                        failureReason = DirectUpdateFailureReason.INSTALL_LAUNCH_FAILED,
                    )
                }
            } else {
                // User backed out of Settings without granting install permission:
                // keep ReadyToInstall and surface a gentle notice WITHOUT looping back to Settings.
                _pendingAutoPrompt.value = null
                _transientNoticeEvent.tryEmit(R.string.update_install_permission_not_granted_notice)
            }
        }
    }

    private fun armOneShotSilentRetryWhenRouteOptimized() {
        val helper = routeHelper ?: return
        if (!hasArmedSilentRouteRetry.compareAndSet(false, true)) return
        routeRetryObserverJob?.cancel()
        routeRetryObserverJob = coordinatorScope.launch(ioDispatcher) {
            try {
                helper.routingUiState.first { it is AutoRoutingModeState.OptimizedRouteActive }
                if (_uiState.value is AppUpdateUiState.Idle) {
                    checkForUpdate(isUserInitiated = false)
                }
            } catch (_: CancellationException) {
                // Coordinator disposed
            }
        }
    }

    private suspend fun onInAppDownloadEligibilityChanged(eligible: Boolean) {
        if (!eligible) {
            val runningJob = activeDownloadJob
            activeDownloadJob = null
            runningJob?.cancel()

            when (val currentUi = _uiState.value) {
                is AppUpdateUiState.Downloading,
                is AppUpdateUiState.ReadyToInstall,
                -> restoreUpdateAvailableOrIdle()

                is AppUpdateUiState.UpdateAvailable -> {
                    if (!currentUi.isPlayStoreManaged && currentUi.supportsInAppDownload) {
                        _uiState.value = currentUi.copy(supportsInAppDownload = false)
                    }
                }

                else -> Unit
            }

            when (val prompt = _pendingAutoPrompt.value) {
                is AppUpdateAutoPrompt.DirectDownloadDialog -> {
                    if (prompt.supportsInAppDownload) {
                        _pendingAutoPrompt.value = prompt.copy(supportsInAppDownload = false)
                    }
                }

                is AppUpdateAutoPrompt.RequiredUpgradeDialog -> {
                    if (!prompt.isPlayStoreChannel && prompt.supportsInAppDownload) {
                        _pendingAutoPrompt.value = prompt.copy(supportsInAppDownload = false)
                    }
                }

                is AppUpdateAutoPrompt.InstallPermissionRequired -> {
                    _pendingAutoPrompt.value = null
                }

                else -> Unit
            }
            return
        }

        // Eligibility turned ON: upgrade any active update UI/prompt and reconcile cached APKs.
        val cached = cachedReleaseInfo
        val prompt = _pendingAutoPrompt.value
        when (prompt) {
            is AppUpdateAutoPrompt.DirectDownloadDialog -> {
                val supportsInApp = canPerformInAppDownload(cached)
                if (prompt.supportsInAppDownload != supportsInApp) {
                    _pendingAutoPrompt.value = prompt.copy(supportsInAppDownload = supportsInApp)
                }
            }

            is AppUpdateAutoPrompt.RequiredUpgradeDialog -> {
                val supportsInApp = !prompt.isPlayStoreChannel &&
                    apkDownloader != null &&
                    platformBridge != null &&
                    (cached == null || cached.supportsInAppDownload)
                if (prompt.supportsInAppDownload != supportsInApp) {
                    _pendingAutoPrompt.value = prompt.copy(supportsInAppDownload = supportsInApp)
                }
            }

            else -> Unit
        }

        val currentUi = _uiState.value
        if (currentUi is AppUpdateUiState.UpdateAvailable && !currentUi.isPlayStoreManaged) {
            val supportsInApp = if (cached != null) {
                canPerformInAppDownload(cached)
            } else {
                (_pendingAutoPrompt.value is AppUpdateAutoPrompt.RequiredUpgradeDialog ||
                    currentUi.targetVersionCode > currentVersionCode) &&
                    apkDownloader != null &&
                    platformBridge != null
            }
            if (currentUi.supportsInAppDownload != supportsInApp) {
                _uiState.value = currentUi.copy(supportsInAppDownload = supportsInApp)
            }
        }

        if (platformBridge != null &&
            (_uiState.value is AppUpdateUiState.Idle || _uiState.value is AppUpdateUiState.UpdateAvailable)
        ) {
            reconcileDiskState(allowAutoInstallFromPendingMarker = false)
        }
    }

    private fun isInAppDownloadEligible(): Boolean = inAppDownloadEligibleFlow.value

    private fun canPerformInAppDownload(release: AppUpdateReleaseInfo?): Boolean =
        isInAppDownloadEligible() &&
            apkDownloader != null &&
            platformBridge != null &&
            release?.supportsInAppDownload == true

    private fun fallbackReleasePageUrl(): String =
        cachedReleaseInfo?.releasePageUrl ?: ServerNoticeAndUpdateRepository.BLOG_DOWNLOAD_URL

    private fun restoreUpdateAvailableOrIdle() {
        val cached = cachedReleaseInfo
        if (cached != null && cached.versionCode > currentVersionCode) {
            _uiState.value = buildUpdateAvailableState(
                currentCode = currentVersionCode,
                targetCode = cached.versionCode,
                downloadPageUrl = cached.releasePageUrl,
                release = cached,
                supportsInAppDownload = canPerformInAppDownload(cached),
            )
        } else {
            _uiState.value = AppUpdateUiState.Idle
        }
    }

    private fun buildUpdateAvailableState(
        currentCode: Int,
        targetCode: Int,
        downloadPageUrl: String,
        release: AppUpdateReleaseInfo?,
        supportsInAppDownload: Boolean,
    ): AppUpdateUiState.UpdateAvailable = AppUpdateUiState.UpdateAvailable(
        currentVersionCode = currentCode,
        targetVersionCode = targetCode,
        isPlayStoreManaged = false,
        downloadPageUrl = downloadPageUrl,
        versionName = release?.versionName,
        sizeBytes = release?.sizeBytes,
        releaseNotesSc = release?.releaseNotesSc,
        releaseNotesTc = release?.releaseNotesTc,
        supportsInAppDownload = supportsInAppDownload,
    )

    private fun buildDirectDialogPrompt(
        currentCode: Int,
        targetCode: Int,
        downloadPageUrl: String,
        release: AppUpdateReleaseInfo?,
        supportsInAppDownload: Boolean,
    ): AppUpdateAutoPrompt.DirectDownloadDialog = AppUpdateAutoPrompt.DirectDownloadDialog(
        currentVersionCode = currentCode,
        targetVersionCode = targetCode,
        downloadPageUrl = downloadPageUrl,
        versionName = release?.versionName,
        sizeBytes = release?.sizeBytes,
        releaseNotesSc = release?.releaseNotesSc,
        releaseNotesTc = release?.releaseNotesTc,
        supportsInAppDownload = supportsInAppDownload,
    )
}
