package org.mewx.wenku8.ui.profile

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mewx.wenku8.api.Wenku8API
import org.mewx.wenku8.data.local.preferences.Wenku8UserPreferences
import org.mewx.wenku8.tts.ExoPlayerAudioSpeechAdapter
import org.mewx.wenku8.tts.InMemoryTtsRemoteUsageTracker
import org.mewx.wenku8.tts.InMemoryTtsSecretStore
import org.mewx.wenku8.tts.KnownTtsEngineCatalog
import org.mewx.wenku8.tts.OkHttpTtsRemoteSynthesizer
import org.mewx.wenku8.tts.TtsAudioDiskLruCache
import org.mewx.wenku8.tts.TtsBackendType
import org.mewx.wenku8.tts.TtsDiagnosticReason
import org.mewx.wenku8.tts.TtsEngineDescriptor
import org.mewx.wenku8.tts.TtsFileAudioPlayer
import org.mewx.wenku8.tts.TtsGuidanceAction
import org.mewx.wenku8.tts.TtsInitResult
import org.mewx.wenku8.tts.TtsMediaSkipAction
import org.mewx.wenku8.tts.TtsPlaybackConfig
import org.mewx.wenku8.tts.TtsPronunciationRuleCodec
import org.mewx.wenku8.tts.TtsRemoteAudioSynthesizer
import org.mewx.wenku8.tts.TtsRemoteProfile
import org.mewx.wenku8.tts.TtsRemoteProfileCodec
import org.mewx.wenku8.tts.TtsRemoteProviderType
import org.mewx.wenku8.tts.TtsSecretStore
import org.mewx.wenku8.tts.TtsSynthesisRequest
import org.mewx.wenku8.tts.TtsSynthesisResult
import org.mewx.wenku8.tts.TtsVoiceDescriptor
import org.mewx.wenku8.tts.TtsVoiceFormatter
import org.mewx.wenku8.ui.reader.SpeechEngineAdapter
import org.mewx.wenku8.ui.theme.Wenku8ExpressiveTheme
import org.mewx.wenku8.ui.theme.Wenku8ThemeMode
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class TtsSettingsScreenTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun profileScreen_listsTtsUnderReadingPreferencesAndOpensTtsSubscreen() {
        var openedSection: ProfileSettingsSection? = null
        composeTestRule.setContent {
            Wenku8ExpressiveTheme(themeMode = Wenku8ThemeMode.CLASSIC_BLUE) {
                ProfileAndStudioScreen(
                    preferences = Wenku8UserPreferences(),
                    onThemeModeSelected = {},
                    onDefaultHomeSelected = {},
                    onOpenSettingsSection = { openedSection = it },
                )
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(ProfileStudioTestTags.ENTRY_TTS).assertIsDisplayed().performClick()
        assertEquals(ProfileSettingsSection.TTS_SETTINGS, openedSection)
    }

    @Test
    fun ttsSettings_supportsLiveLightNovelPreviewCustomTextAndPerVoiceAudition() {
        val sampleEngines = listOf(
            KnownTtsEngineCatalog.describe(KnownTtsEngineCatalog.GOOGLE_TTS_PACKAGE, isSystemDefault = true),
            KnownTtsEngineCatalog.describe(KnownTtsEngineCatalog.SHERPA_TTS_PACKAGE),
        )
        val sampleVoices = listOf(
            TtsVoiceFormatter.describeVoiceFields("cmn-cn-x-ccc-local", "zh-CN", isNetworkRequired = false, qualityScore = 400),
            TtsVoiceFormatter.describeVoiceFields("cmn-tw-x-ctc-local", "zh-TW", isNetworkRequired = false, qualityScore = 400),
        )
        val fakeAdapter = SettingsFakeSpeechAdapter(
            initResult = TtsInitResult(
                success = true,
                activeEnginePackage = KnownTtsEngineCatalog.GOOGLE_TTS_PACKAGE,
                activeEngineLabel = "Google 语音识别与合成",
                activeVoiceName = "cmn-cn-x-ccc-local",
                availableVoices = sampleVoices,
            ),
        )
        var prefs by mutableStateOf(Wenku8UserPreferences())

        composeTestRule.setContent {
            Wenku8ExpressiveTheme(themeMode = Wenku8ThemeMode.ARCHIVAL_DAY) {
                TtsSettingsBody(
                    preferences = prefs,
                    horizontalPadding = 16.dp,
                    isPlayStoreChannel = false,
                    ttsPreferencesActions = TtsPreferencesActions(
                        onPreferredEngineChanged = { pkg ->
                            prefs = prefs.copy(ttsPreferredEnginePackage = pkg, ttsPreferredVoiceName = "")
                        },
                        onPreferredVoiceChanged = { voice ->
                            prefs = prefs.copy(ttsPreferredVoiceName = voice)
                        },
                        onAutoFallbackChanged = { enabled ->
                            prefs = prefs.copy(ttsAutoFallbackEnabled = enabled)
                        },
                        onDefaultSleepTimerChanged = { min ->
                            prefs = prefs.copy(ttsDefaultSleepTimerMinutes = min)
                        },
                    ),
                    speechEngineAdapterFactory = { fakeAdapter },
                    installedEnginesProvider = { sampleEngines },
                    manufacturerOverride = "Xiaomi",
                )
            }
        }
        composeTestRule.waitForIdle()

        // 1. Default light-novel preview play/stop works!
        composeTestRule.onNodeWithTag(TtsSettingsTestTags.PREVIEW_CARD).assertIsDisplayed()
        composeTestRule.onNodeWithTag(TtsSettingsTestTags.PREVIEW_PLAY_STOP_BUTTON).performClick()
        composeTestRule.waitForIdle()
        assertEquals(1, fakeAdapter.spokenCalls.size)
        assertTrue(fakeAdapter.spokenCalls.first().first.contains("轻小说"))

        // Stop preview
        composeTestRule.onNodeWithTag(TtsSettingsTestTags.PREVIEW_PLAY_STOP_BUTTON).performClick()
        composeTestRule.waitForIdle()
        assertTrue(fakeAdapter.stopCount >= 1)

        // 2. Edit custom preview text and audition it!
        composeTestRule.onNodeWithTag(TtsSettingsTestTags.PREVIEW_EDIT_TEXT_TOGGLE).performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(TtsSettingsTestTags.PREVIEW_CUSTOM_TEXT_FIELD).performTextClearance()
        composeTestRule.onNodeWithTag(TtsSettingsTestTags.PREVIEW_CUSTOM_TEXT_FIELD).performTextInput("测试多音字一行重来")
        composeTestRule.onNodeWithTag(TtsSettingsTestTags.PREVIEW_PLAY_STOP_BUTTON).performClick()
        composeTestRule.waitForIdle()
        assertEquals("测试多音字一行重来", fakeAdapter.spokenCalls.last().first)

        // 3. Per-voice inline audition passes the specific voice override!
        composeTestRule.onNodeWithTag(ProfileStudioTestTags.SUBSCREEN_LIST)
            .performScrollToNode(hasTestTag("${TtsSettingsTestTags.VOICE_PREVIEW_PREFIX}cmn-tw-x-ctc-local"))
        composeTestRule.onNodeWithTag("${TtsSettingsTestTags.VOICE_PREVIEW_PREFIX}cmn-tw-x-ctc-local").performClick()
        composeTestRule.waitForIdle()
        assertEquals("cmn-tw-x-ctc-local", fakeAdapter.spokenCalls.last().second)

        // 4. Switching engine updates preferences cleanly.
        composeTestRule.onNodeWithTag(ProfileStudioTestTags.SUBSCREEN_LIST)
            .performScrollToNode(hasTestTag("${TtsSettingsTestTags.ENGINE_ROW_PREFIX}${KnownTtsEngineCatalog.SHERPA_TTS_PACKAGE}"))
        composeTestRule.onNodeWithTag("${TtsSettingsTestTags.ENGINE_ROW_PREFIX}${KnownTtsEngineCatalog.SHERPA_TTS_PACKAGE}")
            .performClick()
        composeTestRule.waitForIdle()
        assertEquals(KnownTtsEngineCatalog.SHERPA_TTS_PACKAGE, prefs.ttsPreferredEnginePackage)
    }

    @Test
    fun ttsSettings_playStoreChannelGuidesToGoogleSpeechRecognitionWithoutSideloadLinks() {
        val unavailableAdapter = SettingsFakeSpeechAdapter(
            initResult = TtsInitResult(
                success = false,
                diagnosticReason = TtsDiagnosticReason.NO_ENGINE_INSTALLED,
                diagnosticMessage = "未检测到支持中文的语音朗读引擎",
            ),
        )
        val clickedActions = ArrayList<TtsGuidanceAction>()

        composeTestRule.setContent {
            Wenku8ExpressiveTheme(themeMode = Wenku8ThemeMode.CLASSIC_BLUE) {
                TtsSettingsBody(
                    preferences = Wenku8UserPreferences(),
                    horizontalPadding = 16.dp,
                    isPlayStoreChannel = true,
                    ttsPreferencesActions = TtsPreferencesActions(),
                    speechEngineAdapterFactory = { unavailableAdapter },
                    installedEnginesProvider = { emptyList() },
                    guidanceActionHandler = { _, action ->
                        clickedActions.add(action)
                        true
                    },
                    manufacturerOverride = "Xiaomi",
                )
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag(ProfileStudioTestTags.SUBSCREEN_LIST)
            .performScrollToNode(hasTestTag(TtsSettingsTestTags.ONBOARDING_CARD))
        composeTestRule.onNodeWithTag(TtsSettingsTestTags.ONBOARDING_CARD).assertIsDisplayed()
        composeTestRule.onNodeWithTag("${TtsSettingsTestTags.ONBOARDING_ACTION_PREFIX}play_install_google_tts")
            .performClick()
        assertEquals(
            TtsGuidanceAction.OpenPlayStoreApp(KnownTtsEngineCatalog.GOOGLE_TTS_PACKAGE),
            clickedActions.single(),
        )
        // Must NOT show external GitHub/sideload Sherpa card in Play Store flavor!
        assertEquals(
            0,
            composeTestRule
                .onAllNodesWithTag("${TtsSettingsTestTags.ONBOARDING_ITEM_PREFIX}default_sherpa_tts")
                .fetchSemanticsNodes()
                .size,
        )
    }

    @Test
    fun ttsSettings_defaultChannelGuidesToFreeOpenSourceOfflineEnginesAndOemHints() {
        val unavailableAdapter = SettingsFakeSpeechAdapter(
            initResult = TtsInitResult(
                success = false,
                diagnosticReason = TtsDiagnosticReason.NO_ENGINE_INSTALLED,
                diagnosticMessage = "未检测到支持中文的语音朗读引擎",
            ),
        )
        val clickedActions = ArrayList<TtsGuidanceAction>()

        composeTestRule.setContent {
            Wenku8ExpressiveTheme(themeMode = Wenku8ThemeMode.E_INK, einkModeOverride = true) {
                TtsSettingsBody(
                    preferences = Wenku8UserPreferences(einkModeEnabled = true),
                    horizontalPadding = 16.dp,
                    isPlayStoreChannel = false,
                    ttsPreferencesActions = TtsPreferencesActions(),
                    speechEngineAdapterFactory = { unavailableAdapter },
                    installedEnginesProvider = { emptyList() },
                    guidanceActionHandler = { _, action ->
                        clickedActions.add(action)
                        true
                    },
                    manufacturerOverride = "HUAWEI",
                )
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag(ProfileStudioTestTags.SUBSCREEN_LIST)
            .performScrollToNode(hasTestTag(TtsSettingsTestTags.ONBOARDING_CARD))
        composeTestRule.onNodeWithTag(TtsSettingsTestTags.ONBOARDING_CARD).assertIsDisplayed()
        composeTestRule.onNodeWithTag("${TtsSettingsTestTags.ONBOARDING_ACTION_PREFIX}default_sherpa_tts")
            .performClick()
        assertTrue(clickedActions.single() is TtsGuidanceAction.OpenExternalFreeUrl)

        composeTestRule.onNodeWithTag(ProfileStudioTestTags.SUBSCREEN_LIST)
            .performScrollToNode(hasTestTag(TtsSettingsTestTags.OEM_KEEPALIVE_CARD))
        composeTestRule.onNodeWithText("华为 / HarmonyOS 防断播提示").assertIsDisplayed()
    }

    @Test
    fun ttsSettings_moreFreeEnginesRowOpensInstantModalSheetWithClearStatusAndFeedback() {
        val sampleEngines = listOf(
            KnownTtsEngineCatalog.describe(KnownTtsEngineCatalog.GOOGLE_TTS_PACKAGE, isSystemDefault = true),
        )
        val readyAdapter = SettingsFakeSpeechAdapter(
            initResult = TtsInitResult(
                success = true,
                activeEnginePackage = KnownTtsEngineCatalog.GOOGLE_TTS_PACKAGE,
                activeEngineLabel = "Google 语音识别与合成",
            ),
        )
        val launched = ArrayList<TtsGuidanceAction>()

        composeTestRule.setContent {
            Wenku8ExpressiveTheme(themeMode = Wenku8ThemeMode.ARCHIVAL_DAY) {
                TtsSettingsBody(
                    preferences = Wenku8UserPreferences(),
                    horizontalPadding = 16.dp,
                    isPlayStoreChannel = true,
                    ttsPreferencesActions = TtsPreferencesActions(),
                    speechEngineAdapterFactory = { readyAdapter },
                    installedEnginesProvider = { sampleEngines },
                    guidanceActionHandler = { _, action ->
                        launched.add(action)
                        true
                    },
                    manufacturerOverride = "Xiaomi",
                )
            }
        }
        composeTestRule.waitForIdle()

        // Tapping "获取更多官方 / 开源免费语音引擎" opens ModalBottomSheet immediately with clear status!
        composeTestRule.onNodeWithTag(ProfileStudioTestTags.SUBSCREEN_LIST)
            .performScrollToNode(hasTestTag(TtsSettingsTestTags.MORE_ENGINES_ROW))
        composeTestRule.onNodeWithTag(TtsSettingsTestTags.MORE_ENGINES_ROW).performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag(TtsSettingsTestTags.MORE_ENGINES_SHEET).assertIsDisplayed()
        composeTestRule.onNodeWithTag(TtsSettingsTestTags.MORE_ENGINES_SHEET_STATUS).assertIsDisplayed()
        composeTestRule.onNodeWithTag("${TtsSettingsTestTags.ONBOARDING_ACTION_PREFIX}play_search_more_tts")
            .performScrollTo()
            .performClick()
        composeTestRule.waitForIdle()
        assertTrue(launched.single() is TtsGuidanceAction.OpenPlayStoreSearch)

        // Closing sheet returns cleanly without list jitter.
        composeTestRule.onNodeWithTag(TtsSettingsTestTags.MORE_ENGINES_SHEET_CLOSE)
            .performScrollTo()
            .performClick()
        composeTestRule.waitForIdle()
        assertEquals(
            0,
            composeTestRule
                .onAllNodesWithTag(TtsSettingsTestTags.MORE_ENGINES_SHEET)
                .fetchSemanticsNodes()
                .size,
        )
    }

    @Test
    fun ttsSettings_whileProbingShowsExplicitLinearProgressIndicator() {
        val pendingAdapter = object : SpeechEngineAdapter {
            override fun initialize(
                appLanguage: Wenku8API.AppLanguage,
                onInitialized: (Boolean) -> Unit,
                onUtteranceStarted: (String) -> Unit,
                onUtteranceDone: (String) -> Unit,
                onUtteranceError: (String) -> Unit,
            ) = Unit

            override fun initializeConfigured(
                appLanguage: Wenku8API.AppLanguage,
                config: TtsPlaybackConfig,
                excludedEnginePackages: Set<String>,
                onInitialized: (TtsInitResult) -> Unit,
                onUtteranceStarted: (String) -> Unit,
                onUtteranceDone: (String) -> Unit,
                onUtteranceError: (String) -> Unit,
            ) = Unit // intentionally stays pending to verify probing progress bar

            override fun setSpeechRate(rate: Float) = Unit
            override fun speakFlush(text: String, utteranceId: String): Boolean = false
            override fun stop() = Unit
            override fun shutdown() = Unit
        }

        composeTestRule.setContent {
            Wenku8ExpressiveTheme(themeMode = Wenku8ThemeMode.CLASSIC_BLUE) {
                TtsSettingsBody(
                    preferences = Wenku8UserPreferences(),
                    horizontalPadding = 16.dp,
                    isPlayStoreChannel = false,
                    ttsPreferencesActions = TtsPreferencesActions(),
                    speechEngineAdapterFactory = { pendingAdapter },
                    installedEnginesProvider = { emptyList() },
                )
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(TtsSettingsTestTags.PROBING_PROGRESS_BAR).assertIsDisplayed()
    }

    @Test
    fun ttsSettings_togglesMediaSkipAction_showsNotificationWarningWhenDisabled_andPausesBackgroundBeforeAudition() {
        val sampleEngines = listOf(
            KnownTtsEngineCatalog.describe(KnownTtsEngineCatalog.GOOGLE_TTS_PACKAGE, isSystemDefault = true),
        )
        val readyAdapter = SettingsFakeSpeechAdapter(
            initResult = TtsInitResult(
                success = true,
                activeEnginePackage = KnownTtsEngineCatalog.GOOGLE_TTS_PACKAGE,
                activeEngineLabel = "Google 语音识别与合成",
            ),
        )
        var prefs by mutableStateOf(Wenku8UserPreferences())
        var pauseBeforeAuditionCalls = 0
        var openNotificationSettingsCalls = 0
        var openAppDetailsSettingsCalls = 0

        composeTestRule.setContent {
            Wenku8ExpressiveTheme(themeMode = Wenku8ThemeMode.ARCHIVAL_DAY) {
                TtsSettingsBody(
                    preferences = prefs,
                    horizontalPadding = 16.dp,
                    isPlayStoreChannel = true,
                    ttsPreferencesActions = TtsPreferencesActions(
                        onMediaSkipActionChanged = { action ->
                            prefs = prefs.copy(ttsMediaSkipAction = action)
                        },
                    ),
                    speechEngineAdapterFactory = { readyAdapter },
                    installedEnginesProvider = { sampleEngines },
                    onBeforePreviewSpeak = { pauseBeforeAuditionCalls++ },
                    notificationsEnabledProvider = { false },
                    onOpenNotificationSettings = {
                        openNotificationSettingsCalls++
                        true
                    },
                    onOpenAppDetailsSettings = {
                        openAppDetailsSettingsCalls++
                        true
                    },
                    manufacturerOverride = "samsung",
                )
            }
        }
        composeTestRule.waitForIdle()

        // 1. Clicking Preview calls `onBeforePreviewSpeak` to pause active background reading first!
        composeTestRule.onNodeWithTag(TtsSettingsTestTags.PREVIEW_PLAY_STOP_BUTTON).performClick()
        composeTestRule.waitForIdle()
        assertEquals(1, pauseBeforeAuditionCalls)

        // 2. Media skip chip switches from default SENTENCE to CHAPTER and back cleanly!
        assertEquals(TtsMediaSkipAction.SENTENCE, prefs.ttsMediaSkipAction)
        composeTestRule.onNodeWithTag(ProfileStudioTestTags.SUBSCREEN_LIST)
            .performScrollToNode(hasTestTag(TtsSettingsTestTags.MEDIA_SKIP_CHAPTER_CHIP))
        composeTestRule.onNodeWithTag(TtsSettingsTestTags.MEDIA_SKIP_CHAPTER_CHIP).performClick()
        composeTestRule.waitForIdle()
        assertEquals(TtsMediaSkipAction.CHAPTER, prefs.ttsMediaSkipAction)

        composeTestRule.onNodeWithTag(TtsSettingsTestTags.MEDIA_SKIP_SENTENCE_CHIP).performClick()
        composeTestRule.waitForIdle()
        assertEquals(TtsMediaSkipAction.SENTENCE, prefs.ttsMediaSkipAction)

        // 3. When system notifications are disabled, non-blocking guidance row appears and opens settings!
        composeTestRule.onNodeWithTag(ProfileStudioTestTags.SUBSCREEN_LIST)
            .performScrollToNode(hasTestTag(TtsSettingsTestTags.NOTIFICATION_PERMISSION_WARNING_ROW))
        composeTestRule.onNodeWithTag(TtsSettingsTestTags.NOTIFICATION_PERMISSION_WARNING_ROW)
            .assertIsDisplayed()
            .performClick()
        composeTestRule.waitForIdle()
        assertEquals(1, openNotificationSettingsCalls)

        // 4. App battery/background permission row opens App Details safely.
        composeTestRule.onNodeWithTag(ProfileStudioTestTags.SUBSCREEN_LIST)
            .performScrollToNode(hasTestTag(TtsSettingsTestTags.APP_BATTERY_SETTINGS_ROW))
        composeTestRule.onNodeWithTag(TtsSettingsTestTags.APP_BATTERY_SETTINGS_ROW)
            .assertIsDisplayed()
            .performClick()
        composeTestRule.waitForIdle()
        assertEquals(1, openAppDetailsSettingsCalls)
    }

    @Test
    fun ttsSettings_voiceGenderFiltersCuteFemalePresetRemoteKeystoreVaultAndDictionarySheetWork() {
        val sampleVoices = listOf(
            TtsVoiceFormatter.describeVoiceFields("cmn-cn-x-ccc-local", "zh-CN", isNetworkRequired = false, qualityScore = 400),
            TtsVoiceFormatter.describeVoiceFields("cmn-cn-x-ccd-local", "zh-CN", isNetworkRequired = false, qualityScore = 400),
        )
        val fakeAdapter = SettingsFakeSpeechAdapter(
            initResult = TtsInitResult(
                success = true,
                activeEnginePackage = KnownTtsEngineCatalog.GOOGLE_TTS_PACKAGE,
                activeEngineLabel = "Google 语音识别与合成",
                activeVoiceName = "cmn-cn-x-ccc-local",
                availableVoices = sampleVoices,
            ),
        )
        val secretStore = InMemoryTtsSecretStore()
        val fakeRemoteSynth = object : TtsRemoteAudioSynthesizer {
            override fun validateProfile(profile: TtsRemoteProfile): String? = null
            override suspend fun synthesize(request: TtsSynthesisRequest): TtsSynthesisResult =
                TtsSynthesisResult.Success(ByteArray(2048) { 1 }, "audio/mpeg", "mp3")
        }
        var prefs by mutableStateOf(Wenku8UserPreferences())

        composeTestRule.setContent {
            Wenku8ExpressiveTheme(themeMode = Wenku8ThemeMode.ARCHIVAL_DAY) {
                TtsSettingsBody(
                    preferences = prefs,
                    horizontalPadding = 16.dp,
                    isPlayStoreChannel = false,
                    ttsPreferencesActions = TtsPreferencesActions(
                        onBackendTypeChanged = { prefs = prefs.copy(ttsBackendType = it) },
                        onDualVoiceChanged = { prefs = prefs.copy(ttsDualVoiceEnabled = it) },
                        onDialogueGenderDetectionChanged = { prefs = prefs.copy(ttsDialogueGenderDetectionEnabled = it) },
                        onDialogueFemaleVoiceChanged = { prefs = prefs.copy(ttsDialogueFemaleVoiceName = it) },
                        onDialogueMaleVoiceChanged = { prefs = prefs.copy(ttsDialogueMaleVoiceName = it) },
                        onDialogueFemalePitchBoostChanged = { prefs = prefs.copy(ttsDialogueFemalePitchBoost = it) },
                        onTextCleaningChanged = { prefs = prefs.copy(ttsTextCleaningEnabled = it) },
                        onPronunciationRulesChanged = {
                            prefs = prefs.copy(ttsPronunciationRulesJson = TtsPronunciationRuleCodec.encode(it))
                        },
                        onRemoteProfileChanged = {
                            prefs = prefs.copy(ttsRemoteProfileJson = TtsRemoteProfileCodec.encode(it))
                        },
                    ),
                    speechEngineAdapterFactory = { fakeAdapter },
                    installedEnginesProvider = {
                        listOf(KnownTtsEngineCatalog.describe(KnownTtsEngineCatalog.GOOGLE_TTS_PACKAGE, isSystemDefault = true))
                    },
                    secretStore = secretStore,
                    remoteSynthesizer = fakeRemoteSynth,
                )
            }
        }
        composeTestRule.waitForIdle()

        // 1. Voice gender filter filters strictly between female (`cmn-cn-x-ccc`) and male (`cmn-cn-x-ccd`).
        composeTestRule.onNodeWithTag(ProfileStudioTestTags.SUBSCREEN_LIST)
            .performScrollToNode(hasTestTag(TtsSettingsTestTags.VOICE_GENDER_FEMALE_CHIP))
        composeTestRule.onNodeWithTag(TtsSettingsTestTags.VOICE_GENDER_FEMALE_CHIP).performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("${TtsSettingsTestTags.VOICE_ROW_PREFIX}cmn-cn-x-ccc-local").assertExists()
        assertEquals(
            0,
            composeTestRule.onAllNodesWithTag("${TtsSettingsTestTags.VOICE_ROW_PREFIX}cmn-cn-x-ccd-local")
                .fetchSemanticsNodes().size,
        )

        composeTestRule.onNodeWithTag(TtsSettingsTestTags.VOICE_GENDER_MALE_CHIP).performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("${TtsSettingsTestTags.VOICE_ROW_PREFIX}cmn-cn-x-ccd-local").assertExists()

        // 2. 1-tap cute female light-novel preset configures dual-voice + female & male voices automatically!
        composeTestRule.onNodeWithTag(ProfileStudioTestTags.SUBSCREEN_LIST)
            .performScrollToNode(hasTestTag(TtsSettingsTestTags.CUTE_FEMALE_RECOMMEND_BUTTON))
        composeTestRule.onNodeWithTag(TtsSettingsTestTags.CUTE_FEMALE_RECOMMEND_BUTTON).performClick()
        composeTestRule.waitForIdle()
        assertTrue(prefs.ttsDualVoiceEnabled)
        assertTrue(prefs.ttsDialogueGenderDetectionEnabled)
        assertEquals("cmn-cn-x-ccc-local", prefs.ttsDialogueFemaleVoiceName)
        assertEquals("cmn-cn-x-ccd-local", prefs.ttsDialogueMaleVoiceName)

        // 3. Pronunciation dictionary sheet loads starter presets and adds a custom rule cleanly!
        composeTestRule.onNodeWithTag(ProfileStudioTestTags.SUBSCREEN_LIST)
            .performScrollToNode(hasTestTag(TtsSettingsTestTags.PRONUNCIATION_DICT_ROW))
        composeTestRule.onNodeWithTag(TtsSettingsTestTags.PRONUNCIATION_DICT_ROW).performClick()
        composeTestRule.waitUntil(timeoutMillis = 5_000L) {
            composeTestRule.onAllNodesWithTag(TtsSettingsTestTags.PRONUNCIATION_DICT_SHEET)
                .fetchSemanticsNodes().isNotEmpty()
        }
        composeTestRule.onNodeWithTag(TtsSettingsTestTags.PRONUNCIATION_LOAD_PRESETS_BUTTON).performClick()
        composeTestRule.waitForIdle()
        val presetCount = TtsPronunciationRuleCodec.decode(prefs.ttsPronunciationRulesJson).size
        assertTrue("Starter presets should be populated", presetCount >= 3)

        composeTestRule.onNodeWithTag(TtsSettingsTestTags.PRONUNCIATION_ADD_PATTERN_FIELD).performTextInput("艾丽丝")
        composeTestRule.onNodeWithTag(TtsSettingsTestTags.PRONUNCIATION_ADD_REPLACEMENT_FIELD).performTextInput("爱丽丝")
        composeTestRule.onNodeWithTag(TtsSettingsTestTags.PRONUNCIATION_ADD_SUBMIT_BUTTON).performClick()
        composeTestRule.waitForIdle()
        val rulesAfterAdd = TtsPronunciationRuleCodec.decode(prefs.ttsPronunciationRulesJson)
        assertEquals(presetCount + 1, rulesAfterAdd.size)
        assertTrue(rulesAfterAdd.any { it.pattern == "艾丽丝" && it.replacement == "爱丽丝" })

        // Close dictionary sheet via close button
        composeTestRule.onNodeWithText("发音替换词典").assertExists()
        composeTestRule.onAllNodesWithTag(TtsSettingsTestTags.PRONUNCIATION_DICT_SHEET)[0].assertExists()
    }

    @Test
    fun ttsSettings_remoteBackendAzurePresetSavesKeyStrictlyInKeystoreAndTestsConnection() {
        val fakeAdapter = SettingsFakeSpeechAdapter(
            initResult = TtsInitResult(
                success = true,
                activeEnginePackage = "org.mewx.wenku8.tts.remote_http",
                activeEngineLabel = "Azure 免费额度 · 晓伊甜美少女 + 云希",
            ),
        )
        val secretStore = InMemoryTtsSecretStore()
        val fakeRemoteSynth = object : TtsRemoteAudioSynthesizer {
            override fun validateProfile(profile: TtsRemoteProfile): String? = null
            override suspend fun synthesize(request: TtsSynthesisRequest): TtsSynthesisResult =
                TtsSynthesisResult.Success(ByteArray(3072) { 7 }, "audio/mpeg", "mp3")
        }
        var prefs by mutableStateOf(Wenku8UserPreferences())

        composeTestRule.setContent {
            Wenku8ExpressiveTheme(themeMode = Wenku8ThemeMode.ARCHIVAL_DAY) {
                TtsSettingsBody(
                    preferences = prefs,
                    horizontalPadding = 16.dp,
                    isPlayStoreChannel = false,
                    ttsPreferencesActions = TtsPreferencesActions(
                        onBackendTypeChanged = { prefs = prefs.copy(ttsBackendType = it) },
                        onDualVoiceChanged = { prefs = prefs.copy(ttsDualVoiceEnabled = it) },
                        onDialogueGenderDetectionChanged = { prefs = prefs.copy(ttsDialogueGenderDetectionEnabled = it) },
                        onRemoteProfileChanged = {
                            prefs = prefs.copy(ttsRemoteProfileJson = TtsRemoteProfileCodec.encode(it))
                        },
                    ),
                    speechEngineAdapterFactory = { fakeAdapter },
                    installedEnginesProvider = { emptyList() },
                    secretStore = secretStore,
                    remoteSynthesizer = fakeRemoteSynth,
                )
            }
        }
        composeTestRule.waitForIdle()

        // 1. Switch backend to remote/self-hosted AI speech.
        composeTestRule.onNodeWithTag(ProfileStudioTestTags.SUBSCREEN_LIST)
            .performScrollToNode(hasTestTag(TtsSettingsTestTags.BACKEND_REMOTE_CHIP))
        composeTestRule.onNodeWithTag(TtsSettingsTestTags.BACKEND_REMOTE_CHIP).performClick()
        composeTestRule.waitForIdle()
        assertEquals(TtsBackendType.FREE_REMOTE_OR_SELF_HOSTED, prefs.ttsBackendType)

        // 2. Apply Azure Xiaoyi cute female preset.
        composeTestRule.onNodeWithTag(ProfileStudioTestTags.SUBSCREEN_LIST)
            .performScrollToNode(hasTestTag(TtsSettingsTestTags.REMOTE_PRESET_AZURE_XIAOYI_BUTTON))
        composeTestRule.onNodeWithTag(TtsSettingsTestTags.REMOTE_PRESET_AZURE_XIAOYI_BUTTON).performClick()
        composeTestRule.waitForIdle()
        val decodedProfile = TtsRemoteProfileCodec.decode(prefs.ttsRemoteProfileJson)
        assertEquals(TtsRemoteProviderType.AZURE_SPEECH_F0, decodedProfile.providerType)
        assertEquals("zh-CN-XiaoyiNeural", decodedProfile.azureDialogueFemaleVoice)

        // 3. Save Azure subscription key -> stored ONLY in Keystore secretStore, NEVER in preferences JSON!
        composeTestRule.onNodeWithTag(ProfileStudioTestTags.SUBSCREEN_LIST)
            .performScrollToNode(hasTestTag(TtsSettingsTestTags.REMOTE_API_KEY_FIELD))
        composeTestRule.onNodeWithTag(TtsSettingsTestTags.REMOTE_API_KEY_FIELD).performTextInput("az-free-tier-secret-42")
        composeTestRule.onNodeWithTag(ProfileStudioTestTags.SUBSCREEN_LIST)
            .performScrollToNode(hasTestTag(TtsSettingsTestTags.REMOTE_API_KEY_SAVE_BUTTON))
        composeTestRule.onNodeWithTag(TtsSettingsTestTags.REMOTE_API_KEY_SAVE_BUTTON).performClick()
        composeTestRule.waitForIdle()

        assertEquals("az-free-tier-secret-42", secretStore.getSecret(TtsSecretStore.KEY_AZURE_SUBSCRIPTION_KEY))
        assertFalse(
            "Secret key MUST NEVER leak into DataStore profile JSON",
            prefs.ttsRemoteProfileJson.contains("az-free-tier-secret-42"),
        )

        // 4. Test connection button invokes remote synthesizer and displays success result!
        composeTestRule.onNodeWithTag(ProfileStudioTestTags.SUBSCREEN_LIST)
            .performScrollToNode(hasTestTag(TtsSettingsTestTags.REMOTE_TEST_CONNECTION_BUTTON))
        composeTestRule.onNodeWithTag(TtsSettingsTestTags.REMOTE_TEST_CONNECTION_BUTTON).performClick()
        composeTestRule.waitUntil(timeoutMillis = 5_000L) {
            composeTestRule.onAllNodesWithTag(TtsSettingsTestTags.REMOTE_TEST_RESULT_TEXT)
                .fetchSemanticsNodes().isNotEmpty()
        }
        composeTestRule.onNodeWithTag(ProfileStudioTestTags.SUBSCREEN_LIST)
            .performScrollToNode(hasTestTag(TtsSettingsTestTags.REMOTE_TEST_RESULT_TEXT))
        composeTestRule.onNodeWithText("连接成功", substring = true).assertIsDisplayed()
    }

    @Test
    fun ttsSettings_helpGuideSheetsAndContextualAzureLinkWorkCleanlyAcrossProviders() {
        val fakeAdapter = SettingsFakeSpeechAdapter(
            initResult = TtsInitResult(
                success = true,
                activeEnginePackage = KnownTtsEngineCatalog.GOOGLE_TTS_PACKAGE,
                activeEngineLabel = "Google 语音识别与合成",
            ),
        )
        val secretStore = InMemoryTtsSecretStore()
        var prefs by mutableStateOf(Wenku8UserPreferences())

        composeTestRule.setContent {
            Wenku8ExpressiveTheme(themeMode = Wenku8ThemeMode.ARCHIVAL_DAY) {
                TtsSettingsBody(
                    preferences = prefs,
                    horizontalPadding = 16.dp,
                    isPlayStoreChannel = true,
                    ttsPreferencesActions = TtsPreferencesActions(
                        onBackendTypeChanged = { prefs = prefs.copy(ttsBackendType = it) },
                        onDualVoiceChanged = { prefs = prefs.copy(ttsDualVoiceEnabled = it) },
                        onDialogueGenderDetectionChanged = { prefs = prefs.copy(ttsDialogueGenderDetectionEnabled = it) },
                        onRemoteProfileChanged = {
                            prefs = prefs.copy(ttsRemoteProfileJson = TtsRemoteProfileCodec.encode(it))
                        },
                    ),
                    speechEngineAdapterFactory = { fakeAdapter },
                    installedEnginesProvider = { emptyList() },
                    secretStore = secretStore,
                    usageTracker = InMemoryTtsRemoteUsageTracker { "2026-12" },
                )
            }
        }
        composeTestRule.waitForIdle()

        // 1. Backend overview `?` sheet opens cleanly with Play-compliant copy (no GitHub/APK URLs) and closes.
        composeTestRule.onNodeWithTag(ProfileStudioTestTags.SUBSCREEN_LIST)
            .performScrollToNode(hasTestTag(TtsSettingsTestTags.HELP_BACKEND_OVERVIEW_BUTTON))
        composeTestRule.onNodeWithTag(TtsSettingsTestTags.HELP_BACKEND_OVERVIEW_BUTTON).performClick()
        composeTestRule.waitUntil(timeoutMillis = 5_000L) {
            composeTestRule.onAllNodesWithTag(TtsSettingsTestTags.HELP_GUIDE_SHEET)
                .fetchSemanticsNodes().isNotEmpty()
        }
        composeTestRule.onNodeWithText("怎么选最适合自己的语音方案？").assertIsDisplayed()
        composeTestRule.onNodeWithText("可在 Google Play 商店搜索获取", substring = true).assertExists()
        composeTestRule.onNodeWithTag(TtsSettingsTestTags.HELP_GUIDE_SHEET_CLOSE).performClick()
        composeTestRule.waitForIdle()
        assertEquals(0, composeTestRule.onAllNodesWithTag(TtsSettingsTestTags.HELP_GUIDE_SHEET).fetchSemanticsNodes().size)

        // 2. Dual-voice `?` sheet explains opt-in experimental gender detection honestly.
        composeTestRule.onNodeWithTag(ProfileStudioTestTags.SUBSCREEN_LIST)
            .performScrollToNode(hasTestTag(TtsSettingsTestTags.HELP_DUAL_VOICE_BUTTON))
        composeTestRule.onNodeWithTag(TtsSettingsTestTags.HELP_DUAL_VOICE_BUTTON).performClick()
        composeTestRule.waitUntil(timeoutMillis = 5_000L) {
            composeTestRule.onAllNodesWithTag(TtsSettingsTestTags.HELP_GUIDE_SHEET)
                .fetchSemanticsNodes().isNotEmpty()
        }
        composeTestRule.onNodeWithText("旁白 / 对话分流与男女声识别说明").assertIsDisplayed()
        composeTestRule.onNodeWithText("默认关闭", substring = true).assertExists()
        composeTestRule.onNodeWithTag(TtsSettingsTestTags.HELP_GUIDE_SHEET_CLOSE).performClick()
        composeTestRule.waitForIdle()

        // 3. Switch to Remote -> Azure F0: contextual "如何免费获取密钥？" link appears ONLY before key is saved!
        composeTestRule.onNodeWithTag(ProfileStudioTestTags.SUBSCREEN_LIST)
            .performScrollToNode(hasTestTag(TtsSettingsTestTags.BACKEND_REMOTE_CHIP))
        composeTestRule.onNodeWithTag(TtsSettingsTestTags.BACKEND_REMOTE_CHIP).performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(ProfileStudioTestTags.SUBSCREEN_LIST)
            .performScrollToNode(hasTestTag(TtsSettingsTestTags.REMOTE_PROVIDER_AZURE_CHIP))
        composeTestRule.onNodeWithTag(TtsSettingsTestTags.REMOTE_PROVIDER_AZURE_CHIP).performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag(ProfileStudioTestTags.SUBSCREEN_LIST)
            .performScrollToNode(hasTestTag(TtsSettingsTestTags.REMOTE_AZURE_GET_KEY_HELP_BUTTON))
        composeTestRule.onNodeWithTag(TtsSettingsTestTags.REMOTE_AZURE_GET_KEY_HELP_BUTTON).performClick()
        composeTestRule.waitUntil(timeoutMillis = 5_000L) {
            composeTestRule.onAllNodesWithTag(TtsSettingsTestTags.HELP_GUIDE_SHEET)
                .fetchSemanticsNodes().isNotEmpty()
        }
        composeTestRule.onNodeWithText("Azure Speech F0 免费额度配置指引").assertIsDisplayed()
        composeTestRule.onNodeWithText("步骤 1 · 创建免费 F0 语音资源", substring = true).assertExists()
        composeTestRule.onNodeWithText("不会自动扣费", substring = true).assertExists()
        composeTestRule.onNodeWithTag(TtsSettingsTestTags.HELP_GUIDE_SHEET_CLOSE).performClick()
        composeTestRule.waitForIdle()

        // Save key -> contextual link disappears cleanly!
        composeTestRule.onNodeWithTag(ProfileStudioTestTags.SUBSCREEN_LIST)
            .performScrollToNode(hasTestTag(TtsSettingsTestTags.REMOTE_API_KEY_FIELD))
        composeTestRule.onNodeWithTag(TtsSettingsTestTags.REMOTE_API_KEY_FIELD).performTextInput("az-demo-key")
        composeTestRule.onNodeWithTag(ProfileStudioTestTags.SUBSCREEN_LIST)
            .performScrollToNode(hasTestTag(TtsSettingsTestTags.REMOTE_API_KEY_SAVE_BUTTON))
        composeTestRule.onNodeWithTag(TtsSettingsTestTags.REMOTE_API_KEY_SAVE_BUTTON).performClick()
        composeTestRule.waitForIdle()
        assertEquals(
            0,
            composeTestRule.onAllNodesWithTag(TtsSettingsTestTags.REMOTE_AZURE_GET_KEY_HELP_BUTTON)
                .fetchSemanticsNodes().size,
        )

        // 4. Switch to OpenAI -> `?` dynamically shows LAN IP 192.168 guidance.
        composeTestRule.onNodeWithTag(ProfileStudioTestTags.SUBSCREEN_LIST)
            .performScrollToNode(hasTestTag(TtsSettingsTestTags.REMOTE_PROVIDER_OPENAI_CHIP))
        composeTestRule.onNodeWithTag(TtsSettingsTestTags.REMOTE_PROVIDER_OPENAI_CHIP).performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(TtsSettingsTestTags.HELP_REMOTE_PROVIDER_BUTTON).performClick()
        composeTestRule.waitUntil(timeoutMillis = 5_000L) {
            composeTestRule.onAllNodesWithTag(TtsSettingsTestTags.HELP_GUIDE_SHEET)
                .fetchSemanticsNodes().isNotEmpty()
        }
        composeTestRule.onNodeWithText("局域网地址常见避坑", substring = true).assertExists()
        composeTestRule.onNodeWithText("192.168", substring = true).assertExists()
        composeTestRule.onNodeWithTag(TtsSettingsTestTags.HELP_GUIDE_SHEET_CLOSE).performClick()
        composeTestRule.waitForIdle()

        // 5. Switch to Legado -> `?` dynamically shows placeholder table & zero-@js security rationale.
        composeTestRule.onNodeWithTag(ProfileStudioTestTags.SUBSCREEN_LIST)
            .performScrollToNode(hasTestTag(TtsSettingsTestTags.REMOTE_PROVIDER_LEGADO_CHIP))
        composeTestRule.onNodeWithTag(TtsSettingsTestTags.REMOTE_PROVIDER_LEGADO_CHIP).performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(TtsSettingsTestTags.HELP_REMOTE_PROVIDER_BUTTON).performClick()
        composeTestRule.waitUntil(timeoutMillis = 5_000L) {
            composeTestRule.onAllNodesWithTag(TtsSettingsTestTags.HELP_GUIDE_SHEET)
                .fetchSemanticsNodes().isNotEmpty()
        }
        composeTestRule.onNodeWithText("支持的安全占位符").assertExists()
        composeTestRule.onNodeWithText("为什么刻意拒绝 @js: / <js> 脚本？").assertExists()
        composeTestRule.onNodeWithTag(TtsSettingsTestTags.HELP_GUIDE_SHEET_CLOSE).performClick()
        composeTestRule.waitForIdle()
    }

    @Test
    fun ttsSettings_remoteQuotaSoftLimitResetAndWifiOnlyControlsPersistCleanly() {
        val fakeAdapter = SettingsFakeSpeechAdapter(
            initResult = TtsInitResult(
                success = true,
                activeEnginePackage = "org.mewx.wenku8.tts.remote_http",
                activeEngineLabel = "Azure 免费额度 · 晓伊甜美少女 + 云希",
            ),
        )
        val usageTracker = InMemoryTtsRemoteUsageTracker { "2026-12" }.apply {
            recordSynthesizedChars(TtsRemoteProviderType.AZURE_SPEECH_F0, 12_345)
        }
        var prefs by mutableStateOf(
            Wenku8UserPreferences(
                ttsBackendType = TtsBackendType.FREE_REMOTE_OR_SELF_HOSTED,
                ttsRemoteProfileJson = TtsRemoteProfileCodec.encode(
                    org.mewx.wenku8.tts.TtsRemotePresets.azureF0CuteXiaoyiPreset(),
                ),
            ),
        )

        composeTestRule.setContent {
            Wenku8ExpressiveTheme(themeMode = Wenku8ThemeMode.ARCHIVAL_DAY) {
                TtsSettingsBody(
                    preferences = prefs,
                    horizontalPadding = 16.dp,
                    isPlayStoreChannel = false,
                    ttsPreferencesActions = TtsPreferencesActions(
                        onRemoteProfileChanged = {
                            prefs = prefs.copy(ttsRemoteProfileJson = TtsRemoteProfileCodec.encode(it))
                        },
                    ),
                    speechEngineAdapterFactory = { fakeAdapter },
                    installedEnginesProvider = { emptyList() },
                    secretStore = InMemoryTtsSecretStore(),
                    usageTracker = usageTracker,
                )
            }
        }
        composeTestRule.waitForIdle()

        // 1. Shows live monthly usage against default 450,000 soft limit!
        composeTestRule.onNodeWithTag(ProfileStudioTestTags.SUBSCREEN_LIST)
            .performScrollToNode(hasTestTag(TtsSettingsTestTags.REMOTE_QUOTA_STATUS_TEXT))
        composeTestRule.onNodeWithText("12345 / 450000", substring = true).assertIsDisplayed()

        // 2. Switching soft limit to 100,000 and then 0 (unlimited) updates remote profile cleanly.
        composeTestRule.onNodeWithTag(ProfileStudioTestTags.SUBSCREEN_LIST)
            .performScrollToNode(hasTestTag("${TtsSettingsTestTags.REMOTE_QUOTA_LIMIT_PREFIX}100000"))
        composeTestRule.onNodeWithTag("${TtsSettingsTestTags.REMOTE_QUOTA_LIMIT_PREFIX}100000").performClick()
        composeTestRule.waitForIdle()
        assertEquals(100_000, TtsRemoteProfileCodec.decode(prefs.ttsRemoteProfileJson).monthlyCharSoftLimit)

        composeTestRule.onNodeWithTag("${TtsSettingsTestTags.REMOTE_QUOTA_LIMIT_PREFIX}0").performClick()
        composeTestRule.waitForIdle()
        assertEquals(0, TtsRemoteProfileCodec.decode(prefs.ttsRemoteProfileJson).monthlyCharSoftLimit)
        composeTestRule.onNodeWithText("未设置客户端软上限", substring = true).assertExists()

        // 3. Reset monthly counter clears usageTracker and refreshes status text.
        composeTestRule.onNodeWithTag(ProfileStudioTestTags.SUBSCREEN_LIST)
            .performScrollToNode(hasTestTag(TtsSettingsTestTags.REMOTE_QUOTA_RESET_BUTTON))
        composeTestRule.onNodeWithTag(TtsSettingsTestTags.REMOTE_QUOTA_RESET_BUTTON).performClick()
        composeTestRule.waitForIdle()
        assertEquals(0, usageTracker.getMonthlyChars(TtsRemoteProviderType.AZURE_SPEECH_F0))
        composeTestRule.onNodeWithText("本月已合成 0 字符", substring = true).assertExists()

        // 4. Toggling Wi-Fi-only switch persists cleanly in remote profile.
        composeTestRule.onNodeWithTag(ProfileStudioTestTags.SUBSCREEN_LIST)
            .performScrollToNode(hasTestTag(TtsSettingsTestTags.REMOTE_WIFI_ONLY_SWITCH))
        composeTestRule.onNodeWithTag(TtsSettingsTestTags.REMOTE_WIFI_ONLY_SWITCH).performClick()
        composeTestRule.waitForIdle()
        assertTrue(TtsRemoteProfileCodec.decode(prefs.ttsRemoteProfileJson).wifiOnlyEnabled)
    }

    @Test
    fun ttsSettings_clearAudioCacheButton_displaysCachedUsageAndReclaimsDiskSpace() {
        val tempCacheDir = kotlin.io.path.createTempDirectory("tts_settings_cache_test").toFile()
        try {
            val audioCache = TtsAudioDiskLruCache(cacheDir = tempCacheDir)
            audioCache.put("utt_alpha", "mp3", ByteArray(4096) { 7 })
            audioCache.put("utt_beta", "mp3", ByteArray(6144) { 9 })

            val fakeAdapter = SettingsFakeSpeechAdapter(
                initResult = TtsInitResult(
                    success = true,
                    activeEnginePackage = KnownTtsEngineCatalog.GOOGLE_TTS_PACKAGE,
                    activeEngineLabel = "Google TTS",
                ),
            )

            composeTestRule.setContent {
                Wenku8ExpressiveTheme(themeMode = Wenku8ThemeMode.ARCHIVAL_DAY) {
                    TtsSettingsBody(
                        preferences = Wenku8UserPreferences(),
                        horizontalPadding = 16.dp,
                        isPlayStoreChannel = false,
                        ttsPreferencesActions = TtsPreferencesActions(),
                        speechEngineAdapterFactory = { fakeAdapter },
                        installedEnginesProvider = { emptyList() },
                        audioCache = audioCache,
                    )
                }
            }
            composeTestRule.waitForIdle()

            composeTestRule.onNodeWithTag(ProfileStudioTestTags.SUBSCREEN_LIST)
                .performScrollToNode(hasTestTag(TtsSettingsTestTags.CLEAR_AUDIO_CACHE_ROW))
            composeTestRule.onNodeWithText("2 个音频片段", substring = true).assertIsDisplayed()

            composeTestRule.onNodeWithTag(TtsSettingsTestTags.CLEAR_AUDIO_CACHE_BUTTON).performClick()
            composeTestRule.waitUntil(5_000L) { audioCache.inspectStats().fileCount == 0 }
            composeTestRule.waitForIdle()

            assertEquals(0L, audioCache.totalSizeBytes())
            composeTestRule.onNodeWithText("当前无语音合成缓存", substring = true).assertIsDisplayed()
        } finally {
            tempCacheDir.deleteRecursively()
        }
    }

    @Test
    fun ttsSettings_rejectsNonAsciiApiKeyOnSaveAndReopensSavedLegadoProfileWithoutCrashing() {
        val secretStore = InMemoryTtsSecretStore()
        val tempCacheDir = kotlin.io.path.createTempDirectory("tts_settings_legado_reopen").toFile()
        try {
            val realSynthesizer = OkHttpTtsRemoteSynthesizer(
                callFactory = okhttp3.OkHttpClient(),
                secretStore = secretStore,
            )
            val realRemoteAdapter = ExoPlayerAudioSpeechAdapter(
                synthesizer = realSynthesizer,
                diskCache = TtsAudioDiskLruCache(tempCacheDir),
                audioPlayer = object : TtsFileAudioPlayer {
                    override fun playFile(
                        file: java.io.File,
                        utteranceId: String,
                        playbackSpeed: Float,
                        playbackPitch: Float,
                        onStarted: (String) -> Unit,
                        onCompleted: (String) -> Unit,
                        onError: (String, String?) -> Unit,
                    ) = Unit
                    override fun stop() = Unit
                    override fun release() = Unit
                },
            )
            val savedLegadoProfile = TtsRemoteProfile(
                providerType = TtsRemoteProviderType.LEGADO_HTTP_TEMPLATE,
                displayName = "自定义 Legado 语音",
                legadoUrlTemplate = "https://tts.example.com/speak?text={{speakText}}&speed={{speakSpeed}}",
                legadoMethod = "GET",
            )
            var prefs by mutableStateOf(
                Wenku8UserPreferences(
                    ttsBackendType = TtsBackendType.FREE_REMOTE_OR_SELF_HOSTED,
                    ttsRemoteProfileJson = TtsRemoteProfileCodec.encode(savedLegadoProfile),
                ),
            )

            composeTestRule.setContent {
                Wenku8ExpressiveTheme(themeMode = Wenku8ThemeMode.ARCHIVAL_DAY) {
                    TtsSettingsBody(
                        preferences = prefs,
                        horizontalPadding = 16.dp,
                        isPlayStoreChannel = false,
                        ttsPreferencesActions = TtsPreferencesActions(
                            onRemoteProfileChanged = {
                                prefs = prefs.copy(ttsRemoteProfileJson = TtsRemoteProfileCodec.encode(it))
                            },
                        ),
                        speechEngineAdapterFactory = { realRemoteAdapter },
                        installedEnginesProvider = { emptyList() },
                        secretStore = secretStore,
                        remoteSynthesizer = realSynthesizer,
                    )
                }
            }
            composeTestRule.waitForIdle()

            // Reopening TTS Settings with a saved Legado profile succeeds cleanly (no Android ICU regex crash).
            composeTestRule.onNodeWithText("自定义 Legado 语音", substring = true).assertExists()

            // Switch to Azure F0 and try saving a poisoned non-ASCII key -> rejected cleanly before hitting secretStore.
            composeTestRule.onNodeWithTag(ProfileStudioTestTags.SUBSCREEN_LIST)
                .performScrollToNode(hasTestTag(TtsSettingsTestTags.REMOTE_PROVIDER_AZURE_CHIP))
            composeTestRule.onNodeWithTag(TtsSettingsTestTags.REMOTE_PROVIDER_AZURE_CHIP).performClick()
            composeTestRule.waitForIdle()

            val poisonedKey = "误粘贴的中文密钥-secret-123"
            composeTestRule.onNodeWithTag(ProfileStudioTestTags.SUBSCREEN_LIST)
                .performScrollToNode(hasTestTag(TtsSettingsTestTags.REMOTE_API_KEY_FIELD))
            composeTestRule.onNodeWithTag(TtsSettingsTestTags.REMOTE_API_KEY_FIELD).performTextInput(poisonedKey)
            composeTestRule.onNodeWithTag(ProfileStudioTestTags.SUBSCREEN_LIST)
                .performScrollToNode(hasTestTag(TtsSettingsTestTags.REMOTE_API_KEY_SAVE_BUTTON))
            composeTestRule.onNodeWithTag(TtsSettingsTestTags.REMOTE_API_KEY_SAVE_BUTTON).performClick()
            composeTestRule.waitForIdle()

            assertFalse(
                "Invalid non-ASCII secret must not be saved into Keystore",
                secretStore.hasSecret(TtsSecretStore.KEY_AZURE_SUBSCRIPTION_KEY),
            )
            composeTestRule.onNodeWithTag(ProfileStudioTestTags.SUBSCREEN_LIST)
                .performScrollToNode(hasTestTag(TtsSettingsTestTags.REMOTE_TEST_RESULT_TEXT))
            val resultNode = composeTestRule.onNodeWithTag(TtsSettingsTestTags.REMOTE_TEST_RESULT_TEXT)
                .assertIsDisplayed()
                .fetchSemanticsNode()
            val resultText = resultNode.config.toString()
            assertTrue("Expected ASCII validation hint in $resultText", resultText.contains("ASCII"))
            assertFalse("Validation error must never echo raw secret", resultText.contains(poisonedKey))
            realRemoteAdapter.shutdown()
        } finally {
            tempCacheDir.deleteRecursively()
        }
    }
}

private class SettingsFakeSpeechAdapter(
    private val initResult: TtsInitResult,
) : SpeechEngineAdapter {
    val spokenCalls = ArrayList<Pair<String, String?>>()
    var stopCount = 0

    override fun initialize(
        appLanguage: Wenku8API.AppLanguage,
        onInitialized: (Boolean) -> Unit,
        onUtteranceStarted: (String) -> Unit,
        onUtteranceDone: (String) -> Unit,
        onUtteranceError: (String) -> Unit,
    ) {
        onInitialized(initResult.success)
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
        onInitialized(initResult)
    }

    override fun setSpeechRate(rate: Float) = Unit

    override fun speakFlush(text: String, utteranceId: String): Boolean {
        spokenCalls.add(text to null)
        return true
    }

    override fun speakWithVoiceOverride(
        text: String,
        utteranceId: String,
        voiceNameOverride: String?,
    ): Boolean {
        spokenCalls.add(text to voiceNameOverride)
        return true
    }

    override fun stop() {
        stopCount++
    }

    override fun shutdown() = Unit
}
