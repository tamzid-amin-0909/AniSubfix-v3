package com.example.ui.viewmodel

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.local.CatalogSource
import com.example.data.local.WatchProgressEntity
import com.example.data.local.WatchlistEntity
import com.example.data.model.AnimeItem
import com.example.data.model.HomeFeedResponse
import com.example.data.model.ServerMode
import com.example.data.model.SortOption
import com.example.data.model.WatchlistStatus
import com.example.data.remote.RemoteGateResult
import com.example.data.remote.anilist.AniListMapper
import com.example.data.repository.AniLabRepository
import com.example.ui.components.isSafeNonRxAnime
import com.example.ui.components.isSafeShuffleGenre
import com.example.util.AniLabDiagnosticLogger
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@Immutable
sealed interface HomeUiState {
    data object Loading : HomeUiState
    @Immutable
    data class Success(
        val feed: HomeFeedResponse,
        val continueWatching: List<WatchProgressEntity>,
        val watchlistIds: Set<String>,
        val serverMode: ServerMode
    ) : HomeUiState
    @Immutable
    data class Error(
        val message: String,
        val serverMode: ServerMode
    ) : HomeUiState
}

@Immutable
data class ShuffleSessionState(
    val isOpen: Boolean = false,
    val hasInitialized: Boolean = false,
    val deck: List<AnimeItem> = emptyList(),
    val currentIndex: Int = 0,
    val currentGenre: String? = null,
    val history: List<Int> = emptyList(),
    val summonTrigger: Int = 0,
    val shouldPlayOpening: Boolean = true
)

class HomeViewModel(
    private val repository: AniLabRepository
) : ViewModel() {

    private val initialWarmFeed = repository.peekCachedHomeFeed()
    private val initialContinueWatching = repository.peekCachedContinueWatching()
    private val initialWatchlistIds = repository.peekCachedWatchlistIds()
    private val feedResultState = MutableStateFlow<Result<HomeFeedResponse>?>(
        initialWarmFeed?.let { Result.success(it) }
    )
    private val isLoading = MutableStateFlow(initialWarmFeed == null)
    private val _shuffleSession = MutableStateFlow(ShuffleSessionState())
    val shuffleSession: StateFlow<ShuffleSessionState> = _shuffleSession

    suspend fun fetchTitleLogoUrl(anime: AnimeItem): String? = repository.fetchTitleLogoUrl(anime)

    private data class HomeRefreshPrefs(
        val serverMode: ServerMode,
        val useTestApi: Boolean,
        val catalogSource: com.example.data.local.CatalogSource,
        val showAdultServers: Boolean,
        val malAccessToken: String
    )

    private val relevantPrefsFlow = repository.preferencesFlow
        .map {
            HomeRefreshPrefs(
                serverMode = it.serverMode,
                useTestApi = it.useTestApi,
                catalogSource = it.catalogSource,
                showAdultServers = it.showAdultServers,
                malAccessToken = it.malAccessToken
            )
        }
        .distinctUntilChanged()

    private val watchlistIdsFlow = repository.watchlistFlow
        .map { list -> list.map(WatchlistEntity::animeId).toSet() }
        .distinctUntilChanged()

    val uiState: StateFlow<HomeUiState> = combine(
        isLoading,
        feedResultState,
        repository.watchProgressFlow,
        watchlistIdsFlow,
        relevantPrefsFlow
    ) { loading, feedResult, progressList, watchlistIds, prefs ->
        val serverMode = prefs.serverMode
        repository.syncInterceptorMode(serverMode)
        when {
            loading || feedResult == null -> HomeUiState.Loading
            feedResult.isSuccess -> HomeUiState.Success(
                feed = feedResult.getOrThrow(),
                continueWatching = progressList,
                watchlistIds = watchlistIds,
                serverMode = serverMode
            )
            else -> HomeUiState.Error(
                message = feedResult.exceptionOrNull()?.message ?: "Failed to load home feed.",
                serverMode = serverMode
            )
        }
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = if (initialWarmFeed != null) {
            HomeUiState.Success(
                feed = initialWarmFeed,
                continueWatching = initialContinueWatching,
                watchlistIds = initialWatchlistIds,
                serverMode = ServerMode.NORMAL
            )
        } else {
            HomeUiState.Loading
        }
    )

    init {
        if (initialWarmFeed != null) {
            AniLabDiagnosticLogger.logHome(
                "HOME_WARM_CACHE_HIT",
                "spotlight=${initialWarmFeed.spotlight.size} latest=${initialWarmFeed.latestEpisodes.size} trending=${initialWarmFeed.trending.size}"
            )
        } else {
            refresh()
        }
        viewModelScope.launch {
            repository.liveHomeFeedUpdates.collect { updatedFeed ->
                val prefs = repository.preferencesFlow.first()
                if (prefs.serverMode == ServerMode.NORMAL && !prefs.useTestApi) {
                    val currentFeed = feedResultState.value?.getOrNull()
                    if (repository.isHomeFeedDifferent(currentFeed, updatedFeed)) {
                        feedResultState.value = Result.success(updatedFeed)
                    }
                    isLoading.value = false
                }
            }
        }
        viewModelScope.launch {
            relevantPrefsFlow
                .drop(1)
                .collect { refresh(showSkeleton = true) }
        }
    }

    fun refresh(showSkeleton: Boolean = feedResultState.value == null) {
        viewModelScope.launch {
            if (feedResultState.value == null) {
                val cached = repository.getCachedHomeFeedFast()
                if (cached != null) {
                    AniLabDiagnosticLogger.logHome(
                        "HOME_ROOM_CACHE_HIT",
                        "spotlight=${cached.spotlight.size} latest=${cached.latestEpisodes.size} trending=${cached.trending.size}"
                    )
                    feedResultState.value = Result.success(cached)
                    isLoading.value = false
                }
            }
            if (showSkeleton && feedResultState.value == null) {
                isLoading.value = true
            }
            val startMs = System.nanoTime() / 1_000_000L
            AniLabDiagnosticLogger.logHome("HOME_LOAD_START", "showSkeleton=$showSkeleton")

            val currentGate = repository.remoteGateState.value
            if (currentGate == null || currentGate is RemoteGateResult.Blocked) {
                val reEvaluated = repository.evaluateStartupGate(forceRefresh = true)
                if (reEvaluated is RemoteGateResult.Blocked) {
                    if (feedResultState.value?.isSuccess != true) {
                        feedResultState.value = Result.failure(IllegalStateException(reEvaluated.reason))
                    }
                    isLoading.value = false
                    return@launch
                }
            }

            val rawResult = repository.getHomeFeed()
            val mode = runCatching { repository.preferencesFlow.first().serverMode }.getOrDefault(ServerMode.NORMAL)
            val result = rawResult.mapCatching { feed ->
                if (mode != ServerMode.EMPTY &&
                    feed.spotlight.isEmpty() &&
                    feed.trending.isEmpty() &&
                    feed.latestEpisodes.isEmpty() &&
                    feed.topTvSeries.isEmpty() &&
                    feed.seasonalAnime.isEmpty() &&
                    feed.popularMovies.isEmpty()
                ) {
                    error("Server returned empty home feed")
                }
                feed
            }
            val elapsedMs = (System.nanoTime() / 1_000_000L) - startMs
            val currentFeed = feedResultState.value?.getOrNull()
            result.onSuccess { feed ->
                val changed = repository.isHomeFeedDifferent(currentFeed, feed)
                AniLabDiagnosticLogger.logHome(
                    "HOME_LOAD_OK",
                    "elapsed=${elapsedMs}ms changed=$changed spotlight=${feed.spotlight.size} latest=${feed.latestEpisodes.size} trending=${feed.trending.size} airing=${feed.topAiring.size} movies=${feed.popularMovies.size}"
                )
                if (changed || feedResultState.value?.isSuccess != true) {
                    feedResultState.value = Result.success(feed)
                }
            }.onFailure { err ->
                AniLabDiagnosticLogger.logHome(
                    "HOME_LOAD_ERROR",
                    "elapsed=${elapsedMs}ms error=${err.message}"
                )
                if (currentFeed == null) {
                    feedResultState.value = Result.failure(err)
                }
            }
            isLoading.value = false
        }
    }

    fun toggleWatchlist(anime: AnimeItem, currentlyInList: Boolean) {
        viewModelScope.launch {
            if (currentlyInList) {
                repository.removeFromWatchlist(anime.id)
            } else {
                repository.setWatchlistStatus(anime, WatchlistStatus.PLAN_TO_WATCH)
            }
        }
    }

    fun saveShuffleWatchlistWithRarity(anime: AnimeItem, rarityTitle: String) {
        viewModelScope.launch {
            repository.setWatchlistStatus(anime, WatchlistStatus.PLAN_TO_WATCH)
            repository.setSummonRarityTitle(anime.id, rarityTitle)
        }
    }

    suspend fun fetchRandomGenreShuffleBatch(
        availableGenres: List<String>
    ): Pair<String, List<AnimeItem>>? {
        val candidateGenres = (availableGenres + AniListMapper.OFFICIAL_ANILIST_GENRES)
            .map { it.trim() }
            .filter(::isSafeShuffleGenre)
            .distinct()
        if (candidateGenres.isEmpty()) return null
        val pickedGenre = candidateGenres.random()
        val randomSort = listOf(SortOption.POPULARITY, SortOption.RATING, SortOption.TRENDING).random()
        val randomPage = (1..3).random()
        fun filterSafe(items: List<AnimeItem>): List<AnimeItem> = items.filter { item ->
            isSafeNonRxAnime(item) &&
                item.posterKey.trim().let {
                    it.startsWith("http://", ignoreCase = true) ||
                        it.startsWith("https://", ignoreCase = true)
                }
        }
        val firstTry = repository.getCatalog(
            genre = pickedGenre,
            nsfwMode = "Exclude",
            sort = randomSort,
            page = randomPage
        ).getOrNull()?.items?.let(::filterSafe).orEmpty()
        val items = if (firstTry.isNotEmpty() || randomPage == 1) {
            firstTry
        } else {
            repository.getCatalog(
                genre = pickedGenre,
                nsfwMode = "Exclude",
                sort = randomSort,
                page = 1
            ).getOrNull()?.items?.let(::filterSafe).orEmpty()
        }
        return if (items.isNotEmpty()) pickedGenre to items.shuffled() else null
    }

    fun openShuffleOverlay(initialPool: List<AnimeItem>) {
        val current = _shuffleSession.value
        if (!current.hasInitialized) {
            _shuffleSession.value = ShuffleSessionState(
                isOpen = true,
                hasInitialized = true,
                deck = initialPool.filter(::isSafeNonRxAnime).shuffled(),
                currentIndex = 0,
                currentGenre = null,
                history = emptyList(),
                summonTrigger = 1,
                shouldPlayOpening = true
            )
        } else {
            _shuffleSession.value = current.copy(
                isOpen = true,
                deck = current.deck.ifEmpty { initialPool.filter(::isSafeNonRxAnime).shuffled() },
                shouldPlayOpening = false
            )
        }
    }

    fun closeShuffleOverlay() {
        _shuffleSession.value = _shuffleSession.value.copy(
            isOpen = false,
            shouldPlayOpening = false
        )
    }

    fun updateShuffleDeck(genre: String, mergedDeck: List<AnimeItem>) {
        _shuffleSession.value = _shuffleSession.value.copy(
            deck = mergedDeck,
            currentIndex = 0,
            currentGenre = genre,
            history = emptyList()
        )
    }

    fun markShuffleOpeningCompleted() {
        _shuffleSession.value = _shuffleSession.value.copy(shouldPlayOpening = false)
    }

    fun advanceShuffleCard() {
        val current = _shuffleSession.value
        if (current.deck.isEmpty()) return
        val safeIdx = current.currentIndex.mod(current.deck.size)
        val nextHistory = (current.history + safeIdx).takeLast(20)
        _shuffleSession.value = current.copy(
            currentIndex = (safeIdx + 1).mod(current.deck.size),
            history = nextHistory
        )
    }

    fun undoShuffleCard(): Boolean {
        val current = _shuffleSession.value
        if (current.history.isEmpty()) return false
        val prev = current.history.last()
        _shuffleSession.value = current.copy(
            currentIndex = prev,
            history = current.history.dropLast(1)
        )
        return true
    }

    fun triggerShuffleReshuffle() {
        val current = _shuffleSession.value
        _shuffleSession.value = current.copy(
            summonTrigger = current.summonTrigger + 1,
            shouldPlayOpening = true
        )
    }

    fun removeContinueWatching(animeId: String) {
        viewModelScope.launch {
            repository.removeWatchProgress(animeId)
        }
    }

    fun restoreNormalServerAndRefresh() {
        viewModelScope.launch {
            repository.setServerMode(ServerMode.NORMAL)
            refresh()
        }
    }

    private var lastRandomAnimeId: String? = null

    fun toggleCatalogSource(onSwitched: (CatalogSource) -> Unit = {}) {
        viewModelScope.launch {
            val current = repository.preferencesFlow.first().catalogSource
            val next = when (current) {
                CatalogSource.MAL -> CatalogSource.ANILIST
                CatalogSource.ANILIST -> CatalogSource.MIXED
                CatalogSource.MIXED -> CatalogSource.MAL
            }
            repository.setCatalogSource(next)
            onSwitched(next)
        }
    }

    fun pickRandomAnime(onSelected: (String) -> Unit) {
        val currentFeed = (uiState.value as? HomeUiState.Success)?.feed ?: return
        val pool = buildList {
            addAll(currentFeed.spotlight)
            addAll(currentFeed.trending)
            addAll(currentFeed.topTvSeries)
            addAll(currentFeed.latestEpisodes)
            addAll(currentFeed.topAiring)
            addAll(currentFeed.top100Mal)
            addAll(currentFeed.popularMovies)
            addAll(currentFeed.seasonalAnime)
            addAll(currentFeed.topUpcoming)
            addAll(currentFeed.topOva)
            addAll(currentFeed.topSpecials)
            addAll(currentFeed.personalizedSuggestions)
        }.distinctBy { it.id }
        if (pool.isEmpty()) return
        val filtered = if (pool.size > 1) pool.filter { it.id != lastRandomAnimeId } else pool
        val picked = filtered.random()
        lastRandomAnimeId = picked.id
        onSelected(picked.id)
    }
}
