package org.mewx.wenku8.tts

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import okio.Buffer
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.mewx.wenku8.api.Wenku8API
import org.mewx.wenku8.reader.engine.ChapterAst
import org.mewx.wenku8.reader.engine.ChapterBlock
import org.mewx.wenku8.ui.reader.ReaderTtsController
import org.mewx.wenku8.ui.reader.SpeechEngineAdapter
import org.mewx.wenku8.ui.reader.TtsUtteranceItem
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.net.InetAddress
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class TtsRemoteAudioAndCacheTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun secretVaultNeverWritesPlaintextToDiskWhenKeystoreIsAbsent() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val vault = AndroidKeystoreTtsSecretVault(context)
        vault.clearAll()

        vault.putSecret(TtsSecretStore.KEY_AZURE_SUBSCRIPTION_KEY, "  az-secret-key-9988  ")
        assertTrue(vault.hasSecret(TtsSecretStore.KEY_AZURE_SUBSCRIPTION_KEY))
        assertEquals("az-secret-key-9988", vault.getSecret(TtsSecretStore.KEY_AZURE_SUBSCRIPTION_KEY))

        val prefs = context.getSharedPreferences(AndroidKeystoreTtsSecretVault.PREFS_NAME, Context.MODE_PRIVATE)
        val rawStored = prefs.getString(TtsSecretStore.KEY_AZURE_SUBSCRIPTION_KEY, null).orEmpty()
        assertFalse(
            "API key must NEVER be persisted in plaintext in SharedPreferences",
            rawStored.contains("az-secret-key-9988"),
        )

        vault.clearSecret(TtsSecretStore.KEY_AZURE_SUBSCRIPTION_KEY)
        assertFalse(vault.hasSecret(TtsSecretStore.KEY_AZURE_SUBSCRIPTION_KEY))
        assertEquals("", vault.getSecret(TtsSecretStore.KEY_AZURE_SUBSCRIPTION_KEY))
    }

    @Test
    fun openAiCompatibleSynthesizerSendsBearerTokenAndJsonPayload() = runBlocking {
        val fakeAudio = byteArrayOf(0x49, 0x44, 0x33, 0x03, 0x00, 0x01, 0x02, 0x03)
        MockWebServer().use { server ->
            server.start(InetAddress.getByName("127.0.0.1"), 0)
            server.enqueue(
                MockResponse.Builder()
                    .code(200)
                    .addHeader("Content-Type", "audio/mpeg")
                    .body(Buffer().write(fakeAudio))
                    .build(),
            )
            server.enqueue(
                MockResponse.Builder()
                    .code(401)
                    .body("Unauthorized")
                    .build(),
            )
            server.enqueue(
                MockResponse.Builder()
                    .code(200)
                    .addHeader("Content-Type", "text/html; charset=utf-8")
                    .body("<html>error</html>")
                    .build(),
            )

            val secrets = InMemoryTtsSecretStore(
                mapOf(TtsSecretStore.KEY_OPENAI_API_KEY to "sk-kokoro-demo-token"),
            )
            val synthesizer = OkHttpTtsRemoteSynthesizer(
                callFactory = OkHttpClient(),
                secretStore = secrets,
                ioDispatcher = Dispatchers.IO,
            )
            val profile = TtsRemotePresets.kokoroCuteFemalePreset().copy(
                openAiBaseUrl = "http://127.0.0.1:${server.port}/v1/audio/speech",
            )
            val req = TtsSynthesisRequest(
                text = "太好啦，我们终于出发了！",
                voiceName = "zf_xiaobei",
                speechRate = 1.15f,
                pitch = 1.08f,
                speechRole = TtsSpeechRole.DIALOGUE_FEMALE,
                appLanguage = Wenku8API.AppLanguage.SC,
                profile = profile,
            )

            val ok = synthesizer.synthesize(req)
            assertTrue(ok is TtsSynthesisResult.Success)
            val success = ok as TtsSynthesisResult.Success
            assertArrayEquals(fakeAudio, success.audioBytes)
            assertEquals("mp3", success.fileExtension)

            val recorded = server.takeRequest()
            assertEquals("POST", recorded.method)
            assertEquals("Bearer sk-kokoro-demo-token", recorded.headers["Authorization"])
            val bodyText = recorded.body?.utf8().orEmpty()
            assertTrue(bodyText.contains("\"model\":\"kokoro\""))
            assertTrue(bodyText.contains("\"voice\":\"zf_xiaobei\""))
            assertTrue(bodyText.contains("太好啦，我们终于出发了！"))

            val authFail = synthesizer.synthesize(req)
            assertTrue(authFail is TtsSynthesisResult.Failure)
            assertTrue((authFail as TtsSynthesisResult.Failure).isAuthOrConfigError)
            assertEquals(401, authFail.httpCode)

            val htmlReject = synthesizer.synthesize(req)
            assertTrue(htmlReject is TtsSynthesisResult.Failure)
            assertTrue((htmlReject as TtsSynthesisResult.Failure).reason.contains("未返回音频流"))
        }
    }

    @Test
    fun azureSsmlEscapesSpecialXmlCharactersAndValidatesMissingKey() = runBlocking {
        val ssml = AzureSsmlBuilder.build(
            text = "「你 & 我 <真的> 要去\"魔王城\"吗？」",
            voiceName = "zh-CN-XiaoyiNeural",
            speechRate = 1.2f,
            pitch = 1.1f,
            style = "cheerful",
            appLanguage = Wenku8API.AppLanguage.SC,
        )
        assertTrue(ssml.contains("xml:lang='zh-CN'"))
        assertTrue(ssml.contains("<voice name='zh-CN-XiaoyiNeural'>"))
        assertTrue(ssml.contains("<mstts:express-as style='cheerful'>"))
        assertTrue(ssml.contains("<prosody rate='+20%' pitch='+10%'>"))
        assertTrue(ssml.contains("&amp;"))
        assertTrue(ssml.contains("&lt;真的&gt;"))
        assertTrue(ssml.contains("&quot;魔王城&quot;"))

        val tcSsml = AzureSsmlBuilder.build(
            text = "早安！",
            voiceName = "zh-TW-HsiaoChenNeural",
            speechRate = 1.0f,
            pitch = 1.0f,
            style = "general",
            appLanguage = Wenku8API.AppLanguage.TC,
        )
        assertTrue(tcSsml.contains("xml:lang='zh-TW'"))
        assertFalse(tcSsml.contains("mstts:express-as"))

        // Missing Azure key fails immediately with zero network traffic.
        val synthesizer = OkHttpTtsRemoteSynthesizer(OkHttpClient(), InMemoryTtsSecretStore())
        val res = synthesizer.synthesize(
            TtsSynthesisRequest(
                text = "测试",
                voiceName = "zh-CN-XiaoyiNeural",
                speechRate = 1.0f,
                pitch = 1.0f,
                speechRole = TtsSpeechRole.DIALOGUE_FEMALE,
                appLanguage = Wenku8API.AppLanguage.SC,
                profile = TtsRemotePresets.azureF0CuteXiaoyiPreset(),
            ),
        )
        assertTrue(res is TtsSynthesisResult.Failure)
        assertTrue((res as TtsSynthesisResult.Failure).isAuthOrConfigError)
        assertTrue(res.reason.contains("Azure"))
    }

    @Test
    fun legadoImporterRejectsJsScriptsAndRendersSafeDeclarativeTemplate() = runBlocking {
        // 1. JS injection / dynamic scripts MUST be rejected strictly.
        val jsPayload = """
            {
              "name": "Malicious JS TTS",
              "url": "@js:java.ajax('https://evil.example/tts')"
            }
        """.trimIndent()
        val rejected = LegadoHttpTtsImporter.parseSafeProfile(jsPayload)
        assertNull(rejected.profile)
        assertNotNull(rejected.errorMessage)
        assertTrue(rejected.errorMessage!!.contains("@js:"))

        val tagJsPayload = """{"name":"Script","url":"https://tts.example/api?q=<js>1+1</js>"}"""
        assertNull(LegadoHttpTtsImporter.parseSafeProfile(tagJsPayload).profile)

        // 2. Pure declarative POST Legado JSON works end-to-end against MockWebServer.
        val wavBytes = byteArrayOf(0x52, 0x49, 0x46, 0x46, 0x10, 0x00, 0x00, 0x00)
        MockWebServer().use { server ->
            server.start(InetAddress.getByName("127.0.0.1"), 0)
            server.enqueue(
                MockResponse.Builder()
                    .code(200)
                    .addHeader("Content-Type", "audio/wav")
                    .body(Buffer().write(wavBytes))
                    .build(),
            )

            val safeJson = """
                [
                  {
                    "name": "本地自建开源模板",
                    "url": "http://127.0.0.1:${server.port}/tts,{\"method\":\"POST\",\"body\":\"{\\\"text\\\":\\\"{{speakTextJsonEscaped}}\\\",\\\"speed\\\":{{speakSpeed}},\\\"voice\\\":\\\"{{voice}}\\\"}\"}"
                  }
                ]
            """.trimIndent()
            val parsed = LegadoHttpTtsImporter.parseSafeProfile(safeJson)
            assertNull(parsed.errorMessage)
            val profile = parsed.profile!!.copy(legadoVoice = "zf_xiaoyi")

            val secrets = InMemoryTtsSecretStore(
                mapOf(TtsSecretStore.KEY_LEGADO_AUTH_HEADER to "Bearer legado-local-secret"),
            )
            val synthesizer = OkHttpTtsRemoteSynthesizer(OkHttpClient(), secrets)
            val res = synthesizer.synthesize(
                TtsSynthesisRequest(
                    text = "她说\"早安\"",
                    voiceName = "zf_xiaoyi",
                    speechRate = 1.2f,
                    pitch = 1.0f,
                    speechRole = TtsSpeechRole.DIALOGUE_FEMALE,
                    appLanguage = Wenku8API.AppLanguage.SC,
                    profile = profile,
                ),
            )
            assertTrue(res is TtsSynthesisResult.Success)
            assertEquals("wav", (res as TtsSynthesisResult.Success).fileExtension)

            val recorded = server.takeRequest()
            assertEquals("POST", recorded.method)
            assertEquals("Bearer legado-local-secret", recorded.headers["Authorization"])
            val body = recorded.body?.utf8().orEmpty()
            assertTrue(body.contains("\"speed\":12"))
            assertTrue(body.contains("\"voice\":\"zf_xiaoyi\""))
            assertTrue(body.contains("她说\\\"早安\\\""))
        }
    }

    @Test
    fun diskLruCacheEvictsOldestFilesAndNeverIncludesSecretsInKeys() {
        val dir = tempFolder.newFolder("tts_lru_test")
        val cache = TtsAudioDiskLruCache(cacheDir = dir, maxBytes = 64L)
        val profile = TtsRemotePresets.kokoroCuteFemalePreset()

        val req1 = TtsSynthesisRequest("句一", "zf_xiaoyi", 1.0f, 1.0f, TtsSpeechRole.NARRATION, Wenku8API.AppLanguage.SC, profile)
        val req2 = TtsSynthesisRequest("句二", "zf_xiaobei", 1.0f, 1.0f, TtsSpeechRole.DIALOGUE_FEMALE, Wenku8API.AppLanguage.SC, profile)
        val req3 = TtsSynthesisRequest("句三", "zm_yunxi", 1.0f, 1.0f, TtsSpeechRole.DIALOGUE_MALE, Wenku8API.AppLanguage.SC, profile)

        val k1 = cache.computeCacheKey(req1)
        val k2 = cache.computeCacheKey(req2)
        val k3 = cache.computeCacheKey(req3)
        assertNotEquals(k1, k2)

        val f1 = cache.put(k1, "mp3", ByteArray(30) { 1 })
        f1.setLastModified(1_000L)
        val f2 = cache.put(k2, "mp3", ByteArray(30) { 2 })
        f2.setLastModified(2_000L)
        assertEquals(60L, cache.totalSizeBytes())

        // Touch k1 so k2 becomes the least-recently-used file.
        assertNotNull(cache.get(k1))
        f1.setLastModified(5_000L)

        // Adding k3 (30 bytes) pushes total to 90 > 64 -> k2 must be evicted, k1 and k3 retained.
        cache.put(k3, "mp3", ByteArray(30) { 3 })
        assertTrue(cache.totalSizeBytes() <= 64L)
        assertNull("LRU entry k2 should be evicted", cache.get(k2))
        assertNotNull("Recently accessed entry k1 should stay cached", cache.get(k1))
        assertNotNull("Newly inserted entry k3 should stay cached", cache.get(k3))
        assertTrue(dir.listFiles()?.none { it.name.endsWith(".tmp") } == true)
    }

    @Test
    fun lookAheadPrefetchServesSubsequentUtterancesFromCacheWithZeroDuplicateHttpCalls() = runBlocking {
        val synthCalls = AtomicInteger(0)
        val requestedVoices = CopyOnWriteArrayList<String>()
        val fakeSynth = object : TtsRemoteAudioSynthesizer {
            override fun validateProfile(profile: TtsRemoteProfile): String? = null

            override suspend fun synthesize(request: TtsSynthesisRequest): TtsSynthesisResult {
                synthCalls.incrementAndGet()
                requestedVoices.add("${request.text}|${request.voiceName}")
                return TtsSynthesisResult.Success(
                    audioBytes = ("AUDIO:" + request.text).toByteArray(),
                    mimeType = "audio/mpeg",
                    fileExtension = "mp3",
                )
            }
        }
        val playedIds = CopyOnWriteArrayList<String>()
        val fakePlayer = object : TtsFileAudioPlayer {
            override fun playFile(
                file: File,
                utteranceId: String,
                playbackSpeed: Float,
                playbackPitch: Float,
                onStarted: (String) -> Unit,
                onCompleted: (String) -> Unit,
                onError: (String, String?) -> Unit,
            ) {
                playedIds.add(utteranceId)
                onStarted(utteranceId)
                onCompleted(utteranceId)
            }

            override fun stop() = Unit
            override fun release() = Unit
        }

        val cache = TtsAudioDiskLruCache(tempFolder.newFolder("prefetch_cache"))
        val adapter = ExoPlayerAudioSpeechAdapter(
            synthesizer = fakeSynth,
            diskCache = cache,
            audioPlayer = fakePlayer,
            ioDispatcher = Dispatchers.IO,
        )
        val config = TtsPlaybackConfig(
            backendType = TtsBackendType.FREE_REMOTE_OR_SELF_HOSTED,
            preferredVoiceName = "cmn-cn-x-ccc-local", // Local Android voice MUST NOT leak into remote calls!
            dualVoiceEnabled = true,
            remoteProfile = TtsRemotePresets.kokoroCuteFemalePreset(),
        )
        var initResult: TtsInitResult? = null
        val completed = CopyOnWriteArrayList<String>()
        adapter.initializeConfigured(
            appLanguage = Wenku8API.AppLanguage.SC,
            config = config,
            onInitialized = { initResult = it },
            onUtteranceStarted = {},
            onUtteranceDone = { completed.add(it) },
            onUtteranceError = {},
        )
        assertTrue(initResult!!.success)

        val u1 = TtsUtteranceItem(0, 0, "少女轻轻一笑。", "少女轻轻一笑。", 0, 7, TtsSpeechRole.NARRATION)
        val u2 = TtsUtteranceItem(1, 0, "「早安，前辈！」", "早安，前辈！", 7, 15, TtsSpeechRole.DIALOGUE_FEMALE)
        val u3 = TtsUtteranceItem(2, 1, "「早安。」", "早安。", 0, 5, TtsSpeechRole.DIALOGUE_MALE)

        // Prefetch next 2 utterances first.
        adapter.prefetchUpcomingUtterances(listOf(u2, u3), Wenku8API.AppLanguage.SC, config)
        var waitCycles = 0
        while (synthCalls.get() < 2 && waitCycles++ < 50) delay(20)
        assertEquals(2, synthCalls.get())

        // Now speak u2 and u3 — both must hit disk cache with ZERO extra synthesize() calls!
        assertTrue(adapter.speakUtterance(u2, "utt_2", "cmn-cn-x-ccc-local", 1.08f, 1.0f))
        waitCycles = 0
        while (!completed.contains("utt_2") && waitCycles++ < 50) delay(20)
        assertTrue(adapter.speakUtterance(u3, "utt_3", null, 1.0f, 1.0f))
        waitCycles = 0
        while (!completed.contains("utt_3") && waitCycles++ < 50) delay(20)

        assertEquals(2, synthCalls.get())
        assertTrue(requestedVoices.contains("早安，前辈！|zf_xiaobei"))
        assertTrue(requestedVoices.contains("早安。|zm_yunxi"))
        assertTrue(requestedVoices.none { it.contains("cmn-cn-x-ccc-local") })

        adapter.shutdown()
    }

    @Test
    fun hybridAdapterFallsBackToLocalEngineOnMissingConfigAndConsecutiveRemoteErrors() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val localSpoken = mutableListOf<String>()

        val fakeLocal = object : SpeechEngineAdapter {
            private var doneCb: (String) -> Unit = {}
            override fun activeEnginePackage(): String = KnownTtsEngineCatalog.GOOGLE_TTS_PACKAGE
            override fun initialize(
                appLanguage: Wenku8API.AppLanguage,
                onInitialized: (Boolean) -> Unit,
                onUtteranceStarted: (String) -> Unit,
                onUtteranceDone: (String) -> Unit,
                onUtteranceError: (String) -> Unit,
            ) = onInitialized(true)

            override fun initializeConfigured(
                appLanguage: Wenku8API.AppLanguage,
                config: TtsPlaybackConfig,
                excludedEnginePackages: Set<String>,
                onInitialized: (TtsInitResult) -> Unit,
                onUtteranceStarted: (String) -> Unit,
                onUtteranceDone: (String) -> Unit,
                onUtteranceError: (String) -> Unit,
            ) {
                doneCb = onUtteranceDone
                onInitialized(
                    TtsInitResult(
                        success = true,
                        activeEnginePackage = KnownTtsEngineCatalog.GOOGLE_TTS_PACKAGE,
                        activeEngineLabel = "Google 语音识别与合成",
                        activeVoiceName = "cmn-cn-x-ccc-local",
                    ),
                )
            }

            override fun setSpeechRate(rate: Float) = Unit
            override fun speakFlush(text: String, utteranceId: String): Boolean {
                localSpoken.add(text)
                return true
            }

            override fun stop() = Unit
            override fun shutdown() = Unit
        }

        // Case A: Azure missing subscription key -> Hybrid auto-falls back to local Google TTS.
        val missingKeyRemote = ExoPlayerAudioSpeechAdapter(
            synthesizer = OkHttpTtsRemoteSynthesizer(OkHttpClient(), InMemoryTtsSecretStore()),
            diskCache = TtsAudioDiskLruCache(tempFolder.newFolder("hybrid_a")),
            audioPlayer = object : TtsFileAudioPlayer {
                override fun playFile(
                    file: File,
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
            ioDispatcher = dispatcher,
        )
        val hybridMissing = HybridTtsSpeechEngineAdapter(fakeLocal, missingKeyRemote)
        var fallbackInit: TtsInitResult? = null
        hybridMissing.initializeConfigured(
            appLanguage = Wenku8API.AppLanguage.SC,
            config = TtsPlaybackConfig(
                backendType = TtsBackendType.FREE_REMOTE_OR_SELF_HOSTED,
                autoFallbackEnabled = true,
                remoteProfile = TtsRemotePresets.azureF0CuteXiaoyiPreset(),
            ),
            onInitialized = { fallbackInit = it },
            onUtteranceStarted = {},
            onUtteranceDone = {},
            onUtteranceError = {},
        )
        val resolvedFallback = requireNotNull(fallbackInit)
        assertTrue(resolvedFallback.success)
        assertTrue(resolvedFallback.isFallbackActive)
        assertEquals(KnownTtsEngineCatalog.GOOGLE_TTS_PACKAGE, resolvedFallback.activeEnginePackage)
        assertTrue(resolvedFallback.fallbackNoticeMessage!!.contains("已自动切换至本机引擎"))

        // Case B: Runtime HTTP 500 consecutive errors trip ReaderTtsController circuit breaker -> fallback to local!
        val alwaysFailRemoteSynth = object : TtsRemoteAudioSynthesizer {
            override fun validateProfile(profile: TtsRemoteProfile): String? = null
            override suspend fun synthesize(request: TtsSynthesisRequest): TtsSynthesisResult =
                TtsSynthesisResult.Failure("HTTP 500", httpCode = 500)
        }
        val failingRemote = ExoPlayerAudioSpeechAdapter(
            synthesizer = alwaysFailRemoteSynth,
            diskCache = TtsAudioDiskLruCache(tempFolder.newFolder("hybrid_b")),
            audioPlayer = object : TtsFileAudioPlayer {
                override fun playFile(
                    file: File,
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
            ioDispatcher = dispatcher,
        )
        val hybridRuntime = HybridTtsSpeechEngineAdapter(fakeLocal, failingRemote)
        val controller = ReaderTtsController(
            scope = this,
            engineAdapter = hybridRuntime,
            audioFocusController = NoOpTtsAudioFocusController,
            initialConfig = TtsPlaybackConfig(
                backendType = TtsBackendType.FREE_REMOTE_OR_SELF_HOSTED,
                autoFallbackEnabled = true,
                remoteProfile = TtsRemotePresets.kokoroCuteFemalePreset(),
            ),
        )
        val text = "远程服务异常时应自动切回本机引擎。"
        val ast = ChapterAst(
            aid = 1001,
            vid = 1,
            cid = 2,
            volumeTitle = "第一卷",
            chapterTitle = "第一章",
            blocks = listOf(
                ChapterBlock.ParagraphBlock(
                    blockIndex = 0,
                    text = text,
                    formattedText = "\u3000\u3000$text",
                    indentLength = 2,
                    isDialogue = false,
                ),
            ),
            isDedicatedIllustrationChapter = false,
            illustrationBlocks = emptyList(),
            totalCharacters = text.length,
        )
        controller.startChapter(ast, startFromBlockIndex = 0, appLanguage = Wenku8API.AppLanguage.SC)
        advanceUntilIdle()

        val state = controller.uiState.value
        assertTrue("Session should remain speaking after fallback", state.isSpeaking)
        assertTrue("Fallback badge must be active", state.isFallbackActive)
        assertEquals(KnownTtsEngineCatalog.GOOGLE_TTS_PACKAGE, state.activeEnginePackage)
        assertTrue(localSpoken.any { it.contains("远程服务异常时应自动切回本机引擎") })

        controller.close()
        missingKeyRemote.shutdown()
    }

    @Test
    fun http429TriggersSingleStrikeFastCircuitBreakWithZeroWastedRetry() = runBlocking {
        MockWebServer().use { server ->
            server.start(InetAddress.getByName("127.0.0.1"), 0)
            server.enqueue(MockResponse.Builder().code(429).body("Too Many Requests").build())

            val usageTracker = InMemoryTtsRemoteUsageTracker { "2026-12" }
            val synthesizer = OkHttpTtsRemoteSynthesizer(
                callFactory = OkHttpClient(),
                secretStore = InMemoryTtsSecretStore(),
                usageTracker = usageTracker,
                ioDispatcher = Dispatchers.IO,
            )
            val profile = TtsRemotePresets.kokoroCuteFemalePreset().copy(
                openAiBaseUrl = "http://127.0.0.1:${server.port}/v1/audio/speech",
            )
            val remoteAdapter = ExoPlayerAudioSpeechAdapter(
                synthesizer = synthesizer,
                diskCache = TtsAudioDiskLruCache(tempFolder.newFolder("fast_break_429")),
                audioPlayer = object : TtsFileAudioPlayer {
                    override fun playFile(
                        file: File,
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
                ioDispatcher = Dispatchers.IO,
            )

            val localSpoken = CopyOnWriteArrayList<String>()
            val fakeLocal = object : SpeechEngineAdapter {
                override fun activeEnginePackage(): String = KnownTtsEngineCatalog.GOOGLE_TTS_PACKAGE
                override fun initialize(
                    appLanguage: Wenku8API.AppLanguage,
                    onInitialized: (Boolean) -> Unit,
                    onUtteranceStarted: (String) -> Unit,
                    onUtteranceDone: (String) -> Unit,
                    onUtteranceError: (String) -> Unit,
                ) = onInitialized(true)

                override fun initializeConfigured(
                    appLanguage: Wenku8API.AppLanguage,
                    config: TtsPlaybackConfig,
                    excludedEnginePackages: Set<String>,
                    onInitialized: (TtsInitResult) -> Unit,
                    onUtteranceStarted: (String) -> Unit,
                    onUtteranceDone: (String) -> Unit,
                    onUtteranceError: (String) -> Unit,
                ) {
                    onInitialized(
                        TtsInitResult(
                            success = true,
                            activeEnginePackage = KnownTtsEngineCatalog.GOOGLE_TTS_PACKAGE,
                            activeEngineLabel = "Google 语音识别与合成",
                        ),
                    )
                }

                override fun setSpeechRate(rate: Float) = Unit
                override fun speakFlush(text: String, utteranceId: String): Boolean {
                    localSpoken.add(text)
                    return true
                }
                override fun stop() = Unit
                override fun shutdown() = Unit
            }

            val hybrid = HybridTtsSpeechEngineAdapter(fakeLocal, remoteAdapter)
            val controller = ReaderTtsController(
                scope = this,
                engineAdapter = hybrid,
                audioFocusController = NoOpTtsAudioFocusController,
                initialConfig = TtsPlaybackConfig(
                    backendType = TtsBackendType.FREE_REMOTE_OR_SELF_HOSTED,
                    autoFallbackEnabled = true,
                    remoteProfile = profile,
                ),
            )
            val text = "触发四二九限频时应立即熔断不重试。"
            val ast = ChapterAst(
                aid = 1002,
                vid = 1,
                cid = 3,
                volumeTitle = "第一卷",
                chapterTitle = "第一章",
                blocks = listOf(
                    ChapterBlock.ParagraphBlock(
                        blockIndex = 0,
                        text = text,
                        formattedText = "\u3000\u3000$text",
                        indentLength = 2,
                        isDialogue = false,
                    ),
                ),
                isDedicatedIllustrationChapter = false,
                illustrationBlocks = emptyList(),
                totalCharacters = text.length,
            )
            controller.startChapter(ast, startFromBlockIndex = 0, appLanguage = Wenku8API.AppLanguage.SC)

            var waitCycles = 0
            while (localSpoken.isEmpty() && waitCycles++ < 80) delay(25)

            assertEquals(
                "HTTP 429 MUST fast-circuit-break on strike 1 without sending a 2nd wasted request",
                1,
                server.requestCount,
            )
            assertEquals(0, usageTracker.getMonthlyChars(TtsRemoteProviderType.OPENAI_COMPATIBLE))
            val state = controller.uiState.value
            assertTrue(state.isSpeaking)
            assertTrue(state.isFallbackActive)
            assertEquals(KnownTtsEngineCatalog.GOOGLE_TTS_PACKAGE, state.activeEnginePackage)
            assertTrue(state.fallbackNoticeMessage.orEmpty().contains("429"))

            controller.close()
        }
    }

    @Test
    fun monthlyQuotaSoftLimitAndWifiOnlyGuardrailBlockHttpCallsAndCacheHitsConsumeZeroQuota() = runBlocking {
        val fakeAudio = byteArrayOf(0x49, 0x44, 0x33, 0x03, 0x00, 0x01, 0x02, 0x03)
        MockWebServer().use { server ->
            server.start(InetAddress.getByName("127.0.0.1"), 0)
            server.enqueue(
                MockResponse.Builder()
                    .code(200)
                    .addHeader("Content-Type", "audio/mpeg")
                    .body(Buffer().write(fakeAudio))
                    .build(),
            )

            // 1. SharedPreferences usage tracker persists per-month counts cleanly.
            val context = ApplicationProvider.getApplicationContext<Context>()
            var activeMonth = "2026-12"
            val usageTracker = SharedPreferencesTtsRemoteUsageTracker(context) { activeMonth }
            usageTracker.resetMonth(TtsRemoteProviderType.OPENAI_COMPATIBLE, "2026-12")
            usageTracker.resetMonth(TtsRemoteProviderType.OPENAI_COMPATIBLE, "2027-01")

            var wifiConnected = true
            val synthesizer = OkHttpTtsRemoteSynthesizer(
                callFactory = OkHttpClient(),
                secretStore = InMemoryTtsSecretStore(),
                usageTracker = usageTracker,
                isWifiConnectedProvider = { wifiConnected },
                ioDispatcher = Dispatchers.IO,
            )
            val profile = TtsRemotePresets.kokoroCuteFemalePreset().copy(
                openAiBaseUrl = "http://127.0.0.1:${server.port}/v1/audio/speech",
                monthlyCharSoftLimit = 10,
                wifiOnlyEnabled = true,
            )

            // 2. Wi-Fi OFF -> blocked immediately with zero HTTP calls.
            wifiConnected = false
            val wifiBlocked = synthesizer.synthesize(
                TtsSynthesisRequest("六字测试句子", "zf_xiaoyi", 1.0f, 1.0f, TtsSpeechRole.NARRATION, Wenku8API.AppLanguage.SC, profile),
            )
            assertTrue(wifiBlocked is TtsSynthesisResult.Failure)
            assertTrue((wifiBlocked as TtsSynthesisResult.Failure).isFastCircuitBreak)
            assertTrue(wifiBlocked.reason.contains("Wi-Fi"))
            assertEquals(0, server.requestCount)

            // 3. Wi-Fi ON -> 6-char utterance succeeds and records 6 chars; disk-cache replay consumes 0 extra quota!
            wifiConnected = true
            val diskCache = TtsAudioDiskLruCache(tempFolder.newFolder("quota_cache"))
            val completed = CopyOnWriteArrayList<String>()
            val remoteAdapter = ExoPlayerAudioSpeechAdapter(
                synthesizer = synthesizer,
                diskCache = diskCache,
                audioPlayer = object : TtsFileAudioPlayer {
                    override fun playFile(
                        file: File,
                        utteranceId: String,
                        playbackSpeed: Float,
                        playbackPitch: Float,
                        onStarted: (String) -> Unit,
                        onCompleted: (String) -> Unit,
                        onError: (String, String?) -> Unit,
                    ) {
                        onStarted(utteranceId)
                        onCompleted(utteranceId)
                    }
                    override fun stop() = Unit
                    override fun release() = Unit
                },
                ioDispatcher = Dispatchers.IO,
            )
            val config = TtsPlaybackConfig(
                backendType = TtsBackendType.FREE_REMOTE_OR_SELF_HOSTED,
                remoteProfile = profile,
            )
            remoteAdapter.initializeConfigured(
                appLanguage = Wenku8API.AppLanguage.SC,
                config = config,
                onInitialized = {},
                onUtteranceStarted = {},
                onUtteranceDone = { completed.add(it) },
                onUtteranceError = {},
            )
            val item6 = TtsUtteranceItem(0, 0, "六字测试句子", "六字测试句子", 0, 6, TtsSpeechRole.NARRATION)
            assertTrue(remoteAdapter.speakUtterance(item6, "q_1", null, 1.0f, 1.0f))
            var waitCycles = 0
            while (!completed.contains("q_1") && waitCycles++ < 50) delay(20)
            assertEquals(1, server.requestCount)
            assertEquals(6, usageTracker.getMonthlyChars(TtsRemoteProviderType.OPENAI_COMPATIBLE, "2026-12"))

            // Replay exact same utterance -> hits disk LRU cache -> 0 new HTTP requests, quota stays 6!
            assertTrue(remoteAdapter.speakUtterance(item6, "q_2", null, 1.0f, 1.0f))
            waitCycles = 0
            while (!completed.contains("q_2") && waitCycles++ < 50) delay(20)
            assertEquals(1, server.requestCount)
            assertEquals(6, usageTracker.getMonthlyChars(TtsRemoteProviderType.OPENAI_COMPATIBLE, "2026-12"))

            // 4. Next 6-char new utterance (`6 + 6 = 12 > 10`) is blocked locally BEFORE hitting HTTP!
            val overLimit = synthesizer.synthesize(
                TtsSynthesisRequest("新六字超额句", "zf_xiaoyi", 1.0f, 1.0f, TtsSpeechRole.NARRATION, Wenku8API.AppLanguage.SC, profile),
            )
            assertTrue(overLimit is TtsSynthesisResult.Failure)
            assertTrue((overLimit as TtsSynthesisResult.Failure).isFastCircuitBreak)
            assertTrue(overLimit.reason.contains("软上限"))
            assertEquals(1, server.requestCount)

            // 5. Next month starts cleanly at 0.
            activeMonth = "2027-01"
            assertEquals(0, usageTracker.getMonthlyChars(TtsRemoteProviderType.OPENAI_COMPATIBLE))

            // 6. Contextual loopback failure formatter hints LAN IP cleanly.
            val loopbackHint = OkHttpTtsRemoteSynthesizer.formatNetworkFailureReason("127.0.0.1", "Connection refused")
            assertTrue(loopbackHint.contains("局域网 IP"))
            assertTrue(loopbackHint.contains("192.168"))
            val cloudHint = OkHttpTtsRemoteSynthesizer.formatNetworkFailureReason("eastasia.tts.speech.microsoft.com", "timeout")
            assertFalse(cloudHint.contains("192.168"))

            remoteAdapter.shutdown()
        }
    }

    @Test
    fun diskLruCache_inspectStatsAndClearWithStats_accuratelyTracksAndReclaimsAudioCache() {
        val cacheDir = tempFolder.newFolder("tts_clear_stats")
        val cache = TtsAudioDiskLruCache(cacheDir = cacheDir, maxBytes = 1024L * 1024L)
        assertEquals(0, cache.inspectStats().fileCount)
        assertEquals(0L, cache.inspectStats().totalBytes)

        cache.put("key_a", "mp3", ByteArray(2048) { 1 })
        cache.put("key_b", "wav", ByteArray(4096) { 2 })
        // Stale `.tmp` file should be ignored in inspectStats but still removed by clearWithStats().
        File(cacheDir, "orphan.mp3.tmp").writeBytes(ByteArray(512))

        val stats = cache.inspectStats()
        assertEquals(2, stats.fileCount)
        assertEquals(6144L, stats.totalBytes)
        assertEquals(1024L * 1024L, stats.maxBytes)

        val cleared = cache.clearWithStats()
        assertEquals(2, cleared.deletedFileCount)
        assertEquals(6144L, cleared.reclaimedBytes)
        assertEquals(0, cache.inspectStats().fileCount)
        assertEquals(0L, cache.inspectStats().totalBytes)
        assertTrue(cacheDir.listFiles().orEmpty().isEmpty())
    }

    @Test
    fun legadoTemplateRegex_escapesClosingBracesForAndroidIcu_andValidatesMultiPlaceholderUrls() {
        fun hasUnescapedClosingBraceOutsideCharClassOrQuantifier(pattern: String): Boolean {
            var i = 0
            var inCharClass = false
            while (i < pattern.length) {
                val ch = pattern[i]
                if (ch == '\\') {
                    i += 2
                    continue
                }
                if (inCharClass) {
                    if (ch == ']') inCharClass = false
                    i++
                    continue
                }
                when (ch) {
                    '[' -> {
                        inCharClass = true
                        i++
                    }
                    '{' -> {
                        val closeIdx = pattern.indexOf('}', i + 1)
                        val body = if (closeIdx > i) pattern.substring(i + 1, closeIdx) else ""
                        val isQuantifier = body.matches(Regex("\\d+(?:,\\d*)?"))
                        if (isQuantifier && closeIdx > i) {
                            i = closeIdx + 1
                        } else {
                            return true
                        }
                    }
                    '}' -> return true
                    else -> i++
                }
            }
            return false
        }

        // Self-check: our ICU validator catches the exact v2.3.2 unescaped `}}` crash pattern.
        assertTrue(hasUnescapedClosingBraceOutsideCharClassOrQuantifier("\\{\\{[^}]+}}"))
        assertFalse(
            "Legado template placeholder regex must escape literal braces for Android ICU",
            hasUnescapedClosingBraceOutsideCharClassOrQuantifier(
                LegadoHttpTtsImporter.LEGADO_TEMPLATE_PLACEHOLDER_REGEX.pattern,
            ),
        )

        val validProfile = TtsRemoteProfile(
            providerType = TtsRemoteProviderType.LEGADO_HTTP_TEMPLATE,
            displayName = "ICU 安全模板",
            legadoUrlTemplate = "https://tts.example.com/speak?text={{speakText}}&speed={{speakSpeed}}&voice={{voice}}",
            legadoMethod = "GET",
        )
        assertNull(LegadoHttpTtsImporter.validateSafeTemplate(validProfile))

        val invalidSchemeProfile = validProfile.copy(
            legadoUrlTemplate = "ftp://tts.example.com/speak?text={{speakText}}",
        )
        assertNotNull(LegadoHttpTtsImporter.validateSafeTemplate(invalidSchemeProfile))

        // Re-entering TTS Settings invokes `ExoPlayerAudioSpeechAdapter.initializeConfigured` directly.
        val remoteAdapter = ExoPlayerAudioSpeechAdapter(
            synthesizer = OkHttpTtsRemoteSynthesizer(OkHttpClient(), InMemoryTtsSecretStore()),
            diskCache = TtsAudioDiskLruCache(tempFolder.newFolder("legado_icu_init")),
            audioPlayer = object : TtsFileAudioPlayer {
                override fun playFile(
                    file: File,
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
            ioDispatcher = Dispatchers.IO,
        )
        var initResult: TtsInitResult? = null
        remoteAdapter.initializeConfigured(
            appLanguage = Wenku8API.AppLanguage.SC,
            config = TtsPlaybackConfig(
                backendType = TtsBackendType.FREE_REMOTE_OR_SELF_HOSTED,
                remoteProfile = validProfile,
            ),
            onInitialized = { initResult = it },
            onUtteranceStarted = {},
            onUtteranceDone = {},
            onUtteranceError = {},
        )
        assertTrue(requireNotNull(initResult).success)
        remoteAdapter.shutdown()
    }

    @Test
    fun remoteHeaderValidation_rejectsNonAsciiAndControlCharsWithoutLeakingSecrets_andFallsBackBadMediaType() =
        runBlocking {
            // 1. OpenAI API Key with Chinese / newline chars fails cleanly without crashing or echoing secret.
            val poisonedOpenAiKey = "sk-中文剪贴板-secret-9981"
            val openAiSynth = OkHttpTtsRemoteSynthesizer(
                callFactory = OkHttpClient(),
                secretStore = InMemoryTtsSecretStore(
                    mapOf(TtsSecretStore.KEY_OPENAI_API_KEY to poisonedOpenAiKey),
                ),
            )
            val openAiProfile = TtsRemotePresets.kokoroCuteFemalePreset()
            val openAiValidationError = openAiSynth.validateProfile(openAiProfile)
            assertNotNull(openAiValidationError)
            assertFalse("Error must never echo raw API key", openAiValidationError!!.contains(poisonedOpenAiKey))

            val openAiResult = openAiSynth.synthesize(
                TtsSynthesisRequest("测试", "zf_xiaoyi", 1.0f, 1.0f, TtsSpeechRole.NARRATION, Wenku8API.AppLanguage.SC, openAiProfile),
            )
            assertTrue(openAiResult is TtsSynthesisResult.Failure)
            val openAiFailure = openAiResult as TtsSynthesisResult.Failure
            assertTrue(openAiFailure.isAuthOrConfigError)
            assertTrue(openAiFailure.isFastCircuitBreak)
            assertFalse("Failure reason must never echo raw API key", openAiFailure.reason.contains(poisonedOpenAiKey))

            // 2. Azure subscription key with Chinese / CR+LF / zero-width space fails cleanly without leaking secret.
            val poisonedAzureKeys = listOf(
                "azure-中文粘贴密钥-super-secret",
                "azure-key-part1\r\nX-Injected: bad",
                "azure-key\u200Bzero-width-secret",
            )
            for (poisonedKey in poisonedAzureKeys) {
                val azureSynth = OkHttpTtsRemoteSynthesizer(
                    callFactory = OkHttpClient(),
                    secretStore = InMemoryTtsSecretStore(
                        mapOf(TtsSecretStore.KEY_AZURE_SUBSCRIPTION_KEY to poisonedKey),
                    ),
                )
                val azureProfile = TtsRemotePresets.azureF0CuteXiaoyiPreset()
                val err = azureSynth.validateProfile(azureProfile)
                assertNotNull("Invalid Azure key must fail validateProfile", err)
                assertFalse("Validation error must never leak raw Azure key", err!!.contains(poisonedKey))

                val res = azureSynth.synthesize(
                    TtsSynthesisRequest("测试", "zh-CN-XiaoyiNeural", 1.0f, 1.0f, TtsSpeechRole.NARRATION, Wenku8API.AppLanguage.SC, azureProfile),
                )
                assertTrue(res is TtsSynthesisResult.Failure)
                val failure = res as TtsSynthesisResult.Failure
                assertTrue(failure.isAuthOrConfigError)
                assertTrue(failure.isFastCircuitBreak)
                assertFalse("Failure reason must never leak raw Azure key", failure.reason.contains(poisonedKey))
            }

            // 3. Legado invalid headersJson (non-ASCII name/value, non-primitive, bad JSON) & poisoned auth secret.
            val baseLegado = TtsRemoteProfile(
                providerType = TtsRemoteProviderType.LEGADO_HTTP_TEMPLATE,
                legadoUrlTemplate = "https://tts.example.com/api?text={{speakText}}",
                legadoMethod = "POST",
                legadoBodyTemplate = """{"text":"{{speakTextJsonEscaped}}"}""",
            )
            assertNotNull(
                LegadoHttpTtsImporter.validateSafeTemplate(baseLegado.copy(legadoHeadersJson = "not-json")),
            )
            assertNotNull(
                LegadoHttpTtsImporter.validateSafeTemplate(baseLegado.copy(legadoHeadersJson = """{"非法头":"ok"}""")),
            )
            val poisonedHeaderSecret = "Bearer 中文秘密令牌-777"
            val headerValErr = LegadoHttpTtsImporter.validateSafeTemplate(
                baseLegado.copy(legadoHeadersJson = """{"Authorization":"$poisonedHeaderSecret"}"""),
            )
            assertNotNull(headerValErr)
            assertFalse("Header validation error must never leak secret value", headerValErr!!.contains(poisonedHeaderSecret))
            assertNotNull(
                LegadoHttpTtsImporter.validateSafeTemplate(baseLegado.copy(legadoHeadersJson = """{"X-Bad":{"nested":1}}""")),
            )

            val poisonedLegadoAuth = "Bearer 非法中文鉴权-888"
            val legadoAuthSynth = OkHttpTtsRemoteSynthesizer(
                callFactory = OkHttpClient(),
                secretStore = InMemoryTtsSecretStore(
                    mapOf(TtsSecretStore.KEY_LEGADO_AUTH_HEADER to poisonedLegadoAuth),
                ),
            )
            val legadoAuthErr = legadoAuthSynth.validateProfile(baseLegado)
            assertNotNull(legadoAuthErr)
            assertFalse(legadoAuthErr!!.contains(poisonedLegadoAuth))

            // 4. Legado runtime-rendered non-ASCII header (`{{speakText}}` placed in header) fails cleanly without crash.
            val runtimeNonAsciiHeaderProfile = baseLegado.copy(
                legadoHeadersJson = """{"X-Speech-Text":"{{speakText}}"}""",
            )
            val cleanSynth = OkHttpTtsRemoteSynthesizer(OkHttpClient(), InMemoryTtsSecretStore())
            val runtimeHeaderRes = cleanSynth.synthesize(
                TtsSynthesisRequest("中文朗读内容", "v1", 1.0f, 1.0f, TtsSpeechRole.NARRATION, Wenku8API.AppLanguage.SC, runtimeNonAsciiHeaderProfile),
            )
            assertTrue(runtimeHeaderRes is TtsSynthesisResult.Failure)
            assertTrue((runtimeHeaderRes as TtsSynthesisResult.Failure).isAuthOrConfigError)
            assertTrue(runtimeHeaderRes.isFastCircuitBreak)

            // 5. Malformed Content-Type in Legado headersJson falls back cleanly via `toMediaTypeOrNull()`.
            val fakeAudio = byteArrayOf(0x49, 0x44, 0x33, 0x03, 0x00, 0x01, 0x02, 0x03)
            MockWebServer().use { server ->
                server.start(InetAddress.getByName("127.0.0.1"), 0)
                server.enqueue(
                    MockResponse.Builder()
                        .code(200)
                        .addHeader("Content-Type", "audio/mpeg")
                        .body(Buffer().write(fakeAudio))
                        .build(),
                )
                val badContentTypeProfile = baseLegado.copy(
                    legadoUrlTemplate = "http://127.0.0.1:${server.port}/tts",
                    legadoHeadersJson = """{"Content-Type":"not-a-valid-media-type;;;"}""",
                    legadoBodyTemplate = """{"text":"{{speakTextJsonEscaped}}"}""",
                )
                val res = cleanSynth.synthesize(
                    TtsSynthesisRequest("合法文本", "v1", 1.0f, 1.0f, TtsSpeechRole.NARRATION, Wenku8API.AppLanguage.SC, badContentTypeProfile),
                )
                assertTrue("Malformed Content-Type must fall back instead of throwing", res is TtsSynthesisResult.Success)
                val recorded = server.takeRequest()
                assertEquals("POST", recorded.method)
                assertTrue(recorded.body?.utf8().orEmpty().contains("合法文本"))
            }
        }
}
