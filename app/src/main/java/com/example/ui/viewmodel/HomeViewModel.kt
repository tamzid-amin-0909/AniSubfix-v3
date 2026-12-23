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
import com.example.data.model.WatchlistStatus
import com.example.data.remote.RemoteGateResult
import com.example.data.repository.AniLabRepository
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
                    feedResultState.value = Result.success(updatedFeed)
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
            if (showSkeleton) {
                isLoading.value = true
            }
            val startMs = System.nanoTime() / 1_000_000L
            AniLabDiagnosticLogger.logHome("HOME_LOAD_START", "showSkeleton=$showSkeleton")

            val currentGate = repository.remoteGateState.value
            if (currentGate == null || currentGate is RemoteGateResult.Blocked) {
                val reEvaluated = repository.evaluateStartupGate(forceRefresh = true)
                if (reEvaluated is RemoteGateResult.Blocked) {
                    feedResultState.value = Result.failure(IllegalStateException(reEvaluated.reason))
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
            result.onSuccess { feed ->
                AniLabDiagnosticLogger.logHome(
                    "HOME_LOAD_OK",
                    "elapsed=${elapsedMs}ms spotlight=${feed.spotlight.size} latest=${feed.latestEpisodes.size} trending=${feed.trending.size} airing=${feed.topAiring.size} movies=${feed.popularMovies.size}"
                )
            }.onFailure { err ->
                AniLabDiagnosticLogger.logHome(
                    "HOME_LOAD_ERROR",
                    "elapsed=${elapsedMs}ms error=${err.message}"
                )
            }
            feedResultState.value = result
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

    fun toggleCatalogSource(onSwitched: (CatalogSource) -> Unit = {}) {
        viewModelScope.launch {
            val current = repository.preferencesFlow.first().catalogSource
            val next = if (current == CatalogSource.MAL) CatalogSource.ANILIST else CatalogSource.MAL
            repository.setCatalogSource(next)
            onSwitched(next)
        }
    }
}
