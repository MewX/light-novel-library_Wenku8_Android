package org.mewx.wenku8.data.update

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.mewx.wenku8.R
import org.mewx.wenku8.data.local.preferences.UserPreferencesRepository
import org.mewx.wenku8.data.remote.diagnostics.AutoRoutingModeState
import org.mewx.wenku8.data.remote.transport.HeadResourceResult
import org.mewx.wenku8.data.remote.transport.RelayPostResult
import org.mewx.wenku8.data.remote.transport.WenkuTransport
import org.mewx.wenku8.data.repository.AppUpdateReleaseInfo
import org.mewx.wenku8.data.repository.ServerNoticeAndUpdateRepository
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.nio.charset.StandardCharsets

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DirectAppUpdateCoordinatorTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private val sampleSha256 = "a".repeat(64)
    private val sampleSha256V2 = "b".repeat(64)

    private fun createPrefs(scope: TestScope, name: String): UserPreferencesRepository {
        val file = File(tempFolder.newFolder(name), "$name.preferences_pb")
        val store = PreferenceDataStoreFactory.create(
            scope = scope.backgroundScope,
            produceFile = { file },
        )
        return UserPreferencesRepository(store)
    }

    private fun manifestJson(
        versionCode: Int,
        versionName: String = "2.2.$versionCode",
        apkUrl: String = "https://wenku8.app/releases/app-v2-default-release.v$versionName.$versionCode.apk",
        sha256: String = sampleSha256,
        sizeBytes: Long = 12_567_147L,
        notesSc: String = "修复若干问题",
    ): String = """
        {
          "schema": 1,
          "versionCode": $versionCode,
          "versionName": "$versionName",
          "apkUrl": "$apkUrl",
          "sha256": "$sha256",
          "sizeBytes": $sizeBytes,
          "releaseNotesSc": "$notesSc",
          "releasePageUrl": "https://wenku8.app/"
        }
    """.trimIndent()

    @Test
    fun silentColdStartThrottlesBy24HoursSuppressesDismissedVersionAndRePromptsOnNewerVersion() =
        runTest(UnconfinedTestDispatcher()) {
            var nowMs = 10_000_000L
            var remoteVersion: String? = "105"
            var networkCalls = 0
            val transport = FakeVersionTransport(
                onGet = { url ->
                    if (url == ServerNoticeAndUpdateRepository.VERSION_CHECK_PRIMARY_URL) {
                        networkCalls++
                        remoteVersion?.toByteArray(StandardCharsets.UTF_8)
                    } else {
                        null
                    }
                },
            )
            val noticeRepo = ServerNoticeAndUpdateRepository(
                transport = transport,
                assetRootsProvider = { emptyList() },
                ioDispatcher = UnconfinedTestDispatcher(),
            )
            val prefsRepo = createPrefs(this, "direct_throttle")
            val coordinator = DirectAppUpdateCoordinator(
                serverNoticeAndUpdateRepository = noticeRepo,
                userPreferencesRepository = prefsRepo,
                coordinatorScope = backgroundScope,
                ioDispatcher = UnconfinedTestDispatcher(),
                currentVersionCode = 101,
                clockEpochMs = { nowMs },
            )

            assertFalse(coordinator.isPlayStoreChannel)

            // 1. First cold-start silent check detects build 105 -> badge + dialog prompt
            coordinator.checkForUpdate(isUserInitiated = false)
            assertEquals(1, networkCalls)
            val state1 = coordinator.uiState.value as AppUpdateUiState.UpdateAvailable
            assertEquals(101, state1.currentVersionCode)
            assertEquals(105, state1.targetVersionCode)
            assertFalse(state1.isPlayStoreManaged)
            assertFalse(state1.supportsInAppDownload)
            assertEquals(ServerNoticeAndUpdateRepository.BLOG_DOWNLOAD_URL, state1.downloadPageUrl)
            assertTrue(coordinator.showProfileUpdateBadge.value)
            val prompt1 = coordinator.pendingAutoPrompt.value as AppUpdateAutoPrompt.DirectDownloadDialog
            assertEquals(105, prompt1.targetVersionCode)

            // 2. Dismiss prompt -> persists dismissed version 105 (auto-dialog suppressed),
            //    while known available update stays persisted; explicit clearProfileUpdateBadge clears memory flag
            coordinator.dismissAutoPrompt(suppressForThisVersion = true)
            assertNull(coordinator.pendingAutoPrompt.value)
            assertEquals(105, prefsRepo.preferencesFlow.first().dismissedUpdateVersionCode)
            assertEquals(105, prefsRepo.preferencesFlow.first().lastKnownAvailableUpdateVersionCode)
            coordinator.clearProfileUpdateBadge()
            assertFalse(coordinator.showProfileUpdateBadge.value)

            // 3. Another silent check within 24h is throttled (0 network hits) yet restores persistent badge
            nowMs += AppUpdateCoordinator.AUTO_CHECK_INTERVAL_MS - 1_000L
            coordinator.checkForUpdate(isUserInitiated = false)
            assertEquals(1, networkCalls)
            assertNull(coordinator.pendingAutoPrompt.value)
            assertTrue(coordinator.showProfileUpdateBadge.value)

            // 4. After 24h, same build 105 keeps auto-dialog suppressed while persistent update badge stays ON
            nowMs += 2_000L
            coordinator.clearProfileUpdateBadge()
            coordinator.checkForUpdate(isUserInitiated = false)
            assertEquals(2, networkCalls)
            assertNull(coordinator.pendingAutoPrompt.value)
            assertTrue(coordinator.showProfileUpdateBadge.value)

            // 5. After another 24h, build 106 is released -> auto dialog and badge appear again
            nowMs += AppUpdateCoordinator.AUTO_CHECK_INTERVAL_MS + 1_000L
            remoteVersion = "106"
            coordinator.checkForUpdate(isUserInitiated = false)
            assertEquals(3, networkCalls)
            assertTrue(coordinator.showProfileUpdateBadge.value)
            assertEquals(106, prefsRepo.preferencesFlow.first().lastKnownAvailableUpdateVersionCode)
            val prompt2 = coordinator.pendingAutoPrompt.value as AppUpdateAutoPrompt.DirectDownloadDialog
            assertEquals(106, prompt2.targetVersionCode)
        }

    @Test
    fun persistedKnownUpdateRestoresBadgeAcrossCooldownColdRestartAndSelfHealsAfterUpgrade() =
        runTest(UnconfinedTestDispatcher()) {
            var nowMs = 30_000_000L
            var networkCalls = 0
            val transport = FakeVersionTransport(
                onGet = { url ->
                    if (url == ServerNoticeAndUpdateRepository.UPDATE_MANIFEST_URL) {
                        networkCalls++
                        manifestJson(versionCode = 120, versionName = "2.4.0").toByteArray(StandardCharsets.UTF_8)
                    } else {
                        null
                    }
                },
                onHead = { url -> HeadResourceResult(200, 12_567_147L, url) },
            )
            val noticeRepo = ServerNoticeAndUpdateRepository(
                transport = transport,
                assetRootsProvider = { emptyList() },
                ioDispatcher = UnconfinedTestDispatcher(),
            )
            val prefsRepo = createPrefs(this, "direct_restart_persist")

            // 1. Cold start discovers v120 (2.4.0), user dismisses auto-dialog without updating
            val firstSession = DirectAppUpdateCoordinator(
                serverNoticeAndUpdateRepository = noticeRepo,
                userPreferencesRepository = prefsRepo,
                coordinatorScope = backgroundScope,
                ioDispatcher = UnconfinedTestDispatcher(),
                currentVersionCode = 115,
                clockEpochMs = { nowMs },
            )
            firstSession.checkForUpdate(isUserInitiated = false)
            firstSession.dismissAutoPrompt(suppressForThisVersion = true)
            assertEquals(1, networkCalls)
            assertEquals(120, prefsRepo.preferencesFlow.first().lastKnownAvailableUpdateVersionCode)
            assertEquals("2.4.0", prefsRepo.preferencesFlow.first().lastKnownAvailableUpdateVersionName)
            assertTrue(firstSession.showProfileUpdateBadge.value)

            // 2. Process killed & restarted 1 hour later (still inside 24h cooldown):
            //    zero network hits, yet badge AND UpdateAvailable UI state restore immediately!
            nowMs += 3_600_000L
            val restartedSession = DirectAppUpdateCoordinator(
                serverNoticeAndUpdateRepository = noticeRepo,
                userPreferencesRepository = prefsRepo,
                coordinatorScope = backgroundScope,
                ioDispatcher = UnconfinedTestDispatcher(),
                currentVersionCode = 115,
                clockEpochMs = { nowMs },
            )
            assertTrue(restartedSession.showProfileUpdateBadge.value)
            val restoredState = restartedSession.uiState.value as AppUpdateUiState.UpdateAvailable
            assertEquals(120, restoredState.targetVersionCode)
            assertEquals("2.4.0", restoredState.versionName)
            restartedSession.checkForUpdate(isUserInitiated = false)
            assertEquals(1, networkCalls)
            assertNull(restartedSession.pendingAutoPrompt.value)
            assertTrue(restartedSession.showProfileUpdateBadge.value)

            // 3. User installs v120 -> next startup self-heals persisted known version and turns badge OFF!
            val upgradedSession = DirectAppUpdateCoordinator(
                serverNoticeAndUpdateRepository = noticeRepo,
                userPreferencesRepository = prefsRepo,
                coordinatorScope = backgroundScope,
                ioDispatcher = UnconfinedTestDispatcher(),
                currentVersionCode = 120,
                clockEpochMs = { nowMs },
            )
            assertFalse(upgradedSession.showProfileUpdateBadge.value)
            assertEquals(AppUpdateUiState.Idle, upgradedSession.uiState.value)
            assertEquals(0, prefsRepo.preferencesFlow.first().lastKnownAvailableUpdateVersionCode)
            assertEquals("", prefsRepo.preferencesFlow.first().lastKnownAvailableUpdateVersionName)
        }

    @Test
    fun silentFailureSwallowsErrorWithoutBurningCooldownAndManualCheckBypassesAllSuppression() =
        runTest(UnconfinedTestDispatcher()) {
            var nowMs = 50_000_000L
            var remoteVersion: String? = null
            var networkCalls = 0
            val transport = FakeVersionTransport(
                onGet = { url ->
                    if (url == ServerNoticeAndUpdateRepository.VERSION_CHECK_PRIMARY_URL) {
                        networkCalls++
                        remoteVersion?.toByteArray(StandardCharsets.UTF_8)
                    } else {
                        null
                    }
                },
            )
            val noticeRepo = ServerNoticeAndUpdateRepository(
                transport = transport,
                assetRootsProvider = { emptyList() },
                ioDispatcher = UnconfinedTestDispatcher(),
            )
            val prefsRepo = createPrefs(this, "direct_manual")
            val coordinator = DirectAppUpdateCoordinator(
                serverNoticeAndUpdateRepository = noticeRepo,
                userPreferencesRepository = prefsRepo,
                coordinatorScope = backgroundScope,
                ioDispatcher = UnconfinedTestDispatcher(),
                currentVersionCode = 101,
                clockEpochMs = { nowMs },
            )

            // Silent check fails -> stays Idle and does NOT record cooldown timestamp
            coordinator.checkForUpdate(isUserInitiated = false)
            assertEquals(1, networkCalls)
            assertEquals(AppUpdateUiState.Idle, coordinator.uiState.value)
            assertEquals(0L, prefsRepo.preferencesFlow.first().lastAutoUpdateCheckEpochMs)

            // Immediately retry silently once network recovers -> NOT throttled!
            remoteVersion = "102"
            coordinator.checkForUpdate(isUserInitiated = false)
            assertEquals(2, networkCalls)
            assertNotNull(coordinator.pendingAutoPrompt.value)
            coordinator.dismissAutoPrompt(suppressForThisVersion = true)
            assertNull(coordinator.pendingAutoPrompt.value)

            // Manual check within cooldown AND for already-dismissed version 102 STILL prompts!
            nowMs += 5_000L
            coordinator.checkForUpdate(isUserInitiated = true)
            assertEquals(3, networkCalls)
            val manualPrompt = coordinator.pendingAutoPrompt.value as AppUpdateAutoPrompt.DirectDownloadDialog
            assertEquals(102, manualPrompt.targetVersionCode)

            // Manual check when up to date -> UpToDate and clears badge/prompt
            remoteVersion = "101"
            coordinator.checkForUpdate(isUserInitiated = true)
            assertEquals(AppUpdateUiState.UpToDate(101), coordinator.uiState.value)
            assertFalse(coordinator.showProfileUpdateBadge.value)
            assertNull(coordinator.pendingAutoPrompt.value)

            // Manual check when offline -> Failed with canOpenPlayStoreFallback = false
            remoteVersion = null
            coordinator.checkForUpdate(isUserInitiated = true)
            val failed = coordinator.uiState.value as AppUpdateUiState.Failed
            assertFalse(failed.canOpenPlayStoreFallback)
            assertEquals(DirectUpdateFailureReason.CHECK_FAILED, failed.failureReason)
        }

    @Test
    fun midDownloadVersionRolloverRefreshesManifestOnceAndDownloadsNewerBinary() =
        runTest(UnconfinedTestDispatcher()) {
            val updatesDir = tempFolder.newFolder("coord_rollover")
            val bridge = FakePlatformBridge(updatesDir)
            var currentManifest = manifestJson(versionCode = 113, versionName = "2.2.3", sha256 = sampleSha256)

            val transport = FakeVersionTransport(
                onGet = { url ->
                    if (url == ServerNoticeAndUpdateRepository.UPDATE_MANIFEST_URL) {
                        currentManifest.toByteArray(StandardCharsets.UTF_8)
                    } else {
                        null
                    }
                },
                onHead = { url -> HeadResourceResult(200, 12_567_147L, url) },
            )
            val noticeRepo = ServerNoticeAndUpdateRepository(
                transport = transport,
                assetRootsProvider = { emptyList() },
                ioDispatcher = UnconfinedTestDispatcher(),
            )
            val attemptedVersions = mutableListOf<Int>()
            val downloader = DirectApkDownloadGateway { release, onProgress ->
                attemptedVersions.add(release.versionCode)
                if (release.versionCode == 113) {
                    // Simulate v114 being pushed mid-download and v113 disappearing (404)
                    currentManifest = manifestJson(versionCode = 114, versionName = "2.2.4", sha256 = sampleSha256V2)
                    DirectApkDownloadOutcome.ArtifactSupersededOrMissing
                } else {
                    val file = DirectApkDownloader.apkFileForVersion(updatesDir, 114).apply {
                        writeBytes(byteArrayOf(1, 2, 3, 4))
                    }
                    onProgress(12_567_147L, 12_567_147L)
                    DirectApkDownloadOutcome.Success(file, 114, sampleSha256V2, 12_567_147L)
                }
            }

            val coordinator = DirectAppUpdateCoordinator(
                serverNoticeAndUpdateRepository = noticeRepo,
                userPreferencesRepository = createPrefs(this, "rollover"),
                apkDownloader = downloader,
                platformBridge = bridge,
                coordinatorScope = backgroundScope,
                ioDispatcher = UnconfinedTestDispatcher(),
                currentVersionCode = 112,
            )

            coordinator.checkForUpdate(isUserInitiated = true)
            val available = coordinator.uiState.value as AppUpdateUiState.UpdateAvailable
            assertTrue(available.supportsInAppDownload)
            assertEquals(113, available.targetVersionCode)

            assertTrue(coordinator.startDirectUpdateDownload())
            assertEquals(listOf(113, 114), attemptedVersions)
            assertEquals(AppUpdateUiState.ReadyToInstall, coordinator.uiState.value)
            assertTrue(coordinator.showProfileUpdateBadge.value)

            coordinator.completeUpdate()
            assertEquals(1, bridge.launchedInstallerFiles.size)
            assertEquals("wenku8-update-114.apk", bridge.launchedInstallerFiles.first().name)
        }

    @Test
    fun manifestBinaryDesyncSuppressesSilentAutoPromptAndDegradesManualCheckToReleasePage() =
        runTest(UnconfinedTestDispatcher()) {
            val updatesDir = tempFolder.newFolder("coord_desync")
            val bridge = FakePlatformBridge(updatesDir)
            val prefsRepo = createPrefs(this, "desync")
            val transport = FakeVersionTransport(
                onGet = { url ->
                    if (url == ServerNoticeAndUpdateRepository.UPDATE_MANIFEST_URL) {
                        manifestJson(versionCode = 113).toByteArray(StandardCharsets.UTF_8)
                    } else {
                        null
                    }
                },
                onHead = { url -> HeadResourceResult(404, -1L, url) },
            )
            val noticeRepo = ServerNoticeAndUpdateRepository(
                transport = transport,
                assetRootsProvider = { emptyList() },
                ioDispatcher = UnconfinedTestDispatcher(),
            )
            val coordinator = DirectAppUpdateCoordinator(
                serverNoticeAndUpdateRepository = noticeRepo,
                userPreferencesRepository = prefsRepo,
                apkDownloader = DirectApkDownloadGateway { _, _ -> DirectApkDownloadOutcome.ArtifactSupersededOrMissing },
                platformBridge = bridge,
                coordinatorScope = backgroundScope,
                ioDispatcher = UnconfinedTestDispatcher(),
                currentVersionCode = 112,
                clockEpochMs = { 10_000L },
            )

            // Silent check: binary returns 404 -> suppressed without popping dialog or burning 24h cooldown!
            coordinator.checkForUpdate(isUserInitiated = false)
            assertEquals(AppUpdateUiState.Idle, coordinator.uiState.value)
            assertNull(coordinator.pendingAutoPrompt.value)
            assertEquals(0L, prefsRepo.preferencesFlow.first().lastAutoUpdateCheckEpochMs)

            // Manual check: degrades cleanly to browser release-page fallback (`supportsInAppDownload = false`)
            coordinator.checkForUpdate(isUserInitiated = true)
            val state = coordinator.uiState.value as AppUpdateUiState.UpdateAvailable
            assertFalse(state.supportsInAppDownload)
            assertEquals("https://wenku8.app/", state.downloadPageUrl)
            val dialog = coordinator.pendingAutoPrompt.value as AppUpdateAutoPrompt.DirectDownloadDialog
            assertFalse(dialog.supportsInAppDownload)
        }

    @Test
    fun missingInstallPermissionPersistsMarkerAcrossSimulatedProcessKillAndHandlesDenialWithoutLooping() =
        runTest(UnconfinedTestDispatcher()) {
            var nowMs = 1_000_000L
            val updatesDir = tempFolder.newFolder("coord_perm")
            val apkFile = DirectApkDownloader.apkFileForVersion(updatesDir, 113).apply {
                writeBytes(byteArrayOf(7, 8, 9))
            }
            val bridge = FakePlatformBridge(updatesDir).apply {
                canRequestInstalls = false
                cachedVerifiedApk = VerifiedCachedApk(apkFile, 113)
            }
            val transport = FakeVersionTransport(onGet = { null })
            val noticeRepo = ServerNoticeAndUpdateRepository(
                transport = transport,
                assetRootsProvider = { emptyList() },
                ioDispatcher = UnconfinedTestDispatcher(),
            )
            val prefsRepo = createPrefs(this, "perm_flow")

            // 1. First process instance finds verified APK on disk -> ReadyToInstall
            val firstInstance = DirectAppUpdateCoordinator(
                serverNoticeAndUpdateRepository = noticeRepo,
                userPreferencesRepository = prefsRepo,
                apkDownloader = DirectApkDownloadGateway { _, _ -> DirectApkDownloadOutcome.Cancelled },
                platformBridge = bridge,
                coordinatorScope = backgroundScope,
                ioDispatcher = UnconfinedTestDispatcher(),
                currentVersionCode = 112,
                clockEpochMs = { nowMs },
            )
            assertEquals(AppUpdateUiState.ReadyToInstall, firstInstance.uiState.value)

            // 2. User taps install -> missing permission -> emits InstallPermissionRequired dialog
            firstInstance.completeUpdate()
            val permPrompt = firstInstance.pendingAutoPrompt.value as AppUpdateAutoPrompt.InstallPermissionRequired
            assertFalse(permPrompt.restrictedByDevicePolicy)
            assertEquals(0, bridge.launchedInstallerFiles.size)

            // 3. User taps "前往设置" -> persists marker & opens Settings
            assertTrue(firstInstance.openInstallPermissionSettings())
            assertEquals(1, bridge.settingsLaunchCount)
            assertNotNull(bridge.savedPendingMarker)

            // 4. Simulate Android 11+ killing & recreating the process when user toggles permission ON!
            bridge.canRequestInstalls = true
            nowMs += 8_000L
            val recreatedInstance = DirectAppUpdateCoordinator(
                serverNoticeAndUpdateRepository = noticeRepo,
                userPreferencesRepository = prefsRepo,
                apkDownloader = DirectApkDownloadGateway { _, _ -> DirectApkDownloadOutcome.Cancelled },
                platformBridge = bridge,
                coordinatorScope = backgroundScope,
                ioDispatcher = UnconfinedTestDispatcher(),
                currentVersionCode = 112,
                clockEpochMs = { nowMs },
            )
            recreatedInstance.onHostResumed()
            assertEquals(1, bridge.launchedInstallerFiles.size)
            assertEquals(apkFile, bridge.launchedInstallerFiles.first())
            assertNull(bridge.savedPendingMarker)

            // 5. Simulate user backing out WITHOUT granting permission -> emits notice, does NOT reopen Settings!
            bridge.canRequestInstalls = false
            val collectedNotices = mutableListOf<Int>()
            val collectorJob = backgroundScope.launch(UnconfinedTestDispatcher()) {
                recreatedInstance.transientNoticeEvent.collect { collectedNotices.add(it) }
            }
            recreatedInstance.completeUpdate()
            recreatedInstance.openInstallPermissionSettings()
            assertEquals(2, bridge.settingsLaunchCount)
            nowMs += 5_000L
            recreatedInstance.onHostResumed()
            assertEquals(2, bridge.settingsLaunchCount) // did NOT loop back into Settings
            assertEquals(AppUpdateUiState.ReadyToInstall, recreatedInstance.uiState.value)
            assertEquals(listOf(R.string.update_install_permission_not_granted_notice), collectedNotices)
            collectorJob.cancel()

            // 6. Device policy / Family Link restriction -> sets restrictedByDevicePolicy = true
            bridge.restrictedByPolicy = true
            recreatedInstance.completeUpdate()
            val policyPrompt = recreatedInstance.pendingAutoPrompt.value as AppUpdateAutoPrompt.InstallPermissionRequired
            assertTrue(policyPrompt.restrictedByDevicePolicy)
        }

    @Test
    fun coldStartNetworkOptimizationRetriesOnceWhenOptimizedRouteActivatesAndManualBootstraps() =
        runTest(UnconfinedTestDispatcher()) {
            val routeHelper = FakeDirectUpdateRouteHelper(autoOptimizeEnabled = true)
            var edgeReachable = false
            val transport = FakeVersionTransport(
                onGet = { url ->
                    if (edgeReachable && url == ServerNoticeAndUpdateRepository.UPDATE_MANIFEST_URL) {
                        manifestJson(versionCode = 113).toByteArray(StandardCharsets.UTF_8)
                    } else {
                        null
                    }
                },
                onHead = { url -> HeadResourceResult(200, 12_567_147L, url) },
            )
            val noticeRepo = ServerNoticeAndUpdateRepository(
                transport = transport,
                assetRootsProvider = { emptyList() },
                ioDispatcher = UnconfinedTestDispatcher(),
            )
            val updatesDir = tempFolder.newFolder("coord_net")
            val coordinator = DirectAppUpdateCoordinator(
                serverNoticeAndUpdateRepository = noticeRepo,
                userPreferencesRepository = createPrefs(this, "cold_net"),
                apkDownloader = DirectApkDownloadGateway { _, _ -> DirectApkDownloadOutcome.Cancelled },
                platformBridge = FakePlatformBridge(updatesDir),
                routeHelper = routeHelper,
                coordinatorScope = backgroundScope,
                ioDispatcher = UnconfinedTestDispatcher(),
                currentVersionCode = 112,
                clockEpochMs = { 20_000L },
            )

            // Initial cold-start check runs before OptimizedRouteActive -> fails silently and arms observer
            coordinator.checkForUpdate(isUserInitiated = false)
            assertEquals(1, routeHelper.awaitSettleCalls)
            assertEquals(AppUpdateUiState.Idle, coordinator.uiState.value)

            // Edge route becomes active -> one-shot retry fires automatically and discovers build 113!
            edgeReachable = true
            routeHelper.activeEdge = true
            routeHelper.mutableUiState.value = AutoRoutingModeState.OptimizedRouteActive(
                candidateId = "cf-1",
                manifestRevision = "rev1",
                medianLatencyMs = 80L,
                controlMedianLatencyMs = null,
                reductionPercent = null,
                confirmedSampleCount = 2,
                promotedOnReliability = true,
            )

            val discovered = coordinator.uiState.value as AppUpdateUiState.UpdateAvailable
            assertEquals(113, discovered.targetVersionCode)
            assertTrue(discovered.supportsInAppDownload)

            // Manual check failure triggers bootstrap recovery when Auto-Optimize is ON with no active edge
            edgeReachable = false
            routeHelper.activeEdge = false
            routeHelper.onBootstrapRecovery = {
                edgeReachable = true
                routeHelper.activeEdge = true
                true
            }
            coordinator.checkForUpdate(isUserInitiated = true)
            assertEquals(1, routeHelper.bootstrapRecoveryCalls)
            assertTrue(coordinator.uiState.value is AppUpdateUiState.UpdateAvailable)
        }

    @Test
    fun signatureMismatchDeletesApkAndSurfacesTypedFailureWithReleasePageFallback() =
        runTest(UnconfinedTestDispatcher()) {
            val updatesDir = tempFolder.newFolder("coord_sig")
            val apkFile = DirectApkDownloader.apkFileForVersion(updatesDir, 113).apply {
                writeBytes(byteArrayOf(1, 2, 3))
            }
            val bridge = FakePlatformBridge(updatesDir).apply {
                verificationResult = ApkVerificationResult.Invalid("signing_certificate_mismatch")
            }
            val transport = FakeVersionTransport(
                onGet = { url ->
                    if (url == ServerNoticeAndUpdateRepository.UPDATE_MANIFEST_URL) {
                        manifestJson(versionCode = 113).toByteArray(StandardCharsets.UTF_8)
                    } else {
                        null
                    }
                },
                onHead = { url -> HeadResourceResult(200, 12_567_147L, url) },
            )
            val noticeRepo = ServerNoticeAndUpdateRepository(
                transport = transport,
                assetRootsProvider = { emptyList() },
                ioDispatcher = UnconfinedTestDispatcher(),
            )
            val coordinator = DirectAppUpdateCoordinator(
                serverNoticeAndUpdateRepository = noticeRepo,
                userPreferencesRepository = createPrefs(this, "sig_mismatch"),
                apkDownloader = DirectApkDownloadGateway { _, _ ->
                    DirectApkDownloadOutcome.Success(apkFile, 113, sampleSha256, 3L)
                },
                platformBridge = bridge,
                coordinatorScope = backgroundScope,
                ioDispatcher = UnconfinedTestDispatcher(),
                currentVersionCode = 112,
            )

            coordinator.checkForUpdate(isUserInitiated = true)
            coordinator.startDirectUpdateDownload()
            val failed = coordinator.uiState.value as AppUpdateUiState.Failed
            assertEquals(DirectUpdateFailureReason.SIGNATURE_MISMATCH, failed.failureReason)
            assertEquals("https://wenku8.app/", failed.fallbackDownloadPageUrl)
            assertFalse("Tampered/mismatched APK must be deleted immediately", apkFile.exists())
        }

    @Test
    fun serverUpgradeRequiredAndSoftHintUpdateStateAndDirectChannelPrompt() =
        runTest(UnconfinedTestDispatcher()) {
            val transport = FakeVersionTransport(onGet = { null })
            val noticeRepo = ServerNoticeAndUpdateRepository(
                transport = transport,
                assetRootsProvider = { emptyList() },
                ioDispatcher = UnconfinedTestDispatcher(),
            )
            val prefsRepo = createPrefs(this, "direct_server_signals")
            val coordinator = DirectAppUpdateCoordinator(
                serverNoticeAndUpdateRepository = noticeRepo,
                userPreferencesRepository = prefsRepo,
                coordinatorScope = backgroundScope,
                ioDispatcher = UnconfinedTestDispatcher(),
                currentVersionCode = 101,
            )

            // Soft hint raises profile badge + UpdateAvailable without blocking auto-prompt dialog
            coordinator.onServerUpdateHint(minVersionCode = 104)
            assertTrue(coordinator.showProfileUpdateBadge.value)
            val softState = coordinator.uiState.value as AppUpdateUiState.UpdateAvailable
            assertEquals(104, softState.targetVersionCode)
            assertFalse(softState.isPlayStoreManaged)
            assertEquals(ServerNoticeAndUpdateRepository.BLOG_DOWNLOAD_URL, softState.downloadPageUrl)
            assertNull(coordinator.pendingAutoPrompt.value)

            // Hard HTTP 426 Upgrade Required emits channel-aware RequiredUpgradeDialog
            coordinator.onServerUpgradeRequired(minVersionCode = 105, minVersionName = "2.0.5")
            assertTrue(coordinator.showProfileUpdateBadge.value)
            val requiredPrompt = coordinator.pendingAutoPrompt.value as AppUpdateAutoPrompt.RequiredUpgradeDialog
            assertEquals(101, requiredPrompt.currentVersionCode)
            assertEquals(105, requiredPrompt.targetVersionCode)
            assertEquals("2.0.5", requiredPrompt.minVersionName)
            assertFalse(requiredPrompt.isPlayStoreChannel)
            assertEquals(ServerNoticeAndUpdateRepository.BLOG_DOWNLOAD_URL, requiredPrompt.downloadPageUrl)
        }

    @Test
    fun donorEligibilityGatesInAppDownloadAndReactsLiveToToggleAndLogout() =
        runTest(UnconfinedTestDispatcher()) {
            val updatesDir = tempFolder.newFolder("donor_gate_updates")
            val downloadedApk = File(updatesDir, "verified.apk").apply { writeBytes(byteArrayOf(1, 2, 3)) }
            val bridge = FakePlatformBridge(updatesDir)
            var downloadCalls = 0
            val downloader = DirectApkDownloadGateway { _, _ ->
                downloadCalls++
                DirectApkDownloadOutcome.Success(downloadedApk, 114, sampleSha256, 12_567_147L)
            }
            val transport = FakeVersionTransport(
                onGet = { url ->
                    if (url == ServerNoticeAndUpdateRepository.UPDATE_MANIFEST_URL) {
                        manifestJson(versionCode = 114, versionName = "2.3.1").toByteArray(StandardCharsets.UTF_8)
                    } else {
                        null
                    }
                },
                onHead = { url -> HeadResourceResult(200, 12_567_147L, url) },
            )
            val noticeRepo = ServerNoticeAndUpdateRepository(
                transport = transport,
                assetRootsProvider = { emptyList() },
                ioDispatcher = UnconfinedTestDispatcher(),
            )
            val prefsRepo = createPrefs(this, "donor_gate_prefs")
            assertTrue(prefsRepo.preferencesFlow.first().donorInAppUpdateEnabled)
            prefsRepo.setDonorInAppUpdateEnabled(false)
            assertFalse(prefsRepo.preferencesFlow.first().donorInAppUpdateEnabled)
            prefsRepo.setDonorInAppUpdateEnabled(true)
            assertTrue(prefsRepo.preferencesFlow.first().donorInAppUpdateEnabled)

            val eligibleFlow = MutableStateFlow(false)
            val coordinator = DirectAppUpdateCoordinator(
                serverNoticeAndUpdateRepository = noticeRepo,
                userPreferencesRepository = prefsRepo,
                apkDownloader = downloader,
                platformBridge = bridge,
                inAppDownloadEligibleFlow = eligibleFlow,
                coordinatorScope = backgroundScope,
                ioDispatcher = UnconfinedTestDispatcher(),
                currentVersionCode = 113,
            )

            // 1. Ineligible (non-donor or toggle OFF): keeps release notes & browser URL, disables in-app download
            coordinator.checkForUpdate(isUserInitiated = true)
            val browserOnlyState = coordinator.uiState.value as AppUpdateUiState.UpdateAvailable
            assertFalse(browserOnlyState.supportsInAppDownload)
            assertEquals("2.3.1", browserOnlyState.versionName)
            assertEquals("修复若干问题", browserOnlyState.releaseNotesSc)
            val browserOnlyPrompt = coordinator.pendingAutoPrompt.value as AppUpdateAutoPrompt.DirectDownloadDialog
            assertFalse(browserOnlyPrompt.supportsInAppDownload)
            assertFalse(coordinator.startDirectUpdateDownload())
            assertEquals(0, downloadCalls)

            // 2. Eligibility turns ON (donor verifies or flips switch ON): upgrades UI & prompt live
            eligibleFlow.value = true
            val upgradedState = coordinator.uiState.value as AppUpdateUiState.UpdateAvailable
            assertTrue(upgradedState.supportsInAppDownload)
            val upgradedPrompt = coordinator.pendingAutoPrompt.value as AppUpdateAutoPrompt.DirectDownloadDialog
            assertTrue(upgradedPrompt.supportsInAppDownload)

            // 3. Donor triggers in-app download -> ReadyToInstall
            assertTrue(coordinator.startDirectUpdateDownload())
            assertEquals(1, downloadCalls)
            assertEquals(AppUpdateUiState.ReadyToInstall, coordinator.uiState.value)

            // 4. Eligibility turns OFF (toggle OFF or logout): immediately downgrades out of ReadyToInstall
            eligibleFlow.value = false
            val downgradedState = coordinator.uiState.value as AppUpdateUiState.UpdateAvailable
            assertFalse(downgradedState.supportsInAppDownload)
            coordinator.completeUpdate()
            assertTrue(bridge.launchedInstallerFiles.isEmpty())

            // 5. HTTP 426 while ineligible -> RequiredUpgradeDialog(supportsInAppDownload = false), then upgrades live
            coordinator.onServerUpgradeRequired(minVersionCode = 115, minVersionName = "2.3.2")
            val reqOff = coordinator.pendingAutoPrompt.value as AppUpdateAutoPrompt.RequiredUpgradeDialog
            assertFalse(reqOff.supportsInAppDownload)
            eligibleFlow.value = true
            val reqOn = coordinator.pendingAutoPrompt.value as AppUpdateAutoPrompt.RequiredUpgradeDialog
            assertTrue(reqOn.supportsInAppDownload)
        }

    private class FakeVersionTransport(
        private val onGet: (String) -> ByteArray?,
        private val onHead: (String) -> HeadResourceResult? = { null },
    ) : WenkuTransport {
        override val isEndpointConfigured: Boolean = true
        override suspend fun postSealedAction(
            rawActionQuery: String,
            isIdempotentReadOnly: Boolean,
        ): RelayPostResult = RelayPostResult.NetworkFailure("unused")

        override suspend fun getBytes(url: String): ByteArray? = onGet(url)
        override suspend fun headResource(url: String): HeadResourceResult? = onHead(url)
        override fun clearSessionCookie() = Unit
    }

    private class FakePlatformBridge(
        private val dir: File,
    ) : DirectApkPlatformBridge {
        var canRequestInstalls: Boolean = true
        var restrictedByPolicy: Boolean = false
        var cachedVerifiedApk: VerifiedCachedApk? = null
        var verificationResult: ApkVerificationResult = ApkVerificationResult.Valid(114)
        var settingsLaunchCount: Int = 0
        var cleanupCalls: Int = 0
        var savedPendingMarker: PendingInstallMarker? = null
        val launchedInstallerFiles = mutableListOf<File>()

        override fun updatesDir(): File = dir
        override fun verifyDownloadedApk(
            apkFile: File,
            expectedVersionCode: Int,
            currentVersionCode: Int,
        ): ApkVerificationResult = verificationResult

        override fun findLatestVerifiedCachedApk(currentVersionCode: Int): VerifiedCachedApk? = cachedVerifiedApk
        override fun cleanupStaleArtifacts(currentVersionCode: Int, nowEpochMs: Long) {
            cleanupCalls++
        }

        override fun canRequestPackageInstalls(): Boolean = canRequestInstalls
        override fun isUnknownSourcesRestrictedByPolicy(): Boolean = restrictedByPolicy
        override fun launchInstallPermissionSettings(): Boolean {
            settingsLaunchCount++
            return true
        }

        override fun launchPackageInstaller(apkFile: File): Boolean {
            launchedInstallerFiles.add(apkFile)
            return true
        }

        override fun savePendingInstallMarker(versionCode: Int, requestedAtEpochMs: Long) {
            savedPendingMarker = PendingInstallMarker(versionCode, requestedAtEpochMs)
        }

        override fun consumeFreshPendingInstallMarker(nowEpochMs: Long, maxAgeMs: Long): PendingInstallMarker? {
            val marker = savedPendingMarker
            savedPendingMarker = null
            if (marker == null) return null
            val age = nowEpochMs - marker.requestedAtEpochMs
            return if (age in 0L..maxAgeMs) marker else null
        }

        override fun clearPendingInstallMarker() {
            savedPendingMarker = null
        }
    }

    private class FakeDirectUpdateRouteHelper(
        private val autoOptimizeEnabled: Boolean,
    ) : DirectUpdateRouteHelper {
        val mutableUiState = MutableStateFlow<AutoRoutingModeState>(AutoRoutingModeState.EnabledUsingDefault)
        override val routingUiState: StateFlow<AutoRoutingModeState> = mutableUiState.asStateFlow()
        var activeEdge: Boolean = false
        var awaitSettleCalls: Int = 0
        var bootstrapRecoveryCalls: Int = 0
        var onBootstrapRecovery: () -> Boolean = { false }

        override fun isAutoOptimizeEnabled(): Boolean = autoOptimizeEnabled
        override fun hasActiveEdgeRoute(): Boolean = activeEdge
        override suspend fun awaitEdgeRouteSettleIfComparing(maxWaitMs: Long) {
            awaitSettleCalls++
        }

        override suspend fun ensureRouteAfterDirectFailure(): Boolean {
            bootstrapRecoveryCalls++
            return onBootstrapRecovery()
        }
    }
}
