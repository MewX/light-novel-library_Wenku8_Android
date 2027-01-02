package org.mewx.wenku8.tts

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.mewx.wenku8.api.Wenku8API
import org.mewx.wenku8.data.local.preferences.Wenku8UserPreferences
import org.mewx.wenku8.ui.reader.SpeechEngineAdapter
import org.mewx.wenku8.ui.reader.TtsUtteranceItem
import java.io.File
import java.io.IOException
import java.net.URLEncoder
import java.security.MessageDigest
import java.time.YearMonth
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlin.coroutines.resume
import kotlin.math.roundToInt

/**
 * Curated one-tap remote & self-hosted TTS presets (`#201`), spotlighting cute female light-novel
 * voices alongside natural narrator voices.
 */
object TtsRemotePresets {
    const val REMOTE_ENGINE_PACKAGE_ID = "org.mewx.wenku8.tts.remote_http"

    fun kokoroCuteFemalePreset(): TtsRemoteProfile = TtsRemoteProfile(
        providerType = TtsRemoteProviderType.OPENAI_COMPATIBLE,
        displayName = "Kokoro-FastAPI · 甜美轻小说双音色",
        openAiBaseUrl = "http://127.0.0.1:8880/v1/audio/speech",
        openAiModel = "kokoro",
        openAiVoice = "zf_xiaoyi",
        openAiDialogueFemaleVoice = "zf_xiaobei",
        openAiDialogueMaleVoice = "zm_yunxi",
        openAiResponseFormat = "mp3",
    )

    fun gptSovitsSelfHostedPreset(): TtsRemoteProfile = TtsRemoteProfile(
        providerType = TtsRemoteProviderType.OPENAI_COMPATIBLE,
        displayName = "自建 GPT-SoVITS / CosyVoice / IndexTTS",
        openAiBaseUrl = "http://127.0.0.1:9880/v1/audio/speech",
        openAiModel = "gpt-sovits",
        openAiVoice = "narrator",
        openAiDialogueFemaleVoice = "girl",
        openAiDialogueMaleVoice = "boy",
        openAiResponseFormat = "mp3",
    )

    fun azureF0CuteXiaoyiPreset(): TtsRemoteProfile = TtsRemoteProfile(
        providerType = TtsRemoteProviderType.AZURE_SPEECH_F0,
        displayName = "Azure 免费额度 · 晓伊甜美少女 + 云希",
        azureRegion = "eastasia",
        azureVoiceName = "zh-CN-XiaoxiaoNeural",
        azureDialogueFemaleVoice = "zh-CN-XiaoyiNeural",
        azureDialogueMaleVoice = "zh-CN-YunxiNeural",
        azureStyle = "cheerful",
        monthlyCharSoftLimit = TtsRemoteProfile.DEFAULT_AZURE_F0_MONTHLY_SOFT_LIMIT,
    )

    fun azureF0TraditionalHsiaoChenPreset(): TtsRemoteProfile = TtsRemoteProfile(
        providerType = TtsRemoteProviderType.AZURE_SPEECH_F0,
        displayName = "Azure 免費額度 · 曉臻甜美女聲 + 雲哲",
        azureRegion = "eastasia",
        azureVoiceName = "zh-TW-HsiaoYuNeural",
        azureDialogueFemaleVoice = "zh-TW-HsiaoChenNeural",
        azureDialogueMaleVoice = "zh-TW-YunJheNeural",
        azureStyle = "general",
        monthlyCharSoftLimit = TtsRemoteProfile.DEFAULT_AZURE_F0_MONTHLY_SOFT_LIMIT,
    )

    fun curatedVoicesFor(
        profile: TtsRemoteProfile,
        appLanguage: Wenku8API.AppLanguage,
    ): List<TtsVoiceDescriptor> = when (profile.providerType) {
        TtsRemoteProviderType.AZURE_SPEECH_F0 ->
            TtsVoiceGenderClassifier.azureFreeTierChineseVoices(appLanguage)
        TtsRemoteProviderType.OPENAI_COMPATIBLE ->
            TtsVoiceGenderClassifier.kokoroChineseVoices()
        TtsRemoteProviderType.LEGADO_HTTP_TEMPLATE -> {
            val custom = profile.legadoVoice.trim()
            if (custom.isNotEmpty()) {
                val cls = TtsVoiceGenderClassifier.classify(custom)
                listOf(
                    TtsVoiceDescriptor(
                        name = custom,
                        displayLabel = "$custom（自定义模板音色）",
                        localeTag = if (appLanguage == Wenku8API.AppLanguage.TC) "zh-TW" else "zh-CN",
                        isNetworkRequired = true,
                        isChinese = true,
                        qualityScore = 450,
                        gender = cls.gender,
                        isCuteFemaleStyle = cls.isCuteFemaleStyle,
                    ),
                )
            } else {
                emptyList()
            }
        }
    }
}

/**
 * Strict, non-JS declarative HTTP template parser & renderer compatible with Legado `HttpTTS`
 * JSON definitions (`#201`).
 *
 * Security & Play Policy invariant: ZERO JavaScript execution (`@js:`, `<js>`, `java.` are
 * actively detected and rejected with an actionable message).
 */
object LegadoHttpTtsImporter {
    private val lenientJson = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    private val forbiddenScriptMarkers = listOf("@js:", "<js>", "</js>", "java.")

    internal val LEGADO_TEMPLATE_PLACEHOLDER_REGEX = Regex("\\{\\{[^}]+\\}\\}")

    data class ParseResult(
        val profile: TtsRemoteProfile? = null,
        val errorMessage: String? = null,
    )

    fun containsForbiddenScript(raw: String): Boolean {
        val lower = raw.lowercase(Locale.ROOT)
        return forbiddenScriptMarkers.any { lower.contains(it) }
    }

    fun validateSafeTemplate(profile: TtsRemoteProfile): String? {
        val url = profile.legadoUrlTemplate.trim()
        if (url.isEmpty()) return "请填写自定义 HTTP TTS 模板地址"
        val combined = buildString {
            append(url)
            append('\n')
            append(profile.legadoHeadersJson)
            append('\n')
            append(profile.legadoBodyTemplate)
        }
        if (containsForbiddenScript(combined)) {
            return "出于安全与合规考虑，不支持包含 @js: / <js> 脚本的 Legado 语音源；请改用纯 {{speakText}} 声明式 HTTP 模板"
        }
        val schemeProbe = url.replace(LEGADO_TEMPLATE_PLACEHOLDER_REGEX, "placeholder")
        val parsed = schemeProbe.toHttpUrlOrNull()
        if (parsed == null || (parsed.scheme != "http" && parsed.scheme != "https")) {
            return "模板 URL 必须以 http:// 或 https:// 开头且格式合法"
        }
        val method = profile.legadoMethod.trim().uppercase(Locale.ROOT)
        if (method != "GET" && method != "POST") {
            return "模板请求方法仅支持 GET 或 POST"
        }
        val headersJson = profile.legadoHeadersJson.trim()
        if (headersJson.isNotEmpty()) {
            val parsedHeaders = runCatching { lenientJson.parseToJsonElement(headersJson) }.getOrNull()
                as? JsonObject
                ?: return "自定义请求头 JSON 格式无效，应为键值对对象"
            for ((rawKey, rawValueEl) in parsedHeaders) {
                val headerKey = rawKey.trim()
                if (headerKey.isEmpty()) continue
                if (!OkHttpTtsRemoteSynthesizer.isValidHttpHeaderName(headerKey)) {
                    return "自定义请求头名称包含非法字符：仅支持可见 ASCII 字符，不能包含空格、中文或换行"
                }
                val primitive = rawValueEl as? JsonPrimitive
                    ?: return "自定义请求头「$headerKey」的值必须为字符串或基本类型"
                val headerVal = primitive.contentOrNull.orEmpty()
                if (!OkHttpTtsRemoteSynthesizer.isValidHttpHeaderValue(headerVal)) {
                    return "自定义请求头「$headerKey」包含非法字符：仅支持可见 ASCII 字符，不能包含中文、换行或控制字符"
                }
            }
        }
        return null
    }

    fun parseSafeProfile(
        rawJson: String,
        baseProfile: TtsRemoteProfile = TtsRemoteProfile(providerType = TtsRemoteProviderType.LEGADO_HTTP_TEMPLATE),
    ): ParseResult {
        val trimmed = rawJson.trim()
        if (trimmed.isEmpty()) return ParseResult(errorMessage = "导入内容不能为空")
        if (containsForbiddenScript(trimmed)) {
            return ParseResult(
                errorMessage = "检测到 @js: 或 <js> 脚本：为保障安全与商店合规，仅支持纯声明式 HTTP 模板（{{speakText}} / {{speakSpeed}}）",
            )
        }
        val element = runCatching { lenientJson.parseToJsonElement(trimmed) }.getOrNull()
            ?: return ParseResult(errorMessage = "JSON 格式解析失败，请确认粘贴了完整的 Legado HttpTTS JSON")

        val obj: JsonObject = when (element) {
            is JsonObject -> element
            is JsonArray -> element.firstOrNull()?.let { it as? JsonObject }
                ?: return ParseResult(errorMessage = "JSON 数组为空或不包含语音源对象")
            else -> return ParseResult(errorMessage = "JSON 根节点必须是对象或语音源数组")
        }

        val name = obj["name"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
        val rawUrlField = obj["url"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
        if (rawUrlField.isEmpty()) {
            return ParseResult(errorMessage = "Legado 语音源缺少 url 字段")
        }

        // Handle Legado's `https://host/tts,{"method":"POST","body":"...","headers":{...}}` syntax.
        var extractedUrl = rawUrlField
        var extractedMethod = obj["method"]?.jsonPrimitive?.contentOrNull?.trim()?.uppercase(Locale.ROOT).orEmpty()
        var extractedBody = obj["body"]?.jsonPrimitive?.contentOrNull.orEmpty()
        var extractedHeaders = obj["header"]?.jsonPrimitive?.contentOrNull.orEmpty()
        val contentType = obj["contentType"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
            .ifBlank { "audio/mpeg" }

        val commaJsonIndex = rawUrlField.indexOf(",{")
        if (commaJsonIndex > 0) {
            extractedUrl = rawUrlField.substring(0, commaJsonIndex).trim()
            val tailJson = rawUrlField.substring(commaJsonIndex + 1).trim()
            runCatching { lenientJson.parseToJsonElement(tailJson).jsonObject }.getOrNull()?.let { tail ->
                tail["method"]?.jsonPrimitive?.contentOrNull?.trim()?.uppercase(Locale.ROOT)?.let {
                    if (it.isNotEmpty()) extractedMethod = it
                }
                tail["body"]?.let { bodyEl ->
                    extractedBody = when (bodyEl) {
                        is JsonPrimitive -> bodyEl.contentOrNull.orEmpty()
                        else -> bodyEl.toString()
                    }
                }
                tail["headers"]?.let { headersEl ->
                    if (extractedHeaders.isBlank()) {
                        extractedHeaders = when (headersEl) {
                            is JsonPrimitive -> headersEl.contentOrNull.orEmpty()
                            else -> headersEl.toString()
                        }
                    }
                }
            }
        }

        if (extractedMethod.isBlank()) {
            extractedMethod = if (extractedBody.isNotBlank()) "POST" else "GET"
        }

        val candidate = baseProfile.copy(
            providerType = TtsRemoteProviderType.LEGADO_HTTP_TEMPLATE,
            displayName = name.ifBlank { "自定义 Legado HTTP 语音" },
            legadoUrlTemplate = extractedUrl,
            legadoMethod = extractedMethod,
            legadoHeadersJson = extractedHeaders,
            legadoBodyTemplate = extractedBody,
            legadoContentType = contentType,
        )
        val validationError = validateSafeTemplate(candidate)
        if (validationError != null) {
            return ParseResult(errorMessage = validationError)
        }
        return ParseResult(profile = candidate)
    }

    fun renderTemplate(
        template: String,
        text: String,
        speechRate: Float,
        pitch: Float,
        voice: String,
        urlEncodeDefaultSpeakText: Boolean,
    ): String {
        val urlEncoded = URLEncoder.encode(text, Charsets.UTF_8.name())
        val jsonEscaped = escapeJsonStringContent(text)
        val legadoSpeed = (speechRate * 10f).roundToInt().coerceIn(5, 30)
        val ratePercent = formatSignedPercent((speechRate - 1.0f) * 100f, -50, 100)
        val pitchPercent = formatSignedPercent((pitch - 1.0f) * 100f, -30, 30)
        val speakTextReplacement = if (urlEncodeDefaultSpeakText) urlEncoded else text

        return template
            .replace("{{speakTextUrlEncoded}}", urlEncoded)
            .replace("{{speakTextJsonEscaped}}", jsonEscaped)
            .replace("{{speakText}}", speakTextReplacement)
            .replace("{{speakSpeed}}", legadoSpeed.toString())
            .replace("{{speakRate}}", String.format(Locale.US, "%.2f", speechRate))
            .replace("{{speakRatePercent}}", ratePercent)
            .replace("{{pitch}}", String.format(Locale.US, "%.2f", pitch))
            .replace("{{pitchPercent}}", pitchPercent)
            .replace("{{voice}}", voice)
    }

    internal fun escapeJsonStringContent(raw: String): String = buildString(raw.length + 8) {
        for (ch in raw) {
            when (ch) {
                '\\' -> append("\\\\")
                '"' -> append("\\\"")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                '\b' -> append("\\b")
                '\u000C' -> append("\\f")
                else -> if (ch.code < 0x20) {
                    append(String.format(Locale.US, "\\u%04x", ch.code))
                } else {
                    append(ch)
                }
            }
        }
    }

    internal fun formatSignedPercent(deltaPercent: Float, min: Int, max: Int): String {
        val clamped = deltaPercent.roundToInt().coerceIn(min, max)
        return if (clamped >= 0) "+${clamped}%" else "${clamped}%"
    }
}

/**
 * XML-safe SSML builder for Microsoft Azure Speech F0 free-tier Neural TTS.
 */
object AzureSsmlBuilder {
    private val expressAsCapablePrefixes = listOf(
        "zh-cn-xiaoyi",
        "zh-cn-xiaoxiao",
        "zh-cn-xiaoshuang",
        "zh-cn-xiaomeng",
        "zh-cn-xiaohan",
        "zh-cn-xiaoxuan",
        "zh-cn-xiaorou",
        "zh-cn-yunxi",
        "zh-cn-yunyang",
        "zh-cn-yunjian",
    )

    fun escapeXml(raw: String): String = buildString(raw.length + 16) {
        for (ch in raw) {
            when (ch) {
                '&' -> append("&amp;")
                '<' -> append("&lt;")
                '>' -> append("&gt;")
                '"' -> append("&quot;")
                '\'' -> append("&apos;")
                else -> append(ch)
            }
        }
    }

    fun inferLocaleTag(voiceName: String, appLanguage: Wenku8API.AppLanguage): String {
        val lower = voiceName.trim().lowercase(Locale.ROOT)
        return when {
            lower.startsWith("zh-tw") -> "zh-TW"
            lower.startsWith("zh-hk") -> "zh-HK"
            lower.startsWith("zh-cn") -> "zh-CN"
            lower.startsWith("ja-jp") -> "ja-JP"
            lower.startsWith("en-us") -> "en-US"
            appLanguage == Wenku8API.AppLanguage.TC -> "zh-TW"
            else -> "zh-CN"
        }
    }

    fun build(
        text: String,
        voiceName: String,
        speechRate: Float,
        pitch: Float,
        style: String,
        appLanguage: Wenku8API.AppLanguage,
    ): String {
        val cleanVoice = voiceName.trim().ifBlank { "zh-CN-XiaoyiNeural" }
        val localeTag = inferLocaleTag(cleanVoice, appLanguage)
        val ratePercent = LegadoHttpTtsImporter.formatSignedPercent((speechRate - 1.0f) * 100f, -50, 100)
        val pitchPercent = LegadoHttpTtsImporter.formatSignedPercent((pitch - 1.0f) * 100f, -30, 30)
        val escapedText = escapeXml(text)
        val normalizedStyle = style.trim().lowercase(Locale.ROOT)
        val voiceLower = cleanVoice.lowercase(Locale.ROOT)
        val applyExpressAs = normalizedStyle.isNotEmpty() &&
            normalizedStyle != "general" &&
            expressAsCapablePrefixes.any { voiceLower.startsWith(it) }

        val prosodyXml = "<prosody rate='$ratePercent' pitch='$pitchPercent'>$escapedText</prosody>"
        val innerXml = if (applyExpressAs) {
            "<mstts:express-as style='${escapeXml(normalizedStyle)}'>$prosodyXml</mstts:express-as>"
        } else {
            prosodyXml
        }

        return "<speak version='1.0' xmlns='http://www.w3.org/2001/10/synthesis' " +
            "xmlns:mstts='https://www.w3.org/2001/mstts' xml:lang='$localeTag'>" +
            "<voice name='${escapeXml(cleanVoice)}'>$innerXml</voice>" +
            "</speak>"
    }
}

/** Input descriptor for synthesizing one utterance via a remote or self-hosted HTTP TTS backend. */
data class TtsSynthesisRequest(
    val text: String,
    val voiceName: String,
    val speechRate: Float,
    val pitch: Float,
    val speechRole: TtsSpeechRole,
    val appLanguage: Wenku8API.AppLanguage,
    val profile: TtsRemoteProfile,
)

/**
 * Local monthly synthesized-character counter per remote TTS provider (`#201`).
 *
 * Counts strictly live remote HTTP synthesis successes (disk LRU cache hits consume zero quota).
 */
interface TtsRemoteUsageTracker {
    fun currentYearMonth(): String

    fun getMonthlyChars(
        providerType: TtsRemoteProviderType,
        yearMonth: String = currentYearMonth(),
    ): Int

    fun recordSynthesizedChars(
        providerType: TtsRemoteProviderType,
        charCount: Int,
        yearMonth: String = currentYearMonth(),
    ): Int

    fun resetMonth(
        providerType: TtsRemoteProviderType,
        yearMonth: String = currentYearMonth(),
    )
}

/** Deterministic in-memory usage tracker for JVM & Robolectric unit tests. */
class InMemoryTtsRemoteUsageTracker(
    private val yearMonthProvider: () -> String = { YearMonth.now().toString() },
) : TtsRemoteUsageTracker {
    private val counts = ConcurrentHashMap<String, Int>()

    override fun currentYearMonth(): String = yearMonthProvider()

    override fun getMonthlyChars(providerType: TtsRemoteProviderType, yearMonth: String): Int =
        counts["${providerType.name}_$yearMonth"] ?: 0

    override fun recordSynthesizedChars(
        providerType: TtsRemoteProviderType,
        charCount: Int,
        yearMonth: String,
    ): Int {
        if (charCount <= 0) return getMonthlyChars(providerType, yearMonth)
        val key = "${providerType.name}_$yearMonth"
        return counts.merge(key, charCount) { a, b -> (a.toLong() + b.toLong()).coerceAtMost(Int.MAX_VALUE.toLong()).toInt() }
            ?: charCount
    }

    override fun resetMonth(providerType: TtsRemoteProviderType, yearMonth: String) {
        counts.remove("${providerType.name}_$yearMonth")
    }
}

/** Private SharedPreferences-backed monthly character usage tracker persisted across restarts. */
class SharedPreferencesTtsRemoteUsageTracker(
    context: Context,
    private val yearMonthProvider: () -> String = { YearMonth.now().toString() },
) : TtsRemoteUsageTracker {
    private val prefs by lazy {
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    }
    private val lock = Any()

    override fun currentYearMonth(): String = yearMonthProvider()

    override fun getMonthlyChars(providerType: TtsRemoteProviderType, yearMonth: String): Int =
        synchronized(lock) {
            prefs.getInt(storageKey(providerType, yearMonth), 0).coerceAtLeast(0)
        }

    override fun recordSynthesizedChars(
        providerType: TtsRemoteProviderType,
        charCount: Int,
        yearMonth: String,
    ): Int = synchronized(lock) {
        val key = storageKey(providerType, yearMonth)
        val existing = prefs.getInt(key, 0).coerceAtLeast(0)
        if (charCount <= 0) return@synchronized existing
        val updated = (existing.toLong() + charCount.toLong()).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
        prefs.edit().putInt(key, updated).apply()
        updated
    }

    override fun resetMonth(providerType: TtsRemoteProviderType, yearMonth: String) {
        synchronized(lock) {
            prefs.edit().remove(storageKey(providerType, yearMonth)).apply()
        }
    }

    private fun storageKey(providerType: TtsRemoteProviderType, yearMonth: String): String =
        "usage_${providerType.name}_$yearMonth"

    companion object {
        const val PREFS_NAME = "wenku8_tts_remote_usage_v1"
    }
}

/** Lightweight Wi-Fi transport probe for the optional Wi-Fi-only remote TTS guardrail. */
object AndroidTtsWifiChecker {
    fun isWifiConnected(context: Context): Boolean = runCatching {
        val cm = context.applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return true
        val network = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(network) ?: return false
        caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
    }.getOrDefault(true)
}

/** Structured result of one remote HTTP audio synthesis request. */
sealed interface TtsSynthesisResult {
    data class Success(
        val audioBytes: ByteArray,
        val mimeType: String,
        val fileExtension: String,
    ) : TtsSynthesisResult

    data class Failure(
        val reason: String,
        val httpCode: Int? = null,
        val isAuthOrConfigError: Boolean = false,
        val isFastCircuitBreak: Boolean = isAuthOrConfigError || httpCode == 429,
    ) : TtsSynthesisResult
}

/** Async HTTP audio synthesis boundary for OpenAI-compatible, Azure F0, and Legado templates. */
interface TtsRemoteAudioSynthesizer {
    fun validateProfile(profile: TtsRemoteProfile): String?

    /**
     * Checks runtime client-side guardrails (Wi-Fi-only restriction and local monthly soft limit)
     * before dispatching any HTTP request. Returns an actionable message if blocked, or `null`.
     */
    fun checkRuntimeGuardrails(profile: TtsRemoteProfile, pendingChars: Int = 1): String? = null

    suspend fun synthesize(request: TtsSynthesisRequest): TtsSynthesisResult
}

/**
 * Production OkHttp implementation supporting:
 * 1. OpenAI-compatible `POST /v1/audio/speech` (Kokoro-FastAPI, GPT-SoVITS, CosyVoice, IndexTTS, Piper HTTP)
 * 2. Microsoft Azure Speech F0 free tier (`500k Neural chars/month` BYOK)
 * 3. Legado-compatible declarative HTTP templates (strict non-JS subset)
 */
class OkHttpTtsRemoteSynthesizer(
    callFactory: Call.Factory,
    private val secretStore: TtsSecretStore,
    private val usageTracker: TtsRemoteUsageTracker = InMemoryTtsRemoteUsageTracker(),
    private val isWifiConnectedProvider: () -> Boolean = { true },
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : TtsRemoteAudioSynthesizer {

    private val effectiveCallFactory: Call.Factory = if (callFactory is OkHttpClient) {
        callFactory.newBuilder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(25, TimeUnit.SECONDS)
            .writeTimeout(10, TimeUnit.SECONDS)
            .build()
    } else {
        callFactory
    }

    private val lenientJson = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    override fun validateProfile(profile: TtsRemoteProfile): String? = when (profile.providerType) {
        TtsRemoteProviderType.OPENAI_COMPATIBLE -> {
            val url = profile.openAiBaseUrl.trim()
            val parsed = url.toHttpUrlOrNull()
            when {
                url.isEmpty() -> "请填写 OpenAI 兼容语音接口地址（如 Kokoro-FastAPI）"
                parsed == null || (parsed.scheme != "http" && parsed.scheme != "https") ->
                    "接口地址必须以 http:// 或 https:// 开头"
                else -> validateSecretHeaderValue(
                    providerType = TtsRemoteProviderType.OPENAI_COMPATIBLE,
                    rawValue = secretStore.getSecret(TtsSecretStore.KEY_OPENAI_API_KEY),
                )
            }
        }
        TtsRemoteProviderType.AZURE_SPEECH_F0 -> {
            val region = sanitizeAzureRegion(profile.azureRegion)
            when {
                region.isEmpty() -> "请填写 Azure Speech 区域代码（如 eastasia / japaneast）"
                !secretStore.hasSecret(TtsSecretStore.KEY_AZURE_SUBSCRIPTION_KEY) ->
                    "请先在 TTS 设置中填写 Azure Speech F0 订阅密钥（仅本机 Keystore 加密存储）"
                else -> validateSecretHeaderValue(
                    providerType = TtsRemoteProviderType.AZURE_SPEECH_F0,
                    rawValue = secretStore.getSecret(TtsSecretStore.KEY_AZURE_SUBSCRIPTION_KEY),
                )
            }
        }
        TtsRemoteProviderType.LEGADO_HTTP_TEMPLATE -> {
            LegadoHttpTtsImporter.validateSafeTemplate(profile)
                ?: validateSecretHeaderValue(
                    providerType = TtsRemoteProviderType.LEGADO_HTTP_TEMPLATE,
                    rawValue = secretStore.getSecret(TtsSecretStore.KEY_LEGADO_AUTH_HEADER),
                )
        }
    }

    override fun checkRuntimeGuardrails(profile: TtsRemoteProfile, pendingChars: Int): String? {
        if (profile.wifiOnlyEnabled && !isWifiConnectedProvider()) {
            return "已开启「仅 Wi-Fi 使用远程语音」，当前非 Wi-Fi 网络"
        }
        val softLimit = profile.monthlyCharSoftLimit
        if (softLimit > 0) {
            val used = usageTracker.getMonthlyChars(profile.providerType)
            if (used + pendingChars.coerceAtLeast(0) > softLimit) {
                return "本月远程语音已达软上限（已用 $used / 上限 $softLimit 字符），已停止远程调用以防超额"
            }
        }
        return null
    }

    override suspend fun synthesize(request: TtsSynthesisRequest): TtsSynthesisResult {
        val configError = validateProfile(request.profile)
        if (configError != null) {
            return TtsSynthesisResult.Failure(
                reason = configError,
                isAuthOrConfigError = true,
                isFastCircuitBreak = true,
            )
        }
        val cleanText = request.text.trim()
        if (cleanText.isEmpty()) {
            return TtsSynthesisResult.Failure(reason = "待合成文本为空", isAuthOrConfigError = false)
        }
        val guardrailError = checkRuntimeGuardrails(request.profile, pendingChars = cleanText.length)
        if (guardrailError != null) {
            return TtsSynthesisResult.Failure(
                reason = guardrailError,
                isAuthOrConfigError = false,
                isFastCircuitBreak = true,
            )
        }
        val httpRequest = runCatching { buildHttpRequest(request, cleanText) }
            .getOrElse {
                // Deliberately omit raw exception messages because OkHttp header checks can echo
                // non-Authorization secret headers (e.g., `Ocp-Apim-Subscription-Key`).
                return TtsSynthesisResult.Failure(
                    reason = "远程语音请求头或参数格式无效，请检查接口地址、密钥（仅支持可见 ASCII 字符）与模板配置",
                    isAuthOrConfigError = true,
                    isFastCircuitBreak = true,
                )
            }
            ?: return TtsSynthesisResult.Failure(
                reason = "远程语音请求构造失败，请检查地址、密钥（仅支持可见 ASCII 字符）与模板参数",
                isAuthOrConfigError = true,
                isFastCircuitBreak = true,
            )

        return withContext(ioDispatcher) {
            try {
                val res = executeCancellable(httpRequest)
                if (res is TtsSynthesisResult.Success) {
                    usageTracker.recordSynthesizedChars(request.profile.providerType, cleanText.length)
                }
                res
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                TtsSynthesisResult.Failure(
                    reason = formatNetworkFailureReason(httpRequest.url.host, t.message ?: t::class.simpleName),
                )
            }
        }
    }

    private fun buildHttpRequest(request: TtsSynthesisRequest, text: String): Request? {
        val profile = request.profile
        return when (profile.providerType) {
            TtsRemoteProviderType.OPENAI_COMPATIBLE -> buildOpenAiRequest(request, text, profile)
            TtsRemoteProviderType.AZURE_SPEECH_F0 -> buildAzureRequest(request, text, profile)
            TtsRemoteProviderType.LEGADO_HTTP_TEMPLATE -> buildLegadoRequest(request, text, profile)
        }
    }

    private fun buildOpenAiRequest(
        request: TtsSynthesisRequest,
        text: String,
        profile: TtsRemoteProfile,
    ): Request? {
        val url = profile.openAiBaseUrl.trim().toHttpUrlOrNull() ?: return null
        val format = profile.openAiResponseFormat.trim().lowercase(Locale.ROOT).ifBlank { "mp3" }
        val payload = buildJsonObject {
            put("model", profile.openAiModel.trim().ifBlank { "kokoro" })
            put("input", text)
            put("voice", request.voiceName.trim().ifBlank { profile.openAiVoice.ifBlank { "zf_xiaoyi" } })
            put("response_format", format)
            put(
                "speed",
                request.speechRate.coerceIn(
                    Wenku8UserPreferences.MIN_TTS_SPEECH_RATE,
                    Wenku8UserPreferences.MAX_TTS_SPEECH_RATE,
                ).toDouble(),
            )
        }.toString()

        val builder = Request.Builder()
            .url(url)
            .header("Accept", "audio/*")
            .header("User-Agent", USER_AGENT)
            .post(payload.toRequestBody(JSON_MEDIA_TYPE))

        val apiKey = secretStore.getSecret(TtsSecretStore.KEY_OPENAI_API_KEY).trim()
        if (apiKey.isNotEmpty()) {
            if (!isValidHttpHeaderValue(apiKey)) return null
            builder.header("Authorization", "Bearer $apiKey")
        }
        return builder.build()
    }

    private fun buildAzureRequest(
        request: TtsSynthesisRequest,
        text: String,
        profile: TtsRemoteProfile,
    ): Request? {
        val region = sanitizeAzureRegion(profile.azureRegion)
        if (region.isEmpty()) return null
        val subscriptionKey = secretStore.getSecret(TtsSecretStore.KEY_AZURE_SUBSCRIPTION_KEY).trim()
        if (subscriptionKey.isEmpty() || !isValidHttpHeaderValue(subscriptionKey)) return null

        val endpoint = "https://$region.tts.speech.microsoft.com/cognitiveservices/v1"
        val ssml = AzureSsmlBuilder.build(
            text = text,
            voiceName = request.voiceName.ifBlank { profile.azureVoiceName },
            speechRate = request.speechRate,
            pitch = request.pitch,
            style = profile.azureStyle,
            appLanguage = request.appLanguage,
        )
        return Request.Builder()
            .url(endpoint)
            .header("Ocp-Apim-Subscription-Key", subscriptionKey)
            .header("X-Microsoft-OutputFormat", "audio-24khz-48kbitrate-mono-mp3")
            .header("User-Agent", USER_AGENT)
            .post(ssml.toRequestBody(SSML_MEDIA_TYPE))
            .build()
    }

    private fun buildLegadoRequest(
        request: TtsSynthesisRequest,
        text: String,
        profile: TtsRemoteProfile,
    ): Request? {
        val renderedUrl = LegadoHttpTtsImporter.renderTemplate(
            template = profile.legadoUrlTemplate.trim(),
            text = text,
            speechRate = request.speechRate,
            pitch = request.pitch,
            voice = request.voiceName.ifBlank { profile.legadoVoice },
            urlEncodeDefaultSpeakText = true,
        )
        val url = renderedUrl.toHttpUrlOrNull() ?: return null
        val method = profile.legadoMethod.trim().uppercase(Locale.ROOT).ifBlank { "GET" }

        val builder = Request.Builder()
            .url(url)
            .header("User-Agent", USER_AGENT)

        var hasAuthHeader = false
        var explicitContentType: String? = null
        val headersJson = profile.legadoHeadersJson.trim()
        if (headersJson.isNotEmpty()) {
            val headersObj = runCatching { lenientJson.parseToJsonElement(headersJson) as? JsonObject }
                .getOrNull()
                ?: return null
            for ((k, v) in headersObj) {
                val headerKey = k.trim()
                if (headerKey.isEmpty()) continue
                if (!isValidHttpHeaderName(headerKey)) return null
                val rawVal = (v as? JsonPrimitive)?.contentOrNull.orEmpty()
                val renderedVal = LegadoHttpTtsImporter.renderTemplate(
                    template = rawVal,
                    text = text,
                    speechRate = request.speechRate,
                    pitch = request.pitch,
                    voice = request.voiceName.ifBlank { profile.legadoVoice },
                    urlEncodeDefaultSpeakText = false,
                )
                if (!isValidHttpHeaderValue(renderedVal)) return null
                if (headerKey.equals("Authorization", ignoreCase = true)) {
                    hasAuthHeader = true
                }
                if (headerKey.equals("Content-Type", ignoreCase = true)) {
                    explicitContentType = renderedVal
                }
                builder.header(headerKey, renderedVal)
            }
        }
        val secretAuth = secretStore.getSecret(TtsSecretStore.KEY_LEGADO_AUTH_HEADER).trim()
        if (!hasAuthHeader && secretAuth.isNotEmpty()) {
            if (!isValidHttpHeaderValue(secretAuth)) return null
            builder.header("Authorization", secretAuth)
        }

        if (method == "POST") {
            val renderedBody = LegadoHttpTtsImporter.renderTemplate(
                template = profile.legadoBodyTemplate,
                text = text,
                speechRate = request.speechRate,
                pitch = request.pitch,
                voice = request.voiceName.ifBlank { profile.legadoVoice },
                urlEncodeDefaultSpeakText = false,
            )
            val fallbackMediaType = if (renderedBody.trimStart().startsWith("{")) {
                JSON_MEDIA_TYPE
            } else {
                TEXT_PLAIN_MEDIA_TYPE
            }
            val bodyMediaType = explicitContentType
                ?.trim()
                ?.takeIf { it.isNotEmpty() }
                ?.toMediaTypeOrNull()
                ?: fallbackMediaType
            builder.post(renderedBody.toRequestBody(bodyMediaType))
        } else {
            builder.get()
        }
        return builder.build()
    }

    private suspend fun executeCancellable(httpRequest: Request): TtsSynthesisResult =
        suspendCancellableCoroutine { cont ->
            val call = effectiveCallFactory.newCall(httpRequest)
            cont.invokeOnCancellation { runCatching { call.cancel() } }
            call.enqueue(
                object : Callback {
                    override fun onFailure(call: Call, e: IOException) {
                        if (!cont.isActive) return
                        cont.resume(
                            TtsSynthesisResult.Failure(
                                reason = formatNetworkFailureReason(
                                    host = httpRequest.url.host,
                                    detail = e.message ?: e::class.simpleName,
                                ),
                            ),
                        )
                    }

                    override fun onResponse(call: Call, response: Response) {
                        response.use { resp ->
                            if (!cont.isActive) return
                            if (!resp.isSuccessful) {
                                val isAuth = resp.code == 401 || resp.code == 403
                                val isQuota = resp.code == 429
                                val hint = when (resp.code) {
                                    401, 403 -> "鉴权失败（HTTP ${resp.code}），请核对密钥及 Azure 区域代码是否一致"
                                    429 -> "免费额度已用尽或触发限频（HTTP 429），已自动停止远程请求以防超额"
                                    else -> "远程语音服务返回异常状态（HTTP ${resp.code}）"
                                }
                                cont.resume(
                                    TtsSynthesisResult.Failure(
                                        reason = hint,
                                        httpCode = resp.code,
                                        isAuthOrConfigError = isAuth,
                                        isFastCircuitBreak = isAuth || isQuota,
                                    ),
                                )
                                return
                            }
                            val contentType = resp.header("Content-Type").orEmpty().lowercase(Locale.ROOT)
                            if (contentType.startsWith("text/html") || contentType.startsWith("application/json")) {
                                cont.resume(
                                    TtsSynthesisResult.Failure(
                                        reason = "远程服务未返回音频流（Content-Type: $contentType）",
                                        httpCode = resp.code,
                                    ),
                                )
                                return
                            }
                            val bytes = runCatching { resp.body.bytes() }.getOrNull()
                            if (bytes == null || bytes.isEmpty()) {
                                cont.resume(
                                    TtsSynthesisResult.Failure(
                                        reason = "远程语音返回了空音频数据",
                                        httpCode = resp.code,
                                    ),
                                )
                                return
                            }
                            val ext = resolveAudioExtension(contentType)
                            val mime = contentType.substringBefore(';').ifBlank { "audio/mpeg" }
                            cont.resume(
                                TtsSynthesisResult.Success(
                                    audioBytes = bytes,
                                    mimeType = mime,
                                    fileExtension = ext,
                                ),
                            )
                        }
                    }
                },
            )
        }

    companion object {
        private const val USER_AGENT = "Wenku8AndroidV2-TTS/1.0"
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
        private val SSML_MEDIA_TYPE = "application/ssml+xml; charset=utf-8".toMediaType()
        private val TEXT_PLAIN_MEDIA_TYPE = "text/plain; charset=utf-8".toMediaType()

        /**
         * Matches OkHttp's strict HTTP header name constraint (`0x21..0x7E`, no whitespace,
         * control chars, colons, or non-ASCII chars).
         */
        internal fun isValidHttpHeaderName(name: String): Boolean =
            name.isNotEmpty() && name.all { ch -> ch in '\u0021'..'\u007e' && ch != ':' }

        /**
         * Matches OkHttp's strict HTTP header value constraint (`\t` or `0x20..0x7E`, rejecting
         * CR/LF, control chars, zero-width chars, and non-ASCII characters).
         */
        internal fun isValidHttpHeaderValue(value: String): Boolean =
            value.all { ch -> ch == '\t' || ch in '\u0020'..'\u007e' }

        /**
         * Validates user-supplied remote TTS secrets before storing or attaching them to HTTP
         * headers. Deliberately never echoes [rawValue] in the returned error message.
         */
        internal fun validateSecretHeaderValue(
            providerType: TtsRemoteProviderType,
            rawValue: String,
        ): String? {
            val trimmed = rawValue.trim()
            if (trimmed.isEmpty()) return null
            if (!isValidHttpHeaderValue(trimmed)) {
                return when (providerType) {
                    TtsRemoteProviderType.OPENAI_COMPATIBLE ->
                        "OpenAI API 密钥格式无效：仅支持可见 ASCII 英文字符与符号，不能包含中文、换行或控制字符，请重新粘贴"
                    TtsRemoteProviderType.AZURE_SPEECH_F0 ->
                        "Azure 订阅密钥格式无效：仅支持可见 ASCII 英文字符与符号，不能包含中文、换行或控制字符，请重新粘贴"
                    TtsRemoteProviderType.LEGADO_HTTP_TEMPLATE ->
                        "Authorization 请求头格式无效：仅支持可见 ASCII 字符，不能包含中文、换行或控制字符，请重新粘贴"
                }
            }
            return null
        }

        internal fun sanitizeAzureRegion(raw: String): String =
            raw.trim().lowercase(Locale.ROOT).filter { it in 'a'..'z' || it in '0'..'9' || it == '-' }

        internal fun formatNetworkFailureReason(host: String, detail: String?): String {
            val cleanDetail = detail?.take(80).orEmpty().ifBlank { "网络不可达" }
            val isLoopback = host.equals("127.0.0.1", ignoreCase = true) ||
                host.equals("localhost", ignoreCase = true) ||
                host == "::1"
            return if (isLoopback) {
                "无法连接本机地址 $host（$cleanDetail）。若语音服务部署在电脑或 NAS 上，请将地址改为局域网 IP（如 192.168.x.x）并确保处于同一 Wi-Fi"
            } else {
                "远程语音网络请求失败（$cleanDetail）"
            }
        }

        internal fun resolveAudioExtension(contentType: String): String = when {
            contentType.contains("wav") || contentType.contains("wave") -> "wav"
            contentType.contains("ogg") || contentType.contains("opus") -> "ogg"
            contentType.contains("flac") -> "flac"
            contentType.contains("aac") || contentType.contains("mp4") || contentType.contains("m4a") -> "m4a"
            else -> "mp3"
        }
    }
}

/** Snapshot of bounded disk LRU cache usage for remote/self-hosted TTS audio utterances (`#285`). */
data class TtsAudioCacheStats(
    val fileCount: Int,
    val totalBytes: Long,
    val maxBytes: Long,
)

/** Outcome of clearing [TtsAudioDiskLruCache] (`#285`). */
data class TtsAudioCacheClearResult(
    val deletedFileCount: Int,
    val reclaimedBytes: Long,
)

/**
 * Bounded 64 MiB disk LRU cache for synthesized TTS audio utterances (`#201`).
 *
 * Uses SHA-256 deterministic keys over non-secret synthesis parameters (never API keys),
 * atomic temp-file writes, and least-recently-used eviction by `lastModified`.
 */
class TtsAudioDiskLruCache(
    private val cacheDir: File,
    private val maxBytes: Long = DEFAULT_MAX_BYTES,
) {
    private val lock = Any()

    fun computeCacheKey(request: TtsSynthesisRequest): String {
        val profile = request.profile
        val rateBucket = (request.speechRate * 100f).roundToInt()
        val pitchBucket = (request.pitch * 100f).roundToInt()
        val descriptor = buildString {
            append("v1|")
            append(profile.providerType.name).append('|')
            when (profile.providerType) {
                TtsRemoteProviderType.OPENAI_COMPATIBLE -> {
                    append(profile.openAiBaseUrl.trim()).append('|')
                    append(profile.openAiModel.trim()).append('|')
                    append(profile.openAiResponseFormat.trim())
                }
                TtsRemoteProviderType.AZURE_SPEECH_F0 -> {
                    append(OkHttpTtsRemoteSynthesizer.sanitizeAzureRegion(profile.azureRegion)).append('|')
                    append(profile.azureStyle.trim())
                }
                TtsRemoteProviderType.LEGADO_HTTP_TEMPLATE -> {
                    append(profile.legadoMethod.trim()).append('|')
                    append(profile.legadoUrlTemplate.trim()).append('|')
                    append(profile.legadoBodyTemplate.trim())
                }
            }
            append('|').append(request.voiceName.trim())
            append('|').append(rateBucket)
            append('|').append(pitchBucket)
            append('|').append(request.text)
        }
        val digest = MessageDigest.getInstance("SHA-256").digest(descriptor.toByteArray(Charsets.UTF_8))
        return digest.joinToString(separator = "") { b -> "%02x".format(b) }
    }

    fun get(cacheKey: String): File? = synchronized(lock) {
        if (!cacheDir.exists()) return null
        val match = cacheDir.listFiles { file ->
            file.isFile && !file.name.endsWith(".tmp") && file.name.startsWith("$cacheKey.")
        }?.firstOrNull() ?: return null
        if (match.length() <= 0L) {
            match.delete()
            return null
        }
        match.setLastModified(System.currentTimeMillis())
        match
    }

    fun put(cacheKey: String, fileExtension: String, audioBytes: ByteArray): File = synchronized(lock) {
        if (!cacheDir.exists()) cacheDir.mkdirs()
        val safeExt = fileExtension.lowercase(Locale.ROOT).filter { it in 'a'..'z' || it in '0'..'9' }
            .ifBlank { "mp3" }
        val target = File(cacheDir, "$cacheKey.$safeExt")
        val temp = File(cacheDir, "$cacheKey.$safeExt.tmp")
        temp.writeBytes(audioBytes)
        if (target.exists()) target.delete()
        if (!temp.renameTo(target)) {
            target.writeBytes(audioBytes)
            temp.delete()
        }
        target.setLastModified(System.currentTimeMillis())
        trimToMaxSizeLocked(protectedFile = target)
        target
    }

    fun totalSizeBytes(): Long = synchronized(lock) {
        if (!cacheDir.exists()) return 0L
        cacheDir.listFiles { it.isFile && !it.name.endsWith(".tmp") }
            ?.sumOf { it.length() }
            ?: 0L
    }

    fun inspectStats(): TtsAudioCacheStats = synchronized(lock) {
        if (!cacheDir.exists()) {
            return TtsAudioCacheStats(fileCount = 0, totalBytes = 0L, maxBytes = maxBytes)
        }
        val files = cacheDir.listFiles { it.isFile && !it.name.endsWith(".tmp") }.orEmpty()
        TtsAudioCacheStats(
            fileCount = files.size,
            totalBytes = files.sumOf { it.length().coerceAtLeast(0L) },
            maxBytes = maxBytes,
        )
    }

    fun clearWithStats(): TtsAudioCacheClearResult = synchronized(lock) {
        if (!cacheDir.exists()) return TtsAudioCacheClearResult(deletedFileCount = 0, reclaimedBytes = 0L)
        var deletedCount = 0
        var reclaimed = 0L
        cacheDir.listFiles().orEmpty().forEach { file ->
            if (file.isFile) {
                val len = file.length().coerceAtLeast(0L)
                val isTmp = file.name.endsWith(".tmp")
                if (file.delete() && !isTmp) {
                    deletedCount++
                    reclaimed += len
                }
            }
        }
        TtsAudioCacheClearResult(
            deletedFileCount = deletedCount,
            reclaimedBytes = reclaimed,
        )
    }

    fun clear() {
        clearWithStats()
    }

    private fun trimToMaxSizeLocked(protectedFile: File) {
        val files = cacheDir.listFiles { it.isFile && !it.name.endsWith(".tmp") }
            ?.sortedBy { it.lastModified() }
            ?: return
        var total = files.sumOf { it.length() }
        for (file in files) {
            if (total <= maxBytes) break
            if (file.absolutePath == protectedFile.absolutePath) continue
            val len = file.length()
            if (file.delete()) {
                total -= len
            }
        }
    }

    companion object {
        const val DEFAULT_MAX_BYTES = 64L * 1024L * 1024L
        const val CACHE_SUBDIR = "tts_audio_cache_v1"
    }
}

/** Play-file boundary so unit tests can substitute ExoPlayer deterministically without native codecs. */
interface TtsFileAudioPlayer {
    fun playFile(
        file: File,
        utteranceId: String,
        playbackSpeed: Float = 1.0f,
        playbackPitch: Float = 1.0f,
        onStarted: (String) -> Unit,
        onCompleted: (String) -> Unit,
        onError: (String, String?) -> Unit,
    )

    fun stop()

    fun release()
}

/**
 * Media3 `ExoPlayer` audio playback wrapper for synthesized speech files (`#201`).
 *
 * Audio focus note: `handleAudioFocus` is intentionally set to `false` because
 * `ReaderTtsController` already holds session-scoped `TtsAudioFocusController` across utterances
 * (`#267` Android 15–17 background audio hardening).
 */
class Media3ExoPlayerFileAudioPlayer(
    context: Context,
) : TtsFileAudioPlayer {

    private val appContext = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())

    private var player: ExoPlayer? = null
    private var activeUtteranceId: String? = null
    private var startedNotified = false
    private var terminalNotified = false
    private var onStartedCallback: ((String) -> Unit)? = null
    private var onCompletedCallback: ((String) -> Unit)? = null
    private var onErrorCallback: ((String, String?) -> Unit)? = null

    private val listener = object : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) {
            val id = activeUtteranceId ?: return
            if (isPlaying && !startedNotified && !terminalNotified) {
                startedNotified = true
                onStartedCallback?.invoke(id)
            }
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            val id = activeUtteranceId ?: return
            if (playbackState == Player.STATE_ENDED && !terminalNotified) {
                terminalNotified = true
                activeUtteranceId = null
                onCompletedCallback?.invoke(id)
            }
        }

        override fun onPlayerError(error: PlaybackException) {
            val id = activeUtteranceId ?: return
            if (!terminalNotified) {
                terminalNotified = true
                activeUtteranceId = null
                onErrorCallback?.invoke(id, error.message)
            }
        }
    }

    private fun runOnMain(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            block()
        } else {
            mainHandler.post(block)
        }
    }

    private fun ensurePlayerOnMain(): ExoPlayer {
        player?.let { return it }
        val attrs = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_SPEECH)
            .build()
        return ExoPlayer.Builder(appContext)
            .setAudioAttributes(attrs, /* handleAudioFocus = */ false)
            .build()
            .also { built ->
                built.addListener(listener)
                player = built
            }
    }

    override fun playFile(
        file: File,
        utteranceId: String,
        playbackSpeed: Float,
        playbackPitch: Float,
        onStarted: (String) -> Unit,
        onCompleted: (String) -> Unit,
        onError: (String, String?) -> Unit,
    ) {
        runOnMain {
            runCatching {
                val exo = ensurePlayerOnMain()
                activeUtteranceId = utteranceId
                startedNotified = false
                terminalNotified = false
                onStartedCallback = onStarted
                onCompletedCallback = onCompleted
                onErrorCallback = onError

                exo.stop()
                exo.clearMediaItems()
                exo.playbackParameters = PlaybackParameters(
                    playbackSpeed.coerceIn(0.5f, 3.0f),
                    playbackPitch.coerceIn(0.5f, 2.0f),
                )
                exo.setMediaItem(MediaItem.fromUri(Uri.fromFile(file)))
                exo.prepare()
                exo.playWhenReady = true
            }.onFailure { err ->
                activeUtteranceId = null
                terminalNotified = true
                onError(utteranceId, err.message)
            }
        }
    }

    override fun stop() {
        runOnMain {
            activeUtteranceId = null
            terminalNotified = true
            runCatching {
                player?.stop()
                player?.clearMediaItems()
            }
        }
    }

    override fun release() {
        runOnMain {
            activeUtteranceId = null
            terminalNotified = true
            runCatching {
                player?.removeListener(listener)
                player?.release()
            }
            player = null
        }
    }
}

/**
 * Look-ahead caching `SpeechEngineAdapter` for remote & self-hosted HTTP TTS (`#201`).
 *
 * Pre-synthesizes the next 2 utterances into [TtsAudioDiskLruCache] and deduplicates concurrent
 * in-flight requests so sentence transitions are instant and gapless.
 */
class ExoPlayerAudioSpeechAdapter(
    private val synthesizer: TtsRemoteAudioSynthesizer,
    private val diskCache: TtsAudioDiskLruCache,
    private val audioPlayer: TtsFileAudioPlayer,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : SpeechEngineAdapter {

    private var scope: CoroutineScope = CoroutineScope(SupervisorJob() + ioDispatcher)
    private val generation = AtomicLong(0L)
    private val inFlight = ConcurrentHashMap<String, Deferred<File?>>()

    @Volatile
    private var activeConfig: TtsPlaybackConfig = TtsPlaybackConfig()

    @Volatile
    private var activeAppLanguage: Wenku8API.AppLanguage = Wenku8API.AppLanguage.SC

    @Volatile
    private var activeRate: Float = Wenku8UserPreferences.DEFAULT_TTS_SPEECH_RATE

    @Volatile
    private var activePitch: Float = Wenku8UserPreferences.DEFAULT_TTS_PITCH

    @Volatile
    private var currentSpeakJob: Job? = null

    @Volatile
    private var onStartedCb: (String) -> Unit = {}

    @Volatile
    private var onDoneCb: (String) -> Unit = {}

    @Volatile
    private var onErrorCb: (String) -> Unit = {}

    @Volatile
    private var lastErrorFastCircuitBreak: Boolean = false

    @Volatile
    private var lastFailureReasonMessage: String? = null

    override fun isLastErrorFastCircuitBreak(): Boolean = lastErrorFastCircuitBreak

    override fun lastErrorMessage(): String? = lastFailureReasonMessage

    private fun ensureScope(): CoroutineScope {
        val current = scope
        return if (current.coroutineContext[Job]?.isActive == true) {
            current
        } else {
            CoroutineScope(SupervisorJob() + ioDispatcher).also { scope = it }
        }
    }

    override fun activeEnginePackage(): String = TtsRemotePresets.REMOTE_ENGINE_PACKAGE_ID

    override fun listVoicesForActiveEngine(appLanguage: Wenku8API.AppLanguage): List<TtsVoiceDescriptor> =
        TtsRemotePresets.curatedVoicesFor(activeConfig.remoteProfile, appLanguage)

    override fun initialize(
        appLanguage: Wenku8API.AppLanguage,
        onInitialized: (Boolean) -> Unit,
        onUtteranceStarted: (String) -> Unit,
        onUtteranceDone: (String) -> Unit,
        onUtteranceError: (String) -> Unit,
    ) {
        initializeConfigured(
            appLanguage = appLanguage,
            config = activeConfig,
            excludedEnginePackages = emptySet(),
            onInitialized = { result -> onInitialized(result.success) },
            onUtteranceStarted = onUtteranceStarted,
            onUtteranceDone = onUtteranceDone,
            onUtteranceError = onUtteranceError,
        )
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
        activeConfig = config
        activeAppLanguage = appLanguage
        activeRate = config.speechRate
        activePitch = config.pitch
        onStartedCb = onUtteranceStarted
        onDoneCb = onUtteranceDone
        onErrorCb = onUtteranceError

        val validationError = synthesizer.validateProfile(config.remoteProfile)
            ?: synthesizer.checkRuntimeGuardrails(config.remoteProfile)
        if (validationError != null) {
            lastFailureReasonMessage = validationError
            lastErrorFastCircuitBreak = true
            onInitialized(
                TtsInitResult(
                    success = false,
                    activeEnginePackage = TtsRemotePresets.REMOTE_ENGINE_PACKAGE_ID,
                    activeEngineLabel = config.remoteProfile.displayName.ifBlank { "远程 AI 语音" },
                    diagnosticReason = TtsDiagnosticReason.ENGINE_BIND_FAILED,
                    diagnosticMessage = validationError,
                ),
            )
            return
        }
        lastFailureReasonMessage = null
        lastErrorFastCircuitBreak = false

        val voices = TtsRemotePresets.curatedVoicesFor(config.remoteProfile, appLanguage)
        onInitialized(
            TtsInitResult(
                success = true,
                activeEnginePackage = TtsRemotePresets.REMOTE_ENGINE_PACKAGE_ID,
                activeEngineLabel = config.remoteProfile.displayName.ifBlank { "远程 AI 语音" },
                activeVoiceName = config.remoteProfile.activeDefaultVoice,
                isFallbackActive = false,
                diagnosticReason = TtsDiagnosticReason.NONE,
                availableVoices = voices,
            ),
        )
    }

    override fun setSpeechRate(rate: Float) {
        activeRate = rate.coerceIn(
            Wenku8UserPreferences.MIN_TTS_SPEECH_RATE,
            Wenku8UserPreferences.MAX_TTS_SPEECH_RATE,
        )
    }

    override fun setPitch(pitch: Float) {
        activePitch = pitch.coerceIn(
            Wenku8UserPreferences.MIN_TTS_PITCH,
            Wenku8UserPreferences.MAX_TTS_PITCH,
        )
    }

    override fun speakFlush(text: String, utteranceId: String): Boolean {
        val syntheticItem = TtsUtteranceItem(
            utteranceIndex = 0,
            blockIndex = 0,
            text = text,
            spokenText = text,
            startChar = 0,
            endChar = text.length,
            speechRole = TtsSpeechRole.NARRATION,
        )
        return speakUtterance(
            item = syntheticItem,
            utteranceId = utteranceId,
            voiceNameOverride = null,
            pitchOverride = activePitch,
            speechRate = activeRate,
        )
    }

    override fun speakUtterance(
        item: TtsUtteranceItem,
        utteranceId: String,
        voiceNameOverride: String?,
        pitchOverride: Float,
        speechRate: Float,
    ): Boolean {
        val cleanText = item.spokenText.trim()
        if (cleanText.isEmpty()) return false
        val gen = generation.incrementAndGet()
        currentSpeakJob?.cancel()
        audioPlayer.stop()

        val resolvedVoice = resolveRemoteVoiceForRole(
            role = item.speechRole,
            voiceNameOverride = voiceNameOverride,
            config = activeConfig,
            appLanguage = activeAppLanguage,
        )
        val req = TtsSynthesisRequest(
            text = cleanText,
            voiceName = resolvedVoice,
            speechRate = speechRate,
            pitch = pitchOverride,
            speechRole = item.speechRole,
            appLanguage = activeAppLanguage,
            profile = activeConfig.remoteProfile,
        )

        currentSpeakJob = ensureScope().launch {
            val file = resolveOrSynthesizeAudioFile(req)
            if (generation.get() != gen) return@launch
            if (file == null || !file.exists() || file.length() <= 0L) {
                onErrorCb(utteranceId)
                return@launch
            }
            // OpenAI & Azure already bake speech rate into synthesized audio; keep pitch shift
            // only if the provider doesn't accept pitch natively (OpenAI-compatible / Legado).
            val playerPitch = when (req.profile.providerType) {
                TtsRemoteProviderType.AZURE_SPEECH_F0 -> 1.0f
                else -> pitchOverride.coerceIn(0.75f, 1.35f)
            }
            audioPlayer.playFile(
                file = file,
                utteranceId = utteranceId,
                playbackSpeed = 1.0f,
                playbackPitch = playerPitch,
                onStarted = { id -> if (generation.get() == gen) onStartedCb(id) },
                onCompleted = { id -> if (generation.get() == gen) onDoneCb(id) },
                onError = { id, _ -> if (generation.get() == gen) onErrorCb(id) },
            )
        }
        return true
    }

    override fun prefetchUpcomingUtterances(
        upcoming: List<TtsUtteranceItem>,
        appLanguage: Wenku8API.AppLanguage,
        config: TtsPlaybackConfig,
    ) {
        if (upcoming.isEmpty()) return
        if (synthesizer.validateProfile(config.remoteProfile) != null) return
        if (synthesizer.checkRuntimeGuardrails(config.remoteProfile) != null) return
        val activeScope = ensureScope()
        upcoming.take(MAX_LOOKAHEAD_UTTERANCES).forEach { item ->
            val cleanText = item.spokenText.trim()
            if (cleanText.isEmpty()) return@forEach
            val voice = resolveRemoteVoiceForRole(
                role = item.speechRole,
                voiceNameOverride = null,
                config = config,
                appLanguage = appLanguage,
            )
            val pitch = TtsVoiceGenderClassifier.resolvePitchForRole(
                role = item.speechRole,
                config = config,
                resolvedVoiceName = voice,
                activeNarratorVoiceName = config.remoteProfile.activeDefaultVoice,
            )
            val req = TtsSynthesisRequest(
                text = cleanText,
                voiceName = voice,
                speechRate = config.speechRate,
                pitch = pitch,
                speechRole = item.speechRole,
                appLanguage = appLanguage,
                profile = config.remoteProfile,
            )
            activeScope.launch {
                runCatching { resolveOrSynthesizeAudioFile(req) }
            }
        }
    }

    override fun stop() {
        generation.incrementAndGet()
        currentSpeakJob?.cancel()
        currentSpeakJob = null
        audioPlayer.stop()
    }

    override fun shutdown() {
        generation.incrementAndGet()
        currentSpeakJob?.cancel()
        currentSpeakJob = null
        inFlight.values.forEach { it.cancel() }
        inFlight.clear()
        scope.cancel()
        audioPlayer.release()
    }

    private suspend fun resolveOrSynthesizeAudioFile(request: TtsSynthesisRequest): File? {
        val cacheKey = diskCache.computeCacheKey(request)
        diskCache.get(cacheKey)?.let { cached -> return cached }

        val activeScope = ensureScope()
        val created = AtomicBoolean(false)
        val deferred = inFlight.computeIfAbsent(cacheKey) {
            created.set(true)
            activeScope.async {
                when (val result = synthesizer.synthesize(request)) {
                    is TtsSynthesisResult.Success -> {
                        lastErrorFastCircuitBreak = false
                        lastFailureReasonMessage = null
                        diskCache.put(cacheKey, result.fileExtension, result.audioBytes)
                    }
                    is TtsSynthesisResult.Failure -> {
                        lastErrorFastCircuitBreak = result.isFastCircuitBreak
                        lastFailureReasonMessage = result.reason
                        null
                    }
                }
            }
        }
        return try {
            deferred.await()
        } finally {
            if (created.get()) {
                inFlight.remove(cacheKey, deferred)
            }
        }
    }

    companion object {
        const val MAX_LOOKAHEAD_UTTERANCES = 2

        internal fun resolveRemoteVoiceForRole(
            role: TtsSpeechRole,
            voiceNameOverride: String?,
            config: TtsPlaybackConfig,
            appLanguage: Wenku8API.AppLanguage,
        ): String {
            val profile = config.remoteProfile
            val curatedNames = TtsRemotePresets.curatedVoicesFor(profile, appLanguage)
                .mapTo(HashSet()) { it.name }
            val safeOverride = voiceNameOverride?.trim().orEmpty()
                .takeIf { it.isNotEmpty() && (curatedNames.isEmpty() || it in curatedNames) }

            return when (profile.providerType) {
                TtsRemoteProviderType.OPENAI_COMPATIBLE -> {
                    if (!config.dualVoiceEnabled || role == TtsSpeechRole.NARRATION) {
                        profile.openAiVoice.trim().ifBlank { "zf_xiaoyi" }
                    } else {
                        when (role) {
                            TtsSpeechRole.DIALOGUE_MALE ->
                                profile.openAiDialogueMaleVoice.trim()
                                    .ifBlank { safeOverride ?: profile.openAiVoice.trim().ifBlank { "zm_yunxi" } }
                            TtsSpeechRole.DIALOGUE_FEMALE,
                            TtsSpeechRole.DIALOGUE_DEFAULT,
                            ->
                                profile.openAiDialogueFemaleVoice.trim()
                                    .ifBlank { safeOverride ?: profile.openAiVoice.trim().ifBlank { "zf_xiaobei" } }
                            TtsSpeechRole.NARRATION -> profile.openAiVoice.trim().ifBlank { "zf_xiaoyi" }
                        }
                    }
                }
                TtsRemoteProviderType.AZURE_SPEECH_F0 -> {
                    if (!config.dualVoiceEnabled || role == TtsSpeechRole.NARRATION) {
                        profile.azureVoiceName.trim().ifBlank { "zh-CN-XiaoyiNeural" }
                    } else {
                        when (role) {
                            TtsSpeechRole.DIALOGUE_MALE ->
                                profile.azureDialogueMaleVoice.trim()
                                    .ifBlank { safeOverride ?: profile.azureVoiceName.trim().ifBlank { "zh-CN-YunxiNeural" } }
                            TtsSpeechRole.DIALOGUE_FEMALE,
                            TtsSpeechRole.DIALOGUE_DEFAULT,
                            ->
                                profile.azureDialogueFemaleVoice.trim()
                                    .ifBlank { safeOverride ?: profile.azureVoiceName.trim().ifBlank { "zh-CN-XiaoyiNeural" } }
                            TtsSpeechRole.NARRATION -> profile.azureVoiceName.trim().ifBlank { "zh-CN-XiaoyiNeural" }
                        }
                    }
                }
                TtsRemoteProviderType.LEGADO_HTTP_TEMPLATE -> {
                    safeOverride ?: profile.legadoVoice.trim()
                }
            }
        }
    }
}

/**
 * Unified backend router bridging local Android `TextToSpeech` ([localAdapter]) and remote /
 * self-hosted HTTP TTS ([remoteAdapter]) with automatic fallback when remote configuration is
 * incomplete or trips the consecutive-error circuit breaker (`#201`).
 */
class HybridTtsSpeechEngineAdapter(
    private val localAdapter: SpeechEngineAdapter,
    private val remoteAdapter: SpeechEngineAdapter,
) : SpeechEngineAdapter {

    @Volatile
    private var activeDelegate: SpeechEngineAdapter = localAdapter

    override fun listInstalledEngines(): List<TtsEngineDescriptor> =
        localAdapter.listInstalledEngines()

    override fun listVoicesForActiveEngine(appLanguage: Wenku8API.AppLanguage): List<TtsVoiceDescriptor> =
        activeDelegate.listVoicesForActiveEngine(appLanguage)

    override fun activeEnginePackage(): String = activeDelegate.activeEnginePackage()

    override fun initialize(
        appLanguage: Wenku8API.AppLanguage,
        onInitialized: (Boolean) -> Unit,
        onUtteranceStarted: (String) -> Unit,
        onUtteranceDone: (String) -> Unit,
        onUtteranceError: (String) -> Unit,
    ) {
        activeDelegate = localAdapter
        localAdapter.initialize(
            appLanguage = appLanguage,
            onInitialized = onInitialized,
            onUtteranceStarted = onUtteranceStarted,
            onUtteranceDone = onUtteranceDone,
            onUtteranceError = onUtteranceError,
        )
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
        val wantsRemote = config.backendType == TtsBackendType.FREE_REMOTE_OR_SELF_HOSTED
        val remoteCircuitBroken = TtsRemotePresets.REMOTE_ENGINE_PACKAGE_ID in excludedEnginePackages

        if (wantsRemote && !remoteCircuitBroken) {
            localAdapter.stop()
            remoteAdapter.initializeConfigured(
                appLanguage = appLanguage,
                config = config,
                excludedEnginePackages = excludedEnginePackages,
                onInitialized = { remoteResult ->
                    if (remoteResult.success) {
                        activeDelegate = remoteAdapter
                        onInitialized(remoteResult)
                    } else if (config.autoFallbackEnabled) {
                        activeDelegate = localAdapter
                        localAdapter.initializeConfigured(
                            appLanguage = appLanguage,
                            config = config,
                            excludedEnginePackages = excludedEnginePackages,
                            onInitialized = { localResult ->
                                if (localResult.success) {
                                    onInitialized(
                                        localResult.copy(
                                            isFallbackActive = true,
                                            fallbackNoticeMessage =
                                                "远程 AI 语音暂不可用（${remoteResult.diagnosticMessage ?: "配置未完成"}），" +
                                                    "已自动切换至本机引擎 ${localResult.activeEngineLabel}",
                                        ),
                                    )
                                } else {
                                    onInitialized(remoteResult)
                                }
                            },
                            onUtteranceStarted = onUtteranceStarted,
                            onUtteranceDone = onUtteranceDone,
                            onUtteranceError = onUtteranceError,
                        )
                    } else {
                        activeDelegate = remoteAdapter
                        onInitialized(remoteResult)
                    }
                },
                onUtteranceStarted = onUtteranceStarted,
                onUtteranceDone = onUtteranceDone,
                onUtteranceError = onUtteranceError,
            )
            return
        }

        remoteAdapter.stop()
        activeDelegate = localAdapter
        localAdapter.initializeConfigured(
            appLanguage = appLanguage,
            config = config,
            excludedEnginePackages = excludedEnginePackages,
            onInitialized = { localResult ->
                if (wantsRemote && remoteCircuitBroken && localResult.success) {
                    val cause = remoteAdapter.lastErrorMessage()
                    val notice = if (!cause.isNullOrBlank()) {
                        "远程语音已保护性暂停（$cause），已自动回退至本机引擎 ${localResult.activeEngineLabel}"
                    } else {
                        "远程语音连续请求失败，已自动回退至本机引擎 ${localResult.activeEngineLabel}"
                    }
                    onInitialized(
                        localResult.copy(
                            isFallbackActive = true,
                            fallbackNoticeMessage = notice,
                        ),
                    )
                } else {
                    onInitialized(localResult)
                }
            },
            onUtteranceStarted = onUtteranceStarted,
            onUtteranceDone = onUtteranceDone,
            onUtteranceError = onUtteranceError,
        )
    }

    override fun setSpeechRate(rate: Float) = activeDelegate.setSpeechRate(rate)

    override fun setPitch(pitch: Float) = activeDelegate.setPitch(pitch)

    override fun speakFlush(text: String, utteranceId: String): Boolean =
        activeDelegate.speakFlush(text, utteranceId)

    override fun speakWithVoiceOverride(
        text: String,
        utteranceId: String,
        voiceNameOverride: String?,
    ): Boolean = activeDelegate.speakWithVoiceOverride(text, utteranceId, voiceNameOverride)

    override fun speakUtterance(
        item: TtsUtteranceItem,
        utteranceId: String,
        voiceNameOverride: String?,
        pitchOverride: Float,
        speechRate: Float,
    ): Boolean = activeDelegate.speakUtterance(
        item = item,
        utteranceId = utteranceId,
        voiceNameOverride = voiceNameOverride,
        pitchOverride = pitchOverride,
        speechRate = speechRate,
    )

    override fun prefetchUpcomingUtterances(
        upcoming: List<TtsUtteranceItem>,
        appLanguage: Wenku8API.AppLanguage,
        config: TtsPlaybackConfig,
    ) {
        activeDelegate.prefetchUpcomingUtterances(upcoming, appLanguage, config)
    }

    override fun isLastErrorFastCircuitBreak(): Boolean = activeDelegate.isLastErrorFastCircuitBreak()

    override fun lastErrorMessage(): String? = activeDelegate.lastErrorMessage()

    override fun stop() {
        localAdapter.stop()
        remoteAdapter.stop()
    }

    override fun shutdown() {
        localAdapter.shutdown()
        remoteAdapter.shutdown()
    }
}
