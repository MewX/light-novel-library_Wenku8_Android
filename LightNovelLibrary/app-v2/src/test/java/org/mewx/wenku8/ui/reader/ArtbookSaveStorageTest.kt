package org.mewx.wenku8.ui.reader

import android.content.ActivityNotFoundException
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.pm.ProviderInfo
import android.database.Cursor
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color as AndroidColor
import android.net.Uri
import android.os.Environment
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.core.app.ActivityOptionsCompat
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.mewx.wenku8.R
import org.mewx.wenku8.ui.theme.Wenku8ExpressiveTheme
import org.mewx.wenku8.ui.theme.Wenku8ThemeMode
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowContentResolver
import java.io.File
import java.io.FileNotFoundException
import java.io.FileOutputStream
import java.io.IOException
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w412dp-h892dp")
class ArtbookSaveStorageTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun sdkRouting_displayName_andSafLaunchHelper_behaveDeterministically() {
        // API 24-28 (Android 7.0-9) must route through zero-permission SAF CreateDocument (#249).
        assertTrue(shouldUseSafDocumentSaveForArtbook(sdkInt = 24))
        assertTrue(shouldUseSafDocumentSaveForArtbook(sdkInt = 27))
        assertTrue(shouldUseSafDocumentSaveForArtbook(sdkInt = 28))
        // API 29+ (Android 10+) uses scoped-storage MediaStore without WRITE_EXTERNAL_STORAGE.
        assertFalse(shouldUseSafDocumentSaveForArtbook(sdkInt = 29))
        assertFalse(shouldUseSafDocumentSaveForArtbook(sdkInt = 34))
        assertFalse(shouldUseSafDocumentSaveForArtbook(sdkInt = 35))

        val single = ArtbookEntry.Single(primaryImageIndex = 2, imageUrl = "https://pic.wenku8.com/1/003.jpg")
        val spread = ArtbookEntry.DoubleSpread(
            primaryImageIndex = 0,
            secondaryImageIndex = 1,
            leftImageUrl = "https://pic.wenku8.com/1/002.jpg",
            rightImageUrl = "https://pic.wenku8.com/1/001.jpg",
            leftImageIndex = 1,
            rightImageIndex = 0,
        )
        assertEquals(
            "愚者们的方舟_p3_1700000000000.jpg",
            buildArtbookSaveDisplayName("愚者们的方舟", single, timestampMs = 1_700_000_000_000L),
        )
        assertEquals(
            "愚者们的方舟_spread_1_2_1700000000000.jpg",
            buildArtbookSaveDisplayName("愚者们的方舟", spread, timestampMs = 1_700_000_000_000L),
        )
        assertEquals(
            "wenku8_cover_1700000000000.jpg",
            buildArtbookSaveDisplayName("   ", single, fileNameSuffixOverride = "cover", timestampMs = 1_700_000_000_000L),
        )

        var capturedName: String? = null
        assertEquals(
            ArtbookSafLaunchResult.LAUNCHED,
            launchArtbookSafCreateDocument("sample.jpg") { capturedName = it },
        )
        assertEquals("sample.jpg", capturedName)

        assertEquals(
            ArtbookSafLaunchResult.NO_PICKER_ACTIVITY,
            launchArtbookSafCreateDocument("sample.jpg") {
                throw ActivityNotFoundException("No DocumentsUI installed")
            },
        )
        assertEquals(
            ArtbookSafLaunchResult.FAILED,
            launchArtbookSafCreateDocument("sample.jpg") {
                throw SecurityException("Broken OEM picker")
            },
        )

        // Confirm app-v2 stays strictly zero-storage-permission in AndroidManifest.xml.
        val manifestFile = File("src/main/AndroidManifest.xml")
        assertTrue("Expected src/main/AndroidManifest.xml to exist", manifestFile.isFile)
        assertFalse(
            "app-v2 must not reintroduce legacy WRITE_EXTERNAL_STORAGE permission (#249)",
            manifestFile.readText().contains("WRITE_EXTERNAL_STORAGE"),
        )
    }

    @Test
    @Config(sdk = [28], qualifiers = "w412dp-h892dp")
    fun saveArtbookEntryToMediaStore_onApi28_catchesSecurityExceptionAndCleansTempFile() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val sourceJpeg = createTestJpeg("api28_src.jpg", 320, 480, AndroidColor.BLUE)
        val provider = FakeStorageContentProvider(
            backingDir = tempFolder.newFolder("media_api28"),
            insertError = SecurityException(
                "Permission Denial: writing com.android.providers.media.MediaProvider uri " +
                    "content://media/external/images/media requires android.permission.WRITE_EXTERNAL_STORAGE",
            ),
        )
        registerProvider(context, MediaStore.AUTHORITY, provider)

        val savedOk = saveArtbookEntryToMediaStore(
            context = context,
            novelTitle = "测试轻小说",
            entry = ArtbookEntry.Single(primaryImageIndex = 0, imageUrl = "https://pic.wenku8.com/test/1.jpg"),
            rotationQuarterTurns = 0,
            imageFileResolver = { sourceJpeg },
            ioDispatcher = Dispatchers.Unconfined,
        )

        assertFalse("SecurityException from MediaProvider.insert must return false cleanly", savedOk)
        assertEquals(1, provider.insertCount.get())
        assertTrue("Temporary save files must be cleaned up after insert failure", listTempSaveFiles(context).isEmpty())
    }

    @Test
    fun saveArtbookEntryToMediaStore_onApi34_publishesPendingEntryAndHardensAllProviderFailures() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val sourceJpeg = createTestJpeg("api34_src.jpg", 300, 400, AndroidColor.RED)
        val entry = ArtbookEntry.Single(primaryImageIndex = 0, imageUrl = "https://pic.wenku8.com/test/1.jpg")

        // 1. Happy path: inserts with Pictures/Wenku8 + IS_PENDING=1, writes JPEG, publishes IS_PENDING=0.
        val happyProvider = FakeStorageContentProvider(backingDir = tempFolder.newFolder("media_happy"))
        registerProvider(context, MediaStore.AUTHORITY, happyProvider)

        val happyOk = saveArtbookEntryToMediaStore(
            context = context,
            novelTitle = "星海方舟",
            entry = entry,
            rotationQuarterTurns = 0,
            imageFileResolver = { sourceJpeg },
            ioDispatcher = Dispatchers.Unconfined,
        )
        assertTrue(happyOk)
        assertEquals(1, happyProvider.insertCount.get())
        assertEquals(1, happyProvider.updateCount.get())
        assertEquals(0, happyProvider.deleteCount.get())
        assertEquals(
            "${Environment.DIRECTORY_PICTURES}/Wenku8",
            happyProvider.lastInsertedValues?.getAsString(MediaStore.Images.Media.RELATIVE_PATH),
        )
        assertEquals(1, happyProvider.lastInsertedValues?.getAsInteger(MediaStore.Images.Media.IS_PENDING))
        assertEquals(0, happyProvider.lastUpdatedValues?.getAsInteger(MediaStore.Images.Media.IS_PENDING))
        assertNotNull(happyProvider.lastWrittenFile)
        assertTrue(happyProvider.lastWrittenFile!!.length() > 0L)
        assertTrue(listTempSaveFiles(context).isEmpty())

        // 2. Write failure + delete failure: swallows both and returns false.
        val failWriteAndDeleteProvider = FakeStorageContentProvider(
            backingDir = tempFolder.newFolder("media_write_fail"),
            openWriteError = IOException("Disk full"),
            deleteError = SecurityException("Delete denied"),
        )
        registerProvider(context, MediaStore.AUTHORITY, failWriteAndDeleteProvider)

        val writeFailed = saveArtbookEntryToMediaStore(
            context = context,
            novelTitle = "星海方舟",
            entry = entry,
            rotationQuarterTurns = 0,
            imageFileResolver = { sourceJpeg },
            ioDispatcher = Dispatchers.Unconfined,
        )
        assertFalse(writeFailed)
        assertEquals(1, failWriteAndDeleteProvider.deleteCount.get())
        assertTrue(listTempSaveFiles(context).isEmpty())

        // 3. IS_PENDING publish update failure: rolls back pending row and returns false.
        val failPublishProvider = FakeStorageContentProvider(
            backingDir = tempFolder.newFolder("media_publish_fail"),
            updateError = IllegalStateException("MediaProvider busy"),
        )
        registerProvider(context, MediaStore.AUTHORITY, failPublishProvider)

        val publishFailed = saveArtbookEntryToMediaStore(
            context = context,
            novelTitle = "星海方舟",
            entry = entry,
            rotationQuarterTurns = 0,
            imageFileResolver = { sourceJpeg },
            ioDispatcher = Dispatchers.Unconfined,
        )
        assertFalse(publishFailed)
        assertEquals(1, failPublishProvider.updateCount.get())
        assertEquals(1, failPublishProvider.deleteCount.get())
        assertTrue(listTempSaveFiles(context).isEmpty())
    }

    @Test
    fun copyExportedFileToDocumentUri_copiesBytesAndCleansUpOnSuccessOrFailure() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val safAuthority = "org.mewx.wenku8.test.saf"
        val safProvider = FakeStorageContentProvider(backingDir = tempFolder.newFolder("saf_unit"))
        registerProvider(context, safAuthority, safProvider)

        val targetUri = safProvider.createDocumentUri(safAuthority, "out_ok.jpg")
        val exportedCopy = createTestJpeg("export_ok.jpg", 240, 320, AndroidColor.GREEN)
        val ok = copyExportedFileToDocumentUri(
            context = context,
            sourceFile = exportedCopy,
            targetUri = targetUri,
            ioDispatcher = Dispatchers.Unconfined,
        )
        assertTrue(ok)
        assertFalse("Temp source file must be deleted after SAF copy", exportedCopy.exists())
        val written = safProvider.fileForUri(targetUri)
        assertTrue(written.isFile && written.length() > 0L)
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(written.absolutePath, bounds)
        assertEquals(240, bounds.outWidth)
        assertEquals(320, bounds.outHeight)

        // Failure case: write throws -> cleans up empty SAF document & temp source file.
        val failProvider = FakeStorageContentProvider(
            backingDir = tempFolder.newFolder("saf_unit_fail"),
            openWriteError = SecurityException("SAF grant revoked"),
        )
        registerProvider(context, safAuthority, failProvider)
        val failUri = failProvider.createDocumentUri(safAuthority, "out_fail.jpg")
        val exportedFail = createTestJpeg("export_fail.jpg", 120, 120, AndroidColor.YELLOW)
        val failed = copyExportedFileToDocumentUri(
            context = context,
            sourceFile = exportedFail,
            targetUri = failUri,
            ioDispatcher = Dispatchers.Unconfined,
        )
        assertFalse(failed)
        assertFalse("Temp source file must be deleted on SAF copy failure", exportedFail.exists())
        assertTrue("Failed SAF copy should attempt document cleanup", failProvider.deleteCount.get() >= 1)
    }

    @Test
    @Config(sdk = [28], qualifiers = "w412dp-h892dp")
    fun lightboxSave_onApi28_usesZeroPermissionSafWithoutTouchingMediaStore() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val sourceJpeg = createTestJpeg("overlay_api28.jpg", 320, 480, AndroidColor.CYAN)
        val imageUrl = "https://pic.wenku8.com/pictures/249/001.jpg"

        // MediaStore provider would throw SecurityException if touched on API 28.
        val mediaProvider = FakeStorageContentProvider(
            backingDir = tempFolder.newFolder("overlay_media_api28"),
            insertError = SecurityException("WRITE_EXTERNAL_STORAGE required"),
        )
        registerProvider(context, MediaStore.AUTHORITY, mediaProvider)

        val safAuthority = "org.mewx.wenku8.test.saf.overlay"
        val safProvider = FakeStorageContentProvider(backingDir = tempFolder.newFolder("overlay_saf_api28"))
        registerProvider(context, safAuthority, safProvider)
        val chosenUri = safProvider.createDocumentUri(safAuthority, "user_selected.jpg")

        val launchedSuggestedNames = mutableListOf<String>()
        val fakeRegistryOwner = FakeActivityResultRegistryOwner { input ->
            launchedSuggestedNames += input.toString()
            chosenUri
        }

        composeTestRule.setContent {
            CompositionLocalProvider(LocalActivityResultRegistryOwner provides fakeRegistryOwner) {
                Wenku8ExpressiveTheme(themeMode = Wenku8ThemeMode.ARCHIVAL_DAY) {
                    ArtbookLightboxOverlay(
                        novelTitle = "愚者们的方舟",
                        chapterTitle = "插图",
                        imageUrls = listOf(imageUrl),
                        imageFileResolver = { sourceJpeg },
                        ioDispatcher = Dispatchers.Main.immediate,
                        skipEnterExitAnimation = true,
                        onDismiss = {},
                    )
                }
            }
        }

        composeTestRule.onNodeWithTag(ArtbookTestTags.SAVE_BUTTON).assertIsDisplayed().performClick()
        composeTestRule.waitForIdle()

        assertEquals("API 28 must never call MediaStore.insert", 0, mediaProvider.insertCount.get())
        assertEquals(1, launchedSuggestedNames.size)
        assertTrue(
            "Suggested SAF filename should contain title and .jpg suffix: ${launchedSuggestedNames.first()}",
            launchedSuggestedNames.first().startsWith("愚者们的方舟_p1_") &&
                launchedSuggestedNames.first().endsWith(".jpg"),
        )
        val savedFile = safProvider.fileForUri(chosenUri)
        assertTrue("Exported JPEG must be written to SAF URI", savedFile.isFile && savedFile.length() > 0L)
        assertTrue("Temp cache files must be cleaned after SAF save", listTempSaveFiles(context).isEmpty())
        composeTestRule
            .onNodeWithText(context.getString(R.string.artbook_save_saf_success_snackbar))
            .assertIsDisplayed()
    }

    @Test
    @Config(sdk = [28], qualifiers = "w412dp-h892dp")
    fun lightboxSave_onApi28_handlesSafCancel_missingDocumentsUi_andMissingImageGracefully() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val sourceJpeg = createTestJpeg("overlay_api28_edge.jpg", 200, 300, AndroidColor.MAGENTA)
        val imageUrl = "https://pic.wenku8.com/pictures/249/002.jpg"

        // 1. User cancels SAF picker (returns null): no error snackbar, temp file cleaned up.
        var launchBehavior: (Any?) -> Uri? = { null }
        val launchCalls = AtomicInteger(0)
        val fakeRegistryOwner = FakeActivityResultRegistryOwner { input ->
            launchCalls.incrementAndGet()
            launchBehavior(input)
        }
        var resolverFile: File? = sourceJpeg

        composeTestRule.setContent {
            CompositionLocalProvider(LocalActivityResultRegistryOwner provides fakeRegistryOwner) {
                Wenku8ExpressiveTheme(themeMode = Wenku8ThemeMode.ARCHIVAL_DAY) {
                    ArtbookLightboxOverlay(
                        novelTitle = "测试作品",
                        chapterTitle = "插图",
                        imageUrls = listOf(imageUrl),
                        imageFileResolver = { resolverFile },
                        ioDispatcher = Dispatchers.Main.immediate,
                        skipEnterExitAnimation = true,
                        onDismiss = {},
                    )
                }
            }
        }

        // Case A: User cancels SAF dialog -> quiet dismissal, temp file removed.
        composeTestRule.onNodeWithTag(ArtbookTestTags.SAVE_BUTTON).performClick()
        composeTestRule.waitForIdle()
        assertEquals(1, launchCalls.get())
        assertTrue(listTempSaveFiles(context).isEmpty())
        assertTrue(
            composeTestRule
                .onAllNodesWithText(context.getString(R.string.artbook_save_failed_snackbar))
                .fetchSemanticsNodes()
                .isEmpty(),
        )

        // Case B: Stripped / e-ink ROM without DocumentsUI -> catches ActivityNotFoundException (#251).
        launchBehavior = { throw ActivityNotFoundException("No Activity found to handle ACTION_CREATE_DOCUMENT") }
        composeTestRule.onNodeWithTag(ArtbookTestTags.SAVE_BUTTON).performClick()
        composeTestRule.waitForIdle()
        assertEquals(2, launchCalls.get())
        assertTrue(listTempSaveFiles(context).isEmpty())
        composeTestRule
            .onNodeWithText(context.getString(R.string.artbook_save_no_picker_snackbar))
            .assertIsDisplayed()

        // Case C: Image cannot be exported (resolver returns null) -> fails fast without launching SAF.
        resolverFile = null
        launchBehavior = { error("SAF picker must not launch when image export fails") }
        composeTestRule.onNodeWithTag(ArtbookTestTags.SAVE_BUTTON).performClick()
        composeTestRule.waitForIdle()
        assertEquals("SAF picker must not launch when export fails", 2, launchCalls.get())
        assertTrue(listTempSaveFiles(context).isEmpty())
    }

    @Test
    fun lightboxSave_onApi34_keepsOneTapMediaStoreAndSurvivesProviderSecurityException() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val sourceJpeg = createTestJpeg("overlay_api34.jpg", 320, 480, AndroidColor.DKGRAY)
        val imageUrl = "https://pic.wenku8.com/pictures/249/003.jpg"

        val mediaProvider = FakeStorageContentProvider(backingDir = tempFolder.newFolder("overlay_media_api34"))
        registerProvider(context, MediaStore.AUTHORITY, mediaProvider)

        val safLaunchCount = AtomicInteger(0)
        val fakeRegistryOwner = FakeActivityResultRegistryOwner {
            safLaunchCount.incrementAndGet()
            null
        }

        composeTestRule.setContent {
            CompositionLocalProvider(LocalActivityResultRegistryOwner provides fakeRegistryOwner) {
                Wenku8ExpressiveTheme(themeMode = Wenku8ThemeMode.ARCHIVAL_DAY) {
                    ArtbookLightboxOverlay(
                        novelTitle = "龙与虎",
                        chapterTitle = "插图",
                        imageUrls = listOf(imageUrl),
                        imageFileResolver = { sourceJpeg },
                        ioDispatcher = Dispatchers.Main.immediate,
                        skipEnterExitAnimation = true,
                        onDismiss = {},
                    )
                }
            }
        }

        // Happy path on API 34 uses one-tap MediaStore without opening SAF.
        composeTestRule.onNodeWithTag(ArtbookTestTags.SAVE_BUTTON).performClick()
        composeTestRule.waitForIdle()

        assertEquals(0, safLaunchCount.get())
        assertEquals(1, mediaProvider.insertCount.get())
        composeTestRule
            .onNodeWithText(context.getString(R.string.artbook_save_success_snackbar))
            .assertIsDisplayed()

        // Even if MediaProvider throws SecurityException on API 34, overlay shows failure snackbar instead of crashing.
        val throwingMediaProvider = FakeStorageContentProvider(
            backingDir = tempFolder.newFolder("overlay_media_api34_err"),
            insertError = SecurityException("Simulated MediaStore restriction"),
        )
        registerProvider(context, MediaStore.AUTHORITY, throwingMediaProvider)

        composeTestRule.onNodeWithTag(ArtbookTestTags.SAVE_BUTTON).performClick()
        composeTestRule.waitForIdle()
        assertEquals(1, throwingMediaProvider.insertCount.get())
        assertTrue(listTempSaveFiles(context).isEmpty())
    }

    private fun registerProvider(
        context: Context,
        authority: String,
        provider: FakeStorageContentProvider,
    ) {
        provider.attachInfo(
            context,
            ProviderInfo().apply {
                this.authority = authority
                exported = true
            },
        )
        ShadowContentResolver.registerProviderInternal(authority, provider)
    }

    private fun createTestJpeg(name: String, width: Int, height: Int, color: Int): File {
        val file = tempFolder.newFile(name)
        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        Canvas(bmp).drawColor(color)
        FileOutputStream(file).use { out ->
            bmp.compress(Bitmap.CompressFormat.JPEG, 90, out)
        }
        bmp.recycle()
        return file
    }

    private fun listTempSaveFiles(context: Context): List<File> {
        val dir = File(context.cacheDir, "artbook_share")
        return dir.listFiles()?.filter {
            it.name.startsWith("save_tmp_") || it.name.startsWith("saf_save_tmp_")
        }.orEmpty()
    }

    private class FakeActivityResultRegistryOwner(
        private val onLaunchResult: (Any?) -> Uri?,
    ) : ActivityResultRegistryOwner {
        override val activityResultRegistry: ActivityResultRegistry = object : ActivityResultRegistry() {
            override fun <I, O> onLaunch(
                requestCode: Int,
                contract: ActivityResultContract<I, O>,
                input: I,
                options: ActivityOptionsCompat?,
            ) {
                @Suppress("UNCHECKED_CAST")
                val result = onLaunchResult(input) as O
                dispatchResult(requestCode, result)
            }
        }
    }

    private class FakeStorageContentProvider(
        private val backingDir: File,
        private val insertError: Throwable? = null,
        private val openWriteError: Throwable? = null,
        private val updateError: Throwable? = null,
        private val deleteError: Throwable? = null,
    ) : ContentProvider() {
        val insertCount = AtomicInteger(0)
        val updateCount = AtomicInteger(0)
        val deleteCount = AtomicInteger(0)
        @Volatile
        var lastInsertedValues: ContentValues? = null
        @Volatile
        var lastUpdatedValues: ContentValues? = null
        @Volatile
        var lastWrittenFile: File? = null
        private val idSeq = AtomicInteger(1)

        fun createDocumentUri(authority: String, name: String): Uri {
            backingDir.mkdirs()
            val file = File(backingDir, name)
            file.createNewFile()
            return Uri.parse("content://$authority/document/$name")
        }

        fun fileForUri(uri: Uri): File = File(backingDir, uri.lastPathSegment ?: "default.jpg")

        override fun onCreate(): Boolean = true

        override fun insert(uri: Uri, values: ContentValues?): Uri {
            insertCount.incrementAndGet()
            insertError?.let { throw it }
            lastInsertedValues = values?.let(::ContentValues)
            backingDir.mkdirs()
            val id = idSeq.getAndIncrement()
            val file = File(backingDir, "media_$id.jpg")
            file.createNewFile()
            lastWrittenFile = file
            return Uri.withAppendedPath(uri, "media_$id.jpg")
        }

        override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
            if (mode.contains("w")) {
                openWriteError?.let { error ->
                    when (error) {
                        is FileNotFoundException -> throw error
                        is RuntimeException -> throw error
                        else -> throw FileNotFoundException(error.message)
                    }
                }
            }
            backingDir.mkdirs()
            val file = fileForUri(uri)
            if (!file.exists()) {
                file.createNewFile()
            }
            lastWrittenFile = file
            val pfdMode = if (mode.contains("w")) {
                ParcelFileDescriptor.MODE_CREATE or
                    ParcelFileDescriptor.MODE_TRUNCATE or
                    ParcelFileDescriptor.MODE_READ_WRITE
            } else {
                ParcelFileDescriptor.MODE_READ_ONLY
            }
            return ParcelFileDescriptor.open(file, pfdMode)
        }

        override fun update(
            uri: Uri,
            values: ContentValues?,
            selection: String?,
            selectionArgs: Array<out String>?,
        ): Int {
            updateCount.incrementAndGet()
            updateError?.let { throw it }
            lastUpdatedValues = values?.let(::ContentValues)
            return 1
        }

        override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int {
            deleteCount.incrementAndGet()
            deleteError?.let { throw it }
            val file = fileForUri(uri)
            return if (file.delete()) 1 else 0
        }

        override fun query(
            uri: Uri,
            projection: Array<out String>?,
            selection: String?,
            selectionArgs: Array<out String>?,
            sortOrder: String?,
        ): Cursor? = null

        override fun getType(uri: Uri): String = "image/jpeg"
    }
}
