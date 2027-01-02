package com.example.data.repository

import android.content.Context
import com.example.data.download.HlsEpisodeDownloader
import com.example.data.local.AniLabDatabase
import com.example.data.local.CachedAnimeDetailEntity
import com.example.data.local.CachedHomeFeedEntity
import com.example.data.local.CatalogSource
import com.example.data.local.DownloadEntity
import com.example.data.local.SearchHistoryEntity
import com.example.data.local.UserPreferences
import com.example.data.local.UserPreferencesRepository
import com.example.data.local.WatchProgressEntity
import com.example.data.local.WatchlistEntity
import com.example.data.model.AnimeDetail
import com.example.data.model.AnimeDetailResponse
import com.example.data.model.AnimeItem
import com.example.data.model.AudioType
import com.example.data.model.CatalogResponse
import com.example.data.model.CommentsResponse
import com.example.data.model.DownloadSubtitleRequest
import com.example.data.model.EpisodeItem
import com.example.data.model.EpisodeStreamResponse
import com.example.data.model.HomeFeedResponse
import com.example.data.model.NotificationsResponse
import com.example.data.model.ScheduleResponse
import com.example.data.model.ServerErrorResponse
import com.example.data.model.ServerMode
import com.example.data.model.SortOption
import com.example.data.model.StreamDownloadOptions
import com.example.data.model.StreamServer
import com.example.data.model.SubtitleTrack
import com.example.data.model.VideoQuality
import com.example.data.model.WatchlistStatus
import com.example.data.download.SubtitleDownloadTarget
import com.example.data.model.HomeSectionBlock
import com.example.data.player.StreamPlaylistParser
import com.example.data.player.SubtitleValidator
import com.example.data.player.VttSubtitleParser
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.last
import com.example.BuildConfig
import com.example.data.remote.AnnouncementPayload
import com.example.data.remote.HomeMixedOrder
import com.example.data.remote.NetworkModule
import com.example.data.remote.NetworkTimeZoneResolver
import com.example.data.remote.RemoteConfigService
import com.example.data.remote.RemoteGateResult
import com.example.data.remote.RemoteHomeConfigParser
import com.example.data.remote.RemoteHomeConfigRepository
import com.example.data.remote.UpdaterConfigResponse
import com.example.data.remote.anilist.AniListGraphQlClient
import com.example.data.remote.anilist.AniListMapper
import com.example.data.remote.anilist.AniZipEpisodeClient
import com.example.data.remote.anilist.MalApiClient
import com.example.data.remote.providers.NativeProviderResult
import com.example.data.remote.providers.StreamAggregatorRepository
import com.example.data.remote.sync.AniListSyncClient
import com.example.data.remote.sync.MalListSyncClient
import com.example.data.testapi.AnifamTestApiDataSource
import com.example.util.NetworkUtils
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import retrofit2.HttpException
import java.io.File
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

data class DownloadToastEvent(
    val id: Long,
    val title: String,
    val subtitle: String
)

class AniLabRepository(context: Context) {

    private val appContext = context.applicationContext
    private val networkModule = NetworkModule(appContext)
    private val api = networkModule.apiService
    private val testApiDataSource = AnifamTestApiDataSource(appContext, networkModule.moshi)
    private val remoteConfigService = RemoteConfigService(networkModule.mediaOkHttpClient, networkModule.moshi)
    private val remoteHomeConfigRepo = RemoteHomeConfigRepository(remoteConfigService)
    private val dao = AniLabDatabase.getInstance(appContext).aniLabDao()
    private val prefsRepo = UserPreferencesRepository(appContext)
    private val hlsDownloader = HlsEpisodeDownloader(appContext, networkModule.mediaOkHttpClient)
    private val titleLogoUrlCache = ConcurrentHashMap<String, String>()

    private val aniZipClient = AniZipEpisodeClient(networkModule.mediaOkHttpClient)
    private val malApiClient = MalApiClient(networkModule.mediaOkHttpClient)
    private val aniListClient = AniListGraphQlClient(networkModule.mediaOkHttpClient, aniZipClient, malApiClient)
    private val malSyncClient = MalListSyncClient(networkModule.mediaOkHttpClient, aniListClient)
    private val aniListSyncClient = AniListSyncClient(aniListClient)
    private val streamAggregator = StreamAggregatorRepository(
        okHttpClient = networkModule.mediaOkHttpClient,
        aniListClient = aniListClient,
        useAnililiBackend = true
    )
    private val homeFeedAdapter = networkModule.moshi.adapter(HomeFeedResponse::class.java)
    private val detailResponseAdapter = networkModule.moshi.adapter(AnimeDetailResponse::class.java)
    private val downloadExtraHeaders = ConcurrentHashMap<String, Map<String, String>>()
    private val downloadPlaylistKeys = ConcurrentHashMap<String, String>()
    private val downloadSubtitleSources = ConcurrentHashMap<String, Pair<String, Map<String, String>>>()
    private val downloadSubtitleBatchSpecs = ConcurrentHashMap<String, Pair<Int?, List<DownloadSubtitleRequest>>>()
    private val downloadResolvedTargets = ConcurrentHashMap<String, List<SubtitleDownloadTarget>>()
    private val downloadProbeSessions = ConcurrentHashMap<String, DownloadProbeSession>()

    private val playerAudioTrackCache = ConcurrentHashMap<String, List<com.example.data.model.DetectedAudioOption>>()
    private val serverAudioTrackCache = ConcurrentHashMap<String, List<com.example.data.model.DetectedAudioOption>>()
    private val playerSubtitleCache = ConcurrentHashMap<String, List<SubtitleTrack>>()

    init {
        com.example.data.remote.providers.FlixcloudResolver.attachContext(appContext)
        com.anilili.data.AppGraph.attachAniList(aniListClient)
    }

    fun cachePlayerAudioTracks(
        animeId: String,
        episodeNumber: Int,
        tracks: List<com.example.data.model.DetectedAudioOption>
    ) {
        if (tracks.isEmpty()) return
        val key = "$animeId:$episodeNumber"
        val existing = playerAudioTrackCache[key].orEmpty()
        playerAudioTrackCache[key] = StreamPlaylistParser.mergeAudioOptions(existing, tracks)
    }

    fun getCachedPlayerAudioTracks(
        animeId: String,
        episodeNumber: Int
    ): List<com.example.data.model.DetectedAudioOption> =
        playerAudioTrackCache["$animeId:$episodeNumber"].orEmpty()

    fun cachePlayerSubtitles(
        animeId: String,
        episodeNumber: Int,
        tracks: List<SubtitleTrack>
    ) {
        val usable = tracks.filter { !it.code.equals("OFF", true) && it.url.isNotBlank() }
        if (usable.isEmpty()) return
        val key = "$animeId:$episodeNumber"
        val existing = playerSubtitleCache[key].orEmpty()
        playerSubtitleCache[key] = mergeUniqueSubtitles(existing, usable)
    }

    fun getCachedPlayerSubtitles(
        animeId: String,
        episodeNumber: Int
    ): List<SubtitleTrack> =
        playerSubtitleCache["$animeId:$episodeNumber"].orEmpty()

    internal fun mergeUniqueSubtitles(
        base: List<SubtitleTrack>,
        extra: List<SubtitleTrack>
    ): List<SubtitleTrack> {
        return (base + extra)
            .filter { !it.code.equals("OFF", ignoreCase = true) && it.url.isNotBlank() }
            .distinctBy { VttSubtitleParser.normalizeSubtitleUrl(it.url).ifBlank { "${it.code}|${it.language}" } }
    }

    private data class DownloadProbeSession(
        val directServers: List<StreamServer>,
        val onDemandServers: List<StreamServer>,
        val subtitles: List<SubtitleTrack>,
        val triedProviderIds: Set<String>,
        val probedHlsUrls: Set<String> = emptySet(),
        val hasDubAvailable: Boolean = false,
        val audioOptions: List<com.example.data.model.DetectedAudioOption> = emptyList(),
        val timestampMs: Long = System.currentTimeMillis()
    )

    private val downloadScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val activeDownloadJobs = ConcurrentHashMap<String, Job>()
    private val toastIdGenerator = AtomicLong(0L)
    private val _downloadToastEvents = MutableSharedFlow<DownloadToastEvent>(extraBufferCapacity = 16)
    val downloadToastEvents: SharedFlow<DownloadToastEvent> = _downloadToastEvents.asSharedFlow()

    private val _liveHomeFeedUpdates = MutableSharedFlow<HomeFeedResponse>(extraBufferCapacity = 8)
    val liveHomeFeedUpdates: SharedFlow<HomeFeedResponse> = _liveHomeFeedUpdates.asSharedFlow()

    private val _liveDetailUpdates = MutableSharedFlow<Pair<String, AnimeDetailResponse>>(extraBufferCapacity = 16)
    val liveDetailUpdates: SharedFlow<Pair<String, AnimeDetailResponse>> = _liveDetailUpdates.asSharedFlow()

    private val _liveStreamUpdates = MutableSharedFlow<EpisodeStreamResponse>(extraBufferCapacity = 16)
    val liveStreamUpdates: SharedFlow<EpisodeStreamResponse> = _liveStreamUpdates.asSharedFlow()

    private val gateMutex = Mutex()
    private val _remoteGateState = MutableStateFlow<RemoteGateResult?>(null)
    val remoteGateState: StateFlow<RemoteGateResult?> = _remoteGateState.asStateFlow()
    private val _isGifAllow = MutableStateFlow(true)
    val isGifAllow: StateFlow<Boolean> = _isGifAllow.asStateFlow()
    private val _showBranding = MutableStateFlow(false)
    val showBranding: StateFlow<Boolean> = _showBranding.asStateFlow()
    private val _showSliderTitleArt = MutableStateFlow(com.example.util.TvUtils.isAndroidTv(appContext))
    val showSliderTitleArt: StateFlow<Boolean> = _showSliderTitleArt.asStateFlow()
    @Volatile private var currentHomeMixedOrder: HomeMixedOrder = HomeMixedOrder.NORMAL
    @Volatile private var remoteAniListConfigUrl: String? = null
    @Volatile private var remoteMalConfigUrl: String? = null

    val commentsBackendClient = com.example.data.remote.comments.CommentsBackendClient()

    private fun emitDownloadToast(title: String, subtitle: String) {
        _downloadToastEvents.tryEmit(
            DownloadToastEvent(
                id = toastIdGenerator.incrementAndGet(),
                title = title,
                subtitle = subtitle
            )
        )
    }

    val mediaOkHttpClient: OkHttpClient
        get() = networkModule.mediaOkHttpClient

    @Volatile
    private var useTestApiCached: Boolean = false

    @Volatile
    private var cachedNormalHomeFeed: HomeFeedResponse? = null

    @Volatile
    private var lastGoodMixedMal: HomeFeedResponse? = null

    @Volatile
    private var lastGoodMixedAni: HomeFeedResponse? = null

    private val lastCachedBySource = java.util.concurrent.ConcurrentHashMap<CatalogSource, HomeFeedResponse>()
    private val homeFeedFetchMutex = Mutex()

    @Volatile
    private var cachedContinueWatching: List<WatchProgressEntity> = emptyList()

    @Volatile
    private var cachedWatchlistIds: Set<String> = emptySet()

    private fun homeCacheKey(source: CatalogSource): String =
        "home_${source.name.lowercase(Locale.US)}"

    private fun indexFeedSummaries(feed: HomeFeedResponse) {
        feed.spotlight.forEach(AniListMapper::cacheSummaryIfAbsent)
        feed.trending.forEach(AniListMapper::cacheSummaryIfAbsent)
        feed.latestEpisodes.forEach(AniListMapper::cacheSummaryIfAbsent)
        feed.topAiring.forEach(AniListMapper::cacheSummaryIfAbsent)
        feed.popularMovies.forEach(AniListMapper::cacheSummaryIfAbsent)
        feed.top100Mal.forEach(AniListMapper::cacheSummaryIfAbsent)
        feed.topTvSeries.forEach(AniListMapper::cacheSummaryIfAbsent)
        feed.seasonalAnime.forEach(AniListMapper::cacheSummaryIfAbsent)
        feed.topUpcoming.forEach(AniListMapper::cacheSummaryIfAbsent)
        feed.topOva.forEach(AniListMapper::cacheSummaryIfAbsent)
        feed.topSpecials.forEach(AniListMapper::cacheSummaryIfAbsent)
        feed.personalizedSuggestions.forEach(AniListMapper::cacheSummaryIfAbsent)
        feed.customSections.forEach { it.items.forEach(AniListMapper::cacheSummaryIfAbsent) }
    }

    private fun isSubstantialHomeFeed(feed: HomeFeedResponse?): Boolean {
        if (feed == null) return false
        return feed.spotlight.isNotEmpty() ||
            feed.trending.isNotEmpty() ||
            feed.latestEpisodes.isNotEmpty() ||
            feed.topTvSeries.isNotEmpty() ||
            feed.seasonalAnime.isNotEmpty() ||
            feed.popularMovies.isNotEmpty() ||
            feed.customSections.any { it.items.isNotEmpty() }
    }

    private fun mergePreservingMissingSections(
        previous: HomeFeedResponse?,
        fresh: HomeFeedResponse
    ): HomeFeedResponse {
        if (previous == null) return fresh
        return fresh.copy(
            spotlight = fresh.spotlight.ifEmpty { previous.spotlight },
            trending = fresh.trending.ifEmpty { previous.trending },
            latestEpisodes = fresh.latestEpisodes.ifEmpty { previous.latestEpisodes },
            topAiring = fresh.topAiring.ifEmpty { previous.topAiring },
            popularMovies = fresh.popularMovies.ifEmpty { previous.popularMovies },
            top100Mal = fresh.top100Mal.ifEmpty { previous.top100Mal },
            topTvSeries = fresh.topTvSeries.ifEmpty { previous.topTvSeries },
            seasonalAnime = fresh.seasonalAnime.ifEmpty { previous.seasonalAnime },
            seasonalTitle = fresh.seasonalTitle.ifBlank { previous.seasonalTitle },
            topUpcoming = fresh.topUpcoming.ifEmpty { previous.topUpcoming },
            topOva = fresh.topOva.ifEmpty { previous.topOva },
            topSpecials = fresh.topSpecials.ifEmpty { previous.topSpecials },
            personalizedSuggestions = fresh.personalizedSuggestions.ifEmpty { previous.personalizedSuggestions },
            customSections = fresh.customSections.ifEmpty { previous.customSections },
            genres = fresh.genres.ifEmpty { previous.genres },
            serverTimestamp = fresh.serverTimestamp.ifBlank { previous.serverTimestamp }
        )
    }

    private fun listSignature(items: List<AnimeItem>): List<String> =
        items.map { "${it.id}|${it.posterKey}|${it.bannerKey}|${it.rating}|${it.subEpisodes}|${it.dubEpisodes}" }

    fun isHomeFeedDifferent(old: HomeFeedResponse?, fresh: HomeFeedResponse): Boolean {
        if (old == null) return true
        return old.seasonalTitle != fresh.seasonalTitle ||
            old.genres != fresh.genres ||
            listSignature(old.spotlight) != listSignature(fresh.spotlight) ||
            listSignature(old.trending) != listSignature(fresh.trending) ||
            listSignature(old.latestEpisodes) != listSignature(fresh.latestEpisodes) ||
            listSignature(old.topAiring) != listSignature(fresh.topAiring) ||
            listSignature(old.popularMovies) != listSignature(fresh.popularMovies) ||
            listSignature(old.top100Mal) != listSignature(fresh.top100Mal) ||
            listSignature(old.topTvSeries) != listSignature(fresh.topTvSeries) ||
            listSignature(old.seasonalAnime) != listSignature(fresh.seasonalAnime) ||
            listSignature(old.topUpcoming) != listSignature(fresh.topUpcoming) ||
            listSignature(old.topOva) != listSignature(fresh.topOva) ||
            listSignature(old.topSpecials) != listSignature(fresh.topSpecials) ||
            listSignature(old.personalizedSuggestions) != listSignature(fresh.personalizedSuggestions) ||
            old.customSections.map { it.title to listSignature(it.items) } !=
            fresh.customSections.map { it.title to listSignature(it.items) }
    }

    private suspend fun hydrateMixedSourceSnapshotsFromRoom() {
        if (lastGoodMixedMal == null) {
            runCatching {
                dao.getCachedHomeFeed(MIXED_MAL_CACHE_KEY)?.let { entity ->
                    homeFeedAdapter.fromJson(entity.responseJson)?.takeIf(::isSubstantialHomeFeed)?.let {
                        lastGoodMixedMal = it
                    }
                }
            }
        }
        if (lastGoodMixedAni == null) {
            runCatching {
                dao.getCachedHomeFeed(MIXED_ANI_CACHE_KEY)?.let { entity ->
                    homeFeedAdapter.fromJson(entity.responseJson)?.takeIf(::isSubstantialHomeFeed)?.let {
                        lastGoodMixedAni = it
                    }
                }
            }
        }
    }

    private suspend fun loadCachedHomeFeedFromRoom(source: CatalogSource): HomeFeedResponse? {
        if (source == CatalogSource.MIXED) {
            hydrateMixedSourceSnapshotsFromRoom()
        }
        lastCachedBySource[source]?.let { existing ->
            if (isSubstantialHomeFeed(existing)) return existing
        }
        val key = homeCacheKey(source)
        val persisted = runCatching { dao.getCachedHomeFeed(key) }.getOrNull()
            ?: if (source == CatalogSource.MIXED) {
                runCatching { dao.getCachedHomeFeed(HOME_CACHE_KEY) }.getOrNull()
            } else {
                null
            }
        val parsed = persisted?.let {
            runCatching { homeFeedAdapter.fromJson(it.responseJson) }.getOrNull()
        }?.takeIf(::isSubstantialHomeFeed)
            ?.let(::filterHomeFeedImages)

        if (parsed != null) {
            indexFeedSummaries(parsed)
            lastCachedBySource[source] = parsed
            if (cachedNormalHomeFeed == null && isLiveNormalMode()) {
                cachedNormalHomeFeed = parsed
            }
        } else if (source == CatalogSource.MIXED && (lastGoodMixedMal != null || lastGoodMixedAni != null)) {
            val rebuilt = mergeMixedHomeFeeds(lastGoodMixedMal, lastGoodMixedAni)
                ?.takeIf(::isSubstantialHomeFeed)
            if (rebuilt != null) {
                indexFeedSummaries(rebuilt)
                lastCachedBySource[source] = rebuilt
                if (cachedNormalHomeFeed == null && isLiveNormalMode()) {
                    cachedNormalHomeFeed = rebuilt
                }
                return rebuilt
            }
        }
        return parsed
    }

    suspend fun getCachedHomeFeedFast(): HomeFeedResponse? = withContext(Dispatchers.IO) {
        if (!isLiveNormalMode()) {
            return@withContext peekCachedHomeFeed()
        }
        val prefs = runCatching { prefsRepo.preferencesFlow.first() }.getOrNull() ?: return@withContext peekCachedHomeFeed()
        if (prefs.serverMode != ServerMode.NORMAL || prefs.useTestApi) return@withContext null
        loadCachedHomeFeedFromRoom(prefs.catalogSource) ?: cachedNormalHomeFeed
    }

    fun peekCachedHomeFeed(): HomeFeedResponse? =
        if (networkModule.localTestServerInterceptor.getServerMode() == ServerMode.NORMAL) {
            cachedNormalHomeFeed
        } else {
            null
        }

    fun peekCachedContinueWatching(): List<WatchProgressEntity> = cachedContinueWatching

    fun peekCachedWatchlistIds(): Set<String> = cachedWatchlistIds

    fun peekSummaryItem(animeId: String): AnimeItem? = AniListMapper.peekSummary(animeId)

    fun isDeviceOnline(): Boolean = NetworkUtils.isOnline(appContext)

    fun peekCachedAnimeDetail(animeId: String): AnimeDetailResponse? =
        aniListClient.peekCachedDetail(animeId)?.let(::applyCachedImagesToDetail)

    fun isSequelOrDerivedCached(animeId: String, malId: Int?, title: String, type: String): Boolean =
        aniListClient.isSequelOrDerivedCached(animeId, malId, title, type)

    private fun applyCachedImagesToDetail(
        resp: AnimeDetailResponse,
        allowAniZipOverride: Boolean = true
    ): AnimeDetailResponse {
        val d = resp.anime
        val isSequel = isSequelOrDerivedCached(d.id, d.malId, d.title, d.type)
        if (!allowAniZipOverride || isSequel) {
            return resp
        }
        val preferredPoster = com.example.ui.components.PosterResolver.resolvePreferredImageUrl(
            animeId = d.id,
            malId = d.malId,
            candidate = d.posterKey,
            isBanner = false
        )
        val preferredBanner = com.example.ui.components.PosterResolver.resolvePreferredImageUrl(
            animeId = d.id,
            malId = d.malId,
            candidate = d.bannerKey,
            isBanner = true
        )
        if (preferredPoster == d.posterKey && preferredBanner == d.bannerKey) {
            return resp
        }
        val fixed = d.copy(posterKey = preferredPoster, bannerKey = preferredBanner)
        return resp.copy(anime = fixed)
    }

    private fun recordDetailImages(animeId: String, detail: AnimeDetail, allowAniZipPriority: Boolean = true) {
        val isSequel = isSequelOrDerivedCached(animeId, detail.malId, detail.title, detail.type)
        if (isSequel) {
            com.example.ui.components.PosterResolver.clearLastImagesForAnime(animeId, detail.malId)
            if (detail.id != animeId) {
                com.example.ui.components.PosterResolver.clearLastImagesForAnime(detail.id, detail.malId)
            }
            return
        }
        if (detail.posterKey.isNotBlank()) {
            val isZip = com.example.ui.components.PosterResolver.isAniZipArtworkUrl(detail.posterKey)
            if (allowAniZipPriority || !isZip) {
                com.example.ui.components.PosterResolver.recordLastPoster(animeId, detail.malId, detail.posterKey, isZip)
                if (detail.id != animeId) {
                    com.example.ui.components.PosterResolver.recordLastPoster(detail.id, detail.malId, detail.posterKey, isZip)
                }
            }
        }
        if (detail.bannerKey.isNotBlank()) {
            val isZip = com.example.ui.components.PosterResolver.isAniZipArtworkUrl(detail.bannerKey)
            if (allowAniZipPriority || !isZip) {
                com.example.ui.components.PosterResolver.recordLastBanner(animeId, detail.malId, detail.bannerKey, isZip)
                if (detail.id != animeId) {
                    com.example.ui.components.PosterResolver.recordLastBanner(detail.id, detail.malId, detail.bannerKey, isZip)
                }
            }
        }
    }

    fun isAnimeDetailDifferent(old: AnimeDetailResponse?, fresh: AnimeDetailResponse): Boolean {
        if (old == null) return true
        val a = old.anime
        val b = fresh.anime
        if (a.title != b.title ||
            a.posterKey != b.posterKey ||
            a.bannerKey != b.bannerKey ||
            a.rating != b.rating ||
            a.ageRating != b.ageRating ||
            a.status != b.status ||
            a.synopsis != b.synopsis ||
            a.subEpisodes != b.subEpisodes ||
            a.dubEpisodes != b.dubEpisodes ||
            a.totalEpisodes != b.totalEpisodes ||
            a.genres != b.genres ||
            a.studios != b.studios ||
            a.studio != b.studio ||
            a.releaseDay != b.releaseDay ||
            a.releaseTime != b.releaseTime ||
            a.episodes.size != b.episodes.size ||
            old.related.map { it.id } != fresh.related.map { it.id }
        ) {
            return true
        }
        for (i in a.episodes.indices) {
            val e1 = a.episodes[i]
            val e2 = b.episodes[i]
            if (e1.number != e2.number ||
                e1.title != e2.title ||
                e1.durationSeconds != e2.durationSeconds ||
                e1.isFiller != e2.isFiller ||
                e1.releasedAt != e2.releasedAt
            ) {
                return true
            }
        }
        return false
    }

    private fun mergeDetailPreservingCached(
        previous: AnimeDetailResponse?,
        fresh: AnimeDetailResponse,
        preferMalImages: Boolean = false
    ): AnimeDetailResponse {
        val f = fresh.anime
        val isSequel = isSequelOrDerivedCached(f.id, f.malId ?: previous?.anime?.malId, f.title, f.type)
        val allowAniZip = !preferMalImages && !isSequel

        if (previous == null) {
            return applyCachedImagesToDetail(fresh, allowAniZipOverride = allowAniZip)
        }
        val p = previous.anime

        val freshPosterIsZip = com.example.ui.components.PosterResolver.isAniZipArtworkUrl(f.posterKey)
        val prevPosterIsZip = com.example.ui.components.PosterResolver.isAniZipArtworkUrl(p.posterKey)
        val mergedPoster = when {
            preferMalImages -> f.posterKey.ifBlank { p.posterKey }
            isSequel -> f.posterKey.takeIf { it.isNotBlank() && !freshPosterIsZip }
                ?: p.posterKey.takeIf { it.isNotBlank() && !prevPosterIsZip }
                ?: f.posterKey.ifBlank { p.posterKey }
            else -> com.example.ui.components.PosterResolver.resolvePreferredImageUrl(
                animeId = f.id,
                malId = f.malId ?: p.malId,
                candidate = when {
                    freshPosterIsZip -> f.posterKey
                    prevPosterIsZip -> p.posterKey
                    f.posterKey.isNotBlank() -> f.posterKey
                    else -> p.posterKey
                },
                isBanner = false
            )
        }

        val freshBannerIsZip = com.example.ui.components.PosterResolver.isAniZipArtworkUrl(f.bannerKey)
        val prevBannerIsZip = com.example.ui.components.PosterResolver.isAniZipArtworkUrl(p.bannerKey)
        val mergedBanner = when {
            preferMalImages -> f.bannerKey.ifBlank { mergedPoster }
            isSequel -> f.bannerKey.takeIf { it.isNotBlank() && !freshBannerIsZip }
                ?: p.bannerKey.takeIf { it.isNotBlank() && !prevBannerIsZip }
                ?: mergedPoster
            else -> com.example.ui.components.PosterResolver.resolvePreferredImageUrl(
                animeId = f.id,
                malId = f.malId ?: p.malId,
                candidate = when {
                    freshBannerIsZip -> f.bannerKey
                    prevBannerIsZip -> p.bannerKey
                    f.bannerKey.isNotBlank() -> f.bannerKey
                    else -> p.bannerKey
                },
                isBanner = true
            )
        }

        val prevByNum = p.episodes.associateBy { it.number }
        val mergedEpisodes = when {
            f.episodes.isEmpty() -> p.episodes
            p.episodes.size > f.episodes.size -> {
                val freshByNum = f.episodes.associateBy { it.number }
                p.episodes.map { oldEp ->
                    val newEp = freshByNum[oldEp.number] ?: return@map oldEp
                    oldEp.copy(
                        title = if (oldEp.title.startsWith("Episode ") && !newEp.title.startsWith("Episode ")) newEp.title else oldEp.title,
                        durationSeconds = if (oldEp.durationSeconds <= 0) newEp.durationSeconds else oldEp.durationSeconds,
                        releasedAt = oldEp.releasedAt.ifBlank { newEp.releasedAt },
                        isFiller = oldEp.isFiller || newEp.isFiller
                    )
                }
            }
            else -> f.episodes.map { newEp ->
                val oldEp = prevByNum[newEp.number] ?: return@map newEp
                newEp.copy(
                    title = if (newEp.title.startsWith("Episode ") && !oldEp.title.startsWith("Episode ")) oldEp.title else newEp.title,
                    durationSeconds = if (newEp.durationSeconds <= 0 && oldEp.durationSeconds > 0) oldEp.durationSeconds else newEp.durationSeconds,
                    releasedAt = newEp.releasedAt.ifBlank { oldEp.releasedAt },
                    isFiller = newEp.isFiller || oldEp.isFiller
                )
            }
        }

        val mergedDetail = f.copy(
            posterKey = mergedPoster,
            bannerKey = mergedBanner,
            synopsis = if (f.synopsis.isBlank() || f.synopsis.startsWith("No synopsis")) p.synopsis.ifBlank { f.synopsis } else f.synopsis,
            genres = f.genres.ifEmpty { p.genres },
            studios = f.studios.ifEmpty { p.studios },
            studio = f.studio.ifBlank { p.studio },
            rating = if (f.rating > 0.0) f.rating else p.rating,
            ageRating = AniListMapper.resolvePreferredAgeRating(
                candidate = f.ageRating,
                previous = p.ageRating,
                isAdult = f.isAdult || p.isAdult,
                genres = f.genres.ifEmpty { p.genres }
            ),
            isAdult = f.isAdult || p.isAdult,
            malId = f.malId ?: p.malId,
            subEpisodes = maxOf(f.subEpisodes, p.subEpisodes, mergedEpisodes.size),
            dubEpisodes = maxOf(f.dubEpisodes, p.dubEpisodes),
            totalEpisodes = maxOf(f.totalEpisodes, p.totalEpisodes, mergedEpisodes.size),
            episodes = mergedEpisodes
        )
        val mergedRelated = fresh.related.ifEmpty { previous.related }
            .filter { !AniListMapper.isNonAnimeFormat(it.type) }
        return AnimeDetailResponse(anime = mergedDetail, related = mergedRelated)
    }

    private fun normalizeCachedDetailEntity(
        animeId: String,
        entity: CachedAnimeDetailEntity,
        preferMalImages: Boolean = false
    ): AnimeDetailResponse? =
        runCatching {
            detailResponseAdapter.fromJson(entity.responseJson)?.let { resp ->
                val detail = resp.anime
                val shouldBeRx = detail.isAdult ||
                    detail.ageRating == "Rx" ||
                    detail.genres.any { it.equals("Hentai", ignoreCase = true) }
                val fixedDetail = detail.copy(
                    ageRating = AniListMapper.resolvePreferredAgeRating(
                        candidate = entity.jikanAgeRating.ifBlank { detail.ageRating },
                        previous = AniListMapper.peekPreferredAgeRating(animeId, entity.malId ?: detail.malId),
                        isAdult = shouldBeRx,
                        genres = detail.genres
                    ),
                    isAdult = shouldBeRx || detail.ageRating == "Rx",
                    rating = entity.jikanRating.takeIf { it > 0.0 } ?: detail.rating
                )
                val filteredRelated = resp.related.filter { !AniListMapper.isNonAnimeFormat(it.type) }
                val isSequel = isSequelOrDerivedCached(animeId, entity.malId ?: fixedDetail.malId, fixedDetail.title, fixedDetail.type)
                val allowAniZip = !preferMalImages && !isSequel
                recordDetailImages(animeId, fixedDetail, allowAniZipPriority = allowAniZip)
                val normalized = applyCachedImagesToDetail(
                    resp.copy(anime = fixedDetail, related = filteredRelated),
                    allowAniZipOverride = allowAniZip
                )
                aniListClient.cacheDetail(animeId, normalized)
                normalized
            }
        }.getOrNull()

    suspend fun getCachedAnimeDetailFast(animeId: String): AnimeDetailResponse? {
        val preferMalImages = runCatching { prefsRepo.preferencesFlow.first().catalogSource == CatalogSource.MAL }.getOrDefault(false)
        aniListClient.peekCachedDetail(animeId)?.let { cached ->
            val isSequel = isSequelOrDerivedCached(animeId, cached.anime.malId, cached.anime.title, cached.anime.type)
            return applyCachedImagesToDetail(
                cached.copy(related = cached.related.filter { !AniListMapper.isNonAnimeFormat(it.type) }),
                allowAniZipOverride = !preferMalImages && !isSequel
            )
        }
        return withContext(Dispatchers.IO) {
            val entity = dao.getCachedAnimeDetail(animeId) ?: return@withContext null
            normalizeCachedDetailEntity(animeId, entity, preferMalImages = preferMalImages)
        }
    }

    @androidx.annotation.VisibleForTesting
    internal fun seedHomeFeedForTesting(feed: HomeFeedResponse) {
        _remoteGateState.value = RemoteGateResult.Allowed(
            config = UpdaterConfigResponse(isTest = false, openForAll = true),
            updateAvailable = false,
            forceUpdate = false,
            latestVersion = BuildConfig.VERSION_NAME,
            downloadUrl = "",
            releaseNotes = emptyList()
        )
        cachedNormalHomeFeed = feed
    }

    val preferencesFlow: Flow<UserPreferences> = prefsRepo.preferencesFlow
    val watchlistFlow: Flow<List<WatchlistEntity>> = dao.observeWatchlist()
    val watchProgressFlow: Flow<List<WatchProgressEntity>> = dao.observeWatchProgress()
        .map { list ->
            list.map { item ->
                val resolved = resolveHomeCardPosterKey(item.animeId, item.posterKey)
                if (resolved != item.posterKey) item.copy(posterKey = resolved) else item
            }
        }
    val downloadsFlow: Flow<List<DownloadEntity>> = dao.observeDownloads()
    val searchHistoryFlow: Flow<List<SearchHistoryEntity>> = dao.observeSearchHistory()

    fun observeWatchlistEntry(animeId: String): Flow<WatchlistEntity?> =
        dao.observeWatchlistEntry(animeId)

    fun observeAnimeProgress(animeId: String): Flow<WatchProgressEntity?> =
        dao.observeAnimeProgress(animeId)

    private suspend fun isUseTestApiEnabled(): Boolean {
        return useTestApiCached && testApiDataSource.isConfigured()
    }

    private fun isLiveNormalMode(): Boolean =
        networkModule.localTestServerInterceptor.getServerMode() == ServerMode.NORMAL &&
            !(useTestApiCached && testApiDataSource.isConfigured())

    suspend fun evaluateStartupGate(forceRefresh: Boolean = false): RemoteGateResult = gateMutex.withLock {
        if (!forceRefresh) {
            _remoteGateState.value?.let { return it }
        }
        downloadScope.launch {
            runCatching {
                NetworkTimeZoneResolver.resolveTimeZone(
                    networkModule.mediaOkHttpClient,
                    networkModule.moshi,
                    forceRefresh = forceRefresh
                )
            }
        }
        val isTvDevice = com.example.util.TvUtils.isAndroidTv(appContext)
        val result = remoteConfigService.fetchUpdaterGate(BuildConfig.VERSION_NAME, isTv = isTvDevice)
        when (result) {
            is RemoteGateResult.Allowed -> {
                val cfg = result.config
                val enableTest = cfg.isTest == true && !cfg.testUrl.isNullOrBlank()
                if (enableTest) {
                    testApiDataSource.configureBaseUrl(cfg.testUrl.orEmpty())
                }
                val resolvedUseTest = enableTest && testApiDataSource.isConfigured()
                if (useTestApiCached != resolvedUseTest) {
                    cachedNormalHomeFeed = null
                }
                useTestApiCached = resolvedUseTest
                cfg.parsedRemoteMoreLikeThisLayout()?.let { remoteLayout ->
                    runCatching {
                        prefsRepo.applyRemoteRelatedLayoutIfNotUserSet(remoteLayout)
                    }
                }
                _isGifAllow.value = cfg.isGifAllow ?: true
                _showBranding.value = cfg.isShowBrandingEnabled()
                _showSliderTitleArt.value = cfg.resolvedSliderTitleArt(defaultValue = isTvDevice)
                runCatching {
                    prefsRepo.applyRemoteTitleArtIfNotUserSet(
                        cfg.resolvedDetailTitleArt(defaultValue = isTvDevice)
                    )
                    prefsRepo.applyRemoteEpisodeImagesIfNotUserSet(
                        cfg.resolvedEpisodeImages(defaultValue = isTvDevice)
                    )
                }
                val nextOrder = cfg.parsedMixedHomeOrder()
                if (currentHomeMixedOrder != nextOrder) {
                    currentHomeMixedOrder = nextOrder
                    cachedNormalHomeFeed = null
                }
                remoteAniListConfigUrl = cfg.anilistConfigUrl
                remoteMalConfigUrl = cfg.malConfigUrl
            }
            is RemoteGateResult.Blocked -> {
                cachedNormalHomeFeed = null
                _showBranding.value = false
            }
        }
        _remoteGateState.value = result
        result
    }

    suspend fun checkTodayAnnouncement(): AnnouncementPayload? {
        val prefs = prefsRepo.preferencesFlow.first()
        val tz = NetworkTimeZoneResolver.currentTimeZone()
        val todayIso = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
            timeZone = tz
        }.format(Calendar.getInstance(tz).time)
        if (prefs.lastAnnouncementDate == todayIso) {
            return null
        }
        return remoteConfigService.fetchActiveAnnouncement()
    }

    suspend fun markAnnouncementShownToday() {
        val tz = NetworkTimeZoneResolver.currentTimeZone()
        val todayIso = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
            timeZone = tz
        }.format(Calendar.getInstance(tz).time)
        prefsRepo.setLastAnnouncementDate(todayIso)
    }

    suspend fun hasCompletedOnboarding(): Boolean =
        prefsRepo.preferencesFlow.first().hasCompletedOnboarding

    suspend fun setOnboardingCompleted(completed: Boolean) {
        prefsRepo.setOnboardingCompleted(completed)
    }

    suspend fun warmStartupCaches() = withContext(Dispatchers.IO) {
        runCatching {
            com.example.ui.components.PosterResolver.initLastImageCache(appContext)
            com.example.data.player.PlayerMediaCache.getCache(appContext)
            prefsRepo.ensureMigratedToMixedV119()
            val prefs = prefsRepo.preferencesFlow.first()
            syncInterceptorMode(prefs.serverMode)
            com.example.util.AniLabPerfConfig.update(prefs)
            com.example.util.AniLabDiagnosticLogger.setEnabled(prefs.loggingEnabled)
            cachedContinueWatching = runCatching { dao.observeWatchProgress().first() }.getOrDefault(emptyList())
            cachedWatchlistIds = runCatching { dao.observeWatchlist().first().map { it.animeId }.toSet() }.getOrDefault(emptySet())

            val preferMalImages = prefs.catalogSource == CatalogSource.MAL
            runCatching {
                dao.getRecentCachedAnimeDetails().forEach { entity ->
                    if (aniListClient.peekCachedDetail(entity.animeId) == null) {
                        normalizeCachedDetailEntity(entity.animeId, entity, preferMalImages = preferMalImages)
                    }
                }
            }

            if (prefs.serverMode == ServerMode.NORMAL && !prefs.useTestApi) {
                runCatching {
                    val cached = loadCachedHomeFeedFromRoom(prefs.catalogSource)
                    if (cached != null) {
                        val wasNull = cachedNormalHomeFeed == null
                        if (wasNull) {
                            cachedNormalHomeFeed = cached
                            _liveHomeFeedUpdates.tryEmit(cached)
                        }
                    }
                }
            }

            val gate = evaluateStartupGate(forceRefresh = false)
            if (gate is RemoteGateResult.Allowed && !gate.forceUpdate && prefs.serverMode == ServerMode.NORMAL) {
                if (isUseTestApiEnabled()) {
                    testApiDataSource.warmHomeDiskCache()
                }
                val liveNormal = isLiveNormalMode()
                val previous = if (liveNormal) {
                    lastCachedBySource[prefs.catalogSource] ?: cachedNormalHomeFeed
                } else {
                    cachedNormalHomeFeed
                }
                val rawFeed = when {
                    isUseTestApiEnabled() -> testApiDataSource.getHomeFeed()
                    liveNormal -> homeFeedFetchMutex.withLock {
                        fetchCombinedHomeFeed(
                            hideAdult = false,
                            catalogSource = prefs.catalogSource,
                            malAccessToken = prefs.malAccessToken,
                            existingCachedFeed = previous
                        )
                    }
                    else -> api.getHomeFeed()
                }
                val feed = filterHomeFeedImages(rawFeed)
                val changed = isHomeFeedDifferent(previous, feed)
                if (liveNormal) {
                    if (isSubstantialHomeFeed(feed) && (previous == null || changed)) {
                        cachedNormalHomeFeed = feed
                        lastCachedBySource[prefs.catalogSource] = feed
                        indexFeedSummaries(feed)
                        _liveHomeFeedUpdates.tryEmit(feed)
                        persistHomeFeedSafely(feed, prefs.catalogSource)
                    }
                    // Pre-warm schedule after initial Home launch settles so startup stays smooth
                    downloadScope.launch {
                        kotlinx.coroutines.delay(1500L)
                        runCatching {
                            aniListClient.fetchSchedule(targetDateIso = null, hideAdult = false)
                        }
                    }
                } else {
                    cachedNormalHomeFeed = feed
                }
            }
        }
    }

    private suspend fun fetchCombinedHomeFeed(
        hideAdult: Boolean,
        catalogSource: CatalogSource = CatalogSource.MIXED,
        malAccessToken: String = "",
        existingCachedFeed: HomeFeedResponse? = null
    ): HomeFeedResponse {
        if (catalogSource == CatalogSource.MIXED) {
            hydrateMixedSourceSnapshotsFromRoom()
            val cachedMixed = existingCachedFeed
                ?: lastCachedBySource[CatalogSource.MIXED]
                ?: cachedNormalHomeFeed
            val order = currentHomeMixedOrder

            return kotlinx.coroutines.coroutineScope {
                val aniCfgDeferred = async {
                    remoteHomeConfigRepo.fetchAniListConfig(overrideUrl = remoteAniListConfigUrl)
                }
                val malCfgDeferred = async {
                    remoteHomeConfigRepo.fetchMalConfig(overrideUrl = remoteMalConfigUrl)
                }
                val aniCfg = aniCfgDeferred.await()
                val malCfg = malCfgDeferred.await()
                if (aniCfg == null && malCfg == null) {
                    throw java.io.IOException("Network error: could not load home configuration.")
                }

                val malDeferred = async {
                    if (malCfg == null) return@async null
                    runCatching {
                        malApiClient.fetchHomeFeed(
                            hideAdult = hideAdult,
                            malAccessToken = malAccessToken,
                            remoteConfig = malCfg
                        )
                    }.getOrNull()?.takeIf(::isSubstantialHomeFeed)
                }
                val aniDeferred = async {
                    if (aniCfg == null) return@async null
                    runCatching {
                        aniListClient.fetchHomeFeed(
                            hideAdult = hideAdult,
                            remoteConfig = aniCfg
                        )
                    }.getOrNull()?.takeIf(::isSubstantialHomeFeed)
                }

                val latestAni = aniDeferred.await()?.let { mergePreservingMissingSections(lastGoodMixedAni, it) }
                if (latestAni != null) {
                    val aniChanged = isHomeFeedDifferent(lastGoodMixedAni, latestAni)
                    lastGoodMixedAni = latestAni
                    if (aniChanged) {
                        persistFeedByKeySafely(MIXED_ANI_CACHE_KEY, latestAni)
                    }
                    // Only show AniList early on a completely cold install with no cached Mixed feed yet.
                    // Never emit a single-source feed over an already-cached dual-catalog Mixed feed.
                    if (cachedMixed == null && cachedNormalHomeFeed == null &&
                        lastGoodMixedMal == null && isLiveNormalMode()
                    ) {
                        val preview = filterHomeFeedImages(latestAni)
                        cachedNormalHomeFeed = preview
                        _liveHomeFeedUpdates.tryEmit(preview)
                    }
                }

                val latestMal = malDeferred.await()?.let { mergePreservingMissingSections(lastGoodMixedMal, it) }
                if (latestMal != null) {
                    val malChanged = isHomeFeedDifferent(lastGoodMixedMal, latestMal)
                    lastGoodMixedMal = latestMal
                    if (malChanged) {
                        persistFeedByKeySafely(MIXED_MAL_CACHE_KEY, latestMal)
                    }
                }

                val malToMerge = latestMal ?: lastGoodMixedMal
                val aniToMerge = latestAni ?: lastGoodMixedAni

                if (malToMerge == null && aniToMerge == null) {
                    throw java.io.IOException("Network error: could not load home feed.")
                }

                // If one source has no snapshot at all yet, don't clobber an existing richer Mixed cache.
                if ((malToMerge == null || aniToMerge == null) && cachedMixed != null) {
                    val singleFallback = mergeMixedHomeFeeds(malToMerge, aniToMerge, order)
                    if (singleFallback == null || cachedMixed.spotlight.size > singleFallback.spotlight.size ||
                        cachedMixed.trending.size > singleFallback.trending.size
                    ) {
                        return@coroutineScope cachedMixed
                    }
                }

                val merged = mergeMixedHomeFeeds(malToMerge, aniToMerge, order)
                if (merged != null && isSubstantialHomeFeed(merged)) {
                    return@coroutineScope merged
                }
                cachedMixed ?: latestMal ?: latestAni
                    ?: throw java.io.IOException("Network error: could not load home feed.")
            }
        }

        if (catalogSource == CatalogSource.MAL) {
            val existingMal = existingCachedFeed ?: lastCachedBySource[CatalogSource.MAL]
            val malCfg = remoteHomeConfigRepo.fetchMalConfig(overrideUrl = remoteMalConfigUrl)
                ?: throw java.io.IOException("Network error: could not load MAL home configuration.")
            val malFeed = runCatching {
                malApiClient.fetchHomeFeed(
                    hideAdult = hideAdult,
                    malAccessToken = malAccessToken,
                    remoteConfig = malCfg
                ) { partial ->
                    if (existingMal == null && isLiveNormalMode()) {
                        val filtered = filterHomeFeedImages(partial)
                        cachedNormalHomeFeed = filtered
                        _liveHomeFeedUpdates.tryEmit(filtered)
                    }
                }
            }.getOrNull()
            if (isSubstantialHomeFeed(malFeed)) {
                return malFeed!!
            }
            throw java.io.IOException("Network error: could not load MAL home feed.")
        }

        val aniCfg = remoteHomeConfigRepo.fetchAniListConfig(overrideUrl = remoteAniListConfigUrl)
            ?: throw java.io.IOException("Network error: could not load AniList home configuration.")
        val baseFeed = aniListClient.fetchHomeFeed(hideAdult = hideAdult, remoteConfig = aniCfg)
        val cachedTop100 = (existingCachedFeed ?: lastCachedBySource[catalogSource] ?: cachedNormalHomeFeed)?.top100Mal.orEmpty()
        val initialFeed = if (baseFeed.top100Mal.isEmpty() && cachedTop100.isNotEmpty()) {
            baseFeed.copy(top100Mal = cachedTop100)
        } else {
            baseFeed
        }

        if (initialFeed.top100Mal.isEmpty()) {
            downloadScope.launch {
                val top100 = runCatching {
                    val res = malApiClient.fetchRanking(
                        rankingType = "all",
                        page = 1,
                        limit = 25,
                        includeNsfw = !hideAdult
                    )
                    if (res.succeeded) res.items else emptyList()
                }.getOrDefault(emptyList())
                val currentPrefs = runCatching { prefsRepo.preferencesFlow.first() }.getOrNull()
                if (top100.isNotEmpty() && isLiveNormalMode() && currentPrefs?.catalogSource == catalogSource) {
                    val enriched = filterHomeFeedImages(initialFeed.copy(top100Mal = top100))
                    cachedNormalHomeFeed = enriched
                    lastCachedBySource[catalogSource] = enriched
                    _liveHomeFeedUpdates.tryEmit(enriched)
                    persistHomeFeedSafely(enriched, catalogSource)
                }
            }
        }
        return initialFeed
    }

    private fun isSafeNonRxHomeItem(item: AnimeItem): Boolean {
        if (item.isAdult) return false
        if (item.ageRating.equals("Rx", ignoreCase = true)) return false
        if (item.genres.any { it.equals("Hentai", ignoreCase = true) }) return false
        return true
    }

    private fun hasValidHomeImage(item: AnimeItem): Boolean {
        if (!isSafeNonRxHomeItem(item)) return false
        val poster = item.posterKey.trim()
        return poster.isNotBlank() &&
            !poster.equals("null", ignoreCase = true) &&
            (poster.startsWith("http", ignoreCase = true) || poster.startsWith("/") || poster.startsWith("img_"))
    }

    private fun mergeAnimeLists(
        aniItems: List<AnimeItem>,
        malItems: List<AnimeItem>,
        order: HomeMixedOrder = currentHomeMixedOrder
    ): List<AnimeItem> {
        val cleanAni = aniItems.filter(::hasValidHomeImage)
        val cleanMal = malItems.filter(::hasValidHomeImage)
        if (cleanAni.isEmpty()) return cleanMal
        if (cleanMal.isEmpty()) return cleanAni
        val out = ArrayList<AnimeItem>(cleanAni.size + cleanMal.size)
        val seenKeys = HashSet<String>(cleanAni.size + cleanMal.size)
        fun uniqueKey(item: AnimeItem): String {
            val malId = item.malId
            if (malId != null && malId > 0) return "mal:$malId"
            return "t:${item.title.lowercase(Locale.US).replace(Regex("[^a-z0-9]"), "")}"
        }
        when (order) {
            HomeMixedOrder.ANILIST -> {
                cleanAni.forEach { if (seenKeys.add(uniqueKey(it))) out.add(it) }
                cleanMal.forEach { if (seenKeys.add(uniqueKey(it))) out.add(it) }
            }
            HomeMixedOrder.MAL -> {
                cleanMal.forEach { if (seenKeys.add(uniqueKey(it))) out.add(it) }
                cleanAni.forEach { if (seenKeys.add(uniqueKey(it))) out.add(it) }
            }
            HomeMixedOrder.NORMAL -> {
                val maxLen = maxOf(cleanAni.size, cleanMal.size)
                for (i in 0 until maxLen) {
                    if (i < cleanAni.size) {
                        val item = cleanAni[i]
                        if (seenKeys.add(uniqueKey(item))) out.add(item)
                    }
                    if (i < cleanMal.size) {
                        val item = cleanMal[i]
                        if (seenKeys.add(uniqueKey(item))) out.add(item)
                    }
                }
            }
        }
        return out
    }

    private fun mergeCustomSections(
        aniSections: List<HomeSectionBlock>,
        malSections: List<HomeSectionBlock>,
        order: HomeMixedOrder
    ): List<HomeSectionBlock> {
        if (aniSections.isEmpty() && malSections.isEmpty()) return emptyList()
        val malByKey = LinkedHashMap<String, HomeSectionBlock>()
        malSections.forEach { sec ->
            malByKey[RemoteHomeConfigParser.normalizeSectionMatchKey(sec.title)] = sec
        }
        val merged = mutableListOf<HomeSectionBlock>()
        val consumedMalKeys = HashSet<String>()

        aniSections.forEach { aniSec ->
            val key = RemoteHomeConfigParser.normalizeSectionMatchKey(aniSec.title)
            val malMatch = malByKey[key]
            if (malMatch != null) {
                consumedMalKeys.add(key)
                val combined = mergeAnimeLists(aniSec.items, malMatch.items, order)
                if (combined.isNotEmpty()) {
                    merged += HomeSectionBlock(
                        id = "${aniSec.id}_${malMatch.id}",
                        title = aniSec.title,
                        items = combined,
                        source = "mixed",
                        seeAllKey = aniSec.seeAllKey.ifBlank { malMatch.seeAllKey }
                    )
                }
            } else {
                val clean = aniSec.items.filter(::hasValidHomeImage)
                if (clean.isNotEmpty()) merged += aniSec.copy(items = clean)
            }
        }
        malSections.forEach { malSec ->
            val key = RemoteHomeConfigParser.normalizeSectionMatchKey(malSec.title)
            if (key !in consumedMalKeys) {
                val clean = malSec.items.filter(::hasValidHomeImage)
                if (clean.isNotEmpty()) merged += malSec.copy(items = clean)
            }
        }
        return merged
    }

    private fun filterHomeFeedImages(feed: HomeFeedResponse): HomeFeedResponse = feed.copy(
        spotlight = feed.spotlight.filter { hasValidHomeImage(it) || it.bannerKey.startsWith("http", ignoreCase = true) },
        trending = feed.trending.filter(::hasValidHomeImage),
        latestEpisodes = feed.latestEpisodes.filter(::hasValidHomeImage),
        topAiring = feed.topAiring.filter(::hasValidHomeImage),
        popularMovies = feed.popularMovies.filter(::hasValidHomeImage),
        top100Mal = feed.top100Mal.filter(::hasValidHomeImage),
        topTvSeries = feed.topTvSeries.filter(::hasValidHomeImage),
        seasonalAnime = feed.seasonalAnime.filter(::hasValidHomeImage),
        topUpcoming = feed.topUpcoming.filter(::hasValidHomeImage),
        topOva = feed.topOva.filter(::hasValidHomeImage),
        topSpecials = feed.topSpecials.filter(::hasValidHomeImage),
        personalizedSuggestions = feed.personalizedSuggestions.filter(::hasValidHomeImage),
        customSections = feed.customSections.mapNotNull { section ->
            val filtered = section.items.filter(::hasValidHomeImage)
            if (filtered.isEmpty()) null else section.copy(items = filtered)
        }
    )

    private fun hasRemoteHomeImage(item: AnimeItem): Boolean {
        if (!isSafeNonRxHomeItem(item)) return false
        val poster = item.posterKey.trim()
        return poster.startsWith("http://", ignoreCase = true) ||
            poster.startsWith("https://", ignoreCase = true)
    }

    private fun mergeMixedHomeFeeds(
        mal: HomeFeedResponse?,
        ani: HomeFeedResponse?,
        order: HomeMixedOrder = currentHomeMixedOrder
    ): HomeFeedResponse? {
        if (mal == null && ani == null) return null
        if (mal == null) return filterHomeFeedImages(ani!!)
        if (ani == null) return filterHomeFeedImages(mal)
        val cleanMal = mal.copy(
            spotlight = mal.spotlight.filter { hasRemoteHomeImage(it) || it.bannerKey.startsWith("http", ignoreCase = true) },
            trending = mal.trending.filter(::hasRemoteHomeImage),
            latestEpisodes = mal.latestEpisodes.filter(::hasRemoteHomeImage),
            topAiring = mal.topAiring.filter(::hasRemoteHomeImage),
            popularMovies = mal.popularMovies.filter(::hasRemoteHomeImage),
            top100Mal = mal.top100Mal.filter(::hasRemoteHomeImage),
            topTvSeries = mal.topTvSeries.filter(::hasRemoteHomeImage),
            seasonalAnime = mal.seasonalAnime.filter(::hasRemoteHomeImage),
            topUpcoming = mal.topUpcoming.filter(::hasRemoteHomeImage),
            topOva = mal.topOva.filter(::hasRemoteHomeImage),
            topSpecials = mal.topSpecials.filter(::hasRemoteHomeImage),
            personalizedSuggestions = mal.personalizedSuggestions.filter(::hasRemoteHomeImage),
            customSections = mal.customSections.mapNotNull { section ->
                val filtered = section.items.filter(::hasRemoteHomeImage)
                if (filtered.isEmpty()) null else section.copy(items = filtered)
            }
        )
        val cleanAni = ani.copy(
            spotlight = ani.spotlight.filter { hasRemoteHomeImage(it) || it.bannerKey.startsWith("http", ignoreCase = true) },
            trending = ani.trending.filter(::hasRemoteHomeImage),
            latestEpisodes = ani.latestEpisodes.filter(::hasRemoteHomeImage),
            topAiring = ani.topAiring.filter(::hasRemoteHomeImage),
            popularMovies = ani.popularMovies.filter(::hasRemoteHomeImage),
            top100Mal = ani.top100Mal.filter(::hasRemoteHomeImage),
            topTvSeries = ani.topTvSeries.filter(::hasRemoteHomeImage),
            seasonalAnime = ani.seasonalAnime.filter(::hasRemoteHomeImage),
            topUpcoming = ani.topUpcoming.filter(::hasRemoteHomeImage),
            topOva = ani.topOva.filter(::hasRemoteHomeImage),
            topSpecials = ani.topSpecials.filter(::hasRemoteHomeImage),
            personalizedSuggestions = ani.personalizedSuggestions.filter(::hasRemoteHomeImage),
            customSections = ani.customSections.mapNotNull { section ->
                val filtered = section.items.filter(::hasRemoteHomeImage)
                if (filtered.isEmpty()) null else section.copy(items = filtered)
            }
        )
        val genres = com.example.data.remote.anilist.AniListMapper.dedupeGenres(cleanMal.genres + cleanAni.genres)
        return HomeFeedResponse(
            spotlight = mergeAnimeLists(cleanAni.spotlight, cleanMal.spotlight, order).take(12),
            trending = mergeAnimeLists(cleanAni.trending, cleanMal.trending, order),
            latestEpisodes = mergeAnimeLists(cleanAni.latestEpisodes, cleanMal.latestEpisodes, order),
            topAiring = mergeAnimeLists(cleanAni.topAiring, cleanMal.topAiring, order),
            popularMovies = mergeAnimeLists(cleanAni.popularMovies, cleanMal.popularMovies, order),
            top100Mal = mergeAnimeLists(cleanAni.top100Mal, cleanMal.top100Mal, order),
            topTvSeries = mergeAnimeLists(cleanAni.topTvSeries, cleanMal.topTvSeries, order),
            seasonalAnime = mergeAnimeLists(cleanAni.seasonalAnime, cleanMal.seasonalAnime, order),
            seasonalTitle = cleanAni.seasonalTitle.ifBlank { cleanMal.seasonalTitle },
            topUpcoming = mergeAnimeLists(cleanAni.topUpcoming, cleanMal.topUpcoming, order),
            topOva = mergeAnimeLists(cleanAni.topOva, cleanMal.topOva, order),
            topSpecials = mergeAnimeLists(cleanAni.topSpecials, cleanMal.topSpecials, order),
            personalizedSuggestions = mergeAnimeLists(cleanAni.personalizedSuggestions, cleanMal.personalizedSuggestions, order),
            customSections = mergeCustomSections(cleanAni.customSections, cleanMal.customSections, order),
            genres = genres,
            serverTimestamp = cleanAni.serverTimestamp.ifBlank { cleanMal.serverTimestamp }
        )
    }

    private suspend fun persistFeedByKeySafely(feedKey: String, feed: HomeFeedResponse) {
        runCatching {
            val json = homeFeedAdapter.toJson(feed)
            dao.upsertCachedHomeFeed(
                CachedHomeFeedEntity(
                    feedKey = feedKey,
                    responseJson = json,
                    updatedAtMillis = System.currentTimeMillis()
                )
            )
        }
    }

    private suspend fun persistHomeFeedSafely(
        feed: HomeFeedResponse,
        source: CatalogSource = CatalogSource.MIXED
    ) {
        persistFeedByKeySafely(homeCacheKey(source), feed)
    }

    private suspend fun ensureGateAllowed() {
        val gate = _remoteGateState.value ?: evaluateStartupGate()
        if (gate is RemoteGateResult.Blocked) {
            error(gate.reason)
        }
    }

    suspend fun getHomeFeed(): Result<HomeFeedResponse> = safeApiCall {
        ensureGateAllowed()
        val prefs = prefsRepo.preferencesFlow.first()
        val liveNormal = isLiveNormalMode()
        val previous = if (liveNormal) {
            loadCachedHomeFeedFromRoom(prefs.catalogSource) ?: cachedNormalHomeFeed
        } else {
            null
        }
        val rawFeed = when {
            isUseTestApiEnabled() -> testApiDataSource.getHomeFeed()
            liveNormal -> homeFeedFetchMutex.withLock {
                fetchCombinedHomeFeed(
                    hideAdult = false,
                    catalogSource = prefs.catalogSource,
                    malAccessToken = prefs.malAccessToken,
                    existingCachedFeed = previous
                )
            }
            else -> api.getHomeFeed()
        }
        val feed = filterHomeFeedImages(rawFeed)
        if (networkModule.localTestServerInterceptor.getServerMode() == ServerMode.NORMAL) {
            if (liveNormal) {
                val effectiveFeed = if (previous != null && !isSubstantialHomeFeed(feed)) {
                    previous
                } else {
                    feed
                }
                val changed = isHomeFeedDifferent(previous, effectiveFeed)
                cachedNormalHomeFeed = effectiveFeed
                lastCachedBySource[prefs.catalogSource] = effectiveFeed
                if (changed) {
                    indexFeedSummaries(effectiveFeed)
                    persistHomeFeedSafely(effectiveFeed, prefs.catalogSource)
                }
                return@safeApiCall effectiveFeed
            }
            cachedNormalHomeFeed = feed
        } else {
            cachedNormalHomeFeed = null
        }
        feed
    }

    suspend fun getCatalog(
        query: String? = null,
        genre: String? = null,
        type: String? = null,
        status: String? = null,
        season: String? = null,
        year: String? = null,
        country: String? = null,
        minRating: Double? = null,
        ageRating: String = "All",
        nsfwMode: String = "Include",
        sort: SortOption = SortOption.POPULARITY,
        page: Int = 1,
        sectionKey: String? = null
    ): Result<CatalogResponse> = safeApiCall {
        ensureGateAllowed()
        val prefs = prefsRepo.preferencesFlow.first()
        when {
            isUseTestApiEnabled() -> testApiDataSource.getCatalog(
                query = query,
                genre = genre,
                type = type,
                status = status,
                sort = sort
            )
            isLiveNormalMode() -> fetchDualCatalog(
                query = query,
                genre = genre,
                type = type,
                status = status,
                season = season,
                year = year,
                country = country,
                minRating = minRating,
                ageRating = ageRating,
                nsfwMode = "Include",
                sort = sort,
                page = page,
                sectionKey = sectionKey,
                defaultShowAdult = true,
                catalogSource = prefs.catalogSource,
                malAccessToken = prefs.malAccessToken
            )
            else -> api.getCatalog(
                query = query?.takeIf { it.isNotBlank() },
                genre = genre?.takeIf { it != "All" },
                type = type?.takeIf { it != "All" },
                status = status?.takeIf { it != "All" },
                sort = sort.apiValue
            )
        }
    }

    private suspend fun fetchDualCatalog(
        query: String?,
        genre: String?,
        type: String?,
        status: String?,
        season: String?,
        year: String?,
        country: String?,
        minRating: Double?,
        ageRating: String,
        nsfwMode: String,
        sort: SortOption,
        page: Int,
        sectionKey: String?,
        defaultShowAdult: Boolean,
        catalogSource: CatalogSource = CatalogSource.MIXED,
        malAccessToken: String = ""
    ): CatalogResponse {
        val cleanQuery = query?.trim()?.takeIf { it.isNotEmpty() }
        val isRxAgeRating = !ageRating.equals("All", true) && ageRating.equals("Rx", true)
        val isHentaiGenre = genre.equals("Hentai", ignoreCase = true)
        val includeNsfw = true
        val nsfwOnly = isRxAgeRating || isHentaiGenre
        val adultFilterForAniList: Boolean? = when {
            nsfwOnly -> true
            !ageRating.equals("All", true) -> false
            else -> null
        }

        val isMalSpecialSection = sectionKey in setOf(
            "top_100_mal", "top_all_time", "all",
            "top_tv", "tv_series", "tv",
            "latest", "airing",
            "most_favorite", "favorite",
            "top_hits", "trending", "bypopularity",
            "top_upcoming", "upcoming",
            "movies", "movie",
            "top_ova", "ova",
            "top_specials", "special",
            "mal_suggestions",
            "seasonal_current"
        ) || sectionKey?.startsWith("seasonal_") == true

        val needsAniListCountryOnly = country != null && !country.equals("All", true)
        val needsAniListAdultBrowse = nsfwOnly && cleanQuery == null && !isMalSpecialSection
        val isPureGenreBrowse = cleanQuery == null &&
            !genre.isNullOrBlank() &&
            !genre.equals("All", true) &&
            !isMalSpecialSection &&
            ageRating.equals("All", true)
        val useMixedCatalog = catalogSource == CatalogSource.MIXED &&
            !needsAniListAdultBrowse &&
            !needsAniListCountryOnly &&
            !isMalSpecialSection &&
            ageRating.equals("All", true)

        if (useMixedCatalog) {
            return kotlinx.coroutines.coroutineScope {
                val aniScoreThreshold = minRating?.let { ((it * 10.0).toInt() - 1).coerceIn(1, 99) }
                val malDeferred = async {
                    runCatching {
                        malApiClient.searchAnime(
                            query = cleanQuery,
                            categoryKey = sectionKey,
                            genre = genre,
                            type = type,
                            status = status,
                            season = season,
                            yearFilter = year,
                            minScore = minRating,
                            ageRating = null,
                            includeNsfw = includeNsfw,
                            nsfwOnly = nsfwOnly,
                            sort = sort,
                            malAccessToken = malAccessToken,
                            page = page,
                            limit = 20
                        )
                    }.getOrNull()
                }
                val aniDeferred = async {
                    runCatching {
                        aniListClient.discoverCatalog(
                            query = cleanQuery,
                            genre = genre,
                            type = type,
                            status = status,
                            season = season,
                            yearFilter = year,
                            country = country,
                            minScoreGreater = aniScoreThreshold,
                            sort = sort,
                            page = page,
                            perPage = 25,
                            adultFilter = adultFilterForAniList
                        )
                    }.getOrNull()
                }
                val malRes = malDeferred.await()
                val aniRes = aniDeferred.await()
                val mergedItems = mergeAnimeLists(
                    aniRes?.items.orEmpty(),
                    malRes?.items.orEmpty()
                )
                val genres = com.example.data.remote.anilist.AniListMapper.dedupeGenres(
                    aniRes?.availableGenres.orEmpty() + aniListClient.getCachedGenresOrDefault()
                )
                CatalogResponse(
                    items = mergedItems,
                    totalCount = maxOf(
                        mergedItems.size,
                        (aniRes?.totalCount ?: 0) + (malRes?.totalItems ?: 0)
                    ),
                    availableGenres = genres,
                    currentPage = page,
                    hasNextPage = (aniRes?.hasNextPage == true) || (malRes?.hasNextPage == true)
                )
            }
        }

        val useMalPrimary = !needsAniListAdultBrowse && !isPureGenreBrowse && (
            isMalSpecialSection ||
                (!ageRating.equals("All", true) && !isRxAgeRating) ||
                (catalogSource == CatalogSource.MAL && !needsAniListCountryOnly)
            )

        if (useMalPrimary) {
            val malRes = malApiClient.searchAnime(
                query = cleanQuery,
                categoryKey = sectionKey,
                genre = genre,
                type = type,
                status = status,
                season = season,
                yearFilter = year,
                minScore = minRating,
                ageRating = ageRating.takeIf { !it.equals("All", true) },
                includeNsfw = includeNsfw,
                nsfwOnly = nsfwOnly,
                sort = sort,
                malAccessToken = malAccessToken,
                page = page,
                limit = 25
            )
            val hasSecondaryFilters = (!genre.isNullOrBlank() && !genre.equals("All", true)) ||
                (!year.isNullOrBlank() && !year.equals("All", true)) ||
                (minRating != null && minRating > 0.0) ||
                nsfwOnly
            if (!aniListClient.hasFetchedServerGenres() && NetworkUtils.isOnline(appContext)) {
                runCatching { aniListClient.fetchGenres(hideAdult = !includeNsfw) }
            }
            val liveGenres = aniListClient.getCachedGenresOrDefault()
            if (malRes.succeeded && (malRes.items.isNotEmpty() || (!hasSecondaryFilters && cleanQuery != null))) {
                val maxCap = if (sectionKey == "top_100_mal") 100 else Int.MAX_VALUE
                return CatalogResponse(
                    items = malRes.items,
                    totalCount = minOf(maxCap, malRes.totalItems.coerceAtLeast(malRes.items.size)),
                    availableGenres = liveGenres,
                    currentPage = malRes.currentPage,
                    hasNextPage = malRes.hasNextPage && (sectionKey != "top_100_mal" || page < 4)
                )
            }
            if (sectionKey == "top_100_mal" && page == 1 && type.equals("All", true) && ageRating.equals("All", true)) {
                val cachedHomeTop = cachedNormalHomeFeed?.top100Mal.orEmpty()
                if (cachedHomeTop.isNotEmpty()) {
                    return CatalogResponse(
                        items = cachedHomeTop,
                        totalCount = cachedHomeTop.size,
                        availableGenres = liveGenres,
                        currentPage = 1,
                        hasNextPage = false
                    )
                }
            }
            val isNonRxAgeRatingFilter = !ageRating.equals("All", true) && !isRxAgeRating
            if (isNonRxAgeRatingFilter) {
                if (malRes.succeeded) {
                    return CatalogResponse(
                        items = emptyList(),
                        totalCount = 0,
                        availableGenres = liveGenres,
                        currentPage = malRes.currentPage,
                        hasNextPage = false
                    )
                }
                error("MyAnimeList request failed. Tap Retry.")
            }
            if (ageRating.equals("All", true) || nsfwOnly || (!isMalSpecialSection && hasSecondaryFilters)) {
                val fallbackScore = minRating?.let { ((it * 10.0).toInt() - 1).coerceIn(1, 99) }
                val aniFallback = runCatching {
                    aniListClient.discoverCatalog(
                        query = cleanQuery,
                        genre = genre,
                        type = type,
                        status = status,
                        season = season,
                        yearFilter = year,
                        country = country,
                        minScoreGreater = fallbackScore,
                        sort = sort,
                        page = page,
                        perPage = 30,
                        adultFilter = adultFilterForAniList
                    )
                }.getOrNull()
                if (aniFallback != null) return aniFallback
            }
            error("MyAnimeList request failed. Tap Retry.")
        }

        val aniScoreThreshold = minRating?.let { ((it * 10.0).toInt() - 1).coerceIn(1, 99) }
        val aniResult = runCatching {
            aniListClient.discoverCatalog(
                query = cleanQuery,
                genre = genre,
                type = type,
                status = status,
                season = season,
                yearFilter = year,
                country = country,
                minScoreGreater = aniScoreThreshold,
                sort = sort,
                page = page,
                perPage = 30,
                adultFilter = adultFilterForAniList
            )
        }.getOrNull()
        if (aniResult != null && aniResult.items.isNotEmpty()) {
            return aniResult
        }
        if ((!genre.isNullOrBlank() && !genre.equals("All", true)) || isRxAgeRating) {
            val malFallback = malApiClient.searchAnime(
                query = cleanQuery,
                categoryKey = sectionKey,
                genre = genre,
                type = type,
                status = status,
                season = season,
                yearFilter = year,
                minScore = minRating,
                ageRating = ageRating.takeIf { !it.equals("All", true) },
                includeNsfw = includeNsfw,
                nsfwOnly = nsfwOnly,
                sort = sort,
                malAccessToken = malAccessToken,
                page = page,
                limit = 25
            )
            if (malFallback.succeeded && malFallback.items.isNotEmpty()) {
                return CatalogResponse(
                    items = malFallback.items,
                    totalCount = malFallback.totalItems.coerceAtLeast(malFallback.items.size),
                    availableGenres = aniListClient.getCachedGenresOrDefault(),
                    currentPage = malFallback.currentPage,
                    hasNextPage = malFallback.hasNextPage
                )
            }
        }
        return aniResult ?: CatalogResponse(
            items = emptyList(),
            totalCount = 0,
            availableGenres = aniListClient.getCachedGenresOrDefault(),
            currentPage = page,
            hasNextPage = false
        )
    }

    fun peekCachedSchedule(): ScheduleResponse? {
        if (!isLiveNormalMode() || (useTestApiCached && testApiDataSource.isConfigured())) return null
        return aniListClient.peekCachedSchedule(hideAdult = false)
    }

    suspend fun getSchedule(dateIso: String? = null): Result<ScheduleResponse> = safeApiCall {
        ensureGateAllowed()
        NetworkTimeZoneResolver.resolveTimeZone(networkModule.mediaOkHttpClient, networkModule.moshi)
        val prefs = prefsRepo.preferencesFlow.first()
        when {
            isUseTestApiEnabled() -> testApiDataSource.getSchedule(dateIso)
            isLiveNormalMode() -> {
                val baseSchedule = aniListClient.fetchSchedule(dateIso, hideAdult = false)
                if (prefs.catalogSource == CatalogSource.MAL) {
                    baseSchedule.copy(
                        days = baseSchedule.days.map { day ->
                            day.copy(
                                slots = day.slots.map { slot ->
                                    val malId = slot.anime.malId
                                    if (malId != null && malId > 0) {
                                        val malKey = "mal_$malId"
                                        val cachedMal = AniListMapper.peekSummary(malKey)
                                        val mappedItem = cachedMal ?: slot.anime.copy(id = malKey)
                                        AniListMapper.cacheSummaryIfAbsent(mappedItem)
                                        slot.copy(anime = mappedItem)
                                    } else {
                                        slot
                                    }
                                }
                            )
                        }
                    )
                } else {
                    baseSchedule
                }
            }
            else -> api.getSchedule(dateIso)
        }
    }

    suspend fun getAnimeDetail(animeId: String, forceRefresh: Boolean = false): Result<AnimeDetailResponse> = safeApiCall {
        try {
            ensureGateAllowed()
            val prefs = prefsRepo.preferencesFlow.first()
            val response = when {
                isUseTestApiEnabled() -> testApiDataSource.getAnimeDetail(animeId)
                isLiveNormalMode() -> {
                    val preferMalImages = prefs.catalogSource == CatalogSource.MAL
                    val isMixedMode = prefs.catalogSource == CatalogSource.MIXED
                    val cached = getCachedAnimeDetailFast(animeId)?.let {
                        applyCachedImagesToDetail(it, allowAniZipOverride = !preferMalImages)
                    }
                    if (!forceRefresh && cached != null) {
                        downloadScope.launch {
                            val enriched = runCatching {
                                aniListClient.enrichDetailInBackground(animeId, cached, preferMalImages = preferMalImages)
                            }.getOrNull()
                            if (enriched != null) {
                                val mergedEnriched = mergeDetailPreservingCached(cached, enriched, preferMalImages = preferMalImages)
                                if (isAnimeDetailDifferent(cached, mergedEnriched)) {
                                    persistDetailSafely(animeId, mergedEnriched, preferMalImages = preferMalImages)
                                    _liveDetailUpdates.tryEmit(animeId to mergedEnriched)
                                }
                            }
                        }
                        return@safeApiCall cached
                    }

                    // Fast MAL-first path in Mixed mode so Details opens immediately with MAL metadata
                    // and the clicked anime's picture instead of blocking on AniList/ani.zip.
                    val fastMal = if (isMixedMode && cached == null) {
                        runCatching {
                            aniListClient.fetchFastMalDetail(animeId, forceRefresh = forceRefresh)
                        }.getOrNull()
                    } else {
                        null
                    }
                    val freshRaw = fastMal ?: aniListClient.fetchAnimeDetail(
                        animeId = animeId,
                        forceRefresh = forceRefresh,
                        preferMalPrimary = preferMalImages || isMixedMode,
                        preferMalImages = preferMalImages,
                        skipSlowEnrichment = true
                    )
                    val merged = mergeDetailPreservingCached(cached, freshRaw, preferMalImages = preferMalImages)
                    recordDetailImages(animeId, merged.anime, allowAniZipPriority = !preferMalImages)
                    val changed = cached == null || isAnimeDetailDifferent(cached, merged)
                    if (changed) {
                        persistDetailSafely(animeId, merged, preferMalImages = preferMalImages)
                    } else {
                        aniListClient.cacheDetail(animeId, merged)
                    }
                    downloadScope.launch {
                        val enrichedRaw = runCatching {
                            aniListClient.enrichDetailInBackground(animeId, merged, preferMalImages = preferMalImages)
                        }.getOrNull()
                        if (enrichedRaw != null) {
                            val mergedEnriched = mergeDetailPreservingCached(merged, enrichedRaw, preferMalImages = preferMalImages)
                            recordDetailImages(animeId, mergedEnriched.anime, allowAniZipPriority = !preferMalImages)
                            if (isAnimeDetailDifferent(merged, mergedEnriched)) {
                                persistDetailSafely(animeId, mergedEnriched, preferMalImages = preferMalImages)
                                _liveDetailUpdates.tryEmit(animeId to mergedEnriched)
                            }
                        }
                    }
                    merged
                }
                else -> api.getAnimeDetail(animeId)
            }
            response
        } catch (t: Throwable) {
            if (isLiveNormalMode()) {
                val cached = getCachedAnimeDetailFast(animeId)
                if (cached != null) return@safeApiCall cached
            }
            val completedDownloads = dao.getCompletedDownloadsForAnime(animeId)
                .filter { isExistingFileUri(it.localMediaPath) }
            if (completedDownloads.isEmpty()) throw t
            val first = completedDownloads.first()
            val watchlist = dao.observeWatchlistEntry(animeId).first()
            val maxEp = maxOf(
                watchlist?.totalEpisodes ?: 0,
                completedDownloads.maxOf { it.episodeNumber }
            ).coerceAtLeast(1)
            val episodes = completedDownloads.map { dl ->
                EpisodeItem(
                    number = dl.episodeNumber,
                    title = dl.episodeTitle,
                    durationSeconds = 24 * 60,
                    isFiller = false,
                    releasedAt = "Downloaded"
                )
            }
            AnimeDetailResponse(
                anime = AnimeDetail(
                    id = animeId,
                    title = first.animeTitle,
                    japaneseTitle = "",
                    synopsis = "Playing offline from your saved downloads.",
                    posterKey = first.posterKey,
                    bannerKey = first.posterKey,
                    accentColor = watchlist?.accentColor ?: "#FF5E3A",
                    rating = watchlist?.rating ?: 8.0,
                    year = 2026,
                    season = "",
                    studio = "",
                    status = watchlist?.status ?: "Offline",
                    type = watchlist?.type ?: "TV",
                    subEpisodes = completedDownloads.count { it.audioType.equals("Sub", ignoreCase = true) },
                    dubEpisodes = completedDownloads.count { it.audioType.equals("Dub", ignoreCase = true) },
                    totalEpisodes = maxEp,
                    durationMinutes = 24,
                    quality = first.quality,
                    ageRating = watchlist?.ageRating ?: "PG-13",
                    trendingRank = 0,
                    releaseDay = "",
                    releaseTime = "",
                    genres = emptyList(),
                    episodes = episodes
                ),
                related = emptyList()
            )
        }
    }

    fun resolveCommentAuthor(prefs: UserPreferences): String {
        val profileName = prefs.displayName.trim()
        if (profileName.isNotBlank() && !profileName.equals("Demo", ignoreCase = true)) {
            return profileName.take(13)
        }
        return prefs.commentAvatarName.takeIf { it.isNotBlank() }
            ?: prefs.anilistUsername.takeIf { it.isNotBlank() }
            ?: prefs.malUsername.takeIf { it.isNotBlank() }
            ?: profileName.ifBlank { "AniLab Viewer" }
    }

    suspend fun ensureCommentUserId(): String = prefsRepo.ensureCommentUserId()

    suspend fun setCommentsBackendUrl(url: String) {
        prefsRepo.setCommentsBackendUrl(url)
    }

    suspend fun setCommentCharacterAvatar(name: String, malImageUrl: String) {
        prefsRepo.setCommentCharacterAvatar(name, malImageUrl)
    }

    suspend fun fetchDefaultProfileAvatars(): List<com.example.data.model.MalCharacterItem> =
        commentsBackendClient.fetchDefaultProfileAvatars()

    suspend fun fetchMalCharacters(
        malId: Int?,
        fallbackTitle: String = "",
        anilistId: Int? = null
    ): List<com.example.data.model.MalCharacterItem> =
        commentsBackendClient.fetchMalCharacters(malId, fallbackTitle, anilistId)

    suspend fun getAnimeComments(animeId: String, forceRefresh: Boolean = false): Result<CommentsResponse> = safeApiCall {
        try {
            val prefs = prefsRepo.preferencesFlow.first()
            if (commentsBackendClient.isConfigured(prefs.commentsBackendUrl)) {
                val viewerId = prefsRepo.ensureCommentUserId()
                val remote = commentsBackendClient.fetchComments(
                    baseUrl = prefs.commentsBackendUrl,
                    animeId = animeId,
                    viewerId = viewerId,
                    forceRefresh = forceRefresh
                )
                if (remote.isSuccess) return@safeApiCall remote.getOrThrow()
            }
            when {
                isUseTestApiEnabled() -> testApiDataSource.getDefaultComments(animeId)
                isLiveNormalMode() -> CommentsResponse(animeId = animeId, totalCount = 0, comments = emptyList())
                else -> api.getAnimeComments(animeId)
            }
        } catch (_: Throwable) {
            CommentsResponse(animeId = animeId, totalCount = 0, comments = emptyList())
        }
    }

    suspend fun postAnimeComment(
        animeId: String,
        content: String,
        gifUrl: String? = null,
        parentCommentId: String? = null,
        replyToAuthor: String? = null,
        episodeTag: String? = null
    ): Result<com.example.data.model.AnimeComment>? {
        val prefs = prefsRepo.preferencesFlow.first()
        if (!commentsBackendClient.isConfigured(prefs.commentsBackendUrl)) return null
        val userId = prefsRepo.ensureCommentUserId()
        return commentsBackendClient.postComment(
            baseUrl = prefs.commentsBackendUrl,
            animeId = animeId,
            userId = userId,
            author = resolveCommentAuthor(prefs),
            avatarUrl = prefs.commentAvatarUrl.takeIf { it.isNotBlank() },
            content = content,
            gifUrl = gifUrl,
            parentCommentId = parentCommentId,
            replyToAuthor = replyToAuthor,
            episodeTag = episodeTag
        )
    }

    suspend fun toggleAnimeCommentLike(animeId: String, commentId: String): Result<Pair<Boolean, Int>>? {
        val prefs = prefsRepo.preferencesFlow.first()
        if (!commentsBackendClient.isConfigured(prefs.commentsBackendUrl)) return null
        val userId = prefsRepo.ensureCommentUserId()
        commentsBackendClient.invalidateCommentsCache(animeId)
        return commentsBackendClient.toggleLike(prefs.commentsBackendUrl, animeId, commentId, userId)
    }

    suspend fun deleteAnimeComment(animeId: String, commentId: String): Result<Boolean>? {
        val prefs = prefsRepo.preferencesFlow.first()
        if (!commentsBackendClient.isConfigured(prefs.commentsBackendUrl)) return null
        val userId = prefsRepo.ensureCommentUserId()
        commentsBackendClient.invalidateCommentsCache(animeId)
        return commentsBackendClient.deleteComment(prefs.commentsBackendUrl, animeId, commentId, userId)
    }

    suspend fun reportAnimeComment(animeId: String, commentId: String): Result<Boolean>? {
        val prefs = prefsRepo.preferencesFlow.first()
        if (!commentsBackendClient.isConfigured(prefs.commentsBackendUrl)) return null
        val userId = prefsRepo.ensureCommentUserId()
        return commentsBackendClient.reportComment(prefs.commentsBackendUrl, animeId, commentId, userId)
    }

    suspend fun fetchSfwGifs(
        category: String = "happy",
        query: String = ""
    ): com.example.data.remote.comments.GifFetchResult {
        val prefs = prefsRepo.preferencesFlow.first()
        return commentsBackendClient.fetchGifs(prefs.commentsBackendUrl, category, query)
    }

    suspend fun connectGlobalLiveChat(
        onEvent: (com.example.data.remote.comments.LiveChatEvent) -> Unit
    ): com.example.data.remote.comments.LiveChatConnection? {
        val prefs = prefsRepo.preferencesFlow.first()
        if (!commentsBackendClient.isConfigured(prefs.commentsBackendUrl)) return null
        return commentsBackendClient.connectLiveChat(prefs.commentsBackendUrl, onEvent)
    }

    suspend fun getNotifications(): Result<NotificationsResponse> = safeApiCall {
        ensureGateAllowed()
        NetworkTimeZoneResolver.resolveTimeZone(networkModule.mediaOkHttpClient, networkModule.moshi)
        when {
            isUseTestApiEnabled() -> testApiDataSource.getNotifications()
            isLiveNormalMode() -> aniListClient.fetchNotifications(hideAdult = false)
            else -> api.getNotifications()
        }
    }

    suspend fun checkAndRefreshEpisodesIfChanged(animeId: String): AnimeDetailResponse? = withContext(Dispatchers.IO) {
        if (!NetworkUtils.isOnline(appContext) || !isLiveNormalMode()) return@withContext null
        val previous = getCachedAnimeDetailFast(animeId)
        val prefs = prefsRepo.preferencesFlow.first()
        val preferMalImages = prefs.catalogSource == CatalogSource.MAL
        val freshRaw = runCatching {
            aniListClient.fetchAnimeDetail(
                animeId = animeId,
                forceRefresh = true,
                preferMalPrimary = preferMalImages || prefs.catalogSource == CatalogSource.MIXED,
                preferMalImages = preferMalImages,
                skipSlowEnrichment = false
            )
        }.getOrNull() ?: return@withContext null
        val merged = mergeDetailPreservingCached(previous, freshRaw, preferMalImages = preferMalImages)
        if (previous == null || isAnimeDetailDifferent(previous, merged)) {
            persistDetailSafely(animeId, merged, preferMalImages = preferMalImages)
            _liveDetailUpdates.tryEmit(animeId to merged)
        }
        merged
    }

    private suspend fun persistDetailSafely(
        animeId: String,
        detailResp: AnimeDetailResponse,
        preferMalImages: Boolean = false
    ) {
        runCatching {
            recordDetailImages(animeId, detailResp.anime, allowAniZipPriority = !preferMalImages)
            val finalResp = applyCachedImagesToDetail(detailResp, allowAniZipOverride = !preferMalImages)
            AniListMapper.updateSummary(finalResp.anime.toSummary())
            aniListClient.cacheDetail(animeId, finalResp)
            streamAggregator.invalidateAnime(animeId)
            downloadProbeSessions.keys.removeIf { it.startsWith("$animeId:") }
            val json = detailResponseAdapter.toJson(finalResp)
            val now = System.currentTimeMillis()
            val detailEntity = CachedAnimeDetailEntity(
                animeId = animeId,
                malId = finalResp.anime.malId,
                jikanRating = finalResp.anime.rating,
                jikanAgeRating = finalResp.anime.ageRating,
                responseJson = json,
                updatedAtMillis = now
            )
            dao.upsertCachedAnimeDetail(detailEntity)
            dao.updateWatchlistEpisodeCounts(
                animeId = animeId,
                subEpisodes = finalResp.anime.subEpisodes,
                dubEpisodes = finalResp.anime.dubEpisodes,
                totalEpisodes = finalResp.anime.totalEpisodes
            )
            if (finalResp.anime.id != animeId) {
                dao.upsertCachedAnimeDetail(detailEntity.copy(animeId = finalResp.anime.id))
                streamAggregator.invalidateAnime(finalResp.anime.id)
                downloadProbeSessions.keys.removeIf { it.startsWith("${finalResp.anime.id}:") }
                dao.updateWatchlistEpisodeCounts(
                    animeId = finalResp.anime.id,
                    subEpisodes = finalResp.anime.subEpisodes,
                    dubEpisodes = finalResp.anime.dubEpisodes,
                    totalEpisodes = finalResp.anime.totalEpisodes
                )
            }
        }
    }

    private suspend fun fetchRemoteEpisodeStream(
        animeId: String,
        episodeNumber: Int,
        onProgressiveUpdate: ((EpisodeStreamResponse) -> Unit)? = null
    ): EpisodeStreamResponse {
        val prefs = prefsRepo.preferencesFlow.first()
        return when {
            isUseTestApiEnabled() -> testApiDataSource.getEpisodeStream(animeId, episodeNumber)
            isLiveNormalMode() -> streamAggregator.getEpisodeStream(
                animeId = animeId,
                episodeNumber = episodeNumber,
                showAdultServers = true,
                onlyEnglishAndJapaneseSubs = prefs.onlyEnglishAndJapaneseSubs,
                onProgressiveUpdate = onProgressiveUpdate
            )
            else -> api.getEpisodeStream(animeId, episodeNumber)
        }
    }

    suspend fun resolveOnDemandStreamServer(
        animeId: String,
        episodeNumber: Int,
        server: StreamServer
    ): Result<NativeProviderResult?> = safeApiCall {
        streamAggregator.resolveOnDemandServer(
            animeId = animeId,
            episodeNumber = episodeNumber,
            server = server,
            showAdultServers = true
        )
    }

    fun lastMiruroDiagnostic(): String = streamAggregator.lastMiruroDiagnostic()

    suspend fun getEpisodeStream(
        animeId: String,
        episodeNumber: Int,
        preferOfflineOnly: Boolean = false
    ): Result<EpisodeStreamResponse> = safeApiCall {
        val completedDownloads = dao.getCompletedDownloadsForAnime(animeId)
            .filter { isExistingFileUri(it.localMediaPath) }
        val downloadedEpNumbers = completedDownloads.map { it.episodeNumber }.toSet()
        val localDownload = completedDownloads.firstOrNull { it.episodeNumber == episodeNumber }
        val isOnline = NetworkUtils.isOnline(appContext)

        if (localDownload != null) {
            val offlineServer = StreamServer(
                id = "offline_${localDownload.id}",
                name = "Downloaded (${localDownload.audioType})",
                quality = localDownload.quality,
                audioType = localDownload.audioType,
                latencyMs = 0,
                kind = if (localDownload.localMediaPath.endsWith(".m3u8", ignoreCase = true)) "hls" else "mp4",
                url = localDownload.localMediaPath,
                referer = ""
            )
            val offlineManifest = HlsEpisodeDownloader.readOfflineSubtitlesManifest(
                localMediaPath = localDownload.localMediaPath,
                localSubtitlePath = localDownload.localSubtitlePath
            )
            val offlineSubs = buildList {
                if (offlineManifest.isNotEmpty()) {
                    offlineManifest.forEach { entry ->
                        add(
                            SubtitleTrack(
                                language = entry.language,
                                code = "OFFLINE_${entry.code.ifBlank { "SUB" }}",
                                sampleCue = "",
                                url = entry.fileUri
                            )
                        )
                    }
                } else {
                    val subPath = localDownload.localSubtitlePath
                    if (isExistingFileUri(subPath)) {
                        add(
                            SubtitleTrack(
                                language = localDownload.subtitleLanguage.ifBlank { "English" },
                                code = "OFFLINE_SUB",
                                sampleCue = "",
                                url = subPath!!
                            )
                        )
                    }
                }
                add(SubtitleTrack(language = "Off", code = "OFF", sampleCue = "", url = ""))
            }

            val cachedDetail = if (isOnline) {
                aniListClient.peekCachedDetail(animeId) ?: getCachedAnimeDetailFast(animeId)
            } else {
                aniListClient.peekCachedDetail(animeId)
            }
            val cachedTotalEps = maxOf(
                cachedDetail?.anime?.episodes?.size ?: 0,
                cachedDetail?.anime?.totalEpisodes ?: 0
            )
            if (preferOfflineOnly || !isOnline) {
                val watchlist = dao.observeWatchlistEntry(animeId).first()
                val sortedDownloaded = downloadedEpNumbers.sorted()
                val dlIdx = sortedDownloaded.indexOf(episodeNumber)
                val prevDownloaded = if (dlIdx > 0) sortedDownloaded[dlIdx - 1] else null
                val nextDownloaded = if (dlIdx >= 0 && dlIdx < sortedDownloaded.lastIndex) sortedDownloaded[dlIdx + 1] else null
                val totalEps = maxOf(
                    watchlist?.totalEpisodes ?: 0,
                    cachedTotalEps,
                    sortedDownloaded.maxOrNull() ?: 0,
                    episodeNumber
                ).coerceAtLeast(1)
                return@safeApiCall EpisodeStreamResponse(
                    animeId = animeId,
                    animeTitle = localDownload.animeTitle,
                    posterKey = localDownload.posterKey,
                    accentColor = watchlist?.accentColor ?: "#FF5E3A",
                    episodeNumber = episodeNumber,
                    episodeTitle = localDownload.episodeTitle,
                    durationSeconds = 24 * 60,
                    servers = listOf(offlineServer),
                    subtitles = offlineSubs,
                    prevEpisodeNumber = if (!isOnline) prevDownloaded else if (episodeNumber > 1) episodeNumber - 1 else prevDownloaded,
                    nextEpisodeNumber = if (!isOnline) nextDownloaded else if (episodeNumber < totalEps) episodeNumber + 1 else nextDownloaded,
                    totalAvailableEpisodes = totalEps,
                    downloadedEpisodeNumbers = downloadedEpNumbers,
                    isFromDownloads = preferOfflineOnly
                )
            }

            // Online and launched normally: play local download IMMEDIATELY and enrich with remote servers asynchronously
            val watchlist = dao.observeWatchlistEntry(animeId).first()
            val sortedDownloaded = downloadedEpNumbers.sorted()
            val dlIdx = sortedDownloaded.indexOf(episodeNumber)
            val prevDownloaded = if (dlIdx > 0) sortedDownloaded[dlIdx - 1] else null
            val nextDownloaded = if (dlIdx >= 0 && dlIdx < sortedDownloaded.lastIndex) sortedDownloaded[dlIdx + 1] else null
            val totalEps = maxOf(
                watchlist?.totalEpisodes ?: 0,
                cachedTotalEps,
                sortedDownloaded.maxOrNull() ?: 0,
                episodeNumber
            ).coerceAtLeast(1)

            downloadScope.launch {
                val remote = withTimeoutOrNull(7_000L) {
                    runCatching { fetchRemoteEpisodeStream(animeId, episodeNumber) }.getOrNull()
                }
                if (remote != null) {
                    val mergedSubs = (offlineSubs.filter { it.code != "OFF" } + remote.subtitles)
                        .distinctBy {
                            if (it.code.equals("OFF", ignoreCase = true)) {
                                "OFF"
                            } else {
                                it.url.trim().ifBlank { "${it.language.lowercase()}|${it.code}" }
                            }
                        }
                    val mergedTotal = maxOf(remote.totalAvailableEpisodes, totalEps)
                    val mergedNext = if (episodeNumber < mergedTotal) episodeNumber + 1 else remote.nextEpisodeNumber
                    val mergedPrev = if (episodeNumber > 1) episodeNumber - 1 else remote.prevEpisodeNumber
                    _liveStreamUpdates.tryEmit(
                        remote.copy(
                            servers = listOf(offlineServer) + remote.servers,
                            subtitles = mergedSubs,
                            totalAvailableEpisodes = mergedTotal,
                            prevEpisodeNumber = mergedPrev,
                            nextEpisodeNumber = mergedNext,
                            downloadedEpisodeNumbers = downloadedEpNumbers,
                            isFromDownloads = preferOfflineOnly
                        )
                    )
                }
            }

            return@safeApiCall EpisodeStreamResponse(
                animeId = animeId,
                animeTitle = localDownload.animeTitle,
                posterKey = localDownload.posterKey,
                accentColor = watchlist?.accentColor ?: "#FF5E3A",
                episodeNumber = episodeNumber,
                episodeTitle = localDownload.episodeTitle,
                durationSeconds = 24 * 60,
                servers = listOf(offlineServer),
                subtitles = offlineSubs,
                prevEpisodeNumber = if (episodeNumber > 1) episodeNumber - 1 else prevDownloaded,
                nextEpisodeNumber = if (episodeNumber < totalEps) episodeNumber + 1 else nextDownloaded,
                totalAvailableEpisodes = totalEps,
                downloadedEpisodeNumbers = downloadedEpNumbers,
                isFromDownloads = preferOfflineOnly
            )
        }

        if (!isOnline) {
            error("No internet connection. Episode $episodeNumber is not downloaded.")
        }

        val remote = fetchRemoteEpisodeStream(
            animeId = animeId,
            episodeNumber = episodeNumber,
            onProgressiveUpdate = { updated ->
                _liveStreamUpdates.tryEmit(
                    updated.copy(
                        downloadedEpisodeNumbers = downloadedEpNumbers,
                        isFromDownloads = preferOfflineOnly
                    )
                )
            }
        )
        remote.copy(
            downloadedEpisodeNumbers = downloadedEpNumbers,
            isFromDownloads = preferOfflineOnly
        )
    }

    suspend fun probeDownloadOptions(
        animeId: String,
        episodeNumber: Int,
        preferredServerId: String = "",
        requestedAudio: String = "Sub"
    ): Result<StreamDownloadOptions> = safeApiCall {
        probeDownloadOptionsProgressive(animeId, episodeNumber, preferredServerId, requestedAudio).last()
    }

    internal fun filterDownloadEligibleServers(
        servers: List<StreamServer>,
        onlyReady: Boolean
    ): List<StreamServer> {
        return servers.filter { srv ->
            val isEmbed = srv.kind.equals("embed", ignoreCase = true) ||
                srv.kind.equals("iframe", ignoreCase = true) ||
                srv.url.contains("/embed", ignoreCase = true) ||
                srv.url.startsWith("file://", ignoreCase = true)
            if (isEmbed) return@filter false
            if (onlyReady) {
                streamAggregator.isDownloadableDirectServer(srv)
            } else {
                streamAggregator.isDownloadableDirectServer(srv) ||
                    srv.kind.equals("ondemand", ignoreCase = true)
            }
        }.sortedWith(
            compareBy<StreamServer> { srv ->
                val isReadyDirect = streamAggregator.isDownloadableDirectServer(srv)
                when {
                    isReadyDirect && com.example.data.remote.providers.ProviderCatalog.isMiruroServer(srv.providerId, srv.name) -> 0
                    isReadyDirect -> 1
                    else -> 2
                }
            }
        )
    }

    fun probeDownloadOptionsProgressive(
        animeId: String,
        episodeNumber: Int,
        preferredServerId: String = "",
        requestedAudio: String = "Sub"
    ): Flow<StreamDownloadOptions> = channelFlow {
        val prefs = prefsRepo.preferencesFlow.first()
        val onlyEnJa = prefs.onlyEnglishAndJapaneseSubs
        val onlyReadyMode = prefs.showOnlyReadyOrEmbedServers
        val sessionKey = "$animeId:$episodeNumber"
        var effectiveServers: List<StreamServer>
        var effectiveSubtitles: List<SubtitleTrack>
        var targetServerId = preferredServerId

        fun buildQuickProgressOptions(
            servers: List<StreamServer>,
            subtitles: List<SubtitleTrack>,
            selectedId: String,
            probing: Boolean = true
        ): StreamDownloadOptions {
            val eligible = filterDownloadEligibleServers(servers, onlyReady = onlyReadyMode)
            val pickedDirect = eligible.firstOrNull { it.id == selectedId }
                ?: eligible.firstOrNull {
                    !it.kind.equals("ondemand", true) &&
                        it.audioType.equals(requestedAudio, true) &&
                        com.example.data.remote.providers.ProviderCatalog.isMiruroServer(it.providerId, it.name)
                }
                ?: eligible.firstOrNull { !it.kind.equals("ondemand", true) && it.audioType.equals(requestedAudio, true) }
                ?: eligible.firstOrNull {
                    !it.kind.equals("ondemand", true) &&
                        com.example.data.remote.providers.ProviderCatalog.isMiruroServer(it.providerId, it.name)
                }
                ?: eligible.firstOrNull { !it.kind.equals("ondemand", true) }
                ?: eligible.firstOrNull()
            // Strictly scope audio tracks to the currently selected server URL so unrelated providers never leak phantom languages
            // and re-probing the same server never flickers from N manifest tracks down to 1 inferred track.
            val audios = if (pickedDirect != null) {
                val urlKey = pickedDirect.url.trim()
                val cachedForServer = if (urlKey.isNotBlank()) serverAudioTrackCache[urlKey].orEmpty() else emptyList()
                cachedForServer.ifEmpty { StreamPlaylistParser.inferServerAudioOptions(pickedDirect) }
            } else {
                listOf(
                    com.example.data.model.DetectedAudioOption(
                        label = "Japanese (Sub)",
                        audioType = "Sub",
                        language = "ja"
                    )
                )
            }
            val rawSubs = buildList {
                add(com.example.data.model.DetectedSubtitleOption(id = "SUB_OFF", label = "Off", language = "off", url = ""))
                subtitles.filter { !it.code.equals("OFF", true) && it.url.isNotBlank() }.forEach { sub ->
                    val label = sub.language.trim().ifBlank { sub.code.ifBlank { "English" } }
                    add(
                        com.example.data.model.DetectedSubtitleOption(
                            id = com.example.data.model.buildDetectedSubtitleId(sub.url.trim(), label, sub.providerId),
                            label = label,
                            language = sub.code.ifBlank { label },
                            url = sub.url.trim(),
                            providerId = sub.providerId,
                            referer = sub.referer,
                            headers = sub.headers
                        )
                    )
                }
            }
            return StreamDownloadOptions(
                servers = eligible,
                qualities = listOf(
                    com.example.data.model.DetectedQualityOption(label = "1080P", height = 1080),
                    com.example.data.model.DetectedQualityOption(label = "720P", height = 720),
                    com.example.data.model.DetectedQualityOption(label = "480P", height = 480)
                ),
                audioOptions = audios,
                subtitles = StreamPlaylistParser.disambiguateSubtitleOptions(rawSubs),
                selectedServerId = pickedDirect?.id.orEmpty(),
                isProbing = probing,
                isValidatingSubtitles = probing && rawSubs.size > 1
            )
        }

        if (isLiveNormalMode()) {
            val now = System.currentTimeMillis()
            val existing = downloadProbeSessions[sessionKey]?.takeIf {
                now - it.timestampMs < 10 * 60_000L
            }
            val clickedOnDemand = if (!onlyReadyMode && preferredServerId.isNotBlank()) {
                existing?.onDemandServers?.firstOrNull { it.id == preferredServerId }
                    ?: if (preferredServerId.startsWith("ondemand_", ignoreCase = true)) {
                        val rawPid = preferredServerId.removePrefix("ondemand_").substringBefore("_")
                        val audioCode = if (requestedAudio.equals("Dub", ignoreCase = true)) "dub" else "sub"
                        StreamServer(
                            id = preferredServerId,
                            name = rawPid.replaceFirstChar { it.uppercase() },
                            quality = "On-Demand",
                            audioType = requestedAudio.ifBlank { "Sub" },
                            latencyMs = 80,
                            kind = "ondemand",
                            providerId = rawPid,
                            audioCode = audioCode
                        )
                    } else null
            } else {
                null
            }

            var directServers = existing?.directServers.orEmpty()
            var onDemandServers = if (onlyReadyMode) emptyList() else existing?.onDemandServers.orEmpty()
            var probedHlsUrls = existing?.probedHlsUrls.orEmpty()
            val cachedPlayerSubs = getCachedPlayerSubtitles(animeId, episodeNumber)
            var accumulatedSubs = mergeUniqueSubtitles(
                base = existing?.subtitles.orEmpty(),
                extra = cachedPlayerSubs
            )
            val needInitialFetch = existing == null || directServers.isEmpty()

            if (existing != null && (directServers.isNotEmpty() || onDemandServers.isNotEmpty())) {
                send(
                    buildQuickProgressOptions(
                        servers = (directServers + onDemandServers).distinctBy { "${it.id}_${it.audioCode}" },
                        subtitles = VttSubtitleParser.filterSubtitlesForMenu(accumulatedSubs, onlyEnJa),
                        selectedId = targetServerId,
                        probing = needInitialFetch || clickedOnDemand != null
                    )
                )
            }

            // Use the exact same streamAggregator.getEpisodeStream backend as video playback,
            // filtering strictly to non-embed (and ready-only when showOnlyReadyOrEmbedServers is ON).
            // Crucially, keep this channelFlow alive to consume progressive updates emitted by bgScope
            // after getEpisodeStream's fast ~950ms initial return, instead of closing with empty servers.
            if (needInitialFetch) {
                send(
                    buildQuickProgressOptions(
                        servers = emptyList(),
                        subtitles = VttSubtitleParser.filterSubtitlesForMenu(accumulatedSubs, onlyEnJa),
                        selectedId = targetServerId,
                        probing = true
                    )
                )

                val maxAttempts = 2
                for (attempt in 1..maxAttempts) {
                    val progressiveUpdates = Channel<EpisodeStreamResponse>(Channel.UNLIMITED)
                    val initialStream = try {
                        streamAggregator.getEpisodeStream(
                            animeId = animeId,
                            episodeNumber = episodeNumber,
                            showAdultServers = true,
                            onlyEnglishAndJapaneseSubs = onlyEnJa,
                            onProgressiveUpdate = { partial ->
                                progressiveUpdates.trySend(partial)
                            }
                        )
                    } catch (ce: CancellationException) {
                        progressiveUpdates.close()
                        throw ce
                    } catch (_: Throwable) {
                        null
                    }

                    fun applyStreamSnapshot(snap: EpisodeStreamResponse) {
                        val eligibleFromStream = filterDownloadEligibleServers(snap.servers, onlyReady = onlyReadyMode)
                        val foundDirect = eligibleFromStream
                            .filter { streamAggregator.isDownloadableDirectServer(it) }
                            .distinctBy { "${it.providerId}:${it.audioCode}:${it.url}" }
                        if (foundDirect.isNotEmpty()) {
                            directServers = (directServers + foundDirect)
                                .distinctBy { "${it.providerId}:${it.audioCode}:${it.url}" }
                        }
                        if (!onlyReadyMode) {
                            val foundOnDemand = eligibleFromStream
                                .filter { it.kind.equals("ondemand", ignoreCase = true) }
                                .distinctBy { it.id }
                            if (foundOnDemand.isNotEmpty()) {
                                onDemandServers = (onDemandServers + foundOnDemand).distinctBy { it.id }
                            }
                        } else {
                            onDemandServers = emptyList()
                        }
                        if (snap.subtitles.isNotEmpty()) {
                            accumulatedSubs = mergeUniqueSubtitles(accumulatedSubs, snap.subtitles)
                        }
                    }

                    var streamComplete = initialStream?.isResolutionComplete == true
                    if (initialStream != null) {
                        applyStreamSnapshot(initialStream)
                        if (directServers.isNotEmpty() || (!onlyReadyMode && onDemandServers.isNotEmpty())) {
                            send(
                                buildQuickProgressOptions(
                                    servers = (directServers + onDemandServers).distinctBy { "${it.id}_${it.audioCode}" },
                                    subtitles = VttSubtitleParser.filterSubtitlesForMenu(accumulatedSubs, onlyEnJa),
                                    selectedId = targetServerId,
                                    probing = !streamComplete
                                )
                            )
                        }
                    }

                    // Keep listening for background progressive results while incomplete
                    // (longer wait when no ready direct servers have arrived yet; shorter grace window after first ready server).
                    val startedWaitMs = System.currentTimeMillis()
                    val hardWaitNoServerMs = if (attempt == 1) 14_000L else 10_000L
                    val graceAfterServerMs = 3_500L
                    var firstServerFoundAtMs = if (directServers.isNotEmpty()) startedWaitMs else 0L
                    try {
                        while (!streamComplete) {
                            val elapsed = System.currentTimeMillis() - startedWaitMs
                            val remainingMs = if (firstServerFoundAtMs > 0L) {
                                graceAfterServerMs - (System.currentTimeMillis() - firstServerFoundAtMs)
                            } else {
                                hardWaitNoServerMs - elapsed
                            }
                            if (remainingMs <= 0L) break
                            val nextSnap = withTimeoutOrNull(remainingMs.coerceAtMost(4_000L)) {
                                progressiveUpdates.receiveCatching().getOrNull()
                            } ?: continue
                            streamComplete = nextSnap.isResolutionComplete
                            val prevDirectCount = directServers.size
                            val prevSubCount = accumulatedSubs.size
                            applyStreamSnapshot(nextSnap)
                            if (firstServerFoundAtMs == 0L && directServers.isNotEmpty()) {
                                firstServerFoundAtMs = System.currentTimeMillis()
                            }
                            if (directServers.isNotEmpty() &&
                                (directServers.size != prevDirectCount || accumulatedSubs.size != prevSubCount || streamComplete)
                            ) {
                                send(
                                    buildQuickProgressOptions(
                                        servers = (directServers + onDemandServers).distinctBy { "${it.id}_${it.audioCode}" },
                                        subtitles = VttSubtitleParser.filterSubtitlesForMenu(accumulatedSubs, onlyEnJa),
                                        selectedId = targetServerId,
                                        probing = !streamComplete
                                    )
                                )
                            }
                        }
                    } finally {
                        progressiveUpdates.close()
                    }

                    if (directServers.isNotEmpty()) break
                    if (attempt < maxAttempts) {
                        delay(500L)
                        send(
                            buildQuickProgressOptions(
                                servers = emptyList(),
                                subtitles = VttSubtitleParser.filterSubtitlesForMenu(accumulatedSubs, onlyEnJa),
                                selectedId = targetServerId,
                                probing = true
                            )
                        )
                    }
                }
            }

            if (clickedOnDemand != null && !onlyReadyMode) {
                val resolved = resolveOnDemandStreamServer(animeId, episodeNumber, clickedOnDemand).getOrNull()
                if (resolved != null) {
                    val newDirect = resolved.servers.filter { streamAggregator.isDownloadableDirectServer(it) }
                    if (newDirect.isNotEmpty()) {
                        directServers = (newDirect + directServers)
                            .distinctBy { "${it.providerId}:${it.audioCode}:${it.url}" }
                        targetServerId = newDirect.firstOrNull {
                            it.audioType.equals(requestedAudio, ignoreCase = true)
                        }?.id ?: newDirect.first().id
                        onDemandServers = onDemandServers.filterNot { it.id == clickedOnDemand.id }
                    }
                    if (resolved.subtitles.isNotEmpty()) {
                        accumulatedSubs = mergeUniqueSubtitles(accumulatedSubs, resolved.subtitles)
                    }
                }
            }

            val selectedDirect = directServers.firstOrNull { it.id == targetServerId }
                ?: directServers.firstOrNull {
                    it.audioType.equals(requestedAudio, ignoreCase = true) &&
                        com.example.data.remote.providers.ProviderCatalog.isMiruroServer(it.providerId, it.name)
                }
                ?: directServers.firstOrNull { it.audioType.equals(requestedAudio, ignoreCase = true) }
                ?: directServers.firstOrNull {
                    com.example.data.remote.providers.ProviderCatalog.isMiruroServer(it.providerId, it.name)
                }
                ?: directServers.firstOrNull()
            if (selectedDirect != null) {
                targetServerId = selectedDirect.id
            }

            // Scan HLS master manifests across ready direct servers strictly for #EXT-X-MEDIA:TYPE=SUBTITLES
            // (never merge their audio tracks into audioOptions so audio stays strictly scoped to the selected server).
            val subtitleScanCandidates = directServers.filter { srv ->
                (srv.kind.equals("hls", ignoreCase = true) || srv.url.contains(".m3u8", ignoreCase = true)) &&
                    srv.url.isNotBlank() &&
                    !srv.url.startsWith("file://", ignoreCase = true) &&
                    srv.url !in probedHlsUrls
            }.take(6)
            if (subtitleScanCandidates.isNotEmpty()) {
                val scannedMasters = coroutineScope {
                    subtitleScanCandidates.map { srv ->
                        async {
                            srv to withTimeoutOrNull(3_500L) {
                                StreamPlaylistParser.fetchAndParseHlsMaster(
                                    client = networkModule.mediaOkHttpClient,
                                    masterUrl = srv.url,
                                    referer = srv.referer,
                                    headers = srv.extraHeaders,
                                    playlistKey = srv.playlistKey
                                )
                            }
                        }
                    }.awaitAll()
                }
                probedHlsUrls = probedHlsUrls + subtitleScanCandidates.map { it.url }.toSet()
                scannedMasters.forEach { (srv, parsed) ->
                    val urlKey = srv.url.trim()
                    val serverAudios = parsed?.audioTracks.orEmpty()
                    if (urlKey.isNotBlank() && serverAudios.isNotEmpty()) {
                        serverAudioTrackCache[urlKey] = serverAudios
                    }
                }
                val hlsSubTracks = scannedMasters.flatMap { (srv, parsed) ->
                    parsed?.subtitleTracks.orEmpty().mapNotNull { opt ->
                        if (opt.url.isBlank() || opt.language.equals("off", ignoreCase = true)) null
                        else SubtitleTrack(
                            language = opt.label,
                            code = VttSubtitleParser.inferSubtitleCode(opt.label, opt.language),
                            sampleCue = "",
                            url = opt.url,
                            providerId = srv.providerId,
                            referer = srv.referer,
                            headers = srv.extraHeaders
                        )
                    }
                }
                if (hlsSubTracks.isNotEmpty()) {
                    accumulatedSubs = mergeUniqueSubtitles(accumulatedSubs, hlsSubTracks)
                }
            }

            val menuSubs = VttSubtitleParser.filterSubtitlesForMenu(accumulatedSubs, onlyEnJa)
            if (menuSubs.isNotEmpty()) {
                cachePlayerSubtitles(animeId, episodeNumber, menuSubs)
            }

            val hasDubAvailable = directServers.any { it.audioType.equals("Dub", ignoreCase = true) }
            downloadProbeSessions[sessionKey] = DownloadProbeSession(
                directServers = directServers,
                onDemandServers = onDemandServers,
                subtitles = accumulatedSubs,
                triedProviderIds = directServers.map { it.providerId }.filter { it.isNotBlank() }.toSet(),
                probedHlsUrls = probedHlsUrls,
                hasDubAvailable = hasDubAvailable,
                audioOptions = emptyList(),
                timestampMs = now
            )

            effectiveServers = filterDownloadEligibleServers(
                servers = (directServers + onDemandServers).distinctBy { "${it.id}_${it.audioCode}" },
                onlyReady = onlyReadyMode
            )
            effectiveSubtitles = menuSubs
        } else {
            val stream = fetchRemoteEpisodeStream(animeId, episodeNumber)
            effectiveServers = filterDownloadEligibleServers(stream.servers, onlyReady = onlyReadyMode)
            effectiveSubtitles = VttSubtitleParser.filterSubtitlesForMenu(
                tracks = mergeUniqueSubtitles(getCachedPlayerSubtitles(animeId, episodeNumber), stream.subtitles),
                onlyEnJa = onlyEnJa
            )
            if (!onlyReadyMode && preferredServerId.isNotBlank()) {
                val picked = effectiveServers.firstOrNull { it.id == preferredServerId }
                if (picked != null && picked.kind.equals("ondemand", ignoreCase = true)) {
                    val resolved = resolveOnDemandStreamServer(animeId, episodeNumber, picked).getOrNull()
                    val direct = resolved?.servers.orEmpty().filter {
                        streamAggregator.isDownloadableDirectServer(it)
                    }
                    if (direct.isNotEmpty()) {
                        targetServerId = direct.first().id
                        effectiveServers = (direct + effectiveServers.filterNot { it.id == picked.id })
                            .distinctBy { it.id }
                    }
                    if (resolved != null && resolved.subtitles.isNotEmpty()) {
                        effectiveSubtitles = (effectiveSubtitles + resolved.subtitles)
                            .distinctBy { "${it.code}|${it.url}" }
                    }
                }
            }
        }

        val rawOptions = withTimeoutOrNull(4_500L) {
            StreamPlaylistParser.probeServerOptions(
                client = networkModule.mediaOkHttpClient,
                servers = effectiveServers,
                preferredServerId = targetServerId,
                subtitles = effectiveSubtitles,
                requestedAudio = requestedAudio,
                extraAudioOptions = emptyList(),
                excludeEmbeds = true,
                scopeAudioToActiveServer = true
            )
        } ?: buildQuickProgressOptions(
            servers = effectiveServers,
            subtitles = effectiveSubtitles,
            selectedId = targetServerId,
            probing = false
        ).copy(
            isProbing = false,
            isValidatingSubtitles = false
        )
        val probedSelectedSrv = effectiveServers.firstOrNull { it.id == rawOptions.selectedServerId }
        val probedUrlKey = probedSelectedSrv?.url?.trim().orEmpty()
        if (probedUrlKey.isNotBlank() && rawOptions.audioOptions.isNotEmpty()) {
            val existingCached = serverAudioTrackCache[probedUrlKey].orEmpty()
            if (rawOptions.audioOptions.size >= existingCached.size) {
                serverAudioTrackCache[probedUrlKey] = rawOptions.audioOptions
            }
        }

        val offOpt = rawOptions.subtitles.firstOrNull { it.language.equals("off", ignoreCase = true) }
            ?: com.example.data.model.DetectedSubtitleOption(id = "SUB_OFF", label = "Off", language = "off", url = "")
        val rawNonOff = rawOptions.subtitles.filter {
            !it.language.equals("off", ignoreCase = true) && it.url.isNotBlank()
        }

        val tracksForValidation = rawNonOff.map { opt ->
            SubtitleTrack(
                language = opt.label,
                code = VttSubtitleParser.inferSubtitleCode(opt.label, opt.language),
                sampleCue = "",
                url = opt.url,
                providerId = opt.providerId,
                referer = opt.referer,
                headers = opt.headers
            )
        }
        val candidates = SubtitleValidator.prioritizeCandidates(
            tracks = tracksForValidation,
            onlyEnJa = onlyEnJa,
            preferredProviderId = effectiveServers.firstOrNull { it.id == rawOptions.selectedServerId }?.providerId.orEmpty()
        )
        if (candidates.isEmpty()) {
            send(rawOptions.copy(subtitles = listOf(offOpt), isProbing = false, isValidatingSubtitles = false))
            return@channelFlow
        }

        val unrejectedInitial = rawNonOff.filterNot { opt ->
            SubtitleValidator.isCachedRejected(VttSubtitleParser.normalizeSubtitleUrl(opt.url))
        }
        val needsMoreValidation = candidates.any {
            !SubtitleValidator.isCachedVerified(it.normalizedUrl) &&
                !SubtitleValidator.isCachedRejected(it.normalizedUrl)
        }
        val initialFallbackSubs = if (unrejectedInitial.isNotEmpty()) {
            StreamPlaylistParser.disambiguateSubtitleOptions(listOf(offOpt) + unrejectedInitial)
        } else {
            listOf(offOpt)
        }
        send(
            rawOptions.copy(
                subtitles = initialFallbackSubs,
                isProbing = false,
                isValidatingSubtitles = needsMoreValidation
            )
        )
        if (!needsMoreValidation) {
            return@channelFlow
        }

        val candidateUrlSet = candidates.map { it.normalizedUrl }.toSet()
        var validationCompleted = false
        try {
            SubtitleValidator.validateInBatchesOfFour(
                client = networkModule.mediaOkHttpClient,
                candidates = candidates,
                batchSize = 4
            ) { batchUpdate ->
                val survivingRaw = rawNonOff.filter { opt ->
                    val norm = VttSubtitleParser.normalizeSubtitleUrl(opt.url)
                    if (batchUpdate.isComplete) {
                        norm !in batchUpdate.rejectedUrls
                    } else {
                        norm !in batchUpdate.rejectedUrls &&
                            (norm in batchUpdate.verifiedUrls || norm in batchUpdate.pendingUrls || norm !in candidateUrlSet)
                    }
                }
                if (batchUpdate.isComplete) {
                    validationCompleted = true
                }
                val disambiguated = StreamPlaylistParser.disambiguateSubtitleOptions(listOf(offOpt) + survivingRaw)
                send(
                    rawOptions.copy(
                        subtitles = disambiguated,
                        isProbing = false,
                        isValidatingSubtitles = !batchUpdate.isComplete
                    )
                )
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
            // Handled below so UI never hangs in validating state
        }
        if (!validationCompleted) {
            send(
                rawOptions.copy(
                    subtitles = initialFallbackSubs,
                    isProbing = false,
                    isValidatingSubtitles = false
                )
            )
        }
    }

    suspend fun downloadEpisodesWithOptions(
        anime: AnimeItem,
        episodes: List<EpisodeItem>,
        preferredServerId: String,
        audioType: String,
        subtitleLanguage: String,
        qualityLabel: String,
        targetHeight: Int,
        subtitleTargets: List<DownloadSubtitleRequest> = emptyList(),
        probedEpisodeNumber: Int? = null
    ) {
        if (episodes.isNotEmpty()) {
            val toastTitle = if (episodes.size == 1) {
                "Downloading Ep ${episodes.first().number}"
            } else {
                "Downloading ${episodes.size} episodes"
            }
            emitDownloadToast(title = toastTitle, subtitle = anime.title)
        }
        val cleanTargets = subtitleTargets.filter {
            !it.language.equals("off", ignoreCase = true) && !it.label.equals("off", ignoreCase = true)
        }
        val effectiveSummaryLabel = when {
            cleanTargets.isNotEmpty() -> cleanTargets
                .map { req ->
                    val raw = req.label.substringBefore(" (").trim().ifBlank { req.language }
                    raw
                }
                .distinct()
                .joinToString(", ")
            else -> subtitleLanguage.ifBlank { "Off" }
        }
        withContext(Dispatchers.IO) {
            episodes.forEach { episode ->
                val downloadId = "${anime.id}_ep_${episode.number}"
                if (cleanTargets.isNotEmpty()) {
                    downloadSubtitleBatchSpecs[downloadId] = probedEpisodeNumber to cleanTargets
                } else {
                    downloadSubtitleBatchSpecs.remove(downloadId)
                }
                val initialEntity = DownloadEntity(
                    id = downloadId,
                    animeId = anime.id,
                    animeTitle = anime.title,
                    posterKey = anime.posterKey,
                    episodeNumber = episode.number,
                    episodeTitle = episode.title,
                    quality = qualityLabel,
                    sizeMb = 0,
                    downloadedAtMillis = System.currentTimeMillis(),
                    audioType = audioType,
                    subtitleLanguage = effectiveSummaryLabel,
                    localMediaPath = "",
                    localSubtitlePath = null,
                    downloadState = "DOWNLOADING",
                    progressPercent = 1,
                    preferredServerId = preferredServerId,
                    targetHeight = targetHeight,
                    streamUrl = "",
                    referer = "",
                    subtitleUrl = null,
                    streamKind = "hls",
                    errorMessage = null
                )
                launchDownloadJob(initialEntity, resetExisting = true, refreshStreamUrl = true)
            }
        }
    }

    suspend fun pauseDownload(downloadId: String) {
        withContext(Dispatchers.IO) {
            val existing = dao.getDownloadById(downloadId)
            if (existing != null && existing.downloadState == "DOWNLOADING") {
                dao.upsertDownload(
                    existing.copy(
                        downloadState = "PAUSED",
                        errorMessage = null
                    )
                )
            }
            activeDownloadJobs.remove(downloadId)?.cancel()
        }
    }

    suspend fun resumeDownload(downloadId: String) {
        withContext(Dispatchers.IO) {
            val existing = dao.getDownloadById(downloadId) ?: return@withContext
            if (existing.downloadState == "COMPLETED" && isExistingFileUri(existing.localMediaPath)) {
                return@withContext
            }
            emitDownloadToast(
                title = "Downloading Ep ${existing.episodeNumber}",
                subtitle = existing.animeTitle
            )
            launchDownloadJob(
                entity = existing.copy(downloadState = "DOWNLOADING", errorMessage = null),
                resetExisting = false,
                refreshStreamUrl = existing.streamUrl.isBlank()
            )
        }
    }

    suspend fun retryDownload(downloadId: String) {
        withContext(Dispatchers.IO) {
            val existing = dao.getDownloadById(downloadId) ?: return@withContext
            emitDownloadToast(
                title = "Downloading Ep ${existing.episodeNumber}",
                subtitle = existing.animeTitle
            )
            launchDownloadJob(
                entity = existing.copy(downloadState = "DOWNLOADING", errorMessage = null),
                resetExisting = false,
                refreshStreamUrl = true
            )
        }
    }

    private suspend fun launchDownloadJob(
        entity: DownloadEntity,
        resetExisting: Boolean,
        refreshStreamUrl: Boolean
    ) {
        activeDownloadJobs.remove(entity.id)?.cancel()
        dao.upsertDownload(entity.copy(downloadState = "DOWNLOADING", errorMessage = null))

        lateinit var jobRef: Job
        val job = downloadScope.launch {
            var currentEntity = entity
            try {
                if (refreshStreamUrl || currentEntity.streamUrl.isBlank()) {
                    currentEntity = resolveDownloadSource(currentEntity)
                    dao.upsertDownload(currentEntity)
                }

                val artifact = try {
                    runEpisodeDownload(currentEntity, resetExisting = resetExisting) { pct ->
                        ensureActive()
                        val latest = dao.getDownloadById(currentEntity.id)
                        if (latest == null || latest.downloadState == "PAUSED") return@runEpisodeDownload
                        currentEntity = currentEntity.copy(
                            downloadState = "DOWNLOADING",
                            progressPercent = pct.coerceIn(1, 99),
                            errorMessage = null
                        )
                        dao.upsertDownload(currentEntity)
                    }
                } catch (ce: CancellationException) {
                    throw ce
                } catch (firstErr: Throwable) {
                    if (!refreshStreamUrl) {
                        currentEntity = resolveDownloadSource(currentEntity)
                        dao.upsertDownload(currentEntity)
                        runEpisodeDownload(currentEntity, resetExisting = false) { pct ->
                            ensureActive()
                            val latest = dao.getDownloadById(currentEntity.id)
                            if (latest == null || latest.downloadState == "PAUSED") return@runEpisodeDownload
                            currentEntity = currentEntity.copy(
                                downloadState = "DOWNLOADING",
                                progressPercent = pct.coerceIn(1, 99),
                                errorMessage = null
                            )
                            dao.upsertDownload(currentEntity)
                        }
                    } else {
                        throw firstErr
                    }
                }

                ensureActive()
                val latest = dao.getDownloadById(currentEntity.id)
                if (latest != null && latest.downloadState != "PAUSED") {
                    dao.upsertDownload(
                        currentEntity.copy(
                            sizeMb = artifact.sizeMb,
                            downloadedAtMillis = System.currentTimeMillis(),
                            localMediaPath = artifact.localMediaUri,
                            localSubtitlePath = artifact.localSubtitleUri,
                            downloadState = "COMPLETED",
                            progressPercent = 100,
                            errorMessage = null
                        )
                    )
                }
            } catch (ce: CancellationException) {
                val latest = dao.getDownloadById(currentEntity.id)
                if (latest != null && latest.downloadState == "DOWNLOADING") {
                    dao.upsertDownload(latest.copy(downloadState = "PAUSED", errorMessage = null))
                }
                throw ce
            } catch (t: Throwable) {
                val latest = dao.getDownloadById(currentEntity.id)
                if (latest != null && latest.downloadState != "PAUSED") {
                    dao.upsertDownload(
                        currentEntity.copy(
                            downloadState = "FAILED",
                            errorMessage = (t.message ?: "Download failed").take(140)
                        )
                    )
                }
            } finally {
                activeDownloadJobs.remove(currentEntity.id, jobRef)
            }
        }
        jobRef = job
        activeDownloadJobs[entity.id] = job
    }

    private suspend fun resolveDownloadSource(entity: DownloadEntity): DownloadEntity {
        val wantDub = entity.audioType.equals("Dub", ignoreCase = true) ||
            entity.audioType.contains("dub", ignoreCase = true) ||
            entity.audioType.contains("english", ignoreCase = true)
        val desiredAudioType = if (wantDub) "Dub" else "Sub"

        val sessionKey = "${entity.animeId}:${entity.episodeNumber}"
        val cachedProbe = downloadProbeSessions[sessionKey]?.takeIf {
            System.currentTimeMillis() - it.timestampMs < 10 * 60_000L
        }

        val progressiveUpdates = Channel<EpisodeStreamResponse>(Channel.UNLIMITED)
        val stream = fetchRemoteEpisodeStream(
            animeId = entity.animeId,
            episodeNumber = entity.episodeNumber,
            onProgressiveUpdate = { partial -> progressiveUpdates.trySend(partial) }
        )
        val collectedSubs = ArrayList<SubtitleTrack>(stream.subtitles.size + (cachedProbe?.subtitles?.size ?: 0) + 8)
        cachedProbe?.subtitles?.let { collectedSubs += it }
        collectedSubs += stream.subtitles

        var allServers = (cachedProbe?.directServers.orEmpty() + cachedProbe?.onDemandServers.orEmpty() + stream.servers)
            .distinctBy { "${it.id}|${it.audioCode}|${it.url}" }

        fun filterDirect(list: List<StreamServer>): List<StreamServer> = list.filter { srv ->
            srv.url.isNotBlank() &&
                !srv.kind.equals("iframe", ignoreCase = true) &&
                !srv.kind.equals("embed", ignoreCase = true) &&
                !srv.kind.equals("ondemand", ignoreCase = true) &&
                !srv.url.contains("/embed", ignoreCase = true) &&
                !srv.url.startsWith("file://", ignoreCase = true)
        }

        // Wait briefly for progressive Dub / preferred server updates if missing from the initial snapshot
        val needWaitForTarget = if (wantDub) {
            filterDirect(allServers).none { it.audioType.equals("Dub", ignoreCase = true) } &&
                allServers.none { it.kind.equals("ondemand", ignoreCase = true) && it.audioType.equals("Dub", ignoreCase = true) }
        } else {
            entity.preferredServerId.isNotBlank() && allServers.none { it.id == entity.preferredServerId }
        }
        if (needWaitForTarget && !stream.isResolutionComplete && isLiveNormalMode()) {
            val deadline = System.currentTimeMillis() + 9_000L
            try {
                while (System.currentTimeMillis() < deadline) {
                    val remaining = (deadline - System.currentTimeMillis()).coerceAtLeast(100L)
                    val snap = withTimeoutOrNull(remaining) { progressiveUpdates.receiveCatching().getOrNull() } ?: break
                    if (snap.subtitles.isNotEmpty()) collectedSubs += snap.subtitles
                    allServers = (allServers + snap.servers).distinctBy { "${it.id}|${it.audioCode}|${it.url}" }
                    val foundPreferred = entity.preferredServerId.isNotBlank() &&
                        filterDirect(allServers).any {
                            it.id == entity.preferredServerId && it.audioType.equals(desiredAudioType, ignoreCase = true)
                        }
                    val foundDub = wantDub && (
                        filterDirect(allServers).any { it.audioType.equals("Dub", ignoreCase = true) } ||
                            allServers.any { it.kind.equals("ondemand", ignoreCase = true) && it.audioType.equals("Dub", ignoreCase = true) }
                        )
                    if (foundPreferred || foundDub || snap.isResolutionComplete) break
                }
            } finally {
                progressiveUpdates.close()
            }
        } else {
            progressiveUpdates.close()
        }

        val directServers = filterDirect(allServers)
        var chosenServer = directServers.firstOrNull {
            it.id == entity.preferredServerId &&
                it.audioType.equals(desiredAudioType, ignoreCase = true)
        }

        if (chosenServer == null && entity.preferredServerId.isNotBlank() && isLiveNormalMode()) {
            val preferredOnDemand = allServers.firstOrNull { it.id == entity.preferredServerId }
            if (preferredOnDemand != null && preferredOnDemand.kind.equals("ondemand", ignoreCase = true) &&
                preferredOnDemand.audioType.equals(desiredAudioType, ignoreCase = true)
            ) {
                val resolved = resolveOnDemandStreamServer(entity.animeId, entity.episodeNumber, preferredOnDemand)
                    .getOrNull()
                if (resolved != null && resolved.subtitles.isNotEmpty()) {
                    collectedSubs += resolved.subtitles
                }
                chosenServer = resolved?.servers?.firstOrNull { srv ->
                    streamAggregator.isDownloadableDirectServer(srv) &&
                        srv.audioType.equals(desiredAudioType, ignoreCase = true)
                }
            }
        }

        if (chosenServer == null) {
            chosenServer = directServers.firstOrNull { it.audioType.equals(desiredAudioType, ignoreCase = true) }
        }

        if (chosenServer == null && !wantDub) {
            chosenServer = directServers.firstOrNull { it.id == entity.preferredServerId }
                ?: directServers.firstOrNull()
        }

        if (chosenServer == null && isLiveNormalMode()) {
            val candidates = allServers.filter {
                it.kind.equals("ondemand", ignoreCase = true) &&
                    it.audioType.equals(desiredAudioType, ignoreCase = true)
            }.let { matched ->
                if (matched.isNotEmpty() || wantDub) matched
                else allServers.filter { it.kind.equals("ondemand", ignoreCase = true) }
            }
            for (lazyCandidate in candidates) {
                val resolved = resolveOnDemandStreamServer(entity.animeId, entity.episodeNumber, lazyCandidate)
                    .getOrNull()
                if (resolved != null && resolved.subtitles.isNotEmpty()) {
                    collectedSubs += resolved.subtitles
                }
                chosenServer = resolved?.servers?.firstOrNull { srv ->
                    streamAggregator.isDownloadableDirectServer(srv) &&
                        (!wantDub || srv.audioType.equals("Dub", ignoreCase = true))
                }
                if (chosenServer != null) break
            }
        }
        // Multi-audio HLS fallback: if Dub was requested, verify any direct HLS server's manifest actually has an English/Dub track.
        if (chosenServer == null && wantDub) {
            val hlsCandidates = buildList {
                directServers.firstOrNull {
                    it.id == entity.preferredServerId &&
                        (it.kind.equals("hls", ignoreCase = true) || it.url.contains(".m3u8", ignoreCase = true))
                }?.let(::add)
                directServers.filter {
                    (it.kind.equals("hls", ignoreCase = true) || it.url.contains(".m3u8", ignoreCase = true)) &&
                        it.id != entity.preferredServerId
                }.forEach(::add)
            }
            for (candidateHls in hlsCandidates) {
                val manifest = StreamPlaylistParser.fetchAndParseHlsMaster(
                    client = networkModule.mediaOkHttpClient,
                    masterUrl = candidateHls.url,
                    referer = candidateHls.referer,
                    headers = candidateHls.extraHeaders,
                    playlistKey = candidateHls.playlistKey
                )
                val hasMultiAudioDub = manifest?.audioTracks.orEmpty().any {
                    it.audioType.equals("Dub", ignoreCase = true) ||
                        it.language.startsWith("en", ignoreCase = true) ||
                        it.label.contains("english", ignoreCase = true) ||
                        it.label.contains("dub", ignoreCase = true)
                }
                if (hasMultiAudioDub) {
                    chosenServer = candidateHls
                    break
                }
            }
        }
        chosenServer ?: error(
            if (wantDub) "No downloadable Dub stream available for Episode ${entity.episodeNumber}"
            else "No direct downloadable stream available for Episode ${entity.episodeNumber}"
        )

        if (chosenServer.extraHeaders.isNotEmpty()) {
            downloadExtraHeaders[entity.id] = chosenServer.extraHeaders
        }
        if (chosenServer.playlistKey.isNotBlank()) {
            downloadPlaylistKeys[entity.id] = chosenServer.playlistKey
        } else {
            downloadPlaylistKeys.remove(entity.id)
        }

        if (chosenServer.kind.equals("hls", ignoreCase = true) ||
            chosenServer.url.contains(".m3u8", ignoreCase = true)
        ) {
            val master = StreamPlaylistParser.fetchAndParseHlsMaster(
                client = networkModule.mediaOkHttpClient,
                masterUrl = chosenServer.url,
                referer = chosenServer.referer,
                headers = chosenServer.extraHeaders,
                playlistKey = chosenServer.playlistKey
            )
            master?.subtitleTracks.orEmpty()
                .filter { it.url.isNotBlank() }
                .forEach { sub ->
                    val labelText = sub.label.ifBlank { sub.language.ifBlank { "English" } }
                    collectedSubs += SubtitleTrack(
                        language = labelText,
                        code = com.example.data.player.VttSubtitleParser.inferSubtitleCode(labelText, sub.language),
                        sampleCue = "",
                        url = sub.url,
                        providerId = chosenServer.providerId,
                        referer = chosenServer.referer,
                        headers = chosenServer.extraHeaders
                    )
                }
        }

        val resolvedSubTargets: List<SubtitleDownloadTarget> = if (entity.subtitleLanguage.equals("Off", ignoreCase = true)) {
            emptyList()
        } else {
            val batchSpec = downloadSubtitleBatchSpecs[entity.id]
            val requestedList = batchSpec?.second.takeIf { !it.isNullOrEmpty() }
                ?: entity.subtitleLanguage.split(',')
                    .map { it.trim() }
                    .filter { it.isNotBlank() && !it.equals("Off", ignoreCase = true) }
                    .map { lang ->
                        DownloadSubtitleRequest(
                            id = "",
                            label = lang,
                            language = VttSubtitleParser.inferSubtitleCode(lang, lang)
                        )
                    }
            val onlyEnJaPref = prefsRepo.preferencesFlow.first().onlyEnglishAndJapaneseSubs
            val needsNonEnJa = requestedList.any {
                !VttSubtitleParser.isEnglishOrJapaneseSubtitle(it.label, it.language)
            }
            val rawUsableSubs = collectedSubs
                .filter { !it.code.equals("OFF", ignoreCase = true) && it.url.isNotBlank() }
                .distinctBy { VttSubtitleParser.normalizeSubtitleUrl(it.url) }
            val candidates = SubtitleValidator.prioritizeCandidates(
                tracks = rawUsableSubs,
                onlyEnJa = onlyEnJaPref && !needsNonEnJa,
                preferredProviderId = chosenServer.providerId
            )
            var validatedUrls: Set<String> = emptySet()
            if (candidates.isNotEmpty()) {
                SubtitleValidator.validateInBatchesOfFour(
                    client = networkModule.mediaOkHttpClient,
                    candidates = candidates,
                    batchSize = 4
                ) { update ->
                    validatedUrls = update.verifiedUrls
                }
            }
            val workingPool = rawUsableSubs.filter {
                VttSubtitleParser.normalizeSubtitleUrl(it.url) in validatedUrls
            }.ifEmpty { rawUsableSubs }

            val probedEp = batchSpec?.first
            val usedNormUrls = mutableSetOf<String>()
            val matched = ArrayList<SubtitleDownloadTarget>(requestedList.size)
            requestedList.forEach { req ->
                val remaining = workingPool.filterNot {
                    VttSubtitleParser.normalizeSubtitleUrl(it.url) in usedNormUrls
                }
                val exactMatch = if (probedEp != null && probedEp == entity.episodeNumber && req.url.isNotBlank()) {
                    val reqNorm = VttSubtitleParser.normalizeSubtitleUrl(req.url)
                    remaining.firstOrNull { VttSubtitleParser.normalizeSubtitleUrl(it.url) == reqNorm }
                        ?: rawUsableSubs.firstOrNull { VttSubtitleParser.normalizeSubtitleUrl(it.url) == reqNorm }
                } else {
                    null
                }
                val chosen = exactMatch ?: pickDownloadSubtitleTrack(
                    tracks = remaining,
                    requestedLanguage = req.label.substringBefore(" (").trim().ifBlank { req.language },
                    preferredProviderId = req.providerId.ifBlank { chosenServer.providerId }
                )
                if (chosen != null) {
                    val norm = VttSubtitleParser.normalizeSubtitleUrl(chosen.url)
                    if (usedNormUrls.add(norm)) {
                        val cleanLang = req.label.substringBefore(" (").trim()
                            .ifBlank { chosen.language.ifBlank { "English" } }
                        matched += SubtitleDownloadTarget(
                            language = chosen.language.ifBlank { cleanLang },
                            code = chosen.code.ifBlank { VttSubtitleParser.inferSubtitleCode(cleanLang, "") },
                            url = chosen.url,
                            referer = chosen.referer,
                            headers = chosen.headers
                        )
                    }
                }
            }
            matched
        }
        if (resolvedSubTargets.isNotEmpty()) {
            downloadResolvedTargets[entity.id] = resolvedSubTargets
            downloadSubtitleSources[entity.id] = resolvedSubTargets.first().referer to resolvedSubTargets.first().headers
        } else {
            downloadResolvedTargets.remove(entity.id)
        }
        return entity.copy(
            preferredServerId = chosenServer.id,
            streamUrl = chosenServer.url,
            referer = chosenServer.referer,
            subtitleUrl = resolvedSubTargets.firstOrNull()?.url?.takeIf { it.isNotBlank() },
            streamKind = chosenServer.kind.ifBlank { "hls" }
        )
    }

    private fun pickDownloadSubtitleTrack(
        tracks: List<SubtitleTrack>,
        requestedLanguage: String,
        preferredProviderId: String
    ): SubtitleTrack? {
        val usable = tracks.filter { !it.code.equals("OFF", ignoreCase = true) && it.url.isNotBlank() }
        if (usable.isEmpty()) return null
        val want = requestedLanguage.trim().lowercase()
        val cleanWant = want.substringBefore(" (").substringBefore(" -").trim()
        val wantCode = com.example.data.player.VttSubtitleParser.inferSubtitleCode(cleanWant, cleanWant)

        val prioritized = if (preferredProviderId.isNotBlank()) {
            usable.sortedByDescending { it.providerId.equals(preferredProviderId, ignoreCase = true) }
        } else {
            usable
        }

        return prioritized.firstOrNull {
            it.language.equals(requestedLanguage, ignoreCase = true) ||
                it.code.equals(requestedLanguage, ignoreCase = true)
        } ?: prioritized.firstOrNull {
            val langLower = it.language.trim().lowercase()
            val cleanLang = langLower.substringBefore(" (").substringBefore(" -").trim()
            cleanLang == cleanWant ||
                (cleanWant.length >= 2 && (langLower.contains(cleanWant) || cleanWant.contains(cleanLang))) ||
                (wantCode != "UND" && it.code.equals(wantCode, ignoreCase = true))
        } ?: prioritized.firstOrNull {
            it.language.contains("eng", ignoreCase = true) || it.code.equals("EN", ignoreCase = true)
        } ?: prioritized.firstOrNull()
    }

    private suspend fun runEpisodeDownload(
        entity: DownloadEntity,
        resetExisting: Boolean,
        onProgress: suspend (Int) -> Unit
    ): com.example.data.download.DownloadedEpisodeArtifact {
        val subSource = downloadSubtitleSources[entity.id]
        val targets = downloadResolvedTargets[entity.id].orEmpty()
        return hlsDownloader.downloadEpisode(
            animeId = entity.animeId,
            episodeNumber = entity.episodeNumber,
            streamUrl = entity.streamUrl,
            referer = entity.referer,
            subtitleUrl = entity.subtitleUrl,
            targetHeight = entity.targetHeight,
            streamKind = entity.streamKind,
            audioType = entity.audioType,
            resetExisting = resetExisting,
            extraHeaders = downloadExtraHeaders[entity.id].orEmpty(),
            playlistKey = downloadPlaylistKeys[entity.id].orEmpty(),
            subtitleReferer = subSource?.first.orEmpty(),
            subtitleHeaders = subSource?.second.orEmpty(),
            subtitleLanguage = entity.subtitleLanguage,
            subtitleTargets = targets,
            onProgress = onProgress
        )
    }

    private fun isExistingFileUri(uri: String?): Boolean {
        if (uri.isNullOrBlank()) return false
        val file = File(uri.removePrefix("file://"))
        return file.exists() && file.length() > 0L
    }

    private fun resolveHomeCardPosterKey(animeId: String, fallbackPoster: String): String {
        val recordedHome = com.example.ui.components.PosterResolver.peekHomeCardPoster(animeId)
        if (!recordedHome.isNullOrBlank()) return recordedHome
        val summaryPoster = AniListMapper.peekSummary(animeId)?.posterKey.orEmpty()
        if (summaryPoster.isNotBlank() &&
            !com.example.ui.components.PosterResolver.isAniZipArtworkUrl(summaryPoster)
        ) {
            return summaryPoster
        }
        return fallbackPoster
    }

    suspend fun setWatchlistStatus(anime: AnimeItem, status: WatchlistStatus, isPinned: Boolean = false) {
        val safePoster = resolveHomeCardPosterKey(anime.id, anime.posterKey)
        dao.upsertWatchlist(
            WatchlistEntity(
                animeId = anime.id,
                title = anime.title,
                posterKey = safePoster,
                accentColor = anime.accentColor,
                rating = anime.rating,
                type = anime.type,
                subEpisodes = anime.subEpisodes,
                dubEpisodes = anime.dubEpisodes,
                totalEpisodes = anime.totalEpisodes,
                status = status.name,
                updatedAtMillis = System.currentTimeMillis(),
                ageRating = anime.ageRating,
                quality = anime.quality,
                isPinned = isPinned
            )
        )
        syncAniListEntryAsync(animeId = anime.id, status = status, progress = null)
    }

    suspend fun setWatchlistPinned(animeId: String, pinned: Boolean) {
        dao.setWatchlistPinned(animeId, pinned)
    }

    suspend fun removeFromWatchlist(animeId: String) {
        dao.removeWatchlist(animeId)
        prefsRepo.removeSummonRarityTitle(animeId)
    }

    suspend fun setSummonRarityTitle(animeId: String, title: String) {
        prefsRepo.setSummonRarityTitle(animeId, title)
    }

    suspend fun saveWatchProgress(
        animeId: String,
        title: String,
        posterKey: String,
        accentColor: String,
        episodeNumber: Int,
        episodeTitle: String,
        positionSeconds: Int,
        durationSeconds: Int,
        audioType: AudioType
    ) {
        val safePoster = resolveHomeCardPosterKey(animeId, posterKey)
        dao.upsertWatchProgress(
            WatchProgressEntity(
                animeId = animeId,
                title = title,
                posterKey = safePoster,
                accentColor = accentColor,
                episodeNumber = episodeNumber,
                episodeTitle = episodeTitle,
                positionSeconds = positionSeconds.coerceIn(0, durationSeconds.coerceAtLeast(1)),
                durationSeconds = durationSeconds.coerceAtLeast(1),
                audioType = audioType.name,
                updatedAtMillis = System.currentTimeMillis()
            )
        )
        if (positionSeconds >= (durationSeconds * 0.75).toInt().coerceAtLeast(60)) {
            syncAniListEntryAsync(animeId = animeId, status = null, progress = episodeNumber)
        }
    }

    private fun syncAniListEntryAsync(
        animeId: String,
        status: WatchlistStatus?,
        progress: Int?
    ) {
        val numericId = animeId.toIntOrNull() ?: return
        downloadScope.launch {
            val prefs = prefsRepo.preferencesFlow.first()
            val token = prefs.anilistAccessToken.trim()
            if (token.isNotBlank()) {
                aniListSyncClient.saveMediaListEntry(
                    accessToken = token,
                    mediaId = numericId,
                    status = status,
                    progress = progress
                )
            }
        }
    }

    suspend fun removeWatchProgress(animeId: String) {
        dao.removeWatchProgress(animeId)
    }

    suspend fun clearAllProgress() {
        dao.clearAllProgress()
    }

    suspend fun saveEpisodeDownload(
        anime: AnimeItem,
        episode: EpisodeItem,
        quality: VideoQuality
    ) {
        val height = when (quality) {
            VideoQuality.P1080 -> 1080
            VideoQuality.P720 -> 720
            VideoQuality.P480 -> 480
            VideoQuality.P360 -> 360
            VideoQuality.AUTO -> 0
        }
        downloadEpisodesWithOptions(
            anime = anime,
            episodes = listOf(episode),
            preferredServerId = "",
            audioType = "Sub",
            subtitleLanguage = "English",
            qualityLabel = quality.label,
            targetHeight = height
        )
    }

    suspend fun removeDownload(downloadId: String) {
        withContext(Dispatchers.IO) {
            activeDownloadJobs.remove(downloadId)?.cancel()
            dao.getDownloadById(downloadId)?.let { entity ->
                if (entity.localMediaPath.isNotBlank()) {
                    hlsDownloader.deleteDownloadedFiles(entity.localMediaPath)
                }
                hlsDownloader.deleteEpisodeFolder(entity.animeId, entity.episodeNumber)
            }
            dao.removeDownload(downloadId)
        }
    }

    suspend fun recordSearchQuery(query: String) {
        val clean = query.trim()
        if (clean.isNotEmpty()) {
            dao.upsertSearchQuery(SearchHistoryEntity(clean, System.currentTimeMillis()))
        }
    }

    suspend fun deleteSearchQuery(query: String) {
        dao.deleteSearchQuery(query)
    }

    suspend fun clearSearchHistory() {
        dao.clearSearchHistory()
    }

    suspend fun setDefaultAudio(audioType: AudioType) = prefsRepo.setDefaultAudio(audioType)
    suspend fun setDefaultQuality(quality: VideoQuality) = prefsRepo.setDefaultQuality(quality)
    suspend fun setAutoPlayNext(enabled: Boolean) = prefsRepo.setAutoPlayNext(enabled)
    suspend fun setSkipIntro(enabled: Boolean) = prefsRepo.setSkipIntro(enabled)
    suspend fun setCustomSkipIntro(enabled: Boolean, seconds: Int? = null) =
        prefsRepo.setCustomSkipIntro(enabled, seconds)
    suspend fun setCustomSkipOutro(enabled: Boolean, seconds: Int? = null) =
        prefsRepo.setCustomSkipOutro(enabled, seconds)
    suspend fun setOverrideServerSkip(enabled: Boolean) =
        prefsRepo.setOverrideServerSkip(enabled)
    suspend fun setSearchThreeColumnGrid(enabled: Boolean) =
        prefsRepo.setSearchThreeColumnGrid(enabled)
    suspend fun setReduceAnimations(enabled: Boolean) =
        prefsRepo.setReduceAnimations(enabled)
    suspend fun setLoggingEnabled(enabled: Boolean) {
        com.example.util.AniLabDiagnosticLogger.setEnabled(enabled)
        prefsRepo.setLoggingEnabled(enabled)
    }
    suspend fun setBitmapMode(mode: com.example.data.local.BitmapMode) =
        prefsRepo.setBitmapMode(mode)
    suspend fun setPosterQualityPreset(preset: com.example.data.local.PosterQualityPreset) =
        prefsRepo.setPosterQualityPreset(preset)
    suspend fun setCardLayerMode(mode: com.example.data.local.CardLayerMode) =
        prefsRepo.setCardLayerMode(mode)
    suspend fun setScreenTransitionStyle(style: com.example.data.local.ScreenTransitionStyle) =
        prefsRepo.setScreenTransitionStyle(style)
    suspend fun setMorphStyle(style: com.example.data.local.MorphStyle) =
        prefsRepo.setMorphStyle(style)
    suspend fun setMorphIntensity(intensity: Float) =
        prefsRepo.setMorphIntensity(intensity)
    suspend fun setMorphDurationMs(durationMs: Int) =
        prefsRepo.setMorphDurationMs(durationMs)
    suspend fun setMorphEdgeGlowEnabled(enabled: Boolean) =
        prefsRepo.setMorphEdgeGlowEnabled(enabled)
    suspend fun setMorphPageEnabled(page: com.example.data.local.MorphPage, enabled: Boolean) =
        prefsRepo.setMorphPageEnabled(page, enabled)
    suspend fun setBottomChromeAnimStyle(style: com.example.data.local.BottomChromeAnimStyle) =
        prefsRepo.setBottomChromeAnimStyle(style)
    suspend fun setHeroAutoSlideEnabled(enabled: Boolean) =
        prefsRepo.setHeroAutoSlideEnabled(enabled)
    suspend fun setPaceImagesDuringScroll(enabled: Boolean) =
        prefsRepo.setPaceImagesDuringScroll(enabled)
    suspend fun setImageCrossfadeEnabled(enabled: Boolean) =
        prefsRepo.setImageCrossfadeEnabled(enabled)
    suspend fun setImageDecodeConcurrency(concurrency: Int) =
        prefsRepo.setImageDecodeConcurrency(concurrency)
    suspend fun applyPerformancePreset(preset: com.example.data.local.PerformancePreset) =
        prefsRepo.applyPerformancePreset(preset)
    suspend fun setSignedIn(signedIn: Boolean, displayName: String? = null, email: String? = null) =
        prefsRepo.setSignedIn(signedIn, displayName, email)
    suspend fun updateProfile(displayName: String, avatarIndex: Int) =
        prefsRepo.updateProfile(displayName, avatarIndex)
    suspend fun setDisplayName(displayName: String) =
        prefsRepo.setDisplayName(displayName)
    suspend fun setRememberMe(enabled: Boolean) = prefsRepo.setRememberMe(enabled)
    suspend fun setShowAdultServers(enabled: Boolean) {
        cachedNormalHomeFeed = null
        prefsRepo.setShowAdultServers(enabled)
    }

    suspend fun setOnlyEnglishAndJapaneseSubs(enabled: Boolean) =
        prefsRepo.setOnlyEnglishAndJapaneseSubs(enabled)

    suspend fun setShowOnlyReadyOrEmbedServers(enabled: Boolean) =
        prefsRepo.setShowOnlyReadyOrEmbedServers(enabled)

    suspend fun setUsePureBlackBackground(enabled: Boolean) =
        prefsRepo.setUsePureBlackBackground(enabled)

    suspend fun setHomeCardScale(scale: Float) =
        prefsRepo.setHomeCardScale(scale)

    suspend fun setShowRatingBadge(enabled: Boolean) =
        prefsRepo.setShowRatingBadge(enabled)

    suspend fun setShowHdBadge(enabled: Boolean) =
        prefsRepo.setShowHdBadge(enabled)

    suspend fun setShowHomeCardTitle(enabled: Boolean) =
        prefsRepo.setShowHomeCardTitle(enabled)

    suspend fun setShowDetailTitleArt(enabled: Boolean) =
        prefsRepo.setShowDetailTitleArt(enabled)

    suspend fun setShowEpisodeImages(enabled: Boolean) =
        prefsRepo.setShowEpisodeImages(enabled)

    suspend fun fetchTitleLogoUrlById(animeId: String, malId: Int? = null): String? = withContext(Dispatchers.IO) {
        val cleanId = animeId.trim()
        val cacheKey = if (cleanId.isNotEmpty()) cleanId else "mal:${malId ?: 0}"
        val cached = titleLogoUrlCache[cacheKey]
        if (cached != null) return@withContext cached.ifBlank { null }

        val numericId = cleanId.toIntOrNull()
            ?: cleanId.removePrefix("mal_").removePrefix("mal-").removePrefix("anilist_").toIntOrNull()
        val mappedAniListId = if (cleanId.startsWith("mal", ignoreCase = true)) {
            null
        } else {
            numericId ?: malId?.let { mId ->
                AniListMapper.peekAniListIdByMalId(mId)?.toIntOrNull()
            }
        }

        var logo: String? = null
        if (mappedAniListId != null && mappedAniListId > 0) {
            logo = runCatching { aniZipClient.fetchMappings(mappedAniListId).logoUrl }.getOrNull()
                ?.takeIf { it.startsWith("http", ignoreCase = true) }
        }
        val resolvedMalId = malId?.takeIf { it > 0 }
            ?: if (cleanId.startsWith("mal", ignoreCase = true)) numericId else null
        if (logo.isNullOrBlank() && resolvedMalId != null && resolvedMalId > 0) {
            logo = runCatching { aniZipClient.fetchMappingsByMalId(resolvedMalId).logoUrl }.getOrNull()
                ?.takeIf { it.startsWith("http", ignoreCase = true) }
        }
        // Last fallback: if animeId itself was a MAL id without a prefix (e.g. from MAL catalog mode)
        if (logo.isNullOrBlank() && numericId != null && numericId > 0 && numericId != resolvedMalId) {
            logo = runCatching { aniZipClient.fetchMappingsByMalId(numericId).logoUrl }.getOrNull()
                ?.takeIf { it.startsWith("http", ignoreCase = true) }
        }
        titleLogoUrlCache[cacheKey] = logo.orEmpty()
        logo
    }

    suspend fun fetchTitleLogoUrl(anime: AnimeItem): String? =
        fetchTitleLogoUrlById(animeId = anime.id, malId = anime.malId)

    suspend fun setCatalogSource(source: CatalogSource) {
        cachedNormalHomeFeed = null
        lastGoodMixedMal = null
        lastGoodMixedAni = null
        lastCachedBySource.clear()
        aniListClient.clearHomeCache()
        runCatching { dao.clearCachedHomeFeed() }
        prefsRepo.setCatalogSource(source)
    }

    suspend fun setPreferredDubLanguage(language: String) =
        prefsRepo.setPreferredDubLanguage(language)

    suspend fun setRelatedLayoutMode(mode: com.example.data.local.RelatedLayoutMode) =
        prefsRepo.setRelatedLayoutMode(mode)

    suspend fun setMalAccessToken(token: String) {
        cachedNormalHomeFeed = null
        prefsRepo.setMalAccessToken(token)
    }

    suspend fun connectAniListToken(accessToken: String): Result<String> = safeApiCall {
        val viewer = aniListSyncClient.fetchViewerProfile(accessToken)
        prefsRepo.setAniListAccount(
            accessToken = accessToken.trim().removePrefix("Bearer ").trim(),
            userId = viewer.id,
            username = viewer.name
        )
        prefsRepo.setSignedIn(true, viewer.name, "AniList • ${viewer.name}")
        viewer.name
    }

    suspend fun connectAniListUsername(username: String): Result<String> = safeApiCall {
        val clean = username.trim()
        require(clean.isNotBlank()) { "Please enter your AniList username." }
        prefsRepo.setAniListAccount(
            accessToken = "",
            userId = 0,
            username = clean
        )
        prefsRepo.setSignedIn(true, clean, "AniList • $clean")
        clean
    }

    suspend fun disconnectAniList() {
        prefsRepo.clearAniListAccount()
    }

    suspend fun importFromMalUsername(username: String, eraseExisting: Boolean): Result<Int> = safeApiCall {
        val clean = username.trim()
        val imported = malSyncClient.fetchPublicUserList(clean)
        if (eraseExisting) {
            dao.observeWatchlist().first().forEach { dao.removeWatchlist(it.animeId) }
        }
        val now = System.currentTimeMillis()
        imported.forEach { entry ->
            dao.upsertWatchlist(
                WatchlistEntity(
                    animeId = entry.anime.id,
                    title = entry.anime.title,
                    posterKey = entry.anime.posterKey,
                    accentColor = entry.anime.accentColor,
                    rating = entry.anime.rating,
                    type = entry.anime.type,
                    subEpisodes = entry.anime.subEpisodes,
                    dubEpisodes = entry.anime.dubEpisodes,
                    totalEpisodes = entry.anime.totalEpisodes,
                    status = entry.status.name,
                    updatedAtMillis = now,
                    ageRating = entry.anime.ageRating,
                    quality = entry.anime.quality,
                    isPinned = false
                )
            )
            if (entry.watchedEpisodes > 0) {
                dao.upsertWatchProgress(
                    WatchProgressEntity(
                        animeId = entry.anime.id,
                        title = entry.anime.title,
                        posterKey = entry.anime.posterKey,
                        accentColor = entry.anime.accentColor,
                        episodeNumber = entry.watchedEpisodes.coerceAtMost(entry.anime.totalEpisodes.coerceAtLeast(1)),
                        episodeTitle = "Episode ${entry.watchedEpisodes}",
                        positionSeconds = 0,
                        durationSeconds = 24 * 60,
                        audioType = AudioType.SUB.name,
                        updatedAtMillis = now
                    )
                )
            }
        }
        prefsRepo.setMalUsername(clean)
        imported.size
    }

    suspend fun importFromAniListUser(username: String?, eraseExisting: Boolean): Result<Int> = safeApiCall {
        val prefs = prefsRepo.preferencesFlow.first()
        val effectiveUser = username?.trim()?.takeIf { it.isNotBlank() }
            ?: prefs.anilistUsername.takeIf { it.isNotBlank() }
        val imported = aniListSyncClient.fetchUserAnimeList(
            username = effectiveUser,
            userId = prefs.anilistUserId.takeIf { it > 0 && username.isNullOrBlank() },
            accessToken = prefs.anilistAccessToken.takeIf { it.isNotBlank() }
        )
        if (eraseExisting) {
            dao.observeWatchlist().first().forEach { dao.removeWatchlist(it.animeId) }
        }
        val now = System.currentTimeMillis()
        imported.forEach { entry ->
            dao.upsertWatchlist(
                WatchlistEntity(
                    animeId = entry.anime.id,
                    title = entry.anime.title,
                    posterKey = entry.anime.posterKey,
                    accentColor = entry.anime.accentColor,
                    rating = entry.anime.rating,
                    type = entry.anime.type,
                    subEpisodes = entry.anime.subEpisodes,
                    dubEpisodes = entry.anime.dubEpisodes,
                    totalEpisodes = entry.anime.totalEpisodes,
                    status = entry.status.name,
                    updatedAtMillis = now,
                    ageRating = entry.anime.ageRating,
                    quality = entry.anime.quality,
                    isPinned = false
                )
            )
            if (entry.progress > 0) {
                dao.upsertWatchProgress(
                    WatchProgressEntity(
                        animeId = entry.anime.id,
                        title = entry.anime.title,
                        posterKey = entry.anime.posterKey,
                        accentColor = entry.anime.accentColor,
                        episodeNumber = entry.progress.coerceAtMost(entry.anime.totalEpisodes.coerceAtLeast(1)),
                        episodeTitle = "Episode ${entry.progress}",
                        positionSeconds = 0,
                        durationSeconds = 24 * 60,
                        audioType = AudioType.SUB.name,
                        updatedAtMillis = now
                    )
                )
            }
        }
        if (!effectiveUser.isNullOrBlank() && prefs.anilistAccessToken.isBlank()) {
            prefsRepo.setAniListAccount("", 0, effectiveUser)
        }
        imported.size
    }

    suspend fun buildMalExportPayload(format: String, watchlist: List<WatchlistEntity>): Result<String> = safeApiCall {
        val progress = dao.observeWatchProgress().first().associateBy { it.animeId }
        val malIds = runCatching { malSyncClient.resolveMalIdsForExport(watchlist) }
            .getOrDefault(emptyMap())
        malSyncClient.buildExportPayload(
            format = format,
            watchlist = watchlist,
            progressByAnimeId = progress,
            malIdsByAnimeId = malIds
        )
    }

    suspend fun saveSubtitleSettings(
        sizeSp: Int,
        styleIndex: Int,
        colorIndex: Int,
        bottomDp: Int,
        shadowRadius: Float,
        bgOpacity: Int
    ) = prefsRepo.saveSubtitleSettings(
        sizeSp = sizeSp,
        styleIndex = styleIndex,
        colorIndex = colorIndex,
        bottomDp = bottomDp,
        shadowRadius = shadowRadius,
        bgOpacity = bgOpacity
    )

    suspend fun setServerMode(mode: ServerMode) {
        if (mode != ServerMode.NORMAL) {
            cachedNormalHomeFeed = null
        }
        networkModule.localTestServerInterceptor.setServerMode(mode)
        prefsRepo.setServerMode(mode)
    }

    fun syncInterceptorMode(mode: ServerMode) {
        if (mode != ServerMode.NORMAL) {
            cachedNormalHomeFeed = null
        }
        networkModule.localTestServerInterceptor.setServerMode(mode)
    }

    suspend fun setUseTestApi(enabled: Boolean) {
        if (useTestApiCached != enabled) {
            cachedNormalHomeFeed = null
        }
        useTestApiCached = enabled
        prefsRepo.setUseTestApi(enabled)
    }

    private suspend fun <T> safeApiCall(block: suspend () -> T): Result<T> =
        withContext(Dispatchers.IO) {
            try {
                Result.success(block())
            } catch (e: HttpException) {
                val errorBody = e.response()?.errorBody()?.string()
                val parsed = errorBody?.let {
                    runCatching {
                        networkModule.moshi.adapter(ServerErrorResponse::class.java).fromJson(it)
                    }.getOrNull()
                }
                Result.failure(
                    IllegalStateException(
                        parsed?.message ?: "Server returned HTTP ${e.code()}: ${e.message()}"
                    )
                )
            } catch (e: Exception) {
                Result.failure(e)
            }
        }

    companion object {
        private const val HOME_CACHE_KEY = "home_default"
        private const val MIXED_MAL_CACHE_KEY = "home_mixed_mal"
        private const val MIXED_ANI_CACHE_KEY = "home_mixed_ani"
    }
}
