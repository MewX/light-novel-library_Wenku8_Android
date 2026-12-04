package org.mewx.wenku8.data.repository

import android.app.Application
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mewx.wenku8.data.local.db.Wenku8Database
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.nio.file.Files

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class StorageAndCacheUpdateProtectionTest {

    private lateinit var database: Wenku8Database
    private lateinit var tempRoot: File
    private lateinit var cacheRoot: File
    private lateinit var repository: StorageAndCacheRepository

    @Before
    fun setUp() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        database = Room.inMemoryDatabaseBuilder(app, Wenku8Database::class.java)
            .allowMainThreadQueries()
            .build()
        tempRoot = Files.createTempDirectory("wenku8-storage-update-test-").toFile()
        cacheRoot = File(tempRoot, "cache").apply { mkdirs() }
        repository = StorageAndCacheRepository(
            database = database,
            cacheRootProvider = { cacheRoot },
            assetRootsProvider = { listOf(File(tempRoot, "files").apply { mkdirs() }) },
            appContext = null,
            ioDispatcher = UnconfinedTestDispatcher(),
        )
    }

    @After
    fun tearDown() {
        database.close()
        tempRoot.deleteRecursively()
    }

    @Test
    fun tempCacheInspectionAndCleanupPreserveFreshUpdateArtifactsWhilePruningStaleOnes() =
        runTest(UnconfinedTestDispatcher()) {
            val nowMs = System.currentTimeMillis()
            val updatesDir = File(cacheRoot, StorageAndCacheRepository.UPDATES_CACHE_DIR_NAME).apply { mkdirs() }

            val freshApk = File(updatesDir, "wenku8-update-113.apk").apply {
                writeBytes(ByteArray(2048) { 1 })
                setLastModified(nowMs - 60_000L)
            }
            val freshPart = File(updatesDir, "wenku8-update-113.apk.part").apply {
                writeBytes(ByteArray(1024) { 2 })
                setLastModified(nowMs - 30_000L)
            }
            val staleApk = File(updatesDir, "wenku8-update-110.apk").apply {
                writeBytes(ByteArray(4096) { 3 })
                setLastModified(nowMs - 48L * 60L * 60L * 1000L)
            }
            val regularTemp = File(cacheRoot, "scratch_preview.tmp").apply {
                writeBytes(ByteArray(512) { 4 })
            }

            val inventory = repository.inspectCustomCacheInventory()
            assertEquals(2, inventory.tempCacheFileCount)
            assertEquals(4096L + 512L, inventory.tempCacheBytes)

            val customResult = repository.runCustomCacheClean(
                CustomCacheCleanRequest(cleanTempCache = true),
            )
            assertEquals(2, customResult.deletedFileCount)
            assertEquals(4096L + 512L, customResult.reclaimedBytes)
            assertFalse(staleApk.exists())
            assertFalse(regularTemp.exists())
            assertTrue("Fresh <24h downloaded APK must survive temp cache clean", freshApk.exists())
            assertTrue("Fresh <24h .part file must survive temp cache clean", freshPart.exists())
            assertTrue(updatesDir.isDirectory)

            // Fast clean must also leave fresh <24h update artifacts intact while cleaning new regular temp files.
            val anotherTemp = File(cacheRoot, "fast_clean_target.tmp").apply { writeBytes(ByteArray(256)) }
            val fastSummary = repository.runFastCacheClean()
            assertFalse(anotherTemp.exists())
            assertTrue(fastSummary.deletedFileCount >= 1)
            assertTrue(freshApk.exists())
            assertTrue(freshPart.exists())
        }
}
