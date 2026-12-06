package org.mewx.wenku8.data.migration

import android.content.Context
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import org.mewx.wenku8.data.local.preferences.UserPreferencesRepository
import org.mewx.wenku8.util.AnalyticsTracker
import org.mewx.wenku8.util.CrashReporter
import java.io.File

enum class LegacyManualImportSource {
    INTERNAL_STORAGE,
    EXTERNAL_SAF_TREE,
}

sealed interface LegacyManualImportOutcome {
    data class Completed(
        val source: LegacyManualImportSource,
        val report: LegacyMigrationReport,
    ) : LegacyManualImportOutcome

    data class InvalidPath(
        val source: LegacyManualImportSource,
    ) : LegacyManualImportOutcome

    data class Failed(
        val source: LegacyManualImportSource,
    ) : LegacyManualImportOutcome
}

/**
 * Application-scoped coordinator for `v1.x -> v2.x` internal storage migration, intelligent
 * incomplete-migration detection & non-destructive repair, and lifecycle-safe manual recovery
 * (both internal `filesDir/saves/` re-scan and external SAF folder import) (#256).
 *
 * Running all migration jobs on [applicationScope] (instead of a composable's
 * `rememberCoroutineScope()`) prevents `LeftCompositionCancellationException` when the user
 * navigates away while a large offline library is importing.
 */
class LegacyMigrationCoordinator(
    private val appContext: Context,
    private val applicationScope: CoroutineScope,
    private val migrator: LegacyV1StorageMigrator,
    private val userPreferencesRepository: UserPreferencesRepository,
    private val assetRootsProvider: () -> List<File>,
    private val customInternalSourceProvider: (() -> LegacyV1SaveSource?)? = null,
) {
    private val manualOperationMutex = Mutex()
    private val _progressFlow = MutableStateFlow<LegacyMigrationProgress?>(null)
    val progressFlow: StateFlow<LegacyMigrationProgress?> = _progressFlow.asStateFlow()

    private val _autoRecoveryNoticeFlow = MutableStateFlow<LegacyMigrationReport?>(null)
    val autoRecoveryNoticeFlow: StateFlow<LegacyMigrationReport?> = _autoRecoveryNoticeFlow.asStateFlow()

    private val _internalGapReportFlow = MutableStateFlow<LegacyMigrationGapReport?>(null)
    val internalGapReportFlow: StateFlow<LegacyMigrationGapReport?> = _internalGapReportFlow.asStateFlow()

    private val _manualImportOutcomeFlow = MutableStateFlow<LegacyManualImportOutcome?>(null)
    val manualImportOutcomeFlow: StateFlow<LegacyManualImportOutcome?> = _manualImportOutcomeFlow.asStateFlow()

    fun dismissAutoRecoveryNotice() {
        _autoRecoveryNoticeFlow.value = null
    }

    fun clearManualImportOutcome() {
        _manualImportOutcomeFlow.value = null
    }

    private fun buildInternalSaveSource(): LegacyV1SaveSource? {
        customInternalSourceProvider?.let { return it() }
        val roots = assetRootsProvider()
        val primaryRoot = roots.firstOrNull() ?: return null
        val fallbackRoot = roots.getOrNull(1)
        return InternalFileSaveSource(
            primaryInternalRoot = primaryRoot,
            fallbackExternalRoot = fallbackRoot,
        )
    }

    /**
     * Runs once at cold start on [applicationScope]:
     * 1. **`version < 2` (brand-new `v1 -> v2` upgrade or interrupted initial migration)**:
     *    Migrates settings -> account -> bookshelf/TOC -> reading progress -> search history ->
     *    offline chapters, stamping `CURRENT_V1_MIGRATION_VERSION` (`3`) strictly AFTER completion.
     * 2. **`version == 2` (upgrading from `v2.0.x ~ v2.2.2`)**:
     *    Intelligently detects whether the earlier migration was interrupted mid-flight or dropped
     *    non-bookshelf / V0 progress, executes a strictly non-destructive gap-filling repair pass,
     *    notifies the user if data was recovered, and stamps `3` strictly AFTER completion.
     * 3. **`version >= 3`**:
     *    Performs a `< 2 ms` progress-only fast check whenever legacy `read_saves*.wk8` files exist
     *    on disk, automatically healing newly-resolvable V0 progress (e.g., after cloud TOC sync)
     *    or post-backup restored files without touching v2 settings, bookshelf removals, or caches.
     */
    fun triggerAutomaticInternalMigrationIfNeeded() {
        applicationScope.launch {
            runAutomaticInternalMigrationCheck()
        }
    }

    internal suspend fun runAutomaticInternalMigrationCheck() {
        val prefs = userPreferencesRepository.preferencesFlow.first()
        val source = buildInternalSaveSource() ?: return

        if (prefs.legacyV1InternalMigrationVersion >= UserPreferencesRepository.CURRENT_V1_MIGRATION_VERSION) {
            if (!source.hasAnyLegacyProgressFiles()) return
            try {
                val fastGap = migrator.inspectMigrationGap(
                    source = source,
                    progressOnlyFastCheck = true,
                )
                if (fastGap.recoverableProgressCount > 0) {
                    val report = migrator.migrateFromSource(
                        source = source,
                        mode = LegacyMigrationMode.REPAIR_MERGE,
                        repairPlan = LegacyRepairPlan.progressOnly(),
                        onProgress = { progress -> _progressFlow.value = progress },
                    )
                    if (report.hasRecoveredUserVisibleData) {
                        _autoRecoveryNoticeFlow.value = report
                        AnalyticsTracker.logLegacyMigration(
                            source = "auto_internal_repair",
                            status = "completed",
                            novelsCount = report.migratedBookshelfNovelsCount,
                            chaptersCount = report.migratedChaptersCount,
                            progressCount = report.migratedReadingProgressCount,
                            restoredAccount = report.restoredAccountCredential,
                        )
                    }
                    _internalGapReportFlow.value = migrator.inspectMigrationGap(source)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (e: Throwable) {
                CrashReporter.recordException("LegacyMigrationCoordinator.postV3ProgressCheck", e)
            } finally {
                _progressFlow.value = null
            }
            return
        }

        if (!source.hasAnyLegacySaveData()) {
            // Fresh v2 install with zero legacy v1 files -> mark complete immediately.
            userPreferencesRepository.markLegacyV1MigrationCompleted(
                UserPreferencesRepository.CURRENT_V1_MIGRATION_VERSION,
            )
            return
        }

        val isUpgradeRepairFromV2 =
            prefs.legacyV1InternalMigrationVersion >= UserPreferencesRepository.INITIAL_V1_MIGRATION_VERSION
        val analyticsSource = if (isUpgradeRepairFromV2) "auto_internal_repair" else "auto_internal"

        try {
            if (!isUpgradeRepairFromV2) {
                val report = migrator.migrateFromSource(
                    source = source,
                    mode = LegacyMigrationMode.INITIAL_MIGRATION,
                    onProgress = { progress -> _progressFlow.value = progress },
                )
                userPreferencesRepository.markLegacyV1MigrationCompleted(
                    UserPreferencesRepository.CURRENT_V1_MIGRATION_VERSION,
                )
                if (report.hasAnyMigratedData) {
                    AnalyticsTracker.logLegacyMigration(
                        source = analyticsSource,
                        status = "completed",
                        novelsCount = report.migratedBookshelfNovelsCount,
                        chaptersCount = report.migratedChaptersCount,
                        progressCount = report.migratedReadingProgressCount,
                        restoredAccount = report.restoredAccountCredential,
                    )
                }
            } else {
                val gap = migrator.inspectMigrationGap(source)
                _internalGapReportFlow.value = gap
                if (gap.needsAutoRepair) {
                    val report = migrator.migrateFromSource(
                        source = source,
                        mode = LegacyMigrationMode.REPAIR_MERGE,
                        repairPlan = gap.toAutoRepairPlan(),
                        onProgress = { progress -> _progressFlow.value = progress },
                    )
                    if (report.hasRecoveredUserVisibleData) {
                        _autoRecoveryNoticeFlow.value = report
                    }
                    AnalyticsTracker.logLegacyMigration(
                        source = analyticsSource,
                        status = "completed",
                        novelsCount = report.migratedBookshelfNovelsCount,
                        chaptersCount = report.migratedChaptersCount,
                        progressCount = report.migratedReadingProgressCount,
                        restoredAccount = report.restoredAccountCredential,
                    )
                }
                userPreferencesRepository.markLegacyV1MigrationCompleted(
                    UserPreferencesRepository.CURRENT_V1_MIGRATION_VERSION,
                )
                _internalGapReportFlow.value = migrator.inspectMigrationGap(source)
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (e: Throwable) {
            // Deliberately do NOT stamp CURRENT_V1_MIGRATION_VERSION on error so next launch retries!
            CrashReporter.recordException("AppContainer.automaticInternalMigration", e)
            AnalyticsTracker.logLegacyMigration(
                source = analyticsSource,
                status = "failed",
            )
        } finally {
            _progressFlow.value = null
        }
    }

    /**
     * Refreshes the live internal-storage gap report displayed in `我的 → 存储、缓存清理与存档管理`.
     */
    fun refreshInternalGapReport() {
        applicationScope.launch {
            val source = buildInternalSaveSource() ?: return@launch
            runCatching {
                migrator.inspectMigrationGap(source)
            }.onSuccess { gap ->
                _internalGapReportFlow.value = gap
            }
        }
    }

    /**
     * User-initiated non-destructive recovery from app-private internal storage (`filesDir/saves/`)
     * and optional readable `/sdcard/wenku8/saves/`. Runs on [applicationScope] so navigating back
     * never cancels the migration mid-flight.
     */
    fun startManualInternalRecovery(): Job? {
        if (!manualOperationMutex.tryLock()) return null
        _manualImportOutcomeFlow.value = null
        val job = try {
            applicationScope.launch {
                val source = buildInternalSaveSource()
                if (source == null || !source.hasAnyLegacySaveData()) {
                    _manualImportOutcomeFlow.value = LegacyManualImportOutcome.InvalidPath(
                        source = LegacyManualImportSource.INTERNAL_STORAGE,
                    )
                    return@launch
                }
                try {
                    val report = migrator.migrateFromSource(
                        source = source,
                        mode = LegacyMigrationMode.MANUAL_IMPORT,
                        onProgress = { progress -> _progressFlow.value = progress },
                    )
                    userPreferencesRepository.markLegacyV1MigrationCompleted(
                        UserPreferencesRepository.CURRENT_V1_MIGRATION_VERSION,
                    )
                    _internalGapReportFlow.value = migrator.inspectMigrationGap(source)
                    _manualImportOutcomeFlow.value = LegacyManualImportOutcome.Completed(
                        source = LegacyManualImportSource.INTERNAL_STORAGE,
                        report = report,
                    )
                    AnalyticsTracker.logLegacyMigration(
                        source = "manual_internal",
                        status = "completed",
                        novelsCount = report.migratedBookshelfNovelsCount,
                        chaptersCount = report.migratedChaptersCount,
                        progressCount = report.migratedReadingProgressCount,
                        restoredAccount = report.restoredAccountCredential,
                    )
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (e: Throwable) {
                    CrashReporter.recordException("LegacyMigrationCoordinator.manualInternalRecovery", e)
                    AnalyticsTracker.logLegacyMigration(
                        source = "manual_internal",
                        status = "failed",
                    )
                    _manualImportOutcomeFlow.value = LegacyManualImportOutcome.Failed(
                        source = LegacyManualImportSource.INTERNAL_STORAGE,
                    )
                } finally {
                    _progressFlow.value = null
                }
            }
        } catch (t: Throwable) {
            manualOperationMutex.unlock()
            throw t
        }
        job.invokeOnCompletion { manualOperationMutex.unlock() }
        return job
    }

    /**
     * User-initiated non-destructive import from an external SAF directory (`ACTION_OPEN_DOCUMENT_TREE`).
     * Runs on [applicationScope] so pressing Back while importing never triggers
     * `LeftCompositionCancellationException`.
     */
    fun startManualSafImport(treeUri: Uri): Job? {
        if (!manualOperationMutex.tryLock()) return null
        _manualImportOutcomeFlow.value = null
        val job = try {
            applicationScope.launch {
                val treeRoot = DocumentFile.fromTreeUri(appContext, treeUri)
                AnalyticsTracker.logLegacyMigrationPathSelection(validPath = treeRoot != null)
                if (treeRoot == null) {
                    _manualImportOutcomeFlow.value = LegacyManualImportOutcome.InvalidPath(
                        source = LegacyManualImportSource.EXTERNAL_SAF_TREE,
                    )
                    return@launch
                }
                try {
                    val source = DocumentTreeSaveSource(
                        context = appContext,
                        treeRoot = treeRoot,
                        internalFilesDir = appContext.filesDir,
                    )
                    val report = migrator.migrateFromSource(
                        source = source,
                        mode = LegacyMigrationMode.MANUAL_IMPORT,
                        onProgress = { progress -> _progressFlow.value = progress },
                    )
                    _manualImportOutcomeFlow.value = LegacyManualImportOutcome.Completed(
                        source = LegacyManualImportSource.EXTERNAL_SAF_TREE,
                        report = report,
                    )
                    AnalyticsTracker.logLegacyMigration(
                        source = "manual_saf",
                        status = "completed",
                        novelsCount = report.migratedBookshelfNovelsCount,
                        chaptersCount = report.migratedChaptersCount,
                        progressCount = report.migratedReadingProgressCount,
                        restoredAccount = report.restoredAccountCredential,
                    )
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (e: Throwable) {
                    CrashReporter.recordException("ProfileSettings.importLegacySaf", e)
                    AnalyticsTracker.logLegacyMigration(
                        source = "manual_saf",
                        status = "failed",
                    )
                    _manualImportOutcomeFlow.value = LegacyManualImportOutcome.Failed(
                        source = LegacyManualImportSource.EXTERNAL_SAF_TREE,
                    )
                } finally {
                    _progressFlow.value = null
                }
            }
        } catch (t: Throwable) {
            manualOperationMutex.unlock()
            throw t
        }
        job.invokeOnCompletion { manualOperationMutex.unlock() }
        return job
    }
}
