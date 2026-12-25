package com.example.ui.viewmodel

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.local.DownloadEntity
import com.example.data.local.RelatedLayoutMode
import com.example.data.local.WatchProgressEntity
import com.example.data.local.WatchlistEntity
import com.example.data.model.AnimeComment
import com.example.data.model.AnimeDetail
import com.example.data.model.AnimeItem
import com.example.data.model.AudioType
import com.example.data.model.DownloadSubtitleRequest
import com.example.data.model.EpisodeItem
import com.example.data.model.ServerMode
import com.example.data.model.StreamDownloadOptions
import com.example.data.model.VideoQuality
import com.example.data.model.WatchlistStatus
import com.example.data.repository.AniLabRepository
import com.example.ui.components.ShufflePreviewRegistry
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

@Immutable
sealed interface DetailUiState {
    data object Loading : DetailUiState
    @Immutable
    data class Success(
        val anime: AnimeDetail,
        val related: List<AnimeItem>,
        val comments: List<AnimeComment>,
        val likedCommentIds: Set<String> = emptySet(),
        val ownCommentIds: Set<String> = emptySet(),
        val watchlistEntry: WatchlistEntity?,
        val watchProgress: WatchProgressEntity?,
        val downloadedEpisodeNumbers: Set<Int>,
        val selectedAudio: AudioType,
        val defaultQuality: VideoQuality,
        val serverMode: ServerMode,
        val isEpisodesLoading: Boolean = false,
        val relatedLayoutMode: RelatedLayoutMode = RelatedLayoutMode.SLIDER,
        val summonRarityTitle: String? = null
    ) : DetailUiState
    @Immutable
    data class Error(
        val message: String,
        val serverMode: ServerMode
    ) : DetailUiState
}

class DetailViewModel(
    private val repository: AniLabRepository,
    private val animeId: String
) : ViewModel() {

    private data class DetailFetchState(
        val result: Result<com.example.data.model.AnimeDetailResponse>? = null,
        val isEpisodesLoading: Boolean = false
    )

    private fun isUsableCachedDetail(resp: com.example.data.model.AnimeDetailResponse?): Boolean {
        if (resp == null) return false
        return resp.anime.episodes.isNotEmpty() ||
            resp.anime.type.equals("Movie", ignoreCase = true) ||
            resp.anime.status.equals("Upcoming", ignoreCase = true) ||
            resp.anime.status.equals("Not yet aired", ignoreCase = true)
    }

    private val initialCachedDetail = repository.peekCachedAnimeDetail(animeId)
        ?.takeIf { isUsableCachedDetail(it) }

    private val detailFetchState = MutableStateFlow(
        DetailFetchState(
            result = initialCachedDetail?.let { Result.success(it) },
            isEpisodesLoading = false
        )
    )
    private val commentsState = MutableStateFlow<List<AnimeComment>>(emptyList())
    private val likedCommentIdsState = MutableStateFlow<Set<String>>(emptySet())
    private val ownCommentIdsState = MutableStateFlow<Set<String>>(emptySet())
    private val isLoading = MutableStateFlow(initialCachedDetail == null)
    private val audioOverride = MutableStateFlow<AudioType?>(null)
    private var downloadProbeJob: Job? = null
    private val _downloadOptions = MutableStateFlow(StreamDownloadOptions())
    val downloadOptions: StateFlow<StreamDownloadOptions> = _downloadOptions

    private val initialUiState: DetailUiState = initialCachedDetail?.let { payload ->
        DetailUiState.Success(
            anime = payload.anime,
            related = payload.related,
            comments = emptyList(),
            likedCommentIds = emptySet(),
            ownCommentIds = emptySet(),
            watchlistEntry = null,
            watchProgress = null,
            downloadedEpisodeNumbers = emptySet(),
            selectedAudio = AudioType.SUB,
            defaultQuality = VideoQuality.AUTO,
            serverMode = ServerMode.NORMAL,
            isEpisodesLoading = false,
            relatedLayoutMode = RelatedLayoutMode.SLIDER,
            summonRarityTitle = ShufflePreviewRegistry.getForAnime(animeId)
        )
    } ?: DetailUiState.Loading

    val uiState: StateFlow<DetailUiState> = combine(
        isLoading,
        detailFetchState,
        commentsState,
        likedCommentIdsState,
        ownCommentIdsState,
        repository.observeWatchlistEntry(animeId),
        repository.observeAnimeProgress(animeId),
        repository.downloadsFlow,
        repository.preferencesFlow,
        audioOverride
    ) { values ->
        val loading = values[0] as Boolean
        val fetchState = values[1] as DetailFetchState
        val result = fetchState.result
        @Suppress("UNCHECKED_CAST")
        val comments = values[2] as List<AnimeComment>
        @Suppress("UNCHECKED_CAST")
        val likedIds = values[3] as Set<String>
        @Suppress("UNCHECKED_CAST")
        val ownIds = values[4] as Set<String>
        val watchlistEntry = values[5] as WatchlistEntity?
        val progress = values[6] as WatchProgressEntity?
        @Suppress("UNCHECKED_CAST")
        val downloads = values[7] as List<DownloadEntity>
        val prefs = values[8] as com.example.data.local.UserPreferences
        val audioChoice = values[9] as AudioType?

        repository.syncInterceptorMode(prefs.serverMode)

        when {
            loading || result == null -> DetailUiState.Loading
            result.isSuccess -> {
                val payload = result.getOrThrow()
                val effectiveAudio = audioChoice ?: prefs.defaultAudioType
                DetailUiState.Success(
                    anime = payload.anime,
                    related = payload.related,
                    comments = comments,
                    likedCommentIds = likedIds,
                    ownCommentIds = ownIds,
                    watchlistEntry = watchlistEntry,
                    watchProgress = progress,
                    downloadedEpisodeNumbers = downloads
                        .filter { it.animeId == animeId && it.downloadState == "COMPLETED" }
                        .map { it.episodeNumber }
                        .toSet(),
                    selectedAudio = if (effectiveAudio == AudioType.DUB && payload.anime.dubEpisodes == 0) {
                        AudioType.SUB
                    } else {
                        effectiveAudio
                    },
                    defaultQuality = prefs.defaultQuality,
                    serverMode = prefs.serverMode,
                    isEpisodesLoading = fetchState.isEpisodesLoading,
                    relatedLayoutMode = prefs.relatedLayoutMode,
                    summonRarityTitle = prefs.summonRarityTitles[animeId] ?: ShufflePreviewRegistry.getForAnime(animeId)
                )
            }
            else -> DetailUiState.Error(
                message = result.exceptionOrNull()?.message ?: "Failed to load anime details.",
                serverMode = prefs.serverMode
            )
        }
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = initialUiState
    )

    init {
        loadDetail()
        viewModelScope.launch {
            repository.liveDetailUpdates.collect { (updatedId, enriched) ->
                if (updatedId == animeId || enriched.anime.id == animeId) {
                    val currentPayload = detailFetchState.value.result?.getOrNull()
                    if (currentPayload == null || repository.isAnimeDetailDifferent(currentPayload, enriched)) {
                        detailFetchState.value = DetailFetchState(
                            result = Result.success(enriched),
                            isEpisodesLoading = false
                        )
                    }
                    isLoading.value = false
                }
            }
        }
    }

    fun loadDetail() {
        viewModelScope.launch {
            var shownCachedSnapshot = initialCachedDetail != null ||
                detailFetchState.value.result?.isSuccess == true
            if (!shownCachedSnapshot) {
                val cachedFull = repository.getCachedAnimeDetailFast(animeId)
                if (isUsableCachedDetail(cachedFull) && cachedFull != null) {
                    detailFetchState.value = DetailFetchState(
                        result = Result.success(cachedFull),
                        isEpisodesLoading = false
                    )
                    isLoading.value = false
                    shownCachedSnapshot = true
                } else {
                    isLoading.value = true
                }
            }

            launch {
                repository.getAnimeComments(animeId).onSuccess { resp ->
                    commentsState.value = resp.comments
                }
            }

            val detail = repository.getAnimeDetail(
                animeId = animeId,
                forceRefresh = repository.isDeviceOnline()
            )
            val currentPayload = detailFetchState.value.result?.getOrNull()
            if (detail.isSuccess) {
                val freshPayload = detail.getOrThrow()
                if (!shownCachedSnapshot || currentPayload == null ||
                    repository.isAnimeDetailDifferent(currentPayload, freshPayload)
                ) {
                    detailFetchState.value = DetailFetchState(
                        result = detail,
                        isEpisodesLoading = false
                    )
                } else {
                    detailFetchState.update { it.copy(isEpisodesLoading = false) }
                }
            } else if (!shownCachedSnapshot) {
                detailFetchState.value = DetailFetchState(
                    result = detail,
                    isEpisodesLoading = false
                )
            } else {
                detailFetchState.update { it.copy(isEpisodesLoading = false) }
            }
            isLoading.value = false
        }
    }

    fun addComment(content: String) {
        val clean = content.trim()
        if (clean.isEmpty()) return
        val newId = "local_${System.currentTimeMillis()}"
        val newComment = AnimeComment(
            id = newId,
            author = "You",
            avatarInitials = "AL",
            content = clean,
            timeAgo = "Just now",
            likes = 0,
            episodeTag = null
        )
        ownCommentIdsState.update { it + newId }
        commentsState.update { listOf(newComment) + it }
    }

    fun toggleCommentLike(commentId: String) {
        val alreadyLiked = commentId in likedCommentIdsState.value
        likedCommentIdsState.update { ids ->
            if (alreadyLiked) ids - commentId else ids + commentId
        }
        commentsState.update { list ->
            list.map { c ->
                if (c.id == commentId) {
                    c.copy(likes = if (alreadyLiked) (c.likes - 1).coerceAtLeast(0) else c.likes + 1)
                } else {
                    c
                }
            }
        }
    }

    fun deleteComment(commentId: String) {
        val target = commentsState.value.firstOrNull { it.id == commentId } ?: return
        val isOwn = commentId in ownCommentIdsState.value || target.author == "You"
        if (!isOwn) return
        commentsState.update { list -> list.filterNot { it.id == commentId } }
        ownCommentIdsState.update { it - commentId }
        likedCommentIdsState.update { it - commentId }
    }

    fun selectAudio(audioType: AudioType) {
        audioOverride.value = audioType
    }

    fun setWatchlistStatus(anime: AnimeDetail, status: WatchlistStatus) {
        viewModelScope.launch {
            repository.setWatchlistStatus(anime.toSummary(), status)
            val rarityTitle = (uiState.value as? DetailUiState.Success)?.summonRarityTitle
                ?: ShufflePreviewRegistry.getForAnime(anime.id)
            if (!rarityTitle.isNullOrBlank()) {
                repository.setSummonRarityTitle(anime.id, rarityTitle)
            }
        }
    }

    fun removeFromWatchlist() {
        viewModelScope.launch {
            repository.removeFromWatchlist(animeId)
        }
    }

    fun toggleDownloadEpisode(anime: AnimeDetail, episode: EpisodeItem, isDownloaded: Boolean, quality: VideoQuality) {
        viewModelScope.launch {
            val id = "${anime.id}_ep_${episode.number}"
            if (isDownloaded) {
                repository.removeDownload(id)
            } else {
                repository.saveEpisodeDownload(anime.toSummary(), episode, quality)
            }
        }
    }

    private var lastProbedEpisodeNumber: Int = -1

    fun probeDownloadOptions(
        episodeNumber: Int,
        preferredServerId: String = "",
        requestedAudio: String = "Sub"
    ) {
        downloadProbeJob?.cancel()
        val isEpisodeChanged = lastProbedEpisodeNumber != episodeNumber
        lastProbedEpisodeNumber = episodeNumber
        val cur = _downloadOptions.value
        val alreadyDirectInSession = !isEpisodeChanged &&
            preferredServerId.isNotBlank() &&
            !preferredServerId.startsWith("ondemand_", ignoreCase = true) &&
            cur.servers.any { it.id == preferredServerId && it.url.isNotBlank() }
        if (!alreadyDirectInSession) {
            _downloadOptions.update { it.copy(isProbing = true, isValidatingSubtitles = isEpisodeChanged) }
        }
        downloadProbeJob = viewModelScope.launch {
            try {
                repository.probeDownloadOptionsProgressive(
                    animeId = animeId,
                    episodeNumber = episodeNumber,
                    preferredServerId = preferredServerId,
                    requestedAudio = requestedAudio
                )
                    .catch {
                        _downloadOptions.update { it.copy(isProbing = false, isValidatingSubtitles = false) }
                    }
                    .collect { probed ->
                        _downloadOptions.value = probed
                    }
            } finally {
                _downloadOptions.update {
                    if (it.isProbing || it.isValidatingSubtitles) {
                        it.copy(isProbing = false, isValidatingSubtitles = false)
                    } else {
                        it
                    }
                }
            }
        }
    }

    fun downloadEpisodes(anime: AnimeDetail, episodes: List<EpisodeItem>, quality: VideoQuality) {
        val height = when (quality) {
            VideoQuality.P1080 -> 1080
            VideoQuality.P720 -> 720
            VideoQuality.P480 -> 480
            VideoQuality.P360 -> 360
            VideoQuality.AUTO -> 0
        }
        downloadEpisodesWithOptions(
            anime = anime,
            episodes = episodes,
            preferredServerId = "",
            audioType = "Sub",
            subtitleLanguage = "English",
            qualityLabel = quality.label,
            targetHeight = height
        )
    }

    fun downloadEpisodesWithOptions(
        anime: AnimeDetail,
        episodes: List<EpisodeItem>,
        preferredServerId: String,
        audioType: String,
        subtitleLanguage: String,
        qualityLabel: String,
        targetHeight: Int,
        subtitleTargets: List<DownloadSubtitleRequest> = emptyList(),
        probedEpisodeNumber: Int? = null
    ) {
        viewModelScope.launch {
            repository.downloadEpisodesWithOptions(
                anime = anime.toSummary(),
                episodes = episodes,
                preferredServerId = preferredServerId,
                audioType = audioType,
                subtitleLanguage = subtitleLanguage,
                qualityLabel = qualityLabel,
                targetHeight = targetHeight,
                subtitleTargets = subtitleTargets,
                probedEpisodeNumber = probedEpisodeNumber
            )
        }
    }

    fun restoreNormalServerAndReload() {
        viewModelScope.launch {
            repository.setServerMode(ServerMode.NORMAL)
            loadDetail()
        }
    }
}
