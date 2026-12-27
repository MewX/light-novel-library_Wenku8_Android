package org.mewx.wenku8.ui.profile

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mewx.wenku8.data.donor.DonorEntitlementState
import org.mewx.wenku8.data.donor.DonorEntryMode
import org.mewx.wenku8.data.donor.RenewLeaseOutcome
import org.mewx.wenku8.data.donor.RequestOtpOutcome
import org.mewx.wenku8.data.donor.VerifyOtpOutcome
import org.mewx.wenku8.data.local.preferences.DonorBadgeNotificationMode
import org.mewx.wenku8.data.remote.parser.ParsedUserInfo
import org.mewx.wenku8.data.repository.AccountSessionState
import org.mewx.wenku8.data.repository.DailySignOutcome
import org.mewx.wenku8.ui.theme.Wenku8ExpressiveTheme
import org.mewx.wenku8.ui.theme.Wenku8ThemeMode
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w412dp-h892dp")
class DonorComponentsAndEntryTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun sampleVerified(serverCount: Int = 10) = DonorEntitlementState.Verified(
        donorId = 34L,
        maskedEmail = "i***@mewx.org",
        serverCount = serverCount,
        activeDevices = 2,
        maxDevices = 7,
        issuedAtMs = 1_000L,
        expiresAtMs = 999_999_999L,
        lastSyncedAtMs = 2_000L,
    )

    @Test
    fun `DonorHonorCard renders base-3 emblems, toggleable hide-ads switch, refresh, and logout`() {
        var hideAds by mutableStateOf(true)
        var loggedOut = false

        composeRule.setContent {
            Wenku8ExpressiveTheme(themeMode = Wenku8ThemeMode.CLASSIC_BLUE) {
                DonorHonorCard(
                    state = sampleVerified(serverCount = 10),
                    hideAdsEnabled = hideAds,
                    entryMode = DonorEntryMode.VISIBLE,
                    onHideAdsChanged = { hideAds = it },
                    onRefreshLease = { RenewLeaseOutcome.Refreshed(sampleVerified(10)) },
                    onLogoutConfirmed = { loggedOut = true },
                )
            }
        }

        composeRule.onNodeWithTag(DonorProfileTestTags.HONOR_CARD).assertIsDisplayed()
        composeRule.onNodeWithTag(DonorProfileTestTags.PASS_SERIAL_TEXT).assertTextContains("NO. 0034")
        composeRule.onNodeWithTag(DonorProfileTestTags.SERVER_COUNT_TEXT).assertTextContains("10", substring = true)
        composeRule.onNodeWithContentDescription("1 个太阳 1 颗星星").assertIsDisplayed()
        composeRule.onNodeWithTag(DonorProfileTestTags.HIDE_ADS_SWITCH).assertIsOn()

        // Toggle hide ads off without losing donor card
        composeRule.onNodeWithTag(DonorProfileTestTags.HIDE_ADS_SWITCH).performClick()
        assertFalse(hideAds)
        composeRule.onNodeWithTag(DonorProfileTestTags.HIDE_ADS_SWITCH).assertIsOff()

        // Refresh shows inline confirmation
        composeRule.onNodeWithTag(DonorProfileTestTags.REFRESH_BUTTON).performClick()
        composeRule.onNodeWithTag(DonorProfileTestTags.REFRESH_FEEDBACK_TEXT).assertIsDisplayed()

        // Logout asks confirmation first
        composeRule.onNodeWithTag(DonorProfileTestTags.LOGOUT_BUTTON).performClick()
        composeRule.onNodeWithTag(DonorProfileTestTags.LOGOUT_CONFIRM_BUTTON).performClick()
        assertTrue(loggedOut)
    }

    @Test
    fun `DonorHonorCard collapses to compact strip and expands back on tap`() {
        var collapsed by mutableStateOf(false)

        composeRule.setContent {
            Wenku8ExpressiveTheme(themeMode = Wenku8ThemeMode.CLASSIC_BLUE) {
                DonorHonorCard(
                    state = sampleVerified(serverCount = 10),
                    hideAdsEnabled = true,
                    entryMode = DonorEntryMode.VISIBLE,
                    isCollapsed = collapsed,
                    onCollapsedChanged = { collapsed = it },
                    onHideAdsChanged = {},
                    onRefreshLease = { RenewLeaseOutcome.SkippedNotDue },
                    onLogoutConfirmed = {},
                )
            }
        }

        // Expanded by default
        composeRule.onNodeWithTag(DonorProfileTestTags.HIDE_ADS_SWITCH).assertIsDisplayed()
        assertEquals(0, composeRule.onAllNodesWithTag(DonorProfileTestTags.HONOR_CARD_COLLAPSED_STRIP).fetchSemanticsNodes().size)

        // Tap collapse button -> compact collector strip with serial & emblems, controls hidden
        composeRule.onNodeWithTag(DonorProfileTestTags.HONOR_CARD_COLLAPSE_TOGGLE).performClick()
        assertTrue(collapsed)
        composeRule.onNodeWithTag(DonorProfileTestTags.HONOR_CARD_COLLAPSED_STRIP, useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag(DonorProfileTestTags.PASS_SERIAL_TEXT, useUnmergedTree = true).assertTextContains("NO. 0034")
        composeRule.onNodeWithTag(DonorProfileTestTags.SERVER_COUNT_TEXT, useUnmergedTree = true).assertTextContains("10", substring = true)
        composeRule.onNodeWithContentDescription("1 个太阳 1 颗星星", useUnmergedTree = true).assertIsDisplayed()
        assertEquals(0, composeRule.onAllNodesWithTag(DonorProfileTestTags.HIDE_ADS_SWITCH).fetchSemanticsNodes().size)

        // Tap collapsed strip -> expands back to full collector pass
        composeRule.onNodeWithTag(DonorProfileTestTags.HONOR_CARD).performClick()
        assertFalse(collapsed)
        composeRule.onNodeWithTag(DonorProfileTestTags.HIDE_ADS_SWITCH).assertIsDisplayed()
    }

    @Test
    fun `DonorRankEmblemRow renders cleanly in E-Ink mode and collapses large crown counts`() {
        composeRule.setContent {
            Wenku8ExpressiveTheme(themeMode = Wenku8ThemeMode.E_INK, einkModeOverride = true) {
                DonorRankEmblemRow(serverCount = 27 * 6 + 3)
            }
        }
        composeRule.onNodeWithText("×6").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("6 顶皇冠 1 个月亮").assertIsDisplayed()
    }

    @Test
    fun `DonorHonorCard renders all four tier palettes and E-Ink bookplate mode cleanly`() {
        var serverCount by mutableStateOf(1)
        var eink by mutableStateOf(false)

        composeRule.setContent {
            Wenku8ExpressiveTheme(
                themeMode = if (eink) Wenku8ThemeMode.E_INK else Wenku8ThemeMode.CLASSIC_BLUE,
                einkModeOverride = eink,
            ) {
                DonorHonorCard(
                    state = sampleVerified(serverCount = serverCount),
                    hideAdsEnabled = true,
                    entryMode = DonorEntryMode.VISIBLE,
                    onHideAdsChanged = {},
                    onRefreshLease = { RenewLeaseOutcome.SkippedNotDue },
                    onLogoutConfirmed = {},
                )
            }
        }

        // Star (1) -> Moon (3) -> Sun (9) -> Crown (27) -> E-Ink Bookplate (40)
        composeRule.onNodeWithContentDescription("1 颗星星").assertIsDisplayed()
        serverCount = 3
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription("1 个月亮").assertIsDisplayed()
        serverCount = 9
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription("1 个太阳").assertIsDisplayed()
        serverCount = 27
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription("1 顶皇冠").assertIsDisplayed()
        eink = true
        serverCount = 40
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription("1 顶皇冠 1 个太阳 1 个月亮 1 颗星星").assertIsDisplayed()
    }

    @Test
    fun `DonorSupportSegmentedRow shows verify-only entry in direct modes and hides in Play or disabled`() {
        var mode by mutableStateOf(DonorEntryMode.VISIBLE)
        var verifyClicked = 0

        composeRule.setContent {
            Wenku8ExpressiveTheme {
                DonorSupportSegmentedRow(
                    index = 0,
                    count = 3,
                    entryMode = mode,
                    onOpenVerificationSheet = { verifyClicked++ },
                )
            }
        }

        // VISIBLE: row and single verify button exist (no external sponsorship link)
        composeRule.onNodeWithTag(DonorProfileTestTags.INVITE_CARD).assertIsDisplayed()
        composeRule.onNodeWithTag(DonorProfileTestTags.OPEN_VERIFICATION_BUTTON, useUnmergedTree = true).performClick()
        assertEquals(1, verifyClicked)

        // NEUTRAL_VISIBLE: row and verify button exist with neutral copy
        mode = DonorEntryMode.NEUTRAL_VISIBLE
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(DonorProfileTestTags.OPEN_VERIFICATION_BUTTON, useUnmergedTree = true).assertIsDisplayed()

        // HIDDEN_GESTURE & DISABLED: entire row absent
        mode = DonorEntryMode.HIDDEN_GESTURE
        composeRule.waitForIdle()
        assertEquals(0, composeRule.onAllNodesWithTag(DonorProfileTestTags.INVITE_CARD).fetchSemanticsNodes().size)

        mode = DonorEntryMode.DISABLED
        composeRule.waitForIdle()
        assertEquals(0, composeRule.onAllNodesWithTag(DonorProfileTestTags.INVITE_CARD).fetchSemanticsNodes().size)
    }

    @Test
    fun `ProfileAboutWenkuDialog preserves 5-tap version easter egg and triggers 7-tap channel gesture only in HIDDEN_GESTURE`() {
        var dismissedCount = 0
        var hiddenTriggered = 0
        var fakeElapsedMs = 1_000L

        composeRule.setContent {
            Wenku8ExpressiveTheme {
                ProfileAboutWenkuDialog(
                    onDismiss = { dismissedCount++ },
                    donorEntryMode = DonorEntryMode.HIDDEN_GESTURE,
                    onTriggerHiddenDonorVerification = { hiddenTriggered++ },
                    elapsedRealtimeMs = { fakeElapsedMs },
                )
            }
        }

        // 5-tap version easter egg still works untouched
        repeat(5) {
            composeRule.onNodeWithTag(ProfileStudioTestTags.ABOUT_VERSION_TAP_TARGET).performClick()
        }
        composeRule.onNodeWithTag(ProfileStudioTestTags.ABOUT_EASTER_EGG_TEXT).assertIsDisplayed()

        // 4 rapid taps then a >1500ms pause resets the counter -> 3 more taps should NOT trigger
        repeat(4) {
            fakeElapsedMs += 200L
            composeRule.onNodeWithTag(ProfileStudioTestTags.ABOUT_CHANNEL_TEXT).performClick()
        }
        fakeElapsedMs += 2_000L
        repeat(3) {
            fakeElapsedMs += 200L
            composeRule.onNodeWithTag(ProfileStudioTestTags.ABOUT_CHANNEL_TEXT).performClick()
        }
        assertEquals(0, hiddenTriggered)

        // 4 more rapid taps (reaching 7 total after reset) triggers verification and closes About
        repeat(4) {
            fakeElapsedMs += 200L
            composeRule.onNodeWithTag(ProfileStudioTestTags.ABOUT_CHANNEL_TEXT).performClick()
        }
        assertEquals(1, hiddenTriggered)
        assertEquals(1, dismissedCount)
    }

    @Test
    fun `ProfileAboutWenkuDialog ignores 7-tap channel gesture once already verified and re-enables after sign-out`() {
        var dismissedCount = 0
        var hiddenTriggered = 0
        var fakeElapsedMs = 1_000L
        var isVerified by mutableStateOf(true)

        composeRule.setContent {
            Wenku8ExpressiveTheme {
                ProfileAboutWenkuDialog(
                    onDismiss = { dismissedCount++ },
                    donorEntryMode = DonorEntryMode.HIDDEN_GESTURE,
                    isDonorVerified = isVerified,
                    onTriggerHiddenDonorVerification = { hiddenTriggered++ },
                    elapsedRealtimeMs = { fakeElapsedMs },
                )
            }
        }

        // Already verified -> 7+ rapid taps do nothing (no dismissal, no trigger)
        repeat(8) {
            fakeElapsedMs += 150L
            composeRule.onNodeWithTag(ProfileStudioTestTags.ABOUT_CHANNEL_TEXT).performClick()
        }
        assertEquals(0, hiddenTriggered)
        assertEquals(0, dismissedCount)

        // After signing out (isVerified = false), 7 rapid taps work again
        isVerified = false
        composeRule.waitForIdle()
        repeat(7) {
            fakeElapsedMs += 150L
            composeRule.onNodeWithTag(ProfileStudioTestTags.ABOUT_CHANNEL_TEXT).performClick()
        }
        assertEquals(1, hiddenTriggered)
        assertEquals(1, dismissedCount)
    }

    @Test
    fun `DonorHonorCard renders neutral guardian copy in HIDDEN_GESTURE mode without sponsor wording`() {
        var hideAds by mutableStateOf(true)

        composeRule.setContent {
            Wenku8ExpressiveTheme(themeMode = Wenku8ThemeMode.CLASSIC_BLUE) {
                DonorHonorCard(
                    state = sampleVerified(serverCount = 10),
                    hideAdsEnabled = hideAds,
                    entryMode = DonorEntryMode.HIDDEN_GESTURE,
                    onHideAdsChanged = { hideAds = it },
                    onRefreshLease = { RenewLeaseOutcome.SkippedNotDue },
                    onLogoutConfirmed = {},
                )
            }
        }

        composeRule.onNodeWithText("WENKU8 · GUARDIAN").assertIsDisplayed()
        composeRule.onNodeWithTag(DonorProfileTestTags.SERVER_COUNT_TEXT).assertTextContains("服务器守护 · 10 台 Server")
        composeRule.onNodeWithText("已隐藏底部支持横幅，享受纯净阅读").assertIsDisplayed()
        composeRule.onNodeWithText("感谢持续支持，后续还将陆续解锁更多守护者专属体验。").assertIsDisplayed()

        // Toggle switch off shows guardian neutral off-state description
        composeRule.onNodeWithTag(DonorProfileTestTags.HIDE_ADS_SWITCH).performClick()
        composeRule.onNodeWithText("当前保持默认横幅展示，守护者身份保持有效").assertIsDisplayed()

        // Logout dialog uses neutral guardian title instead of sponsor wording
        composeRule.onNodeWithTag(DonorProfileTestTags.LOGOUT_BUTTON).performClick()
        composeRule.onNodeWithText("退出本机守护者认证？").assertIsDisplayed()
    }

    @Test
    fun `DonorOtpVerificationSheet completes two-step verification and isolates neutral copy`() {
        var activatedState: VerifyOtpOutcome.Activated? = null
        var capturedHelpSubject: String? = null
        var capturedHelpBody: String? = null

        composeRule.setContent {
            Wenku8ExpressiveTheme {
                DonorOtpVerificationSheet(
                    entryMode = DonorEntryMode.HIDDEN_GESTURE,
                    isPlayStoreChannel = true,
                    onRequestOtp = { RequestOtpOutcome.Sent(60) },
                    onVerifyOtp = { _, otp, _ ->
                        if (otp == "482910") {
                            VerifyOtpOutcome.Activated(sampleVerified(5), evictedOldestDevice = false)
                        } else {
                            VerifyOtpOutcome.InvalidOtp(remainingAttempts = 4)
                        }
                    },
                    onDismiss = {},
                    onActivated = { activatedState = it },
                    onSendHelpEmail = { subject, body ->
                        capturedHelpSubject = subject
                        capturedHelpBody = body
                    },
                )
            }
        }

        // Neutral title shown, zero external sponsor copy
        composeRule.onNodeWithText("测试邮箱验证").assertIsDisplayed()

        // Help panel starts collapsed by default on Step 1 (no accidental mailto button exposed)
        assertEquals(0, composeRule.onAllNodesWithTag(DonorProfileTestTags.OTP_HELP_EMAIL_BUTTON).fetchSemanticsNodes().size)
        assertEquals(0, composeRule.onAllNodesWithTag(DonorProfileTestTags.OTP_HELP_COPY_EMAIL_BUTTON).fetchSemanticsNodes().size)

        // Expanding help while email is empty only exposes clipboard copy, never direct mailto
        composeRule.onNodeWithTag(DonorProfileTestTags.OTP_HELP_TOGGLE).performClick()
        composeRule.onNodeWithTag(DonorProfileTestTags.OTP_HELP_COPY_EMAIL_BUTTON).assertIsDisplayed()
        assertEquals(0, composeRule.onAllNodesWithTag(DonorProfileTestTags.OTP_HELP_EMAIL_BUTTON).fetchSemanticsNodes().size)

        // Entering an email enables the help email launcher with real email & neutral body
        composeRule.onNodeWithTag(DonorProfileTestTags.OTP_EMAIL_INPUT).performTextInput("i@mewx.org")
        composeRule.onNodeWithTag(DonorProfileTestTags.OTP_HELP_EMAIL_BUTTON).performClick()
        assertEquals("[Wenku8] 测试邮箱验证协助", capturedHelpSubject)
        assertTrue(capturedHelpBody.orEmpty().contains("i@mewx.org"))
        assertFalse(capturedHelpBody.orEmpty().contains("Buy Me a Coffee"))
        assertFalse(capturedHelpBody.orEmpty().contains("赞助"))

        // Step 1 -> send OTP (automatically re-collapses help panel for clean Step 2)
        composeRule.onNodeWithTag(DonorProfileTestTags.OTP_SEND_BUTTON).performClick()
        assertEquals(0, composeRule.onAllNodesWithTag(DonorProfileTestTags.OTP_HELP_EMAIL_BUTTON).fetchSemanticsNodes().size)

        // Step 2 -> wrong code displays remaining attempts, right code activates
        composeRule.onNodeWithTag(DonorProfileTestTags.OTP_CODE_INPUT).performTextInput("000000")
        composeRule.onNodeWithTag(DonorProfileTestTags.OTP_VERIFY_BUTTON).performClick()
        composeRule.onNodeWithTag(DonorProfileTestTags.OTP_ERROR_TEXT).assertTextContains("4", substring = true)

        // Change email & verify valid code
        composeRule.onNodeWithTag(DonorProfileTestTags.OTP_CHANGE_EMAIL_BUTTON).performClick()
        composeRule.onNodeWithTag(DonorProfileTestTags.OTP_SEND_BUTTON).performClick()
        composeRule.onNodeWithTag(DonorProfileTestTags.OTP_CODE_INPUT).performTextInput("482910")
        composeRule.onNodeWithTag(DonorProfileTestTags.OTP_VERIFY_BUTTON).performClick()
        assertEquals(5, activatedState?.state?.serverCount)
    }

    @Test
    fun `DonorOtpVerificationSheet auto-expands troubleshooting on delivery failure with enriched direct template`() {
        var capturedHelpSubject: String? = null
        var capturedHelpBody: String? = null

        composeRule.setContent {
            Wenku8ExpressiveTheme {
                DonorOtpVerificationSheet(
                    entryMode = DonorEntryMode.VISIBLE,
                    isPlayStoreChannel = false,
                    onRequestOtp = { RequestOtpOutcome.EmailDeliveryFailed },
                    onVerifyOtp = { _, _, _ -> VerifyOtpOutcome.NetworkError },
                    onDismiss = {},
                    onActivated = {},
                    onSendHelpEmail = { subject, body ->
                        capturedHelpSubject = subject
                        capturedHelpBody = body
                    },
                )
            }
        }

        // Initially collapsed
        assertEquals(0, composeRule.onAllNodesWithTag(DonorProfileTestTags.OTP_HELP_EMAIL_BUTTON).fetchSemanticsNodes().size)

        // Request OTP -> delivery fails -> help section auto-expands with direct mailto launcher
        composeRule.onNodeWithTag(DonorProfileTestTags.OTP_EMAIL_INPUT).performTextInput("donor@example.com")
        composeRule.onNodeWithTag(DonorProfileTestTags.OTP_SEND_BUTTON).performClick()
        composeRule.onNodeWithTag(DonorProfileTestTags.OTP_HELP_EMAIL_BUTTON).assertIsDisplayed().performClick()

        assertEquals("[Wenku8] 赞助者邮箱验证协助", capturedHelpSubject)
        assertTrue(capturedHelpBody.orEmpty().contains("donor@example.com"))
        assertTrue(capturedHelpBody.orEmpty().contains("Buy Me a Coffee"))
    }

    @Test
    fun `AccountProfileCard renders compact QQ emblem pill when donorBadgeServerCount is provided`() {
        val signedIn = AccountSessionState.SignedIn(
            profile = ParsedUserInfo(
                uid = 1001,
                username = "mewx",
                nickname = "MewX",
                rank = "Lv.9",
                score = 500,
                experience = 1200,
            ),
            cachedAvatarFile = null,
            avatarCacheBusterMs = 0L,
        )

        composeRule.setContent {
            Wenku8ExpressiveTheme {
                AccountProfileCard(
                    sessionState = signedIn,
                    registerPageUrl = "",
                    onOpenLoginSheet = {},
                    onPerformDailySignIn = { DailySignOutcome.AlreadySignedOrRefused },
                    onRefreshProfile = {},
                    onLogoutConfirmed = {},
                    donorBadgeServerCount = 10,
                )
            }
        }

        composeRule.onNodeWithTag(DonorProfileTestTags.ACCOUNT_COMPACT_BADGE).assertIsDisplayed()
        composeRule.onNodeWithContentDescription("1 个太阳 1 颗星星").assertIsDisplayed()
    }

    @Test
    fun `DonorHonorCard shows compact in-app update switch on direct builds and hides it in neutral mode`() {
        var hideAds by mutableStateOf(true)
        var inAppUpdate by mutableStateOf(true)
        var entryMode by mutableStateOf(DonorEntryMode.VISIBLE)
        var showInAppUpdate by mutableStateOf(true)

        composeRule.setContent {
            Wenku8ExpressiveTheme(themeMode = Wenku8ThemeMode.CLASSIC_BLUE) {
                DonorHonorCard(
                    state = sampleVerified(serverCount = 4),
                    hideAdsEnabled = hideAds,
                    entryMode = entryMode,
                    onHideAdsChanged = { hideAds = it },
                    showInAppUpdateOption = showInAppUpdate,
                    inAppUpdateEnabled = inAppUpdate,
                    onInAppUpdateChanged = { inAppUpdate = it },
                    onRefreshLease = { RenewLeaseOutcome.SkippedNotDue },
                    onLogoutConfirmed = {},
                )
            }
        }

        // Direct build (`VISIBLE` + `showInAppUpdateOption = true`): both switches rendered & toggleable
        composeRule.onNodeWithTag(DonorProfileTestTags.HIDE_ADS_SWITCH).assertIsDisplayed().assertIsOn()
        composeRule.onNodeWithTag(DonorProfileTestTags.IN_APP_UPDATE_SWITCH).assertIsDisplayed().assertIsOn()
        composeRule.onNodeWithText("应用内一键更新").assertIsDisplayed()
        composeRule.onNodeWithText("新版本支持应用内加速下载与一键安装").assertIsDisplayed()

        composeRule.onNodeWithTag(DonorProfileTestTags.IN_APP_UPDATE_SWITCH).performClick()
        assertFalse(inAppUpdate)
        composeRule.onNodeWithTag(DonorProfileTestTags.IN_APP_UPDATE_SWITCH).assertIsOff()
        composeRule.onNodeWithText("检测到更新时将打开官网浏览器下载").assertIsDisplayed()

        // Play Store / neutral mode never surfaces the direct APK update toggle
        entryMode = DonorEntryMode.HIDDEN_GESTURE
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(DonorProfileTestTags.HIDE_ADS_SWITCH).assertIsDisplayed()
        assertEquals(0, composeRule.onAllNodesWithTag(DonorProfileTestTags.IN_APP_UPDATE_SWITCH).fetchSemanticsNodes().size)

        // Explicit `showInAppUpdateOption = false` also hides it in VISIBLE mode
        entryMode = DonorEntryMode.VISIBLE
        showInAppUpdate = false
        composeRule.waitForIdle()
        assertEquals(0, composeRule.onAllNodesWithTag(DonorProfileTestTags.IN_APP_UPDATE_SWITCH).fetchSemanticsNodes().size)
    }

    @Test
    fun `DonorHonorCard badge notification mode dropdown switches all three modes across standard neutral and E-Ink themes`() {
        var badgeMode by mutableStateOf(DonorBadgeNotificationMode.DEFAULT)
        var entryMode by mutableStateOf(DonorEntryMode.VISIBLE)
        var eink by mutableStateOf(false)
        var collapsed by mutableStateOf(false)

        composeRule.setContent {
            Wenku8ExpressiveTheme(
                themeMode = if (eink) Wenku8ThemeMode.E_INK else Wenku8ThemeMode.CLASSIC_BLUE,
                einkModeOverride = eink,
            ) {
                DonorHonorCard(
                    state = sampleVerified(serverCount = 10),
                    hideAdsEnabled = true,
                    entryMode = entryMode,
                    isCollapsed = collapsed,
                    onCollapsedChanged = { collapsed = it },
                    onHideAdsChanged = {},
                    showInAppUpdateOption = true,
                    inAppUpdateEnabled = true,
                    onInAppUpdateChanged = {},
                    badgeNotificationMode = badgeMode,
                    onBadgeNotificationModeChanged = { badgeMode = it },
                    onRefreshLease = { RenewLeaseOutcome.SkippedNotDue },
                    onLogoutConfirmed = {},
                )
            }
        }

        // Default state
        composeRule.onNodeWithText("红点提示").assertIsDisplayed()
        composeRule.onNodeWithTag(DonorProfileTestTags.BADGE_MODE_DROPDOWN_BUTTON)
            .assertIsDisplayed()
            .assertTextContains("默认")
        composeRule.onNodeWithText("新公告看过即消，发现新版本后持续提醒直至更新").assertIsDisplayed()

        // Switch to SHOW_ONCE
        composeRule.onNodeWithTag(DonorProfileTestTags.BADGE_MODE_DROPDOWN_BUTTON).performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(DonorProfileTestTags.BADGE_MODE_OPTION_SHOW_ONCE).assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        assertEquals(DonorBadgeNotificationMode.SHOW_ONCE, badgeMode)
        composeRule.onNodeWithTag(DonorProfileTestTags.BADGE_MODE_DROPDOWN_BUTTON).assertTextContains("只显示一次")
        composeRule.onNodeWithText("新公告与每个新版本仅首次提醒一次").assertIsDisplayed()

        // Switch to OFF
        composeRule.onNodeWithTag(DonorProfileTestTags.BADGE_MODE_DROPDOWN_BUTTON).performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(DonorProfileTestTags.BADGE_MODE_OPTION_OFF).assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        assertEquals(DonorBadgeNotificationMode.OFF, badgeMode)
        composeRule.onNodeWithTag(DonorProfileTestTags.BADGE_MODE_DROPDOWN_BUTTON).assertTextContains("完全关闭")
        composeRule.onNodeWithText("已关闭导航栏、公告与更新红点提示").assertIsDisplayed()

        // Neutral Play Store mode & E-Ink mode keep badge dropdown available and interactive
        entryMode = DonorEntryMode.HIDDEN_GESTURE
        eink = true
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(DonorProfileTestTags.BADGE_MODE_DROPDOWN_BUTTON).assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(DonorProfileTestTags.BADGE_MODE_OPTION_DEFAULT).assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        assertEquals(DonorBadgeNotificationMode.DEFAULT, badgeMode)
        composeRule.onNodeWithTag(DonorProfileTestTags.BADGE_MODE_DROPDOWN_BUTTON).assertTextContains("默认")

        // Collapsing donor card hides the dropdown cleanly
        collapsed = true
        composeRule.waitForIdle()
        assertEquals(
            0,
            composeRule.onAllNodesWithTag(DonorProfileTestTags.BADGE_MODE_DROPDOWN_BUTTON).fetchSemanticsNodes().size,
        )
    }
}
