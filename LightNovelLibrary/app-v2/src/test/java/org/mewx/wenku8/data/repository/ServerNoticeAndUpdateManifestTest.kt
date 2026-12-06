package org.mewx.wenku8.data.repository

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.mewx.wenku8.api.Wenku8API
import org.mewx.wenku8.data.remote.transport.HeadResourceResult
import org.mewx.wenku8.data.remote.transport.RelayPostResult
import org.mewx.wenku8.data.remote.transport.WenkuTransport
import java.nio.charset.StandardCharsets

@OptIn(ExperimentalCoroutinesApi::class)
class ServerNoticeAndUpdateManifestTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private val validHash = "0123456789abcdef".repeat(4)

    @Test
    fun parseUpdateManifestValidatesSchemaTrustedHostsAndHash() {
        val raw = """
            {
              "schema": 1,
              "versionCode": 113,
              "versionName": "2.2.3",
              "apkUrl": "https://wenku8.app/releases/app-v2-default-release.v2.2.3.113.apk",
              "apkMirrorUrls": [
                "https://wenku8.mewx.org/releases/app-v2-default-release.v2.2.3.113.apk",
                "https://evil.example.com/spoof.apk",
                "http://wenku8.app/releases/insecure.apk"
              ],
              "sha256": "${validHash.uppercase()}",
              "sizeBytes": 12567147,
              "releaseNotesSc": "简体更新说明",
              "releaseNotesTc": "繁體更新說明",
              "releasePageUrl": "https://wenku8.app/"
            }
        """.trimIndent()

        val parsed = ServerNoticeAndUpdateRepository.parseUpdateManifestOrNull(raw)
        assertNotNull(parsed)
        assertEquals(113, parsed!!.versionCode)
        assertEquals("2.2.3", parsed.versionName)
        assertEquals("https://wenku8.app/releases/app-v2-default-release.v2.2.3.113.apk", parsed.apkUrl)
        assertEquals(
            listOf("https://wenku8.mewx.org/releases/app-v2-default-release.v2.2.3.113.apk"),
            parsed.apkMirrorUrls,
        )
        assertEquals(validHash, parsed.sha256)
        assertEquals(12567147L, parsed.sizeBytes)
        assertEquals("简体更新说明", parsed.localizedReleaseNotes(Wenku8API.AppLanguage.SC))
        assertEquals("繁體更新說明", parsed.localizedReleaseNotes(Wenku8API.AppLanguage.TC))
        assertTrue(parsed.supportsInAppDownload)

        // Unsupported schema rejected completely
        assertNull(ServerNoticeAndUpdateRepository.parseUpdateManifestOrNull("""{"schema":99,"versionCode":113}"""))

        // Untrusted primary URL or missing sha256 degrades gracefully to browser release page
        val degraded = ServerNoticeAndUpdateRepository.parseUpdateManifestOrNull(
            """
            {
              "schema": 1,
              "versionCode": 114,
              "apkUrl": "https://untrusted.host/app.apk",
              "sha256": "$validHash",
              "releasePageUrl": "https://wenku8.app/"
            }
            """.trimIndent(),
        )
        assertNotNull(degraded)
        assertEquals(114, degraded!!.versionCode)
        assertFalse(degraded.supportsInAppDownload)
        assertNull(degraded.apkUrl)
    }

    @Test
    fun checkForAppUpdateFailsOverAcrossDomainsAndPromotesHealthyHeadMirror() =
        runTest(UnconfinedTestDispatcher()) {
            val manifestJson = """
                {
                  "schema": 1,
                  "versionCode": 113,
                  "versionName": "2.2.3",
                  "apkUrl": "https://wenku8.app/releases/v2.2.3.113.apk",
                  "apkMirrorUrls": ["https://wenku8.mewx.org/releases/v2.2.3.113.apk"],
                  "sha256": "$validHash",
                  "sizeBytes": 12567147
                }
            """.trimIndent()
            val requestedGets = mutableListOf<String>()
            val transport = FakeManifestTransport(
                onGet = { url ->
                    requestedGets.add(url)
                    // Primary manifest fails; mirror manifest succeeds
                    if (url == ServerNoticeAndUpdateRepository.UPDATE_MANIFEST_FALLBACK_URL) {
                        manifestJson.toByteArray(StandardCharsets.UTF_8)
                    } else {
                        null
                    }
                },
                onHead = { url ->
                    if (url.contains("wenku8.app")) {
                        HeadResourceResult(404, -1L, url)
                    } else {
                        HeadResourceResult(200, 12567147L, url)
                    }
                },
            )
            val repo = ServerNoticeAndUpdateRepository(
                transport = transport,
                assetRootsProvider = { emptyList() },
                ioDispatcher = UnconfinedTestDispatcher(),
            )

            val res = repo.checkForAppUpdate(currentVersionCode = 112) as AppVersionCheckResult.UpdateAvailable
            assertEquals(ServerNoticeAndUpdateRepository.UPDATE_MANIFEST_URLS, requestedGets)
            assertFalse(res.apkMissingOnServer)
            // Healthy secondary mirror promoted to primary `apkUrl`
            assertEquals("https://wenku8.mewx.org/releases/v2.2.3.113.apk", res.releaseInfo?.apkUrl)
        }

    @Test
    fun head404AcrossAllMirrorsFlagsMissingWhile405AllowsProceeding() =
        runTest(UnconfinedTestDispatcher()) {
            val manifestJson = """
                {
                  "schema": 1,
                  "versionCode": 113,
                  "apkUrl": "https://wenku8.app/releases/v2.2.3.113.apk",
                  "sha256": "$validHash",
                  "sizeBytes": 12567147
                }
            """.trimIndent()
            var headStatus = 404
            var headContentType: String? = null
            val transport = FakeManifestTransport(
                onGet = { url ->
                    if (url == ServerNoticeAndUpdateRepository.UPDATE_MANIFEST_URL) {
                        manifestJson.toByteArray(StandardCharsets.UTF_8)
                    } else {
                        null
                    }
                },
                onHead = { url -> HeadResourceResult(headStatus, -1L, url, headContentType) },
            )
            val repo = ServerNoticeAndUpdateRepository(
                transport = transport,
                assetRootsProvider = { emptyList() },
                ioDispatcher = UnconfinedTestDispatcher(),
            )

            val missingRes = repo.checkForAppUpdate(currentVersionCode = 112) as AppVersionCheckResult.UpdateAvailable
            assertTrue(missingRes.apkMissingOnServer)

            // Cloudflare Pages / Workers Static Assets SPA fallback returns 200 text/html with no Content-Length.
            headStatus = 200
            headContentType = "text/html; charset=utf-8"
            val spaFallbackRes = repo.checkForAppUpdate(currentVersionCode = 112) as AppVersionCheckResult.UpdateAvailable
            assertTrue(spaFallbackRes.apkMissingOnServer)

            headStatus = 405
            headContentType = null
            val proxyRes = repo.checkForAppUpdate(currentVersionCode = 112) as AppVersionCheckResult.UpdateAvailable
            assertFalse(proxyRes.apkMissingOnServer)
        }

    private class FakeManifestTransport(
        private val onGet: (String) -> ByteArray?,
        private val onHead: (String) -> HeadResourceResult? = { null },
    ) : WenkuTransport {
        override val isEndpointConfigured: Boolean = true
        override suspend fun postSealedAction(
            rawActionQuery: String,
            isIdempotentReadOnly: Boolean,
        ): RelayPostResult = RelayPostResult.NetworkFailure("unused")

        override suspend fun getBytes(url: String): ByteArray? = onGet(url)
        override suspend fun headResource(url: String): HeadResourceResult? = onHead(url)
    }
}
