package com.example.data.testapi

import android.content.Context
import com.example.data.model.AnimeComment
import com.example.data.model.AnimeDetailResponse
import com.example.data.model.AnimeItem
import com.example.data.model.CatalogResponse
import com.example.data.model.CommentsResponse
import com.example.data.model.EpisodeStreamResponse
import com.example.data.model.HomeFeedResponse
import com.example.data.model.NotificationsResponse
import com.example.data.model.ScheduleResponse
import com.example.data.model.SortOption
import com.example.data.remote.NetworkTimeZoneResolver
import com.example.ui.components.PosterResolver
import com.squareup.moshi.Moshi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import java.io.File
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/**
 * Dynamic remote API data source configured at runtime via `updater.json`'s `testUrl`.
 * Caches non-stream metadata on disk under filesDir/anilab_remote_cache for offline browsing,
 * while strictly NEVER caching EpisodeStreamResponse or video stream URLs on disk.
 */
class AnifamTestApiDataSource(
    context: Context,
    private val moshi: Moshi,
    private val sharedHttpClient: OkHttpClient = AnifamTestApiService.createClient(context)
) {
    private val appContext = context.applicationContext

    @Volatile
    private var activeTestUrl: String = ""

    @Volatile
    private var serviceInstance: AnifamTestApiService? = null

    private val metadataCacheDir: File by lazy {
        File(appContext.filesDir, "anilab_remote_cache").apply { mkdirs() }
    }

    private val homeDiskCacheFile: File by lazy {
        File(metadataCacheDir, "home.json")
    }

    @Volatile
    private var cachedHomeDto: AnifamHomeResponseDto? = null

    private val animeSummaryPool = ConcurrentHashMap<String, AnimeItem>()
    private val detailCache = ConcurrentHashMap<String, AnimeDetailResponse>()
    private val scheduleDtoCache = ConcurrentHashMap<String, AnifamScheduleResponseDto>()
    private val episodeIdByAnime = ConcurrentHashMap<String, ConcurrentHashMap<Int, Long>>()

    fun configureBaseUrl(rawTestUrl: String) {
        val clean = rawTestUrl.trim()
        if (clean.isEmpty()) {
            activeTestUrl = ""
            serviceInstance = null
            PosterResolver.setDynamicAssetHost(null)
            return
        }
        val (_, assetHost) = AnifamTestApiService.normalizeBaseUrlAndHost(clean) ?: return
        PosterResolver.setDynamicAssetHost(assetHost)
        if (clean != activeTestUrl || serviceInstance == null) {
            activeTestUrl = clean
            serviceInstance = AnifamTestApiService.create(appContext, moshi, clean, sharedHttpClient)
            cachedHomeDto = null
            detailCache.clear()
            scheduleDtoCache.clear()
        }
    }

    fun isConfigured(): Boolean = serviceInstance != null

    private fun requireService(): AnifamTestApiService =
        serviceInstance ?: error("Remote API URL is not configured.")

    suspend fun warmHomeDiskCache() {
        if (cachedHomeDto != null) return
        val disk = loadHomeFromDisk() ?: return
        cachedHomeDto = disk
        seedPoolFromHome(disk)
    }

    suspend fun getHomeFeed(): HomeFeedResponse {
        val dto = fetchOrLoadHomeDto()
        return AnifamTestApiMapper.mapHomeFeed(dto)
    }

    suspend fun getCatalog(
        query: String? = null,
        genre: String? = null,
        type: String? = null,
        status: String? = null,
        sort: SortOption = SortOption.POPULARITY
    ): CatalogResponse {
        val service = requireService()
        val rawQuery = query?.trim().orEmpty()
        var remoteError: Throwable? = null
        val suggestDto: AnifamSearchSuggestResponseDto? = if (rawQuery.isNotEmpty()) {
            val suggestKey = "search_${rawQuery.lowercase(Locale.ENGLISH).hashCode()}.json"
            val primaryResult = runCatching { service.searchSuggest(query = rawQuery) }
            val primaryDto = primaryResult.getOrNull()
            val primaryItems = primaryDto?.resolvedItems().orEmpty()
            val resolvedRemoteDto = if (primaryItems.isNotEmpty()) {
                primaryDto
            } else {
                val secondaryResult = runCatching { service.search(query = rawQuery) }
                val secondaryDto = secondaryResult.getOrNull()
                if (secondaryDto != null && secondaryDto.resolvedItems().isNotEmpty()) {
                    secondaryDto
                } else {
                    remoteError = primaryResult.exceptionOrNull() ?: secondaryResult.exceptionOrNull()
                    primaryDto ?: secondaryDto
                }
            }
            val finalDto = if (resolvedRemoteDto != null) {
                if (resolvedRemoteDto.resolvedItems().isNotEmpty()) {
                    saveMetadataJson(suggestKey, AnifamSearchSuggestResponseDto::class.java, resolvedRemoteDto)
                }
                resolvedRemoteDto
            } else {
                loadMetadataJson(suggestKey, AnifamSearchSuggestResponseDto::class.java)
            }
            finalDto?.resolvedItems().orEmpty().forEachIndexed { idx, animeDto ->
                val summary = AnifamTestApiMapper.toAnimeItem(animeDto, idx)
                animeSummaryPool[summary.id] = summary
            }
            finalDto
        } else {
            null
        }

        if (animeSummaryPool.isEmpty()) {
            runCatching { fetchOrLoadHomeDto() }
            if (animeSummaryPool.isEmpty()) {
                seedPoolFromDiskCache()
            }
        }

        val suggestItems = suggestDto?.let { AnifamTestApiMapper.mapSearchSuggest(it) }.orEmpty()
        val baseItems = if (rawQuery.isNotEmpty() && suggestItems.isNotEmpty()) {
            val suggestIds = suggestItems.map { it.id }.toSet()
            suggestItems + animeSummaryPool.values.filter { it.id !in suggestIds }
        } else {
            animeSummaryPool.values.toList()
        }

        val availableGenres = animeSummaryPool.values.flatMap { it.genres }.distinct().sorted()
        val cleanQuery = rawQuery.lowercase(Locale.ENGLISH)
        val queryTokens = cleanQuery.split(Regex("""\s+""")).filter { it.isNotBlank() }
        val cleanGenre = genre?.takeIf { it.isNotBlank() && !it.equals("All", ignoreCase = true) }
        val cleanType = type?.takeIf { it.isNotBlank() && !it.equals("All", ignoreCase = true) }
        val cleanStatus = status?.takeIf { it.isNotBlank() && !it.equals("All", ignoreCase = true) }
        val suggestIdSet = suggestItems.map { it.id }.toSet()

        val filtered = baseItems.asSequence()
            .filter { item ->
                if (cleanQuery.isEmpty()) true
                else if (item.id in suggestIdSet) true
                else {
                    val searchable = listOf(
                        item.title,
                        item.japaneseTitle,
                        item.studio,
                        item.genres.joinToString(" ")
                    ).joinToString(" ").lowercase(Locale.ENGLISH)
                    searchable.contains(cleanQuery) || queryTokens.all { searchable.contains(it) }
                }
            }
            .filter { item ->
                cleanGenre == null || item.genres.any { it.equals(cleanGenre, ignoreCase = true) }
            }
            .filter { item ->
                cleanType == null || item.type.equals(cleanType, ignoreCase = true)
            }
            .filter { item ->
                cleanStatus == null || item.status.equals(cleanStatus, ignoreCase = true)
            }
            .distinctBy { it.id }
            .toList()

        if (rawQuery.isNotEmpty() && filtered.isEmpty() && suggestDto == null && remoteError != null) {
            throw remoteError
        }

        val sorted = when (sort) {
            SortOption.POPULARITY, SortOption.TRENDING ->
                if (rawQuery.isNotEmpty() && suggestItems.isNotEmpty()) filtered else filtered.sortedBy { it.trendingRank }
            SortOption.RATING, SortOption.FAVORITES -> filtered.sortedByDescending { it.rating }
            SortOption.LATEST -> filtered.sortedByDescending { it.subEpisodes }
            SortOption.TITLE_AZ -> filtered.sortedBy { it.title.lowercase(Locale.ENGLISH) }
        }

        return CatalogResponse(
            items = sorted,
            totalCount = maxOf(sorted.size, suggestDto?.meta?.total ?: 0).takeIf { rawQuery.isNotEmpty() && cleanGenre == null && cleanType == null && cleanStatus == null } ?: sorted.size,
            availableGenres = availableGenres
        )
    }

    private suspend fun seedPoolFromDiskCache() = withContext(Dispatchers.IO) {
        loadHomeFromDisk()?.let { seedPoolFromHome(it) }
        metadataCacheDir.listFiles()?.forEach { file ->
            if (file.name.startsWith("detail_") && file.name.endsWith(".json")) {
                runCatching {
                    moshi.adapter(AnifamAnimeDto::class.java).fromJson(file.readText())
                }.getOrNull()?.let { dto ->
                    val item = AnifamTestApiMapper.toAnimeItem(dto)
                    animeSummaryPool.putIfAbsent(item.id, item)
                }
            }
        }
    }

    suspend fun getSchedule(dateIso: String? = null, forceNetworkRefresh: Boolean = false): ScheduleResponse {
        val service = requireService()
        val resolvedTz = NetworkTimeZoneResolver.resolveTimeZone(sharedHttpClient, moshi)
        val nowCal = Calendar.getInstance(resolvedTz)
        val todayIso = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
            timeZone = resolvedTz
        }.format(nowCal.time)
        val targetDate = dateIso?.takeIf { it.isNotBlank() } ?: todayIso

        if (animeSummaryPool.isEmpty()) {
            runCatching { fetchOrLoadHomeDto() }
        }

        val tzId = resolvedTz.id
        val diskKey = "schedule_${targetDate}_${tzId.hashCode()}.json"
        val cachedDto = if (!forceNetworkRefresh) scheduleDtoCache[targetDate] else null
        val dto = cachedDto ?: runCatching {
            service.getSchedule(date = targetDate, timeZone = tzId).also {
                scheduleDtoCache[targetDate] = it
                saveMetadataJson(diskKey, AnifamScheduleResponseDto::class.java, it)
            }
        }.getOrElse { networkError ->
            loadMetadataJson(diskKey, AnifamScheduleResponseDto::class.java)
                ?: if (animeSummaryPool.isNotEmpty()) null else throw networkError
        }

        return AnifamTestApiMapper.mapScheduleResponse(
            dto = dto,
            selectedDateIso = targetDate,
            fallbackPool = animeSummaryPool.values.toList(),
            now = nowCal
        )
    }

    suspend fun getAnimeDetail(animeId: String): AnimeDetailResponse = coroutineScope {
        val service = requireService()
        detailCache[animeId]?.let { return@coroutineScope it }

        val detailKey = "detail_$animeId.json"
        val episodesKey = "episodes_${animeId}_p1.json"

        val detailDeferred = async {
            runCatching {
                service.getAnimeDetail(animeId).also {
                    saveMetadataJson(detailKey, AnifamAnimeDto::class.java, it)
                }
            }.getOrElse { networkErr ->
                loadMetadataJson(detailKey, AnifamAnimeDto::class.java) ?: throw networkErr
            }
        }
        val episodesDeferred = async {
            runCatching {
                service.getAnimeEpisodes(animeId, page = 1).also {
                    saveMetadataJson(episodesKey, AnifamEpisodesResponseDto::class.java, it)
                }
            }.getOrElse {
                loadMetadataJson(episodesKey, AnifamEpisodesResponseDto::class.java)
            }
        }

        val animeDto = detailDeferred.await()
        val episodesDto = episodesDeferred.await()

        indexEpisodes(animeId, episodesDto)
        val mapped = AnifamTestApiMapper.mapAnimeDetail(animeDto, episodesDto)
        animeSummaryPool[animeId] = mapped.anime.toSummary()
        mapped.related.forEach { rel -> animeSummaryPool.putIfAbsent(rel.id, rel) }
        detailCache[animeId] = mapped
        mapped
    }

    suspend fun getEpisodeStream(animeId: String, episodeNumber: Int): EpisodeStreamResponse {
        val service = requireService()
        val detail = detailCache[animeId] ?: getAnimeDetail(animeId)
        val anime = detail.anime.toSummary()

        var epId = episodeIdByAnime[animeId]?.get(episodeNumber)
        if (epId == null) {
            val pageGuess = ((episodeNumber - 1) / 100) + 1
            val epKey = "episodes_${animeId}_p$pageGuess.json"
            val pagedEpisodes = runCatching {
                service.getAnimeEpisodes(animeId, page = pageGuess).also {
                    saveMetadataJson(epKey, AnifamEpisodesResponseDto::class.java, it)
                }
            }.getOrElse {
                loadMetadataJson(epKey, AnifamEpisodesResponseDto::class.java)
            }
            indexEpisodes(animeId, pagedEpisodes)
            epId = episodeIdByAnime[animeId]?.get(episodeNumber)

            if (epId == null && pageGuess != 1) {
                val p1Key = "episodes_${animeId}_p1.json"
                val page1 = runCatching {
                    service.getAnimeEpisodes(animeId, page = 1).also {
                        saveMetadataJson(p1Key, AnifamEpisodesResponseDto::class.java, it)
                    }
                }.getOrElse {
                    loadMetadataJson(p1Key, AnifamEpisodesResponseDto::class.java)
                }
                indexEpisodes(animeId, page1)
                epId = episodeIdByAnime[animeId]?.get(episodeNumber)
            }
        }

        val resolvedEpisodeId = epId
            ?: error("Episode $episodeNumber stream ID not found for anime $animeId")

        val subPlay = service.playEpisode(resolvedEpisodeId, AnifamPlayRequest(track = "sub"))
        val responses = mutableListOf(subPlay)
        val hasDub = subPlay.tracks.orEmpty().any { it.equals("dub", ignoreCase = true) }
        if (hasDub) {
            runCatching {
                service.playEpisode(resolvedEpisodeId, AnifamPlayRequest(track = "dub"))
            }.getOrNull()?.let { dubPlay ->
                responses += dubPlay
            }
        }

        val epTitle = detail.anime.episodes.firstOrNull { it.number == episodeNumber }?.title
            ?: "Episode $episodeNumber"
        val fillerSet = detail.anime.episodes.filter { it.isFiller }.map { it.number }.toSet()
        return AnifamTestApiMapper.mapEpisodeStream(
            anime = anime,
            episodeNumber = episodeNumber,
            episodeTitle = epTitle,
            totalAvailableEpisodes = detail.anime.totalEpisodes,
            playResponses = responses,
            fillerEpisodes = fillerSet
        )
    }

    suspend fun getNotifications(): NotificationsResponse {
        val resolvedTz = NetworkTimeZoneResolver.resolveTimeZone(sharedHttpClient, moshi)
        val nowCal = Calendar.getInstance(resolvedTz)
        val todayIso = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
            timeZone = resolvedTz
        }.format(nowCal.time)

        val todaySchedule = runCatching {
            getSchedule(dateIso = todayIso, forceNetworkRefresh = true)
        }.getOrNull()

        val homeFallback = if (todaySchedule == null || animeSummaryPool.isEmpty()) {
            runCatching { fetchOrLoadHomeDto() }.getOrNull()
        } else {
            null
        }
        val latestItems = homeFallback?.latest?.mapIndexed { idx, dto ->
            AnifamTestApiMapper.toAnimeItem(dto, idx)
        }.orEmpty().distinctBy { it.id }

        val notifications = if (todaySchedule != null) {
            AnifamTestApiMapper.mapScheduleToPassedNotifications(
                schedule = todaySchedule,
                now = nowCal,
                fallbackLatest = latestItems
            )
        } else {
            AnifamTestApiMapper.mapLatestToNotifications(homeFallback?.latest)
        }

        return NotificationsResponse(notifications = notifications)
    }

    fun getDefaultComments(animeId: String): CommentsResponse {
        return CommentsResponse(
            animeId = animeId,
            totalCount = 1,
            comments = listOf(
                AnimeComment(
                    id = "anilab_comment_$animeId",
                    author = "Anilab Viewer",
                    avatarInitials = "AL",
                    content = "Streaming live on Anilab.",
                    timeAgo = "Just now",
                    likes = 12,
                    episodeTag = "Ep 1"
                )
            )
        )
    }

    private suspend fun fetchOrLoadHomeDto(): AnifamHomeResponseDto {
        val service = requireService()
        cachedHomeDto?.let { existing ->
            return existing
        }
        val fetched = runCatching {
            service.getHome().also { saveHomeToDisk(it) }
        }.getOrElse { networkError ->
            loadHomeFromDisk() ?: throw networkError
        }
        cachedHomeDto = fetched
        seedPoolFromHome(fetched)
        return fetched
    }

    private fun seedPoolFromHome(dto: AnifamHomeResponseDto) {
        val groups = listOf(
            dto.spotlight,
            dto.trending,
            dto.latest,
            dto.new_releases,
            dto.top_airing,
            dto.most_popular,
            dto.completed,
            dto.top_movies,
            dto.top10?.today,
            dto.top10?.week,
            dto.top10?.month
        )
        groups.forEach { list ->
            list.orEmpty().forEachIndexed { idx, animeDto ->
                val summary = AnifamTestApiMapper.toAnimeItem(animeDto, idx)
                animeSummaryPool[summary.id] = summary
                val epId = animeDto.episode_id
                val epNum = animeDto.episode_number
                if (epId != null && epNum != null) {
                    val map = episodeIdByAnime.getOrPut(summary.id) { ConcurrentHashMap() }
                    map[epNum] = epId
                }
            }
        }
    }

    private fun indexEpisodes(animeId: String, episodesDto: AnifamEpisodesResponseDto?) {
        val map = episodeIdByAnime.getOrPut(animeId) { ConcurrentHashMap() }
        episodesDto?.data.orEmpty().forEach { ep ->
            map[ep.number] = ep.id
        }
    }

    private suspend fun saveHomeToDisk(dto: AnifamHomeResponseDto) = withContext(Dispatchers.IO) {
        runCatching {
            val json = moshi.adapter(AnifamHomeResponseDto::class.java).toJson(dto)
            homeDiskCacheFile.writeText(json)
        }
    }

    private suspend fun loadHomeFromDisk(): AnifamHomeResponseDto? = withContext(Dispatchers.IO) {
        if (!homeDiskCacheFile.exists()) return@withContext null
        runCatching {
            val raw = homeDiskCacheFile.readText()
            moshi.adapter(AnifamHomeResponseDto::class.java).fromJson(raw)
        }.getOrNull()
    }

    private suspend fun <T> saveMetadataJson(fileName: String, clazz: Class<T>, value: T) =
        withContext(Dispatchers.IO) {
            runCatching {
                val json = moshi.adapter(clazz).toJson(value)
                File(metadataCacheDir, fileName).writeText(json)
            }
        }

    private suspend fun <T> loadMetadataJson(fileName: String, clazz: Class<T>): T? =
        withContext(Dispatchers.IO) {
            val file = File(metadataCacheDir, fileName)
            if (!file.exists()) return@withContext null
            runCatching {
                moshi.adapter(clazz).fromJson(file.readText())
            }.getOrNull()
        }
}
