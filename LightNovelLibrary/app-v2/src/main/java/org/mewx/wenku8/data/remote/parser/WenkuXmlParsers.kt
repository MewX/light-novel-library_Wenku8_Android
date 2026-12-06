package org.mewx.wenku8.data.remote.parser

import org.mewx.wenku8.data.repository.ParsedChapterToc
import org.mewx.wenku8.data.repository.ParsedVolumeToc
import org.mewx.wenku8.util.CrashReporter
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserException
import org.xmlpull.v1.XmlPullParserFactory
import java.io.StringReader

data class ParsedNovelFullMeta(
    val aid: Int,
    val title: String,
    val author: String = "",
    val dayHitsCount: Int = 0,
    val totalHitsCount: Int = 0,
    val pushCount: Int = 0,
    val favCount: Int = 0,
    val pressId: String = "",
    val bookStatus: String = "",
    val bookLength: Int = 0,
    val lastUpdate: String = "",
    val latestSectionCid: Int = 0,
    val latestSectionName: String = "",
    val tagsCsv: String = "",
)

data class ParsedNovelListItem(
    val aid: Int,
    val title: String = "",
    val author: String = "",
    val bookStatus: String = "",
    val lastUpdate: String = "",
    val tagsCsv: String = "",
    val introShort: String = "",
    val totalHits: Int = 0,
    val pushCount: Int = 0,
    val favCount: Int = 0,
)

data class ParsedNovelListPage(
    val totalPages: Int,
    val items: List<ParsedNovelListItem>,
)

data class ParsedCloudBookshelfEntry(
    val aid: Int,
    val lastUpdateDate: String = "",
    val title: String = "",
    val latestChapterCid: Int = 0,
    val latestChapterName: String = "",
)

data class ParsedUserInfo(
    val username: String,
    val nickname: String = "",
    val uid: Int = 0,
    val score: Int = 0,
    val experience: Int = 0,
    val rank: String = "",
)

data class ParsedDailySignResult(
    val score: Int? = null,
    val experience: Int? = null,
)

data class ParsedReviewThreadItem(
    val rid: Int,
    val title: String,
    val uid: Int,
    val userName: String,
    val replyCount: Int,
    val postTimeFormatted: String,
    val lastReplyTimeFormatted: String,
)

data class ParsedReviewThreadPage(
    val totalPages: Int,
    val items: List<ParsedReviewThreadItem>,
)

data class ParsedReviewReplyItem(
    val uid: Int,
    val userName: String,
    val replyTimeFormatted: String,
    val content: String,
)

data class ParsedReviewReplyPage(
    val totalPages: Int,
    val items: List<ParsedReviewReplyItem>,
)

/**
 * Clean, fault-tolerant Kotlin parsers for Wenku8 XML endpoints and legacy `v1.31` cached files.
 *
 * Preserves every real-world protocol quirk documented in `:app`'s `Wenku8Parser`,
 * `NovelListWithInfoParser`, `BookshelfListParser`, and `OldNovelContentParser`:
 * - Named attribute lookups (`getAttributeValue(null, "name")`) with positional fallbacks.
 * - Rejects well-formed non-novel XML lacking a `<data name="Title">` element.
 * - Handles unclosed CDATA text inside `<volume vid="..."><![CDATA[Volume Title]]>\n<chapter ...>`
 *   as well as stray `</volume>` tags.
 * - Flattens ideographic spaces (`U+3000`) and hard line breaks in `IntroPreview`.
 */
object WenkuXmlParsers {

    private const val CHAPTER_IMAGE_DELIMITER = "<!--image-->"
    private val IDEOGRAPHIC_AND_ASCII_WHITESPACE = Regex("[\\s\\u3000]+")

    fun parseNovelFullMeta(rawXml: String?): ParsedNovelFullMeta? {
        if (rawXml.isNullOrBlank() || isLikelyHtmlDocument(rawXml)) return null

        return try {
            val parser = newPullParser(rawXml)
            var foundTitle = false
            var aid = 0
            var title = ""
            var author = ""
            var dayHits = 0
            var totalHits = 0
            var pushCount = 0
            var favCount = 0
            var pressId = ""
            var bookStatus = ""
            var bookLength = 0
            var lastUpdate = ""
            var latestCid = 0
            var latestName = ""
            var tagsCsv = ""

            var eventType = parser.eventType
            while (eventType != XmlPullParser.END_DOCUMENT) {
                if (eventType == XmlPullParser.START_TAG && parser.name == "data") {
                    val fieldName = parser.getAttributeValue(null, "name")
                        ?: parser.safePositionalAttribute(0)
                    when (fieldName) {
                        "Title" -> {
                            val rawAid = parser.getAttributeValue(null, "aid")
                                ?: parser.safePositionalAttribute(1)
                            aid = rawAid.toSafeInt()
                            title = parser.nextText().trim()
                            if (aid > 0 && title.isNotEmpty()) {
                                foundTitle = true
                            }
                        }
                        "Author" -> author = parser.readValueAttributeOrText()
                        "DayHitsCount" -> dayHits = parser.readValueAttributeOrText().toSafeInt()
                        "TotalHitsCount" -> totalHits = parser.readValueAttributeOrText().toSafeInt()
                        "PushCount" -> pushCount = parser.readValueAttributeOrText().toSafeInt()
                        "FavCount" -> favCount = parser.readValueAttributeOrText().toSafeInt()
                        "PressId" -> pressId = parser.readValueAttributeOrText()
                        "BookStatus" -> bookStatus = parser.readValueAttributeOrText()
                        "BookLength" -> bookLength = parser.readValueAttributeOrText().toSafeInt()
                        "LastUpdate" -> lastUpdate = parser.readValueAttributeOrText()
                        "Tags" -> tagsCsv = parser.readValueAttributeOrText()
                        "LatestSection" -> {
                            val rawCid = parser.getAttributeValue(null, "cid")
                                ?: parser.safePositionalAttribute(1)
                            latestCid = rawCid.toSafeInt()
                            latestName = parser.nextText().trim()
                        }
                    }
                }
                eventType = parser.next()
            }

            if (!foundTitle) {
                null
            } else {
                ParsedNovelFullMeta(
                    aid = aid,
                    title = title,
                    author = author,
                    dayHitsCount = dayHits,
                    totalHitsCount = totalHits,
                    pushCount = pushCount,
                    favCount = favCount,
                    pressId = pressId,
                    bookStatus = bookStatus,
                    bookLength = bookLength,
                    lastUpdate = lastUpdate,
                    latestSectionCid = latestCid,
                    latestSectionName = latestName,
                    tagsCsv = tagsCsv,
                )
            }
        } catch (e: Exception) {
            CrashReporter.recordException("WenkuXmlParsers.parseNovelFullMeta", e)
            null
        }
    }

    /**
     * Parses `do=list` (`{aid}-volume.xml`) into ordered [ParsedVolumeToc] entries.
     *
     * Wenku8's `do=list` XML embeds each volume's title as mixed text/CDATA directly inside
     * `<volume vid="41748"><![CDATA[第一卷 ...]]>` immediately followed by child `<chapter>`
     * elements. Capturing `XmlPullParser.TEXT` events while inside `<volume>` (before `<chapter>`
     * starts) cleanly extracts the volume title without fragile substring indexing, while keeping
     * `Wenku8Parser`'s `CDATA[` fallback as a secondary safety net.
     */
    fun parseVolumeTocList(rawXml: String?): List<ParsedVolumeToc> {
        if (rawXml.isNullOrBlank() || isLikelyHtmlDocument(rawXml)) return emptyList()

        val parsedVolumes = ArrayList<MutableVolumeAccumulator>()
        var activeVolume: MutableVolumeAccumulator? = null
        try {
            val parser = newPullParser(rawXml)
            var insideChapterTag = false

            var eventType = parser.eventType
            while (eventType != XmlPullParser.END_DOCUMENT) {
                when (eventType) {
                    XmlPullParser.START_TAG -> {
                        when (parser.name) {
                            "volume" -> {
                                val vid = (parser.getAttributeValue(null, "vid")
                                    ?: parser.safePositionalAttribute(0)).toSafeInt()
                                activeVolume = if (vid > 0) MutableVolumeAccumulator(vid) else null
                            }
                            "chapter" -> {
                                insideChapterTag = true
                                val cid = (parser.getAttributeValue(null, "cid")
                                    ?: parser.safePositionalAttribute(0)).toSafeInt()
                                val chapterTitle = parser.nextText().trim()
                                insideChapterTag = false
                                if (cid > 0) {
                                    activeVolume?.chapters?.add(
                                        ParsedChapterToc(cid = cid, chapterTitle = chapterTitle),
                                    )
                                }
                            }
                        }
                    }
                    XmlPullParser.TEXT -> {
                        if (!insideChapterTag && activeVolume != null && activeVolume.titleBuilder.isEmpty()) {
                            val trimmedText = parser.text?.trim().orEmpty()
                            if (trimmedText.isNotEmpty()) {
                                activeVolume.titleBuilder.append(trimmedText)
                            }
                        }
                    }
                    XmlPullParser.END_TAG -> {
                        if (parser.name == "volume") {
                            activeVolume?.let { parsedVolumes.add(it) }
                            activeVolume = null
                        }
                    }
                }
                eventType = parser.next()
            }
        } catch (e: Exception) {
            CrashReporter.recordException("WenkuXmlParsers.parseVolumeTocList", e)
            // Preserve all completed volumes (and any in-progress volume that already collected
            // valid chapters) when server-side malformed tail XML or stray closing tags occur.
            activeVolume?.takeIf { it.chapters.isNotEmpty() }?.let { parsedVolumes.add(it) }
        }

        // Secondary fallback matching legacy Wenku8Parser in case a custom pull parser skipped
        // mixed CDATA text before child tags.
        var searchCursor = 0
        for (accumulator in parsedVolumes) {
            val volumeTagPos = rawXml.indexOf("volume", searchCursor)
            if (volumeTagPos == -1) break
            val cdataPos = rawXml.indexOf("CDATA[", volumeTagPos)
            if (cdataPos == -1) break
            val cdataEnd = rawXml.indexOf("]]", cdataPos + 6)
            if (cdataEnd == -1) break
            if (accumulator.titleBuilder.isEmpty()) {
                accumulator.titleBuilder.append(rawXml.substring(cdataPos + 6, cdataEnd).trim())
            }
            searchCursor = cdataEnd + 2
        }

        return parsedVolumes.map { accumulator ->
            ParsedVolumeToc(
                vid = accumulator.vid,
                volumeTitle = accumulator.titleBuilder.toString(),
                chapters = accumulator.chapters.toList(),
            )
        }
    }

    fun parseNovelListWithInfo(rawXml: String?): ParsedNovelListPage? {
        if (rawXml.isNullOrBlank() || isLikelyHtmlDocument(rawXml)) return null

        return try {
            val parser = newPullParser(rawXml)
            var sawResultRoot = false
            var totalPages = 0
            val items = ArrayList<ParsedNovelListItem>()
            var currentAid = 0
            var insideItem = false
            var title = ""
            var author = ""
            var status = ""
            var lastUpdate = ""
            var tags = ""
            var introShort = ""
            var totalHits = 0
            var pushCount = 0
            var favCount = 0

            var eventType = parser.eventType
            while (eventType != XmlPullParser.END_DOCUMENT) {
                when (eventType) {
                    XmlPullParser.START_TAG -> {
                        when (parser.name) {
                            "result" -> sawResultRoot = true
                            "page" -> {
                                sawResultRoot = true
                                totalPages = parser.getAttributeValue(null, "num").toSafeInt()
                            }
                            "item" -> {
                                currentAid = parser.getAttributeValue(null, "aid").toSafeInt()
                                insideItem = currentAid > 0
                                title = ""
                                author = ""
                                status = ""
                                lastUpdate = ""
                                tags = ""
                                introShort = ""
                                totalHits = 0
                                pushCount = 0
                                favCount = 0
                            }
                            "data" -> if (insideItem) {
                                when (parser.getAttributeValue(null, "name")) {
                                    "Title" -> title = parser.readValueAttributeOrText()
                                    "Author" -> author = parser.readValueAttributeOrText()
                                    "BookStatus" -> status = parser.readValueAttributeOrText()
                                    "LastUpdate" -> lastUpdate = parser.readValueAttributeOrText()
                                    "Tags" -> tags = parser.readValueAttributeOrText()
                                    "IntroPreview" -> {
                                        introShort = parser.readValueAttributeOrText()
                                            .replace(IDEOGRAPHIC_AND_ASCII_WHITESPACE, " ")
                                            .trim()
                                    }
                                    "TotalHitsCount" -> totalHits = parser.readValueAttributeOrText().toSafeInt()
                                    "PushCount" -> pushCount = parser.readValueAttributeOrText().toSafeInt()
                                    "FavCount" -> favCount = parser.readValueAttributeOrText().toSafeInt()
                                }
                            }
                        }
                    }
                    XmlPullParser.END_TAG -> {
                        if (parser.name == "item" && insideItem) {
                            items.add(
                                ParsedNovelListItem(
                                    aid = currentAid,
                                    title = title,
                                    author = author,
                                    bookStatus = status,
                                    lastUpdate = lastUpdate,
                                    tagsCsv = tags,
                                    introShort = introShort,
                                    totalHits = totalHits,
                                    pushCount = pushCount,
                                    favCount = favCount,
                                ),
                            )
                            insideItem = false
                        }
                    }
                }
                eventType = parser.next()
            }

            if (sawResultRoot) ParsedNovelListPage(totalPages = totalPages, items = items) else null
        } catch (e: Exception) {
            CrashReporter.recordException("WenkuXmlParsers.parseNovelListWithInfo", e)
            null
        }
    }

    /**
     * Parses `action=bookcase` XML. Returns `emptyList()` for a genuinely empty shelf (`<metadata/>`)
     * and `null` for non-bookshelf or malformed XML so cloud sync never misinterprets an error page
     * as an empty account shelf.
     */
    fun parseCloudBookshelfList(rawXml: String?): List<ParsedCloudBookshelfEntry>? {
        if (rawXml.isNullOrBlank() || isLikelyHtmlDocument(rawXml)) return null

        return try {
            val parser = newPullParser(rawXml)
            var sawMetadataRoot = false
            val entries = ArrayList<ParsedCloudBookshelfEntry>()
            var activeAid = 0
            var activeDate = ""
            var activeName = ""
            var activeLatestCid = 0
            var activeLatestChapterName = ""

            var eventType = parser.eventType
            while (eventType != XmlPullParser.END_DOCUMENT) {
                when (eventType) {
                    XmlPullParser.START_TAG -> {
                        when (parser.name) {
                            "metadata" -> sawMetadataRoot = true
                            "book" -> {
                                activeAid = parser.getAttributeValue(null, "aid").toSafeInt()
                                activeDate = parser.getAttributeValue(null, "date")?.trim().orEmpty()
                                activeName = ""
                                activeLatestCid = 0
                                activeLatestChapterName = ""
                            }
                            "name" -> if (activeAid > 0) {
                                activeName = parser.nextText().trim()
                            }
                            "chapter" -> if (activeAid > 0) {
                                activeLatestCid = parser.getAttributeValue(null, "cid").toSafeInt()
                                activeLatestChapterName = parser.nextText().trim()
                            }
                        }
                    }
                    XmlPullParser.END_TAG -> {
                        if (parser.name == "book" && activeAid > 0) {
                            if (entries.none { it.aid == activeAid }) {
                                entries.add(
                                    ParsedCloudBookshelfEntry(
                                        aid = activeAid,
                                        lastUpdateDate = activeDate,
                                        title = activeName,
                                        latestChapterCid = activeLatestCid,
                                        latestChapterName = activeLatestChapterName,
                                    ),
                                )
                            }
                            activeAid = 0
                        }
                    }
                }
                eventType = parser.next()
            }

            if (sawMetadataRoot) entries else null
        } catch (e: Exception) {
            CrashReporter.recordException("WenkuXmlParsers.parseCloudBookshelfList", e)
            null
        }
    }

    private val CLOUD_AID_ATTRIBUTE_REGEX = Regex("""\baid\s*=\s*["']([^"']*)["']""")

    /**
     * Parses `action=bookcase&do=list` (`Wenku8API.getBookshelfListAid`), the bare-ID sibling
     * endpoint used as a fault-tolerant fallback when `action=bookcase` contains malformed `<name>`
     * or `<chapter>` CDATA (`FavFragment.fetchShelfAidsFromIdsOnlyEndpoint` parity).
     *
     * Requires a `<metadata` root tag so captive-portal HTML or gateway errors return `null`
     * instead of `emptyList()`.
     */
    fun parseCloudBookshelfAidList(rawXml: String?): List<Int>? {
        if (rawXml.isNullOrBlank() || isLikelyHtmlDocument(rawXml)) return null
        if (!rawXml.contains("<metadata", ignoreCase = true)) return null

        val orderedUniqueAids = LinkedHashSet<Int>()
        for (match in CLOUD_AID_ATTRIBUTE_REGEX.findAll(rawXml)) {
            val aid = match.groupValues.getOrNull(1)?.trim()?.toIntOrNull() ?: continue
            if (aid > 0) {
                orderedUniqueAids.add(aid)
            }
        }
        return orderedUniqueAids.toList()
    }

    /**
     * Parses `do=bookinfo` (`Wenku8API.getNovelShortInfoUpdate_CV`) used to hydrate bare `aid`
     * search results and repair sparse feed rows. Rejects non-`<metadata>` or title-less XML.
     */
    fun parseNovelShortInfoUpdate(rawXml: String?): ParsedNovelListItem? {
        if (rawXml.isNullOrBlank() || isLikelyHtmlDocument(rawXml)) return null

        return try {
            val parser = newPullParser(rawXml)
            var sawMetadataRoot = false
            var aid = 0
            var title = ""
            var author = ""
            var bookStatus = ""
            var lastUpdate = ""
            var tags = ""
            var introShort = ""

            var eventType = parser.eventType
            while (eventType != XmlPullParser.END_DOCUMENT) {
                if (eventType == XmlPullParser.START_TAG) {
                    when (parser.name) {
                        "metadata" -> sawMetadataRoot = true
                        "data" -> if (sawMetadataRoot) {
                            val fieldName = parser.getAttributeValue(null, "name")
                                ?: parser.safePositionalAttribute(0)
                            when (fieldName) {
                                "Title" -> {
                                    val rawAid = parser.getAttributeValue(null, "aid")
                                        ?: parser.safePositionalAttribute(1)
                                    aid = rawAid.toSafeInt()
                                    title = parser.nextText().trim()
                                }
                                "Author" -> {
                                    author = (parser.getAttributeValue(null, "value")
                                        ?: parser.safePositionalAttribute(1)
                                        ?: parser.nextText()).trim()
                                }
                                "BookStatus" -> {
                                    bookStatus = (parser.getAttributeValue(null, "value")
                                        ?: parser.safePositionalAttribute(1)
                                        ?: parser.nextText()).trim()
                                }
                                "LastUpdate" -> {
                                    lastUpdate = (parser.getAttributeValue(null, "value")
                                        ?: parser.safePositionalAttribute(1)
                                        ?: parser.nextText()).trim()
                                }
                                "Tags" -> {
                                    tags = parser.readValueAttributeOrText()
                                }
                                "IntroPreview" -> {
                                    introShort = parser.readValueAttributeOrText()
                                        .replace(IDEOGRAPHIC_AND_ASCII_WHITESPACE, " ")
                                        .trim()
                                }
                            }
                        }
                    }
                }
                eventType = parser.next()
            }

            if (!sawMetadataRoot || aid <= 0 || title.isEmpty()) {
                null
            } else {
                ParsedNovelListItem(
                    aid = aid,
                    title = title,
                    author = author,
                    bookStatus = bookStatus,
                    lastUpdate = lastUpdate,
                    tagsCsv = tags,
                    introShort = introShort,
                )
            }
        } catch (e: Exception) {
            CrashReporter.recordException("WenkuXmlParsers.parseNovelShortInfoUpdate", e)
            null
        }
    }

    /**
     * Parses `action=search` XML (`<result><item aid='1306'/>...</result>`).
     *
     * Returns `emptyList()` when a valid `<result>` document contains zero matches, and `null`
     * when the payload is an error code (e.g. `"0"` / `"11"` cooldown) or gateway HTML.
     */
    fun parseSearchResultAidList(rawXml: String?): List<Int>? {
        if (rawXml.isNullOrBlank() || isLikelyHtmlDocument(rawXml)) return null

        return try {
            val parser = newPullParser(rawXml)
            var sawResultRoot = false
            val orderedUniqueAids = LinkedHashSet<Int>()

            var eventType = parser.eventType
            while (eventType != XmlPullParser.END_DOCUMENT) {
                if (eventType == XmlPullParser.START_TAG) {
                    when (parser.name) {
                        "result", "metadata", "package" -> sawResultRoot = true
                        "item" -> {
                            sawResultRoot = true
                            val aid = (parser.getAttributeValue(null, "aid")
                                ?: parser.safePositionalAttribute(0)).toSafeInt()
                            if (aid > 0) {
                                orderedUniqueAids.add(aid)
                            }
                        }
                    }
                }
                eventType = parser.next()
            }

            if (sawResultRoot) orderedUniqueAids.toList() else null
        } catch (e: Exception) {
            CrashReporter.recordException("WenkuXmlParsers.parseSearchResultAidList", e)
            null
        }
    }

    /**
     * Parses `Wenku8API.getUserInfoParams()` (`<metadata><item name="uname">...</item>...</metadata>`).
     *
     * Rejects well-formed non-userinfo XML (such as captive portals or CDN interstitials) unless
     * both `<metadata>` and a non-empty `<item name="uname">` element are present.
     */
    fun parseUserInfo(rawXml: String?): ParsedUserInfo? {
        if (rawXml.isNullOrBlank() || isLikelyHtmlDocument(rawXml)) return null

        return try {
            val parser = newPullParser(rawXml)
            var sawMetadataRoot = false
            var username: String? = null
            var nickname = ""
            var uid = 0
            var score = 0
            var experience = 0
            var rank = ""

            var eventType = parser.eventType
            while (eventType != XmlPullParser.END_DOCUMENT) {
                if (eventType == XmlPullParser.START_TAG) {
                    when (parser.name) {
                        "metadata" -> sawMetadataRoot = true
                        "item" -> if (sawMetadataRoot) {
                            val attrName = parser.getAttributeValue(null, "name")
                                ?: parser.safePositionalAttribute(0)
                            when (attrName) {
                                "uname" -> username = parser.nextText().trim()
                                "nickname" -> nickname = parser.nextText().trim()
                                "uid" -> uid = parser.nextText().toSafeInt()
                                "score" -> score = parser.nextText().toSafeInt()
                                "experience" -> experience = parser.nextText().toSafeInt()
                                "rank" -> rank = parser.nextText().trim()
                            }
                        }
                    }
                }
                eventType = parser.next()
            }

            val resolvedUsername = username?.takeIf { it.isNotEmpty() } ?: return null
            if (!sawMetadataRoot) return null

            ParsedUserInfo(
                username = resolvedUsername,
                nickname = nickname.ifEmpty { resolvedUsername },
                uid = uid,
                score = score,
                experience = experience,
                rank = rank,
            )
        } catch (e: Exception) {
            CrashReporter.recordException("WenkuXmlParsers.parseUserInfo", e)
            null
        }
    }

    /**
     * Parses Wenku8's `action=block&do=sign` first daily check-in XML response:
     * ```xml
     * <?xml version="1.0" encoding="utf-8"?>
     * <metadata>
     * <item name="score">329</item>
     * <item name="experience">329</item>
     * </metadata>
     * ```
     *
     * Rejects HTML error pages, empty `<metadata/>`, and non-numeric item text unless `<metadata>`
     * and at least one valid integer `score` or `experience` item are present.
     */
    fun parseDailySignResult(rawXml: String?): ParsedDailySignResult? {
        if (rawXml.isNullOrBlank() || isLikelyHtmlDocument(rawXml)) return null

        return try {
            val parser = newPullParser(rawXml)
            var sawMetadataRoot = false
            var score: Int? = null
            var experience: Int? = null

            var eventType = parser.eventType
            while (eventType != XmlPullParser.END_DOCUMENT) {
                if (eventType == XmlPullParser.START_TAG) {
                    when (parser.name) {
                        "metadata" -> sawMetadataRoot = true
                        "item" -> if (sawMetadataRoot) {
                            val attrName = parser.getAttributeValue(null, "name")
                                ?: parser.safePositionalAttribute(0)
                            when (attrName) {
                                "score" -> score = parser.nextText().trim().toIntOrNull()
                                "experience" -> experience = parser.nextText().trim().toIntOrNull()
                            }
                        }
                    }
                }
                eventType = parser.next()
            }

            if (!sawMetadataRoot || (score == null && experience == null)) return null
            ParsedDailySignResult(score = score, experience = experience)
        } catch (e: Exception) {
            CrashReporter.recordException("WenkuXmlParsers.parseDailySignResult", e)
            null
        }
    }

    /**
     * Parses `Wenku8API.getCommentListParams(aid, page)` (`action=review&do=list`).
     *
     * Rejects captive-portal / interstitial HTML early and recovers malformed CDATA or tag
     * markup using the same two-stage repair/lenient fallback as [parseReviewReplyPage].
     */
    fun parseReviewThreadListPage(rawXml: String?): ParsedReviewThreadPage? {
        if (rawXml.isNullOrBlank() || isLikelyHtmlDocument(rawXml)) return null

        return try {
            parseReviewThreadListPageStrictly(rawXml)
        } catch (e: XmlPullParserException) {
            recoverReviewXmlPage(
                parserName = "parseReviewThreadListPage",
                rawXml = rawXml,
                cause = e,
                strictParse = ::parseReviewThreadListPageStrictly,
                lenientParse = ::parseReviewThreadListPageLeniently,
            )
        } catch (e: Exception) {
            CrashReporter.recordException("WenkuXmlParsers.parseReviewThreadListPage", e)
            null
        }
    }

    private fun parseReviewThreadListPageStrictly(rawXml: String): ParsedReviewThreadPage? {
        val parser = newPullParser(rawXml)
        var sawValidRoot = false
        var totalPages = 1
        val items = ArrayList<ParsedReviewThreadItem>()

        var inItem = false
        var currentRid = 0
        var currentReplyCount = 0
        var currentPostTime = ""
        var currentReplyTime = ""
        var currentUid = 0
        var currentUserName = ""
        var currentTitle = ""

        var eventType = parser.eventType
        while (eventType != XmlPullParser.END_DOCUMENT) {
            when (eventType) {
                XmlPullParser.START_TAG -> when (parser.name) {
                    "metadata", "package", "result" -> sawValidRoot = true
                    "page" -> {
                        sawValidRoot = true
                        val parsedPages = (parser.getAttributeValue(null, "num")
                            ?: parser.safePositionalAttribute(0)).toSafeInt()
                        if (parsedPages >= 0) {
                            totalPages = parsedPages.coerceAtLeast(1)
                        }
                    }
                    "item" -> {
                        sawValidRoot = true
                        inItem = true
                        currentRid = parser.getAttributeValue(null, "rid").toSafeInt()
                        currentReplyCount = parser.getAttributeValue(null, "replies").toSafeInt()
                        currentPostTime = formatCompactWenkuTimestamp(
                            parser.getAttributeValue(null, "posttime"),
                        )
                        currentReplyTime = formatCompactWenkuTimestamp(
                            parser.getAttributeValue(null, "replytime"),
                        )
                        currentUid = 0
                        currentUserName = ""
                        currentTitle = ""
                    }
                    "user" -> if (inItem) {
                        currentUid = (parser.getAttributeValue(null, "uid")
                            ?: parser.safePositionalAttribute(0)).toSafeInt()
                        currentUserName = parser.nextText().trim()
                    }
                    "content" -> if (inItem) {
                        currentTitle = parser.nextText().trim()
                    }
                }

                XmlPullParser.END_TAG -> if (parser.name == "item" && inItem) {
                    inItem = false
                    if (currentRid > 0) {
                        items.add(
                            ParsedReviewThreadItem(
                                rid = currentRid,
                                title = currentTitle,
                                uid = currentUid,
                                userName = currentUserName,
                                replyCount = currentReplyCount.coerceAtLeast(0),
                                postTimeFormatted = currentPostTime,
                                lastReplyTimeFormatted = currentReplyTime.ifEmpty { currentPostTime },
                            ),
                        )
                    }
                }
            }
            eventType = parser.next()
        }

        return if (sawValidRoot) {
            ParsedReviewThreadPage(
                totalPages = totalPages,
                items = items,
            )
        } else {
            null
        }
    }

    /**
     * Parses `Wenku8API.getCommentContentParams(rid, page)` (`action=review&do=show`).
     */
    fun parseReviewReplyPage(rawXml: String?): ParsedReviewReplyPage? {
        if (rawXml.isNullOrBlank() || isLikelyHtmlDocument(rawXml)) return null

        return try {
            parseReviewReplyPageStrictly(rawXml)
        } catch (e: XmlPullParserException) {
            recoverReviewXmlPage(
                parserName = "parseReviewReplyPage",
                rawXml = rawXml,
                cause = e,
                strictParse = ::parseReviewReplyPageStrictly,
                lenientParse = ::parseReviewReplyPageLeniently,
            )
        } catch (e: Exception) {
            CrashReporter.recordException("WenkuXmlParsers.parseReviewReplyPage", e)
            null
        }
    }

    private fun parseReviewReplyPageStrictly(rawXml: String): ParsedReviewReplyPage? {
        val parser = newPullParser(rawXml)
        var sawValidRoot = false
        var totalPages = 1
        val items = ArrayList<ParsedReviewReplyItem>()

        var inItem = false
        var currentReplyTime = ""
        var currentUid = 0
        var currentUserName = ""
        var currentContent = ""

        var eventType = parser.eventType
        while (eventType != XmlPullParser.END_DOCUMENT) {
            when (eventType) {
                XmlPullParser.START_TAG -> when (parser.name) {
                    "metadata", "package", "result" -> sawValidRoot = true
                    "page" -> {
                        sawValidRoot = true
                        val parsedPages = (parser.getAttributeValue(null, "num")
                            ?: parser.safePositionalAttribute(0)).toSafeInt()
                        if (parsedPages >= 0) {
                            totalPages = parsedPages.coerceAtLeast(1)
                        }
                    }
                    "item" -> {
                        sawValidRoot = true
                        inItem = true
                        currentReplyTime = formatCompactWenkuTimestamp(
                            parser.getAttributeValue(null, "timestamp"),
                        )
                        currentUid = 0
                        currentUserName = ""
                        currentContent = ""
                    }
                    "user" -> if (inItem) {
                        currentUid = (parser.getAttributeValue(null, "uid")
                            ?: parser.safePositionalAttribute(0)).toSafeInt()
                        currentUserName = parser.nextText().trim()
                    }
                    "content" -> if (inItem) {
                        currentContent = parser.nextText().trim()
                    }
                }

                XmlPullParser.END_TAG -> if (parser.name == "item" && inItem) {
                    inItem = false
                    items.add(
                        ParsedReviewReplyItem(
                            uid = currentUid,
                            userName = currentUserName,
                            replyTimeFormatted = currentReplyTime,
                            content = currentContent,
                        ),
                    )
                }
            }
            eventType = parser.next()
        }

        return if (sawValidRoot) {
            ParsedReviewReplyPage(
                totalPages = totalPages,
                items = items,
            )
        } else {
            null
        }
    }

    /**
     * Salvages a review thread/reply XML page the strict parser rejected, most faithful repair
     * first: restore CDATA closers that lost a bracket and re-run the strict parser, then fall
     * back to lenient scanning. A recovery only leaves a breadcrumb; if nothing can be recovered
     * the original parse failure is still recorded, like every other parser here.
     */
    private inline fun <T> recoverReviewXmlPage(
        parserName: String,
        rawXml: String,
        cause: XmlPullParserException,
        strictParse: (String) -> T?,
        lenientParse: (String) -> T?,
    ): T? {
        val recovered = try {
            repairBrokenCdataClosers(rawXml)?.let { repaired ->
                try {
                    strictParse(repaired)
                } catch (_: Exception) {
                    null
                }
            } ?: lenientParse(rawXml)
        } catch (e: Exception) {
            CrashReporter.recordException("WenkuXmlParsers.${parserName}Leniently", e)
            null
        }
        if (recovered == null) {
            CrashReporter.recordException("WenkuXmlParsers.$parserName", cause)
        } else {
            CrashReporter.log("WenkuXmlParsers.$parserName recovered malformed XML")
        }
        return recovered
    }

    private const val CDATA_OPEN = "<![CDATA["
    private const val CDATA_CLOSE = "]]>"

    private val LEADING_HTML_DOCUMENT_REGEX =
        Regex("""<!doctype\s+html\b|<(?:html|head|body)\b""", RegexOption.IGNORE_CASE)
    private val REVIEW_REPLY_ENVELOPE_REGEX = Regex("""<(?:metadata|package|result|page)\b""")
    private val HTML_DOCUMENT_REGEX = Regex("""<(?:html|!doctype)\b""", RegexOption.IGNORE_CASE)
    private val REVIEW_REPLY_ITEM_REGEX =
        Regex("""<item\b([^>]*)>(.*?)(?=</item>|<item\b|\z)""", RegexOption.DOT_MATCHES_ALL)
    private val REVIEW_REPLY_TIMESTAMP_REGEX = Regex("""\btimestamp\s*=\s*["']([^"']*)["']""")
    private val REVIEW_THREAD_RID_REGEX = Regex("""\brid\s*=\s*["'](\d*)["']""")
    private val REVIEW_THREAD_REPLIES_REGEX = Regex("""\breplies\s*=\s*["'](-?\d*)["']""")
    private val REVIEW_THREAD_POSTTIME_REGEX = Regex("""\bposttime\s*=\s*["']([^"']*)["']""")
    private val REVIEW_THREAD_REPLYTIME_REGEX = Regex("""\breplytime\s*=\s*["']([^"']*)["']""")
    private val REVIEW_REPLY_USER_REGEX = Regex(
        """<user\b([^>]*)>(.*?)(?=</user>|<content\b|</item>|\z)""",
        RegexOption.DOT_MATCHES_ALL,
    )
    private val REVIEW_REPLY_UID_REGEX = Regex("""\buid\s*=\s*["'](\d*)["']""")

    // A reply may legitimately contain a literal `</user>`, so match up to `</content>` when the
    // item has one and only fall back to the other boundaries when it is missing.
    private val REVIEW_REPLY_CLOSED_CONTENT_REGEX =
        Regex("""<content\b[^>]*>(.*?)</content>""", RegexOption.DOT_MATCHES_ALL)
    private val REVIEW_REPLY_OPEN_CONTENT_REGEX = Regex(
        """<content\b[^>]*>(.*?)(?=</user>|</item>|<item\b|\z)""",
        RegexOption.DOT_MATCHES_ALL,
    )
    private val REVIEW_REPLY_PAGE_NUM_REGEX = Regex("""<page\b[^>]*?\bnum\s*=\s*["'](\d+)["']""")

    private val UNCLOSED_CDATA_BOUNDARY_REGEX = Regex("""</user>|</content>|</item>|<item\b""")
    private val XML_CHAR_REF_REGEX =
        Regex("""&(?:#x([0-9A-Fa-f]+)|#(\d+)|(amp|lt|gt|quot|apos));""")

    /**
     * Detects upstream HTML error pages and captive portals (e.g. nginx 502/503, Cloudflare
     * interstitials) before invoking `KXmlParser`, so expected upstream HTML errors degrade
     * cleanly to `null` / `emptyList()` without recording `XmlPullParserException` non-fatals.
     *
     * Inspects only the document prolog and root tag so valid Wenku8 XML whose CDATA payload
     * mentions `<html>` or `<body>` is never rejected.
     */
    internal fun isLikelyHtmlDocument(rawXml: String): Boolean {
        var idx = 0
        val len = rawXml.length
        while (idx < len) {
            while (idx < len && (rawXml[idx].isWhitespace() || rawXml[idx] == '\uFEFF')) {
                idx++
            }
            if (idx >= len) return false
            if (rawXml.startsWith("<?", idx)) {
                val end = rawXml.indexOf("?>", idx + 2)
                if (end < 0) return false
                idx = end + 2
            } else if (rawXml.startsWith("<!--", idx)) {
                val end = rawXml.indexOf("-->", idx + 4)
                if (end < 0) return false
                idx = end + 3
            } else {
                break
            }
        }
        return idx < len && LEADING_HTML_DOCUMENT_REGEX.matchesAt(rawXml, idx)
    }

    /**
     * One `<![CDATA[` section. [end] is exclusive and [contentEnd] is where the text stops, which
     * is before the closer (`]]>`, or the broken `]>`) when there is one.
     */
    private class CdataBlock(val start: Int, val end: Int, val contentEnd: Int, val brokenCloser: Boolean)

    /**
     * Finds a closer that lost a bracket inside `[fromIndex, limitExclusive)`: Wenku8 converts
     * GBK text to UTF-8, and a stray GBK lead byte at the end of a `<![CDATA[...]]>` value
     * swallows the first `]` (a valid GBK trail byte), leaving `]>`. Bounding the search by
     * [limitExclusive] keeps [scanCdataBlocks] strictly linear across multi-item pages.
     */
    private fun findBrokenCdataCloser(raw: String, fromIndex: Int, limitExclusive: Int): Int {
        var pos = fromIndex
        while (pos < limitExclusive) {
            val idx = raw.indexOf("]>", pos)
            if (idx < 0 || idx >= limitExclusive) return -1
            val precededByBracket = idx > 0 && raw[idx - 1] == ']'
            if (!precededByBracket) {
                val after = idx + 2
                if (after == raw.length ||
                    raw.startsWith("</user>", after) ||
                    raw.startsWith("</content>", after)
                ) {
                    return idx
                }
            }
            pos = idx + 2
        }
        return -1
    }

    /**
     * Finds the CDATA sections of [raw]. XML cannot nest CDATA, so a section is never allowed to
     * run across another `<![CDATA[` or past a broken closer, which would swallow the markup between
     * two elements. A section that has no closer at all stops at the next tag boundary.
     */
    private fun scanCdataBlocks(raw: String): List<CdataBlock> {
        val blocks = ArrayList<CdataBlock>()
        var from = 0
        while (true) {
            val start = raw.indexOf(CDATA_OPEN, from)
            if (start < 0) break
            val bodyStart = start + CDATA_OPEN.length
            val close = raw.indexOf(CDATA_CLOSE, bodyStart)
            val nextOpen = raw.indexOf(CDATA_OPEN, bodyStart)
            val searchLimit = when {
                close >= 0 && nextOpen >= 0 -> minOf(close, nextOpen)
                close >= 0 -> close
                nextOpen >= 0 -> nextOpen
                else -> raw.length
            }
            val broken = findBrokenCdataCloser(raw, bodyStart, searchLimit)
            val block = when {
                broken >= 0 ->
                    CdataBlock(start, broken + "]>".length, broken, brokenCloser = true)
                close >= 0 && (nextOpen < 0 || close < nextOpen) ->
                    CdataBlock(start, close + CDATA_CLOSE.length, close, brokenCloser = false)
                else -> {
                    val tagBoundary = UNCLOSED_CDATA_BOUNDARY_REGEX.find(raw, bodyStart)?.range?.first
                        ?: raw.length
                    val boundary = if (nextOpen in bodyStart until tagBoundary) nextOpen else tagBoundary
                    CdataBlock(start, boundary, boundary, brokenCloser = false)
                }
            }
            blocks.add(block)
            from = block.end
        }
        return blocks
    }

    /** Puts the missing bracket back into broken CDATA closers; null when there is none. */
    private fun repairBrokenCdataClosers(raw: String): String? {
        val broken = scanCdataBlocks(raw).filter { it.brokenCloser }
        if (broken.isEmpty()) return null
        val out = StringBuilder(raw.length + broken.size)
        var last = 0
        for (block in broken) {
            out.append(raw, last, block.contentEnd).append(CDATA_CLOSE)
            last = block.end
        }
        out.append(raw, last, raw.length)
        return out.toString()
    }

    /** XML 1.0 `Char`: this excludes the surrogates, which `Character.toChars` would pass on unpaired. */
    private fun isValidXmlCodePoint(cp: Int): Boolean {
        return cp == 0x9 || cp == 0xA || cp == 0xD ||
            cp in 0x20..0xD7FF || cp in 0xE000..0xFFFD || cp in 0x10000..0x10FFFF
    }

    /** Decodes entities and unwraps CDATA so the result matches `XmlPullParser.nextText()`. */
    private fun decodeXmlText(raw: String): String {
        // A single value that is wrapped once keeps a literal `]]>` inside it (`<![CDATA[a]]>b]]>`).
        val trimmed = raw.trim()
        if (trimmed.length >= CDATA_OPEN.length + CDATA_CLOSE.length &&
            trimmed.startsWith(CDATA_OPEN) &&
            trimmed.endsWith(CDATA_CLOSE) &&
            trimmed.indexOf(CDATA_OPEN, CDATA_OPEN.length) < 0
        ) {
            return trimmed.substring(CDATA_OPEN.length, trimmed.length - CDATA_CLOSE.length)
        }

        val out = StringBuilder()
        var last = 0
        fun appendEscaped(text: String) {
            out.append(
                XML_CHAR_REF_REGEX.replace(text) { m ->
                    val hex = m.groups[1]?.value
                    val dec = m.groups[2]?.value
                    when {
                        hex != null || dec != null -> {
                            val cp = if (hex != null) hex.toIntOrNull(16) else dec?.toIntOrNull()
                            if (cp != null && isValidXmlCodePoint(cp)) {
                                String(Character.toChars(cp))
                            } else {
                                m.value
                            }
                        }
                        m.groupValues[3] == "amp" -> "&"
                        m.groupValues[3] == "lt" -> "<"
                        m.groupValues[3] == "gt" -> ">"
                        m.groupValues[3] == "quot" -> "\""
                        else -> "'"
                    }
                },
            )
        }
        for (block in scanCdataBlocks(raw)) {
            appendEscaped(raw.substring(last, block.start))
            out.append(raw, block.start + CDATA_OPEN.length, block.contentEnd)
            last = block.end
        }
        appendEscaped(raw.substring(last))
        return out.toString()
    }

    private fun maskCdataAndValidateReviewEnvelope(rawXml: String): String? {
        // Blank out CDATA sections (same length) so literal markup inside them is never mistaken
        // for a boundary, then slice the original text by the matched ranges.
        val masked = StringBuilder(rawXml).also { sb ->
            for (block in scanCdataBlocks(rawXml)) {
                sb.replace(block.start, block.end, "x".repeat(block.end - block.start))
            }
        }.toString()
        // Same envelope check as the strict path, and HTML or other markup that merely contains
        // an `<item>` must not turn into review threads or replies.
        if (!REVIEW_REPLY_ENVELOPE_REGEX.containsMatchIn(masked) ||
            HTML_DOCUMENT_REGEX.containsMatchIn(masked)
        ) {
            return null
        }
        return masked
    }

    private fun parseReviewThreadListPageLeniently(rawXml: String): ParsedReviewThreadPage? {
        val masked = maskCdataAndValidateReviewEnvelope(rawXml) ?: return null
        val items = REVIEW_REPLY_ITEM_REGEX.findAll(masked).mapNotNull { match ->
            val attributes = match.groupValues[1]
            if (attributes.trimEnd().endsWith("/")) return@mapNotNull null // `<item .../>`
            val rid = REVIEW_THREAD_RID_REGEX.find(attributes)?.groupValues?.get(1).toSafeInt()
            if (rid <= 0) return@mapNotNull null
            val bodyRange = match.groups[2]!!.range
            val body = masked.substring(bodyRange.first, bodyRange.last + 1)
            val rawBody = rawXml.substring(bodyRange.first, bodyRange.last + 1)
            val userMatch = REVIEW_REPLY_USER_REGEX.find(body)
            val contentMatch = REVIEW_REPLY_CLOSED_CONTENT_REGEX.find(body)
                ?: REVIEW_REPLY_OPEN_CONTENT_REGEX.find(body)
            val postTime = formatCompactWenkuTimestamp(
                REVIEW_THREAD_POSTTIME_REGEX.find(attributes)?.groupValues?.get(1),
            )
            val replyTime = formatCompactWenkuTimestamp(
                REVIEW_THREAD_REPLYTIME_REGEX.find(attributes)?.groupValues?.get(1),
            )
            val replyCount = REVIEW_THREAD_REPLIES_REGEX.find(attributes)?.groupValues?.get(1)
                .toSafeInt().coerceAtLeast(0)
            ParsedReviewThreadItem(
                rid = rid,
                title = contentMatch?.groups?.get(1)?.range
                    ?.let { decodeXmlText(rawBody.substring(it.first, it.last + 1)).trim() }
                    .orEmpty(),
                uid = userMatch?.let { REVIEW_REPLY_UID_REGEX.find(it.groupValues[1]) }
                    ?.groupValues?.get(1).toSafeInt(),
                userName = userMatch?.groups?.get(2)?.range
                    ?.let { decodeXmlText(rawBody.substring(it.first, it.last + 1)).trim() }
                    .orEmpty(),
                replyCount = replyCount,
                postTimeFormatted = postTime,
                lastReplyTimeFormatted = replyTime.ifEmpty { postTime },
            )
        }.toList()
        if (items.isEmpty()) return null
        val totalPages = REVIEW_REPLY_PAGE_NUM_REGEX.find(masked)?.groupValues?.get(1).toSafeInt()
            .coerceAtLeast(1)
        return ParsedReviewThreadPage(totalPages = totalPages, items = items)
    }

    private fun parseReviewReplyPageLeniently(rawXml: String): ParsedReviewReplyPage? {
        val masked = maskCdataAndValidateReviewEnvelope(rawXml) ?: return null
        val items = REVIEW_REPLY_ITEM_REGEX.findAll(masked).mapNotNull { match ->
            val attributes = match.groupValues[1]
            if (attributes.trimEnd().endsWith("/")) return@mapNotNull null // `<item .../>`
            val bodyRange = match.groups[2]!!.range
            val body = masked.substring(bodyRange.first, bodyRange.last + 1)
            val rawBody = rawXml.substring(bodyRange.first, bodyRange.last + 1)
            val userMatch = REVIEW_REPLY_USER_REGEX.find(body)
            val contentMatch = REVIEW_REPLY_CLOSED_CONTENT_REGEX.find(body)
                ?: REVIEW_REPLY_OPEN_CONTENT_REGEX.find(body)
            val timestamp = REVIEW_REPLY_TIMESTAMP_REGEX.find(attributes)?.groupValues?.get(1)
            if (userMatch == null && contentMatch == null && timestamp == null) {
                return@mapNotNull null
            }
            ParsedReviewReplyItem(
                uid = userMatch?.let { REVIEW_REPLY_UID_REGEX.find(it.groupValues[1]) }
                    ?.groupValues?.get(1).toSafeInt(),
                userName = userMatch?.groups?.get(2)?.range
                    ?.let { decodeXmlText(rawBody.substring(it.first, it.last + 1)).trim() }
                    .orEmpty(),
                replyTimeFormatted = formatCompactWenkuTimestamp(timestamp),
                content = contentMatch?.groups?.get(1)?.range
                    ?.let { decodeXmlText(rawBody.substring(it.first, it.last + 1)).trim() }
                    .orEmpty(),
            )
        }.toList()
        if (items.isEmpty()) return null
        val totalPages = REVIEW_REPLY_PAGE_NUM_REGEX.find(masked)?.groupValues?.get(1).toSafeInt()
            .coerceAtLeast(1)
        return ParsedReviewReplyPage(totalPages = totalPages, items = items)
    }

    /**
     * Converts Wenku8's compact `YYYYMMDDHHmmss` timestamp (`20240518143022`) into
     * `"2024-05-18 14:30"` without legacy `GregorianCalendar` mutability or timezone drift.
     */
    internal fun formatCompactWenkuTimestamp(raw: String?): String {
        val clean = raw?.trim().orEmpty()
        if (clean.length >= 12 && clean.take(12).all { it.isDigit() }) {
            val year = clean.substring(0, 4)
            val month = clean.substring(4, 6)
            val day = clean.substring(6, 8)
            val hour = clean.substring(8, 10)
            val minute = clean.substring(10, 12)
            return "$year-$month-$day $hour:$minute"
        }
        return clean
    }

    /**
     * Extracts all inline `<!--image-->URL<!--image-->` illustration URLs from a chapter body.
     */
    fun extractChapterImageUrls(rawChapterText: String): List<String> {
        if (!rawChapterText.contains(CHAPTER_IMAGE_DELIMITER)) return emptyList()
        val urls = ArrayList<String>()
        var searchOffset = 0
        while (true) {
            val openMarkerIndex = rawChapterText.indexOf(CHAPTER_IMAGE_DELIMITER, searchOffset)
            if (openMarkerIndex == -1) break
            val urlStart = openMarkerIndex + CHAPTER_IMAGE_DELIMITER.length
            val closeMarkerIndex = rawChapterText.indexOf(CHAPTER_IMAGE_DELIMITER, urlStart)
            if (closeMarkerIndex == -1) break
            val extractedUrl = rawChapterText.substring(urlStart, closeMarkerIndex).trim()
            if (extractedUrl.isNotEmpty()) {
                urls.add(extractedUrl)
            }
            searchOffset = closeMarkerIndex + CHAPTER_IMAGE_DELIMITER.length
        }
        return urls
    }

    /**
     * Exact 1:1 port of `GlobalConfig.generateImageFileNameByURL(url)` so `v2.0` locates every
     * offline illustration saved by `v1.31` in `saves/imgs/` without renaming or copying files!
     *
     * Example:
     * `http://pic.wenku8.cn/pictures/1/1305/41759/50471.jpg` -> `pictures113054175950471.jpg`
     */
    fun generateLegacyImageFileName(imageUrl: String): String {
        val cleanUrl = imageUrl.substringBefore('?').trim()
        val segments = cleanUrl.split("/")
        val builder = StringBuilder()
        var passedDomainSegment = false
        for (segment in segments) {
            if (!passedDomainSegment && segment.contains(".")) {
                passedDomainSegment = true
            } else if (passedDomainSegment) {
                builder.append(segment)
            }
        }
        return builder.toString()
    }

    private class MutableVolumeAccumulator(val vid: Int) {
        val titleBuilder = StringBuilder()
        val chapters = ArrayList<ParsedChapterToc>()
    }

    private fun newPullParser(xml: String): XmlPullParser {
        val sanitizedXml = xml.trimStart('\uFEFF', ' ', '\t', '\r', '\n')
        val factory = XmlPullParserFactory.newInstance()
        return factory.newPullParser().apply {
            setInput(StringReader(sanitizedXml))
        }
    }

    private fun XmlPullParser.safePositionalAttribute(index: Int): String? {
        return if (index in 0 until attributeCount) getAttributeValue(index) else null
    }

    private fun XmlPullParser.readValueAttributeOrText(): String {
        val attrValue = getAttributeValue(null, "value")
        return (attrValue ?: nextText()).trim()
    }

    private fun String?.toSafeInt(): Int {
        if (this.isNullOrBlank()) return 0
        return this.trim().toIntOrNull() ?: 0
    }
}
