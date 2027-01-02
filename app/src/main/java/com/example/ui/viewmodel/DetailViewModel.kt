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
import com.example.data.model.CommentReply
import com.example.data.model.DownloadSubtitleRequest
import com.example.data.model.EpisodeItem
import com.example.data.model.GifItem
import com.example.data.model.LiveChatMessage
import com.example.data.model.MalCharacterItem
import com.example.data.model.ServerMode
import com.example.data.model.SharedAnimeCard
import com.example.data.model.StreamDownloadOptions
import com.example.data.model.VideoQuality
import com.example.data.model.WatchlistStatus
import com.example.data.local.ProfileNameValidator
import com.example.data.remote.comments.AniListCharacterCache
import com.example.data.remote.comments.LiveChatConnection
import com.example.data.remote.comments.LiveChatEvent
import com.example.data.remote.comments.ProfanityFilter
import com.example.data.remote.comments.ReservedNameFilter
import com.example.data.remote.comments.SafeGifFilter
import kotlinx.coroutines.delay
import com.example.data.repository.AniLabRepository
import com.example.ui.components.CommentTabMode
import com.example.ui.components.ShufflePreviewRegistry
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

@Immutable
data class GifPickerUiState(
    val isLoading: Boolean = false,
    val gifs: List<GifItem> = emptyList(),
    val selectedCategory: String = "happy",
    val keywordSearchEnabled: Boolean = false,
    val blockedNsfw: Boolean = false
)

@Immutable
data class CommentsExtrasState(
    val commentMode: CommentTabMode = CommentTabMode.LIVE,
    val totalCommentsCount: Int = 0,
    val liveMessages: List<LiveChatMessage> = emptyList(),
    val likedLiveIds: Set<String> = emptySet(),
    val ownLiveIds: Set<String> = emptySet(),
    val likedReplyIds: Set<String> = emptySet(),
    val ownReplyIds: Set<String> = emptySet(),
    val isLiveConnected: Boolean = false,
    val liveOnlineCount: Int = 0,
    val isBackendConfigured: Boolean = false,
    val currentUserId: String = "",
    val statusError: String? = null,
    val gifPicker: GifPickerUiState = GifPickerUiState(),
    val characters: List<MalCharacterItem> = emptyList(),
    val isCharactersLoading: Boolean = false,
    val selectedAvatarUrl: String = "",
    val selectedAvatarName: String = "",
    val isGifAllow: Boolean = true,
    val showBranding: Boolean = false,
    val isAnimeCommentsLoading: Boolean = false,
    val isLiveHistoryLoading: Boolean = false,
    val profileDisplayName: String = "",
    val commentPostSuccessNonce: Int = 0
)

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
        val summonRarityTitle: String? = null,
        val catalogSource: com.example.data.local.CatalogSource = com.example.data.local.CatalogSource.MIXED,
        val isSequelOrDerived: Boolean = false,
        val commentsExtras: CommentsExtrasState = CommentsExtrasState()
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

    private val initialClickedSummary = if (initialCachedDetail == null) {
        repository.peekSummaryItem(animeId)
    } else {
        null
    }

    private val initialPreviewDetail: com.example.data.model.AnimeDetail? = initialClickedSummary?.let { s ->
        com.example.data.model.AnimeDetail(
            id = s.id,
            title = s.title,
            japaneseTitle = s.japaneseTitle,
            synopsis = s.synopsis,
            posterKey = s.posterKey,
            bannerKey = s.bannerKey.ifBlank { s.posterKey },
            accentColor = s.accentColor,
            rating = s.rating,
            year = s.year,
            season = s.season,
            studio = s.studio,
            status = s.status,
            type = s.type,
            subEpisodes = s.subEpisodes,
            dubEpisodes = s.dubEpisodes,
            totalEpisodes = s.totalEpisodes,
            durationMinutes = s.durationMinutes,
            quality = s.quality,
            ageRating = s.ageRating,
            trendingRank = s.trendingRank,
            releaseDay = s.releaseDay,
            releaseTime = s.releaseTime,
            genres = s.genres,
            episodes = emptyList(),
            malId = s.malId,
            countryOfOrigin = s.countryOfOrigin,
            studios = s.studios,
            isAdult = s.isAdult
        )
    }

    private val detailFetchState = MutableStateFlow(
        DetailFetchState(
            result = initialCachedDetail?.let { Result.success(it) },
            isEpisodesLoading = initialCachedDetail == null
        )
    )
    private val commentsState = MutableStateFlow<List<AnimeComment>>(emptyList())
    private val likedCommentIdsState = MutableStateFlow<Set<String>>(emptySet())
    private val ownCommentIdsState = MutableStateFlow<Set<String>>(emptySet())
    private val commentsExtrasState = MutableStateFlow(CommentsExtrasState())
    private val isLoading = MutableStateFlow(initialCachedDetail == null && initialPreviewDetail == null)
    private val audioOverride = MutableStateFlow<AudioType?>(null)
    private var downloadProbeJob: Job? = null
    private var liveChatConnection: LiveChatConnection? = null
    private var gifFetchJob: Job? = null
    private var charactersLoadedForKey: String? = null
    private var charactersJob: Job? = null
    private var animeCommentsLoaded = false
    private var animeCommentsLoading = false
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
            summonRarityTitle = ShufflePreviewRegistry.getForAnime(animeId),
            isSequelOrDerived = repository.isSequelOrDerivedCached(
                payload.anime.id, payload.anime.malId, payload.anime.title, payload.anime.type
            )
        )
    } ?: initialPreviewDetail?.let { preview ->
        DetailUiState.Success(
            anime = preview,
            related = emptyList(),
            comments = emptyList(),
            likedCommentIds = emptySet(),
            ownCommentIds = emptySet(),
            watchlistEntry = null,
            watchProgress = null,
            downloadedEpisodeNumbers = emptySet(),
            selectedAudio = AudioType.SUB,
            defaultQuality = VideoQuality.AUTO,
            serverMode = ServerMode.NORMAL,
            isEpisodesLoading = true,
            relatedLayoutMode = RelatedLayoutMode.SLIDER,
            summonRarityTitle = ShufflePreviewRegistry.getForAnime(animeId),
            isSequelOrDerived = repository.isSequelOrDerivedCached(
                preview.id, preview.malId, preview.title, preview.type
            )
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
        audioOverride,
        commentsExtrasState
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
        val extras = (values[10] as CommentsExtrasState).copy(
            selectedAvatarUrl = prefs.commentAvatarUrl,
            selectedAvatarName = prefs.commentAvatarName,
            profileDisplayName = prefs.displayName
        )

        repository.syncInterceptorMode(prefs.serverMode)

        when {
            (loading || result == null) && initialPreviewDetail != null -> {
                val preview = initialPreviewDetail
                DetailUiState.Success(
                    anime = preview,
                    related = emptyList(),
                    comments = comments,
                    likedCommentIds = likedIds,
                    ownCommentIds = ownIds,
                    watchlistEntry = watchlistEntry,
                    watchProgress = progress,
                    downloadedEpisodeNumbers = emptySet(),
                    selectedAudio = audioChoice ?: prefs.defaultAudioType,
                    defaultQuality = prefs.defaultQuality,
                    serverMode = prefs.serverMode,
                    isEpisodesLoading = true,
                    relatedLayoutMode = prefs.relatedLayoutMode,
                    summonRarityTitle = prefs.summonRarityTitles[animeId] ?: ShufflePreviewRegistry.getForAnime(animeId),
                    catalogSource = prefs.catalogSource,
                    isSequelOrDerived = repository.isSequelOrDerivedCached(
                        preview.id, preview.malId, preview.title, preview.type
                    ),
                    commentsExtras = extras
                )
            }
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
                    summonRarityTitle = prefs.summonRarityTitles[animeId] ?: ShufflePreviewRegistry.getForAnime(animeId),
                    catalogSource = prefs.catalogSource,
                    isSequelOrDerived = repository.isSequelOrDerivedCached(
                        payload.anime.id, payload.anime.malId, payload.anime.title, payload.anime.type
                    ),
                    commentsExtras = extras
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
        loadAnimeCommentsIfNeeded()
        viewModelScope.launch {
            repository.isGifAllow.collect { allowed ->
                commentsExtrasState.update { it.copy(isGifAllow = allowed) }
            }
        }
        viewModelScope.launch {
            repository.showBranding.collect { enabled ->
                commentsExtrasState.update { it.copy(showBranding = enabled) }
            }
        }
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
                    if (commentsExtrasState.value.characters.isEmpty()) {
                        loadMalCharactersIfNeeded(enriched.anime.malId, enriched.anime.title)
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

            (initialCachedDetail?.anime ?: initialPreviewDetail)?.let { early ->
                loadMalCharactersIfNeeded(early.malId, early.title)
            }

            launch {
                val prefs = repository.preferencesFlow.first()
                val uid = repository.ensureCommentUserId()
                val configured = repository.commentsBackendClient.isConfigured(prefs.commentsBackendUrl)
                commentsExtrasState.update {
                    it.copy(isBackendConfigured = configured, currentUserId = uid)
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
                loadMalCharactersIfNeeded(freshPayload.anime.malId, freshPayload.anime.title)
            } else if (!shownCachedSnapshot) {
                detailFetchState.value = DetailFetchState(
                    result = detail,
                    isEpisodesLoading = false
                )
            } else {
                detailFetchState.update { it.copy(isEpisodesLoading = false) }
                currentPayload?.let { loadMalCharactersIfNeeded(it.anime.malId, it.anime.title) }
            }
            isLoading.value = false
        }
    }

    private fun resolveAniListId(): Int? = when {
        animeId.startsWith("al_") -> animeId.removePrefix("al_").toIntOrNull()
        animeId.startsWith("anilist_") -> animeId.removePrefix("anilist_").toIntOrNull()
        animeId.startsWith("mal_") -> null
        else -> animeId.toIntOrNull()
    }?.takeIf { it > 0 }

    private fun loadMalCharactersIfNeeded(malId: Int?, title: String) {
        val anilistId = resolveAniListId()
        val cached = AniListCharacterCache.peek(malId = malId, anilistId = anilistId, title = title)
        if (!cached.isNullOrEmpty()) {
            val key = "${malId ?: 0}_${anilistId ?: 0}_${title.trim()}"
            charactersLoadedForKey = key
            commentsExtrasState.update { it.copy(characters = cached, isCharactersLoading = false) }
            return
        }
        val key = "${malId ?: 0}_${anilistId ?: 0}_${title.trim()}"
        if (charactersLoadedForKey == key) return
        if ((malId == null || malId <= 0) && anilistId == null && title.isBlank()) return
        charactersLoadedForKey = key
        charactersJob?.cancel()
        charactersJob = viewModelScope.launch {
            commentsExtrasState.update { it.copy(isCharactersLoading = true) }
            val list = repository.fetchMalCharacters(
                malId = malId,
                fallbackTitle = title,
                anilistId = anilistId
            )
            if (list.isEmpty() && charactersLoadedForKey == key) {
                charactersLoadedForKey = null
            }
            commentsExtrasState.update {
                it.copy(
                    characters = list.ifEmpty { it.characters },
                    isCharactersLoading = false
                )
            }
        }
    }

    private fun loadAnimeCommentsIfNeeded() {
        if (animeCommentsLoaded || animeCommentsLoading) return
        animeCommentsLoading = true
        commentsExtrasState.update { it.copy(isAnimeCommentsLoading = true) }
        viewModelScope.launch {
            try {
                repository.getAnimeComments(animeId).onSuccess { resp ->
                    animeCommentsLoaded = true
                    commentsState.value = resp.comments
                    likedCommentIdsState.value = resp.likedCommentIds.toSet()
                    commentsExtrasState.update {
                        it.copy(totalCommentsCount = maxOf(resp.totalCount, resp.comments.size))
                    }
                }
            } finally {
                animeCommentsLoading = false
                commentsExtrasState.update { it.copy(isAnimeCommentsLoading = false) }
            }
        }
    }

    fun saveCommentDisplayName(raw: String, onSaved: (() -> Unit)? = null) {
        val cleaned = ProfileNameValidator.sanitizeInput(raw).trim()
        val error = ProfileNameValidator.validationError(cleaned)
        if (error != null) {
            commentsExtrasState.update { it.copy(statusError = error) }
            return
        }
        viewModelScope.launch {
            repository.setDisplayName(cleaned)
            commentsExtrasState.update {
                it.copy(profileDisplayName = cleaned, statusError = null)
            }
            onSaved?.invoke()
        }
    }

    fun setChatCharacterAvatar(character: MalCharacterItem) {
        viewModelScope.launch {
            repository.setCommentCharacterAvatar(character.name, character.imageUrl)
            commentsExtrasState.update {
                it.copy(
                    selectedAvatarUrl = character.imageUrl,
                    selectedAvatarName = character.name
                )
            }
        }
    }

    fun switchCommentMode(mode: CommentTabMode) {
        commentsExtrasState.update { it.copy(commentMode = mode, statusError = null) }
        if (mode == CommentTabMode.LIVE) {
            ensureLiveChatConnected()
        } else {
            loadAnimeCommentsIfNeeded()
        }
    }

    fun onCommentsTabOpened() {
        if (commentsExtrasState.value.commentMode == CommentTabMode.LIVE) {
            ensureLiveChatConnected()
        } else {
            loadAnimeCommentsIfNeeded()
        }
    }

    fun clearCommentError() {
        commentsExtrasState.update { it.copy(statusError = null) }
    }

    fun ensureLiveChatConnected() {
        if (liveChatConnection != null) return
        viewModelScope.launch {
            val prefs = repository.preferencesFlow.first()
            val configured = repository.commentsBackendClient.isConfigured(prefs.commentsBackendUrl)
            val uid = repository.ensureCommentUserId()
            commentsExtrasState.update {
                it.copy(
                    isBackendConfigured = configured,
                    currentUserId = uid,
                    isLiveHistoryLoading = configured && it.liveMessages.isEmpty()
                )
            }
            if (!configured) return@launch
            liveChatConnection = repository.connectGlobalLiveChat { event ->
                when (event) {
                    is LiveChatEvent.Connected -> {
                        commentsExtrasState.update { it.copy(isLiveConnected = true, statusError = null) }
                    }
                    is LiveChatEvent.History -> {
                        commentsExtrasState.update {
                            it.copy(
                                isLiveConnected = true,
                                isLiveHistoryLoading = false,
                                liveMessages = event.messages.take(300),
                                liveOnlineCount = event.onlineCount
                            )
                        }
                    }
                    is LiveChatEvent.NewMessage -> {
                        commentsExtrasState.update { state ->
                            val updated = (listOf(event.message) + state.liveMessages)
                                .distinctBy { it.id }
                                .take(300)
                            state.copy(
                                isLiveHistoryLoading = false,
                                liveMessages = updated,
                                liveOnlineCount = event.onlineCount
                            )
                        }
                    }
                    is LiveChatEvent.LikeUpdated -> {
                        commentsExtrasState.update { state ->
                            state.copy(
                                liveMessages = state.liveMessages.map { m ->
                                    if (m.id == event.messageId) m.copy(likes = event.likes) else m
                                }
                            )
                        }
                    }
                    is LiveChatEvent.Deleted -> {
                        val toRemove = (event.deletedIds + event.messageId).toSet()
                        commentsExtrasState.update { state ->
                            state.copy(
                                liveMessages = state.liveMessages.filterNot { it.id in toRemove },
                                ownLiveIds = state.ownLiveIds - toRemove,
                                likedLiveIds = state.likedLiveIds - toRemove
                            )
                        }
                    }
                    is LiveChatEvent.Error -> {
                        commentsExtrasState.update {
                            it.copy(isLiveHistoryLoading = false, statusError = event.message)
                        }
                    }
                    is LiveChatEvent.Disconnected -> {
                        liveChatConnection = null
                        commentsExtrasState.update {
                            it.copy(isLiveConnected = false, isLiveHistoryLoading = false)
                        }
                    }
                }
            }
        }
    }

    fun sendLiveMessage(
        content: String,
        gifUrl: String? = null,
        replyTo: LiveChatMessage? = null,
        attachAnimeCard: SharedAnimeCard? = null
    ) {
        val clean = content.trim()
        val safeGif = gifUrl?.takeIf { SafeGifFilter.isSafeGifUrl(it) }
        if (!gifUrl.isNullOrBlank() && safeGif == null) {
            commentsExtrasState.update { it.copy(statusError = "Only SFW GIFs from approved providers are allowed.") }
            return
        }
        if (clean.isNotEmpty() && ProfanityFilter.containsProfanity(clean)) {
            commentsExtrasState.update { it.copy(statusError = "Please keep chat respectful — profanity is not allowed.") }
            return
        }
        if (clean.isEmpty() && safeGif == null) return

        viewModelScope.launch {
            val prefs = repository.preferencesFlow.first()
            if (ReservedNameFilter.isPlaceholderOrEmpty(prefs.displayName)) {
                commentsExtrasState.update { it.copy(statusError = "Please set a username before commenting.") }
                return@launch
            }
            val uid = repository.ensureCommentUserId()
            val author = repository.resolveCommentAuthor(prefs)
            if (ReservedNameFilter.isReserved(author)) {
                commentsExtrasState.update { it.copy(statusError = "That username is reserved. Please pick another name.") }
                return@launch
            }
            val initials = author.split(" ").filter { it.isNotBlank() }.take(2)
                .joinToString("") { it.first().uppercase() }.ifBlank { "AL" }
            val replyPreview = replyTo?.let {
                it.content.ifBlank { if (!it.gifUrl.isNullOrBlank()) "[GIF]" else "" }.take(80)
            }
            val avatarUrl = prefs.commentAvatarUrl.takeIf { SafeGifFilter.isSafeMalAvatarUrl(it) }
            val configured = repository.commentsBackendClient.isConfigured(prefs.commentsBackendUrl)
            if (configured) {
                var conn = liveChatConnection
                var sent = conn?.sendMessage(
                    userId = uid,
                    author = author,
                    avatarUrl = avatarUrl,
                    content = clean,
                    gifUrl = safeGif,
                    replyToId = replyTo?.id,
                    replyToAuthor = replyTo?.author,
                    replyToPreview = replyPreview,
                    attachedAnime = attachAnimeCard
                ) ?: false

                if (!sent) {
                    commentsExtrasState.update { it.copy(statusError = "Reconnecting and retrying...") }
                    liveChatConnection = null
                    ensureLiveChatConnected()
                    var attempt = 0
                    while (attempt < 9 && !sent) {
                        delay(200L)
                        conn = liveChatConnection
                        if (conn != null && commentsExtrasState.value.isLiveConnected) {
                            sent = conn.sendMessage(
                                userId = uid,
                                author = author,
                                avatarUrl = avatarUrl,
                                content = clean,
                                gifUrl = safeGif,
                                replyToId = replyTo?.id,
                                replyToAuthor = replyTo?.author,
                                replyToPreview = replyPreview,
                                attachedAnime = attachAnimeCard
                            )
                        }
                        attempt++
                    }
                }

                if (sent) {
                    commentsExtrasState.update {
                        it.copy(
                            statusError = null,
                            commentPostSuccessNonce = if (replyTo == null) it.commentPostSuccessNonce + 1 else it.commentPostSuccessNonce
                        )
                    }
                } else {
                    commentsExtrasState.update { it.copy(statusError = "Could not send message. Please try again.") }
                }
                return@launch
            }

            // Local preview mode until Cloudflare Worker URL is configured in Profile
            val localMsg = LiveChatMessage(
                id = "live_local_${System.currentTimeMillis()}",
                userId = uid,
                author = author,
                avatarInitials = initials,
                content = clean,
                timeAgo = "Just now",
                likes = 0,
                gifUrl = safeGif,
                replyToId = replyTo?.id,
                replyToAuthor = replyTo?.author,
                replyToPreview = replyPreview,
                attachedAnime = attachAnimeCard,
                createdAtMs = System.currentTimeMillis(),
                avatarUrl = avatarUrl
            )
            commentsExtrasState.update { state ->
                state.copy(
                    statusError = null,
                    ownLiveIds = state.ownLiveIds + localMsg.id,
                    liveMessages = (listOf(localMsg) + state.liveMessages).take(300),
                    commentPostSuccessNonce = if (replyTo == null) state.commentPostSuccessNonce + 1 else state.commentPostSuccessNonce
                )
            }
        }
    }

    fun toggleLiveLike(messageId: String) {
        val alreadyLiked = messageId in commentsExtrasState.value.likedLiveIds
        commentsExtrasState.update { state ->
            state.copy(
                likedLiveIds = if (alreadyLiked) state.likedLiveIds - messageId else state.likedLiveIds + messageId,
                liveMessages = state.liveMessages.map { m ->
                    if (m.id == messageId) {
                        m.copy(likes = if (alreadyLiked) (m.likes - 1).coerceAtLeast(0) else m.likes + 1)
                    } else m
                }
            )
        }
        viewModelScope.launch {
            val uid = repository.ensureCommentUserId()
            liveChatConnection?.toggleLike(uid, messageId)
        }
    }

    fun deleteLiveMessage(messageId: String) {
        commentsExtrasState.update { state ->
            val toRemove = collectLiveDescendantIds(state.liveMessages, messageId)
            state.copy(
                liveMessages = state.liveMessages.filterNot { it.id in toRemove },
                ownLiveIds = state.ownLiveIds - toRemove,
                likedLiveIds = state.likedLiveIds - toRemove
            )
        }
        viewModelScope.launch {
            val uid = repository.ensureCommentUserId()
            liveChatConnection?.deleteMessage(uid, messageId)
        }
    }

    private fun collectLiveDescendantIds(messages: List<LiveChatMessage>, rootId: String): Set<String> {
        val toDelete = linkedSetOf(rootId)
        val queue = ArrayDeque<String>()
        queue.add(rootId)
        while (queue.isNotEmpty()) {
            val parentId = queue.removeFirst()
            for (msg in messages) {
                if (msg.replyToId == parentId && toDelete.add(msg.id)) {
                    queue.add(msg.id)
                }
            }
        }
        return toDelete
    }

    fun loadGifs(category: String = commentsExtrasState.value.gifPicker.selectedCategory, query: String = "") {
        gifFetchJob?.cancel()
        gifFetchJob = viewModelScope.launch {
            commentsExtrasState.update {
                it.copy(
                    gifPicker = it.gifPicker.copy(
                        isLoading = true,
                        selectedCategory = category,
                        blockedNsfw = false
                    )
                )
            }
            val result = repository.fetchSfwGifs(category = category, query = query)
            commentsExtrasState.update {
                it.copy(
                    gifPicker = it.gifPicker.copy(
                        isLoading = false,
                        gifs = result.gifs,
                        keywordSearchEnabled = result.keywordSearchEnabled,
                        blockedNsfw = result.blockedNsfw
                    )
                )
            }
        }
    }

    fun addComment(
        content: String,
        gifUrl: String? = null,
        parentCommentId: String? = null,
        replyToAuthor: String? = null
    ) {
        val clean = content.trim()
        val safeGif = gifUrl?.takeIf { SafeGifFilter.isSafeGifUrl(it) }
        if (!gifUrl.isNullOrBlank() && safeGif == null) {
            commentsExtrasState.update { it.copy(statusError = "Only SFW GIFs from approved providers are allowed.") }
            return
        }
        if (clean.isNotEmpty() && ProfanityFilter.containsProfanity(clean)) {
            commentsExtrasState.update { it.copy(statusError = "Please keep chat respectful — profanity is not allowed.") }
            return
        }
        if (clean.isEmpty() && safeGif == null) return

        viewModelScope.launch {
            val prefs = repository.preferencesFlow.first()
            if (ReservedNameFilter.isPlaceholderOrEmpty(prefs.displayName)) {
                commentsExtrasState.update { it.copy(statusError = "Please set a username before commenting.") }
                return@launch
            }
            val author = repository.resolveCommentAuthor(prefs)
            if (ReservedNameFilter.isReserved(author)) {
                commentsExtrasState.update { it.copy(statusError = "That username is reserved. Please pick another name.") }
                return@launch
            }
            val initials = author.split(" ").filter { it.isNotBlank() }.take(2)
                .joinToString("") { it.first().uppercase() }.ifBlank { "AL" }
            val remote = repository.postAnimeComment(
                animeId = animeId,
                content = clean,
                gifUrl = safeGif,
                parentCommentId = parentCommentId,
                replyToAuthor = replyToAuthor
            )
            if (remote != null) {
                if (remote.isSuccess) {
                    val posted = remote.getOrThrow()
                    commentsExtrasState.update { it.copy(statusError = null) }
                    if (parentCommentId == null) {
                        ownCommentIdsState.update { it + posted.id }
                        commentsState.update { listOf(posted) + it }
                    } else {
                        val replyObj = CommentReply(
                            id = posted.id,
                            author = posted.author,
                            avatarInitials = posted.avatarInitials,
                            content = posted.content,
                            timeAgo = posted.timeAgo,
                            likes = 0,
                            gifUrl = posted.gifUrl,
                            replyToAuthor = replyToAuthor,
                            userId = posted.userId,
                            createdAtMs = posted.createdAtMs,
                            avatarUrl = posted.avatarUrl
                        )
                        commentsExtrasState.update { it.copy(ownReplyIds = it.ownReplyIds + replyObj.id) }
                        commentsState.update { list ->
                            list.map { c ->
                                if (c.id == parentCommentId) c.copy(replies = c.replies + replyObj) else c
                            }
                        }
                    }
                    commentsExtrasState.update {
                        it.copy(
                            totalCommentsCount = it.totalCommentsCount + 1,
                            commentPostSuccessNonce = if (parentCommentId == null) it.commentPostSuccessNonce + 1 else it.commentPostSuccessNonce
                        )
                    }
                } else {
                    commentsExtrasState.update {
                        it.copy(statusError = remote.exceptionOrNull()?.message ?: "Could not post comment")
                    }
                }
                return@launch
            }

            // Local fallback when Cloudflare Worker isn't configured yet
            val avatarUrl = prefs.commentAvatarUrl.takeIf { SafeGifFilter.isSafeMalAvatarUrl(it) }
            val newId = "local_${System.currentTimeMillis()}"
            if (parentCommentId == null) {
                val newComment = AnimeComment(
                    id = newId,
                    author = author,
                    avatarInitials = initials,
                    content = clean,
                    timeAgo = "Just now",
                    likes = 0,
                    episodeTag = null,
                    gifUrl = safeGif,
                    createdAtMs = System.currentTimeMillis(),
                    avatarUrl = avatarUrl
                )
                ownCommentIdsState.update { it + newId }
                commentsState.update { listOf(newComment) + it }
            } else {
                val newReply = CommentReply(
                    id = newId,
                    author = author,
                    avatarInitials = initials,
                    content = clean,
                    timeAgo = "Just now",
                    likes = 0,
                    gifUrl = safeGif,
                    replyToAuthor = replyToAuthor,
                    createdAtMs = System.currentTimeMillis(),
                    avatarUrl = avatarUrl
                )
                commentsExtrasState.update { it.copy(ownReplyIds = it.ownReplyIds + newId) }
                commentsState.update { list ->
                    list.map { c ->
                        if (c.id == parentCommentId) c.copy(replies = c.replies + newReply) else c
                    }
                }
            }
            commentsExtrasState.update {
                it.copy(
                    statusError = null,
                    totalCommentsCount = maxOf(it.totalCommentsCount + 1, commentsState.value.size),
                    commentPostSuccessNonce = if (parentCommentId == null) it.commentPostSuccessNonce + 1 else it.commentPostSuccessNonce
                )
            }
        }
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
        viewModelScope.launch {
            repository.toggleAnimeCommentLike(animeId, commentId)?.onSuccess { (liked, count) ->
                likedCommentIdsState.update { ids -> if (liked) ids + commentId else ids - commentId }
                commentsState.update { list ->
                    list.map { c -> if (c.id == commentId) c.copy(likes = count) else c }
                }
            }
        }
    }

    fun toggleReplyLike(parentCommentId: String, replyId: String) {
        val alreadyLiked = replyId in commentsExtrasState.value.likedReplyIds
        commentsExtrasState.update { state ->
            state.copy(likedReplyIds = if (alreadyLiked) state.likedReplyIds - replyId else state.likedReplyIds + replyId)
        }
        commentsState.update { list ->
            list.map { c ->
                if (c.id == parentCommentId) {
                    c.copy(
                        replies = c.replies.map { r ->
                            if (r.id == replyId) {
                                r.copy(likes = if (alreadyLiked) (r.likes - 1).coerceAtLeast(0) else r.likes + 1)
                            } else r
                        }
                    )
                } else c
            }
        }
        viewModelScope.launch {
            repository.toggleAnimeCommentLike(animeId, replyId)?.onSuccess { (liked, count) ->
                commentsExtrasState.update { state ->
                    state.copy(likedReplyIds = if (liked) state.likedReplyIds + replyId else state.likedReplyIds - replyId)
                }
                commentsState.update { list ->
                    list.map { c ->
                        if (c.id == parentCommentId) {
                            c.copy(replies = c.replies.map { r -> if (r.id == replyId) r.copy(likes = count) else r })
                        } else c
                    }
                }
            }
        }
    }

    fun deleteComment(commentId: String) {
        val target = commentsState.value.firstOrNull { it.id == commentId } ?: return
        val uid = commentsExtrasState.value.currentUserId
        val isOwn = commentId in ownCommentIdsState.value ||
            target.author == "You" ||
            (uid.isNotBlank() && target.userId == uid)
        if (!isOwn) return
        val replyIds = target.replies.map { it.id }.toSet()
        val removedCount = 1 + replyIds.size
        commentsState.update { list -> list.filterNot { it.id == commentId } }
        ownCommentIdsState.update { it - commentId }
        likedCommentIdsState.update { it - commentId }
        commentsExtrasState.update {
            it.copy(
                ownReplyIds = it.ownReplyIds - replyIds,
                likedReplyIds = it.likedReplyIds - replyIds,
                totalCommentsCount = (it.totalCommentsCount - removedCount).coerceAtLeast(0)
            )
        }
        viewModelScope.launch {
            repository.deleteAnimeComment(animeId, commentId)
        }
    }

    fun deleteReply(parentCommentId: String, replyId: String) {
        commentsState.update { list ->
            list.map { c ->
                if (c.id == parentCommentId) {
                    c.copy(replies = c.replies.filterNot { it.id == replyId })
                } else c
            }
        }
        commentsExtrasState.update {
            it.copy(
                ownReplyIds = it.ownReplyIds - replyId,
                likedReplyIds = it.likedReplyIds - replyId,
                totalCommentsCount = (it.totalCommentsCount - 1).coerceAtLeast(0)
            )
        }
        viewModelScope.launch {
            repository.deleteAnimeComment(animeId, replyId)
        }
    }

    fun reportComment(commentId: String) {
        viewModelScope.launch {
            val res = repository.reportAnimeComment(animeId, commentId)
            commentsExtrasState.update {
                it.copy(
                    statusError = if (res == null || res.isSuccess) {
                        "Comment reported. Thank you for helping keep chat safe."
                    } else {
                        "Could not report comment right now."
                    }
                )
            }
        }
    }

    override fun onCleared() {
        liveChatConnection?.close()
        liveChatConnection = null
        super.onCleared()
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

    suspend fun fetchTitleLogoUrl(animeId: String, malId: Int? = null): String? =
        repository.fetchTitleLogoUrlById(animeId = animeId, malId = malId)

    fun restoreNormalServerAndReload() {
        viewModelScope.launch {
            repository.setServerMode(ServerMode.NORMAL)
            loadDetail()
        }
    }
}
