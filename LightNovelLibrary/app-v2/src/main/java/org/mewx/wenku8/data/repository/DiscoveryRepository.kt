package org.mewx.wenku8.data.repository

import android.os.SystemClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.mewx.wenku8.api.Wenku8API
import org.mewx.wenku8.data.local.db.Wenku8Database
import org.mewx.wenku8.data.local.db.dao.SearchHistoryDao
import org.mewx.wenku8.data.local.db.entity.NovelEntity
import org.mewx.wenku8.data.remote.api.WenkuApiResult
import org.mewx.wenku8.data.remote.api.WenkuCatalogGateway
import org.mewx.wenku8.data.remote.parser.ParsedNovelFullMeta
import org.mewx.wenku8.data.remote.parser.ParsedNovelListItem
import org.mewx.wenku8.domain.model.DiscoveryFeedErrorKind
import org.mewx.wenku8.domain.model.DiscoveryNovelCardItem
import org.mewx.wenku8.domain.model.FeedScrollPosition
import org.mewx.wenku8.domain.model.LatestFeedCategory
import org.mewx.wenku8.domain.model.OnlineSearchExecutionState
import org.mewx.wenku8.domain.model.PaginatedNovelFeedState
import org.mewx.wenku8.domain.model.RankingMetric
import org.mewx.wenku8.domain.model.RankingPeriod
import org.mewx.wenku8.domain.model.UnifiedSearchMode
import org.mewx.wenku8.domain.model.isPlaceholderAidTitle
import org.mewx.wenku8.ui.navigation.Wenku8DeepLinks
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.coroutineContext

/**
 * Coordinates Discovery feeds (`最新` & `排行`), completeness-monotonic card metadata caching,
 * instant `< 1ms` local Room bookshelf filtering, Room search history, and the **auto-queued `5s`
 * online search cooldown**.
 */
class DiscoveryRepository(
    private val database: Wenku8Database,
    private val apiClient: WenkuCatalogGateway,
    private val monotonicClockMillis: () -> Long = { SystemClock.elapsedRealtime() },
) {

    companion object {
        const val ONLINE_SEARCH_COOLDOWN_MILLIS: Long = 5_000L
        const val COOLDOWN_TICK_INTERVAL_MILLIS: Long = 100L
        const val MAX_SEARCH_HISTORY_ITEMS: Int = SearchHistoryDao.DEFAULT_MAX_HISTORY_ITEMS
        private const val SEARCH_HYDRATION_CONCURRENCY: Int = 4
        private const val INITIAL_HYDRATION_BATCH_SIZE: Int = 12
        private val TAG_SPLITTER = Regex("[\\s,/]+")

        fun parseDirectAidOrNull(rawQuery: String): Int? {
            val normalized = rawQuery.trim()
                .removePrefix("#")
                .removePrefix("aid")
                .removePrefix("AID")
                .trim()
            return normalized.toIntOrNull()?.takeIf { it > 0 }
                ?: Wenku8DeepLinks.parseShareBookTextAid(rawQuery)
        }
    }

    private val feedStates = ConcurrentHashMap<Wenku8API.NovelSortedBy, MutableStateFlow<PaginatedNovelFeedState>>()
    private val feedLoadMutexes = ConcurrentHashMap<Wenku8API.NovelSortedBy, Mutex>()
    private val feedScrollPositions = ConcurrentHashMap<Wenku8API.NovelSortedBy, FeedScrollPosition>()

    @Volatile
    var activeLatestCategory: LatestFeedCategory = LatestFeedCategory.RECENT_UPDATES

    @Volatile
    var activeRankingMetric: RankingMetric = RankingMetric.VISITS

    @Volatile
    var activeRankingPeriod: RankingPeriod = RankingPeriod.WEEK

    private data class CardCacheKey(
        val aid: Int,
        val appLanguage: Wenku8API.AppLanguage,
    )

    private enum class HydrationFailureKind {
        RETRYABLE,
        TERMINAL,
    }

    /**
     * Process-wide language-scoped completeness-monotonic novel summary cache.
     *
     * Merges incoming fields with any previously cached record so a sparser endpoint (such as
     * `do=bookinfo` which omits `Tags`) never wipes out tags or synopsis already fetched from
     * `novellist` or Room.
     */
    private val cardCache = ConcurrentHashMap<CardCacheKey, DiscoveryNovelCardItem>()

    private val searchMutex = Mutex()
    private var lastOnlineSearchTimestampMillis: Long? = null
    private var activeSearchJob: Job? = null
    private val _onlineSearchState = MutableStateFlow(OnlineSearchExecutionState())
    val onlineSearchState: StateFlow<OnlineSearchExecutionState> = _onlineSearchState.asStateFlow()

    private val hydrationLock = Any()
    private var nextSearchSessionId: Long = 0L
    private var activeHydrationSessionId: Long = 0L
    private val pendingHydrationAids = ArrayDeque<Int>()
    private val inFlightHydrationAids = HashSet<Int>()
    private val completedOrTerminalAids = HashSet<Int>()
    private val retryableFailedAids = HashSet<Int>()
    private val activeHydrationWorkers = ArrayList<Job>()

    fun observeFeedState(sortedBy: Wenku8API.NovelSortedBy): StateFlow<PaginatedNovelFeedState> {
        return getOrCreateFeedFlow(sortedBy).asStateFlow()
    }

    fun getFeedScrollPosition(sortedBy: Wenku8API.NovelSortedBy): FeedScrollPosition {
        return feedScrollPositions[sortedBy] ?: FeedScrollPosition()
    }

    fun updateFeedScrollPosition(
        sortedBy: Wenku8API.NovelSortedBy,
        firstVisibleItemIndex: Int,
        firstVisibleItemScrollOffset: Int,
    ) {
        feedScrollPositions[sortedBy] = FeedScrollPosition(
            firstVisibleItemIndex = firstVisibleItemIndex.coerceAtLeast(0),
            firstVisibleItemScrollOffset = firstVisibleItemScrollOffset.coerceAtLeast(0),
        )
    }

    /**
     * Loads page 1 if the feed has not loaded yet, or resets & reloads page 1 when [forceRefresh]
     * is true. Concurrent duplicate calls for the same [sortedBy] are coalesced safely.
     */
    suspend fun loadInitialOrRefreshFeed(
        sortedBy: Wenku8API.NovelSortedBy,
        appLanguage: Wenku8API.AppLanguage,
        forceRefresh: Boolean = false,
    ) {
        val stateFlow = getOrCreateFeedFlow(sortedBy)
        val mutex = feedLoadMutexes.getOrPut(sortedBy) { Mutex() }

        mutex.withLock {
            val snapshot = stateFlow.value
            if (!forceRefresh && snapshot.items.isNotEmpty()) {
                return
            }

            stateFlow.update { current ->
                if (current.items.isEmpty()) {
                    current.copy(
                        isInitialLoading = true,
                        isRefreshing = false,
                        isAppendingNextPage = false,
                        errorKind = null,
                        errorServerCode = null,
                    )
                } else {
                    current.copy(
                        isInitialLoading = false,
                        isRefreshing = true,
                        isAppendingNextPage = false,
                        errorKind = null,
                        errorServerCode = null,
                    )
                }
            }

            val bookshelfAidSet = database.novelDao().getBookshelfNovelIds().toHashSet()

            when (val response = apiClient.fetchNovelListPage(sortedBy, pageNumber = 1, appLanguage = appLanguage)) {
                is WenkuApiResult.Success -> {
                    val cachedFullIntros = loadCachedFullIntroMap(response.data.items.map { it.aid })
                    val mappedItems = response.data.items.map { parsed ->
                        mergeAndCacheParsedItem(
                            parsed = parsed,
                            appLanguage = appLanguage,
                            inBookshelf = bookshelfAidSet.contains(parsed.aid),
                            cachedFullIntro = cachedFullIntros[parsed.aid],
                        )
                    }
                    if (forceRefresh) {
                        feedScrollPositions[sortedBy] = FeedScrollPosition(0, 0)
                    }
                    stateFlow.update { current ->
                        current.copy(
                            items = mappedItems,
                            loadedPage = 1,
                            totalPages = response.data.totalPages.coerceAtLeast(if (mappedItems.isNotEmpty()) 1 else 0),
                            isInitialLoading = false,
                            isRefreshing = false,
                            isAppendingNextPage = false,
                            errorKind = null,
                            errorServerCode = null,
                        )
                    }
                }
                else -> {
                    val (errorKind, serverCode) = response.toFeedError()
                    stateFlow.update { current ->
                        current.copy(
                            isInitialLoading = false,
                            isRefreshing = false,
                            isAppendingNextPage = false,
                            errorKind = errorKind,
                            errorServerCode = serverCode,
                        )
                    }
                }
            }
        }
    }

    /**
     * Appends `loadedPage + 1` to [sortedBy]. If the network fails, existing items and [loadedPage]
     * remain untouched so the user never loses scroll context or skips a page on retry.
     */
    suspend fun loadNextFeedPage(
        sortedBy: Wenku8API.NovelSortedBy,
        appLanguage: Wenku8API.AppLanguage,
    ) {
        val stateFlow = getOrCreateFeedFlow(sortedBy)
        val mutex = feedLoadMutexes.getOrPut(sortedBy) { Mutex() }

        mutex.withLock {
            val snapshot = stateFlow.value
            if (!snapshot.canLoadMorePages) {
                return
            }
            val targetPage = snapshot.loadedPage + 1

            stateFlow.update {
                it.copy(
                    isAppendingNextPage = true,
                    errorKind = null,
                    errorServerCode = null,
                )
            }

            val bookshelfAidSet = database.novelDao().getBookshelfNovelIds().toHashSet()

            when (val response = apiClient.fetchNovelListPage(sortedBy, pageNumber = targetPage, appLanguage = appLanguage)) {
                is WenkuApiResult.Success -> {
                    val cachedFullIntros = loadCachedFullIntroMap(response.data.items.map { it.aid })
                    val incomingCards = response.data.items.map { parsed ->
                        mergeAndCacheParsedItem(
                            parsed = parsed,
                            appLanguage = appLanguage,
                            inBookshelf = bookshelfAidSet.contains(parsed.aid),
                            cachedFullIntro = cachedFullIntros[parsed.aid],
                        )
                    }
                    stateFlow.update { current ->
                        val mergedByAid = LinkedHashMap<Int, DiscoveryNovelCardItem>(
                            current.items.size + incomingCards.size,
                        )
                        for (existing in current.items) {
                            mergedByAid[existing.aid] = existing
                        }
                        for (incoming in incomingCards) {
                            mergedByAid[incoming.aid] = incoming
                        }
                        current.copy(
                            items = mergedByAid.values.toList(),
                            loadedPage = targetPage,
                            totalPages = maxOf(current.totalPages, response.data.totalPages),
                            isAppendingNextPage = false,
                            errorKind = null,
                            errorServerCode = null,
                        )
                    }
                }
                else -> {
                    val (errorKind, serverCode) = response.toFeedError()
                    stateFlow.update { current ->
                        current.copy(
                            isAppendingNextPage = false,
                            errorKind = errorKind,
                            errorServerCode = serverCode,
                        )
                    }
                }
            }
        }
    }

    @Volatile
    private var cachedLocalShelfQuery: String = ""

    @Volatile
    private var cachedLocalShelfMatches: List<DiscoveryNovelCardItem> = emptyList()

    fun latestLocalShelfMatchesFor(rawQuery: String): List<DiscoveryNovelCardItem> {
        val trimmed = rawQuery.trim()
        if (trimmed.isEmpty()) return emptyList()
        return if (trimmed == cachedLocalShelfQuery) cachedLocalShelfMatches else emptyList()
    }

    /**
     * Instant `< 1ms` local Room bookshelf search (`0ms` network, immune to server cooldown).
     */
    suspend fun filterLocalLibraryInstant(rawQuery: String): List<DiscoveryNovelCardItem> {
        val trimmed = rawQuery.trim()
        if (trimmed.isEmpty()) {
            cachedLocalShelfQuery = ""
            cachedLocalShelfMatches = emptyList()
            return emptyList()
        }
        val directAidCandidate = parseDirectAidOrNull(trimmed)?.toString() ?: trimmed
        val matches = database.novelDao().observeLocalBookshelfMatches(trimmed).first()
        val aidMatches = if (directAidCandidate != trimmed) {
            database.novelDao().observeLocalBookshelfMatches(directAidCandidate).first()
        } else {
            emptyList()
        }
        val resolved = (matches + aidMatches)
            .distinctBy { it.aid }
            .map { entity -> entity.toCardItem() }
        cachedLocalShelfQuery = trimmed
        cachedLocalShelfMatches = resolved
        return resolved
    }

    fun observeSearchHistory(): Flow<List<String>> {
        return database.searchHistoryDao()
            .observeRecentHistory(limit = MAX_SEARCH_HISTORY_ITEMS)
            .map { entries -> entries.map { it.query } }
    }

    suspend fun recordSearchHistory(
        query: String,
        mode: UnifiedSearchMode = UnifiedSearchMode.NOVEL_TITLE,
    ) {
        database.searchHistoryDao().recordSearchAndTrim(
            query = query,
            searchType = mode.name,
            searchedAtMs = monotonicClockMillis().coerceAtLeast(1L),
            maxEntries = MAX_SEARCH_HISTORY_ITEMS,
        )
    }

    suspend fun deleteSearchHistoryItem(query: String) {
        database.searchHistoryDao().deleteHistoryEntry(query)
    }

    suspend fun clearAllSearchHistory() {
        database.searchHistoryDao().clearAllHistory()
    }

    /**
     * Submits an online search inside [scope], automatically enforcing Wenku8's `5s` server search
     * cooldown via a superseding single-slot countdown queue:
     *
     * - If `mode == DIRECT_AID`, fetches `do=meta` directly with **zero `5s` search cooldown**.
     * - For `NOVEL_TITLE` / `AUTHOR_NAME`, if `< 5,000ms` has elapsed since the previous
     *   `action=search` network call, cancels any earlier queued query, publishes live
     *   `remainingCooldownMillis` ticks (`100ms` cadence), and executes automatically once the
     *   window clears.
     */
    fun submitOnlineSearch(
        scope: CoroutineScope,
        rawQuery: String,
        mode: UnifiedSearchMode,
        appLanguage: Wenku8API.AppLanguage,
    ) {
        val trimmedQuery = rawQuery.trim()
        if (trimmedQuery.isEmpty()) return

        activeSearchJob?.cancel()
        activeSearchJob = scope.launch {
            recordSearchHistory(trimmedQuery, mode)

            val resolvedAid = parseDirectAidOrNull(trimmedQuery)
            if (mode == UnifiedSearchMode.DIRECT_AID && resolvedAid != null) {
                executeDirectAidLookup(trimmedQuery, resolvedAid, appLanguage)
                return@launch
            }

            val onlineField = mode.toOnlineSearchFieldOrNull() ?: return@launch

            // Wait out any remaining 5s server cooldown while emitting live countdown updates.
            while (true) {
                val remaining = computeRemainingCooldownMillis()
                if (remaining <= 0L) break
                _onlineSearchState.update {
                    OnlineSearchExecutionState(
                        submittedQuery = trimmedQuery,
                        mode = mode,
                        isQueuedForCooldown = true,
                        remainingCooldownMillis = remaining,
                        totalCooldownMillis = ONLINE_SEARCH_COOLDOWN_MILLIS,
                        isSearchingOnline = false,
                        results = it.results,
                        hasCompletedSearch = false,
                        searchSessionId = it.searchSessionId,
                    )
                }
                delay(minOf(COOLDOWN_TICK_INTERVAL_MILLIS, remaining))
            }

            // Stamp cooldown start right as the network request is dispatched.
            searchMutex.withLock {
                lastOnlineSearchTimestampMillis = monotonicClockMillis()
            }

            val sessionId = invalidateHydrationSession()
            _onlineSearchState.value = OnlineSearchExecutionState(
                submittedQuery = trimmedQuery,
                mode = mode,
                isQueuedForCooldown = false,
                remainingCooldownMillis = 0L,
                totalCooldownMillis = ONLINE_SEARCH_COOLDOWN_MILLIS,
                isSearchingOnline = true,
                searchSessionId = sessionId,
            )

            when (val aidListResponse = apiClient.searchNovelsByField(trimmedQuery, onlineField, appLanguage)) {
                is WenkuApiResult.Success -> {
                    val aids = aidListResponse.data
                    if (aids.isEmpty()) {
                        _onlineSearchState.value = OnlineSearchExecutionState(
                            submittedQuery = trimmedQuery,
                            mode = mode,
                            hasCompletedSearch = true,
                            results = emptyList(),
                            searchSessionId = sessionId,
                        )
                        return@launch
                    }

                    val localNovelMap = database.novelDao().getNovelsByAids(aids).associateBy { it.aid }

                    // Immediately render Room/memory cached metadata or clean loading cards, then
                    // hydrate incrementally (initial screenful immediately + viewport-driven on scroll).
                    val initialCards = aids.map { aid ->
                        val localNovel = localNovelMap[aid]
                        val inBookshelf = localNovel?.inBookshelf == true
                        val cacheKey = CardCacheKey(aid = aid, appLanguage = appLanguage)
                        val memoryCached = cardCache[cacheKey]?.takeUnless { it.hasPlaceholderTitle }
                        val usableLocalNovel = localNovel?.takeIf { entity ->
                            !isPlaceholderAidTitle(entity.title, aid) &&
                                (entity.inBookshelf || entity.contentLang.isBlank() || entity.contentLang == appLanguage.name)
                        }

                        when {
                            usableLocalNovel != null -> {
                                val merged = mergeCardsMonotonically(
                                    existing = memoryCached,
                                    incoming = usableLocalNovel.toCardItem(),
                                )
                                if (usableLocalNovel.contentLang.isBlank() || usableLocalNovel.contentLang == appLanguage.name) {
                                    cardCache[cacheKey] = merged
                                }
                                merged
                            }
                            memoryCached != null -> {
                                memoryCached.copy(
                                    inLocalBookshelf = inBookshelf,
                                    isHydratingMetadata = false,
                                    metadataHydrationFailed = false,
                                )
                            }
                            else -> {
                                DiscoveryNovelCardItem(
                                    aid = aid,
                                    title = "AID #$aid",
                                    author = "",
                                    bookStatus = "",
                                    lastUpdate = "",
                                    tags = emptyList(),
                                    introShort = "",
                                    coverUrl = apiClient.resolveCoverUrl(aid),
                                    inLocalBookshelf = inBookshelf,
                                    isHydratingMetadata = true,
                                    metadataHydrationFailed = false,
                                )
                            }
                        }
                    }

                    synchronized(hydrationLock) {
                        if (sessionId == activeHydrationSessionId) {
                            for (card in initialCards) {
                                if (!card.isHydratingMetadata && !card.metadataHydrationFailed) {
                                    completedOrTerminalAids.add(card.aid)
                                }
                            }
                        }
                    }

                    _onlineSearchState.value = OnlineSearchExecutionState(
                        submittedQuery = trimmedQuery,
                        mode = mode,
                        isSearchingOnline = false,
                        hasCompletedSearch = true,
                        results = initialCards,
                        searchSessionId = sessionId,
                    )

                    val initialBatchAids = initialCards
                        .asSequence()
                        .filter { it.isHydratingMetadata }
                        .map { it.aid }
                        .take(INITIAL_HYDRATION_BATCH_SIZE)
                        .toList()
                    if (initialBatchAids.isNotEmpty()) {
                        requestSearchResultsHydration(
                            scope = scope,
                            sessionId = sessionId,
                            prioritizedAids = initialBatchAids,
                            appLanguage = appLanguage,
                        )
                    }
                }
                else -> {
                    val (errorKind, serverCode) = aidListResponse.toFeedError()
                    _onlineSearchState.value = OnlineSearchExecutionState(
                        submittedQuery = trimmedQuery,
                        mode = mode,
                        isSearchingOnline = false,
                        hasCompletedSearch = true,
                        errorKind = errorKind,
                        errorServerCode = serverCode,
                        searchSessionId = sessionId,
                    )
                }
            }
        }
    }

    /**
     * Schedules viewport-prioritized `do=bookinfo` metadata hydration for unhydrated cards in the
     * active online search session.
     *
     * Replaces any not-yet-started pending queue with [prioritizedAids] (visible items first,
     * followed by lookahead/lookbehind) while preserving in-flight requests and capping concurrency
     * at [SEARCH_HYDRATION_CONCURRENCY]. Fast flings therefore never stall behind off-screen items
     * that already scrolled past.
     */
    fun requestSearchResultsHydration(
        scope: CoroutineScope,
        sessionId: Long,
        prioritizedAids: List<Int>,
        appLanguage: Wenku8API.AppLanguage,
        retryableAidsToRetry: Set<Int> = emptySet(),
    ) {
        if (sessionId <= 0L || prioritizedAids.isEmpty()) return

        val aidsResetToHydrating = HashSet<Int>()
        val spawnedJobs = ArrayList<Job>()

        synchronized(hydrationLock) {
            if (sessionId != activeHydrationSessionId) return

            for (aid in retryableAidsToRetry) {
                if (retryableFailedAids.remove(aid) && aid !in completedOrTerminalAids) {
                    aidsResetToHydrating.add(aid)
                }
            }

            val seen = HashSet<Int>(prioritizedAids.size)
            val nextQueue = ArrayDeque<Int>(prioritizedAids.size)
            for (aid in prioritizedAids) {
                if (aid <= 0 || !seen.add(aid)) continue
                if (aid in inFlightHydrationAids) continue
                if (aid in completedOrTerminalAids) continue
                if (aid in retryableFailedAids) continue
                nextQueue.addLast(aid)
            }

            pendingHydrationAids.clear()
            pendingHydrationAids.addAll(nextQueue)

            activeHydrationWorkers.removeAll { it.isCompleted }
            val desiredWorkers = minOf(
                SEARCH_HYDRATION_CONCURRENCY,
                inFlightHydrationAids.size + pendingHydrationAids.size,
            )
            val workersToSpawn = (desiredWorkers - activeHydrationWorkers.size).coerceAtLeast(0)
            repeat(workersToSpawn) {
                val worker = scope.launch(start = CoroutineStart.LAZY) {
                    runSearchHydrationWorker(
                        sessionId = sessionId,
                        appLanguage = appLanguage,
                    )
                }
                activeHydrationWorkers.add(worker)
                spawnedJobs.add(worker)
            }
        }

        if (aidsResetToHydrating.isNotEmpty()) {
            markSearchCardsHydrating(sessionId = sessionId, aids = aidsResetToHydrating)
        }
        spawnedJobs.forEach { it.start() }
    }

    /**
     * Manually retries hydration for a single failed search result card, placing [aid] at the front
     * of the active session's hydration queue (including cards previously marked as terminal).
     */
    fun retrySearchCardHydration(
        scope: CoroutineScope,
        sessionId: Long,
        aid: Int,
        appLanguage: Wenku8API.AppLanguage,
    ) {
        if (sessionId <= 0L || aid <= 0) return

        var shouldMarkHydrating = false
        val spawnedJobs = ArrayList<Job>()

        synchronized(hydrationLock) {
            if (sessionId != activeHydrationSessionId) return
            if (aid in inFlightHydrationAids) return

            retryableFailedAids.remove(aid)
            completedOrTerminalAids.remove(aid)
            pendingHydrationAids.remove(aid)
            pendingHydrationAids.addFirst(aid)
            shouldMarkHydrating = true

            activeHydrationWorkers.removeAll { it.isCompleted }
            val desiredWorkers = minOf(
                SEARCH_HYDRATION_CONCURRENCY,
                inFlightHydrationAids.size + pendingHydrationAids.size,
            )
            val workersToSpawn = (desiredWorkers - activeHydrationWorkers.size).coerceAtLeast(0)
            repeat(workersToSpawn) {
                val worker = scope.launch(start = CoroutineStart.LAZY) {
                    runSearchHydrationWorker(
                        sessionId = sessionId,
                        appLanguage = appLanguage,
                    )
                }
                activeHydrationWorkers.add(worker)
                spawnedJobs.add(worker)
            }
        }

        if (shouldMarkHydrating) {
            markSearchCardsHydrating(sessionId = sessionId, aids = setOf(aid))
        }
        spawnedJobs.forEach { it.start() }
    }

    fun cancelPendingOnlineSearch() {
        activeSearchJob?.cancel()
        activeSearchJob = null
        _onlineSearchState.update {
            it.copy(
                isQueuedForCooldown = false,
                remainingCooldownMillis = 0L,
                isSearchingOnline = false,
            )
        }
    }

    fun resetOnlineSearchSession() {
        activeSearchJob?.cancel()
        activeSearchJob = null
        invalidateHydrationSession()
        cachedLocalShelfQuery = ""
        cachedLocalShelfMatches = emptyList()
        _onlineSearchState.value = OnlineSearchExecutionState()
    }

    private suspend fun executeDirectAidLookup(
        submittedQuery: String,
        aid: Int,
        appLanguage: Wenku8API.AppLanguage,
    ) {
        val sessionId = invalidateHydrationSession()
        _onlineSearchState.value = OnlineSearchExecutionState(
            submittedQuery = submittedQuery,
            mode = UnifiedSearchMode.DIRECT_AID,
            isSearchingOnline = true,
            searchSessionId = sessionId,
        )

        val localNovel = database.novelDao().getNovelByAid(aid)
        when (val metaResult = apiClient.fetchNovelFullMeta(aid, appLanguage)) {
            is WenkuApiResult.Success -> {
                val card = metaResult.data.toCardItem(
                    inBookshelf = localNovel?.inBookshelf ?: false,
                    cachedFullIntro = localNovel?.fullIntro,
                )
                val cacheKey = CardCacheKey(aid = aid, appLanguage = appLanguage)
                val merged = mergeCardsMonotonically(cardCache[cacheKey], card)
                cardCache[cacheKey] = merged
                _onlineSearchState.value = OnlineSearchExecutionState(
                    submittedQuery = submittedQuery,
                    mode = UnifiedSearchMode.DIRECT_AID,
                    hasCompletedSearch = true,
                    results = listOf(merged),
                    searchSessionId = sessionId,
                )
            }
            else -> {
                if (localNovel != null && !isPlaceholderAidTitle(localNovel.title, aid)) {
                    _onlineSearchState.value = OnlineSearchExecutionState(
                        submittedQuery = submittedQuery,
                        mode = UnifiedSearchMode.DIRECT_AID,
                        hasCompletedSearch = true,
                        results = listOf(localNovel.toCardItem()),
                        searchSessionId = sessionId,
                    )
                } else {
                    val (errorKind, serverCode) = metaResult.toFeedError()
                    _onlineSearchState.value = OnlineSearchExecutionState(
                        submittedQuery = submittedQuery,
                        mode = UnifiedSearchMode.DIRECT_AID,
                        hasCompletedSearch = true,
                        errorKind = errorKind,
                        errorServerCode = serverCode,
                        searchSessionId = sessionId,
                    )
                }
            }
        }
    }

    private fun invalidateHydrationSession(): Long {
        val jobsToCancel: List<Job>
        val newSessionId: Long
        synchronized(hydrationLock) {
            nextSearchSessionId += 1L
            activeHydrationSessionId = nextSearchSessionId
            newSessionId = activeHydrationSessionId
            pendingHydrationAids.clear()
            inFlightHydrationAids.clear()
            completedOrTerminalAids.clear()
            retryableFailedAids.clear()
            jobsToCancel = activeHydrationWorkers.toList()
            activeHydrationWorkers.clear()
        }
        jobsToCancel.forEach { it.cancel() }
        return newSessionId
    }

    private fun dequeueNextPendingAid(
        sessionId: Long,
        workerJob: Job?,
    ): Int? {
        synchronized(hydrationLock) {
            if (sessionId != activeHydrationSessionId || pendingHydrationAids.isEmpty()) {
                if (workerJob != null) {
                    activeHydrationWorkers.remove(workerJob)
                }
                return null
            }
            val aid = pendingHydrationAids.removeFirst()
            inFlightHydrationAids.add(aid)
            return aid
        }
    }

    private suspend fun runSearchHydrationWorker(
        sessionId: Long,
        appLanguage: Wenku8API.AppLanguage,
    ) {
        val workerJob = coroutineContext[Job]
        try {
            while (true) {
                val aid = dequeueNextPendingAid(sessionId = sessionId, workerJob = workerJob) ?: return
                var resolvedCard: DiscoveryNovelCardItem? = null
                var failureKind: HydrationFailureKind? = null
                try {
                    val cacheKey = CardCacheKey(aid = aid, appLanguage = appLanguage)
                    val cached = cardCache[cacheKey]?.takeUnless { it.hasPlaceholderTitle }
                    val localNovel = database.novelDao().getNovelByAid(aid)
                    val inBookshelf = localNovel?.inBookshelf == true
                    val usableLocalNovel = localNovel?.takeIf { entity ->
                        !isPlaceholderAidTitle(entity.title, aid) &&
                            (entity.inBookshelf || entity.contentLang.isBlank() || entity.contentLang == appLanguage.name)
                    }

                    resolvedCard = when {
                        usableLocalNovel != null -> {
                            val merged = mergeCardsMonotonically(
                                existing = cached,
                                incoming = usableLocalNovel.toCardItem(),
                            )
                            if (usableLocalNovel.contentLang.isBlank() || usableLocalNovel.contentLang == appLanguage.name) {
                                cardCache[cacheKey] = merged
                            }
                            merged
                        }
                        cached != null -> {
                            cached.copy(
                                inLocalBookshelf = inBookshelf,
                                isHydratingMetadata = false,
                                metadataHydrationFailed = false,
                            )
                        }
                        else -> {
                            when (val response = apiClient.fetchNovelShortInfo(aid, appLanguage)) {
                                is WenkuApiResult.Success -> {
                                    mergeAndCacheParsedItem(
                                        parsed = response.data,
                                        appLanguage = appLanguage,
                                        inBookshelf = inBookshelf,
                                        cachedFullIntro = localNovel?.fullIntro?.takeIf { it.isNotBlank() },
                                    )
                                }
                                is WenkuApiResult.ParseError,
                                WenkuApiResult.EmptyResponse,
                                -> {
                                    failureKind = HydrationFailureKind.TERMINAL
                                    null
                                }
                                WenkuApiResult.ApiNotConfigured,
                                is WenkuApiResult.UpgradeRequired,
                                WenkuApiResult.AuthRejected,
                                is WenkuApiResult.NetworkError,
                                is WenkuApiResult.ServerErrorCode,
                                -> {
                                    failureKind = HydrationFailureKind.RETRYABLE
                                    null
                                }
                            }
                        }
                    }
                } finally {
                    finishAidHydration(
                        sessionId = sessionId,
                        aid = aid,
                        resolvedCard = resolvedCard,
                        failureKind = failureKind,
                    )
                }
            }
        } finally {
            if (workerJob != null) {
                synchronized(hydrationLock) {
                    activeHydrationWorkers.remove(workerJob)
                }
            }
        }
    }

    private fun finishAidHydration(
        sessionId: Long,
        aid: Int,
        resolvedCard: DiscoveryNovelCardItem?,
        failureKind: HydrationFailureKind?,
    ) {
        val shouldUpdateState = synchronized(hydrationLock) {
            if (sessionId != activeHydrationSessionId) {
                return
            }
            inFlightHydrationAids.remove(aid)
            when {
                resolvedCard != null -> {
                    retryableFailedAids.remove(aid)
                    completedOrTerminalAids.add(aid)
                    true
                }
                failureKind == HydrationFailureKind.TERMINAL -> {
                    retryableFailedAids.remove(aid)
                    completedOrTerminalAids.add(aid)
                    true
                }
                failureKind == HydrationFailureKind.RETRYABLE -> {
                    retryableFailedAids.add(aid)
                    true
                }
                else -> {
                    // Coroutine cancelled before completion (e.g. navigating to NovelDetailScreen):
                    // leave the card as hydrating so returning resumes hydration cleanly.
                    false
                }
            }
        }

        if (!shouldUpdateState) return

        _onlineSearchState.update { current ->
            if (current.searchSessionId != sessionId) {
                current
            } else {
                var changed = false
                val updatedResults = current.results.map { existing ->
                    if (existing.aid != aid) {
                        existing
                    } else if (resolvedCard != null) {
                        changed = true
                        resolvedCard
                    } else {
                        changed = true
                        existing.copy(
                            isHydratingMetadata = false,
                            metadataHydrationFailed = true,
                        )
                    }
                }
                if (changed) current.copy(results = updatedResults) else current
            }
        }
    }

    private fun markSearchCardsHydrating(
        sessionId: Long,
        aids: Set<Int>,
    ) {
        if (aids.isEmpty()) return
        _onlineSearchState.update { current ->
            if (current.searchSessionId != sessionId) {
                current
            } else {
                var changed = false
                val updatedResults = current.results.map { existing ->
                    if (existing.aid in aids && (!existing.isHydratingMetadata || existing.metadataHydrationFailed)) {
                        changed = true
                        existing.copy(
                            isHydratingMetadata = true,
                            metadataHydrationFailed = false,
                        )
                    } else {
                        existing
                    }
                }
                if (changed) current.copy(results = updatedResults) else current
            }
        }
    }

    private suspend fun computeRemainingCooldownMillis(): Long {
        return searchMutex.withLock {
            val lastTimestamp = lastOnlineSearchTimestampMillis ?: return@withLock 0L
            val elapsed = (monotonicClockMillis() - lastTimestamp).coerceAtLeast(0L)
            (ONLINE_SEARCH_COOLDOWN_MILLIS - elapsed).coerceAtLeast(0L)
        }
    }

    private fun getOrCreateFeedFlow(
        sortedBy: Wenku8API.NovelSortedBy,
    ): MutableStateFlow<PaginatedNovelFeedState> {
        return feedStates.getOrPut(sortedBy) {
            MutableStateFlow(PaginatedNovelFeedState(sortedBy = sortedBy))
        }
    }

    private suspend fun loadCachedFullIntroMap(aids: List<Int>): Map<Int, String> {
        val distinctAids = aids.filter { it > 0 }.distinct()
        if (distinctAids.isEmpty()) return emptyMap()
        return database.novelDao()
            .getCachedFullIntrosByAids(distinctAids)
            .associate { it.aid to it.fullIntro }
    }

    private fun mergeAndCacheParsedItem(
        parsed: ParsedNovelListItem,
        appLanguage: Wenku8API.AppLanguage,
        inBookshelf: Boolean,
        cachedFullIntro: String? = null,
    ): DiscoveryNovelCardItem {
        val (resolvedIntro, isTruncatedPreview) = org.mewx.wenku8.domain.model.resolvePreferredCardIntro(
            fullIntro = cachedFullIntro,
            introShort = parsed.introShort,
        )
        val incoming = DiscoveryNovelCardItem(
            aid = parsed.aid,
            title = parsed.title.ifBlank { "AID #${parsed.aid}" },
            author = parsed.author,
            bookStatus = parsed.bookStatus,
            lastUpdate = parsed.lastUpdate,
            tags = splitTags(parsed.tagsCsv),
            introShort = resolvedIntro,
            coverUrl = apiClient.resolveCoverUrl(parsed.aid),
            inLocalBookshelf = inBookshelf,
            isHydratingMetadata = false,
            isIntroTruncatedPreview = isTruncatedPreview,
            metadataHydrationFailed = false,
        )
        val cacheKey = CardCacheKey(aid = parsed.aid, appLanguage = appLanguage)
        val merged = mergeCardsMonotonically(cardCache[cacheKey], incoming)
        cardCache[cacheKey] = merged
        return merged
    }

    private fun mergeCardsMonotonically(
        existing: DiscoveryNovelCardItem?,
        incoming: DiscoveryNovelCardItem,
    ): DiscoveryNovelCardItem {
        if (existing == null) return incoming
        val preferIncomingTitle = !isPlaceholderAidTitle(incoming.title, incoming.aid)
        val keepExistingRicherIntro = existing.introShort.isNotBlank() && (
            incoming.introShort.isBlank() ||
                (
                    !existing.isIntroTruncatedPreview &&
                        incoming.isIntroTruncatedPreview &&
                        existing.introShort.length > incoming.introShort.length
                    )
            )
        return DiscoveryNovelCardItem(
            aid = incoming.aid,
            title = if (preferIncomingTitle) incoming.title else existing.title,
            author = incoming.author.ifBlank { existing.author },
            bookStatus = incoming.bookStatus.ifBlank { existing.bookStatus },
            lastUpdate = incoming.lastUpdate.ifBlank { existing.lastUpdate },
            tags = if (incoming.tags.isNotEmpty()) incoming.tags else existing.tags,
            introShort = if (keepExistingRicherIntro) existing.introShort else incoming.introShort,
            coverUrl = incoming.coverUrl.ifBlank { existing.coverUrl },
            inLocalBookshelf = incoming.inLocalBookshelf,
            isHydratingMetadata = false,
            isIntroTruncatedPreview = if (keepExistingRicherIntro) {
                existing.isIntroTruncatedPreview
            } else {
                incoming.isIntroTruncatedPreview
            },
            metadataHydrationFailed = false,
        )
    }

    private fun NovelEntity.toCardItem(): DiscoveryNovelCardItem {
        val (resolvedIntro, isTruncatedPreview) = org.mewx.wenku8.domain.model.resolvePreferredCardIntro(
            fullIntro = fullIntro,
            introShort = introShort,
        )
        return DiscoveryNovelCardItem(
            aid = aid,
            title = title,
            author = author,
            bookStatus = bookStatus,
            lastUpdate = lastUpdate,
            tags = splitTags(tagsCsv),
            introShort = resolvedIntro,
            coverUrl = apiClient.resolveCoverUrl(aid),
            inLocalBookshelf = inBookshelf,
            isHydratingMetadata = false,
            isIntroTruncatedPreview = isTruncatedPreview,
        )
    }

    private fun ParsedNovelFullMeta.toCardItem(
        inBookshelf: Boolean,
        cachedFullIntro: String? = null,
    ): DiscoveryNovelCardItem {
        val (richFullIntro, _) = org.mewx.wenku8.domain.model.resolvePreferredCardIntro(
            fullIntro = cachedFullIntro,
            introShort = latestSectionName,
        )
        return DiscoveryNovelCardItem(
            aid = aid,
            title = title,
            author = author,
            bookStatus = bookStatus,
            lastUpdate = lastUpdate,
            tags = listOfNotNull(pressId.takeIf { it.isNotBlank() }),
            introShort = richFullIntro,
            coverUrl = apiClient.resolveCoverUrl(aid),
            inLocalBookshelf = inBookshelf,
            isHydratingMetadata = false,
            isIntroTruncatedPreview = false,
        )
    }

    private fun splitTags(rawTagsCsv: String): List<String> {
        if (rawTagsCsv.isBlank()) return emptyList()
        return rawTagsCsv
            .split(TAG_SPLITTER)
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
    }

    private fun WenkuApiResult<*>.toFeedError(): Pair<DiscoveryFeedErrorKind, Int?> {
        return when (this) {
            is WenkuApiResult.ApiNotConfigured -> DiscoveryFeedErrorKind.API_NOT_CONFIGURED to null
            is WenkuApiResult.UpgradeRequired -> DiscoveryFeedErrorKind.SERVER_ERROR to 426
            WenkuApiResult.AuthRejected -> DiscoveryFeedErrorKind.SERVER_ERROR to 403
            is WenkuApiResult.NetworkError -> DiscoveryFeedErrorKind.NETWORK_UNREACHABLE to null
            is WenkuApiResult.ServerErrorCode -> DiscoveryFeedErrorKind.SERVER_ERROR to numericCode
            WenkuApiResult.EmptyResponse,
            is WenkuApiResult.ParseError,
            -> DiscoveryFeedErrorKind.PARSE_FAILURE to null
            is WenkuApiResult.Success -> DiscoveryFeedErrorKind.PARSE_FAILURE to null
        }
    }
}
