package org.mewx.wenku8.ui.update

import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.IntentSenderRequest
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mewx.wenku8.api.Wenku8API
import org.mewx.wenku8.data.local.preferences.Wenku8UserPreferences
import org.mewx.wenku8.data.remote.transport.RelayPostResult
import org.mewx.wenku8.data.remote.transport.WenkuTransport
import org.mewx.wenku8.data.repository.ServerNoticeAndUpdateRepository
import org.mewx.wenku8.data.update.AppUpdateAutoPrompt
import org.mewx.wenku8.data.update.AppUpdateCoordinator
import org.mewx.wenku8.data.update.AppUpdateUiState
import org.mewx.wenku8.data.update.DirectUpdateFailureReason
import org.mewx.wenku8.ui.navigation.AdaptiveMainScaffold
import org.mewx.wenku8.ui.navigation.DefaultHomeDestination
import org.mewx.wenku8.ui.navigation.MainScaffoldTestTags
import org.mewx.wenku8.ui.navigation.TopLevelDestination
import org.mewx.wenku8.ui.profile.AppUpdateCheckCard
import org.mewx.wenku8.ui.profile.ProfileAccountTestTags
import org.mewx.wenku8.ui.profile.ProfileStudioTestTags
import org.mewx.wenku8.ui.theme.Wenku8ExpressiveTheme
import org.mewx.wenku8.ui.theme.Wenku8ThemeMode
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.nio.charset.StandardCharsets
import java.nio.file.Files

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w412dp-h892dp")
class AppUpdateUiIntegrationTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun appUpdateCheckCardRendersAllStatesAndInvokesChannelActions() {
        var currentState by mutableStateOf<AppUpdateUiState>(AppUpdateUiState.Idle)
        var isPlayChannel by mutableStateOf(false)
        var checkClicks = 0
        var completeClicks = 0
        var playFallbackClicks = 0
        val openedUrls = mutableListOf<String>()

        composeRule.setContent {
            Wenku8ExpressiveTheme(themeMode = Wenku8ThemeMode.CLASSIC_BLUE) {
                AppUpdateCheckCard(
                    uiState = currentState,
                    onCheckForUpdate = { checkClicks++ },
                    onCompleteUpdate = { completeClicks++ },
                    isPlayStoreChannel = isPlayChannel,
                    onOpenDownloadUrl = { openedUrls.add(it) },
                    onOpenPlayStoreFallback = { playFallbackClicks++ },
                )
            }
        }

        // Idle -> displays version + channel subtitle (APK直装版 vs Google Play) and triggers check
        composeRule.onNodeWithText(
            "v${org.mewx.wenku8.BuildConfig.VERSION_NAME} (Build ${org.mewx.wenku8.BuildConfig.VERSION_CODE}) · APK直装版",
        ).assertIsDisplayed()
        isPlayChannel = true
        composeRule.waitForIdle()
        composeRule.onNodeWithText(
            "v${org.mewx.wenku8.BuildConfig.VERSION_NAME} (Build ${org.mewx.wenku8.BuildConfig.VERSION_CODE}) · Google Play",
        ).assertIsDisplayed()
        composeRule.onNodeWithTag(ProfileAccountTestTags.CHECK_UPDATE_BUTTON).performClick()
        assertEquals(1, checkClicks)

        // Checking -> button disabled
        currentState = AppUpdateUiState.Checking
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(ProfileAccountTestTags.CHECK_UPDATE_BUTTON).assertIsNotEnabled()

        // UpToDate -> shows build number
        currentState = AppUpdateUiState.UpToDate(101)
        composeRule.waitForIdle()
        composeRule.onNodeWithText("101", substring = true).assertIsDisplayed()

        // Direct UpdateAvailable -> opens release page URL
        currentState = AppUpdateUiState.UpdateAvailable(
            currentVersionCode = 101,
            targetVersionCode = 105,
            isPlayStoreManaged = false,
            downloadPageUrl = ServerNoticeAndUpdateRepository.BLOG_DOWNLOAD_URL,
        )
        composeRule.waitForIdle()
        composeRule.onNodeWithText("105", substring = true).assertIsDisplayed()
        composeRule.onNodeWithTag(ProfileAccountTestTags.CHECK_UPDATE_BUTTON).performClick()
        assertEquals(listOf(ServerNoticeAndUpdateRepository.BLOG_DOWNLOAD_URL), openedUrls)

        // Play UpdateAvailable -> triggers check/launch flow
        currentState = AppUpdateUiState.UpdateAvailable(
            currentVersionCode = 101,
            targetVersionCode = 106,
            isPlayStoreManaged = true,
            downloadPageUrl = null,
        )
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(ProfileAccountTestTags.CHECK_UPDATE_BUTTON).performClick()
        assertEquals(2, checkClicks)

        // Downloading -> displays progress bar and percentage
        currentState = AppUpdateUiState.Downloading(bytesDownloaded = 40L, totalBytes = 100L)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(ProfileAccountTestTags.UPDATE_DOWNLOAD_PROGRESS).assertIsDisplayed()
        composeRule.onNodeWithText("40%", substring = true).assertIsDisplayed()

        // ReadyToInstall -> restart button calls onCompleteUpdate
        currentState = AppUpdateUiState.ReadyToInstall
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(ProfileAccountTestTags.UPDATE_RESTART_INSTALL_BUTTON)
            .assertIsDisplayed()
            .performClick()
        assertEquals(1, completeClicks)

        // Failed with Play Store fallback -> shows Play Store fallback button
        currentState = AppUpdateUiState.Failed(canOpenPlayStoreFallback = true)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(ProfileAccountTestTags.UPDATE_PLAY_FALLBACK_BUTTON)
            .assertIsDisplayed()
            .performClick()
        assertEquals(1, playFallbackClicks)

        // Failed without Play Store fallback -> hides Play Store fallback button
        currentState = AppUpdateUiState.Failed(canOpenPlayStoreFallback = false)
        composeRule.waitForIdle()
        assertTrue(
            composeRule.onAllNodesWithTag(ProfileAccountTestTags.UPDATE_PLAY_FALLBACK_BUTTON)
                .fetchSemanticsNodes()
                .isEmpty(),
        )
    }

    @Test
    fun adaptiveMainScaffoldTriggersDirectColdStartDialogAndClearsProfileBadgeOnVisit() {
        val fakeCoordinator = FakeAppUpdateCoordinator(isPlayStoreChannel = false).apply {
            onCheck = { isUserInitiated ->
                if (!isUserInitiated) {
                    mutableUiState.value = AppUpdateUiState.UpdateAvailable(
                        currentVersionCode = 101,
                        targetVersionCode = 105,
                        isPlayStoreManaged = false,
                        downloadPageUrl = ServerNoticeAndUpdateRepository.BLOG_DOWNLOAD_URL,
                    )
                    mutableBadge.value = true
                    mutableAutoPrompt.value = AppUpdateAutoPrompt.DirectDownloadDialog(
                        currentVersionCode = 101,
                        targetVersionCode = 105,
                        downloadPageUrl = ServerNoticeAndUpdateRepository.BLOG_DOWNLOAD_URL,
                    )
                }
            }
        }
        val openedUrls = mutableListOf<String>()

        composeRule.setContent {
            Wenku8ExpressiveTheme(themeMode = Wenku8ThemeMode.CLASSIC_BLUE) {
                AdaptiveMainScaffold(
                    preferredHomeDestination = DefaultHomeDestination.LATEST,
                    isNetworkAvailableOnColdStart = true,
                    currentThemeMode = Wenku8ThemeMode.CLASSIC_BLUE,
                    onThemeModeSelected = {},
                    onDefaultHomeSelected = {},
                    appUpdateCoordinator = fakeCoordinator,
                    onOpenDirectUpdateUrl = { openedUrls.add(it) },
                )
            }
        }

        composeRule.waitForIdle()

        // Cold-start silent check ran once and surfaced the direct dialog
        assertEquals(listOf(false), fakeCoordinator.checkCalls)
        assertTrue(fakeCoordinator.showProfileUpdateBadge.value)
        composeRule.onNodeWithTag(ProfileAccountTestTags.UPDATE_AVAILABLE_DIALOG).assertIsDisplayed()

        // Tapping download opens the release page and suppresses auto-prompt for this version
        composeRule.onNodeWithText("前往下载页").performClick()
        composeRule.waitForIdle()
        assertEquals(listOf(ServerNoticeAndUpdateRepository.BLOG_DOWNLOAD_URL), openedUrls)
        assertEquals(listOf(true), fakeCoordinator.dismissCalls)
        assertTrue(
            composeRule.onAllNodesWithTag(ProfileAccountTestTags.UPDATE_AVAILABLE_DIALOG)
                .fetchSemanticsNodes()
                .isEmpty(),
        )

        // Badge remains visible on the Profile nav item until the user visits the Profile tab
        composeRule.onNodeWithTag(
            MainScaffoldTestTags.PROFILE_UPDATE_BADGE,
            useUnmergedTree = true,
        ).assertIsDisplayed()
        composeRule.onNodeWithTag(
            MainScaffoldTestTags.NAV_ITEM_PREFIX + TopLevelDestination.PROFILE.routeKey,
        ).performClick()
        composeRule.waitForIdle()

        assertTrue(fakeCoordinator.clearBadgeCalls >= 1)
        assertFalse(fakeCoordinator.showProfileUpdateBadge.value)
        assertTrue(
            composeRule.onAllNodesWithTag(
                MainScaffoldTestTags.PROFILE_UPDATE_BADGE,
                useUnmergedTree = true,
            ).fetchSemanticsNodes().isEmpty(),
        )
    }

    @Test
    fun adaptiveMainScaffoldLaunchesPlayFlexibleUpdateAndShowsGlobalReadyToInstallSnackbar() {
        val fakeCoordinator = FakeAppUpdateCoordinator(isPlayStoreChannel = true).apply {
            onCheck = { isUserInitiated ->
                if (!isUserInitiated) {
                    mutableUiState.value = AppUpdateUiState.UpdateAvailable(
                        currentVersionCode = 101,
                        targetVersionCode = 110,
                        isPlayStoreManaged = true,
                    )
                    mutableBadge.value = true
                    mutableAutoPrompt.value = AppUpdateAutoPrompt.PlayStoreFlexible(110)
                }
            }
        }
        var launchFlexibleCount = 0

        composeRule.setContent {
            Wenku8ExpressiveTheme(themeMode = Wenku8ThemeMode.CLASSIC_BLUE) {
                AdaptiveMainScaffold(
                    preferredHomeDestination = DefaultHomeDestination.LATEST,
                    isNetworkAvailableOnColdStart = true,
                    currentThemeMode = Wenku8ThemeMode.CLASSIC_BLUE,
                    onThemeModeSelected = {},
                    onDefaultHomeSelected = {},
                    appUpdateCoordinator = fakeCoordinator,
                    onLaunchPlayFlexibleUpdate = {
                        launchFlexibleCount++
                        fakeCoordinator.mutableAutoPrompt.value = null
                        true
                    },
                )
            }
        }

        composeRule.waitForIdle()
        assertEquals(1, launchFlexibleCount)

        // Background download finishes -> global Snackbar prompts user to restart & install
        fakeCoordinator.mutableUiState.value = AppUpdateUiState.ReadyToInstall
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithTag(MainScaffoldTestTags.UPDATE_READY_SNACKBAR)
                .fetchSemanticsNodes()
                .isNotEmpty()
        }
        composeRule.onNodeWithText("重启安装").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        assertEquals(1, fakeCoordinator.completeUpdateCalls)
    }

    @Test
    fun adaptiveMainScaffoldSuppressesAutoPromptDuringPendingExternalDeepLinkLaunch() {
        val fakeCoordinator = FakeAppUpdateCoordinator(isPlayStoreChannel = true).apply {
            mutableAutoPrompt.value = AppUpdateAutoPrompt.PlayStoreFlexible(112)
        }
        var launchFlexibleCount = 0

        composeRule.setContent {
            Wenku8ExpressiveTheme(themeMode = Wenku8ThemeMode.CLASSIC_BLUE) {
                AdaptiveMainScaffold(
                    preferredHomeDestination = DefaultHomeDestination.LATEST,
                    isNetworkAvailableOnColdStart = false,
                    currentThemeMode = Wenku8ThemeMode.CLASSIC_BLUE,
                    onThemeModeSelected = {},
                    onDefaultHomeSelected = {},
                    externalOpenNovelAid = 2541,
                    appUpdateCoordinator = fakeCoordinator,
                    onLaunchPlayFlexibleUpdate = {
                        launchFlexibleCount++
                        true
                    },
                )
            }
        }

        composeRule.waitForIdle()
        assertEquals(0, launchFlexibleCount)
    }

    @Test
    fun directFlavorSupportsInAppDownloadDialogProgressCancelReadySnackbarAndPermissionDialog() {
        val fakeCoordinator = FakeAppUpdateCoordinator(isPlayStoreChannel = false).apply {
            onCheck = { isUserInitiated ->
                if (!isUserInitiated) {
                    mutableUiState.value = AppUpdateUiState.UpdateAvailable(
                        currentVersionCode = 112,
                        targetVersionCode = 113,
                        isPlayStoreManaged = false,
                        downloadPageUrl = ServerNoticeAndUpdateRepository.BLOG_DOWNLOAD_URL,
                        versionName = "2.2.3",
                        sizeBytes = 12L * 1024L * 1024L,
                        releaseNotesSc = "新增应用内直接更新体验",
                        supportsInAppDownload = true,
                    )
                    mutableBadge.value = true
                    mutableAutoPrompt.value = AppUpdateAutoPrompt.DirectDownloadDialog(
                        currentVersionCode = 112,
                        targetVersionCode = 113,
                        downloadPageUrl = ServerNoticeAndUpdateRepository.BLOG_DOWNLOAD_URL,
                        versionName = "2.2.3",
                        sizeBytes = 12L * 1024L * 1024L,
                        releaseNotesSc = "新增应用内直接更新体验",
                        supportsInAppDownload = true,
                    )
                }
            }
        }
        val openedUrls = mutableListOf<String>()

        composeRule.setContent {
            Wenku8ExpressiveTheme(themeMode = Wenku8ThemeMode.CLASSIC_BLUE) {
                AdaptiveMainScaffold(
                    preferredHomeDestination = DefaultHomeDestination.LATEST,
                    isNetworkAvailableOnColdStart = true,
                    currentThemeMode = Wenku8ThemeMode.CLASSIC_BLUE,
                    onThemeModeSelected = {},
                    onDefaultHomeSelected = {},
                    appUpdateCoordinator = fakeCoordinator,
                    onOpenDirectUpdateUrl = { openedUrls.add(it) },
                )
            }
        }

        composeRule.waitForIdle()

        // 1. In-app update dialog renders version name, 12.0 MB size, release notes, and "立即更新"
        composeRule.onNodeWithTag(ProfileAccountTestTags.UPDATE_AVAILABLE_DIALOG).assertIsDisplayed()
        composeRule.onNodeWithText("12.0 MB", substring = true).assertIsDisplayed()
        composeRule.onNodeWithText("新增应用内直接更新体验", substring = true).assertIsDisplayed()
        composeRule.onNodeWithText("立即更新").performClick()
        composeRule.waitForIdle()
        assertEquals(1, fakeCoordinator.startDirectDownloadCalls)
        assertTrue(openedUrls.isEmpty())

        // 2. Download completes -> direct-flavor Snackbar prompts "立即安装"
        fakeCoordinator.mutableUiState.value = AppUpdateUiState.ReadyToInstall
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithTag(MainScaffoldTestTags.UPDATE_READY_SNACKBAR)
                .fetchSemanticsNodes()
                .isNotEmpty()
        }
        composeRule.onNodeWithText("立即安装").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        assertEquals(1, fakeCoordinator.completeUpdateCalls)

        // 3. Missing Android 8+ install permission -> shows guidance dialog and opens Settings
        fakeCoordinator.mutableAutoPrompt.value = AppUpdateAutoPrompt.InstallPermissionRequired(
            restrictedByDevicePolicy = false,
            fallbackDownloadPageUrl = ServerNoticeAndUpdateRepository.BLOG_DOWNLOAD_URL,
            targetVersionCode = 113,
        )
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(ProfileAccountTestTags.UPDATE_INSTALL_PERMISSION_DIALOG).assertIsDisplayed()
        composeRule.onNodeWithTag(ProfileAccountTestTags.UPDATE_INSTALL_PERMISSION_CONFIRM_BUTTON).performClick()
        composeRule.waitForIdle()
        assertEquals(1, fakeCoordinator.openPermissionSettingsCalls)

        // 4. Device-policy restricted -> offers browser fallback button
        fakeCoordinator.mutableAutoPrompt.value = AppUpdateAutoPrompt.InstallPermissionRequired(
            restrictedByDevicePolicy = true,
            fallbackDownloadPageUrl = ServerNoticeAndUpdateRepository.BLOG_DOWNLOAD_URL,
            targetVersionCode = 113,
        )
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(ProfileAccountTestTags.UPDATE_INSTALL_PERMISSION_CONFIRM_BUTTON).performClick()
        composeRule.waitForIdle()
        assertEquals(listOf(ServerNoticeAndUpdateRepository.BLOG_DOWNLOAD_URL), openedUrls)
    }

    @Test
    fun appUpdateCheckCardSupportsDirectDownloadCancelAndTypedFailureFallback() {
        var currentState by mutableStateOf<AppUpdateUiState>(
            AppUpdateUiState.UpdateAvailable(
                currentVersionCode = 112,
                targetVersionCode = 113,
                isPlayStoreManaged = false,
                downloadPageUrl = ServerNoticeAndUpdateRepository.BLOG_DOWNLOAD_URL,
                versionName = "2.2.3",
                supportsInAppDownload = true,
            ),
        )
        var startDirectCalls = 0
        var cancelCalls = 0
        val fallbackUrls = mutableListOf<String>()

        composeRule.setContent {
            Wenku8ExpressiveTheme(themeMode = Wenku8ThemeMode.CLASSIC_BLUE) {
                AppUpdateCheckCard(
                    uiState = currentState,
                    onCheckForUpdate = {},
                    onCompleteUpdate = {},
                    isPlayStoreChannel = false,
                    onStartDirectUpdateDownload = { startDirectCalls++ },
                    onCancelUpdateDownload = { cancelCalls++ },
                    onOpenDownloadUrl = { fallbackUrls.add(it) },
                )
            }
        }

        // Direct in-app UpdateAvailable -> "立即更新"
        composeRule.onNodeWithText("v2.2.3", substring = true).assertIsDisplayed()
        composeRule.onNodeWithTag(ProfileAccountTestTags.CHECK_UPDATE_BUTTON).performClick()
        assertEquals(1, startDirectCalls)

        // Downloading -> displays MB progress and cancel button
        currentState = AppUpdateUiState.Downloading(
            bytesDownloaded = 6L * 1024L * 1024L,
            totalBytes = 12L * 1024L * 1024L,
        )
        composeRule.waitForIdle()
        composeRule.onNodeWithText("50%", substring = true).assertIsDisplayed()
        composeRule.onNodeWithText("6.0 MB", substring = true).assertIsDisplayed()
        composeRule.onNodeWithTag(ProfileAccountTestTags.UPDATE_CANCEL_DOWNLOAD_BUTTON).performClick()
        assertEquals(1, cancelCalls)

        // Failed with typed reason + release-page fallback
        currentState = AppUpdateUiState.Failed(
            canOpenPlayStoreFallback = false,
            fallbackDownloadPageUrl = ServerNoticeAndUpdateRepository.BLOG_DOWNLOAD_URL,
            failureReason = DirectUpdateFailureReason.BINARY_UNAVAILABLE,
        )
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(ProfileAccountTestTags.UPDATE_DIRECT_FALLBACK_BUTTON)
            .assertIsDisplayed()
            .performClick()
        assertEquals(listOf(ServerNoticeAndUpdateRepository.BLOG_DOWNLOAD_URL), fallbackUrls)
    }

    @Test
    fun adaptiveMainScaffoldShowsBadgeForUnreadNoticeAndAutoExpandsOnFirstProfileVisit() {
        val tempRoot = Files.createTempDirectory("wenku8_notice_badge_test").toFile()
        val longNoticeHtml = (1..8).joinToString("<br/>") { line ->
            "第 $line 行新公告：轻小说文库 1.x 旧版本 API 将于 2027 年 1 月 15 日结束服务。"
        }
        val noticeRepo = ServerNoticeAndUpdateRepository(
            transport = FakeNoticeOnlyTransport(longNoticeHtml),
            assetRootsProvider = { listOf(tempRoot) },
        )
        val loadedNotice = runBlocking {
            noticeRepo.loadAndRefreshNotice(Wenku8API.AppLanguage.SC)
        }!!
        var prefs by mutableStateOf(Wenku8UserPreferences(lastSeenNoticeHash = ""))
        val markedSeenHashes = mutableListOf<String>()

        composeRule.setContent {
            Box(modifier = Modifier.size(width = 412.dp, height = 892.dp)) {
                Wenku8ExpressiveTheme(themeMode = Wenku8ThemeMode.CLASSIC_BLUE) {
                    AdaptiveMainScaffold(
                        preferredHomeDestination = DefaultHomeDestination.LATEST,
                        isNetworkAvailableOnColdStart = true,
                        currentThemeMode = Wenku8ThemeMode.CLASSIC_BLUE,
                        onThemeModeSelected = {},
                        onDefaultHomeSelected = {},
                        userPreferences = prefs,
                        serverNoticeAndUpdateRepository = noticeRepo,
                        onMarkNoticeSeen = { hash ->
                            markedSeenHashes.add(hash)
                            prefs = prefs.copy(lastSeenNoticeHash = hash)
                        },
                    )
                }
            }
        }
        composeRule.waitForIdle()

        // Unread notice lights up the red dot on the Profile tab while on Latest tab
        composeRule.onNodeWithTag(
            MainScaffoldTestTags.PROFILE_UPDATE_BADGE,
            useUnmergedTree = true,
        ).assertIsDisplayed()

        // Tap Profile tab -> tab dot clears immediately, persisted hash recorded,
        // and the notice card displays its own red dot + starts expanded on this first visit
        composeRule.onNodeWithTag(
            MainScaffoldTestTags.NAV_ITEM_PREFIX + TopLevelDestination.PROFILE.routeKey,
        ).performClick()
        composeRule.waitForIdle()

        assertEquals(listOf(loadedNotice.contentHash), markedSeenHashes)
        assertTrue(
            composeRule.onAllNodesWithTag(
                MainScaffoldTestTags.PROFILE_UPDATE_BADGE,
                useUnmergedTree = true,
            ).fetchSemanticsNodes().isEmpty(),
        )
        composeRule.onNodeWithTag(
            ProfileAccountTestTags.SERVER_NOTICE_BADGE,
            useUnmergedTree = true,
        ).assertIsDisplayed()
        composeRule.onNodeWithText("收起").assertIsDisplayed()

        // Leaving Profile tab and coming back -> notice dot gone and defaults back to collapsed
        composeRule.onNodeWithTag(
            MainScaffoldTestTags.NAV_ITEM_PREFIX + TopLevelDestination.LATEST.routeKey,
        ).performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(
            MainScaffoldTestTags.NAV_ITEM_PREFIX + TopLevelDestination.PROFILE.routeKey,
        ).performClick()
        composeRule.waitForIdle()

        assertTrue(
            composeRule.onAllNodesWithTag(
                ProfileAccountTestTags.SERVER_NOTICE_BADGE,
                useUnmergedTree = true,
            ).fetchSemanticsNodes().isEmpty(),
        )
        composeRule.onNodeWithText("展开全文").assertIsDisplayed()
        tempRoot.deleteRecursively()
    }

    @Test
    fun adaptiveMainScaffoldShowsUpdateBadgeAndAutoExpandsNotesOnFirstProfileVisit() {
        val fakeCoordinator = FakeAppUpdateCoordinator(isPlayStoreChannel = false).apply {
            mutableUiState.value = AppUpdateUiState.UpdateAvailable(
                currentVersionCode = 115,
                targetVersionCode = 116,
                isPlayStoreManaged = false,
                downloadPageUrl = ServerNoticeAndUpdateRepository.BLOG_DOWNLOAD_URL,
                versionName = "2.3.3",
                releaseNotesSc = "1. 新增公告与版本更新红点提示\n2. 首次进入我的页面自动展开说明",
                supportsInAppDownload = true,
            )
            mutableBadge.value = true
        }

        composeRule.setContent {
            Box(modifier = Modifier.size(width = 412.dp, height = 892.dp)) {
                Wenku8ExpressiveTheme(themeMode = Wenku8ThemeMode.CLASSIC_BLUE) {
                    AdaptiveMainScaffold(
                        preferredHomeDestination = DefaultHomeDestination.LATEST,
                        isNetworkAvailableOnColdStart = false,
                        currentThemeMode = Wenku8ThemeMode.CLASSIC_BLUE,
                        onThemeModeSelected = {},
                        onDefaultHomeSelected = {},
                        appUpdateCoordinator = fakeCoordinator,
                    )
                }
            }
        }
        composeRule.waitForIdle()

        val profileListTag =
            MainScaffoldTestTags.DESTINATION_SCREEN_PREFIX + TopLevelDestination.PROFILE.routeKey

        // Profile tab shows update badge while on Latest tab
        composeRule.onNodeWithTag(
            MainScaffoldTestTags.PROFILE_UPDATE_BADGE,
            useUnmergedTree = true,
        ).assertIsDisplayed()

        // First visit to Profile tab clears tab badge, shows update entry badge, and auto-expands release notes
        composeRule.onNodeWithTag(
            MainScaffoldTestTags.NAV_ITEM_PREFIX + TopLevelDestination.PROFILE.routeKey,
        ).performClick()
        composeRule.waitForIdle()

        assertTrue(fakeCoordinator.clearBadgeCalls >= 1)
        assertTrue(
            composeRule.onAllNodesWithTag(
                MainScaffoldTestTags.PROFILE_UPDATE_BADGE,
                useUnmergedTree = true,
            ).fetchSemanticsNodes().isEmpty(),
        )
        composeRule.onNodeWithTag(profileListTag)
            .performScrollToNode(hasTestTag(ProfileAccountTestTags.UPDATE_NOTES_TOGGLE))
        composeRule.waitForIdle()

        composeRule.onNodeWithTag(
            ProfileAccountTestTags.UPDATE_ENTRY_BADGE,
            useUnmergedTree = true,
        ).assertIsDisplayed()
        composeRule.onNodeWithTag(
            ProfileAccountTestTags.UPDATE_NOTES_BODY,
            useUnmergedTree = true,
        ).assertIsDisplayed()
        composeRule.onNodeWithText(
            "新增公告与版本更新红点提示",
            substring = true,
            useUnmergedTree = true,
        ).assertIsDisplayed()
        composeRule.onNodeWithText("收起更新说明").assertIsDisplayed()

        // Second visit to Profile tab hides update entry badge and starts release notes collapsed
        composeRule.onNodeWithTag(
            MainScaffoldTestTags.NAV_ITEM_PREFIX + TopLevelDestination.LATEST.routeKey,
        ).performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(
            MainScaffoldTestTags.NAV_ITEM_PREFIX + TopLevelDestination.PROFILE.routeKey,
        ).performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag(profileListTag)
            .performScrollToNode(hasTestTag(ProfileAccountTestTags.UPDATE_NOTES_TOGGLE))
        composeRule.waitForIdle()

        assertTrue(
            composeRule.onAllNodesWithTag(
                ProfileAccountTestTags.UPDATE_ENTRY_BADGE,
                useUnmergedTree = true,
            ).fetchSemanticsNodes().isEmpty(),
        )
        assertTrue(
            composeRule.onAllNodesWithTag(
                ProfileAccountTestTags.UPDATE_NOTES_BODY,
                useUnmergedTree = true,
            ).fetchSemanticsNodes().isEmpty(),
        )
        composeRule.onNodeWithText("查看更新说明").assertIsDisplayed()
        composeRule.onNodeWithTag(ProfileAccountTestTags.UPDATE_NOTES_TOGGLE).performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(
            ProfileAccountTestTags.UPDATE_NOTES_BODY,
            useUnmergedTree = true,
        ).assertIsDisplayed()
    }

    private class FakeNoticeOnlyTransport(
        private val noticeHtml: String,
    ) : WenkuTransport {
        override val isEndpointConfigured: Boolean = true

        override suspend fun postSealedAction(
            rawActionQuery: String,
            isIdempotentReadOnly: Boolean,
        ): RelayPostResult = RelayPostResult.NetworkFailure("unused")

        override suspend fun getBytes(url: String): ByteArray? = when (url) {
            ServerNoticeAndUpdateRepository.NOTICE_URL_SC_PRIMARY,
            ServerNoticeAndUpdateRepository.NOTICE_URL_SC,
            ServerNoticeAndUpdateRepository.NOTICE_URL_TC_PRIMARY,
            ServerNoticeAndUpdateRepository.NOTICE_URL_TC,
            -> noticeHtml.toByteArray(StandardCharsets.UTF_8)
            else -> null
        }

        override fun clearSessionCookie() = Unit
    }

    private class FakeAppUpdateCoordinator(
        override val isPlayStoreChannel: Boolean,
    ) : AppUpdateCoordinator {
        val mutableUiState = MutableStateFlow<AppUpdateUiState>(AppUpdateUiState.Idle)
        val mutableAutoPrompt = MutableStateFlow<AppUpdateAutoPrompt?>(null)
        val mutableBadge = MutableStateFlow(false)

        override val uiState: StateFlow<AppUpdateUiState> = mutableUiState.asStateFlow()
        override val pendingAutoPrompt: StateFlow<AppUpdateAutoPrompt?> = mutableAutoPrompt.asStateFlow()
        override val showProfileUpdateBadge: StateFlow<Boolean> = mutableBadge.asStateFlow()

        var onCheck: suspend (Boolean) -> Unit = {}
        val checkCalls = mutableListOf<Boolean>()
        val dismissCalls = mutableListOf<Boolean>()
        var clearBadgeCalls = 0
        var completeUpdateCalls = 0
        var startDirectDownloadCalls = 0
        var cancelDownloadCalls = 0
        var openPermissionSettingsCalls = 0

        override suspend fun checkForUpdate(isUserInitiated: Boolean) {
            checkCalls.add(isUserInitiated)
            onCheck(isUserInitiated)
        }

        override suspend fun onHostResumed() = Unit

        override fun startFlexibleUpdate(launcher: ActivityResultLauncher<IntentSenderRequest>): Boolean = true

        override fun startDirectUpdateDownload(): Boolean {
            startDirectDownloadCalls++
            return true
        }

        override fun cancelUpdateDownload() {
            cancelDownloadCalls++
        }

        override fun openInstallPermissionSettings(): Boolean {
            openPermissionSettingsCalls++
            mutableAutoPrompt.value = null
            return true
        }

        override suspend fun onUpdateFlowResult(resultCode: Int) = Unit

        override fun completeUpdate() {
            completeUpdateCalls++
        }

        override suspend fun dismissAutoPrompt(suppressForThisVersion: Boolean) {
            dismissCalls.add(suppressForThisVersion)
            mutableAutoPrompt.value = null
        }

        override fun clearProfileUpdateBadge() {
            clearBadgeCalls++
            mutableBadge.value = false
        }

        override fun dispose() = Unit
    }
}
