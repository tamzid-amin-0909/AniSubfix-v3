package com.example.ui.viewmodel

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.local.SearchHistoryEntity
import com.example.data.model.AnimeItem
import com.example.data.model.ServerMode
import com.example.data.model.SortOption
import com.example.data.remote.RemoteGateResult
import com.example.data.repository.AniLabRepository
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

@Immutable
data class ExploreUiState(
    val query: String = "",
    val selectedGenre: String = "All",
    val selectedType: String = "All",
    val selectedStatus: String = "All",
    val selectedSeason: String = "All",
    val selectedYear: String = "All",
    val selectedCountry: String = "All",
    val selectedMinRating: String = "All",
    val selectedAgeRating: String = "All",
    val selectedNsfwMode: String = "Include",
    val selectedCategory: String = "All",
    val selectedSort: SortOption = SortOption.POPULARITY,
    val sectionKey: String? = null,
    val availableGenres: List<String> = emptyList(),
    val items: List<AnimeItem> = emptyList(),
    val isLoading: Boolean = true,
    val isLoadingMore: Boolean = false,
    val currentPage: Int = 1,
    val hasNextPage: Boolean = false,
    val errorMessage: String? = null,
    val serverMode: ServerMode = ServerMode.NORMAL,
    val searchThreeColumnGrid: Boolean = false
) {
    val hasActiveFilters: Boolean
        get() = selectedGenre != "All" ||
            selectedType != "All" ||
            selectedStatus != "All" ||
            selectedSeason != "All" ||
            selectedYear != "All" ||
            selectedCountry != "All" ||
            selectedMinRating != "All" ||
            selectedAgeRating != "All" ||
            selectedNsfwMode != "Include" ||
            selectedCategory != "All"
}

class ExploreViewModel(
    private val repository: AniLabRepository,
    initialGenre: String? = null,
    initialSectionKey: String? = null
) : ViewModel() {

    private val _uiState = MutableStateFlow(
        initialStateFor(initialGenre, initialSectionKey)
    )
    val uiState: StateFlow<ExploreUiState> = _uiState.asStateFlow()

    val searchHistory: StateFlow<List<SearchHistoryEntity>> = repository.searchHistoryFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private var catalogJob: Job? = null
    private var loadMoreJob: Job? = null
    private var debounceJob: Job? = null

    init {
        viewModelScope.launch {
            var lastUseTestApi: Boolean? = null
            var lastCatalogSource: com.example.data.local.CatalogSource? = null
            repository.preferencesFlow.collect { prefs ->
                repository.syncInterceptorMode(prefs.serverMode)
                _uiState.update {
                    it.copy(
                        serverMode = prefs.serverMode,
                        searchThreeColumnGrid = prefs.searchThreeColumnGrid
                    )
                }
                if ((lastUseTestApi != null && lastUseTestApi != prefs.useTestApi) ||
                    (lastCatalogSource != null && lastCatalogSource != prefs.catalogSource)
                ) {
                    loadCatalog()
                }
                lastUseTestApi = prefs.useTestApi
                lastCatalogSource = prefs.catalogSource
            }
        }
        viewModelScope.launch {
            var seenFirstAllowed = false
            repository.remoteGateState
                .filterIsInstance<RemoteGateResult.Allowed>()
                .distinctUntilChanged()
                .collect {
                    if (seenFirstAllowed || _uiState.value.errorMessage != null || _uiState.value.items.isEmpty()) {
                        loadCatalog()
                    }
                    seenFirstAllowed = true
                }
        }
        loadCatalog()
    }

    fun updateQuery(query: String) {
        _uiState.update { it.copy(query = query) }
        debounceJob?.cancel()
        if (query.isBlank()) {
            loadCatalog()
        } else {
            debounceJob = viewModelScope.launch {
                delay(240L)
                loadCatalog()
            }
        }
    }

    fun submitSearch(query: String) {
        debounceJob?.cancel()
        viewModelScope.launch {
            repository.recordSearchQuery(query)
        }
        _uiState.update { it.copy(query = query) }
        loadCatalog()
    }

    fun selectGenre(genre: String) {
        _uiState.update { it.copy(selectedGenre = genre) }
        loadCatalog()
    }

    fun selectType(type: String) {
        _uiState.update { it.copy(selectedType = type) }
        loadCatalog()
    }

    fun selectStatus(status: String) {
        _uiState.update { it.copy(selectedStatus = status) }
        loadCatalog()
    }

    fun selectSeason(season: String) {
        _uiState.update { it.copy(selectedSeason = season) }
        loadCatalog()
    }

    fun selectYear(year: String) {
        _uiState.update { it.copy(selectedYear = year) }
        loadCatalog()
    }

    fun selectCountry(country: String) {
        _uiState.update { it.copy(selectedCountry = country) }
        loadCatalog()
    }

    fun selectMinRating(minRating: String) {
        _uiState.update { it.copy(selectedMinRating = minRating) }
        loadCatalog()
    }

    fun selectAgeRating(ageRating: String) {
        _uiState.update { it.copy(selectedAgeRating = ageRating) }
        loadCatalog()
    }

    fun selectNsfwMode(@Suppress("UNUSED_PARAMETER") nsfwMode: String) {
        _uiState.update { it.copy(selectedNsfwMode = "Include") }
        loadCatalog()
    }

    fun selectCategory(categoryLabel: String) {
        val mappedKey = CATEGORY_KEY_BY_LABEL[categoryLabel]
        _uiState.update {
            it.copy(
                selectedCategory = categoryLabel,
                sectionKey = mappedKey
            )
        }
        loadCatalog()
    }

    fun selectSort(sort: SortOption) {
        _uiState.update { it.copy(selectedSort = sort) }
        loadCatalog()
    }

    fun loadSection(key: String) {
        val target = initialStateFor(null, key)
        _uiState.update {
            it.copy(
                selectedType = target.selectedType,
                selectedStatus = target.selectedStatus,
                selectedCategory = target.selectedCategory,
                selectedSort = target.selectedSort,
                sectionKey = target.sectionKey
            )
        }
        loadCatalog()
    }

    fun clearFilters() {
        debounceJob?.cancel()
        _uiState.update {
            it.copy(
                query = "",
                selectedGenre = "All",
                selectedType = "All",
                selectedStatus = "All",
                selectedSeason = "All",
                selectedYear = "All",
                selectedCountry = "All",
                selectedMinRating = "All",
                selectedAgeRating = "All",
                selectedNsfwMode = "Include",
                selectedCategory = "All",
                sectionKey = null,
                selectedSort = SortOption.POPULARITY
            )
        }
        loadCatalog()
    }

    fun clearFiltersKeepQuery() {
        debounceJob?.cancel()
        _uiState.update {
            it.copy(
                selectedGenre = "All",
                selectedType = "All",
                selectedStatus = "All",
                selectedSeason = "All",
                selectedYear = "All",
                selectedCountry = "All",
                selectedMinRating = "All",
                selectedAgeRating = "All",
                selectedNsfwMode = "Include",
                selectedCategory = "All",
                sectionKey = null,
                selectedSort = SortOption.POPULARITY
            )
        }
        loadCatalog()
    }

    fun deleteHistoryItem(query: String) {
        viewModelScope.launch { repository.deleteSearchQuery(query) }
    }

    fun clearHistory() {
        viewModelScope.launch { repository.clearSearchHistory() }
    }

    fun restoreNormalServerAndReload() {
        viewModelScope.launch {
            repository.setServerMode(ServerMode.NORMAL)
            loadCatalog()
        }
    }

    fun loadCatalog() {
        val current = _uiState.value
        catalogJob?.cancel()
        loadMoreJob?.cancel()
        catalogJob = viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isLoading = true,
                    isLoadingMore = false,
                    currentPage = 1,
                    hasNextPage = false,
                    errorMessage = null
                )
            }
            val result = repository.getCatalog(
                query = current.query,
                genre = current.selectedGenre,
                type = current.selectedType,
                status = current.selectedStatus,
                season = current.selectedSeason,
                year = current.selectedYear,
                country = current.selectedCountry,
                minRating = parseMinRating(current.selectedMinRating),
                ageRating = current.selectedAgeRating,
                nsfwMode = current.selectedNsfwMode,
                sort = current.selectedSort,
                page = 1,
                sectionKey = current.sectionKey
            )
            result.onSuccess { response ->
                val mergedGenres = com.example.data.remote.anilist.AniListMapper.dedupeGenres(
                    response.availableGenres + "Hentai"
                )
                _uiState.update {
                    it.copy(
                        items = response.items,
                        availableGenres = listOf("All") + mergedGenres,
                        currentPage = response.currentPage,
                        hasNextPage = response.hasNextPage,
                        isLoading = false,
                        isLoadingMore = false,
                        errorMessage = null
                    )
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        isLoadingMore = false,
                        errorMessage = err.message ?: "Failed to load catalog."
                    )
                }
            }
        }
    }

    fun loadMore() {
        val current = _uiState.value
        if (current.isLoading || current.isLoadingMore || !current.hasNextPage) return
        loadMoreJob?.cancel()
        val nextPage = current.currentPage + 1
        loadMoreJob = viewModelScope.launch {
            _uiState.update { it.copy(isLoadingMore = true) }
            val result = repository.getCatalog(
                query = current.query,
                genre = current.selectedGenre,
                type = current.selectedType,
                status = current.selectedStatus,
                season = current.selectedSeason,
                year = current.selectedYear,
                country = current.selectedCountry,
                minRating = parseMinRating(current.selectedMinRating),
                ageRating = current.selectedAgeRating,
                nsfwMode = current.selectedNsfwMode,
                sort = current.selectedSort,
                page = nextPage,
                sectionKey = current.sectionKey
            )
            result.onSuccess { response ->
                _uiState.update { prev ->
                    val existingIds = prev.items.map { item -> item.id }.toHashSet()
                    val appended = response.items.filter { item -> existingIds.add(item.id) }
                    prev.copy(
                        items = prev.items + appended,
                        currentPage = response.currentPage,
                        hasNextPage = response.hasNextPage,
                        isLoadingMore = false
                    )
                }
            }.onFailure {
                _uiState.update { prev ->
                    prev.copy(isLoadingMore = false)
                }
            }
        }
    }

    companion object {
        private val SEASON_ORDER = listOf("winter", "spring", "summer", "fall")

        private fun recentSeasonEntries(): List<Pair<String, String>> {
            val (curYear, curSeason) = com.example.data.remote.anilist.MalApiClient.currentSeasonInfo()
            var y = curYear
            var idx = SEASON_ORDER.indexOf(curSeason.lowercase()).takeIf { it >= 0 } ?: 0
            return buildList {
                repeat(3) {
                    val s = SEASON_ORDER[idx]
                    val label = "${s.replaceFirstChar { it.uppercase() }} $y"
                    add(label to "seasonal_${y}_$s")
                    idx--
                    if (idx < 0) {
                        idx = SEASON_ORDER.lastIndex
                        y--
                    }
                }
            }
        }

        private val CATEGORY_ENTRIES: List<Pair<String, String?>> = buildList {
            add("All" to null)
            add("Top TV Series" to "top_tv")
            add("New Releases" to "latest")
            add("Most Favorite" to "most_favorite")
            add("Top Hits Anime" to "top_hits")
            addAll(recentSeasonEntries())
            add("Top All-Time" to "top_all_time")
            add("Top Movies" to "movies")
            add("Top OVA" to "top_ova")
            add("Top Specials" to "top_specials")
        }
        val CATEGORY_LABELS: List<String> = CATEGORY_ENTRIES.map { it.first }
        private val CATEGORY_KEY_BY_LABEL: Map<String, String?> = CATEGORY_ENTRIES.toMap()
        private val LABEL_BY_CATEGORY_KEY: Map<String, String> = CATEGORY_ENTRIES
            .mapNotNull { (label, key) -> key?.let { it to label } }
            .toMap()

        fun parseMinRating(label: String): Double? =
            label.removeSuffix("+").trim().toDoubleOrNull()

        fun initialStateFor(initialGenre: String?, initialSectionKey: String?): ExploreUiState {
            val baseGenre = initialGenre?.takeIf { it.isNotBlank() } ?: "All"
            val categoryLabel = initialSectionKey?.let { LABEL_BY_CATEGORY_KEY[it] } ?: "All"
            return when (initialSectionKey) {
                "movies", "movie" -> ExploreUiState(
                    selectedGenre = baseGenre,
                    selectedType = "Movie",
                    selectedCategory = categoryLabel,
                    selectedSort = SortOption.POPULARITY,
                    sectionKey = initialSectionKey
                )
                "tv_series", "top_tv", "tv" -> ExploreUiState(
                    selectedGenre = baseGenre,
                    selectedType = "TV",
                    selectedCategory = "Top TV Series",
                    selectedSort = SortOption.RATING,
                    sectionKey = initialSectionKey
                )
                "latest", "airing" -> ExploreUiState(
                    selectedGenre = baseGenre,
                    selectedCategory = "New Releases",
                    selectedSort = SortOption.LATEST,
                    sectionKey = initialSectionKey
                )
                "top_airing", "trending", "top_hits", "bypopularity" -> ExploreUiState(
                    selectedGenre = baseGenre,
                    selectedCategory = if (initialSectionKey == "top_hits" || initialSectionKey == "bypopularity") "Top Hits Anime" else "All",
                    selectedSort = SortOption.POPULARITY,
                    sectionKey = initialSectionKey
                )
                "most_favorite", "favorite" -> ExploreUiState(
                    selectedGenre = baseGenre,
                    selectedCategory = "Most Favorite",
                    selectedSort = SortOption.FAVORITES,
                    sectionKey = initialSectionKey
                )
                "top_100_mal", "top_all_time", "all" -> ExploreUiState(
                    selectedGenre = baseGenre,
                    selectedCategory = "Top All-Time",
                    selectedSort = SortOption.RATING,
                    sectionKey = initialSectionKey
                )
                "top_upcoming", "upcoming" -> ExploreUiState(
                    selectedGenre = baseGenre,
                    selectedStatus = "Upcoming",
                    selectedCategory = "Top Upcoming",
                    selectedSort = SortOption.POPULARITY,
                    sectionKey = initialSectionKey
                )
                "top_ova", "ova" -> ExploreUiState(
                    selectedGenre = baseGenre,
                    selectedType = "OVA",
                    selectedCategory = "Top OVA",
                    selectedSort = SortOption.RATING,
                    sectionKey = initialSectionKey
                )
                "top_specials", "special" -> ExploreUiState(
                    selectedGenre = baseGenre,
                    selectedType = "Special",
                    selectedCategory = "Top Specials",
                    selectedSort = SortOption.RATING,
                    sectionKey = initialSectionKey
                )
                else -> ExploreUiState(
                    selectedGenre = baseGenre,
                    selectedCategory = categoryLabel,
                    sectionKey = initialSectionKey
                )
            }
        }
    }
}
