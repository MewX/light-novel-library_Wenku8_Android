package org.mewx.wenku8.tts

import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.mewx.wenku8.api.Wenku8API
import org.mewx.wenku8.reader.engine.ChapterAst
import org.mewx.wenku8.reader.engine.ChapterBlock
import java.util.Locale

/**
 * Multi-signal vocal gender & cute-female style classifier for Android system TTS voices,
 * Google Chinese voices, Microsoft Azure Neural voices, Kokoro-82M / VoxSherpa speakers, and
 * Chinese OEM / MultiTTS engines (`#201`).
 */
object TtsVoiceGenderClassifier {

    data class Classification(
        val gender: TtsVoiceGender,
        val isCuteFemaleStyle: Boolean = false,
        val personaDisplayName: String? = null,
    )

    private val googleChineseVoiceGenderMap: Map<String, TtsVoiceGender> = mapOf(
        // Verified Google Android TTS Chinese voice tokens
        "cmn-cn-x-ccc" to TtsVoiceGender.FEMALE,
        "cmn-cn-x-ssa" to TtsVoiceGender.FEMALE,
        "cmn-cn-x-sfb" to TtsVoiceGender.FEMALE,
        "cmn-cn-x-ccd" to TtsVoiceGender.MALE,
        "cmn-cn-x-cce" to TtsVoiceGender.MALE,
        "cmn-tw-x-ctc" to TtsVoiceGender.FEMALE,
        "cmn-tw-x-ctd" to TtsVoiceGender.MALE,
        "cmn-tw-x-cte" to TtsVoiceGender.MALE,
        "yue-hk-x-yud" to TtsVoiceGender.FEMALE,
        "yue-hk-x-yuf" to TtsVoiceGender.FEMALE,
        "yue-hk-x-yue" to TtsVoiceGender.MALE,
    )

    private val curatedNamedVoices: Map<String, Classification> = mapOf(
        // Microsoft Azure Speech F0 Neural Chinese voices (free tier: 500k Neural chars/month)
        "zh-cn-xiaoyineural" to Classification(TtsVoiceGender.FEMALE, isCuteFemaleStyle = true, personaDisplayName = "晓伊 · 甜美少女"),
        "zh-cn-xiaoxiaoneural" to Classification(TtsVoiceGender.FEMALE, isCuteFemaleStyle = true, personaDisplayName = "晓晓 · 自然年轻女声"),
        "zh-cn-xiaoshuangneural" to Classification(TtsVoiceGender.FEMALE, isCuteFemaleStyle = true, personaDisplayName = "晓双 · 萌系童声"),
        "zh-cn-xiaomengneural" to Classification(TtsVoiceGender.FEMALE, isCuteFemaleStyle = true, personaDisplayName = "晓梦 · 甜美梦幻"),
        "zh-cn-xiaohanneural" to Classification(TtsVoiceGender.FEMALE, isCuteFemaleStyle = false, personaDisplayName = "晓涵 · 温柔知性女声"),
        "zh-cn-xiaoxuanneural" to Classification(TtsVoiceGender.FEMALE, isCuteFemaleStyle = false, personaDisplayName = "晓萱 · 轻快女声"),
        "zh-cn-xiaozhenneural" to Classification(TtsVoiceGender.FEMALE, isCuteFemaleStyle = false, personaDisplayName = "晓甄 · 温暖女声"),
        "zh-cn-xiaorouneural" to Classification(TtsVoiceGender.FEMALE, isCuteFemaleStyle = true, personaDisplayName = "晓柔 · 软萌女声"),
        "zh-tw-hsiaochenneural" to Classification(TtsVoiceGender.FEMALE, isCuteFemaleStyle = true, personaDisplayName = "曉臻 · 繁中甜美女声"),
        "zh-tw-hsiaoyuneural" to Classification(TtsVoiceGender.FEMALE, isCuteFemaleStyle = false, personaDisplayName = "曉雨 · 繁中温柔女声"),
        "zh-hk-hiumaanneural" to Classification(TtsVoiceGender.FEMALE, isCuteFemaleStyle = true, personaDisplayName = "曉曼 · 粤语女声"),
        "zh-hk-hiugaaineural" to Classification(TtsVoiceGender.FEMALE, isCuteFemaleStyle = false, personaDisplayName = "曉佳 · 粤语女声"),
        "zh-cn-yunxineural" to Classification(TtsVoiceGender.MALE, isCuteFemaleStyle = false, personaDisplayName = "云希 · 阳光青年男声"),
        "zh-cn-yunyangneural" to Classification(TtsVoiceGender.MALE, isCuteFemaleStyle = false, personaDisplayName = "云扬 · 沉稳播音男声"),
        "zh-cn-yunjianneural" to Classification(TtsVoiceGender.MALE, isCuteFemaleStyle = false, personaDisplayName = "云健 · 热血少年男声"),
        "zh-cn-yunxianeural" to Classification(TtsVoiceGender.MALE, isCuteFemaleStyle = false, personaDisplayName = "云夏 · 少年童声"),
        "zh-tw-yunjheneural" to Classification(TtsVoiceGender.MALE, isCuteFemaleStyle = false, personaDisplayName = "雲哲 · 繁中青年男声"),
        "zh-hk-wanlungneural" to Classification(TtsVoiceGender.MALE, isCuteFemaleStyle = false, personaDisplayName = "雲龍 · 粤语男声"),
        // Kokoro-82M / VoxSherpa Chinese & Japanese open-source speakers
        "zf_xiaoyi" to Classification(TtsVoiceGender.FEMALE, isCuteFemaleStyle = true, personaDisplayName = "Kokoro 小伊 · 甜美女声"),
        "zf_xiaobei" to Classification(TtsVoiceGender.FEMALE, isCuteFemaleStyle = true, personaDisplayName = "Kokoro 小贝 · 可爱少女"),
        "zf_xiaoxiao" to Classification(TtsVoiceGender.FEMALE, isCuteFemaleStyle = true, personaDisplayName = "Kokoro 晓晓 · 自然女声"),
        "zf_xiaoni" to Classification(TtsVoiceGender.FEMALE, isCuteFemaleStyle = false, personaDisplayName = "Kokoro 小妮 · 温柔女声"),
        "zm_yunxi" to Classification(TtsVoiceGender.MALE, isCuteFemaleStyle = false, personaDisplayName = "Kokoro 云希 · 青年男声"),
        "zm_yunjian" to Classification(TtsVoiceGender.MALE, isCuteFemaleStyle = false, personaDisplayName = "Kokoro 云健 · 少年男声"),
        "zm_yunyang" to Classification(TtsVoiceGender.MALE, isCuteFemaleStyle = false, personaDisplayName = "Kokoro 云扬 · 旁白男声"),
        "zm_yunxia" to Classification(TtsVoiceGender.MALE, isCuteFemaleStyle = false, personaDisplayName = "Kokoro 云夏 · 少年男声"),
    )

    private val femaleKeywords = listOf(
        "female", "woman", "girl", "lady", "loli", "cute", "sweet", "anime",
        "xiaoyi", "xiaoxiao", "xiaoshuang", "xiaomeng", "xiaobei", "xiaoyan", "xiaomei",
        "xiaoxue", "xiaoqi", "xiaohan", "xiaorou", "hsiaochen", "hsiaoyu", "hiumaan", "hiugaai",
        "女声", "女", "少女", "萝莉", "萌", "御姐", "甜美", "可爱", "小姐姐", "小美", "小燕", "小雪", "小伊", "晓晓",
    )

    private val cuteFemaleKeywords = listOf(
        "cute", "sweet", "loli", "girl", "anime",
        "xiaoyi", "xiaoshuang", "xiaomeng", "xiaobei", "xiaorou", "hsiaochen", "xiaoxiao",
        "少女", "萝莉", "萌", "甜美", "可爱", "软萌", "小伊", "小贝", "晓双",
    )

    private val maleKeywords = listOf(
        "male", "man", "boy", "gentleman",
        "yunxi", "yunyang", "yunjian", "yunxia", "yunjhe", "wanlung", "xiaofeng", "xiaoyu_male",
        "男声", "男", "少年", "青年", "大叔", "公子", "云希", "云扬", "云健", "小峰", "播音男",
    )

    fun classify(
        voiceName: String,
        features: Set<String?> = emptySet(),
    ): Classification {
        val raw = voiceName.trim()
        val lower = raw.lowercase(Locale.ROOT)
        if (lower.isEmpty()) return Classification(TtsVoiceGender.UNKNOWN)

        // 1. Exact curated voice ID match (Azure Neural / Kokoro).
        curatedNamedVoices[lower]?.let { return it }

        // 2. Verified Google Android TTS Chinese voice prefixes.
        for ((prefix, gender) in googleChineseVoiceGenderMap) {
            if (lower.startsWith(prefix)) {
                return Classification(
                    gender = gender,
                    isCuteFemaleStyle = gender == TtsVoiceGender.FEMALE && lower.startsWith("cmn-cn-x-ccc"),
                )
            }
        }

        // 3. Kokoro / Sherpa prefix conventions (`zf_`, `jf_`, `af_`, `bf_` vs `zm_`, `jm_`, `am_`, `bm_`).
        if (lower.startsWith("zf_") || lower.startsWith("jf_") || lower.startsWith("af_") || lower.startsWith("bf_")) {
            return Classification(
                gender = TtsVoiceGender.FEMALE,
                isCuteFemaleStyle = lower.startsWith("zf_") || lower.startsWith("jf_"),
            )
        }
        if (lower.startsWith("zm_") || lower.startsWith("jm_") || lower.startsWith("am_") || lower.startsWith("bm_")) {
            return Classification(gender = TtsVoiceGender.MALE)
        }

        // 4. Android Voice.features metadata (`gender=female`, `female`, `gender=male`, etc.).
        // Defensively filter null / non-String entries from Java platform sets returned by OEM TTS engines (#280).
        val lowerFeatures = (features as Iterable<*>)
            .mapNotNull { (it as? String)?.trim()?.lowercase(Locale.ROOT) }
        if (lowerFeatures.any { it.contains("female") || it == "gender=f" || it == "f" }) {
            return Classification(
                gender = TtsVoiceGender.FEMALE,
                isCuteFemaleStyle = cuteFemaleKeywords.any { lower.contains(it) },
            )
        }
        if (lowerFeatures.any { it.contains("male") && !it.contains("female") || it == "gender=m" || it == "m" }) {
            return Classification(gender = TtsVoiceGender.MALE)
        }

        // 5. Token/keyword matching (check female before male because "female" contains "male").
        val isFemale = femaleKeywords.any { lower.contains(it) }
        if (isFemale) {
            return Classification(
                gender = TtsVoiceGender.FEMALE,
                isCuteFemaleStyle = cuteFemaleKeywords.any { lower.contains(it) },
            )
        }
        val isMale = maleKeywords.any { lower.contains(it) }
        if (isMale) {
            return Classification(gender = TtsVoiceGender.MALE)
        }

        return Classification(TtsVoiceGender.UNKNOWN)
    }

    /**
     * Curated Microsoft Azure Speech F0 Chinese voice catalog (free tier: 500,000 Neural chars/mo),
     * ordered with cute/light-novel female voices and natural narrator male voices first.
     */
    fun azureFreeTierChineseVoices(appLanguage: Wenku8API.AppLanguage): List<TtsVoiceDescriptor> {
        val entries = listOf(
            Triple("zh-CN-XiaoyiNeural", "zh-CN", "晓伊 · 甜美少女（轻小说推荐）"),
            Triple("zh-CN-XiaoxiaoNeural", "zh-CN", "晓晓 · 自然年轻女声"),
            Triple("zh-CN-XiaoshuangNeural", "zh-CN", "晓双 · 萌系少女 / 童声"),
            Triple("zh-CN-XiaomengNeural", "zh-CN", "晓梦 · 甜美梦幻女声"),
            Triple("zh-CN-XiaohanNeural", "zh-CN", "晓涵 · 温柔知性女声"),
            Triple("zh-TW-HsiaoChenNeural", "zh-TW", "曉臻 · 繁中甜美女声（轻小说推荐）"),
            Triple("zh-TW-HsiaoYuNeural", "zh-TW", "曉雨 · 繁中温柔女声"),
            Triple("zh-CN-YunxiNeural", "zh-CN", "云希 · 阳光青年男声（旁白推荐）"),
            Triple("zh-CN-YunyangNeural", "zh-CN", "云扬 · 沉稳播音男声（旁白推荐）"),
            Triple("zh-CN-YunjianNeural", "zh-CN", "云健 · 热血少年男声"),
            Triple("zh-TW-YunJheNeural", "zh-TW", "雲哲 · 繁中青年男声"),
        )
        val sorted = if (appLanguage == Wenku8API.AppLanguage.TC) {
            entries.sortedBy { if (it.second == "zh-TW") 0 else 1 }
        } else {
            entries
        }
        return sorted.map { (id, locale, label) ->
            val cls = classify(id)
            TtsVoiceDescriptor(
                name = id,
                displayLabel = label,
                localeTag = locale,
                isNetworkRequired = true,
                isChinese = true,
                qualityScore = 500,
                gender = cls.gender,
                isCuteFemaleStyle = cls.isCuteFemaleStyle,
            )
        }
    }

    /** Curated Kokoro-82M / OpenAI-compatible open-source Chinese speaker catalog. */
    fun kokoroChineseVoices(): List<TtsVoiceDescriptor> {
        val entries = listOf(
            "zf_xiaoyi" to "Kokoro 小伊 (zf_xiaoyi) · 甜美女声",
            "zf_xiaobei" to "Kokoro 小贝 (zf_xiaobei) · 可爱少女",
            "zf_xiaoxiao" to "Kokoro 晓晓 (zf_xiaoxiao) · 自然女声",
            "zf_xiaoni" to "Kokoro 小妮 (zf_xiaoni) · 温柔女声",
            "zm_yunxi" to "Kokoro 云希 (zm_yunxi) · 青年男声",
            "zm_yunjian" to "Kokoro 云健 (zm_yunjian) · 少年男声",
            "zm_yunyang" to "Kokoro 云扬 (zm_yunyang) · 播音旁白",
        )
        return entries.map { (id, label) ->
            val cls = classify(id)
            TtsVoiceDescriptor(
                name = id,
                displayLabel = label,
                localeTag = "zh-CN",
                isNetworkRequired = true,
                isChinese = true,
                qualityScore = 480,
                gender = cls.gender,
                isCuteFemaleStyle = cls.isCuteFemaleStyle,
            )
        }
    }

    /**
     * Selects the best available voice for a given [TtsSpeechRole] (narration vs. female/male
     * dialogue), honoring explicit user overrides first and falling back cleanly by gender & locale.
     */
    fun resolveVoiceNameForRole(
        role: TtsSpeechRole,
        availableVoices: List<TtsVoiceDescriptor>,
        config: TtsPlaybackConfig,
        appLanguage: Wenku8API.AppLanguage,
        isNetworkAvailable: Boolean,
    ): String? {
        if (!config.dualVoiceEnabled || role == TtsSpeechRole.NARRATION) {
            return config.preferredVoiceName.takeIf { it.isNotBlank() }
        }
        val pool = availableVoices.filter { v ->
            (!v.isNetworkRequired || isNetworkAvailable) && (v.isChinese || availableVoices.none { it.isChinese })
        }
        val narratorName = config.preferredVoiceName.trim()

        return when (role) {
            TtsSpeechRole.DIALOGUE_FEMALE,
            TtsSpeechRole.DIALOGUE_DEFAULT,
            -> {
                val explicit = config.dialogueFemaleVoiceName.trim()
                if (explicit.isNotEmpty() && (pool.isEmpty() || pool.any { it.name == explicit })) {
                    return explicit
                }
                pool.filter { it.gender == TtsVoiceGender.FEMALE }
                    .sortedWith(
                        compareBy<TtsVoiceDescriptor>(
                            { if (it.isCuteFemaleStyle) 0 else 1 },
                            { if (it.name != narratorName) 0 else 1 },
                            { if (appLanguage == Wenku8API.AppLanguage.TC && it.localeTag.contains("TW", ignoreCase = true)) 0 else 1 },
                            { -it.qualityScore },
                        ),
                    )
                    .firstOrNull()?.name
                    ?: narratorName.takeIf { it.isNotEmpty() }
            }

            TtsSpeechRole.DIALOGUE_MALE -> {
                val explicit = config.dialogueMaleVoiceName.trim()
                if (explicit.isNotEmpty() && (pool.isEmpty() || pool.any { it.name == explicit })) {
                    return explicit
                }
                pool.filter { it.gender == TtsVoiceGender.MALE }
                    .sortedWith(
                        compareBy<TtsVoiceDescriptor>(
                            { if (it.name != narratorName) 0 else 1 },
                            { if (appLanguage == Wenku8API.AppLanguage.TC && it.localeTag.contains("TW", ignoreCase = true)) 0 else 1 },
                            { -it.qualityScore },
                        ),
                    )
                    .firstOrNull()?.name
                    ?: narratorName.takeIf { it.isNotEmpty() }
            }

            TtsSpeechRole.NARRATION -> narratorName.takeIf { it.isNotEmpty() }
        }
    }

    /**
     * Computes effective playback pitch for [role], applying optional cute-female pitch lift when
     * dual-voice mode is enabled and subtle male dialogue contrast if single-voice fallback occurs.
     */
    fun resolvePitchForRole(
        role: TtsSpeechRole,
        config: TtsPlaybackConfig,
        resolvedVoiceName: String?,
        activeNarratorVoiceName: String,
    ): Float {
        val base = config.pitch
        if (!config.dualVoiceEnabled) return base
        val boost = config.dialogueFemalePitchBoost.coerceIn(0f, 0.30f)
        val effective = when (role) {
            TtsSpeechRole.DIALOGUE_FEMALE,
            TtsSpeechRole.DIALOGUE_DEFAULT,
            -> base + boost
            TtsSpeechRole.DIALOGUE_MALE -> {
                // Only apply subtle lower pitch contrast if falling back to the exact same voice.
                if (resolvedVoiceName.isNullOrBlank() || resolvedVoiceName == activeNarratorVoiceName) {
                    base - (boost * 0.65f).coerceAtMost(0.10f)
                } else {
                    base
                }
            }
            TtsSpeechRole.NARRATION -> base
        }
        return effective.coerceIn(
            org.mewx.wenku8.data.local.preferences.Wenku8UserPreferences.MIN_TTS_PITCH,
            org.mewx.wenku8.data.local.preferences.Wenku8UserPreferences.MAX_TTS_PITCH,
        )
    }
}

/** JSON serializer for [TtsPronunciationRule] lists (portable backup & import/export safe). */
object TtsPronunciationRuleCodec {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        prettyPrint = true
    }

    fun encode(rules: List<TtsPronunciationRule>): String {
        if (rules.isEmpty()) return ""
        return runCatching { json.encodeToString(rules) }.getOrDefault("")
    }

    fun decode(rawJson: String): List<TtsPronunciationRule> {
        val trimmed = rawJson.trim()
        if (trimmed.isEmpty()) return emptyList()
        return runCatching {
            json.decodeFromString<List<TtsPronunciationRule>>(trimmed)
                .filter { it.pattern.isNotBlank() }
        }.getOrDefault(emptyList())
    }

    /** Curated starter presets for common light-novel polyphones and punctuation expressions. */
    fun lightNovelStarterPresets(): List<TtsPronunciationRule> = listOf(
        TtsPronunciationRule(
            id = "preset_ln_chong_die",
            pattern = "重逢",
            replacement = "虫逢",
            isRegex = false,
            enabled = true,
            note = "常见多音字「重(chóng)逢」矫正",
        ),
        TtsPronunciationRule(
            id = "preset_ln_yi_hang",
            pattern = "一行人",
            replacement = "一形人",
            isRegex = false,
            enabled = true,
            note = "常见多音字「一行(xíng)人」矫正",
        ),
        TtsPronunciationRule(
            id = "preset_ln_zhao_xi",
            pattern = "朝夕",
            replacement = "招夕",
            isRegex = false,
            enabled = true,
            note = "常见多音字「朝(zhāo)夕」矫正",
        ),
        TtsPronunciationRule(
            id = "preset_ln_le_qu",
            pattern = "乐曲",
            replacement = "月曲",
            isRegex = false,
            enabled = true,
            note = "常见多音字「乐(yuè)曲」矫正",
        ),
    )
}

/** JSON serializer for non-secret [TtsRemoteProfile]. */
object TtsRemoteProfileCodec {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    fun encode(profile: TtsRemoteProfile): String =
        runCatching { json.encodeToString(profile) }.getOrDefault("")

    fun decode(rawJson: String): TtsRemoteProfile {
        val trimmed = rawJson.trim()
        if (trimmed.isEmpty()) return TtsRemoteProfile()
        return runCatching { json.decodeFromString<TtsRemoteProfile>(trimmed) }
            .getOrDefault(TtsRemoteProfile())
    }
}

/**
 * Light-novel text cleaning pipeline & safe pronunciation replacement engine (`#201`).
 *
 * Strips noisy divider lines (`———`, `***`, `===`, `◇`, `★`), collapses repeated exclamation /
 * ellipsis runs into natural pauses, and applies global + per-book pronunciation rules safely.
 */
object TtsTextProcessingPipeline {
    private const val MAX_REGEX_PATTERN_LENGTH = 160

    private val decorativeSymbolOnlyRegex = Regex(
        "^[\\s\\p{Z}—–\\-_=*·•・….~～◇◆☆★■□●○△▲▽▼◎※†‡§/|\\\\<>《》【】「」『』()（）\\[\\]{}:：;；,，.。!！?？]+$",
    )
    private val repeatedDashOrWaveRegex = Regex("[—–\\-_=*·•・~～◇◆☆★■□●○]{3,}")
    private val ellipsisRunRegex = Regex("(…{2,}|\\.{3,}|。{3,})")
    private val multiBangRegex = Regex("[!！]{2,}")
    private val multiQuestionRegex = Regex("[?？]{2,}")
    private val zeroWidthCharsRegex = Regex("[\\u200B-\\u200D\\uFEFF]")
    private val whitespaceCollapseRegex = Regex("[\\t\\u00A0\\u3000 ]{2,}")

    fun isPureDecorativeLine(raw: String): Boolean {
        val trimmed = zeroWidthCharsRegex.replace(raw, "").trim()
        if (trimmed.isEmpty()) return true
        return decorativeSymbolOnlyRegex.matches(trimmed)
    }

    fun cleanLightNovelText(raw: String, enabled: Boolean): String {
        var text = zeroWidthCharsRegex.replace(raw, "").trim()
        if (text.isEmpty()) return ""
        if (!enabled) return text
        if (isPureDecorativeLine(text)) return ""

        text = repeatedDashOrWaveRegex.replace(text, "，")
        text = ellipsisRunRegex.replace(text, "，")
        text = multiBangRegex.replace(text, "！")
        text = multiQuestionRegex.replace(text, "？")
        text = whitespaceCollapseRegex.replace(text, " ")
        return text.trim()
    }

    fun applyPronunciationRules(
        text: String,
        rules: List<TtsPronunciationRule>,
        bookAid: Int = 0,
    ): String {
        if (text.isEmpty() || rules.isEmpty()) return text
        var result = text
        for (rule in rules) {
            if (!rule.enabled) continue
            if (rule.bookAid > 0 && bookAid > 0 && rule.bookAid != bookAid) continue
            if (rule.bookAid > 0 && bookAid <= 0) continue
            val pat = rule.pattern
            if (pat.isEmpty() || pat.length > MAX_REGEX_PATTERN_LENGTH) continue
            result = if (rule.isRegex) {
                runCatching { Regex(pat).replace(result, rule.replacement) }.getOrDefault(result)
            } else {
                result.replace(pat, rule.replacement)
            }
        }
        return result
    }

    fun processForSpeech(
        raw: String,
        textCleaningEnabled: Boolean,
        rules: List<TtsPronunciationRule>,
        bookAid: Int = 0,
    ): String {
        val cleaned = cleanLightNovelText(raw, enabled = textCleaningEnabled)
        if (cleaned.isEmpty()) return ""
        return applyPronunciationRules(cleaned, rules, bookAid)
    }
}

/**
 * Sentence-level utterance segmenter + Japanese light-novel narration / dialogue / speaker-gender
 * attribution analyzer (`#201`).
 *
 * Every emitted segment preserves exact `[startChar, endChar)` character indices inside the
 * original [ChapterBlock.text] so sub-paragraph sentence highlighting stays 100% aligned with
 * rendered page text even after text cleaning and pronunciation replacement.
 */
object LightNovelUtteranceSegmenter {

    private const val SOFT_CLAUSE_SPLIT_THRESHOLD = 115

    data class UtteranceSegment(
        val blockIndex: Int,
        val startChar: Int,
        val endChar: Int,
        val displayText: String,
        val spokenText: String,
        val speechRole: TtsSpeechRole = TtsSpeechRole.NARRATION,
    )

    private data class RawSpan(
        val start: Int,
        val end: Int,
        val isDialogue: Boolean,
    )

    private val openingToClosingQuote: Map<Char, Char> = mapOf(
        '「' to '」',
        '『' to '』',
        '“' to '”',
    )

    private val femaleAttributionMarkers = listOf(
        "美少女", "大小姐", "小女孩", "女孩子", "女学生", "女主角", "小妹妹", "大师姐", "小师妹",
        "少女", "女孩", "女生", "女子", "女人", "姐姐", "妹妹", "学姐", "学妹", "小姐", "公主",
        "女王", "王女", "圣女", "魔女", "女仆", "妈妈", "母亲", "阿姨", "老婆", "妻子", "巫女",
        "女神", "萝莉", "御姐", "师姐", "师妹", "夫人", "姑娘", "丫头", "她",
    )

    private val maleAttributionMarkers = listOf(
        "男主角", "男孩子", "男学生", "小男孩", "大师兄", "小师弟",
        "少年", "男孩", "男生", "男子", "男人", "哥哥", "弟弟", "学长", "学弟", "大叔", "先生",
        "父亲", "爸爸", "老者", "老人", "爷爷", "国王", "王子", "魔王", "骑士", "丈夫", "师兄",
        "师弟", "小子", "青年", "壮汉", "老爷", "他",
    )

    fun segmentChapter(
        ast: ChapterAst,
        config: TtsPlaybackConfig,
    ): List<UtteranceSegment> {
        val out = ArrayList<UtteranceSegment>(ast.blocks.size * 2)
        var lastNarrationContext = ""

        for (block in ast.blocks) {
            val raw = when (block) {
                is ChapterBlock.TitleBlock -> block.title
                is ChapterBlock.ParagraphBlock -> block.text
                is ChapterBlock.IllustrationBlock -> continue
            }
            if (raw.isBlank()) continue
            if (config.textCleaningEnabled && TtsTextProcessingPipeline.isPureDecorativeLine(raw)) {
                continue
            }

            val blockSegments = segmentParagraph(
                raw = raw,
                blockIndex = block.blockIndex,
                bookAid = ast.aid,
                config = config,
                previousNarrationContext = lastNarrationContext,
            )
            if (blockSegments.isNotEmpty()) {
                out.addAll(blockSegments)
                val latestNarration = blockSegments
                    .lastOrNull { it.speechRole == TtsSpeechRole.NARRATION }
                    ?.displayText
                if (!latestNarration.isNullOrBlank()) {
                    lastNarrationContext = latestNarration
                }
            }
        }
        return out
    }

    fun segmentParagraph(
        raw: String,
        blockIndex: Int,
        bookAid: Int = 0,
        config: TtsPlaybackConfig = TtsPlaybackConfig(),
        previousNarrationContext: String = "",
    ): List<UtteranceSegment> {
        if (raw.isBlank()) return emptyList()
        if (config.textCleaningEnabled && TtsTextProcessingPipeline.isPureDecorativeLine(raw)) {
            return emptyList()
        }

        val topSpans = if (config.dualVoiceEnabled) {
            splitDialogueAndNarrationSpans(raw)
        } else {
            listOf(RawSpan(0, raw.length, isDialogue = false))
        }

        val result = ArrayList<UtteranceSegment>(topSpans.size * 2)
        var runningNarrationContext = previousNarrationContext

        for (i in topSpans.indices) {
            val span = topSpans[i]
            val role = if (!span.isDialogue) {
                TtsSpeechRole.NARRATION
            } else if (!config.dialogueGenderDetectionEnabled) {
                TtsSpeechRole.DIALOGUE_DEFAULT
            } else {
                val leadIn = topSpans.getOrNull(i - 1)
                    ?.takeIf { !it.isDialogue }
                    ?.let { raw.substring(it.start, it.end) }
                    .orEmpty()
                val trailing = topSpans.getOrNull(i + 1)
                    ?.takeIf { !it.isDialogue }
                    ?.let { raw.substring(it.start, it.end) }
                    .orEmpty()
                inferDialogueSpeakerRole(
                    leadInContext = leadIn,
                    trailingContext = trailing,
                    previousNarrationContext = runningNarrationContext,
                )
            }

            val sentenceBounds = splitSentenceBounds(raw, span.start, span.end, maxChunkLength = 1200)
            for ((sStart, sEnd) in sentenceBounds) {
                val slice = raw.substring(sStart, sEnd)
                val display = slice.trim()
                if (display.isEmpty()) continue
                val spoken = TtsTextProcessingPipeline.processForSpeech(
                    raw = slice,
                    textCleaningEnabled = config.textCleaningEnabled,
                    rules = config.pronunciationRules,
                    bookAid = bookAid,
                )
                if (spoken.isEmpty()) continue
                // Trim leading/trailing whitespace from highlight offsets so highlights hug the sentence tightly.
                var tightStart = sStart
                var tightEnd = sEnd
                while (tightStart < tightEnd && raw[tightStart].isWhitespace()) tightStart++
                while (tightEnd > tightStart && raw[tightEnd - 1].isWhitespace()) tightEnd--
                result.add(
                    UtteranceSegment(
                        blockIndex = blockIndex,
                        startChar = tightStart,
                        endChar = tightEnd,
                        displayText = display,
                        spokenText = spoken,
                        speechRole = role,
                    ),
                )
            }

            if (!span.isDialogue) {
                val narrText = raw.substring(span.start, span.end).trim()
                if (narrText.isNotEmpty()) {
                    runningNarrationContext = narrText
                }
            }
        }
        return result
    }

    internal fun inferDialogueSpeakerRole(
        leadInContext: String,
        trailingContext: String,
        previousNarrationContext: String,
    ): TtsSpeechRole {
        // Priority 1: immediate same-paragraph lead-in before the quote (strongest attribution).
        detectGenderFromText(leadInContext, preferLastMention = true)?.let { return it }
        // Priority 2: immediate trailing speech tag after the quote (`「……」少女说道。`).
        val trailingHead = trailingContext.trim().take(28)
        detectGenderFromText(trailingHead, preferLastMention = false)?.let { return it }
        // Priority 3: immediately preceding narration paragraph/sentence for standalone dialogue lines.
        val prevTail = previousNarrationContext.trim().takeLast(60)
        detectGenderFromText(prevTail, preferLastMention = true)?.let { return it }
        return TtsSpeechRole.DIALOGUE_DEFAULT
    }

    private fun detectGenderFromText(
        text: String,
        preferLastMention: Boolean,
    ): TtsSpeechRole? {
        if (text.isBlank()) return null
        val femaleIdx = findBestMarkerIndex(text, femaleAttributionMarkers, preferLastMention)
        val maleIdx = findBestMarkerIndex(text, maleAttributionMarkers, preferLastMention)
        if (femaleIdx < 0 && maleIdx < 0) return null
        if (femaleIdx >= 0 && maleIdx < 0) return TtsSpeechRole.DIALOGUE_FEMALE
        if (maleIdx >= 0 && femaleIdx < 0) return TtsSpeechRole.DIALOGUE_MALE
        return if (preferLastMention) {
            if (femaleIdx >= maleIdx) TtsSpeechRole.DIALOGUE_FEMALE else TtsSpeechRole.DIALOGUE_MALE
        } else {
            if (femaleIdx <= maleIdx) TtsSpeechRole.DIALOGUE_FEMALE else TtsSpeechRole.DIALOGUE_MALE
        }
    }

    private fun findBestMarkerIndex(
        text: String,
        markers: List<String>,
        preferLast: Boolean,
    ): Int {
        var best = -1
        for (marker in markers) {
            val idx = if (preferLast) text.lastIndexOf(marker) else text.indexOf(marker)
            if (idx < 0) continue
            if (best < 0 || (preferLast && idx > best) || (!preferLast && idx < best)) {
                best = idx
            }
        }
        return best
    }

    private const val MAX_INLINE_TERM_QUOTE_LENGTH = 4

    private fun isLikelyInlineTermQuote(
        text: String,
        openIdx: Int,
        closeIdx: Int,
    ): Boolean {
        val inner = text.substring(openIdx + 1, closeIdx).trim()
        if (inner.isEmpty() || inner.length > MAX_INLINE_TERM_QUOTE_LENGTH) return false
        val hasDialoguePunctuation = inner.any {
            it == '，' || it == ',' || it == '。' || it == '！' || it == '!' ||
                it == '？' || it == '?' || it == '…' || it == '—' || it == '～' || it == '~'
        }
        if (hasDialoguePunctuation) return false

        val before = text.substring(0, openIdx).trimEnd()
        val after = text.substring(closeIdx + 1).trimStart()
        // Standalone quote at start of paragraph (`「好」`) or preceded by a speech colon (`说道：「好」`)
        // is genuine dialogue; short unpunctuated quotes embedded mid-narration (`挥出「圣剑」冲向`) are terms.
        if (before.isEmpty()) return false
        val prevChar = before.last()
        if (prevChar == '：' || prevChar == ':') return false
        return after.isNotEmpty()
    }

    private fun splitDialogueAndNarrationSpans(text: String): List<RawSpan> {
        val spans = ArrayList<RawSpan>()
        var cursor = 0
        var i = 0
        val n = text.length
        while (i < n) {
            val expectedClose = openingToClosingQuote[text[i]]
            if (expectedClose != null) {
                val closeIdx = text.indexOf(expectedClose, startIndex = i + 1)
                if (closeIdx > i + 1) {
                    if (isLikelyInlineTermQuote(text, i, closeIdx)) {
                        i = closeIdx + 1
                        continue
                    }
                    if (i > cursor) {
                        spans.add(RawSpan(cursor, i, isDialogue = false))
                    }
                    spans.add(RawSpan(i, closeIdx + 1, isDialogue = true))
                    cursor = closeIdx + 1
                    i = closeIdx + 1
                    continue
                }
            }
            i++
        }
        if (cursor < n) {
            spans.add(RawSpan(cursor, n, isDialogue = false))
        }
        return spans.ifEmpty { listOf(RawSpan(0, n, isDialogue = false)) }
    }

    private fun splitSentenceBounds(
        text: String,
        start: Int,
        end: Int,
        maxChunkLength: Int = 1200,
    ): List<Pair<Int, Int>> {
        val bounds = ArrayList<Pair<Int, Int>>()
        var segStart = start
        var i = start
        while (i < end) {
            val c = text[i]
            val isHardBreak = c == '。' || c == '！' || c == '？' || c == '!' || c == '?'
            val isSoftBreak = (c == '；' || c == ';') && (i - segStart >= SOFT_CLAUSE_SPLIT_THRESHOLD)
            val isMaxLenBreak = (i - segStart + 1) >= maxChunkLength
            if (isHardBreak || isSoftBreak || isMaxLenBreak) {
                var segEnd = i + 1
                // Consume consecutive terminators (`！？`, `……`) and closing quotes (`」』”"`).
                if (!isMaxLenBreak) {
                    while (segEnd < end && isTrailingSentencePunctuation(text[segEnd])) {
                        segEnd++
                    }
                }
                bounds.add(segStart to segEnd)
                segStart = segEnd
                i = segEnd
                continue
            }
            i++
        }
        if (segStart < end) {
            bounds.add(segStart to end)
        }
        return bounds
    }

    private fun isTrailingSentencePunctuation(c: Char): Boolean =
        c == '。' || c == '！' || c == '？' || c == '!' || c == '?' ||
            c == '」' || c == '』' || c == '”' || c == '"' || c == '）' || c == ')'
}
