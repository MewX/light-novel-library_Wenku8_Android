package org.mewx.wenku8.util

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mewx.wenku8.api.Wenku8Error
import org.mewx.wenku8.data.remote.parser.WenkuXmlParsers
import org.mewx.wenku8.data.remote.transport.RelayPostResult
import org.mewx.wenku8.data.remote.transport.WenkuTransport
import org.mewx.wenku8.data.repository.AccountAuthGateway
import org.mewx.wenku8.data.repository.DailySignOutcome
import org.mewx.wenku8.data.repository.LoginOutcome
import org.mewx.wenku8.data.repository.StoredAccountCredentials
import org.mewx.wenku8.data.repository.UserSessionRepository
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.xmlpull.v1.XmlPullParserException
import java.io.File
import java.nio.charset.StandardCharsets
import java.nio.file.Files

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class TelemetryWrappersTest {

    private class FakeCrashlyticsBackend : CrashReporter.Backend {
        val logs = mutableListOf<String>()
        val exceptions = mutableListOf<Throwable>()
        val stringKeys = mutableMapOf<String, String>()
        val intKeys = mutableMapOf<String, Int>()
        val boolKeys = mutableMapOf<String, Boolean>()

        override fun log(message: String) {
            logs.add(message)
        }

        override fun recordException(throwable: Throwable) {
            exceptions.add(throwable)
        }

        override fun setCustomKey(key: String, value: String) {
            stringKeys[key] = value
        }

        override fun setCustomKey(key: String, value: Int) {
            intKeys[key] = value
        }

        override fun setCustomKey(key: String, value: Boolean) {
            boolKeys[key] = value
        }
    }

    private class FakeAnalyticsBackend : AnalyticsTracker.Backend {
        data class RecordedEvent(val name: String, val params: Map<String, Any>)

        val events = mutableListOf<RecordedEvent>()
        val userProperties = mutableMapOf<String, String?>()

        override fun logEvent(eventName: String, params: Map<String, Any>) {
            events.add(RecordedEvent(eventName, params))
        }

        override fun setUserProperty(name: String, value: String?) {
            userProperties[name] = value
        }
    }

    private lateinit var crashBackend: FakeCrashlyticsBackend
    private lateinit var analyticsBackend: FakeAnalyticsBackend

    @Before
    fun setUp() {
        GoogleServicesHelper.resetForTests()
        CrashReporter.resetForTests()
        AnalyticsTracker.resetForTests()
        crashBackend = FakeCrashlyticsBackend()
        analyticsBackend = FakeAnalyticsBackend()
    }

    @After
    fun tearDown() {
        GoogleServicesHelper.resetForTests()
        CrashReporter.resetForTests()
        AnalyticsTracker.resetForTests()
    }

    @Test
    fun crashReporter_recordsBreadcrumbsKeysAndNonFatalExceptions() {
        CrashReporter.setTestBackend(crashBackend)

        CrashReporter.setScreen("NovelDetailScreen", "enter")
        CrashReporter.setKey(CrashReporter.Keys.NOVEL_AID, 1306)
        CrashReporter.setKey(CrashReporter.Keys.LANGUAGE, "SC")
        CrashReporter.setLoggedIn(true)
        val boom = IllegalStateException("malformed xml")
        CrashReporter.recordException("WenkuXmlParsers.parseNovelFullMeta", boom)

        assertEquals("NovelDetailScreen", crashBackend.stringKeys[CrashReporter.Keys.SCREEN])
        assertEquals("SC", crashBackend.stringKeys[CrashReporter.Keys.LANGUAGE])
        assertEquals(1306, crashBackend.intKeys[CrashReporter.Keys.NOVEL_AID])
        assertEquals(true, crashBackend.boolKeys[CrashReporter.Keys.LOGGED_IN])
        assertEquals(
            listOf("NovelDetailScreen#enter", "WenkuXmlParsers.parseNovelFullMeta"),
            crashBackend.logs,
        )
        assertEquals(listOf(boom), crashBackend.exceptions)
    }

    @Test
    fun crashReporter_ignoresCancellationExceptions() {
        CrashReporter.setTestBackend(crashBackend)

        class CompositionLeftCancellation : CancellationException(
            "The coroutine was canceled because it left the composition",
        )

        CrashReporter.recordException(
            "ProfileSettings.importLegacySaf",
            CancellationException("cancelled"),
        )
        CrashReporter.recordException(
            "ProfileSettings.importLegacySaf",
            CompositionLeftCancellation(),
        )

        assertTrue(crashBackend.logs.isEmpty())
        assertTrue(crashBackend.exceptions.isEmpty())

        val realError = IllegalStateException("storage I/O failure")
        CrashReporter.recordException("ProfileSettings.importLegacySaf", realError)
        assertEquals(listOf("ProfileSettings.importLegacySaf"), crashBackend.logs)
        assertEquals(listOf(realError), crashBackend.exceptions)
    }

    @Test
    fun crashReporter_degradesSafelyWhenFirebaseNotInitialized() {
        // Without a test backend and without FirebaseApp initialized, calls must never throw.
        CrashReporter.setScreen("LatestScreen", "enter")
        CrashReporter.setKey(CrashReporter.Keys.NOVEL_AID, 42)
        CrashReporter.setKey(CrashReporter.Keys.LANGUAGE, null)
        CrashReporter.setLoggedIn(false)
        CrashReporter.recordException("Test.noFirebase", RuntimeException("safe"))
    }

    @Test
    fun googleServicesHelper_cachesResultAndSetsCrashReporterGmsKey() {
        CrashReporter.setTestBackend(crashBackend)
        val context = ApplicationProvider.getApplicationContext<Context>()
        var checkInvocations = 0
        GoogleServicesHelper.setTestAvailabilityOverride {
            checkInvocations++
            true
        }

        assertTrue(GoogleServicesHelper.isGmsAvailable(context))
        assertTrue(GoogleServicesHelper.isGmsAvailable(context))
        assertEquals(1, checkInvocations)
        assertEquals(true, crashBackend.boolKeys[CrashReporter.Keys.GMS_AVAILABLE])
    }

    @Test
    fun analyticsTracker_logsV1CompatibleAndV2EventsWithGa4Sanitization() {
        AnalyticsTracker.setTestBackend(analyticsBackend)

        val longTitle = "A".repeat(150)
        AnalyticsTracker.logScreenView("BookshelfScreen")
        AnalyticsTracker.logViewNovel(aid = 1973, title = longTitle, from = "latest")
        AnalyticsTracker.logSearch(searchTerm = "  刀剑神域  ", mode = "title")
        AnalyticsTracker.logDailyCheckIn(effectiveClick = true, outcome = "success")
        AnalyticsTracker.logLogin(method = "email", success = true)
        AnalyticsTracker.logShareNovel(aid = 1973)
        AnalyticsTracker.logNovelWebOpen(aid = 1973, source = "DETAIL_TOP_BAR")
        AnalyticsTracker.logReaderOpen(
            aid = 1973,
            cid = 88001,
            pageTurnMode = "curl",
            columnMode = "dual",
            startWithTts = false,
            source = "detail",
        )
        AnalyticsTracker.logReaderSessionEnd(aid = 1973, durationSec = 720L)
        AnalyticsTracker.logLegacyMigrationPathSelection(validPath = true)
        AnalyticsTracker.syncUserPreferenceProperties(
            appLanguage = "TC",
            themeMode = "dark",
            readerTurnMode = "curl",
            readerColumnMode = "dual",
            einkModeEnabled = false,
            distributionChannel = "playstore",
        )

        assertEquals(10, analyticsBackend.events.size)

        val screenEvent = analyticsBackend.events[0]
        assertEquals(AnalyticsTracker.Events.SCREEN_VIEW, screenEvent.name)
        assertEquals("BookshelfScreen", screenEvent.params[AnalyticsTracker.Params.SCREEN_NAME])
        assertEquals("BookshelfScreen", screenEvent.params[AnalyticsTracker.Params.SCREEN_CLASS])

        val viewItem = analyticsBackend.events[1]
        assertEquals(AnalyticsTracker.Events.VIEW_ITEM, viewItem.name)
        assertEquals("1973", viewItem.params[AnalyticsTracker.Params.ITEM_ID])
        assertEquals(
            AnalyticsTracker.MAX_PARAM_VALUE_LENGTH,
            (viewItem.params[AnalyticsTracker.Params.ITEM_NAME] as String).length,
        )
        assertEquals("latest", viewItem.params[AnalyticsTracker.Params.FROM])

        val searchEvent = analyticsBackend.events[2]
        assertEquals(AnalyticsTracker.Events.SEARCH, searchEvent.name)
        assertEquals("刀剑神域", searchEvent.params[AnalyticsTracker.Params.SEARCH_TERM])
        assertEquals("title", searchEvent.params[AnalyticsTracker.Params.SEARCH_MODE])

        val checkInEvent = analyticsBackend.events[3]
        assertEquals(AnalyticsTracker.Events.DAILY_CHECK_IN, checkInEvent.name)
        assertEquals("true", checkInEvent.params[AnalyticsTracker.Params.EFFECTIVE_CLICK])
        assertEquals("success", checkInEvent.params[AnalyticsTracker.Params.OUTCOME])

        val loginEvent = analyticsBackend.events[4]
        assertEquals(AnalyticsTracker.Events.LOGIN, loginEvent.name)
        assertEquals("email", loginEvent.params[AnalyticsTracker.Params.METHOD])
        assertEquals("true", loginEvent.params[AnalyticsTracker.Params.SUCCESS])

        val shareEvent = analyticsBackend.events[5]
        assertEquals(AnalyticsTracker.Events.SHARE, shareEvent.name)
        assertEquals("novel", shareEvent.params[AnalyticsTracker.Params.CONTENT_TYPE])
        assertEquals("1973", shareEvent.params[AnalyticsTracker.Params.ITEM_ID])

        val webOpenEvent = analyticsBackend.events[6]
        assertEquals(AnalyticsTracker.Events.NOVEL_WEB_OPEN, webOpenEvent.name)
        assertEquals("1973", webOpenEvent.params[AnalyticsTracker.Params.ITEM_ID])
        assertEquals("detail_top_bar", webOpenEvent.params[AnalyticsTracker.Params.SOURCE])

        val readerOpen = analyticsBackend.events[7]
        assertEquals(AnalyticsTracker.Events.READER_OPEN, readerOpen.name)
        assertEquals("curl", readerOpen.params[AnalyticsTracker.Params.PAGE_TURN_MODE])
        assertEquals("dual", readerOpen.params[AnalyticsTracker.Params.COLUMN_MODE])

        val readerEnd = analyticsBackend.events[8]
        assertEquals(AnalyticsTracker.Events.READER_SESSION_END, readerEnd.name)
        assertEquals(720L, readerEnd.params[AnalyticsTracker.Params.DURATION_SEC])

        val migrationPath = analyticsBackend.events[9]
        assertEquals(AnalyticsTracker.Events.SAVE_MIGRATION_PATH_SELECTION, migrationPath.name)
        assertEquals("true", migrationPath.params[AnalyticsTracker.Params.VALID_PATH])

        assertEquals("TC", analyticsBackend.userProperties[AnalyticsTracker.UserProperties.APP_LANGUAGE])
        assertEquals("dark", analyticsBackend.userProperties[AnalyticsTracker.UserProperties.THEME_MODE])
        assertEquals("playstore", analyticsBackend.userProperties[AnalyticsTracker.UserProperties.DISTRIBUTION_CHANNEL])
    }

    @Test
    fun analyticsTracker_dropsInvalidIdsBlankInputsAndNoOpsWithoutGms() {
        AnalyticsTracker.setTestBackend(analyticsBackend)

        AnalyticsTracker.logScreenView("   ")
        AnalyticsTracker.logViewNovel(aid = 0, title = "Invalid", from = "latest")
        AnalyticsTracker.logSearch(searchTerm = "   ", mode = "title")
        AnalyticsTracker.logReaderSessionEnd(aid = 10, durationSec = 0L)
        AnalyticsTracker.logBookshelfRemove(count = 0, source = "bookshelf")
        AnalyticsTracker.logNovelWebOpen(aid = 0, source = "detail_top_bar")
        assertTrue(analyticsBackend.events.isEmpty())

        // Without backend and with GMS disabled, initialize + log must safely no-op.
        AnalyticsTracker.resetForTests()
        val context = ApplicationProvider.getApplicationContext<Context>()
        GoogleServicesHelper.setTestAvailabilityOverride { false }
        assertFalse(GoogleServicesHelper.isGmsAvailable(context))
        AnalyticsTracker.initialize(context)
        AnalyticsTracker.logScreenView("LatestScreen")
        AnalyticsTracker.setUserProperty(AnalyticsTracker.UserProperties.THEME_MODE, "light")
    }

    @Test
    fun analyticsTracker_logsReaderSettingsEntryPointsPanelsAndTtsLifecycleEvents() {
        AnalyticsTracker.setTestBackend(analyticsBackend)

        AnalyticsTracker.logSettingsSectionOpen("READER_TYPOGRAPHY", "profile_menu")
        AnalyticsTracker.logSettingsSectionOpen("TTS_SETTINGS", "reader_tts_bar")
        AnalyticsTracker.logReaderPanelOpen("typography", "reader_menu")
        AnalyticsTracker.logReaderSettingChange("page_turn_mode", "CONTINUOUS_SCROLL", "in_reader_sheet")
        AnalyticsTracker.logReaderSettingChange("column_mode", "DUAL_COLUMN", "profile_reader_settings")
        AnalyticsTracker.logReaderAction("paragraph_read_from_here", "paragraph_menu")
        AnalyticsTracker.logTtsSessionStart(
            source = "long_press_paragraph",
            backendType = "FREE_REMOTE_OR_SELF_HOSTED",
            engineCategory = "OFFICIAL_FREE",
            dualVoiceEnabled = true,
            dialogueGenderDetectEnabled = true,
            textCleaningEnabled = true,
            mediaSkipAction = "CHAPTER",
        )
        AnalyticsTracker.logTtsEngineFallback("OFFICIAL_FREE", "SYSTEM_OEM", "circuit_breaker")
        AnalyticsTracker.logTtsEngineError("MISSING_CHINESE_DATA", "SYSTEM", "OFFICIAL_FREE")
        AnalyticsTracker.logTtsEngineError("NONE", "SYSTEM", "OFFICIAL_FREE") // ignored
        AnalyticsTracker.logTtsSessionEnd(
            durationSec = 185L,
            utterancesSpoken = 24,
            chaptersCrossed = 2,
            backendType = "SYSTEM",
            hadFallback = true,
            endReason = "sleep_timer",
        )
        AnalyticsTracker.logTtsSettingChange("media_skip_action", "CHAPTER", "tts_settings")
        AnalyticsTracker.logTtsOnboardingAction("playstore", "install_google_tts")
        AnalyticsTracker.syncUserPreferenceProperties(
            appLanguage = "SC",
            themeMode = "classic_blue",
            readerTurnMode = "slide",
            readerColumnMode = "single_column",
            einkModeEnabled = false,
            distributionChannel = "default",
            readerPaperPreset = "parchment",
            readerFontSizeSp = 22,
            ttsBackendType = "system",
            ttsMediaSkipAction = "chapter",
            ttsDualVoiceEnabled = true,
        )

        val settingsOpenEvents = analyticsBackend.events.filter { it.name == AnalyticsTracker.Events.SETTINGS_SECTION_OPEN }
        assertEquals(2, settingsOpenEvents.size)
        assertEquals("reader_typography", settingsOpenEvents[0].params[AnalyticsTracker.Params.SECTION])
        assertEquals("profile_menu", settingsOpenEvents[0].params[AnalyticsTracker.Params.ENTRY_POINT])
        assertEquals("tts_settings", settingsOpenEvents[1].params[AnalyticsTracker.Params.SECTION])
        assertEquals("reader_tts_bar", settingsOpenEvents[1].params[AnalyticsTracker.Params.ENTRY_POINT])

        val settingChanges = analyticsBackend.events.filter { it.name == AnalyticsTracker.Events.READER_SETTING_CHANGE }
        assertEquals(2, settingChanges.size)
        assertEquals("in_reader_sheet", settingChanges[0].params[AnalyticsTracker.Params.SOURCE])
        assertEquals("continuous_scroll", settingChanges[0].params[AnalyticsTracker.Params.VALUE])
        assertEquals("profile_reader_settings", settingChanges[1].params[AnalyticsTracker.Params.SOURCE])

        val ttsStart = analyticsBackend.events.first { it.name == AnalyticsTracker.Events.TTS_SESSION_START }
        assertEquals("true", ttsStart.params[AnalyticsTracker.Params.DUAL_VOICE])
        assertEquals("true", ttsStart.params[AnalyticsTracker.Params.DIALOGUE_GENDER])
        assertEquals("chapter", ttsStart.params[AnalyticsTracker.Params.MEDIA_SKIP_ACTION])

        val ttsEnd = analyticsBackend.events.first { it.name == AnalyticsTracker.Events.TTS_SESSION_END }
        assertEquals(185L, ttsEnd.params[AnalyticsTracker.Params.DURATION_SEC])
        assertEquals(24, ttsEnd.params[AnalyticsTracker.Params.UTTERANCES_SPOKEN])
        assertEquals(2, ttsEnd.params[AnalyticsTracker.Params.CHAPTERS_CROSSED])
        assertEquals("sleep_timer", ttsEnd.params[AnalyticsTracker.Params.END_REASON])

        val ttsErrors = analyticsBackend.events.filter { it.name == AnalyticsTracker.Events.TTS_ENGINE_ERROR }
        assertEquals(1, ttsErrors.size)
        assertEquals("missing_chinese_data", ttsErrors[0].params[AnalyticsTracker.Params.DIAGNOSTIC_REASON])

        assertEquals("parchment", analyticsBackend.userProperties[AnalyticsTracker.UserProperties.READER_PAPER_PRESET])
        assertEquals("large", analyticsBackend.userProperties[AnalyticsTracker.UserProperties.READER_FONT_SIZE_BUCKET])
        assertEquals("chapter", analyticsBackend.userProperties[AnalyticsTracker.UserProperties.TTS_MEDIA_SKIP_ACTION])
        assertEquals("true", analyticsBackend.userProperties[AnalyticsTracker.UserProperties.TTS_DUAL_VOICE])
    }

    @Test
    fun xmlParsers_recordNonFatalExceptionsIntoCrashReporter() {
        CrashReporter.setTestBackend(crashBackend)

        // Malformed XML must return null/empty safely while reporting a non-fatal exception.
        val meta = WenkuXmlParsers.parseNovelFullMeta("<package><metadata><data></package>")
        val volumes = WenkuXmlParsers.parseVolumeTocList("<package><volume vid=\"1\"><chapter></volume></package>")

        assertEquals(null, meta)
        assertTrue(volumes.isEmpty())
        assertTrue(crashBackend.logs.contains("WenkuXmlParsers.parseNovelFullMeta"))
        assertTrue(crashBackend.logs.contains("WenkuXmlParsers.parseVolumeTocList"))
        assertEquals(2, crashBackend.exceptions.size)
    }

    @Test
    fun reviewReplyParser_recoveredMalformedXml_doesNotRecordANonFatal() {
        CrashReporter.setTestBackend(crashBackend)

        // Repaired by restoring the `]]>` closer, then parsed strictly.
        val repaired = WenkuXmlParsers.parseReviewReplyPage(
            """
            <metadata>
              <item timestamp='20251231015321'>
                <user uid='1001'><![CDATA[UserA]]></user>
                <content><![CDATA[示例内容羃]></content>
              </item>
            </metadata>
            """.trimIndent(),
        )
        // Not repairable: only the lenient fallback can read it.
        val lenient = WenkuXmlParsers.parseReviewReplyPage(
            """
            <metadata>
              <item timestamp='20251231015321'>
                <user uid='1001'>UserA</user>
                <content>no closing tag</user>
              </item>
            </metadata>
            """.trimIndent(),
        )

        assertNotNull(repaired)
        assertNotNull(lenient)
        assertTrue(crashBackend.exceptions.isEmpty())
        assertEquals(
            listOf(
                "WenkuXmlParsers.parseReviewReplyPage recovered malformed XML",
                "WenkuXmlParsers.parseReviewReplyPage recovered malformed XML",
            ),
            crashBackend.logs,
        )
    }

    @Test
    fun reviewReplyParser_unrecoverableMalformedXml_stillRecordsANonFatal() {
        CrashReporter.setTestBackend(crashBackend)

        val page = WenkuXmlParsers.parseReviewReplyPage("<feed><entry><item>foo</feed>")

        assertNull(page)
        assertEquals(listOf("WenkuXmlParsers.parseReviewReplyPage"), crashBackend.logs)
        assertEquals(1, crashBackend.exceptions.size)
        assertTrue(crashBackend.exceptions[0] is XmlPullParserException)
    }

    @Test
    fun reviewThreadListParser_recoveredAndUnrecoverableMalformedXml_respectTelemetryContract() {
        CrashReporter.setTestBackend(crashBackend)

        val repaired = WenkuXmlParsers.parseReviewThreadListPage(
            """
            <metadata>
              <item rid='79800' posttime='20251231015321' replies='1' replytime='20251231015321'>
                <user uid='1001'><![CDATA[用户名筣]></user>
                <content><![CDATA[正常标题]]></content>
              </item>
            </metadata>
            """.trimIndent(),
        )
        val lenient = WenkuXmlParsers.parseReviewThreadListPage(
            """
            <metadata>
              <item rid='79801' posttime='20251231015321' replies='2' replytime='20251231015321'>
                <user uid='1002'>UserB</user>
                <content>no closing tag</user>
              </item>
            </metadata>
            """.trimIndent(),
        )

        assertNotNull(repaired)
        assertNotNull(lenient)
        assertTrue(crashBackend.exceptions.isEmpty())
        assertEquals(
            listOf(
                "WenkuXmlParsers.parseReviewThreadListPage recovered malformed XML",
                "WenkuXmlParsers.parseReviewThreadListPage recovered malformed XML",
            ),
            crashBackend.logs,
        )

        val unrecoverable = WenkuXmlParsers.parseReviewThreadListPage("<feed><entry><item rid='1'>foo</feed>")
        assertNull(unrecoverable)
        assertEquals(1, crashBackend.exceptions.size)
        assertTrue(crashBackend.exceptions[0] is XmlPullParserException)
        assertEquals("WenkuXmlParsers.parseReviewThreadListPage", crashBackend.logs.last())
    }

    @Test
    fun xmlParsers_upstreamHtmlErrorPages_returnNullOrEmptyWithoutRecordingNonFatals() {
        CrashReporter.setTestBackend(crashBackend)

        val nginx502 = """
            <html>
            <head><title>502 Bad Gateway</title></head>
            <body>
            <center><h1>502 Bad Gateway</h1></center>
            <hr><center>nginx</center>
            </body>
            </html>
        """.trimIndent()
        val cloudflareHtml = "<!DOCTYPE html><html><body><hr><metadata><item rid='1'>x</body></html>"

        for (html in listOf(nginx502, cloudflareHtml)) {
            assertNull(WenkuXmlParsers.parseNovelFullMeta(html))
            assertTrue(WenkuXmlParsers.parseVolumeTocList(html).isEmpty())
            assertNull(WenkuXmlParsers.parseNovelListWithInfo(html))
            assertNull(WenkuXmlParsers.parseCloudBookshelfList(html))
            assertNull(WenkuXmlParsers.parseCloudBookshelfAidList(html))
            assertNull(WenkuXmlParsers.parseNovelShortInfoUpdate(html))
            assertNull(WenkuXmlParsers.parseSearchResultAidList(html))
            assertNull(WenkuXmlParsers.parseUserInfo(html))
            assertNull(WenkuXmlParsers.parseDailySignResult(html))
            assertNull(WenkuXmlParsers.parseReviewThreadListPage(html))
            assertNull(WenkuXmlParsers.parseReviewReplyPage(html))
        }

        assertTrue("Expected upstream HTML errors must not record Crashlytics non-fatals", crashBackend.exceptions.isEmpty())
        assertTrue("Expected upstream HTML errors must not emit exception logs", crashBackend.logs.isEmpty())
    }

    @Test
    fun userSessionRepository_emitsZeroPiiLoginCheckInAndLogoutEvents() = runTest {
        AnalyticsTracker.setTestBackend(analyticsBackend)
        val rootDir: File = Files.createTempDirectory("telemetry_session_test").toFile()
        var signedToday = false
        try {
            val transport = object : WenkuTransport {
                override val isEndpointConfigured: Boolean = true

                override suspend fun postSealedAction(
                    rawActionQuery: String,
                    isIdempotentReadOnly: Boolean,
                ): RelayPostResult {
                    val body = when {
                        rawActionQuery.startsWith("login:") -> "1"
                        rawActionQuery == "userinfo" -> """
                            <?xml version="1.0" encoding="utf-8"?>
                            <metadata>
                                <uname>Alice</uname>
                                <nickname>AliceNick</nickname>
                                <score>${if (signedToday) 102 else 100}</score>
                                <experience>250</experience>
                                <rank>普通会员</rank>
                            </metadata>
                        """.trimIndent()
                        rawActionQuery == "sign" -> {
                            if (signedToday) {
                                "9"
                            } else {
                                signedToday = true
                                "1"
                            }
                        }
                        rawActionQuery == "logout" -> "1"
                        else -> "0"
                    }
                    return RelayPostResult.Success(body.toByteArray(StandardCharsets.UTF_8))
                }
            }
            val authGateway = object : AccountAuthGateway {
                override val isAuthConfigured: Boolean = true
                override val baseUrlOrEmpty: String = "https://example.test"
                override val registerUrlOrEmpty: String = "https://example.test/register"
                override fun loginQuery(identifier: String, password: String): String = "login:$identifier"
                override fun logoutQuery(): String = "logout"
                override fun userInfoQuery(): String = "userinfo"
                override fun userSignQuery(): String = "sign"
                override fun avatarUrlForUid(uid: Int): String = ""
                override fun mapServerErrorCode(rawCode: Int): Wenku8Error.ErrorCode = when (rawCode) {
                    1 -> Wenku8Error.ErrorCode.SYSTEM_1_SUCCEEDED
                    9 -> Wenku8Error.ErrorCode.SYSTEM_9_SIGN_FAILED
                    else -> Wenku8Error.ErrorCode.ERROR_DEFAULT
                }
                override fun decodeCertBlob(rawCertContent: String): StoredAccountCredentials? = null
                override fun encodeCertBlob(identifier: String, password: String): String = "encoded"
                override fun syncInMemoryCredentials(identifier: String, password: String) {}
                override fun clearInMemorySession() {}
            }

            val repo = UserSessionRepository(
                transport = transport,
                assetRootsProvider = { listOf(rootDir) },
                authGateway = authGateway,
            )

            val loginOutcome = repo.loginWithCredentials("alice@example.com", "secretPass123")
            assertTrue(loginOutcome is LoginOutcome.Success)

            val firstSign = repo.performDailySignIn()
            assertTrue(firstSign is DailySignOutcome.SignedAndRefreshed)

            val secondSign = repo.performDailySignIn()
            assertTrue(secondSign is DailySignOutcome.AlreadySignedOrRefused)

            repo.logout()

            val loginEvent = analyticsBackend.events.first { it.name == AnalyticsTracker.Events.LOGIN }
            assertEquals("email", loginEvent.params[AnalyticsTracker.Params.METHOD])
            assertEquals("true", loginEvent.params[AnalyticsTracker.Params.SUCCESS])
            // Ensure zero PII (email/password/username) ever appears in any Analytics parameter
            val allParamValues = analyticsBackend.events.flatMap { it.params.values.map(Any::toString) }
            assertFalse(allParamValues.any { it.contains("alice", ignoreCase = true) || it.contains("secret") })

            val checkIns = analyticsBackend.events.filter { it.name == AnalyticsTracker.Events.DAILY_CHECK_IN }
            assertEquals(2, checkIns.size)
            assertEquals("true", checkIns[0].params[AnalyticsTracker.Params.EFFECTIVE_CLICK])
            assertEquals("success", checkIns[0].params[AnalyticsTracker.Params.OUTCOME])
            assertEquals("false", checkIns[1].params[AnalyticsTracker.Params.EFFECTIVE_CLICK])
            assertEquals("already_signed", checkIns[1].params[AnalyticsTracker.Params.OUTCOME])

            assertTrue(analyticsBackend.events.any { it.name == AnalyticsTracker.Events.LOGOUT })
        } finally {
            rootDir.deleteRecursively()
        }
    }
}
