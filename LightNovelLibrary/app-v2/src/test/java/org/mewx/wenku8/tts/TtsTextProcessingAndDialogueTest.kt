package org.mewx.wenku8.tts

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mewx.wenku8.api.Wenku8API
import org.mewx.wenku8.reader.engine.WenkuChapterParser

class TtsTextProcessingAndDialogueTest {

    @Test
    fun voiceGenderClassifier_identifiesGoogleAzureKokoroAndFeatureGendersAccurately() {
        // Google Chinese verified voice IDs
        assertEquals(TtsVoiceGender.FEMALE, TtsVoiceGenderClassifier.classify("cmn-cn-x-ccc-local").gender)
        assertTrue(TtsVoiceGenderClassifier.classify("cmn-cn-x-ccc-local").isCuteFemaleStyle)
        assertEquals(TtsVoiceGender.MALE, TtsVoiceGenderClassifier.classify("cmn-cn-x-ccd-local").gender)
        assertEquals(TtsVoiceGender.MALE, TtsVoiceGenderClassifier.classify("cmn-cn-x-cce-network").gender)
        assertEquals(TtsVoiceGender.FEMALE, TtsVoiceGenderClassifier.classify("cmn-tw-x-ctc-local").gender)
        assertEquals(TtsVoiceGender.MALE, TtsVoiceGenderClassifier.classify("cmn-tw-x-ctd-local").gender)

        // Azure Speech F0 Neural voices
        val xiaoyi = TtsVoiceGenderClassifier.classify("zh-CN-XiaoyiNeural")
        assertEquals(TtsVoiceGender.FEMALE, xiaoyi.gender)
        assertTrue(xiaoyi.isCuteFemaleStyle)
        assertEquals(TtsVoiceGender.MALE, TtsVoiceGenderClassifier.classify("zh-CN-YunxiNeural").gender)
        assertTrue(TtsVoiceGenderClassifier.classify("zh-TW-HsiaoChenNeural").isCuteFemaleStyle)

        // Kokoro / VoxSherpa prefixes
        val kokoroFemale = TtsVoiceGenderClassifier.classify("zf_xiaobei")
        assertEquals(TtsVoiceGender.FEMALE, kokoroFemale.gender)
        assertTrue(kokoroFemale.isCuteFemaleStyle)
        assertEquals(TtsVoiceGender.MALE, TtsVoiceGenderClassifier.classify("zm_yunxi").gender)

        // Android Voice.features fallback
        assertEquals(
            TtsVoiceGender.FEMALE,
            TtsVoiceGenderClassifier.classify("vendor-voice-01", setOf("gender=female")).gender,
        )
        assertEquals(
            TtsVoiceGender.MALE,
            TtsVoiceGenderClassifier.classify("vendor-voice-02", setOf("gender=male")).gender,
        )
        assertEquals(
            TtsVoiceGender.UNKNOWN,
            TtsVoiceGenderClassifier.classify("opaque-id-999").gender,
        )
    }

    @Test
    fun voiceGenderClassifier_toleratesNullAndRawNonStringElementsFromJavaSets() {
        val nullOnlyFeatures = java.util.HashSet<String?>().apply {
            add(null)
        }
        assertEquals(
            TtsVoiceGender.UNKNOWN,
            TtsVoiceGenderClassifier.classify("vivo-oem-voice-01", nullOnlyFeatures).gender,
        )

        val mixedFemaleFeatures = java.util.HashSet<String?>().apply {
            add(null)
            add("  gender=FEMALE  ")
        }
        assertEquals(
            TtsVoiceGender.FEMALE,
            TtsVoiceGenderClassifier.classify("vivo-oem-voice-02", mixedFemaleFeatures).gender,
        )

        val mixedMaleFeatures = java.util.HashSet<String?>().apply {
            add(null)
            add("gender=m")
        }
        assertEquals(
            TtsVoiceGender.MALE,
            TtsVoiceGenderClassifier.classify("vivo-oem-voice-03", mixedMaleFeatures).gender,
        )

        @Suppress("UNCHECKED_CAST")
        val rawJavaFeatures = java.util.HashSet<Any?>().apply {
            add(null)
            add(42)
            add("female")
        } as Set<String?>
        assertEquals(
            TtsVoiceGender.FEMALE,
            TtsVoiceGenderClassifier.classify("raw-oem-voice", rawJavaFeatures).gender,
        )

        val described = TtsVoiceFormatter.describeVoiceFields(
            name = "vivo-oem-voice-04",
            localeTag = "zh-CN",
            isNetworkRequired = false,
            qualityScore = 300,
            features = mixedFemaleFeatures,
        )
        assertEquals(TtsVoiceGender.FEMALE, described.gender)
        assertTrue(described.isChinese)
    }

    @Test
    fun textCleaningPipeline_skipsDecorativeDividersAndAppliesGlobalAndBookScopedPronunciationRules() {
        assertTrue(TtsTextProcessingPipeline.isPureDecorativeLine("——————"))
        assertTrue(TtsTextProcessingPipeline.isPureDecorativeLine("  * * *  "))
        assertTrue(TtsTextProcessingPipeline.isPureDecorativeLine("◇ ◆ ☆ ★"))
        assertFalse(TtsTextProcessingPipeline.isPureDecorativeLine("少女轻轻点了点头。"))

        assertEquals(
            "真的吗！我明白了，原来如此？",
            TtsTextProcessingPipeline.cleanLightNovelText("真的吗！！！我明白了……原来如此？？？", enabled = true),
        )

        val rules = listOf(
            TtsPronunciationRule(id = "g1", pattern = "桐人", replacement = "同人", bookAid = 0),
            TtsPronunciationRule(id = "b1", pattern = "亚丝娜", replacement = "雅丝娜", bookAid = 1001),
            TtsPronunciationRule(id = "b2", pattern = "蕾姆", replacement = "雷姆", bookAid = 2002),
            TtsPronunciationRule(id = "r1", pattern = "第(\\d+)层", replacement = "第$1层楼", isRegex = true, bookAid = 0),
            TtsPronunciationRule(id = "bad", pattern = "[unclosed(", replacement = "X", isRegex = true, bookAid = 0),
            TtsPronunciationRule(id = "off", pattern = "测试", replacement = "停用", enabled = false, bookAid = 0),
        )

        val processedBook1001 = TtsTextProcessingPipeline.applyPronunciationRules(
            text = "桐人与亚丝娜和蕾姆在第10层测试。",
            rules = rules,
            bookAid = 1001,
        )
        assertEquals("同人与雅丝娜和蕾姆在第10层楼测试。", processedBook1001)

        // JSON round-trip preserves rules cleanly.
        val encoded = TtsPronunciationRuleCodec.encode(rules)
        val decoded = TtsPronunciationRuleCodec.decode(encoded)
        assertEquals(rules.size, decoded.size)
        assertEquals("亚丝娜", decoded[1].pattern)
        assertEquals(1001, decoded[1].bookAid)
    }

    @Test
    fun segmenter_splitsSentencesPreservesOffsetsAndDetectsFemaleVsMaleDialogueSpeakers() {
        val ast = WenkuChapterParser.parse(
            rawChapterText = """
                第一章 初遇

                ——————

                　　清晨的微风吹过。少年抬起头说道：「看样子今天要下雨了。」

                　　身旁的少女眨了眨眼，笑着回答：「才不是呢！快点出发吧！」

                　　「好吧，那就走吧。」他无奈地叹了口气。
            """.trimIndent(),
            aid = 1001,
            vid = 10,
            cid = 101,
            volumeTitle = "第一卷",
            chapterTitle = "第一章 初遇",
        )

        val config = TtsPlaybackConfig(
            textCleaningEnabled = true,
            dualVoiceEnabled = true,
            dialogueGenderDetectionEnabled = true,
        )
        val segments = LightNovelUtteranceSegmenter.segmentChapter(ast, config)

        // Decorative divider `——————` is skipped completely.
        assertTrue(segments.none { it.spokenText.contains("—") })

        // Verify male lead-in -> DIALOGUE_MALE.
        val boyQuote = segments.first { it.displayText.contains("看样子今天要下雨了") }
        assertEquals(TtsSpeechRole.DIALOGUE_MALE, boyQuote.speechRole)

        // Verify female lead-in -> DIALOGUE_FEMALE.
        val girlQuotes = segments.filter {
            it.displayText.contains("才不是呢") || it.displayText.contains("快点出发吧")
        }
        assertEquals(2, girlQuotes.size)
        assertTrue(girlQuotes.all { it.speechRole == TtsSpeechRole.DIALOGUE_FEMALE })

        // Verify trailing attribution (`「好吧，那就走吧。」他无奈地叹了口气。`) -> DIALOGUE_MALE.
        val trailingMaleQuote = segments.first { it.displayText.contains("好吧，那就走吧") }
        assertEquals(TtsSpeechRole.DIALOGUE_MALE, trailingMaleQuote.speechRole)

        // Verify exact `[startChar, endChar)` character span alignment against original block text!
        for (seg in segments) {
            val block = ast.blocks[seg.blockIndex]
            val originalText = when (block) {
                is org.mewx.wenku8.reader.engine.ChapterBlock.TitleBlock -> block.title
                is org.mewx.wenku8.reader.engine.ChapterBlock.ParagraphBlock -> block.text
                else -> ""
            }
            assertEquals(
                seg.displayText,
                originalText.substring(seg.startChar, seg.endChar),
            )
        }
    }

    @Test
    fun roleVoiceAndPitchResolver_selectsCuteFemaleVoiceAndAppliesBoostCleanly() {
        val voices = listOf(
            TtsVoiceFormatter.describeVoiceFields("cmn-cn-x-ccd-local", "zh-CN", false, 400),
            TtsVoiceFormatter.describeVoiceFields("cmn-cn-x-ccc-local", "zh-CN", false, 400),
        )
        val config = TtsPlaybackConfig(
            preferredVoiceName = "cmn-cn-x-ccd-local",
            dualVoiceEnabled = true,
            dialogueGenderDetectionEnabled = true,
            dialogueFemalePitchBoost = 0.12f,
        )
        val femaleVoice = TtsVoiceGenderClassifier.resolveVoiceNameForRole(
            role = TtsSpeechRole.DIALOGUE_FEMALE,
            availableVoices = voices,
            config = config,
            appLanguage = Wenku8API.AppLanguage.SC,
            isNetworkAvailable = false,
        )
        val maleVoice = TtsVoiceGenderClassifier.resolveVoiceNameForRole(
            role = TtsSpeechRole.DIALOGUE_MALE,
            availableVoices = voices,
            config = config,
            appLanguage = Wenku8API.AppLanguage.SC,
            isNetworkAvailable = false,
        )
        assertEquals("cmn-cn-x-ccc-local", femaleVoice)
        assertEquals("cmn-cn-x-ccd-local", maleVoice)

        val femalePitch = TtsVoiceGenderClassifier.resolvePitchForRole(
            role = TtsSpeechRole.DIALOGUE_FEMALE,
            config = config,
            resolvedVoiceName = femaleVoice,
            activeNarratorVoiceName = "cmn-cn-x-ccd-local",
        )
        assertEquals(1.12f, femalePitch, 0.001f)
    }

    @Test
    fun defaultsAreOptInSafe_andShortInlineTermQuotesStayInNarration() {
        // Opt-in safety: both dual-voice AND experimental dialogue gender detection default to OFF.
        val defaultConfig = TtsPlaybackConfig()
        assertFalse(defaultConfig.dualVoiceEnabled)
        assertFalse(defaultConfig.dialogueGenderDetectionEnabled)
        val defaultPrefs = org.mewx.wenku8.data.local.preferences.Wenku8UserPreferences()
        assertFalse(defaultPrefs.ttsDualVoiceEnabled)
        assertFalse(defaultPrefs.ttsDialogueGenderDetectionEnabled)

        // When dual-voice is ON with gender detection OFF, dialogue uses uniform DIALOGUE_DEFAULT role.
        val uniformDialogueConfig = TtsPlaybackConfig(
            dualVoiceEnabled = true,
            dialogueGenderDetectionEnabled = false,
        )
        val uniformSegments = LightNovelUtteranceSegmenter.segmentParagraph(
            raw = "少年沉声说道：「这是统一对话音色测试。」",
            blockIndex = 0,
            config = uniformDialogueConfig,
        )
        assertEquals(2, uniformSegments.size)
        assertEquals(TtsSpeechRole.NARRATION, uniformSegments[0].speechRole)
        assertEquals(TtsSpeechRole.DIALOGUE_DEFAULT, uniformSegments[1].speechRole)

        // Embedded short noun/skill quotes inside narration (`「圣剑」`, `「完全潜行」`) MUST NOT split voice!
        val inlineTermSegments = LightNovelUtteranceSegmenter.segmentParagraph(
            raw = "他挥出「圣剑」并启动「完全潜行」模式迎击魔王。",
            blockIndex = 1,
            config = TtsPlaybackConfig(dualVoiceEnabled = true, dialogueGenderDetectionEnabled = true),
        )
        assertEquals(1, inlineTermSegments.size)
        assertEquals(TtsSpeechRole.NARRATION, inlineTermSegments[0].speechRole)
        assertEquals("他挥出「圣剑」并启动「完全潜行」模式迎击魔王。", inlineTermSegments[0].displayText)

        // Genuine short standalone or colon-introduced dialogue STILL splits cleanly!
        val standaloneShort = LightNovelUtteranceSegmenter.segmentParagraph(
            raw = "「好！」",
            blockIndex = 2,
            config = TtsPlaybackConfig(dualVoiceEnabled = true, dialogueGenderDetectionEnabled = false),
        )
        assertEquals(1, standaloneShort.size)
        assertEquals(TtsSpeechRole.DIALOGUE_DEFAULT, standaloneShort[0].speechRole)

        val colonShort = LightNovelUtteranceSegmenter.segmentParagraph(
            raw = "少女轻声说道：「早安」",
            blockIndex = 3,
            config = TtsPlaybackConfig(dualVoiceEnabled = true, dialogueGenderDetectionEnabled = true),
        )
        assertEquals(2, colonShort.size)
        assertEquals(TtsSpeechRole.DIALOGUE_FEMALE, colonShort[1].speechRole)
    }
}
