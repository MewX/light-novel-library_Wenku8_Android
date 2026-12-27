package org.mewx.wenku8.data.remote.parser

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color as AndroidColor
import android.graphics.Paint
import androidx.test.core.app.ApplicationProvider
import coil3.ImageLoader
import coil3.decode.DataSource
import coil3.fetch.SourceFetchResult
import coil3.request.Options
import coil3.toUri
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.mewx.wenku8.data.media.OfflineFirstWenkuImageFetcher
import org.mewx.wenku8.data.media.WenkuHttpsRedirectUpgradeInterceptor
import org.mewx.wenku8.data.media.WenkuImageRequests
import org.mewx.wenku8.data.media.WenkuImageUrlPolicy
import org.mewx.wenku8.data.media.WenkuImageValidator
import org.mewx.wenku8.data.media.WenkuImmutableImageCacheInterceptor
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import java.io.IOException
import java.net.SocketException
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.charset.Charset
import java.nio.charset.StandardCharsets

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class WenkuXmlParsersAndImageFetcherTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun parseReviewReplyPage_malformedReply_keepsRecoverableReplies() {
        val xml = """
            <?xml version="1.0" encoding="utf-8"?>
            <metadata>
              <page num="3"/>
              <item timestamp="20240518143022">
                <user uid="12345">奇诺旅人</user>
                <content>正常回复</content>
              </item>
              <item timestamp="20240518150109">
                <user uid="67890">艾尔梅斯</user>
                <content>缺少结束标签</user>
              </item>
            </metadata>
        """.trimIndent()

        val page = WenkuXmlParsers.parseReviewReplyPage(xml)

        assertNotNull(page)
        assertEquals(3, page!!.totalPages)
        assertEquals(2, page.items.size)
        assertEquals(12345, page.items[0].uid)
        assertEquals("正常回复", page.items[0].content)
        assertEquals(67890, page.items[1].uid)
        assertEquals("艾尔梅斯", page.items[1].userName)
        assertEquals("缺少结束标签", page.items[1].content)
        assertEquals("2024-05-18 15:01", page.items[1].replyTimeFormatted)
    }

    @Test
    fun parseReviewReplyPage_malformedReply_decodesTextAndIgnoresCdataMarkup() {
        val xml = """
            <?xml version="1.0" encoding="utf-8"?>
            <metadata>
              <page num="2"/>
              <item timestamp="20240518143022">
                <user uid="1"><![CDATA[Tom & <Jerry>]]></user>
                <content>A &amp; B &lt;c&gt; &#65;&#x42; <![CDATA[x &amp; <item> y]]></content>
              </item>
              <item timestamp="20240518150109">
                <user uid="2">Bob</user>
                <content>broken</user>
              </item>
            </metadata>
        """.trimIndent()

        val page = WenkuXmlParsers.parseReviewReplyPage(xml)

        assertNotNull(page)
        assertEquals(2, page!!.totalPages)
        assertEquals(2, page.items.size)
        assertEquals("Tom & <Jerry>", page.items[0].userName)
        assertEquals("A & B <c> AB x &amp; <item> y", page.items[0].content)
        assertEquals("Bob", page.items[1].userName)
        assertEquals("broken", page.items[1].content)
    }

    // Wenku8 converts GBK review text to UTF-8 inside CDATA. A value ending on a stray GBK lead
    // byte merges with the first `]` of `]]>` (0xC3 0x5D is 羃, 0xB9 0x5D is 筣), leaving `]>`.

    @Test
    fun parseReviewReplyPage_brokenContentCloser_keepsEveryReplyAndFloorOrder() {
        val xml = """
            <?xml version="1.0" encoding="utf-8"?>
            <metadata>
              <page num="2"/>
              <item timestamp='20251231015321'>
                <user uid='1001'><![CDATA[UserA]]></user>
                <content><![CDATA[示例内容羃]></content>
              </item>
              <item timestamp='20260127211024'>
                <user uid='1002'><![CDATA[UserB]]></user>
                <content><![CDATA[下一条回复]]></content>
              </item>
            </metadata>
        """.trimIndent()

        val page = WenkuXmlParsers.parseReviewReplyPage(xml)

        assertNotNull(page)
        assertEquals(2, page!!.totalPages)
        assertEquals(2, page.items.size)
        assertEquals(1001, page.items[0].uid)
        assertEquals("UserA", page.items[0].userName)
        assertEquals("示例内容羃", page.items[0].content)
        assertEquals("2025-12-31 01:53", page.items[0].replyTimeFormatted)
        assertEquals(1002, page.items[1].uid)
        assertEquals("UserB", page.items[1].userName)
        assertEquals("下一条回复", page.items[1].content)
    }

    @Test
    fun parseReviewReplyPage_brokenUserCloser_keepsUserNameAndContent() {
        val xml = """
            <?xml version="1.0" encoding="utf-8"?>
            <metadata>
              <item timestamp='20261126212957'>
                <user uid='1003'><![CDATA[用户名筣]></user>
                <content><![CDATA[正常回复]]></content>
              </item>
            </metadata>
        """.trimIndent()

        val page = WenkuXmlParsers.parseReviewReplyPage(xml)

        assertNotNull(page)
        assertEquals(1, page!!.items.size)
        assertEquals(1003, page.items[0].uid)
        assertEquals("用户名筣", page.items[0].userName)
        assertEquals("正常回复", page.items[0].content)
    }

    @Test
    fun parseReviewReplyPage_brokenCloserNextToOtherDamage_doesNotLeakMarkupOrShiftFloors() {
        // The missing `</content>` in the fourth item keeps the strict parser failing even after the
        // closers are repaired, so this exercises the lenient fallback on both production shapes.
        val xml = """
            <?xml version="1.0" encoding="utf-8"?>
            <metadata>
              <page num="3"/>
              <item timestamp='20251231015321'>
                <user uid='1001'><![CDATA[UserA]]></user>
                <content><![CDATA[示例内容羃]></content>
              </item>
              <item timestamp='20260127211024'>
                <user uid='1002'><![CDATA[UserB]]></user>
                <content><![CDATA[下一条回复]]></content>
              </item>
              <item timestamp='20261126212957'>
                <user uid='1003'><![CDATA[用户名筣]></user>
                <content><![CDATA[正常回复]]></content>
              </item>
              <item timestamp='20261127000000'>
                <user uid='1004'>UserD</user>
                <content>no closing tag</user>
              </item>
            </metadata>
        """.trimIndent()

        val page = WenkuXmlParsers.parseReviewReplyPage(xml)

        assertNotNull(page)
        assertEquals(3, page!!.totalPages)
        assertEquals(listOf(1001, 1002, 1003, 1004), page.items.map { it.uid })
        assertEquals(listOf("UserA", "UserB", "用户名筣", "UserD"), page.items.map { it.userName })
        assertEquals(
            listOf("示例内容羃", "下一条回复", "正常回复", "no closing tag"),
            page.items.map { it.content },
        )
        page.items.forEach {
            assertFalse(it.userName, it.userName.contains('<') || it.userName.contains("]>"))
            assertFalse(it.content, it.content.contains('<') || it.content.contains("]>"))
        }
    }

    @Test
    fun parseReviewReplyPage_unclosedCdataOnFinalItem_isUnwrapped() {
        // No later `]]>` exists, so nothing may be left of `<![CDATA[` or the broken `]>`. Entities
        // inside the unclosed CDATA are literal text, like in a closed one.
        val xml = """
            <?xml version="1.0" encoding="utf-8"?>
            <metadata>
              <item timestamp='20240518143022'>
                <user uid='1'>Bob</user>
                <content>broken</user>
              </item>
              <item timestamp='20240518150109'>
                <user uid='2'><![CDATA[Amy]]></user>
                <content><![CDATA[A &amp; B 羃]></content>
              </item>
            </metadata>
        """.trimIndent()

        val page = WenkuXmlParsers.parseReviewReplyPage(xml)

        assertNotNull(page)
        assertEquals(2, page!!.items.size)
        assertEquals("Amy", page.items[1].userName)
        assertEquals("A &amp; B 羃", page.items[1].content)
    }

    @Test
    fun parseReviewReplyPage_cdataWithoutAnyCloser_stopsAtTheTagBoundary() {
        val xml = """
            <?xml version="1.0" encoding="utf-8"?>
            <metadata>
              <item timestamp='20240518143022'>
                <user uid='1'><![CDATA[Bob</user>
                <content><![CDATA[never closed</content>
              </item>
              <item timestamp='20240518150109'>
                <user uid='2'>Amy</user>
                <content>fine</content>
              </item>
            </metadata>
        """.trimIndent()

        val page = WenkuXmlParsers.parseReviewReplyPage(xml)

        assertNotNull(page)
        assertEquals(2, page!!.items.size)
        assertEquals("Bob", page.items[0].userName)
        assertEquals("never closed", page.items[0].content)
        assertEquals("Amy", page.items[1].userName)
        assertEquals("fine", page.items[1].content)
    }

    @Test
    fun parseReviewReplyPage_literalCdataCloserInsideValue_isKept() {
        val xml = """
            <?xml version="1.0" encoding="utf-8"?>
            <metadata>
              <item timestamp='20240518143022'>
                <user uid='1'>Bob</user>
                <content><![CDATA[foo]]>bar]]></content>
              </item>
              <item timestamp='20240518150109'>
                <user uid='2'>Amy</user>
                <content>broken</user>
              </item>
            </metadata>
        """.trimIndent()

        val page = WenkuXmlParsers.parseReviewReplyPage(xml)

        assertNotNull(page)
        assertEquals(2, page!!.items.size)
        assertEquals("foo]]>bar", page.items[0].content)
        assertEquals("broken", page.items[1].content)
    }

    @Test
    fun parseReviewReplyPage_malformedMarkupWithoutWenkuEnvelope_returnsNull() {
        val html = "<html><body><hr><item>foo</body></html>"
        val feed = "<feed><entry><item>foo</feed>"

        assertNull(WenkuXmlParsers.parseReviewReplyPage(html))
        assertNull(WenkuXmlParsers.parseReviewReplyPage(feed))
        // An HTML page that mentions a Wenku8 tag name is still not a reply page.
        assertNull(
            WenkuXmlParsers.parseReviewReplyPage(
                "<!DOCTYPE html><html><body><page><item><user>x</body></html>",
            ),
        )
    }

    @Test
    fun parseReviewReplyPage_malformedReply_skipsEmptyAndSelfClosingItems() {
        val xml = """
            <?xml version="1.0" encoding="utf-8"?>
            <metadata>
              <item timestamp="20240518143022"/>trailing text
              <item></item>
              <item timestamp="20240518150109">
                <user uid="2">Amy</user>
                <content>broken</user>
              </item>
            </metadata>
        """.trimIndent()

        val page = WenkuXmlParsers.parseReviewReplyPage(xml)

        assertNotNull(page)
        assertEquals(1, page!!.items.size)
        assertEquals("Amy", page.items[0].userName)
        assertEquals("broken", page.items[0].content)
    }

    @Test
    fun parseReviewReplyPage_malformedReply_matchesWholeAttributeNames() {
        val xml = """
            <?xml version="1.0" encoding="utf-8"?>
            <metadata>
              <page maxnum="99" num="4"/>
              <item xtimestamp="20000101000000" timestamp="20240518150109">
                <user xuid="9" uid="7">Amy</user>
                <content>broken</user>
              </item>
            </metadata>
        """.trimIndent()

        val page = WenkuXmlParsers.parseReviewReplyPage(xml)

        assertNotNull(page)
        assertEquals(4, page!!.totalPages)
        assertEquals(7, page.items[0].uid)
        assertEquals("2024-05-18 15:01", page.items[0].replyTimeFormatted)
    }

    @Test
    fun parseReviewReplyPage_malformedReply_keepsLiteralUserTagInsideContent() {
        val xml = """
            <?xml version="1.0" encoding="utf-8"?>
            <metadata>
              <item timestamp="20240518150109">
                <user uid="7">Amy</user>
                <content>use the </user> tag</content>
              </item>
            </metadata>
        """.trimIndent()

        val page = WenkuXmlParsers.parseReviewReplyPage(xml)

        assertNotNull(page)
        assertEquals("use the </user> tag", page!!.items[0].content)
    }

    @Test
    fun parseReviewReplyPage_malformedReply_decodesOnlyValidCharacterReferences() {
        val xml = """
            <?xml version="1.0" encoding="utf-8"?>
            <metadata>
              <item timestamp="20240518150109">
                <user uid="7">Amy</user>
                <content>&#x1F600; &#xD800; &#55357; &#0; &#65;</user>
              </item>
            </metadata>
        """.trimIndent()

        val page = WenkuXmlParsers.parseReviewReplyPage(xml)

        assertNotNull(page)
        // Surrogates and NUL are not XML characters: they stay as written, never as lone surrogates.
        assertEquals("\uD83D\uDE00 &#xD800; &#55357; &#0; A", page!!.items[0].content)
    }

    @Test
    fun parseReviewThreadListPage_brokenUserAndContentClosers_keepsAllThreads() {
        val xml = """
            <?xml version="1.0" encoding="utf-8"?>
            <metadata>
              <page num='5'/>
              <item rid='79800' posttime='20251231015321' replies='3' replytime='20260101083000'>
                <user uid='1001'><![CDATA[用户名筣]></user>
                <content><![CDATA[第一卷读后感]]></content>
              </item>
              <item rid='79826' posttime='20260127211024' replies='0' replytime=''>
                <user uid='1002'><![CDATA[UserB]]></user>
                <content><![CDATA[示例标题羃]></content>
              </item>
              <item rid='79900' posttime='20260201120000' replies='12' replytime='20260202134500'>
                <user uid='1003'><![CDATA[UserC]]></user>
                <content><![CDATA[正常主题]]></content>
              </item>
            </metadata>
        """.trimIndent()

        val page = WenkuXmlParsers.parseReviewThreadListPage(xml)

        assertNotNull(page)
        assertEquals(5, page!!.totalPages)
        assertEquals(listOf(79800, 79826, 79900), page.items.map { it.rid })
        assertEquals(listOf("用户名筣", "UserB", "UserC"), page.items.map { it.userName })
        assertEquals(listOf("第一卷读后感", "示例标题羃", "正常主题"), page.items.map { it.title })
        assertEquals(listOf(3, 0, 12), page.items.map { it.replyCount })
        assertEquals("2026-01-01 08:30", page.items[0].lastReplyTimeFormatted)
        assertEquals("2026-01-27 21:10", page.items[1].lastReplyTimeFormatted)
    }

    @Test
    fun parseReviewThreadListPage_brokenCloserNextToOtherDamage_recoversLenientlyAndSkipsInvalidRid() {
        val xml = """
            <?xml version="1.0" encoding="utf-8"?>
            <metadata>
              <page maxnum='99' num='4'/>
              <item rid='999' posttime='20260101000000'/>trailing
              <item posttime='20260101000000'>
                <user uid='1'>NoRid</user>
                <content>ignored</content>
              </item>
              <item xrid='1' rid='501' posttime='20260115102000' replies='-2' replytime=''>
                <user xuid='9' uid='1001'><![CDATA[用户名筣]></user>
                <content><![CDATA[标题 &amp; <item> 羃]></content>
              </item>
              <item rid='502' posttime='20260116113000' replies='8' replytime='20260117124500'>
                <user uid='1002'>Bob</user>
                <content>A &amp; B</user>
              </item>
            </metadata>
        """.trimIndent()

        val page = WenkuXmlParsers.parseReviewThreadListPage(xml)

        assertNotNull(page)
        assertEquals(4, page!!.totalPages)
        assertEquals(listOf(501, 502), page.items.map { it.rid })
        assertEquals(1001, page.items[0].uid)
        assertEquals("用户名筣", page.items[0].userName)
        assertEquals("标题 &amp; <item> 羃", page.items[0].title)
        assertEquals(0, page.items[0].replyCount)
        assertEquals("2026-01-15 10:20", page.items[0].lastReplyTimeFormatted)
        assertEquals(1002, page.items[1].uid)
        assertEquals("Bob", page.items[1].userName)
        assertEquals("A & B", page.items[1].title)
        assertEquals(8, page.items[1].replyCount)
        assertEquals("2026-01-17 12:45", page.items[1].lastReplyTimeFormatted)
    }

    @Test
    fun parseReviewThreadListPage_malformedNonWenkuMarkup_returnsNull() {
        assertNull(WenkuXmlParsers.parseReviewThreadListPage("<html><body><hr><item rid='1'>foo</body></html>"))
        assertNull(WenkuXmlParsers.parseReviewThreadListPage("<feed><entry><item rid='1'>foo</feed>"))
        assertNull(
            WenkuXmlParsers.parseReviewThreadListPage(
                "<!DOCTYPE html><html><body><page><item rid='1'><user>x</body></html>",
            ),
        )
    }

    @Test
    fun isLikelyHtmlDocument_detectsUpstreamHtmlErrorsWithoutRejectingHtmlInsideXmlCdata() {
        // Common upstream error pages & captive portals (nginx/Cloudflare/Apache/BOM/comments/XHTML)
        assertTrue(
            WenkuXmlParsers.isLikelyHtmlDocument(
                "<html><head><title>502 Bad Gateway</title></head><body><hr><center>nginx</center></body></html>",
            ),
        )
        assertTrue(WenkuXmlParsers.isLikelyHtmlDocument("\uFEFF  \n<!DOCTYPE html>\n<html lang=\"en\"></html>"))
        assertTrue(
            WenkuXmlParsers.isLikelyHtmlDocument(
                "<!-- upstream error -->\n<HTML><BODY>503</BODY></HTML>",
            ),
        )
        assertTrue(
            WenkuXmlParsers.isLikelyHtmlDocument(
                "<?xml version=\"1.0\" encoding=\"utf-8\"?>\n<!DOCTYPE html><html><body>Error</body></html>",
            ),
        )
        assertTrue(WenkuXmlParsers.isLikelyHtmlDocument("<body><h1>504</h1><hr></body>"))

        // Non-HTML malformed XML must still reach KXmlParser rather than being treated as HTML
        assertFalse(WenkuXmlParsers.isLikelyHtmlDocument("<package><metadata><data></package>"))
        assertFalse(WenkuXmlParsers.isLikelyHtmlDocument("<feed><entry><item>foo</feed>"))
        assertFalse(WenkuXmlParsers.isLikelyHtmlDocument("<htmlcustom>value</htmlcustom>"))

        // Valid Wenku8 XML that contains literal HTML tags inside CDATA must parse cleanly
        val replyWithHtmlInCdata = """
            <?xml version="1.0" encoding="utf-8"?>
            <metadata>
              <page num="1"/>
              <item timestamp="20240518143022">
                <user uid="1"><![CDATA[Bob]]></user>
                <content><![CDATA[<!DOCTYPE html><html><body>sample</body></html>]]></content>
              </item>
            </metadata>
        """.trimIndent()
        assertFalse(WenkuXmlParsers.isLikelyHtmlDocument(replyWithHtmlInCdata))
        val parsedReply = WenkuXmlParsers.parseReviewReplyPage(replyWithHtmlInCdata)
        assertNotNull(parsedReply)
        assertEquals("<!DOCTYPE html><html><body>sample</body></html>", parsedReply!!.items.single().content)

        val metaWithHtmlInCdata = """
            <?xml version="1.0" encoding="utf-8"?>
            <metadata>
              <data name="Title" aid="1306"><![CDATA[<html>测试标题</html>]]></data>
              <data name="Author" value="作者"/>
            </metadata>
        """.trimIndent()
        assertFalse(WenkuXmlParsers.isLikelyHtmlDocument(metaWithHtmlInCdata))
        val parsedMeta = WenkuXmlParsers.parseNovelFullMeta(metaWithHtmlInCdata)
        assertNotNull(parsedMeta)
        assertEquals("<html>测试标题</html>", parsedMeta!!.title)
    }

    @Test
    fun parseNovelFullMetaAndRejectNonMetadataXml() {
        val validXml = """
            <?xml version="1.0" encoding="utf-8"?>
            <metadata>
            <data name="Title" aid="1306"><![CDATA[向森之魔物献上花束]]></data>
            <data name="Author" value="小木君人"/>
            <data name="DayHitsCount" value="26"/>
            <data name="TotalHitsCount" value="43984"/>
            <data name="PushCount" value="1735"/>
            <data name="FavCount" value="848"/>
            <data name="PressId" value="小学馆" sid="10"/>
            <data name="BookStatus" value="已完成"/>
            <data name="BookLength" value="105985"/>
            <data name="LastUpdate" value="2012-11-02"/>
            <data name="LatestSection" cid="41897"><![CDATA[第一卷 插图]]></data>
            </metadata>
        """.trimIndent()

        val parsed = WenkuXmlParsers.parseNovelFullMeta(validXml)
        assertNotNull(parsed)
        assertEquals(1306, parsed!!.aid)
        assertEquals("向森之魔物献上花束", parsed.title)
        assertEquals("小木君人", parsed.author)
        assertEquals("小学馆", parsed.pressId)
        assertEquals("已完成", parsed.bookStatus)
        assertEquals(41897, parsed.latestSectionCid)
        assertEquals("第一卷 插图", parsed.latestSectionName)

        // Well-formed XML that is NOT novel metadata must return null instead of a bogus stub.
        assertNull(WenkuXmlParsers.parseNovelFullMeta("<error code=\"404\">Not Found</error>"))
    }

    @Test
    fun parseVolumeTocListHandlesMixedCdataAndStrayClosingTags() {
        val rawVolumeXml = """
            <?xml version="1.0" encoding="utf-8"?>
            <package>
            <volume vid="41748"><![CDATA[第一卷 告白于苍刻之夜]]>
            <chapter cid="41749"><![CDATA[序章]]></chapter>
            <chapter cid="41759"><![CDATA[插图]]></chapter>
            </volume>
            <volume vid="42000"><![CDATA[第二卷 终焉]]>
            <chapter cid="42001"><![CDATA[第一章]]></chapter>
            </volume>
            </package>
        """.trimIndent()

        val volumes = WenkuXmlParsers.parseVolumeTocList(rawVolumeXml)
        assertEquals(2, volumes.size)
        assertEquals(41748, volumes[0].vid)
        assertEquals("第一卷 告白于苍刻之夜", volumes[0].volumeTitle)
        assertEquals(2, volumes[0].chapters.size)
        assertEquals(41759, volumes[0].chapters[1].cid)
        assertEquals("插图", volumes[0].chapters[1].chapterTitle)
        assertEquals("第二卷 终焉", volumes[1].volumeTitle)

        // Malformed XML with leading BOM/whitespace and a stray closing </volume> tag must still
        // preserve all volumes parsed prior to the malformed tail (matching Wenku8Parser).
        val malformedTailXml = "\uFEFF  \n" + """
            <?xml version="1.0" encoding="utf-8"?>
            <package>
            <volume vid="41748"><![CDATA[第一卷 告白于苍刻之夜]]>
            <chapter cid="41749"><![CDATA[序章]]></chapter>
            </volume>
            </volume>
            </package>
        """.trimIndent()
        val recoveredVolumes = WenkuXmlParsers.parseVolumeTocList(malformedTailXml)
        assertEquals(1, recoveredVolumes.size)
        assertEquals(41748, recoveredVolumes[0].vid)
        assertEquals("第一卷 告白于苍刻之夜", recoveredVolumes[0].volumeTitle)
        assertEquals(1, recoveredVolumes[0].chapters.size)
    }

    @Test
    fun parseNovelListWithInfoAndCloudBookshelfDistinguishEmptyVsInvalid() {
        val listXml = """
            <?xml version="1.0" encoding="utf-8"?>
            <result>
            <page num="42"/>
            <item aid="2500">
                <data name="Title"><![CDATA[86-不存在的战区-]]></data>
                <data name="Author" value="安里アサト"/>
                <data name="BookStatus" value="连载中"/>
                <data name="LastUpdate" value="2026-10-01"/>
                <data name="Tags" value="科幻 战争 机甲"/>
                <data name="IntroPreview"><![CDATA[　　圣玛格诺利亚共和国
                每天遭受邻国「帝国」无人兵器侵略。]]></data>
            </item>
            </result>
        """.trimIndent()

        val listPage = WenkuXmlParsers.parseNovelListWithInfo(listXml)
        assertNotNull(listPage)
        assertEquals(42, listPage!!.totalPages)
        assertEquals(1, listPage.items.size)
        assertEquals("86-不存在的战区-", listPage.items[0].title)
        assertEquals("圣玛格诺利亚共和国 每天遭受邻国「帝国」无人兵器侵略。", listPage.items[0].introShort)

        // Empty cloud shelf returns emptyList(), NOT null; non-bookshelf XML returns null.
        assertEquals(emptyList<ParsedCloudBookshelfEntry>(), WenkuXmlParsers.parseCloudBookshelfList("<metadata></metadata>"))
        assertNull(WenkuXmlParsers.parseCloudBookshelfList("<html>Gateway Error</html>"))
    }

    @Test
    fun offlineFirstWenkuImageFetcherServesLegacyIllustrationAndCoverInPlace() = runTest {
        val chapterImgUrl = "http://pic.wenku8.cn/pictures/1/1305/41759/50471.jpg"
        assertEquals(
            "pictures113054175950471.jpg",
            WenkuXmlParsers.generateLegacyImageFileName(chapterImgUrl),
        )

        val fakeFilesDir = tempFolder.newFolder("files")
        val savesImgsDir = File(fakeFilesDir, "saves/imgs").apply { mkdirs() }
        val coversDir = File(fakeFilesDir, "imgs").apply { mkdirs() }

        val savedIllustration = File(savesImgsDir, "pictures113054175950471.jpg").apply {
            writeBytes(byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xD9.toByte()))
        }
        val savedCover = File(coversDir, "1306.jpg").apply {
            writeBytes(byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xD9.toByte()))
        }

        val context = ApplicationProvider.getApplicationContext<Context>()
        val imageLoader = ImageLoader.Builder(context).build()
        val factory = OfflineFirstWenkuImageFetcher.Factory { listOf(fakeFilesDir) }

        val illustrationFetcher = factory.create(
            data = chapterImgUrl.toUri(),
            options = Options(context),
            imageLoader = imageLoader,
        )
        assertNotNull(illustrationFetcher)
        val illustrationResult = illustrationFetcher!!.fetch() as SourceFetchResult
        assertEquals(DataSource.DISK, illustrationResult.dataSource)
        assertTrue(savedIllustration.exists())

        val coverFetcher = factory.create(
            data = "https://img.wenku8.com/image/1/1306/1306s.jpg".toUri(),
            options = Options(context),
            imageLoader = imageLoader,
        )
        assertNotNull(coverFetcher)
        val coverResult = coverFetcher!!.fetch() as SourceFetchResult
        assertEquals(DataSource.DISK, coverResult.dataSource)
        assertTrue(savedCover.exists())

        // Uncached URL returns null so Coil falls back cleanly to OkHttp network fetch.
        val missingFetcher = factory.create(
            data = "https://img.wenku8.com/image/9/9999/9999s.jpg".toUri(),
            options = Options(context),
            imageLoader = imageLoader,
        )
        assertNull(missingFetcher)

        // Artbook local cache (`cacheDir/artbook_images/`) is also shared directly with Coil
        // so viewing a gallery illustration in Reader or thumbnail strip never re-downloads!
        val fakeCacheDir = tempFolder.newFolder("cache")
        val artbookDir = File(fakeCacheDir, "artbook_images").apply { mkdirs() }
        val artbookIllustrationUrl = "http://pic.wenku8.cn/pictures/4/4526/9101/119999.jpg"
        val artbookFile = File(
            artbookDir,
            WenkuXmlParsers.generateLegacyImageFileName(artbookIllustrationUrl),
        ).apply {
            writeBytes(byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xD9.toByte()))
        }
        val crossCacheFactory = OfflineFirstWenkuImageFetcher.Factory(
            assetSearchRootsProvider = { listOf(fakeFilesDir) },
            cacheRootProvider = { fakeCacheDir },
        )
        val crossCacheFetcher = crossCacheFactory.create(
            data = "https://pic.wenku8.com/pictures/4/4526/9101/119999.jpg".toUri(),
            options = Options(context),
            imageLoader = imageLoader,
        )
        assertNotNull(crossCacheFetcher)
        val crossCacheResult = crossCacheFetcher!!.fetch() as SourceFetchResult
        assertEquals(DataSource.DISK, crossCacheResult.dataSource)
        assertTrue(artbookFile.exists())
    }

    @Test
    fun wenkuImageRequestsNormalizeCacheKeysAcrossSchemesAndMirrorsAndPreventCoverFlash() {
        val context = ApplicationProvider.getApplicationContext<Context>()

        // HTTP vs HTTPS and .com vs .cn mirrors map to the exact same canonical cache keys!
        assertEquals(
            "wenku8_cover_1306",
            WenkuImageRequests.canonicalCacheKeyForUrl("http://img.wenku8.com/image/1/1306/1306s.jpg"),
        )
        assertEquals(
            "wenku8_cover_1306",
            WenkuImageRequests.canonicalCacheKeyForUrl("https://img.wenku8.cn/image/1/1306/1306s.jpg"),
        )
        assertEquals(
            WenkuImageRequests.canonicalCacheKeyForUrl("http://pic.wenku8.cn/pictures/1/1305/41759/50471.jpg"),
            WenkuImageRequests.canonicalCacheKeyForUrl("https://pic.wenku8.com/pictures/1/1305/41759/50471.jpg"),
        )

        // Cover requests lock Size.ORIGINAL + placeholderMemoryCacheKey so SharedElement transitions
        // between list cards and NovelDetailScreen hit MemoryCache synchronously on Frame 1!
        val listCoverReq = WenkuImageRequests.buildCoverImageRequest(
            context = context,
            aid = 1306,
            coverUrl = "https://img.wenku8.com/image/1/1306/1306s.jpg",
            enableCrossfade = false,
        )
        val detailCoverReq = WenkuImageRequests.buildCoverImageRequest(
            context = context,
            aid = 1306,
            coverUrl = "http://img.wenku8.com/image/1/1306/1306s.jpg",
            enableCrossfade = false,
        )
        assertNotNull(listCoverReq)
        assertNotNull(detailCoverReq)
        assertEquals("wenku8_cover_1306", listCoverReq!!.memoryCacheKey)
        assertEquals(listCoverReq.memoryCacheKey, detailCoverReq!!.memoryCacheKey)
        assertEquals("wenku8_cover_1306", detailCoverReq.placeholderMemoryCacheKey?.key)
        assertEquals("wenku8_cover_1306", detailCoverReq.diskCacheKey)
        assertNotNull(detailCoverReq.defined.sizeResolver)
    }

    @Test
    fun wenkuImageValidator_validatesHeadersTrailersAndRejectsCorruptOrTextPayloads() {
        // Content-Type filtering rejects text/HTML/XML/JSON while accepting image/* and octet-stream
        assertTrue(WenkuImageValidator.isValidImageContentType("image/jpeg"))
        assertTrue(WenkuImageValidator.isValidImageContentType("image/webp; charset=binary"))
        assertTrue(WenkuImageValidator.isValidImageContentType("application/octet-stream"))
        assertTrue(WenkuImageValidator.isValidImageContentType(null))
        assertTrue(WenkuImageValidator.isValidImageContentType(""))
        assertFalse(WenkuImageValidator.isValidImageContentType("text/html; charset=utf-8"))
        assertFalse(WenkuImageValidator.isValidImageContentType("text/plain"))
        assertFalse(WenkuImageValidator.isValidImageContentType("application/xml"))
        assertFalse(WenkuImageValidator.isValidImageContentType("application/json"))

        // Valid real compressed JPEG & PNG bitmaps
        val bmp = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888)
        val jpegBytes = ByteArrayOutputStream().use { out ->
            bmp.compress(Bitmap.CompressFormat.JPEG, 90, out)
            out.toByteArray()
        }
        val pngBytes = ByteArrayOutputStream().use { out ->
            bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
            out.toByteArray()
        }
        bmp.recycle()

        assertTrue(WenkuImageValidator.hasValidImageStructure(jpegBytes))
        assertTrue(WenkuImageValidator.hasValidImageStructure(jpegBytes + byteArrayOf(0x00, 0x0A)))
        assertTrue(WenkuImageValidator.hasValidImageStructure(pngBytes))
        assertTrue(
            "Minimal 4-byte SOI+EOI fixture must remain accepted",
            WenkuImageValidator.hasValidImageStructure(
                byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xD9.toByte()),
            ),
        )

        // Valid GIF89a, WebP, BMP, AVIF headers/trailers
        val validGif = "GIF89a\u0001\u0000\u0001\u0000".toByteArray(StandardCharsets.US_ASCII) + byteArrayOf(0x3B)
        assertTrue(WenkuImageValidator.hasValidImageStructure(validGif))

        val validWebp = byteArrayOf(
            'R'.code.toByte(), 'I'.code.toByte(), 'F'.code.toByte(), 'F'.code.toByte(),
            12, 0, 0, 0, // declared RIFF payload = 12 -> total file = 20 bytes
            'W'.code.toByte(), 'E'.code.toByte(), 'B'.code.toByte(), 'P'.code.toByte(),
            'V'.code.toByte(), 'P'.code.toByte(), '8'.code.toByte(), ' '.code.toByte(),
            0, 0, 0, 0,
        )
        assertTrue(WenkuImageValidator.hasValidImageStructure(validWebp))

        val validBmp = byteArrayOf('B'.code.toByte(), 'M'.code.toByte()) + ByteArray(14)
        assertTrue(WenkuImageValidator.hasValidImageStructure(validBmp))

        val validAvif = byteArrayOf(
            0, 0, 0, 16,
            'f'.code.toByte(), 't'.code.toByte(), 'y'.code.toByte(), 'p'.code.toByte(),
            'a'.code.toByte(), 'v'.code.toByte(), 'i'.code.toByte(), 'f'.code.toByte(),
            0, 0, 0, 0,
        )
        assertTrue(WenkuImageValidator.hasValidImageStructure(validAvif))

        // Invalid / truncated / non-image payloads must all be rejected
        assertFalse(WenkuImageValidator.hasValidImageStructure(ByteArray(0)))
        assertFalse(WenkuImageValidator.hasValidImageStructure(ByteArray(3)))
        assertFalse(WenkuImageValidator.hasValidImageStructure(ByteArray(4096)))
        assertFalse(
            WenkuImageValidator.hasValidImageStructure("<html><body>502 Bad Gateway</body></html>".toByteArray()),
        )
        assertFalse(
            WenkuImageValidator.hasValidImageStructure("禁止访问".toByteArray(Charset.forName("GBK"))),
        )
        // Truncated JPEG (missing FF D9 EOI)
        assertFalse(WenkuImageValidator.hasValidImageStructure(jpegBytes.copyOfRange(0, jpegBytes.size - 4)))
        // Truncated PNG (missing IEND)
        assertFalse(WenkuImageValidator.hasValidImageStructure(pngBytes.copyOfRange(0, pngBytes.size - 12)))
        // Truncated WebP (declared RIFF payload 12 -> needs 20 bytes, only 16 provided)
        assertFalse(WenkuImageValidator.hasValidImageStructure(validWebp.copyOfRange(0, 16)))

        // File-level validation & Skia decode check
        val realJpegFile = tempFolder.newFile("real.jpg").apply { writeBytes(jpegBytes) }
        val truncatedJpegFile = tempFolder.newFile("trunc.jpg").apply {
            writeBytes(jpegBytes.copyOfRange(0, jpegBytes.size - 4))
        }
        assertTrue(WenkuImageValidator.hasValidImageStructure(realJpegFile))
        assertTrue(WenkuImageValidator.isDecodableBitmapFile(realJpegFile))
        assertFalse(WenkuImageValidator.hasValidImageStructure(truncatedJpegFile))
        assertFalse(WenkuImageValidator.isDecodableBitmapFile(truncatedJpegFile))
    }

    @Test
    fun wenkuImageValidator_repairsCompleteUpstreamTruncatedJpegsOnlyWhenContentLengthVerified() {
        // Generate a textured 128x160 JPEG with rich entropy scan data so truncating 2B, 3B,
        // and 120B exercises real libjpeg-turbo/Skia partial-MCU recovery (#288).
        val sourceBitmap = Bitmap.createBitmap(128, 160, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(sourceBitmap)
        val paint = Paint()
        for (y in 0 until 160 step 8) {
            for (x in 0 until 128 step 8) {
                paint.color = AndroidColor.rgb((x * 7 + y * 3) and 0xFF, (x * 5 + y * 11) and 0xFF, (x + y * 13) and 0xFF)
                canvas.drawRect(x.toFloat(), y.toFloat(), (x + 8).toFloat(), (y + 8).toFloat(), paint)
            }
        }
        val validJpegBytes = ByteArrayOutputStream().use { out ->
            sourceBitmap.compress(Bitmap.CompressFormat.JPEG, 92, out)
            out.toByteArray()
        }
        sourceBitmap.recycle()
        assertTrue("Fixture JPEG should be large enough for 120B truncation", validJpegBytes.size > 1200)
        assertTrue(WenkuImageValidator.hasValidImageStructure(validJpegBytes))
        assertTrue(WenkuImageValidator.hasJpegScanData(validJpegBytes))

        // 1. Valid normal JPEG passes through untouched with zero re-encoding.
        val untouched = WenkuImageValidator.validateOrRepairCompleteUpstreamImageBytes(
            bytes = validJpegBytes,
            hasVerifiedContentLength = true,
            contentType = "image/jpeg",
        )
        assertSame("Valid JPEG must return original byte array without re-encoding", validJpegBytes, untouched)

        // 2. Origin-truncated JPEGs missing 2B (EOI only), 3B (1 scan byte + EOI), and 120B (trailing MCUs)
        //    must repair cleanly ONLY when hasVerifiedContentLength == true.
        for (cutBytes in listOf(2, 3, 120)) {
            val truncated = validJpegBytes.copyOfRange(0, validJpegBytes.size - cutBytes)
            assertFalse("Truncated (-$cutBytes B) JPEG must fail strict trailer check", WenkuImageValidator.hasValidImageStructure(truncated))
            assertTrue("Truncated (-$cutBytes B) JPEG still has SOS scan data", WenkuImageValidator.hasJpegScanData(truncated))

            // Without verified Content-Length (e.g. mid-stream drop / unknown length): MUST reject!
            assertNull(
                "Unverified truncated (-$cutBytes B) JPEG must be rejected",
                WenkuImageValidator.validateOrRepairCompleteUpstreamImageBytes(
                    bytes = truncated,
                    hasVerifiedContentLength = false,
                    contentType = "image/jpeg",
                ),
            )

            // With verified Content-Length: repairs to canonical JPEG with FF D9 EOI & exact dimensions!
            val repairedBytes = WenkuImageValidator.validateOrRepairCompleteUpstreamImageBytes(
                bytes = truncated,
                hasVerifiedContentLength = true,
                contentType = "image/jpeg",
            )
            assertNotNull("Content-Length-verified truncated (-$cutBytes B) JPEG must repair", repairedBytes)
            assertTrue(WenkuImageValidator.hasValidImageStructure(repairedBytes!!))
            val decodedOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(repairedBytes, 0, repairedBytes.size, decodedOpts)
            assertEquals(128, decodedOpts.outWidth)
            assertEquals(160, decodedOpts.outHeight)

            // File-in-place repair produces a valid canonical file passing isDecodableBitmapFile().
            val file = tempFolder.newFile("origin_trunc_$cutBytes.jpg").apply { writeBytes(truncated) }
            assertFalse(WenkuImageValidator.isDecodableBitmapFile(file))
            assertTrue(
                "In-place file repair must succeed for -$cutBytes B",
                WenkuImageValidator.repairCompleteUpstreamImageFileInPlace(file, "image/jpeg"),
            )
            assertTrue(WenkuImageValidator.hasValidImageStructure(file))
            assertTrue(WenkuImageValidator.isDecodableBitmapFile(file))
        }

        // 3. JPEG with >16 bytes of non-zero trailing garbage after FF D9 also repairs cleanly when Content-Length matched.
        val trailingGarbage = validJpegBytes + ByteArray(64) { idx -> (0x41 + (idx % 26)).toByte() }
        assertFalse(WenkuImageValidator.hasValidImageStructure(trailingGarbage))
        val cleanedTrailing = WenkuImageValidator.validateOrRepairCompleteUpstreamImageBytes(
            bytes = trailingGarbage,
            hasVerifiedContentLength = true,
            contentType = "image/jpeg",
        )
        assertNotNull(cleanedTrailing)
        assertTrue(WenkuImageValidator.hasValidImageStructure(cleanedTrailing!!))

        // 4. Header-only JPEG (truncated before SOS FF DA) must STILL be rejected even if Content-Length matched!
        val sosIndex = (0 until validJpegBytes.size - 1).first { i ->
            (validJpegBytes[i].toInt() and 0xFF) == 0xFF && (validJpegBytes[i + 1].toInt() and 0xFF) == 0xDA
        }
        val headerOnlyJpeg = validJpegBytes.copyOfRange(0, sosIndex)
        assertFalse(WenkuImageValidator.hasJpegScanData(headerOnlyJpeg))
        assertNull(
            WenkuImageValidator.validateOrRepairCompleteUpstreamImageBytes(
                bytes = headerOnlyJpeg,
                hasVerifiedContentLength = true,
                contentType = "image/jpeg",
            ),
        )
        val headerOnlyFile = tempFolder.newFile("header_only.jpg").apply { writeBytes(headerOnlyJpeg) }
        assertFalse(WenkuImageValidator.repairCompleteUpstreamImageFileInPlace(headerOnlyFile, "image/jpeg"))

        // 5. HTML/text payload & rejected Content-Type must never repair even with verified Content-Length.
        assertNull(
            WenkuImageValidator.validateOrRepairCompleteUpstreamImageBytes(
                bytes = "<html>502 Bad Gateway</html>".toByteArray(),
                hasVerifiedContentLength = true,
                contentType = "image/jpeg",
            ),
        )
        assertNull(
            WenkuImageValidator.validateOrRepairCompleteUpstreamImageBytes(
                bytes = validJpegBytes.copyOfRange(0, validJpegBytes.size - 2),
                hasVerifiedContentLength = true,
                contentType = "text/html; charset=utf-8",
            ),
        )
    }

    @Test
    fun offlineFirstWenkuImageFetcher_autoDeletesCorruptFilesAndPurgeRemovesAllLocalCopies() {
        val chapterImgUrl = "http://pic.wenku8.cn/pictures/3/3770/141001/1.jpg"
        val legacyName = WenkuXmlParsers.generateLegacyImageFileName(chapterImgUrl)

        val fakeFilesDir = tempFolder.newFolder("heal_files")
        val fakeCacheDir = tempFolder.newFolder("heal_cache")
        val savesImgsDir = File(fakeFilesDir, "saves/imgs").apply { mkdirs() }
        val artbookDir = File(fakeCacheDir, WenkuImageRequests.ARTBOOK_CACHE_DIR_NAME).apply { mkdirs() }

        // Seed corrupt truncated JPEG in permanent saves/imgs/ AND HTML error page in artbook_images/
        val corruptSavesFile = File(savesImgsDir, legacyName).apply {
            writeBytes(byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(), 0x00, 0x10))
        }
        val corruptArtbookFile = File(artbookDir, legacyName).apply {
            writeText("<html>Access Denied</html>")
        }

        val context = ApplicationProvider.getApplicationContext<Context>()
        val imageLoader = ImageLoader.Builder(context).build()
        val factory = OfflineFirstWenkuImageFetcher.Factory(
            assetSearchRootsProvider = { listOf(fakeFilesDir) },
            cacheRootProvider = { fakeCacheDir },
        )

        // Fetcher must auto-delete BOTH corrupt copies and return null so Coil self-heals from network!
        val fetcher = factory.create(
            data = chapterImgUrl.toUri(),
            options = Options(context),
            imageLoader = imageLoader,
        )
        assertNull(fetcher)
        assertFalse("Corrupt saves/imgs file must be auto-deleted", corruptSavesFile.exists())
        assertFalse("Corrupt artbook_images file must be auto-deleted", corruptArtbookFile.exists())

        // Verify purgeCachedImageForUrl removes valid copies across saves/imgs/, imgs/, and artbook_images/
        val validMinimalJpeg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xD9.toByte())
        val validSaves = File(savesImgsDir, legacyName).apply { writeBytes(validMinimalJpeg) }
        val validArtbook = File(artbookDir, legacyName).apply { writeBytes(validMinimalJpeg) }
        val coverUrl = "https://img.wenku8.com/image/3/3770/3770s.jpg"
        val imgsDir = File(fakeFilesDir, "imgs").apply { mkdirs() }
        val validCover = File(imgsDir, "3770.jpg").apply { writeBytes(validMinimalJpeg) }

        WenkuImageValidator.purgeCachedImageForUrl(
            imageUrl = chapterImgUrl,
            storageRoots = listOf(fakeFilesDir),
            cacheRoot = fakeCacheDir,
            includePermanentOfflineFiles = true,
        )
        WenkuImageValidator.purgeCachedImageForUrl(
            imageUrl = coverUrl,
            storageRoots = listOf(fakeFilesDir),
            cacheRoot = fakeCacheDir,
            includePermanentOfflineFiles = true,
        )
        assertFalse(validSaves.exists())
        assertFalse(validArtbook.exists())
        assertFalse(validCover.exists())
    }

    @Test
    fun wenkuImageUrlPolicy_upgradesDefaultPortHttpToHttps_ordersMirrors_andSanitizesIoReasons() {
        // 1. Default port 80 Wenku8 image hosts upgrade to HTTPS; custom ports & unrelated hosts stay untouched
        assertEquals(
            "https://pic.wenku8.com/pictures/3/3770/141001/1.jpg",
            WenkuImageUrlPolicy.upgradeToHttpsIfSupported("http://pic.wenku8.com/pictures/3/3770/141001/1.jpg"),
        )
        assertEquals(
            "https://pic.wenku8.cn/pictures/1/1305/41759/50471.jpg",
            WenkuImageUrlPolicy.upgradeToHttpsIfSupported("http://pic.wenku8.cn/pictures/1/1305/41759/50471.jpg"),
        )
        assertEquals(
            "https://pic.777743.xyz/3/3770/141001/1.jpg",
            WenkuImageUrlPolicy.upgradeToHttpsIfSupported("http://pic.777743.xyz/3/3770/141001/1.jpg"),
        )
        assertEquals(
            "https://img.wenku8.com/image/3/3770/3770s.jpg",
            WenkuImageUrlPolicy.upgradeToHttpsIfSupported("http://img.wenku8.com/image/3/3770/3770s.jpg"),
        )
        assertEquals(
            "https://avatar.wenku8.com/avatar.php?uid=1",
            WenkuImageUrlPolicy.upgradeToHttpsIfSupported("http://avatar.wenku8.com/avatar.php?uid=1"),
        )
        assertEquals(
            "http://pic.wenku8.com:48123/pictures/3/3770/1.jpg",
            WenkuImageUrlPolicy.upgradeToHttpsIfSupported("http://pic.wenku8.com:48123/pictures/3/3770/1.jpg"),
        )
        assertEquals(
            "http://example.com/pictures/1.jpg",
            WenkuImageUrlPolicy.upgradeToHttpsIfSupported("http://example.com/pictures/1.jpg"),
        )

        // Coil request builders also normalize default-port HTTP URLs to HTTPS with identical cache keys
        val context = ApplicationProvider.getApplicationContext<Context>()
        val illusReq = WenkuImageRequests.buildIllustrationImageRequest(
            context = context,
            imageUrl = "http://pic.wenku8.com/pictures/3/3770/141001/1.jpg",
        )
        assertNotNull(illusReq)
        assertEquals("https://pic.wenku8.com/pictures/3/3770/141001/1.jpg", illusReq!!.data)
        assertEquals("wenku8_illus_pictures337701410011.jpg", illusReq.diskCacheKey)
        assertEquals(
            "Direct pic.777743.xyz URL must normalize to identical canonical illustration cache key",
            "wenku8_illus_pictures337701410011.jpg",
            WenkuImageRequests.canonicalIllustrationCacheKey("https://pic.777743.xyz/3/3770/141001/1.jpg"),
        )

        // 2. Option A interchangeable illustration pool: pic.777743.xyz -> pic.wenku8.com (direct) -> pic.wenku8.cn (legacy last)
        val expectedOptionA = listOf(
            "https://pic.777743.xyz/3/3770/141001/1.jpg",
            "https://pic.wenku8.com/3/3770/141001/1.jpg",
            "https://pic.wenku8.cn/pictures/3/3770/141001/1.jpg",
        )
        assertEquals(
            expectedOptionA,
            WenkuImageUrlPolicy.buildOrderedIllustrationAttemptUrls(
                "https://pic.wenku8.com/pictures/3/3770/141001/1.jpg".toHttpUrl(),
            ).map { it.toString() },
        )
        assertEquals(
            "Legacy China-Mobile-blocked pic.wenku8.cn must be demoted to last automatically",
            expectedOptionA,
            WenkuImageUrlPolicy.buildOrderedIllustrationAttemptUrls(
                "https://pic.wenku8.cn/pictures/3/3770/141001/1.jpg".toHttpUrl(),
            ).map { it.toString() },
        )
        assertEquals(
            "Direct pic.777743.xyz input participates bidirectionally in mirror failover",
            expectedOptionA,
            WenkuImageUrlPolicy.buildOrderedIllustrationAttemptUrls(
                "https://pic.777743.xyz/3/3770/141001/1.jpg".toHttpUrl(),
            ).map { it.toString() },
        )
        assertEquals(
            listOf(
                "https://pic.wenku8.com/3/3770/141001/1.jpg",
                "https://pic.777743.xyz/3/3770/141001/1.jpg",
                "https://pic.wenku8.cn/pictures/3/3770/141001/1.jpg",
            ),
            WenkuImageUrlPolicy.buildOrderedIllustrationAttemptUrls(
                url = "https://pic.wenku8.com/pictures/3/3770/141001/1.jpg".toHttpUrl(),
                preferredMirror = WenkuImageUrlPolicy.MIRROR_PIC_WENKU8_COM,
            ).map { it.toString() },
        )

        // Dynamic `pm=` mirrors strictly reject IPs/localhost/ports/paths and prepend ahead of defaults
        val parsedDynamic = WenkuImageUrlPolicy.parseDynamicMirrorSpecs(
            listOf(
                "pic.newcdn.xyz",
                "127.0.0.1",
                "104.21.83.104",
                "localhost",
                "bad.local",
                "pic.evil.xyz:8443",
                "https://pic.evil.xyz",
                "pic.evil.xyz/admin",
                "cdn2.example.org/pictures",
            ),
        )
        assertEquals(
            listOf(
                WenkuImageUrlPolicy.PictureMirrorEndpoint("pic.newcdn.xyz", usesPicturesPrefix = false),
                WenkuImageUrlPolicy.PictureMirrorEndpoint("cdn2.example.org", usesPicturesPrefix = true),
            ),
            parsedDynamic,
        )
        assertEquals(
            "https://pic.newcdn.xyz/3/3770/141001/1.jpg",
            WenkuImageUrlPolicy.upgradeToHttpsIfSupported("http://pic.newcdn.xyz/3/3770/141001/1.jpg", parsedDynamic),
        )
        assertEquals(
            listOf(
                "https://pic.newcdn.xyz/3/3770/141001/1.jpg",
                "https://cdn2.example.org/pictures/3/3770/141001/1.jpg",
                "https://pic.777743.xyz/3/3770/141001/1.jpg",
                "https://pic.wenku8.com/3/3770/141001/1.jpg",
                "https://pic.wenku8.cn/pictures/3/3770/141001/1.jpg",
            ),
            WenkuImageUrlPolicy.buildOrderedIllustrationAttemptUrls(
                url = "https://pic.wenku8.com/pictures/3/3770/141001/1.jpg".toHttpUrl(),
                dynamicMirrors = parsedDynamic,
            ).map { it.toString() },
        )

        val coverUrl = "https://img.wenku8.com/image/3/3770/3770s.jpg".toHttpUrl()
        assertEquals(
            listOf("https://img.wenku8.com/image/3/3770/3770s.jpg"),
            WenkuImageUrlPolicy.buildOrderedIllustrationAttemptUrls(coverUrl, dynamicMirrors = parsedDynamic)
                .map { it.toString() },
        )

        // 3. Redirect Location header upgrade interceptor upgrades `http://pic.777743.xyz/...` -> `https://...`
        val redirectTestClient = OkHttpClient.Builder()
            .followRedirects(false)
            .followSslRedirects(false)
            .addInterceptor(WenkuHttpsRedirectUpgradeInterceptor.DEFAULT)
            .addInterceptor { chain ->
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_2)
                    .code(301)
                    .message("Moved Permanently")
                    .header("Location", "http://pic.777743.xyz/pictures/1/1305/41759/50471.jpg")
                    .body("".toResponseBody())
                    .build()
            }
            .build()
        redirectTestClient.newCall(
            Request.Builder()
                .url("https://pic.wenku8.cn/pictures/1/1305/41759/50471.jpg")
                .get()
                .build(),
        ).execute().use { upgradedRedirect ->
            assertEquals(
                "https://pic.777743.xyz/pictures/1/1305/41759/50471.jpg",
                upgradedRedirect.header("Location"),
            )
        }

        // 4. Redacted IO reason strips raw IPs & native pointers while keeping actionable OS reason
        val conscryptError = IOException(
            "Read error: ssl=0x7f1a2b3c4d: I/O error during system call, Connection reset by peer (104.21.83.104:443)",
        )
        val sanitized = WenkuImageUrlPolicy.sanitizeIoExceptionReason(conscryptError)
        assertEquals("Connection reset by peer", sanitized)
        assertEquals(
            "Connection reset",
            WenkuImageUrlPolicy.sanitizeIoExceptionReason(SocketException("Connection reset")),
        )
    }

    @Test
    fun wenkuImmutableImageCacheInterceptor_guardsAgainstHtmlZeroByteAndMislabeledBodiesWhileCachingValidImages() {
        val validJpegBytes = byteArrayOf(
            0xFF.toByte(),
            0xD8.toByte(),
            0xFF.toByte(),
            0xE0.toByte(),
            0x00,
            0x10,
            0xFF.toByte(),
            0xD9.toByte(),
        )
        assertTrue(WenkuImageValidator.hasValidImageHeaderPrefix(validJpegBytes))
        assertFalse(WenkuImageValidator.hasValidImageHeaderPrefix("<html>Blocked</html>".toByteArray()))
        assertFalse(WenkuImageValidator.hasValidImageHeaderPrefix(ByteArray(0)))

        fun executeWithMockUpstream(
            url: String,
            code: Int = 200,
            contentType: String? = "image/jpeg",
            bodyBytes: ByteArray,
        ): Response {
            val client = OkHttpClient.Builder()
                .addInterceptor(WenkuImmutableImageCacheInterceptor)
                .addInterceptor { chain ->
                    val builder = Response.Builder()
                        .request(chain.request())
                        .protocol(Protocol.HTTP_2)
                        .code(code)
                        .message("OK")
                        .header("ETag", "\"v1\"")
                        .header("Last-Modified", "Wed, 21 Oct 2026 07:28:00 GMT")
                        .header("Expires", "Wed, 21 Oct 2027 07:28:00 GMT")
                        .header("Pragma", "cache")
                        .body(bodyBytes.toResponseBody(contentType?.toMediaType()))
                    if (contentType != null) {
                        builder.header("Content-Type", contentType)
                    }
                    builder.build()
                }
                .build()
            return client.newCall(Request.Builder().url(url).get().build()).execute()
        }

        // 1. Valid JPEG cover/illustration receives immutable 1-year cache header & unconsumed body
        executeWithMockUpstream(
            url = "https://img.wenku8.com/image/1/1306/1306s.jpg",
            contentType = "image/jpeg",
            bodyBytes = validJpegBytes,
        ).use { resp ->
            assertEquals(WenkuImageRequests.IMMUTABLE_CACHE_CONTROL_HEADER, resp.header("Cache-Control"))
            assertNull(resp.header("Pragma"))
            assertNull(resp.header("Expires"))
            assertTrue(resp.body.bytes().contentEquals(validJpegBytes))
        }
        executeWithMockUpstream(
            url = "https://pic.777743.xyz/3/3770/141001/1.jpg",
            contentType = "image/jpeg",
            bodyBytes = validJpegBytes,
        ).use { resp ->
            assertEquals(WenkuImageRequests.IMMUTABLE_CACHE_CONTROL_HEADER, resp.header("Cache-Control"))
            assertTrue(resp.body.bytes().contentEquals(validJpegBytes))
        }

        // 2. HTTP 200 text/html captive portal MUST get Cache-Control: no-store & stripped validators
        executeWithMockUpstream(
            url = "https://img.wenku8.com/image/1/1306/1306s.jpg",
            contentType = "text/html; charset=utf-8",
            bodyBytes = "<html><body>Captive Portal</body></html>".toByteArray(),
        ).use { resp ->
            assertEquals(WenkuImageRequests.NO_STORE_CACHE_CONTROL_HEADER, resp.header("Cache-Control"))
            assertNull(resp.header("ETag"))
            assertNull(resp.header("Last-Modified"))
            assertNull(resp.header("Expires"))
            assertNull(resp.header("Pragma"))
        }

        // 3. HTTP 200 0-byte body MUST NOT be cached
        executeWithMockUpstream(
            url = "https://img.wenku8.com/image/1/1306/1306s.jpg",
            contentType = "image/jpeg",
            bodyBytes = ByteArray(0),
        ).use { resp ->
            assertEquals(WenkuImageRequests.NO_STORE_CACHE_CONTROL_HEADER, resp.header("Cache-Control"))
            assertNull(resp.header("ETag"))
        }

        // 4. HTTP 200 application/octet-stream or omitted Content-Type with HTML body MUST NOT be cached
        executeWithMockUpstream(
            url = "https://pic.wenku8.com/pictures/3/3770/141001/1.jpg",
            contentType = "application/octet-stream",
            bodyBytes = "<html><body>Blocked</body></html>".toByteArray(),
        ).use { resp ->
            assertEquals(WenkuImageRequests.NO_STORE_CACHE_CONTROL_HEADER, resp.header("Cache-Control"))
        }

        // 5. Non-Wenku URLs remain untouched
        executeWithMockUpstream(
            url = "https://example.com/photo.jpg",
            contentType = "image/jpeg",
            bodyBytes = validJpegBytes,
        ).use { resp ->
            assertNull(resp.header("Cache-Control"))
            assertEquals("\"v1\"", resp.header("ETag"))
        }
    }
}
