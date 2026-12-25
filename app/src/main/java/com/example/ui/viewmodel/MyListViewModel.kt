package com.example.ui.viewmodel

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.local.DownloadEntity
import com.example.data.local.WatchProgressEntity
import com.example.data.local.WatchlistEntity
import com.example.data.model.AnimeItem
import com.example.data.model.WatchlistStatus
import com.example.data.repository.AniLabRepository
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@Immutable
data class MyListUiState(
    val allItems: List<WatchlistEntity> = emptyList(),
    val watching: List<WatchlistEntity> = emptyList(),
    val planToWatch: List<WatchlistEntity> = emptyList(),
    val completed: List<WatchlistEntity> = emptyList(),
    val continueWatching: List<WatchProgressEntity> = emptyList(),
    val downloads: List<DownloadEntity> = emptyList(),
    val summonRarities: Map<String, String> = emptyMap()
)

class MyListViewModel(
    private val repository: AniLabRepository
) : ViewModel() {

    private val summonRaritiesFlow = repository.preferencesFlow
        .map { it.summonRarityTitles }
        .distinctUntilChanged()

    val uiState: StateFlow<MyListUiState> = combine(
        repository.watchlistFlow,
        repository.watchProgressFlow,
        repository.downloadsFlow,
        summonRaritiesFlow
    ) { watchlist, progress, downloads, rarities ->
        MyListUiState(
            allItems = watchlist,
            watching = watchlist.filter { it.status == WatchlistStatus.WATCHING.name },
            planToWatch = watchlist.filter { it.status == WatchlistStatus.PLAN_TO_WATCH.name },
            completed = watchlist.filter { it.status == WatchlistStatus.COMPLETED.name },
            continueWatching = progress,
            downloads = downloads,
            summonRarities = rarities
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = MyListUiState()
    )

    fun updateStatus(entity: WatchlistEntity, newStatus: WatchlistStatus) {
        viewModelScope.launch {
            repository.setWatchlistStatus(
                anime = AnimeItem(
                    id = entity.animeId,
                    title = entity.title,
                    japaneseTitle = "",
                    synopsis = "",
                    posterKey = entity.posterKey,
                    bannerKey = entity.posterKey,
                    accentColor = entity.accentColor,
                    rating = entity.rating,
                    year = 2026,
                    season = "",
                    studio = "",
                    status = "",
                    type = entity.type,
                    subEpisodes = entity.subEpisodes,
                    dubEpisodes = entity.dubEpisodes,
                    totalEpisodes = entity.totalEpisodes,
                    durationMinutes = 24,
                    quality = entity.quality,
                    ageRating = entity.ageRating,
                    trendingRank = 0,
                    releaseDay = "",
                    releaseTime = "",
                    genres = emptyList()
                ),
                status = newStatus,
                isPinned = entity.isPinned
            )
        }
    }

    fun togglePin(entity: WatchlistEntity) {
        viewModelScope.launch {
            repository.setWatchlistPinned(entity.animeId, !entity.isPinned)
        }
    }

    fun removeFromWatchlist(animeId: String) {
        viewModelScope.launch {
            repository.removeFromWatchlist(animeId)
        }
    }

    fun removeProgress(animeId: String) {
        viewModelScope.launch {
            repository.removeWatchProgress(animeId)
        }
    }

    fun removeDownload(downloadId: String) {
        viewModelScope.launch {
            repository.removeDownload(downloadId)
        }
    }

    fun pauseDownload(downloadId: String) {
        viewModelScope.launch {
            repository.pauseDownload(downloadId)
        }
    }

    fun resumeDownload(downloadId: String) {
        viewModelScope.launch {
            repository.resumeDownload(downloadId)
        }
    }

    fun retryDownload(downloadId: String) {
        viewModelScope.launch {
            repository.retryDownload(downloadId)
        }
    }
}
