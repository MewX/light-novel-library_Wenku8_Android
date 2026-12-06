package org.mewx.wenku8.data.migration

import android.content.Context
import androidx.documentfile.provider.DocumentFile
import androidx.room.withTransaction
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.mewx.wenku8.api.Wenku8API
import org.mewx.wenku8.data.local.db.Wenku8Database
import org.mewx.wenku8.data.local.db.entity.ChapterContentEntity
import org.mewx.wenku8.data.local.db.entity.ChapterEntity
import org.mewx.wenku8.data.local.db.entity.NovelEntity
import org.mewx.wenku8.data.local.db.entity.ReadingProgressEntity
import org.mewx.wenku8.data.local.db.entity.SearchHistoryEntity
import org.mewx.wenku8.data.local.db.entity.VolumeEntity
import org.mewx.wenku8.data.local.preferences.UserPreferencesRepository
import org.mewx.wenku8.data.remote.parser.WenkuXmlParsers
import org.mewx.wenku8.data.repository.NovelTocSyncRepository
import org.mewx.wenku8.network.LightUserSession
import org.mewx.wenku8.reader.engine.WenkuChapterParser
import org.mewx.wenku8.util.DigestUtils
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * Abstraction over a legacy `v1.x` Wenku8 storage directory so the exact same tested parser,
 * gap detector, and non-destructive WAL merge pipeline powers BOTH:
 * 1. Seamless zero-prompt Play Store internal upgrade & smart incomplete-migration recovery
 *    (`context.filesDir` + optional legacy `/sdcard/wenku8` fallback).
 * 2. Manual SAF folder import (`ACTION_OPEN_DOCUMENT_TREE` on `/sdcard/wenku8`) across devices.
 */
interface LegacyV1SaveSource {
    fun hasAnyLegacySaveData(): Boolean
    fun hasAnyLegacyProgressFiles(): Boolean
    fun readSavesRootFileUtf8(fileName: String): String?
    fun readSavesSubfolderFileUtf8(subFolder: String, fileName: String): String?
    fun listSavesSubfolderFileNames(subFolder: String): List<String>
    fun resolveCustomAssetPath(rawLegacyPath: String): String
}

/**
 * Probes `primaryInternalRoot` (`context.filesDir`) first and optional `fallbackExternalRoot`
 * (`/sdcard/wenku8/`) second, matching `v1.31`'s `StorageRoots.java` lookup precedence.
 *
 * Skips 0-byte placeholder files in the primary root when a non-empty fallback file exists,
 * matching `v1`'s `LightCache.testFileExist(path)` contract.
 */
class InternalFileSaveSource(
    private val primaryInternalRoot: File,
    private val fallbackExternalRoot: File? = null,
) : LegacyV1SaveSource {

    private val orderedRoots: List<File> = listOfNotNull(
        primaryInternalRoot,
        fallbackExternalRoot?.takeIf { it.exists() && it.canRead() && it != primaryInternalRoot },
    )

    override fun hasAnyLegacySaveData(): Boolean {
        for (root in orderedRoots) {
            val savesDir = File(root, "saves")
            if (!savesDir.isDirectory) continue
            for (fileName in KNOWN_LEGACY_ROOT_FILES) {
                val candidate = File(savesDir, fileName)
                if (candidate.isFile && candidate.canRead() && candidate.length() > 0L) {
                    return true
                }
            }
            for (subFolder in KNOWN_LEGACY_SUBFOLDERS) {
                val dir = File(savesDir, subFolder)
                if (dir.isDirectory && !dir.list().isNullOrEmpty()) {
                    return true
                }
            }
        }
        return false
    }

    override fun hasAnyLegacyProgressFiles(): Boolean {
        for (root in orderedRoots) {
            val savesDir = File(root, "saves")
            if (!savesDir.isDirectory) continue
            for (fileName in PROGRESS_LEGACY_ROOT_FILES) {
                val candidate = File(savesDir, fileName)
                if (candidate.isFile && candidate.canRead() && candidate.length() > 0L) {
                    return true
                }
            }
        }
        return false
    }

    override fun readSavesRootFileUtf8(fileName: String): String? {
        var sawEmptyReadableFile = false
        for (root in orderedRoots) {
            val candidate = File(root, "saves/$fileName")
            if (candidate.isFile && candidate.canRead()) {
                if (candidate.length() > 0L) {
                    val text = runCatching { candidate.readText(Charsets.UTF_8) }.getOrNull()
                    if (!text.isNullOrEmpty()) return text
                }
                sawEmptyReadableFile = true
            }
        }
        return if (sawEmptyReadableFile) "" else null
    }

    override fun readSavesSubfolderFileUtf8(subFolder: String, fileName: String): String? {
        var sawEmptyReadableFile = false
        for (root in orderedRoots) {
            val candidate = File(root, "saves/$subFolder/$fileName")
            if (candidate.isFile && candidate.canRead()) {
                if (candidate.length() > 0L) {
                    val text = runCatching { candidate.readText(Charsets.UTF_8) }.getOrNull()
                    if (!text.isNullOrEmpty()) return text
                }
                sawEmptyReadableFile = true
            }
        }
        return if (sawEmptyReadableFile) "" else null
    }

    override fun listSavesSubfolderFileNames(subFolder: String): List<String> {
        val mergedNames = LinkedHashSet<String>()
        for (root in orderedRoots) {
            val folder = File(root, "saves/$subFolder")
            folder.list()?.forEach { mergedNames.add(it) }
        }
        return mergedNames.toList()
    }

    /**
     * Re-anchors pre-Android-11 `/sdcard/wenku8/custom/{name}` paths in `settings.wk8` to
     * `File(primaryInternalRoot, "custom/{name}")` when the migrated file lives internally.
     */
    override fun resolveCustomAssetPath(rawLegacyPath: String): String {
        if (rawLegacyPath.isBlank() || rawLegacyPath == "0") return "0"
        val directFile = File(rawLegacyPath)
        if (directFile.isFile) return directFile.absolutePath

        val leafName = directFile.name
        if (leafName.isNotEmpty()) {
            val internalReanchored = File(primaryInternalRoot, "custom/$leafName")
            if (internalReanchored.isFile) {
                return internalReanchored.absolutePath
            }
        }
        return rawLegacyPath
    }

    companion object {
        private val PROGRESS_LEGACY_ROOT_FILES = listOf(
            LegacyV1StorageMigrator.READ_SAVES_V1_FILE_NAME,
            LegacyV1StorageMigrator.READ_SAVES_V0_FILE_NAME,
        )
        private val KNOWN_LEGACY_ROOT_FILES = listOf(
            LegacyV1StorageMigrator.READ_SAVES_V1_FILE_NAME,
            LegacyV1StorageMigrator.READ_SAVES_V0_FILE_NAME,
            LegacyV1StorageMigrator.BOOKSHELF_FILE_NAME,
            LegacyV1StorageMigrator.SETTINGS_FILE_NAME,
            LegacyV1StorageMigrator.CERT_FILE_NAME,
            LegacyV1StorageMigrator.NOTICE_FILE_NAME,
            LegacyV1StorageMigrator.SEARCH_HISTORY_FILE_NAME,
        )
        private val KNOWN_LEGACY_SUBFOLDERS = listOf(
            LegacyV1StorageMigrator.INTRO_SUBFOLDER,
            LegacyV1StorageMigrator.NOVEL_SUBFOLDER,
        )
    }
}

/**
 * SAF `DocumentFile` implementation for cross-device `ACTION_OPEN_DOCUMENT_TREE` folder imports,
 * copying referenced `custom/` fonts or backgrounds into `internalFilesDir/custom/` so Compose and
 * `Typeface.createFromFile` can load them synchronously without expiring content URI grants.
 *
 * Indexes subfolder children once per folder to avoid O(N^2) SAF binder `findFile()` IPC calls on
 * large offline libraries.
 */
class DocumentTreeSaveSource(
    private val context: Context,
    private val treeRoot: DocumentFile,
    private val internalFilesDir: File = context.filesDir,
) : LegacyV1SaveSource {

    private val savesDir: DocumentFile? by lazy {
        if (treeRoot.name == "saves") treeRoot else treeRoot.findFile("saves")
    }

    private val rootChildIndex: Map<String, DocumentFile> by lazy {
        buildChildIndex(savesDir)
    }

    private val subfolderChildIndices = ConcurrentHashMap<String, Map<String, DocumentFile>>()

    private fun getSubfolderIndex(subFolder: String): Map<String, DocumentFile> {
        return subfolderChildIndices.computeIfAbsent(subFolder) { folderName ->
            val folder = rootChildIndex[folderName] ?: savesDir?.findFile(folderName)
            buildChildIndex(folder)
        }
    }

    private fun buildChildIndex(dir: DocumentFile?): Map<String, DocumentFile> {
        if (dir == null || !dir.isDirectory) return emptyMap()
        val children = runCatching { dir.listFiles() }.getOrDefault(emptyArray())
        val map = LinkedHashMap<String, DocumentFile>(children.size)
        for (child in children) {
            val name = child.name ?: continue
            map[name] = child
        }
        return map
    }

    override fun hasAnyLegacySaveData(): Boolean {
        val saves = savesDir ?: return false
        if (!saves.isDirectory) return false
        return rootChildIndex.isNotEmpty()
    }

    override fun hasAnyLegacyProgressFiles(): Boolean {
        val v1 = rootChildIndex[LegacyV1StorageMigrator.READ_SAVES_V1_FILE_NAME]
        val v0 = rootChildIndex[LegacyV1StorageMigrator.READ_SAVES_V0_FILE_NAME]
        return (v1 != null && v1.isFile && v1.length() > 0L) ||
            (v0 != null && v0.isFile && v0.length() > 0L)
    }

    override fun readSavesRootFileUtf8(fileName: String): String? {
        val target = rootChildIndex[fileName] ?: savesDir?.findFile(fileName) ?: return null
        return readDocumentUtf8(target)
    }

    override fun readSavesSubfolderFileUtf8(subFolder: String, fileName: String): String? {
        val target = getSubfolderIndex(subFolder)[fileName] ?: return null
        return readDocumentUtf8(target)
    }

    override fun listSavesSubfolderFileNames(subFolder: String): List<String> {
        return getSubfolderIndex(subFolder).keys.toList()
    }

    override fun resolveCustomAssetPath(rawLegacyPath: String): String {
        if (rawLegacyPath.isBlank() || rawLegacyPath == "0") return "0"
        val leafName = rawLegacyPath.substringAfterLast('/').substringAfterLast('\\')
        if (leafName.isEmpty()) return "0"

        val customDoc = treeRoot.findFile("custom")?.findFile(leafName) ?: return rawLegacyPath
        val destinationDir = File(internalFilesDir, "custom").apply { mkdirs() }
        val destinationFile = File(destinationDir, leafName)
        runCatching {
            context.contentResolver.openInputStream(customDoc.uri)?.use { input ->
                destinationFile.outputStream().use { output -> input.copyTo(output) }
            }
        }
        return if (destinationFile.isFile) destinationFile.absolutePath else rawLegacyPath
    }

    private fun readDocumentUtf8(doc: DocumentFile): String? {
        if (!doc.isFile) return null
        return runCatching {
            context.contentResolver.openInputStream(doc.uri)?.bufferedReader(Charsets.UTF_8)?.use {
                it.readText()
            }
        }.getOrNull()
    }
}

enum class LegacyMigrationMode {
    /**
     * Initial automatic `v1 -> v2` upgrade (`legacyV1InternalMigrationVersion < 2`).
     * Imports settings, account session, bookshelf, TOCs, reading progress, search history,
     * and offline chapters while still merging non-destructively with any pre-existing Room rows.
     */
    INITIAL_MIGRATION,

    /**
     * Automatic non-destructive gap-filling repair pass after an incomplete/partial earlier
     * migration (`v2.0.x ~ v2.2.2 -> v2.2.3+`, #256).
     * Never overwrites v2 DataStore settings, newer v2 reading progress, or user bookshelf edits.
     */
    REPAIR_MERGE,

    /**
     * User-initiated manual recovery or external SAF folder import.
     * Non-destructively merges missing bookshelf entries, reading progress, search history, and
     * offline chapters without overwriting v2 settings or existing v2 reading progress.
     */
    MANUAL_IMPORT,
}

data class LegacyRepairPlan(
    val applySettings: Boolean,
    val restoreAccountIfSignedOut: Boolean,
    val recoverMissingBookshelfNovels: Boolean,
    val unionExistingBookshelfFlag: Boolean,
    val recoverReadingProgress: Boolean,
    val recoverSearchHistory: Boolean,
    val recoverOfflineChapters: Boolean,
) {
    val hasAnyWork: Boolean
        get() = applySettings ||
            restoreAccountIfSignedOut ||
            recoverMissingBookshelfNovels ||
            recoverReadingProgress ||
            recoverSearchHistory ||
            recoverOfflineChapters

    companion object {
        fun forMode(mode: LegacyMigrationMode): LegacyRepairPlan = when (mode) {
            LegacyMigrationMode.INITIAL_MIGRATION -> LegacyRepairPlan(
                applySettings = true,
                restoreAccountIfSignedOut = true,
                recoverMissingBookshelfNovels = true,
                unionExistingBookshelfFlag = true,
                recoverReadingProgress = true,
                recoverSearchHistory = true,
                recoverOfflineChapters = true,
            )

            LegacyMigrationMode.REPAIR_MERGE -> LegacyRepairPlan(
                applySettings = false,
                restoreAccountIfSignedOut = false,
                recoverMissingBookshelfNovels = true,
                unionExistingBookshelfFlag = false,
                recoverReadingProgress = true,
                recoverSearchHistory = true,
                recoverOfflineChapters = true,
            )

            LegacyMigrationMode.MANUAL_IMPORT -> LegacyRepairPlan(
                applySettings = false,
                restoreAccountIfSignedOut = true,
                recoverMissingBookshelfNovels = true,
                unionExistingBookshelfFlag = true,
                recoverReadingProgress = true,
                recoverSearchHistory = true,
                recoverOfflineChapters = true,
            )
        }

        fun progressOnly(): LegacyRepairPlan = LegacyRepairPlan(
            applySettings = false,
            restoreAccountIfSignedOut = false,
            recoverMissingBookshelfNovels = false,
            unionExistingBookshelfFlag = false,
            recoverReadingProgress = true,
            recoverSearchHistory = false,
            recoverOfflineChapters = false,
        )
    }
}

/**
 * Diagnostic summary produced by [LegacyV1StorageMigrator.inspectMigrationGap] comparing
 * on-disk legacy `v1.x` save files against live Room tables (`wenku8_v2.db`).
 *
 * Designed to detect both:
 * 1. Interrupted earlier migrations (where `v2.0.x ~ v2.2.2` stamped `LEGACY_V1_MIGRATION_VERSION = 2`
 *    in Step 1 and got killed/closed during Step 4 before Step 5 reading progress ran).
 * 2. Silent progress drops (non-bookshelf `read_saves_v1.wk8` records excluded by `knownNovelIds`,
 *    or V0 vertical-reader `read_saves.wk8` records skipped or stuck on the oldest chapter).
 */
data class LegacyMigrationGapReport(
    val hasAnyLegacyFiles: Boolean = false,
    val legacyBookshelfCount: Int = 0,
    val legacyV1ProgressCount: Int = 0,
    val legacyV0ProgressCount: Int = 0,
    val legacyChapterFilesCount: Int = 0,
    val legacySearchHistoryCount: Int = 0,
    val missingBookshelfAids: Set<Int> = emptySet(),
    val unseenBookshelfAids: Set<Int> = emptySet(),
    val missingV1ProgressAids: Set<Int> = emptySet(),
    val missingV0ProgressAids: Set<Int> = emptySet(),
    val outdatedV0ProgressAids: Set<Int> = emptySet(),
    val missingOnCurrentShelfProgressCount: Int = 0,
    val missingOfflineChapterCount: Int = 0,
    val missingSearchHistoryCount: Int = 0,
    val previousMigrationLikelyInterrupted: Boolean = false,
    val shouldAutoRecoverBookshelf: Boolean = false,
    val shouldAutoRecoverOfflineChapters: Boolean = false,
    val shouldAutoRecoverSearchHistory: Boolean = false,
) {
    val recoverableProgressCount: Int
        get() = missingV1ProgressAids.size + missingV0ProgressAids.size + outdatedV0ProgressAids.size

    val needsAutoRepair: Boolean
        get() = recoverableProgressCount > 0 ||
            shouldAutoRecoverBookshelf ||
            shouldAutoRecoverOfflineChapters ||
            shouldAutoRecoverSearchHistory

    val hasAnyRecoverableGapForManualImport: Boolean
        get() = recoverableProgressCount > 0 ||
            missingBookshelfAids.isNotEmpty() ||
            missingOfflineChapterCount > 0 ||
            missingSearchHistoryCount > 0

    fun toAutoRepairPlan(): LegacyRepairPlan = LegacyRepairPlan(
        applySettings = false,
        restoreAccountIfSignedOut = false,
        recoverMissingBookshelfNovels = shouldAutoRecoverBookshelf,
        unionExistingBookshelfFlag = false,
        recoverReadingProgress = recoverableProgressCount > 0,
        recoverSearchHistory = shouldAutoRecoverSearchHistory,
        recoverOfflineChapters = shouldAutoRecoverOfflineChapters,
    )
}

data class LegacyMigrationProgress(
    val stageDescription: String,
    val processedChapters: Int = 0,
    val totalChapters: Int = 0,
)

data class LegacyMigrationReport(
    val migratedSettingsCount: Int,
    val restoredAccountCredential: Boolean,
    val migratedBookshelfNovelsCount: Int,
    val migratedCachedNovelsCount: Int,
    val migratedChaptersCount: Int,
    val migratedReadingProgressCount: Int,
    val migratedSearchHistoryCount: Int,
) {
    val hasAnyMigratedData: Boolean
        get() = migratedSettingsCount > 0 ||
            migratedBookshelfNovelsCount > 0 ||
            migratedChaptersCount > 0 ||
            migratedReadingProgressCount > 0 ||
            migratedSearchHistoryCount > 0 ||
            restoredAccountCredential

    val hasRecoveredUserVisibleData: Boolean
        get() = migratedReadingProgressCount > 0 ||
            migratedBookshelfNovelsCount > 0 ||
            migratedChaptersCount > 0 ||
            migratedSearchHistoryCount > 0
}

/**
 * Seamless, non-destructive `v1.x -> v2.x` storage migrator & smart gap-recovery engine (#256).
 *
 * Core safety guarantees:
 * 1. **Zero-copy in-place retention**: Original `.wk8`, `saves/intro/{aid}-*.xml`,
 *    `saves/novel/{cid}.xml`, and `saves/imgs/` files are NEVER deleted or modified.
 * 2. **Critical user state FIRST, heavy chapters LAST**: Migrates bookshelf/TOC, reading progress
 *    (`read_saves_v1.wk8` & `read_saves.wk8`), and search history BEFORE streaming large offline
 *    `saves/novel/{cid}.xml` caches, and NEVER stamps `LEGACY_V1_MIGRATION_VERSION` prematurely!
 * 3. **100% non-destructive merge**: Never overwrites existing v2 reading progress, existing v2
 *    bookshelf categories/cloud-sync/removal state, fresher v2 TOCs, or v2 preferences during
 *    repair/manual re-imports, and respects durable `cloud_bookcase_ledger` delete tombstones.
 * 4. **All reading progress preserved**: Creates lightweight parent stubs for non-bookshelf
 *    `read_saves_v1.wk8` records instead of silently dropping them, and takes the newest (last)
 *    chapter per novel from `read_saves.wk8` while resolving `cid -> aid` across both legacy
 *    `volume.xml` files and live Room TOC rows.
 */
class LegacyV1StorageMigrator(
    private val database: Wenku8Database,
    private val userPreferencesRepository: UserPreferencesRepository,
) {
    private val migrationMutex = Mutex()

    /**
     * Compares on-disk legacy `v1.x` files against the live Room database to detect whether an
     * earlier upgrade migration was interrupted mid-flight or silently dropped progress/books.
     *
     * When [progressOnlyFastCheck] is `true`, skips scanning `saves/intro/` and `saves/novel/`
     * XML files so post-v3 cold starts stay `< 2 ms` while still catching newly-resolvable V0
     * progress or post-backup restored progress files.
     */
    suspend fun inspectMigrationGap(
        source: LegacyV1SaveSource,
        progressOnlyFastCheck: Boolean = false,
    ): LegacyMigrationGapReport {
        if (progressOnlyFastCheck) {
            if (!source.hasAnyLegacyProgressFiles()) {
                return LegacyMigrationGapReport(hasAnyLegacyFiles = false)
            }
        } else if (!source.hasAnyLegacySaveData()) {
            return LegacyMigrationGapReport(hasAnyLegacyFiles = false)
        }

        val v1Records = parseReadSavesV1(
            source.readSavesRootFileUtf8(READ_SAVES_V1_FILE_NAME).orEmpty(),
        )
        val v0Records = parseReadSavesV0(
            source.readSavesRootFileUtf8(READ_SAVES_V0_FILE_NAME).orEmpty(),
        )
        val v1LatestByAid = LinkedHashMap<Int, LegacyReadSaveV1Record>(v1Records.size)
        for (record in v1Records) {
            v1LatestByAid[record.aid] = record
        }

        val dbProgressByAid = database.readingProgressDao().getAllProgress().associateBy { it.aid }

        val chapterOwnerMap = HashMap<Int, ChapterOwnerSnapshot>()
        if (v0Records.isNotEmpty() || !progressOnlyFastCheck) {
            for (row in database.tocDao().getAllChapterOwnerMappings()) {
                chapterOwnerMap[row.cid] = ChapterOwnerSnapshot(
                    aid = row.aid,
                    vid = row.vid,
                    volumeTitle = row.volumeTitle,
                    chapterTitle = row.chapterTitle,
                )
            }
        }

        val legacyBookshelfAids = if (progressOnlyFastCheck) {
            emptyList()
        } else {
            parseBookshelfAidList(source.readSavesRootFileUtf8(BOOKSHELF_FILE_NAME).orEmpty())
        }

        val introFileNames = if (progressOnlyFastCheck) {
            emptyList()
        } else {
            source.listSavesSubfolderFileNames(INTRO_SUBFOLDER)
        }

        val novelXmlFiles = if (progressOnlyFastCheck) {
            emptyList()
        } else {
            source.listSavesSubfolderFileNames(NOVEL_SUBFOLDER)
                .filter { it.endsWith(".xml", ignoreCase = true) }
        }

        // Only parse legacy *-volume.xml files when needed to resolve V0 scroll records or offline chapter ownership.
        if (!progressOnlyFastCheck && (v0Records.isNotEmpty() || novelXmlFiles.isNotEmpty())) {
            val volumeAids = LinkedHashSet<Int>().apply {
                addAll(legacyBookshelfAids)
                for (name in introFileNames) {
                    if (name.endsWith("-volume.xml", ignoreCase = true)) {
                        name.substringBefore('-').toIntOrNull()?.takeIf { it > 0 }?.let { add(it) }
                    }
                }
            }
            for (aid in volumeAids) {
                val volumeXml = source.readSavesSubfolderFileUtf8(INTRO_SUBFOLDER, "$aid-volume.xml")
                    ?: continue
                val parsedVolumes = WenkuXmlParsers.parseVolumeTocList(volumeXml)
                for (volume in parsedVolumes) {
                    for (chapter in volume.chapters) {
                        chapterOwnerMap.putIfAbsent(
                            chapter.cid,
                            ChapterOwnerSnapshot(
                                aid = aid,
                                vid = volume.vid,
                                volumeTitle = volume.volumeTitle,
                                chapterTitle = chapter.chapterTitle,
                            ),
                        )
                    }
                }
            }
        }

        val missingV1ProgressAids = LinkedHashSet<Int>()
        for (aid in v1LatestByAid.keys) {
            val existing = dbProgressByAid[aid]
            if (existing == null || isUntouchedV0Progress(existing)) {
                missingV1ProgressAids.add(aid)
            }
        }

        // V0 scroll saves (`read_saves.wk8`) append newest chapters to the end, so the LAST record wins per aid.
        val latestV0ByAid = LinkedHashMap<Int, Pair<ChapterOwnerSnapshot, LegacyReadSaveV0Record>>()
        for (scrollRecord in v0Records) {
            val owner = chapterOwnerMap[scrollRecord.cid] ?: continue
            if (owner.aid in v1LatestByAid) continue
            latestV0ByAid[owner.aid] = owner to scrollRecord
        }

        val missingV0ProgressAids = LinkedHashSet<Int>()
        val outdatedV0ProgressAids = LinkedHashSet<Int>()
        for ((aid, pair) in latestV0ByAid) {
            val (_, scrollRecord) = pair
            val existing = dbProgressByAid[aid]
            if (existing == null) {
                missingV0ProgressAids.add(aid)
            } else if (isUntouchedV0Progress(existing) && existing.cid != scrollRecord.cid) {
                outdatedV0ProgressAids.add(aid)
            }
        }

        if (progressOnlyFastCheck) {
            return LegacyMigrationGapReport(
                hasAnyLegacyFiles = true,
                legacyV1ProgressCount = v1LatestByAid.size,
                legacyV0ProgressCount = latestV0ByAid.size,
                missingV1ProgressAids = missingV1ProgressAids,
                missingV0ProgressAids = missingV0ProgressAids,
                outdatedV0ProgressAids = outdatedV0ProgressAids,
            )
        }

        val dbBookshelfAids = database.novelDao().getBookshelfNovelIds().toHashSet()
        val dbAllNovelAids = database.novelDao().getAllNovelIds().toHashSet()
        val dbPendingDeleteAids = database.cloudBookcaseLedgerDao().getAllPendingDeleteAids().toHashSet()
        val dbCachedChapterCids = database.chapterContentDao().getAllCachedChapterIds().toHashSet()
        val dbSearchQueries = database.searchHistoryDao().getAllHistory().mapTo(HashSet()) { it.query }

        val legacyIntroAidSet = LinkedHashSet<Int>().apply {
            for (name in introFileNames) {
                val dashIndex = name.indexOf('-')
                if (dashIndex > 0) {
                    name.substring(0, dashIndex).toIntOrNull()?.takeIf { it > 0 }?.let { add(it) }
                }
            }
        }
        val legacyShelfSet = legacyBookshelfAids.toHashSet()
        val missingBookshelfAids = legacyBookshelfAids
            .filterTo(LinkedHashSet()) { it !in dbBookshelfAids && it !in dbPendingDeleteAids }
        val unseenBookshelfAids = legacyBookshelfAids
            .filterTo(LinkedHashSet()) { it !in dbAllNovelAids && it !in dbPendingDeleteAids }

        // Mathematical fingerprint of an interrupted v2.0.x ~ v2.2.2 migration:
        // In v2.0.x ~ v2.2.2, Step 3 inserted every aid from `bookshelf_local.wk8` and `saves/intro/`
        // into `novels`, Step 5 ALWAYS wrote `reading_progress` for every such aid that had a V1/V0
        // save, and v2 has ZERO UI or code path to delete `reading_progress` (only removing a novel
        // row via Fast Clean could cascade-delete it).
        // Therefore, any legacy shelf/intro book whose `novels` row STILL exists in Room (`dbAllNovelAids`)
        // yet lacks a `reading_progress` row even though `read_saves*.wk8` has a valid record proves
        // with zero false positives that Step 5 never ran for that book!
        val missingOnCurrentShelfProgressCount =
            missingV1ProgressAids.count {
                (it in legacyShelfSet || it in legacyIntroAidSet) && it in dbAllNovelAids
            } + missingV0ProgressAids.count {
                (it in legacyShelfSet || it in legacyIntroAidSet) && it in dbAllNovelAids
            }

        var missingOfflineChapterCount = 0
        for (fileName in novelXmlFiles) {
            val cid = fileName.substringBeforeLast('.').toIntOrNull() ?: continue
            if (cid in dbCachedChapterCids) continue
            if (chapterOwnerMap[cid] != null) {
                missingOfflineChapterCount++
            }
        }

        val legacySearchHistory = parseSearchHistoryEntries(
            rawHistory = source.readSavesRootFileUtf8(SEARCH_HISTORY_FILE_NAME).orEmpty(),
            baseTimestampMs = 0L,
        )
        val missingSearchHistoryCount = legacySearchHistory.count { it.query !in dbSearchQueries }

        // Only evaluate `allEligibleV1ProgressMissing` against aids that v2.0.x ~ v2.2.2's Step 5
        // would have migrated (bookshelf + intro aids), so a user who completed migration and only
        // missed non-bookshelf progress won't falsely trigger offline-chapter re-import!
        val legacyEligibleV1ProgressAids = v1LatestByAid.keys.filter {
            it in legacyShelfSet || it in legacyIntroAidSet
        }
        val allEligibleV1ProgressMissing =
            legacyEligibleV1ProgressAids.isNotEmpty() &&
                legacyEligibleV1ProgressAids.none { it in dbProgressByAid }
        val bookshelfTotallyUnmigrated =
            legacyBookshelfAids.isNotEmpty() && dbBookshelfAids.isEmpty() && unseenBookshelfAids.isNotEmpty()
        val previousMigrationLikelyInterrupted =
            missingOnCurrentShelfProgressCount > 0 ||
                bookshelfTotallyUnmigrated ||
                allEligibleV1ProgressMissing

        val shouldAutoRecoverBookshelf =
            previousMigrationLikelyInterrupted && unseenBookshelfAids.isNotEmpty()
        val shouldAutoRecoverOfflineChapters =
            previousMigrationLikelyInterrupted && missingOfflineChapterCount > 0
        val shouldAutoRecoverSearchHistory =
            previousMigrationLikelyInterrupted && dbSearchQueries.isEmpty() && legacySearchHistory.isNotEmpty()

        return LegacyMigrationGapReport(
            hasAnyLegacyFiles = true,
            legacyBookshelfCount = legacyBookshelfAids.size,
            legacyV1ProgressCount = v1LatestByAid.size,
            legacyV0ProgressCount = latestV0ByAid.size,
            legacyChapterFilesCount = novelXmlFiles.size,
            legacySearchHistoryCount = legacySearchHistory.size,
            missingBookshelfAids = missingBookshelfAids,
            unseenBookshelfAids = unseenBookshelfAids,
            missingV1ProgressAids = missingV1ProgressAids,
            missingV0ProgressAids = missingV0ProgressAids,
            outdatedV0ProgressAids = outdatedV0ProgressAids,
            missingOnCurrentShelfProgressCount = missingOnCurrentShelfProgressCount,
            missingOfflineChapterCount = missingOfflineChapterCount,
            missingSearchHistoryCount = missingSearchHistoryCount,
            previousMigrationLikelyInterrupted = previousMigrationLikelyInterrupted,
            shouldAutoRecoverBookshelf = shouldAutoRecoverBookshelf,
            shouldAutoRecoverOfflineChapters = shouldAutoRecoverOfflineChapters,
            shouldAutoRecoverSearchHistory = shouldAutoRecoverSearchHistory,
        )
    }

    /**
     * Executes a serialized, non-destructive `v1.x -> v2.x` migration or gap-filling repair pass.
     *
     * Deliberately does **NOT** stamp `LEGACY_V1_MIGRATION_VERSION` so callers only stamp
     * completion strictly after all stages succeed without error or cancellation (#256).
     */
    suspend fun migrateFromSource(
        source: LegacyV1SaveSource,
        mode: LegacyMigrationMode = LegacyMigrationMode.INITIAL_MIGRATION,
        repairPlan: LegacyRepairPlan = LegacyRepairPlan.forMode(mode),
        migrationTimestampMs: Long = System.currentTimeMillis(),
        onProgress: (LegacyMigrationProgress) -> Unit = {},
    ): LegacyMigrationReport = migrationMutex.withLock {
        if (!repairPlan.hasAnyWork) {
            return@withLock LegacyMigrationReport(
                migratedSettingsCount = 0,
                restoredAccountCredential = false,
                migratedBookshelfNovelsCount = 0,
                migratedCachedNovelsCount = 0,
                migratedChaptersCount = 0,
                migratedReadingProgressCount = 0,
                migratedSearchHistoryCount = 0,
            )
        }

        // 1. Parse settings.wk8 + notice.wk8 -> DataStore ONLY in initial migration mode.
        //    Does NOT stamp LEGACY_V1_MIGRATION_VERSION here!
        var migratedSettingsCount = 0
        val rawSettings = source.readSavesRootFileUtf8(SETTINGS_FILE_NAME).orEmpty()
        val parsedSettings = parseLegacySettingsMap(rawSettings).toMutableMap()
        val activeLang = if (parsedSettings["language"].equals("TC", ignoreCase = true)) {
            Wenku8API.AppLanguage.TC
        } else {
            Wenku8API.AppLanguage.SC
        }
        if (repairPlan.applySettings) {
            onProgress(LegacyMigrationProgress("正在迁移阅读与常规设置"))
            for (pathKey in listOf("menu_bg_path", "reader_font_path", "reader_background_path")) {
                parsedSettings[pathKey]?.let { rawPath ->
                    parsedSettings[pathKey] = source.resolveCustomAssetPath(rawPath)
                }
            }
            val noticeText = source.readSavesRootFileUtf8(NOTICE_FILE_NAME)?.trim()
            userPreferencesRepository.applyMigratedLegacyV1Settings(
                migratedSettings = parsedSettings,
                cachedNoticeText = noticeText,
                migrationVersion = null,
            )
            migratedSettingsCount = parsedSettings.size
        }

        // 2. Restore cert.wk8 into LightUserSession only when requested and no active user is loaded.
        val restoredAccount = if (repairPlan.restoreAccountIfSignedOut) {
            restoreLegacyUserSessionSafely(
                rawCert = source.readSavesRootFileUtf8(CERT_FILE_NAME),
            )
        } else {
            false
        }

        // Pre-parse lightweight bookshelf and reading progress files up front so Step 3 creates
        // parent NovelEntity rows for BOTH bookshelf books AND non-bookshelf reading progress!
        val orderedBookshelfAids = if (repairPlan.recoverMissingBookshelfNovels) {
            parseBookshelfAidList(source.readSavesRootFileUtf8(BOOKSHELF_FILE_NAME).orEmpty())
        } else {
            emptyList()
        }
        val bookshelfOrderMap = orderedBookshelfAids
            .withIndex()
            .associate { (index, aid) -> aid to index }

        val v1ProgressRecords = if (repairPlan.recoverReadingProgress) {
            parseReadSavesV1(source.readSavesRootFileUtf8(READ_SAVES_V1_FILE_NAME).orEmpty())
        } else {
            emptyList()
        }
        val v0ScrollRecords = if (repairPlan.recoverReadingProgress) {
            parseReadSavesV0(source.readSavesRootFileUtf8(READ_SAVES_V0_FILE_NAME).orEmpty())
        } else {
            emptyList()
        }
        val v1ProgressAidSet = v1ProgressRecords.mapTo(LinkedHashSet()) { it.aid }

        val needsIntroDirectoryScan = repairPlan.recoverMissingBookshelfNovels ||
            repairPlan.recoverOfflineChapters ||
            v0ScrollRecords.isNotEmpty()
        val introFileNames = if (needsIntroDirectoryScan) {
            source.listSavesSubfolderFileNames(INTRO_SUBFOLDER)
        } else {
            emptyList()
        }
        val discoveredIntroAids = LinkedHashSet<Int>().apply {
            addAll(orderedBookshelfAids)
            addAll(v1ProgressAidSet)
            for (name in introFileNames) {
                val dashIndex = name.indexOf('-')
                if (dashIndex > 0) {
                    name.substring(0, dashIndex).toIntOrNull()?.takeIf { it > 0 }?.let { add(it) }
                }
            }
        }

        // 3. Non-destructively migrate bookshelf_local.wk8 + saves/intro/{aid}-{intro,introfull,volume}.xml.
        onProgress(LegacyMigrationProgress("正在迁移本地书架与章节目录"))
        val chapterToNovelAid = HashMap<Int, Int>()
        val chapterToOwnerInfo = HashMap<Int, ChapterOwnerSnapshot>()
        var migratedBookshelfNovelsCount = 0
        var migratedCachedNovelsCount = 0

        // Only insert unrelated non-bookshelf intro-only cache rows when doing full/chapter/bookshelf migration.
        val allowIntroOnlyCacheRows = mode == LegacyMigrationMode.INITIAL_MIGRATION ||
            repairPlan.recoverMissingBookshelfNovels ||
            repairPlan.recoverOfflineChapters

        val parsedIntroByAid = HashMap<Int, ParsedLegacyIntroBundle>()
        for (aid in discoveredIntroAids) {
            val isBookshelfMember = aid in bookshelfOrderMap
            val isV1ProgressOwner = aid in v1ProgressAidSet
            val shouldReadIntro = isBookshelfMember || isV1ProgressOwner || allowIntroOnlyCacheRows || v0ScrollRecords.isNotEmpty()
            if (!shouldReadIntro) continue

            val introXml = source.readSavesSubfolderFileUtf8(INTRO_SUBFOLDER, "$aid-intro.xml")
            val fullIntroText = source.readSavesSubfolderFileUtf8(
                INTRO_SUBFOLDER,
                "$aid-introfull.xml",
            )?.trim().orEmpty()
            val volumeXml = source.readSavesSubfolderFileUtf8(INTRO_SUBFOLDER, "$aid-volume.xml")

            val parsedMeta = WenkuXmlParsers.parseNovelFullMeta(introXml)
            val parsedVolumes = WenkuXmlParsers.parseVolumeTocList(volumeXml)

            for (volume in parsedVolumes) {
                for (chapter in volume.chapters) {
                    chapterToNovelAid[chapter.cid] = aid
                    chapterToOwnerInfo[chapter.cid] = ChapterOwnerSnapshot(
                        aid = aid,
                        vid = volume.vid,
                        volumeTitle = volume.volumeTitle,
                        chapterTitle = chapter.chapterTitle,
                    )
                }
            }

            parsedIntroByAid[aid] = ParsedLegacyIntroBundle(
                parsedMeta = parsedMeta,
                fullIntroText = fullIntroText,
                parsedVolumes = parsedVolumes,
            )
        }

        // Merge fresher live Room TOC mappings so books already synced from cloud in v2 can resolve
        // chapter titles, V0 scroll progress, and offline chapters even when v1 volume.xml was absent.
        for (row in database.tocDao().getAllChapterOwnerMappings()) {
            chapterToNovelAid[row.cid] = row.aid
            chapterToOwnerInfo[row.cid] = ChapterOwnerSnapshot(
                aid = row.aid,
                vid = row.vid,
                volumeTitle = row.volumeTitle.ifBlank { chapterToOwnerInfo[row.cid]?.volumeTitle.orEmpty() },
                chapterTitle = row.chapterTitle.ifBlank { chapterToOwnerInfo[row.cid]?.chapterTitle.orEmpty() },
            )
        }

        // Pre-compute V0 progress owner AIDs so progress-only repair creates parent stubs ONLY for needed books.
        val v0OwnerAids = HashSet<Int>()
        for (scrollRecord in v0ScrollRecords) {
            val owner = chapterToOwnerInfo[scrollRecord.cid] ?: continue
            if (owner.aid !in v1ProgressAidSet) {
                v0OwnerAids.add(owner.aid)
            }
        }

        database.withTransaction {
            val pendingDeleteAids = database.cloudBookcaseLedgerDao().getAllPendingDeleteAids().toHashSet()
            val minExistingShelfSortOrder = database.novelDao().getMinBookshelfSortOrder()
            var nextInsertedShelfSortOrder = if (database.novelDao().getBookshelfNovelIds().isEmpty()) {
                0
            } else {
                (database.novelDao().getMaxBookshelfSortOrder() + 1).coerceAtLeast(minExistingShelfSortOrder)
            }

            for (aid in discoveredIntroAids) {
                val bundle = parsedIntroByAid[aid]
                val parsedMeta = bundle?.parsedMeta
                val fullIntroText = bundle?.fullIntroText.orEmpty()
                val parsedVolumes = bundle?.parsedVolumes.orEmpty()

                val isBookshelfMember = aid in bookshelfOrderMap
                val isProgressOwner = aid in v1ProgressAidSet || aid in v0OwnerAids
                val canPlaceOnBookshelf = isBookshelfMember &&
                    repairPlan.recoverMissingBookshelfNovels &&
                    aid !in pendingDeleteAids
                val existing = database.novelDao().getNovelByAid(aid)

                if (existing == null) {
                    val shouldInsert = canPlaceOnBookshelf ||
                        (isProgressOwner && repairPlan.recoverReadingProgress) ||
                        (allowIntroOnlyCacheRows && (parsedMeta != null || parsedVolumes.isNotEmpty()))
                    if (!shouldInsert) continue

                    val tocDigest = if (parsedVolumes.isNotEmpty()) {
                        NovelTocSyncRepository.computeNormalizedTocSha256(parsedVolumes)
                    } else {
                        ""
                    }
                    val shelfOrder = if (canPlaceOnBookshelf) {
                        if (mode == LegacyMigrationMode.INITIAL_MIGRATION && nextInsertedShelfSortOrder == 0) {
                            bookshelfOrderMap[aid] ?: 0
                        } else {
                            nextInsertedShelfSortOrder++
                        }
                    } else {
                        0
                    }

                    val novelEntity = NovelEntity(
                        aid = aid,
                        contentLang = activeLang.name,
                        tocVersion = if (parsedVolumes.isNotEmpty()) 1L else 0L,
                        tocSha256 = tocDigest,
                        metaSyncedAtMs = migrationTimestampMs,
                        title = parsedMeta?.title ?: "AID #$aid",
                        author = parsedMeta?.author.orEmpty(),
                        bookStatus = parsedMeta?.bookStatus.orEmpty(),
                        pressId = parsedMeta?.pressId.orEmpty(),
                        bookLength = parsedMeta?.bookLength ?: 0,
                        lastUpdate = parsedMeta?.lastUpdate.orEmpty(),
                        latestSectionCid = parsedMeta?.latestSectionCid ?: 0,
                        latestSectionName = parsedMeta?.latestSectionName.orEmpty(),
                        dayHits = parsedMeta?.dayHitsCount ?: 0,
                        totalHits = parsedMeta?.totalHitsCount ?: 0,
                        pushCount = parsedMeta?.pushCount ?: 0,
                        favCount = parsedMeta?.favCount ?: 0,
                        tagsCsv = parsedMeta?.tagsCsv.orEmpty(),
                        fullIntro = fullIntroText,
                        introShort = fullIntroText.lineSequence().firstOrNull()?.trim().orEmpty(),
                        inBookshelf = canPlaceOnBookshelf,
                        shelfSortOrder = shelfOrder,
                        lastAccessedMs = migrationTimestampMs - (bookshelfOrderMap[aid] ?: 0),
                    )
                    database.novelDao().upsertNovel(novelEntity)
                    migratedCachedNovelsCount++
                    if (canPlaceOnBookshelf) {
                        migratedBookshelfNovelsCount++
                    }
                } else {
                    // Existing v2 NovelEntity: strictly non-destructive merge!
                    // Preserves v2 categories, cloudSynced, hasUnreadUpdate, shelfSortOrder, tags,
                    // and user shelf removals (in REPAIR_MERGE mode).
                    val shouldPromoteToBookshelf = !existing.inBookshelf &&
                        canPlaceOnBookshelf &&
                        repairPlan.unionExistingBookshelfFlag
                    val resolvedTitle = when {
                        existing.title.isNotBlank() && !isPlaceholderNovelTitle(existing.title, aid) -> existing.title
                        !parsedMeta?.title.isNullOrBlank() -> parsedMeta.title
                        else -> existing.title.ifBlank { "AID #$aid" }
                    }
                    val merged = existing.copy(
                        title = resolvedTitle,
                        author = existing.author.ifBlank { parsedMeta?.author.orEmpty() },
                        bookStatus = existing.bookStatus.ifBlank { parsedMeta?.bookStatus.orEmpty() },
                        pressId = existing.pressId.ifBlank { parsedMeta?.pressId.orEmpty() },
                        bookLength = if (existing.bookLength > 0) existing.bookLength else (parsedMeta?.bookLength ?: 0),
                        lastUpdate = existing.lastUpdate.ifBlank { parsedMeta?.lastUpdate.orEmpty() },
                        latestSectionCid = if (existing.latestSectionCid > 0) {
                            existing.latestSectionCid
                        } else {
                            parsedMeta?.latestSectionCid ?: 0
                        },
                        latestSectionName = existing.latestSectionName.ifBlank { parsedMeta?.latestSectionName.orEmpty() },
                        dayHits = if (existing.dayHits > 0) existing.dayHits else (parsedMeta?.dayHitsCount ?: 0),
                        totalHits = if (existing.totalHits > 0) existing.totalHits else (parsedMeta?.totalHitsCount ?: 0),
                        pushCount = if (existing.pushCount > 0) existing.pushCount else (parsedMeta?.pushCount ?: 0),
                        favCount = if (existing.favCount > 0) existing.favCount else (parsedMeta?.favCount ?: 0),
                        tagsCsv = existing.tagsCsv.ifBlank { parsedMeta?.tagsCsv.orEmpty() },
                        fullIntro = existing.fullIntro.ifBlank { fullIntroText },
                        introShort = existing.introShort.ifBlank {
                            fullIntroText.lineSequence().firstOrNull()?.trim().orEmpty()
                        },
                        inBookshelf = existing.inBookshelf || shouldPromoteToBookshelf,
                        shelfSortOrder = if (shouldPromoteToBookshelf) {
                            nextInsertedShelfSortOrder++
                        } else {
                            existing.shelfSortOrder
                        },
                    )
                    if (merged != existing) {
                        database.novelDao().upsertNovel(merged)
                    }
                    if (shouldPromoteToBookshelf) {
                        migratedBookshelfNovelsCount++
                    }
                }

                // Populate TOC only when the novel has no volumes yet in Room (never downgrade fresher v2 TOC).
                if (parsedVolumes.isNotEmpty() &&
                    database.novelDao().getSyncHeader(aid) != null &&
                    database.tocDao().getVolumesForNovel(aid).isEmpty()
                ) {
                    val volumeEntities = parsedVolumes.mapIndexed { volumeIndex, volume ->
                        VolumeEntity(
                            vid = volume.vid,
                            aid = aid,
                            volumeOrder = volumeIndex,
                            volumeTitle = volume.volumeTitle,
                        )
                    }
                    val chapterEntities = parsedVolumes.flatMap { volume ->
                        volume.chapters.mapIndexed { chapterIndex, chapter ->
                            ChapterEntity(
                                cid = chapter.cid,
                                vid = volume.vid,
                                aid = aid,
                                chapterOrder = chapterIndex,
                                chapterTitle = chapter.chapterTitle,
                            )
                        }
                    }
                    database.tocDao().upsertVolumes(volumeEntities)
                    database.tocDao().upsertChapters(chapterEntities)
                    val currentHeader = database.novelDao().getSyncHeader(aid)
                    if (currentHeader != null && currentHeader.tocVersion == 0L) {
                        database.novelDao().updateTocVersion(
                            aid = aid,
                            tocVersion = 1L,
                            tocSha256 = NovelTocSyncRepository.computeNormalizedTocSha256(parsedVolumes),
                            contentLang = currentHeader.contentLang.ifBlank { activeLang.name },
                            syncedAtMs = maxOf(currentHeader.metaSyncedAtMs, migrationTimestampMs),
                        )
                    }
                }
            }
        }

        // 4. PRIORITY STEP (MOVED BEFORE BULK CHAPTER IMPORT!):
        //    Migrate dual reading progress files (`read_saves_v1.wk8` prioritized, `read_saves.wk8` fallback).
        //    Runs in milliseconds so reading progress is safely committed even if the process is later
        //    killed while streaming thousands of offline chapter files!
        var migratedReadingProgressCount = 0
        if (repairPlan.recoverReadingProgress && (v1ProgressRecords.isNotEmpty() || v0ScrollRecords.isNotEmpty())) {
            onProgress(LegacyMigrationProgress("正在迁移阅读进度"))
            val candidateProgressByAid = LinkedHashMap<Int, ReadingProgressEntity>()

            for (record in v1ProgressRecords) {
                val ownerSnapshot = chapterToOwnerInfo[record.cid]
                val clampedLine = record.lineId.coerceAtLeast(0)
                val estimatedPermille = if (clampedLine > 0) {
                    val rawChapterText = source.readSavesSubfolderFileUtf8(NOVEL_SUBFOLDER, "${record.cid}.xml")
                        ?: database.chapterContentDao().loadChapterTextSafely(record.cid)
                    estimateV1ChapterProgressPermille(
                        rawChapterText = rawChapterText,
                        lineId = clampedLine,
                    )
                } else {
                    0
                }
                candidateProgressByAid[record.aid] = ReadingProgressEntity(
                    aid = record.aid,
                    vid = ownerSnapshot?.vid ?: record.vid,
                    cid = record.cid,
                    volumeTitle = ownerSnapshot?.volumeTitle.orEmpty(),
                    chapterTitle = ownerSnapshot?.chapterTitle.orEmpty(),
                    paragraphIndex = clampedLine,
                    charOffset = record.wordId.coerceAtLeast(0),
                    legacyScrollPx = 0,
                    progressPermille = estimatedPermille,
                    updatedAtMs = migrationTimestampMs,
                )
            }

            // V0 scroll saves (`cid,,pos,,height`) fill in any novel without a V1 paged-reader save.
            // `read_saves.wk8` appends newer chapters to the end, so iterate forward and let the LAST
            // record for each `aid` win (never short-circuiting on earlier V0 records!).
            val v1OwnedAids = candidateProgressByAid.keys.toHashSet()
            for (scrollRecord in v0ScrollRecords) {
                val owner = chapterToOwnerInfo[scrollRecord.cid] ?: continue
                if (owner.aid in v1OwnedAids) continue
                val estimatedPermille = if (scrollRecord.height > 0) {
                    ((scrollRecord.pos.toLong() * 1000L) / scrollRecord.height.toLong())
                        .toInt()
                        .coerceIn(0, 1000)
                } else {
                    0
                }
                candidateProgressByAid[owner.aid] = ReadingProgressEntity(
                    aid = owner.aid,
                    vid = owner.vid,
                    cid = scrollRecord.cid,
                    volumeTitle = owner.volumeTitle,
                    chapterTitle = owner.chapterTitle,
                    paragraphIndex = 0,
                    charOffset = 0,
                    legacyScrollPx = scrollRecord.pos.coerceAtLeast(0),
                    progressPermille = estimatedPermille,
                    updatedAtMs = migrationTimestampMs - 1_000L,
                )
            }

            if (candidateProgressByAid.isNotEmpty()) {
                database.withTransaction {
                    for ((aid, candidate) in candidateProgressByAid) {
                        // Ensure FK parent `novels(aid)` always exists so no reading progress is ever dropped!
                        if (database.novelDao().getSyncHeader(aid) == null) {
                            database.novelDao().upsertNovel(
                                NovelEntity(
                                    aid = aid,
                                    contentLang = activeLang.name,
                                    metaSyncedAtMs = migrationTimestampMs,
                                    title = "AID #$aid",
                                    inBookshelf = false,
                                    lastAccessedMs = migrationTimestampMs,
                                ),
                            )
                            migratedCachedNovelsCount++
                        }

                        val existing = database.readingProgressDao().getProgressForNovel(aid)
                        when {
                            existing == null -> {
                                database.readingProgressDao().upsertProgress(candidate)
                                migratedReadingProgressCount++
                            }

                            // Upgrade an untouched V0 progress row left behind by v2.0.x ~ v2.2.2's
                            // oldest-chapter bug (live v2 reader always writes `legacyScrollPx == 0`).
                            isUntouchedV0Progress(existing) &&
                                (candidate.legacyScrollPx == 0 || candidate.cid != existing.cid) -> {
                                database.readingProgressDao().upsertProgress(candidate)
                                migratedReadingProgressCount++
                            }

                            // Heal missing volume/chapter display titles on matching cid without touching position!
                            existing.cid == candidate.cid &&
                                ((existing.volumeTitle.isBlank() && candidate.volumeTitle.isNotBlank()) ||
                                    (existing.chapterTitle.isBlank() && candidate.chapterTitle.isNotBlank())) -> {
                                database.readingProgressDao().healVolumeOwner(
                                    aid = aid,
                                    newVid = if (existing.vid > 0) existing.vid else candidate.vid,
                                    newVolumeTitle = existing.volumeTitle.ifBlank { candidate.volumeTitle },
                                    newChapterTitle = existing.chapterTitle.ifBlank { candidate.chapterTitle },
                                )
                            }
                        }
                    }
                }
            }
        }

        // 5. PRIORITY STEP (MOVED BEFORE BULK CHAPTER IMPORT!):
        //    Migrate search_history.wk8 (`[0keyword][1author]...`), inserting only missing queries.
        var migratedSearchHistoryCount = 0
        if (repairPlan.recoverSearchHistory) {
            val migratedHistory = parseSearchHistoryEntries(
                rawHistory = source.readSavesRootFileUtf8(SEARCH_HISTORY_FILE_NAME).orEmpty(),
                baseTimestampMs = migrationTimestampMs,
            )
            if (migratedHistory.isNotEmpty()) {
                val existingQueries = database.searchHistoryDao().getAllHistory().mapTo(HashSet()) { it.query }
                val missingHistory = migratedHistory.filter { it.query !in existingQueries }
                if (missingHistory.isNotEmpty()) {
                    database.searchHistoryDao().upsertHistoryEntries(missingHistory)
                    migratedSearchHistoryCount = missingHistory.size
                }
            }
        }

        // 6. HEAVY STEP LAST:
        //    Stream-import saves/novel/{cid}.xml in batches of 25 chapters per WAL transaction,
        //    skipping chapters that already exist in Room so restarts/repairs are fast & idempotent.
        var migratedChaptersCount = 0
        if (repairPlan.recoverOfflineChapters) {
            val existingCachedCids = database.chapterContentDao().getAllCachedChapterIds().toHashSet()
            val knownParentNovelIds = database.novelDao().getAllNovelIds().toHashSet()
            val pendingChapterFiles = source.listSavesSubfolderFileNames(NOVEL_SUBFOLDER)
                .filter { fileName ->
                    if (!fileName.endsWith(".xml", ignoreCase = true)) return@filter false
                    val cid = fileName.substringBeforeLast('.').toIntOrNull() ?: return@filter false
                    if (cid in existingCachedCids) return@filter false
                    val ownerAid = chapterToNovelAid[cid] ?: return@filter false
                    ownerAid in knownParentNovelIds
                }

            val totalChapterFiles = pendingChapterFiles.size
            pendingChapterFiles.chunked(CHAPTER_WAL_BATCH_SIZE).forEachIndexed { batchIndex, fileBatch ->
                val batchEntities = ArrayList<ChapterContentEntity>(fileBatch.size)
                for (fileName in fileBatch) {
                    val cid = fileName.substringBeforeLast('.').toIntOrNull() ?: continue
                    val ownerAid = chapterToNovelAid[cid] ?: continue
                    val chapterText = source.readSavesSubfolderFileUtf8(NOVEL_SUBFOLDER, fileName)
                        ?.takeIf { it.isNotEmpty() }
                        ?: continue

                    val imageUrls = WenkuXmlParsers.extractChapterImageUrls(chapterText)
                    batchEntities.add(
                        ChapterContentEntity(
                            cid = cid,
                            aid = ownerAid,
                            contentLang = activeLang.name,
                            contentText = chapterText,
                            byteLength = chapterText.toByteArray(Charsets.UTF_8).size,
                            imageUrlsJson = Json.encodeToString(imageUrls),
                            imageCount = imageUrls.size,
                            sha256Checksum = DigestUtils.sha256Hex(chapterText),
                            downloadedAtMs = migrationTimestampMs,
                        ),
                    )
                }
                if (batchEntities.isNotEmpty()) {
                    database.chapterContentDao().upsertChapterContents(batchEntities)
                    migratedChaptersCount += batchEntities.size
                }
                onProgress(
                    LegacyMigrationProgress(
                        stageDescription = "正在迁移离线章节缓存",
                        processedChapters = minOf((batchIndex + 1) * CHAPTER_WAL_BATCH_SIZE, totalChapterFiles),
                        totalChapters = totalChapterFiles,
                    ),
                )
            }
        }

        LegacyMigrationReport(
            migratedSettingsCount = migratedSettingsCount,
            restoredAccountCredential = restoredAccount,
            migratedBookshelfNovelsCount = migratedBookshelfNovelsCount,
            migratedCachedNovelsCount = migratedCachedNovelsCount,
            migratedChaptersCount = migratedChaptersCount,
            migratedReadingProgressCount = migratedReadingProgressCount,
            migratedSearchHistoryCount = migratedSearchHistoryCount,
        )
    }

    private data class ParsedLegacyIntroBundle(
        val parsedMeta: org.mewx.wenku8.data.remote.parser.ParsedNovelFullMeta?,
        val fullIntroText: String,
        val parsedVolumes: List<org.mewx.wenku8.data.repository.ParsedVolumeToc>,
    )

    private data class ChapterOwnerSnapshot(
        val aid: Int,
        val vid: Int,
        val volumeTitle: String,
        val chapterTitle: String,
    )

    data class LegacyReadSaveV1Record(
        val aid: Int,
        val vid: Int,
        val cid: Int,
        val lineId: Int,
        val wordId: Int,
    )

    data class LegacyReadSaveV0Record(
        val cid: Int,
        val pos: Int,
        val height: Int,
    )

    companion object {
        const val SETTINGS_FILE_NAME = "settings.wk8"
        const val CERT_FILE_NAME = "cert.wk8"
        const val NOTICE_FILE_NAME = "notice.wk8"
        const val BOOKSHELF_FILE_NAME = "bookshelf_local.wk8"
        const val READ_SAVES_V1_FILE_NAME = "read_saves_v1.wk8"
        const val READ_SAVES_V0_FILE_NAME = "read_saves.wk8"
        const val SEARCH_HISTORY_FILE_NAME = "search_history.wk8"
        const val INTRO_SUBFOLDER = "intro"
        const val NOVEL_SUBFOLDER = "novel"
        const val CHAPTER_WAL_BATCH_SIZE = 25

        private val SETTINGS_RECORD_DELIMITER = Regex("\\|\\|\\|\\|")
        private const val SETTINGS_FIELD_DELIMITER = "::::"
        private val DOUBLE_PIPE_DELIMITER = Regex("\\|\\|")

        private fun isPlaceholderNovelTitle(title: String, aid: Int): Boolean {
            val trimmed = title.trim()
            return trimmed == "AID #$aid" || trimmed == "AID $aid"
        }

        /**
         * Identifies a `reading_progress` row migrated from legacy V0 vertical-reader scroll
         * offsets (`read_saves.wk8`) that the user has not yet opened in v2's reader (since
         * `UnifiedReaderScreen.persistReadingProgress` always writes `legacyScrollPx = 0`).
         */
        internal fun isUntouchedV0Progress(progress: ReadingProgressEntity): Boolean {
            return progress.legacyScrollPx > 0 &&
                progress.paragraphIndex == 0 &&
                progress.charOffset == 0
        }

        /**
         * Best-effort intra-chapter permille estimate (`0..999`) for a migrated `read_saves_v1.wk8`
         * `(lineId, wordId)` anchor when the chapter text is already available locally.
         */
        internal fun estimateV1ChapterProgressPermille(
            rawChapterText: String?,
            lineId: Int,
        ): Int {
            if (rawChapterText.isNullOrBlank() || lineId <= 0) return 0
            val blockCount = runCatching {
                WenkuChapterParser.parse(rawChapterText).blocks.size
            }.getOrDefault(0)
            if (blockCount <= 1) return 0
            return ((lineId.toLong() * 1000L) / blockCount.toLong()).toInt().coerceIn(1, 999)
        }

        /**
         * Parses `settings.wk8` (`key::::value||||key2::::value2`).
         * Skips damaged records rather than failing the entire file (matching `SettingsStore.java`).
         */
        fun parseLegacySettingsMap(rawContent: String): Map<String, String> {
            if (rawContent.isBlank()) return emptyMap()
            val settings = LinkedHashMap<String, String>()
            for (record in rawContent.split(SETTINGS_RECORD_DELIMITER)) {
                val fields = record.split(SETTINGS_FIELD_DELIMITER)
                if (fields.size != 2) continue
                val key = fields[0].trim()
                val value = fields[1]
                if (key.isEmpty() || value.isEmpty()) continue
                settings[key] = value
            }
            return settings
        }

        /**
         * Parses `bookshelf_local.wk8` (`aid1||aid2||aid3`), deduplicating while preserving exact
         * shelf order and dropping individual corrupted tokens without aborting.
         */
        fun parseBookshelfAidList(rawContent: String): List<Int> {
            if (rawContent.isBlank()) return emptyList()
            val orderedUniqueAids = LinkedHashSet<Int>()
            for (token in rawContent.split(DOUBLE_PIPE_DELIMITER)) {
                val parsedAid = token.trim().toIntOrNull()
                if (parsedAid != null && parsedAid > 0) {
                    orderedUniqueAids.add(parsedAid)
                }
            }
            return orderedUniqueAids.toList()
        }

        /**
         * Parses `read_saves_v1.wk8` (`aid:vid:cid:lineId:wordId||...`).
         */
        fun parseReadSavesV1(rawContent: String): List<LegacyReadSaveV1Record> {
            if (rawContent.isBlank()) return emptyList()
            val results = ArrayList<LegacyReadSaveV1Record>()
            for (record in rawContent.split(DOUBLE_PIPE_DELIMITER)) {
                val parts = record.trim().split(":")
                if (parts.size != 5) continue
                val aid = parts[0].toIntOrNull() ?: continue
                val vid = parts[1].toIntOrNull() ?: continue
                val cid = parts[2].toIntOrNull() ?: continue
                val lineId = parts[3].toIntOrNull() ?: continue
                val wordId = parts[4].toIntOrNull() ?: continue
                if (aid > 0 && cid > 0) {
                    results.add(LegacyReadSaveV1Record(aid, vid, cid, lineId, wordId))
                }
            }
            return results
        }

        /**
         * Parses `read_saves.wk8` (`cid,,pos,,height||...`).
         */
        fun parseReadSavesV0(rawContent: String): List<LegacyReadSaveV0Record> {
            if (rawContent.isBlank()) return emptyList()
            val results = ArrayList<LegacyReadSaveV0Record>()
            for (record in rawContent.split(DOUBLE_PIPE_DELIMITER)) {
                val parts = record.trim().split(",,")
                if (parts.size != 3) continue
                val cid = parts[0].toIntOrNull() ?: continue
                val pos = parts[1].toIntOrNull() ?: continue
                val height = parts[2].toIntOrNull() ?: continue
                if (cid > 0) {
                    results.add(LegacyReadSaveV0Record(cid, pos, height))
                }
            }
            return results
        }

        /**
         * Parses `search_history.wk8` (`[0keyword][1author]...`), stripping `'0'` (`articlename`)
         * and `'1'` (`author`) prefixes and assigning descending timestamps so index 0 stays newest.
         */
        fun parseSearchHistoryEntries(
            rawHistory: String,
            baseTimestampMs: Long,
        ): List<SearchHistoryEntity> {
            if (rawHistory.isBlank()) return emptyList()
            val entries = ArrayList<SearchHistoryEntity>()
            val seenQueries = HashSet<String>()
            var cursor = 0
            var rankOffset = 0
            while (true) {
                val openBracket = rawHistory.indexOf('[', cursor)
                if (openBracket == -1) break
                val closeBracket = rawHistory.indexOf(']', openBracket + 1)
                if (closeBracket == -1) break

                val rawToken = rawHistory.substring(openBracket + 1, closeBracket)
                cursor = closeBracket + 1
                if (rawToken.isBlank()) continue

                val (searchType, cleanQuery) = when {
                    rawToken.startsWith('1') && rawToken.length > 1 -> {
                        SearchHistoryEntity.SEARCH_TYPE_AUTHOR to rawToken.substring(1).trim()
                    }
                    rawToken.startsWith('0') && rawToken.length > 1 -> {
                        SearchHistoryEntity.SEARCH_TYPE_ARTICLE_NAME to rawToken.substring(1).trim()
                    }
                    else -> {
                        SearchHistoryEntity.SEARCH_TYPE_ARTICLE_NAME to rawToken.trim()
                    }
                }

                if (cleanQuery.isNotEmpty() && seenQueries.add(cleanQuery)) {
                    entries.add(
                        SearchHistoryEntity(
                            query = cleanQuery,
                            searchType = searchType,
                            searchedAtMs = baseTimestampMs - rankOffset,
                        ),
                    )
                    rankOffset++
                }
            }
            return entries
        }

        private fun restoreLegacyUserSessionSafely(rawCert: String?): Boolean {
            if (rawCert.isNullOrBlank()) return false
            return try {
                // Never overwrite credentials if an active v2 user session is already loaded in memory.
                val existingUser = LightUserSession.getUsernameOrEmail().orEmpty()
                if (existingUser.isNotBlank()) return false
                LightUserSession.decAndSetUserFile(rawCert)
                true
            } catch (_: UnsupportedOperationException) {
                // Public CI `:api-stub` throws UnsupportedOperationException("stub") on LightUserSession.
                false
            } catch (_: Throwable) {
                false
            }
        }
    }
}
