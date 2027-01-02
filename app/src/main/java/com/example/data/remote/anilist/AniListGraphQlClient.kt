package com.example.data.remote.anilist

import com.example.data.model.AnimeDetailResponse
import com.example.data.model.AnimeItem
import com.example.data.model.AppNotification
import com.example.data.model.CatalogResponse
import com.example.data.model.HomeFeedResponse
import com.example.data.model.HomeSectionBlock
import com.example.data.model.NotificationsResponse
import com.example.data.model.ScheduleDay
import com.example.data.model.ScheduleResponse
import com.example.data.model.ScheduleSlot
import com.example.data.model.SortOption
import com.example.data.remote.AniListHomeConfig
import com.example.data.remote.NetworkTimeZoneResolver
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * Live AniList GraphQL API client (https://graphql.anilist.co).
 * Always includes Referer: https://anilist.co/ and enforces adaptive rate pacing.
 */
class AniListGraphQlClient(
    private val client: OkHttpClient,
    private val aniZipClient: AniZipEpisodeClient,
    private val malApiClient: MalApiClient = MalApiClient(client),
    private val endpoint: String = ANILIST_URL
) {
    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()
    private val rateMutex = Mutex()
    private val requestSemaphore = Semaphore(2)

    @Volatile private var nextSlotMs = 0L
    @Volatile private var rateRemaining = -1
    @Volatile private var rateResetMs = 0L

    private data class CachedScheduleEntry(
        val timestampMs: Long,
        val hideAdult: Boolean,
        val days: List<ScheduleDay>
    )

    private data class AniListEpisodeInfo(
        val aniListId: Int,
        val status: String,
        val availableCount: Int,
        val episodeTitles: Map<Int, String>,
        val totalEpisodes: Int,
        val aniZip: AniZipMappingsResult
    )

    @Volatile private var cachedHomeFeed: Pair<Long, HomeFeedResponse>? = null
    @Volatile private var cachedScheduleWindow: CachedScheduleEntry? = null
    @Volatile private var cachedGenres: List<String> = emptyList()
    @Volatile private var officialServerGenres: List<String> = emptyList()
    @Volatile private var genresFetchedAtMs: Long = 0L
    private val detailCache = ConcurrentHashMap<String, Pair<Long, AnimeDetailResponse>>()
    private val fillerResolver = FillerEpisodeResolver(client)

    fun peekCachedDetail(animeId: String): AnimeDetailResponse? = detailCache[animeId]?.second

    fun peekFillerEpisodes(aniListId: Int?, malId: Int?): Set<Int>? =
        fillerResolver.peekCached(aniListId, malId)

    suspend fun resolveFillerEpisodes(aniListId: Int?, malId: Int?): Set<Int> =
        fillerResolver.resolve(aniListId, malId)

    fun clearHomeCache() {
        cachedHomeFeed = null
    }

    fun cacheDetail(animeId: String, response: AnimeDetailResponse) {
        val now = System.currentTimeMillis()
        detailCache[response.anime.id] = now to response
        if (animeId != response.anime.id) {
            detailCache[animeId] = now to response
        }
        AniListMapper.updateSummary(response.anime.toSummary())
    }

    suspend fun postGraphQl(
        query: String,
        variables: JSONObject = JSONObject(),
        authToken: String? = null
    ): JSONObject = withContext(Dispatchers.IO) {
        requestSemaphore.withPermit {
            var lastError: Throwable? = null
            for (attempt in 0..1) {
                awaitRateSlot()
                val payload = JSONObject().apply {
                    put("query", query)
                    put("variables", variables)
                }.toString()

                val reqBuilder = Request.Builder()
                    .url(endpoint)
                    .header("Content-Type", "application/json")
                    .header("Accept", "application/json")
                    .header("Referer", "https://anilist.co/")
                    .header("Origin", "https://anilist.co")
                    .header("User-Agent", USER_AGENT)
                    .post(payload.toRequestBody(jsonMediaType))

                val cleanToken = authToken?.trim()?.removePrefix("Bearer ")?.trim()
                if (!cleanToken.isNullOrBlank()) {
                    reqBuilder.header("Authorization", "Bearer $cleanToken")
                }

                val response = client.newBuilder()
                    .callTimeout(15, TimeUnit.SECONDS)
                    .build()
                    .newCall(reqBuilder.build())
                    .execute()

                response.use { resp ->
                    recordRateHeaders(
                        remaining = resp.header("X-RateLimit-Remaining"),
                        reset = resp.header("X-RateLimit-Reset")
                    )
                    val bodyStr = resp.body?.string().orEmpty()
                    if (resp.code == 429 && attempt == 0) {
                        val retryAfterSec = resp.header("Retry-After")?.toLongOrNull() ?: 3L
                        delay((retryAfterSec.coerceIn(1L, 8L)) * 1000L)
                        lastError = IllegalStateException("AniList rate limited (429)")
                        return@use
                    }
                    if (!resp.isSuccessful) {
                        val msg = extractGraphQlErrors(bodyStr).firstOrNull()
                            ?: "AniList HTTP ${resp.code}"
                        throw IllegalStateException(msg)
                    }
                    val root = JSONObject(bodyStr)
                    val errors = extractGraphQlErrors(bodyStr)
                    val data = root.optJSONObject("data")
                    if (data == null && errors.isNotEmpty()) {
                        throw IllegalStateException(errors.first())
                    }
                    return@withContext root
                }
            }
            throw (lastError ?: IllegalStateException("AniList request failed"))
        }
    }

    suspend fun fetchHomeFeed(
        hideAdult: Boolean = true,
        forceRefresh: Boolean = false,
        remoteConfig: AniListHomeConfig? = null
    ): HomeFeedResponse {
        val now = System.currentTimeMillis()
        if (!forceRefresh && remoteConfig == null) {
            cachedHomeFeed?.let { (ts, cached) ->
                if (now - ts < HOME_CACHE_TTL_MS) return cached
            }
        }
        val adultArg = if (hideAdult) ", isAdult: false" else ""
        val nowSec = now / 1000L
        val weekAgoSec = nowSec - (7L * 24 * 3600)
        val defaultQuery = """
            query {
              trending: Page(page: 1, perPage: 20) {
                media(type: ANIME, sort: [TRENDING_DESC]$adultArg) { $MEDIA_LIST_FIELDS }
              }
              latestSchedules: Page(page: 1, perPage: 36) {
                airingSchedules(airingAt_greater: $weekAgoSec, airingAt_lesser: $nowSec, sort: [TIME_DESC]) {
                  episode
                  airingAt
                  media { $MEDIA_LIST_FIELDS }
                }
              }
              topTvSeries: Page(page: 1, perPage: 20) {
                media(type: ANIME, format: TV, sort: [SCORE_DESC, POPULARITY_DESC]$adultArg) { $MEDIA_LIST_FIELDS }
              }
              topAiring: Page(page: 1, perPage: 20) {
                media(type: ANIME, status: RELEASING, sort: [POPULARITY_DESC]$adultArg) { $MEDIA_LIST_FIELDS }
              }
              popularMovies: Page(page: 1, perPage: 20) {
                media(type: ANIME, format: MOVIE, sort: [POPULARITY_DESC]$adultArg) { $MEDIA_LIST_FIELDS }
              }
              topUpcoming: Page(page: 1, perPage: 18) {
                media(type: ANIME, status: NOT_YET_RELEASED, sort: [POPULARITY_DESC]$adultArg) { $MEDIA_LIST_FIELDS }
              }
              topOva: Page(page: 1, perPage: 18) {
                media(type: ANIME, format: OVA, sort: [POPULARITY_DESC]$adultArg) { $MEDIA_LIST_FIELDS }
              }
              topSpecials: Page(page: 1, perPage: 18) {
                media(type: ANIME, format: SPECIAL, sort: [POPULARITY_DESC]$adultArg) { $MEDIA_LIST_FIELDS }
              }
              topAllTime: Page(page: 1, perPage: 25) {
                media(type: ANIME, sort: [SCORE_DESC, POPULARITY_DESC]$adultArg) { $MEDIA_LIST_FIELDS }
              }
              GenreCollection
            }
        """.trimIndent()

        val resolvedRemoteQuery = remoteConfig?.query
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?.replace("{nowSec}", nowSec.toString())
            ?.replace("{weekAgoSec}", weekAgoSec.toString())
            ?.replace("{adultArg}", adultArg)

        val root = if (resolvedRemoteQuery != null) {
            runCatching { postGraphQl(resolvedRemoteQuery) }.getOrNull()
                ?: postGraphQl(defaultQuery)
        } else {
            postGraphQl(defaultQuery)
        }
        val data = root.optJSONObject("data") ?: error("Empty AniList home response")

        fun hasValidImg(item: AnimeItem): Boolean =
            item.posterKey.isNotBlank() && !item.posterKey.equals("null", ignoreCase = true)

        fun parseSchedules(fieldObj: JSONObject?): List<AnimeItem> {
            val arr = fieldObj?.optJSONArray("airingSchedules") ?: return emptyList()
            return buildList {
                val seen = HashSet<String>()
                for (i in 0 until arr.length()) {
                    val sched = arr.optJSONObject(i) ?: continue
                    val mediaObj = sched.optJSONObject("media") ?: continue
                    if (hideAdult && mediaObj.optBoolean("isAdult", false)) continue
                    val parsed = AniListMapper.parseMediaSummary(mediaObj, trendingRank = i + 1)
                    if (!hasValidImg(parsed)) continue
                    if (!seen.add(parsed.id)) continue
                    val epNum = sched.optInt("episode", 0)
                    add(
                        if (epNum > 0) parsed.copy(subEpisodes = maxOf(parsed.subEpisodes, epNum))
                        else parsed
                    )
                    if (size >= 20) break
                }
            }
        }

        val trending = AniListMapper.parseJsonArrayOfMedia(
            data.optJSONObject("trending")?.optJSONArray("media")
        ).filter(::hasValidImg)
        val latestList = parseSchedules(data.optJSONObject("latestSchedules"))
        val topTvSeries = AniListMapper.parseJsonArrayOfMedia(
            data.optJSONObject("topTvSeries")?.optJSONArray("media")
        ).filter(::hasValidImg)
        val topAiring = AniListMapper.parseJsonArrayOfMedia(
            data.optJSONObject("topAiring")?.optJSONArray("media")
        ).filter(::hasValidImg)
        val popularMovies = AniListMapper.parseJsonArrayOfMedia(
            data.optJSONObject("popularMovies")?.optJSONArray("media")
        ).filter(::hasValidImg)
        val topUpcoming = AniListMapper.parseJsonArrayOfMedia(
            data.optJSONObject("topUpcoming")?.optJSONArray("media")
        ).filter(::hasValidImg)
        val topOva = AniListMapper.parseJsonArrayOfMedia(
            data.optJSONObject("topOva")?.optJSONArray("media")
        ).filter(::hasValidImg)
        val topSpecials = AniListMapper.parseJsonArrayOfMedia(
            data.optJSONObject("topSpecials")?.optJSONArray("media")
        ).filter(::hasValidImg)
        val topAllTime = AniListMapper.parseJsonArrayOfMedia(
            data.optJSONObject("topAllTime")?.optJSONArray("media")
        ).filter(::hasValidImg)

        val customSections = remoteConfig?.sections.orEmpty().mapNotNull { sec ->
            val secObj = data.optJSONObject(sec.field) ?: return@mapNotNull null
            val items = if (sec.isLatestSchedule || secObj.has("airingSchedules")) {
                parseSchedules(secObj)
            } else {
                AniListMapper.parseJsonArrayOfMedia(secObj.optJSONArray("media"))
                    .filter(::hasValidImg)
            }
            if (items.isEmpty()) null
            else HomeSectionBlock(
                id = sec.field,
                title = sec.displayName,
                items = items,
                source = "anilist",
                seeAllKey = sec.seeAllKey
            )
        }

        val genresArr = data.optJSONArray("GenreCollection")
        val rawServerGenres = buildList {
            if (genresArr != null) {
                for (i in 0 until genresArr.length()) {
                    val g = genresArr.optString(i).takeIf { it.isNotBlank() && it != "null" } ?: continue
                    add(g)
                }
            }
        }
        if (rawServerGenres.isNotEmpty()) {
            officialServerGenres = rawServerGenres.distinct()
            genresFetchedAtMs = now
        }
        val genres = AniListMapper.dedupeGenres(
            rawServerGenres.ifEmpty { AniListMapper.OFFICIAL_ANILIST_GENRES } + AniListMapper.EXTRA_TAG_GENRES
        ).filter { !(hideAdult && it.equals("Hentai", ignoreCase = true)) }
        cachedGenres = genres

        val newReleases = latestList.ifEmpty { topAiring }
            .ifEmpty { customSections.firstOrNull()?.items.orEmpty() }
        val heroSpotlight = newReleases
            .ifEmpty { trending }
            .ifEmpty { topTvSeries }
            .take(6)
            .map { item ->
                val poster = item.posterKey.ifBlank { item.bannerKey }
                item.copy(bannerKey = poster)
            }

        val feed = HomeFeedResponse(
            spotlight = heroSpotlight,
            trending = trending,
            latestEpisodes = newReleases,
            topAiring = topAiring,
            popularMovies = popularMovies,
            top100Mal = topAllTime,
            topTvSeries = topTvSeries,
            topUpcoming = topUpcoming,
            topOva = topOva,
            topSpecials = topSpecials,
            genres = genres,
            serverTimestamp = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US)
                .format(Date(now)),
            customSections = customSections
        )
        cachedHomeFeed = now to feed
        return feed
    }

    fun hasFetchedServerGenres(): Boolean = officialServerGenres.isNotEmpty()

    fun getCachedGenresOrDefault(): List<String> {
        val base = cachedGenres.ifEmpty { AniListMapper.OFFICIAL_ANILIST_GENRES }
        return AniListMapper.dedupeGenres(base + AniListMapper.EXTRA_TAG_GENRES)
    }

    suspend fun fetchGenres(hideAdult: Boolean = false): List<String> {
        val now = System.currentTimeMillis()
        if (officialServerGenres.isNotEmpty() && now - genresFetchedAtMs < 6L * 60 * 60 * 1000L) {
            return getCachedGenresOrDefault()
                .filter { !(hideAdult && it.equals("Hentai", ignoreCase = true)) }
        }
        val root = postGraphQl("query { GenreCollection }", JSONObject())
        val genresArr = root.optJSONObject("data")?.optJSONArray("GenreCollection")
        val rawServerGenres = buildList {
            if (genresArr != null) {
                for (i in 0 until genresArr.length()) {
                    val g = genresArr.optString(i).takeIf { it.isNotBlank() && it != "null" } ?: continue
                    add(g)
                }
            }
        }
        if (rawServerGenres.isNotEmpty()) {
            officialServerGenres = rawServerGenres.distinct()
            genresFetchedAtMs = now
        }
        val merged = AniListMapper.dedupeGenres(
            rawServerGenres.ifEmpty { AniListMapper.OFFICIAL_ANILIST_GENRES } + AniListMapper.EXTRA_TAG_GENRES
        )
        cachedGenres = merged
        return merged.filter { !(hideAdult && it.equals("Hentai", ignoreCase = true)) }
    }

    suspend fun discoverCatalog(
        query: String? = null,
        genre: String? = null,
        type: String? = null,
        status: String? = null,
        season: String? = null,
        yearFilter: String? = null,
        country: String? = null,
        minScoreGreater: Int? = null,
        sort: SortOption = SortOption.POPULARITY,
        page: Int = 1,
        perPage: Int = 30,
        adultFilter: Boolean? = null
    ): CatalogResponse {
        val cleanQuery = query?.trim()?.takeIf { it.isNotEmpty() }
        val cleanGenre = genre?.trim()?.takeIf { it.isNotBlank() && !it.equals("All", ignoreCase = true) }
        val (officialGenre, tagFilters) = mapGenreOrTagFilter(cleanGenre)
        if (cleanGenre != null && officialGenre == null && tagFilters.isEmpty()) {
            return CatalogResponse(
                items = emptyList(),
                totalCount = 0,
                availableGenres = getCachedGenresOrDefault(),
                currentPage = page,
                hasNextPage = false
            )
        }
        val formatEnum = mapFormatEnum(type)
        val statusEnum = mapStatusEnum(status)
        val seasonEnum = mapSeasonEnum(season)
        val countryCode = mapCountryCode(country)
        val (exactYear, startedAfter, startedBefore) = mapYearFilter(yearFilter)
        val sortEnum = mapSortEnum(sort, hasSearch = cleanQuery != null)

        val gql = """
            query (
              ${'$'}page: Int,
              ${'$'}perPage: Int,
              ${'$'}search: String,
              ${'$'}genres: [String],
              ${'$'}tags: [String],
              ${'$'}format: MediaFormat,
              ${'$'}status: MediaStatus,
              ${'$'}season: MediaSeason,
              ${'$'}year: Int,
              ${'$'}startedAfter: FuzzyDateInt,
              ${'$'}startedBefore: FuzzyDateInt,
              ${'$'}country: CountryCode,
              ${'$'}minScore: Int,
              ${'$'}sort: [MediaSort],
              ${'$'}isAdult: Boolean
            ) {
              Page(page: ${'$'}page, perPage: ${'$'}perPage) {
                pageInfo { total hasNextPage currentPage }
                media(
                  type: ANIME,
                  search: ${'$'}search,
                  genre_in: ${'$'}genres,
                  tag_in: ${'$'}tags,
                  format: ${'$'}format,
                  status: ${'$'}status,
                  season: ${'$'}season,
                  seasonYear: ${'$'}year,
                  startDate_greater: ${'$'}startedAfter,
                  startDate_lesser: ${'$'}startedBefore,
                  countryOfOrigin: ${'$'}country,
                  averageScore_greater: ${'$'}minScore,
                  sort: ${'$'}sort,
                  isAdult: ${'$'}isAdult
                ) { $MEDIA_LIST_FIELDS }
              }
            }
        """.trimIndent()

        val vars = JSONObject().apply {
            put("page", page.coerceAtLeast(1))
            put("perPage", perPage.coerceIn(1, 50))
            cleanQuery?.let { put("search", it) }
            officialGenre?.let { put("genres", JSONArray().put(it)) }
            if (tagFilters.isNotEmpty()) {
                put("tags", JSONArray().apply { tagFilters.forEach { put(it) } })
            }
            formatEnum?.let { put("format", it) }
            statusEnum?.let { put("status", it) }
            seasonEnum?.let { put("season", it) }
            exactYear?.let { put("year", it) }
            startedAfter?.let { put("startedAfter", it) }
            startedBefore?.let { put("startedBefore", it) }
            countryCode?.let { put("country", it) }
            minScoreGreater?.takeIf { it > 0 }?.let { put("minScore", it) }
            put("sort", JSONArray().put(sortEnum))
            if (adultFilter != null) put("isAdult", adultFilter)
        }

        var primaryError: Throwable? = null
        var root = runCatching { postGraphQl(gql, vars) }.onFailure { primaryError = it }.getOrNull()
        var pageObj = root?.optJSONObject("data")?.optJSONObject("Page")
        var mediaArr = pageObj?.optJSONArray("media")
        var items = AniListMapper.parseJsonArrayOfMedia(mediaArr)

        // Fallback if AniList treats Girls Love / Boys Love differently from expected genre vs tag
        if (items.isEmpty() && cleanGenre != null) {
            val lowerGenre = cleanGenre.lowercase(Locale.US).replace("'", "")
            val fallbackVars = when {
                lowerGenre == "girls love" || lowerGenre == "yuri" -> {
                    JSONObject(vars.toString()).apply {
                        if (has("genres")) {
                            remove("genres")
                            put("tags", JSONArray().put("Yuri"))
                        } else {
                            remove("tags")
                            put("genres", JSONArray().put("Girls Love"))
                        }
                    }
                }
                lowerGenre == "boys love" || lowerGenre == "yaoi" || lowerGenre == "bl" -> {
                    JSONObject(vars.toString()).apply {
                        if (has("genres")) {
                            remove("genres")
                            put("tags", JSONArray().put("Boys' Love"))
                        } else {
                            remove("tags")
                            put("genres", JSONArray().put("Boys Love"))
                        }
                    }
                }
                else -> null
            }
            if (fallbackVars != null) {
                val fbRoot = runCatching { postGraphQl(gql, fallbackVars) }.getOrNull()
                val fbPage = fbRoot?.optJSONObject("data")?.optJSONObject("Page")
                val fbItems = AniListMapper.parseJsonArrayOfMedia(fbPage?.optJSONArray("media"))
                if (fbItems.isNotEmpty()) {
                    root = fbRoot
                    pageObj = fbPage
                    items = fbItems
                }
            }
        }

        if (root == null) {
            if (tagFilters.isNotEmpty() || !officialGenre.isNullOrBlank()) {
                return CatalogResponse(
                    items = emptyList(),
                    totalCount = 0,
                    availableGenres = getCachedGenresOrDefault(),
                    currentPage = page,
                    hasNextPage = false
                )
            }
            throw primaryError ?: IllegalStateException("AniList catalog request failed")
        }
        val pageInfo = pageObj?.optJSONObject("pageInfo")
        val total = pageInfo?.optInt("total", items.size) ?: items.size
        val currentPage = pageInfo?.optInt("currentPage", page) ?: page
        val hasNextPage = pageInfo?.optBoolean("hasNextPage", items.size >= perPage) ?: (items.size >= perPage)
        val genres = getCachedGenresOrDefault()

        return CatalogResponse(
            items = items,
            totalCount = total,
            availableGenres = genres,
            currentPage = currentPage,
            hasNextPage = hasNextPage
        )
    }

    fun isSequelOrDerivedCached(animeId: String, malId: Int?, title: String, type: String): Boolean {
        val resolvedMalId = malId
            ?: animeId.takeIf { it.startsWith("mal_") }?.removePrefix("mal_")?.toIntOrNull()
            ?: AniListMapper.peekMalId(animeId)
        if (resolvedMalId != null && malApiClient.peekFullDetailCache(resolvedMalId)?.isSequelOrDerived == true) {
            return true
        }
        return AniListMapper.isSequelOrDerivedTitle(title, type)
    }

    /**
     * Ultra-fast MAL-first detail fetch for Mixed mode: returns MAL metadata immediately
     * (without waiting on slow AniList GraphQL or ani.zip calls) and preserves the clicked
     * anime's summary poster initially so the Details screen opens smoothly without a long skeleton.
     */
    suspend fun fetchFastMalDetail(
        animeId: String,
        forceRefresh: Boolean = false
    ): AnimeDetailResponse? {
        val malPrefixedId = animeId.takeIf { it.startsWith("mal_") }
            ?.removePrefix("mal_")
            ?.toIntOrNull()
        val numericAniListId = if (malPrefixedId == null) {
            animeId.removePrefix("al_").toIntOrNull()
        } else {
            null
        }
        val targetMalId = malPrefixedId
            ?: AniListMapper.peekMalId(animeId)
            ?: numericAniListId?.let { withTimeoutOrNull(1_800L) { resolveMalIdByAniListId(it) } }
            ?: return null

        val malFull = malApiClient.fetchFullAnimeDetail(
            malId = targetMalId,
            fillerEpisodes = emptySet(),
            forceRefresh = forceRefresh
        ) ?: return null

        val summary = AniListMapper.peekSummary(animeId)
        val clickedPoster = summary?.posterKey?.takeIf {
            it.isNotBlank() && !com.example.ui.components.PosterResolver.isAniZipArtworkUrl(it)
        }
        val clickedBanner = summary?.bannerKey?.takeIf {
            it.isNotBlank() && !com.example.ui.components.PosterResolver.isAniZipArtworkUrl(it)
        }
        val malDetail = malFull.detail
        if (malFull.isSequelOrDerived) {
            com.example.ui.components.PosterResolver.clearLastImagesForAnime(animeId, targetMalId)
            if (malDetail.id != animeId) {
                com.example.ui.components.PosterResolver.clearLastImagesForAnime(malDetail.id, targetMalId)
            }
        }
        // First show the picture the user clicked (if available), otherwise MAL's poster/2nd poster.
        val initialPoster = clickedPoster
            ?: (if (malFull.isSequelOrDerived) malFull.secondPictureUrl else null)
            ?: malDetail.posterKey
        val initialBanner = clickedBanner
            ?: (if (malFull.isSequelOrDerived) malFull.secondPictureUrl else null)
            ?: malDetail.bannerKey
            ?: initialPoster

        val fastDetail = malDetail.copy(
            id = animeId,
            malId = targetMalId,
            posterKey = initialPoster,
            bannerKey = initialBanner
        )
        val response = AnimeDetailResponse(anime = fastDetail, related = malFull.related)
        cacheDetail(animeId, response)
        return response
    }

    suspend fun fetchAnimeDetail(
        animeId: String,
        forceRefresh: Boolean = false,
        preferMalPrimary: Boolean = false,
        preferMalImages: Boolean = false,
        skipSlowEnrichment: Boolean = false
    ): AnimeDetailResponse {
        val now = System.currentTimeMillis()
        if (!forceRefresh) {
            detailCache[animeId]?.let { (ts, resp) ->
                val isIncompleteTvCache = (preferMalPrimary || animeId.startsWith("mal_")) &&
                    resp.anime.episodes.size <= 1 &&
                    !resp.anime.type.equals("Movie", ignoreCase = true) &&
                    !resp.anime.status.equals("Upcoming", ignoreCase = true) &&
                    !resp.anime.status.equals("Not yet aired", ignoreCase = true)
                if (now - ts < DETAIL_CACHE_TTL_MS && !isIncompleteTvCache) return resp
            }
        }

        val malPrefixedId = animeId.takeIf { it.startsWith("mal_") }
            ?.removePrefix("mal_")
            ?.toIntOrNull()

        if (preferMalPrimary || malPrefixedId != null) {
            val numericAniListId = if (malPrefixedId == null) {
                animeId.removePrefix("al_").toIntOrNull() ?: resolveAniListNumericId(animeId)
            } else {
                null
            }
            val targetMalId = malPrefixedId
                ?: AniListMapper.peekMalId(animeId)
                ?: numericAniListId?.let { withTimeoutOrNull(2_500L) { resolveMalIdByAniListId(it) } }
            if (targetMalId != null && targetMalId > 0) {
                val (malFull, aniResp, preFillers) = coroutineScope {
                    val malDeferred = async {
                        malApiClient.fetchFullAnimeDetail(
                            malId = targetMalId,
                            fillerEpisodes = emptySet(),
                            forceRefresh = forceRefresh
                        )
                    }
                    val aniDeferred = async {
                        withTimeoutOrNull(8_000L) {
                            fetchFullAniListDetailInternal(
                                numericId = numericAniListId,
                                malId = targetMalId,
                                animeId = animeId,
                                skipSlowEnrichment = skipSlowEnrichment,
                                includeMalQuickMeta = false
                            )
                        }
                    }
                    val fillerDeferred = async {
                        withTimeoutOrNull(3_000L) {
                            fillerResolver.resolve(numericAniListId, targetMalId)
                        }.orEmpty()
                    }
                    Triple(malDeferred.await(), aniDeferred.await(), fillerDeferred.await())
                }
                val resolvedAniListId = numericAniListId ?: aniResp?.anime?.id?.toIntOrNull()
                val fillers = if (preFillers.isNotEmpty() || resolvedAniListId == null) {
                    preFillers
                } else {
                    withTimeoutOrNull(2_500L) {
                        fillerResolver.resolve(resolvedAniListId, targetMalId)
                    }.orEmpty()
                }
                if (malFull != null) {
                    val response = mergeMalAndAniListDetail(
                        animeId = animeId,
                        targetMalId = targetMalId,
                        malFull = malFull,
                        aniResp = aniResp,
                        fillers = fillers,
                        summary = AniListMapper.peekSummary(animeId),
                        preferMalImages = preferMalImages
                    )
                    cacheDetail(animeId, response)
                    return response
                }
                if (aniResp != null) {
                    val patchedEpisodes = if (fillers.isEmpty()) {
                        aniResp.anime.episodes
                    } else {
                        aniResp.anime.episodes.map { ep ->
                            if (ep.number in fillers && !ep.isFiller) ep.copy(isFiller = true) else ep
                        }
                    }
                    val normalizedAni = aniResp.copy(
                        anime = aniResp.anime.copy(
                            id = animeId,
                            malId = aniResp.anime.malId ?: targetMalId,
                            episodes = patchedEpisodes
                        )
                    )
                    cacheDetail(animeId, normalizedAni)
                    return normalizedAni
                }
            }
        }

        val numericId = if (malPrefixedId == null) resolveAniListNumericId(animeId) else null
        val fullAniResp = fetchFullAniListDetailInternal(
            numericId = numericId,
            malId = malPrefixedId,
            animeId = animeId,
            skipSlowEnrichment = skipSlowEnrichment,
            includeMalQuickMeta = true
        )
        if (fullAniResp != null) {
            cacheDetail(animeId, fullAniResp)
            return fullAniResp
        }

        val fallbackMalId = malPrefixedId ?: AniListMapper.peekMalId(animeId)
        if (fallbackMalId != null) {
            val fallbackFillers = withTimeoutOrNull(2_500L) {
                fillerResolver.resolve(numericId, fallbackMalId)
            }.orEmpty()
            val malFull = malApiClient.fetchFullAnimeDetail(
                malId = fallbackMalId,
                fillerEpisodes = fallbackFillers,
                forceRefresh = forceRefresh
            )
            if (malFull != null) {
                val enrichedDetail = malFull.detail.copy(id = animeId)
                val response = AnimeDetailResponse(anime = enrichedDetail, related = malFull.related)
                cacheDetail(animeId, response)
                return response
            }
        }
        error(if (malPrefixedId != null) "Anime MAL #$malPrefixedId not found" else "Anime #$animeId not found on AniList")
    }

    private suspend fun fetchFullAniListDetailInternal(
        numericId: Int?,
        malId: Int?,
        animeId: String,
        skipSlowEnrichment: Boolean,
        includeMalQuickMeta: Boolean
    ): AnimeDetailResponse? {
        val byIdObj: JSONObject? = if (numericId != null) {
            val gql = """
                query (${'$'}id: Int) {
                  Media(id: ${'$'}id, type: ANIME) {
                    $MEDIA_FULL_FIELDS
                  }
                }
            """.trimIndent()
            runCatching {
                postGraphQl(gql, JSONObject().put("id", numericId))
                    .optJSONObject("data")
                    ?.optJSONObject("Media")
            }.getOrNull()
        } else {
            null
        }
        val mediaObj: JSONObject? = byIdObj ?: if (malId != null && malId > 0) {
            val byMalGql = """
                query (${'$'}idMal: Int) {
                  Media(idMal: ${'$'}idMal, type: ANIME) {
                    $MEDIA_FULL_FIELDS
                  }
                }
            """.trimIndent()
            runCatching {
                postGraphQl(byMalGql, JSONObject().put("idMal", malId))
                    .optJSONObject("data")
                    ?.optJSONObject("Media")
            }.getOrNull()
        } else {
            null
        }

        if (mediaObj == null) return null

        val resolvedAniListId = mediaObj.optInt("id", numericId ?: 0)
        val aniListMalId = mediaObj.optInt("idMal", 0).takeIf { it > 0 }
            ?: malId
            ?: AniListMapper.peekMalId(animeId)
        val priorAgeRating = AniListMapper.peekPreferredAgeRating(animeId, aniListMalId)
            ?: AniListMapper.peekPreferredAgeRating(resolvedAniListId.toString(), aniListMalId)

        val (aniZip, fillers, malMeta) = if (skipSlowEnrichment) {
            val statusStr = mediaObj.optString("status", "")
            val declaredEps = mediaObj.optInt("episodes", 0)
            val nextEpNum = mediaObj.optJSONObject("nextAiringEpisode")?.optInt("episode", 0) ?: 0
            val streamingLen = mediaObj.optJSONArray("streamingEpisodes")?.length() ?: 0
            val hasReliableEpCount = statusStr == "NOT_YET_RELEASED" ||
                (statusStr == "FINISHED" && declaredEps > 1) ||
                declaredEps > 1 ||
                nextEpNum > 2 ||
                streamingLen > 1
            val quickAniZip = if (!hasReliableEpCount && resolvedAniListId > 0) {
                withTimeoutOrNull(2_200L) { aniZipClient.fetchMappings(resolvedAniListId) } ?: AniZipMappingsResult()
            } else {
                AniZipMappingsResult()
            }
            val cachedMal = if (includeMalQuickMeta) {
                aniListMalId?.let { malApiClient.peekFullDetailCache(it) }?.let { cached ->
                    MalQuickMeta(
                        malId = aniListMalId,
                        score = cached.detail.rating.takeIf { it > 0.0 },
                        ageRating = cached.detail.ageRating.takeIf { it.isNotBlank() },
                        totalEpisodes = cached.detail.totalEpisodes.takeIf { it > 0 },
                        year = cached.detail.year.takeIf { it > 0 },
                        synopsis = cached.detail.synopsis.takeIf { it.isNotBlank() }
                    )
                }
            } else null
            val cachedFillers = fillerResolver.peekCached(resolvedAniListId, aniListMalId).orEmpty()
            Triple(quickAniZip, cachedFillers, cachedMal)
        } else {
            coroutineScope {
                val zipDeferred = async {
                    if (resolvedAniListId > 0) {
                        withTimeoutOrNull(2_500L) { aniZipClient.fetchMappings(resolvedAniListId) } ?: AniZipMappingsResult()
                    } else {
                        AniZipMappingsResult()
                    }
                }
                val fillerDeferred = async {
                    withTimeoutOrNull(3_000L) {
                        fillerResolver.resolve(resolvedAniListId.takeIf { it > 0 }, aniListMalId)
                    }.orEmpty()
                }
                val malSequentialDeferred = async {
                    if (!includeMalQuickMeta) return@async null
                    val mId = aniListMalId ?: return@async null
                    withTimeoutOrNull(4_500L) { malApiClient.fetchQuickMeta(mId) }
                }
                val zipResult = zipDeferred.await()
                val fillerResult = fillerDeferred.await()
                var malResult = malSequentialDeferred.await()
                if (includeMalQuickMeta && aniListMalId == null && zipResult.malId != null && malResult == null) {
                    malResult = withTimeoutOrNull(3_000L) { malApiClient.fetchQuickMeta(zipResult.malId) }
                }
                Triple(zipResult, fillerResult, malResult)
            }
        }

        val rich = AniListMapper.parseFullDetail(mediaObj, aniZip, fillers)
        var detail = AniListMapper.toAnimeDetail(rich)
        com.example.data.remote.comments.AniListCharacterCache.parseAndCacheFromMedia(
            mediaObj,
            extraTitles = listOfNotNull(detail.title.takeIf { it.isNotBlank() }, animeId.takeIf { it.isNotBlank() })
        )
        val effectiveIsAdult = detail.isAdult ||
            malMeta?.ageRating == "Rx" ||
            priorAgeRating == "Rx" ||
            detail.genres.any { it.equals("Hentai", ignoreCase = true) }
        val resolvedAgeRating = AniListMapper.resolvePreferredAgeRating(
            candidate = malMeta?.ageRating ?: detail.ageRating,
            previous = priorAgeRating,
            isAdult = effectiveIsAdult,
            genres = detail.genres
        )
        detail = detail.copy(
            id = if (malId != null && animeId.startsWith("mal_")) animeId else detail.id,
            rating = malMeta?.score?.takeIf { it > 0.0 } ?: detail.rating,
            ageRating = resolvedAgeRating,
            isAdult = effectiveIsAdult || resolvedAgeRating == "Rx",
            synopsis = if (detail.synopsis.startsWith("No synopsis") && !malMeta?.synopsis.isNullOrBlank()) {
                malMeta?.synopsis.orEmpty()
            } else {
                detail.synopsis
            },
            malId = detail.malId ?: malMeta?.malId ?: aniListMalId
        )
        val isSequel = AniListMapper.hasPrequelOrParentInRelations(mediaObj) ||
            AniListMapper.isSequelOrDerivedTitle(detail.title, detail.type) ||
            AniListMapper.isSequelOrDerivedTitle(detail.japaneseTitle, detail.type)
        val zipPosterFast = if (!isSequel) aniZip.posterUrl?.takeIf { it.isNotBlank() } else null
        val zipBannerFast = if (!isSequel) {
            aniZip.fanartUrl?.takeIf { it.isNotBlank() } ?: aniZip.bannerUrl?.takeIf { it.isNotBlank() }
        } else {
            null
        }
        val effectiveMalId = detail.malId ?: malMeta?.malId ?: aniListMalId
        if (isSequel) {
            com.example.ui.components.PosterResolver.clearLastImagesForAnime(detail.id, effectiveMalId)
            com.example.ui.components.PosterResolver.clearLastImagesForAnime(animeId, effectiveMalId)
        }
        if (zipPosterFast != null) {
            com.example.ui.components.PosterResolver.recordLastPoster(detail.id, effectiveMalId, zipPosterFast, isPriority = true)
            com.example.ui.components.PosterResolver.recordLastPoster(animeId, effectiveMalId, zipPosterFast, isPriority = true)
        } else if (!isSequel) {
            com.example.ui.components.PosterResolver.recordLastPoster(detail.id, effectiveMalId, detail.posterKey, isPriority = false)
        }
        if (zipBannerFast != null) {
            com.example.ui.components.PosterResolver.recordLastBanner(detail.id, effectiveMalId, zipBannerFast, isPriority = true)
            com.example.ui.components.PosterResolver.recordLastBanner(animeId, effectiveMalId, zipBannerFast, isPriority = true)
        } else if (!isSequel) {
            com.example.ui.components.PosterResolver.recordLastBanner(detail.id, effectiveMalId, detail.bannerKey, isPriority = false)
        }
        if (isSequel && (com.example.ui.components.PosterResolver.isAniZipArtworkUrl(detail.posterKey) ||
                com.example.ui.components.PosterResolver.isAniZipArtworkUrl(detail.bannerKey))
        ) {
            val coverFallback = mediaObj.optJSONObject("coverImage")
                ?.let { it.optString("extraLarge").ifBlank { it.optString("large") } }
                ?.takeIf { it.startsWith("http") }
            val bannerFallback = mediaObj.optString("bannerImage").takeIf { it.startsWith("http") }
            detail = detail.copy(
                posterKey = coverFallback ?: detail.posterKey,
                bannerKey = bannerFallback ?: coverFallback ?: detail.bannerKey
            )
        }
        AniListMapper.updateSummary(detail.toSummary())
        val related = (rich.recommendations + rich.relations)
            .distinctBy { it.id }
            .filter { it.id != detail.id && !AniListMapper.isNonAnimeFormat(it.type) }
            .take(18)

        return AnimeDetailResponse(anime = detail, related = related)
    }

    @androidx.annotation.VisibleForTesting
    internal fun mergeMalAndAniListDetail(
        animeId: String,
        targetMalId: Int,
        malFull: MalFullDetailResult,
        aniResp: AnimeDetailResponse?,
        fillers: Set<Int> = emptySet(),
        summary: AnimeItem? = null,
        preferMalImages: Boolean = false
    ): AnimeDetailResponse {
        val malDetail = malFull.detail
        val malBaseEpisodes = malDetail.episodes
        val aniDetail = aniResp?.anime
        val aniEpisodes = aniDetail?.episodes.orEmpty()

        val preferAniListEpisodes = aniDetail != null && (
            (aniDetail.status.equals("Upcoming", ignoreCase = true) && malBaseEpisodes.size <= 1) ||
                (malBaseEpisodes.size <= 1 && aniEpisodes.size > malBaseEpisodes.size) ||
                aniEpisodes.isNotEmpty()
            )

        val mergedEpisodes = when {
            aniDetail != null && aniDetail.status.equals("Upcoming", ignoreCase = true) && malBaseEpisodes.size <= 1 -> {
                emptyList()
            }
            preferAniListEpisodes && aniEpisodes.isNotEmpty() -> {
                val malByNum = malBaseEpisodes.associateBy { it.number }
                val aniByNum = aniEpisodes.associateBy { it.number }
                val maxNum = maxOf(aniEpisodes.maxOfOrNull { it.number } ?: 0, malBaseEpisodes.maxOfOrNull { it.number } ?: 0)
                val defaultDur = (aniDetail?.durationMinutes ?: malDetail.durationMinutes).coerceAtLeast(1) * 60
                (1..maxNum).map { num ->
                    val aniEp = aniByNum[num]
                    val malEp = malByNum[num]
                    val resolvedTitle = aniEp?.title?.takeIf { it.isNotBlank() && !it.startsWith("Episode ") }
                        ?: malEp?.title?.takeIf { it.isNotBlank() && !it.startsWith("Episode ") }
                        ?: aniEp?.title?.ifBlank { null }
                        ?: malEp?.title?.ifBlank { null }
                        ?: "Episode $num"
                    com.example.data.model.EpisodeItem(
                        number = num,
                        title = resolvedTitle,
                        durationSeconds = aniEp?.durationSeconds ?: malEp?.durationSeconds ?: defaultDur,
                        isFiller = (aniEp?.isFiller == true) || (num in fillers) || (malEp?.isFiller == true),
                        releasedAt = aniEp?.releasedAt?.ifBlank { malEp?.releasedAt.orEmpty() }
                            ?: malEp?.releasedAt.orEmpty()
                    )
                }
            }
            else -> malBaseEpisodes.map { ep ->
                if (ep.number in fillers && !ep.isFiller) ep.copy(isFiller = true) else ep
            }
        }

        val resolvedSubEpisodes = if (preferAniListEpisodes && aniDetail != null) {
            maxOf(aniDetail.subEpisodes, mergedEpisodes.size)
        } else {
            mergedEpisodes.size
        }

        val resolvedTotalEpisodes = when {
            aniDetail == null -> maxOf(malDetail.totalEpisodes, mergedEpisodes.size)
            aniDetail.status.equals("Upcoming", ignoreCase = true) && malBaseEpisodes.size <= 1 ->
                maxOf(malDetail.totalEpisodes, aniDetail.totalEpisodes)
            malBaseEpisodes.size <= 1 && aniEpisodes.size > malBaseEpisodes.size ->
                maxOf(aniDetail.totalEpisodes, mergedEpisodes.size)
            preferAniListEpisodes ->
                maxOf(aniDetail.totalEpisodes, mergedEpisodes.size, if (malDetail.totalEpisodes > 1) malDetail.totalEpisodes else 0)
            else ->
                maxOf(malDetail.totalEpisodes, aniDetail.totalEpisodes, mergedEpisodes.size)
        }

        val effectiveIsAdult = malDetail.isAdult || (aniDetail?.isAdult == true) ||
            malDetail.genres.any { it.equals("Hentai", ignoreCase = true) }

        val isSequel = malFull.isSequelOrDerived ||
            AniListMapper.isSequelOrDerivedTitle(malDetail.title, malDetail.type) ||
            (aniDetail != null && AniListMapper.isSequelOrDerivedTitle(aniDetail.title, aniDetail.type))

        val resolvedPoster: String
        val resolvedBanner: String
        when {
            preferMalImages -> {
                // Pure MAL mode: strictly use MAL posters.
                resolvedPoster = malDetail.posterKey.ifBlank { malFull.secondPictureUrl.orEmpty() }
                resolvedBanner = malDetail.bannerKey.ifBlank { resolvedPoster }
            }
            isSequel -> {
                // Sequel/movie/derived in Mixed mode: skip ani.zip (often shows Season 1 art) and use MAL 2nd poster.
                com.example.ui.components.PosterResolver.clearLastImagesForAnime(animeId, targetMalId)
                val malSequelPic = malFull.secondPictureUrl?.takeIf { it.isNotBlank() }
                    ?: malDetail.posterKey.takeIf { it.isNotBlank() }
                val nonZipAniPoster = aniDetail?.posterKey?.takeIf {
                    it.isNotBlank() && !com.example.ui.components.PosterResolver.isAniZipArtworkUrl(it)
                }
                val nonZipAniBanner = aniDetail?.bannerKey?.takeIf {
                    it.isNotBlank() && !com.example.ui.components.PosterResolver.isAniZipArtworkUrl(it)
                }
                resolvedPoster = malSequelPic ?: nonZipAniPoster ?: summary?.posterKey.orEmpty()
                resolvedBanner = malSequelPic ?: nonZipAniBanner ?: resolvedPoster
            }
            else -> {
                // Main Season 1 / standalone in Mixed mode: ani.zip -> AniList -> MAL
                resolvedBanner = aniDetail?.bannerKey?.takeIf { it.isNotBlank() }
                    ?: malDetail.bannerKey.takeIf { it.isNotBlank() }
                    ?: summary?.bannerKey?.takeIf { it.isNotBlank() }
                    ?: ""
                resolvedPoster = aniDetail?.posterKey?.takeIf { it.isNotBlank() }
                    ?: malDetail.posterKey.takeIf { it.isNotBlank() }
                    ?: summary?.posterKey?.takeIf { it.isNotBlank() }
                    ?: ""
            }
        }

        val normalizedDetail = malDetail.copy(
            id = animeId,
            posterKey = resolvedPoster,
            bannerKey = resolvedBanner,
            synopsis = malDetail.synopsis.takeIf { it.isNotBlank() && !it.startsWith("No synopsis") }
                ?: aniDetail?.synopsis
                ?: malDetail.synopsis,
            genres = malDetail.genres.ifEmpty { aniDetail?.genres.orEmpty() },
            studios = malDetail.studios.ifEmpty { aniDetail?.studios.orEmpty() },
            studio = malDetail.studio.ifBlank { aniDetail?.studio.orEmpty() },
            malId = targetMalId,
            isAdult = effectiveIsAdult,
            subEpisodes = resolvedSubEpisodes,
            dubEpisodes = maxOf(malDetail.dubEpisodes, aniDetail?.dubEpisodes ?: 0),
            totalEpisodes = resolvedTotalEpisodes,
            episodes = mergedEpisodes
        )
        AniListMapper.updateSummary(normalizedDetail.toSummary())
        val resolvedRelated = malFull.related.ifEmpty { aniResp?.related.orEmpty() }
            .filter { !AniListMapper.isNonAnimeFormat(it.type) }
        return AnimeDetailResponse(anime = normalizedDetail, related = resolvedRelated)
    }

    suspend fun enrichDetailInBackground(
        animeId: String,
        base: AnimeDetailResponse,
        preferMalImages: Boolean = false
    ): AnimeDetailResponse? = coroutineScope {
        val malId = base.anime.malId
            ?: animeId.takeIf { it.startsWith("mal_") }?.removePrefix("mal_")?.toIntOrNull()
            ?: AniListMapper.peekMalId(animeId)
        val aniListId = animeId.takeIf { !it.startsWith("mal_") }?.toIntOrNull()
            ?: malId?.let { resolveAniListIdByMalId(it) }

        val needsEpisodeRecovery = base.anime.episodes.size <= 1 &&
            !base.anime.type.equals("Movie", ignoreCase = true) &&
            !base.anime.status.equals("Upcoming", ignoreCase = true) &&
            !base.anime.status.equals("Not yet aired", ignoreCase = true)

        val zipDeferred = async {
            if (aniListId != null && aniListId > 0) {
                withTimeoutOrNull(2_800L) { aniZipClient.fetchMappings(aniListId) }
            } else null
        }
        val fillerDeferred = async<Set<Int>?> {
            withTimeoutOrNull(4_000L) {
                fillerResolver.resolve(aniListId, malId)
            }
        }
        val malMetaDeferred = async {
            if (malId != null && malId > 0 && base.anime.ageRating == "PG-13") {
                withTimeoutOrNull(3_200L) { malApiClient.fetchQuickMeta(malId) }
            } else null
        }
        val aniListMetaDeferred = async {
            if ((base.related.isEmpty() || needsEpisodeRecovery || !preferMalImages) && aniListId != null && aniListId > 0) {
                val gql = """
                    query (${'$'}id: Int) {
                      Media(id: ${'$'}id, type: ANIME) {
                        $MEDIA_FULL_FIELDS
                      }
                    }
                """.trimIndent()
                withTimeoutOrNull(4_500L) {
                    runCatching {
                        postGraphQl(gql, JSONObject().put("id", aniListId))
                            .optJSONObject("data")
                            ?.optJSONObject("Media")
                    }.getOrNull()
                }
            } else null
        }

        val zip = zipDeferred.await()
        val fillers = fillerDeferred.await().orEmpty()
        val malMeta = malMetaDeferred.await()
        val mediaObj = aniListMetaDeferred.await()
        com.example.data.remote.comments.AniListCharacterCache.parseAndCacheFromMedia(
            mediaObj,
            extraTitles = listOfNotNull(base.anime.title.takeIf { it.isNotBlank() }, animeId.takeIf { it.isNotBlank() })
        )

        val cachedMalFull = malId?.let { malApiClient.peekFullDetailCache(it) }
        val isSequel = (cachedMalFull?.isSequelOrDerived == true) ||
            AniListMapper.hasPrequelOrParentInRelations(mediaObj) ||
            AniListMapper.isSequelOrDerivedTitle(base.anime.title, base.anime.type) ||
            AniListMapper.isSequelOrDerivedTitle(base.anime.japaneseTitle, base.anime.type)

        val currentEpisodes = base.anime.episodes
        val updatedEpisodes = if (zip == null && fillers.isEmpty()) {
            currentEpisodes
        } else {
            currentEpisodes.map { ep ->
                val epMeta = zip?.episodes?.get(ep.number)
                val nextTitle = epMeta?.title?.takeIf { it.isNotBlank() && ep.title.startsWith("Episode ") } ?: ep.title
                val nextDur = epMeta?.runtimeMinutes?.takeIf { it > 0 }?.times(60) ?: ep.durationSeconds
                val nextReleasedAt = epMeta?.airDate?.takeIf { it.isNotBlank() && ep.releasedAt.isBlank() } ?: ep.releasedAt
                val nextFiller = ep.isFiller || (ep.number in fillers)
                if (nextTitle != ep.title || nextDur != ep.durationSeconds || nextReleasedAt != ep.releasedAt || nextFiller != ep.isFiller) {
                    ep.copy(title = nextTitle, durationSeconds = nextDur, releasedAt = nextReleasedAt, isFiller = nextFiller)
                } else ep
            }
        }

        val allowAniZipArt = !preferMalImages && !isSequel
        val zipPoster = if (allowAniZipArt) zip?.posterUrl?.takeIf { it.isNotBlank() } else null
        val zipBanner = if (allowAniZipArt) {
            zip?.fanartUrl?.takeIf { it.isNotBlank() } ?: zip?.bannerUrl?.takeIf { it.isNotBlank() }
        } else {
            null
        }

        if (isSequel) {
            com.example.ui.components.PosterResolver.clearLastImagesForAnime(animeId, malId)
            if (base.anime.id != animeId) {
                com.example.ui.components.PosterResolver.clearLastImagesForAnime(base.anime.id, malId)
            }
        } else if (allowAniZipArt) {
            if (zipPoster != null) {
                com.example.ui.components.PosterResolver.recordLastPoster(animeId, malId, zipPoster, isPriority = true)
                com.example.ui.components.PosterResolver.recordLastPoster(base.anime.id, malId, zipPoster, isPriority = true)
            }
            if (zipBanner != null) {
                com.example.ui.components.PosterResolver.recordLastBanner(animeId, malId, zipBanner, isPriority = true)
                com.example.ui.components.PosterResolver.recordLastBanner(base.anime.id, malId, zipBanner, isPriority = true)
            }
        }

        val malSequelPic = if (isSequel) {
            cachedMalFull?.secondPictureUrl?.takeIf { it.isNotBlank() }
                ?: cachedMalFull?.detail?.posterKey?.takeIf { it.isNotBlank() }
        } else {
            null
        }

        val nextPoster = when {
            preferMalImages -> cachedMalFull?.detail?.posterKey?.takeIf { it.isNotBlank() } ?: base.anime.posterKey
            isSequel -> malSequelPic ?: base.anime.posterKey
            else -> zipPoster ?: base.anime.posterKey
        }
        val nextBanner = when {
            preferMalImages -> cachedMalFull?.detail?.bannerKey?.takeIf { it.isNotBlank() } ?: nextPoster
            isSequel -> malSequelPic ?: base.anime.bannerKey
            else -> zipBanner ?: base.anime.bannerKey
        }

        var nextDetail = base.anime.copy(
            episodes = updatedEpisodes,
            posterKey = nextPoster,
            bannerKey = nextBanner
        )
        if (malMeta != null) {
            val effectiveIsAdult = nextDetail.isAdult || malMeta.ageRating == "Rx"
            val resolvedAge = AniListMapper.resolvePreferredAgeRating(
                candidate = malMeta.ageRating ?: nextDetail.ageRating,
                previous = nextDetail.ageRating,
                isAdult = effectiveIsAdult,
                genres = nextDetail.genres
            )
            nextDetail = nextDetail.copy(
                rating = malMeta.score?.takeIf { it > 0.0 } ?: nextDetail.rating,
                ageRating = resolvedAge,
                isAdult = effectiveIsAdult || resolvedAge == "Rx"
            )
        }

        var nextRelated = base.related
        if (mediaObj != null) {
            val rich = AniListMapper.parseFullDetail(mediaObj, zip ?: AniZipMappingsResult(), fillers)
            val aniDetail = AniListMapper.toAnimeDetail(rich)
            val shouldUseAniEpisodes = aniDetail.episodes.isNotEmpty() &&
                (nextDetail.episodes.size <= 1 || nextDetail.episodes.size < aniDetail.episodes.size)
            val mergedEps = if (shouldUseAniEpisodes) aniDetail.episodes else nextDetail.episodes
            val resolvedPosterAfterAni = when {
                preferMalImages -> nextDetail.posterKey
                isSequel -> malSequelPic
                    ?: aniDetail.posterKey.takeIf { it.isNotBlank() && !com.example.ui.components.PosterResolver.isAniZipArtworkUrl(it) }
                    ?: nextDetail.posterKey
                else -> zipPoster
                    ?: aniDetail.posterKey.takeIf { it.isNotBlank() }
                    ?: nextDetail.posterKey
            }
            val resolvedBannerAfterAni = when {
                preferMalImages -> nextDetail.bannerKey
                isSequel -> malSequelPic
                    ?: aniDetail.bannerKey.takeIf { it.isNotBlank() && !com.example.ui.components.PosterResolver.isAniZipArtworkUrl(it) }
                    ?: nextDetail.bannerKey
                else -> zipBanner
                    ?: aniDetail.bannerKey.takeIf { it.isNotBlank() }
                    ?: nextDetail.bannerKey
            }
            nextDetail = nextDetail.copy(
                posterKey = resolvedPosterAfterAni,
                bannerKey = resolvedBannerAfterAni,
                dubEpisodes = maxOf(nextDetail.dubEpisodes, aniDetail.dubEpisodes),
                subEpisodes = if (shouldUseAniEpisodes) {
                    maxOf(aniDetail.subEpisodes, mergedEps.size)
                } else {
                    nextDetail.subEpisodes
                },
                totalEpisodes = if (shouldUseAniEpisodes) {
                    maxOf(aniDetail.totalEpisodes, mergedEps.size)
                } else {
                    maxOf(nextDetail.totalEpisodes, mergedEps.size)
                },
                episodes = mergedEps
            )
            if (nextRelated.isEmpty()) {
                nextRelated = (rich.recommendations + rich.relations)
                    .distinctBy { it.id }
                    .filter { it.id != nextDetail.id && !AniListMapper.isNonAnimeFormat(it.type) }
                    .take(18)
            }
        }

        if (nextDetail == base.anime && nextRelated == base.related) {
            return@coroutineScope null
        }
        val enriched = AnimeDetailResponse(anime = nextDetail, related = nextRelated)
        cacheDetail(animeId, enriched)
        enriched
    }

    suspend fun getRichMediaMeta(animeId: String): AniListRichMedia? {
        AniListMapper.getCachedRichMedia(animeId)?.let { return it }
        runCatching { fetchAnimeDetail(animeId) }
        return AniListMapper.getCachedRichMedia(animeId)
            ?: AniListMapper.getCachedRichMedia(resolveAniListNumericId(animeId)?.toString().orEmpty())
    }

    private suspend fun fetchAniListEpisodeInfo(
        malId: Int?,
        aniListId: Int?
    ): AniListEpisodeInfo? {
        val vars = JSONObject().apply {
            if (aniListId != null && aniListId > 0) {
                put("id", aniListId)
            } else if (malId != null && malId > 0) {
                put("idMal", malId)
            } else {
                return null
            }
        }
        val query = """
            query (${'$'}id: Int, ${'$'}idMal: Int) {
              Media(id: ${'$'}id, idMal: ${'$'}idMal, type: ANIME) {
                id
                idMal
                status
                episodes
                nextAiringEpisode { episode airingAt }
                streamingEpisodes { title }
              }
            }
        """.trimIndent()
        val media = runCatching {
            postGraphQl(query, vars)
                .optJSONObject("data")
                ?.optJSONObject("Media")
        }.getOrNull() ?: return null

        val resolvedId = media.optInt("id", aniListId ?: 0)
        val resolvedMalId = media.optInt("idMal", 0).takeIf { it > 0 } ?: malId
        if (resolvedId > 0 && resolvedMalId != null && resolvedMalId > 0) {
            AniListMapper.cacheMalId(resolvedId.toString(), resolvedMalId)
        }
        val status = media.optString("status", "")
        val declaredTotal = media.optInt("episodes", 0).coerceAtLeast(0)
        val nextEp = media.optJSONObject("nextAiringEpisode")
            ?.optInt("episode", 0)
            ?.takeIf { it > 0 }

        val titles = mutableMapOf<Int, String>()
        val streamingArr = media.optJSONArray("streamingEpisodes")
        if (streamingArr != null) {
            for (i in 0 until streamingArr.length()) {
                val se = streamingArr.optJSONObject(i) ?: continue
                val rawTitle = se.optString("title").takeIf { it.isNotBlank() } ?: continue
                val epMatch = Regex("""Episode\s+(\d+)\s*[-:]?\s*(.*)""", RegexOption.IGNORE_CASE).find(rawTitle)
                if (epMatch != null) {
                    val epNum = epMatch.groupValues[1].toIntOrNull()
                    val clean = epMatch.groupValues[2].trim()
                    if (epNum != null && clean.isNotBlank()) {
                        titles[epNum] = clean
                    }
                }
            }
        }
        val maxStreamingEp = titles.keys.filter { it > 0 }.maxOrNull() ?: 0
        var availableCount = when {
            status == "NOT_YET_RELEASED" -> 0
            status == "FINISHED" && declaredTotal > 0 -> maxOf(declaredTotal, maxStreamingEp)
            nextEp != null && nextEp > 1 -> maxOf(nextEp - 1, maxStreamingEp)
            declaredTotal > 0 -> maxOf(declaredTotal, maxStreamingEp)
            else -> maxStreamingEp
        }
        var aniZip = AniZipMappingsResult()
        if (status != "NOT_YET_RELEASED" && availableCount == 0 && resolvedId > 0) {
            aniZip = withTimeoutOrNull(1_400L) { aniZipClient.fetchMappings(resolvedId) }
                ?: AniZipMappingsResult()
            val maxZipEp = aniZip.episodes.keys.filter { it > 0 }.maxOrNull() ?: 0
            availableCount = maxOf(availableCount, maxZipEp)
        }
        return AniListEpisodeInfo(
            aniListId = resolvedId,
            status = status,
            availableCount = availableCount,
            episodeTitles = titles,
            totalEpisodes = maxOf(declaredTotal, availableCount),
            aniZip = aniZip
        )
    }

    fun peekCachedSchedule(hideAdult: Boolean = false): ScheduleResponse? {
        val cached = cachedScheduleWindow ?: return null
        if (cached.hideAdult != hideAdult) return null
        if (cached.days.isEmpty()) return null
        if (System.currentTimeMillis() - cached.timestampMs >= SCHEDULE_CACHE_TTL_MS) return null
        return ScheduleResponse(days = cached.days)
    }

    suspend fun fetchSchedule(
        targetDateIso: String? = null,
        hideAdult: Boolean = false
    ): ScheduleResponse {
        val tz = NetworkTimeZoneResolver.currentTimeZone()
        val nowMs = System.currentTimeMillis()
        val dayFmt = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { timeZone = tz }
        val dayNameFmt = SimpleDateFormat("EEEE", Locale.US).apply { timeZone = tz }
        val shortNameFmt = SimpleDateFormat("EEE", Locale.US).apply { timeZone = tz }
        val dayNumFmt = SimpleDateFormat("dd", Locale.US).apply { timeZone = tz }
        val timeFmt = SimpleDateFormat("HH:mm", Locale.US).apply { timeZone = tz }

        val cal = Calendar.getInstance(tz).apply {
            timeInMillis = nowMs
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
            add(Calendar.DAY_OF_YEAR, -7)
        }

        val windowStartSec = cal.timeInMillis / 1000L
        val windowDays = (0 until 15).map { idx ->
            val startMs = cal.timeInMillis
            val dateObj = Date(startMs)
            val dateIso = dayFmt.format(dateObj)
            val endMs = startMs + 24L * 3600_000L
            val meta = DayWindowMeta(
                dayName = dayNameFmt.format(dateObj),
                shortName = shortNameFmt.format(dateObj),
                dateNumber = dayNumFmt.format(dateObj),
                dateIso = dateIso,
                startSec = startMs / 1000L,
                endSec = endMs / 1000L
            )
            cal.add(Calendar.DAY_OF_YEAR, 1)
            meta
        }
        val windowEndSec = windowDays.last().endSec

        cachedScheduleWindow?.let { cached ->
            if (targetDateIso.isNullOrBlank() &&
                cached.hideAdult == hideAdult &&
                nowMs - cached.timestampMs < SCHEDULE_CACHE_TTL_MS &&
                cached.days.firstOrNull()?.dateIso == windowDays.first().dateIso
            ) {
                return ScheduleResponse(days = cached.days)
            }
        }

        val targetWindow = targetDateIso?.let { iso -> windowDays.firstOrNull { it.dateIso == iso } }
        val queryStart = targetWindow?.startSec ?: windowStartSec
        val queryEnd = targetWindow?.endSec ?: windowEndSec
        val maxPages = if (targetWindow != null) 2 else 4

        val gql = """
            query (${'$'}start: Int, ${'$'}end: Int, ${'$'}page: Int) {
              Page(page: ${'$'}page, perPage: 50) {
                pageInfo { hasNextPage currentPage }
                airingSchedules(airingAt_greater: ${'$'}start, airingAt_lesser: ${'$'}end, sort: [TIME]) {
                  episode
                  airingAt
                  media { $MEDIA_LIST_FIELDS }
                }
              }
            }
        """.trimIndent()

        val allSchedules = mutableListOf<Triple<Long, Int, AnimeItem>>()
        fun appendPageSchedules(pageObj: JSONObject?) {
            val arr = pageObj?.optJSONArray("airingSchedules") ?: return
            for (i in 0 until arr.length()) {
                val sched = arr.optJSONObject(i) ?: continue
                val airingAt = sched.optLong("airingAt", 0L)
                val ep = sched.optInt("episode", 1)
                val mediaObj = sched.optJSONObject("media") ?: continue
                if (hideAdult && mediaObj.optBoolean("isAdult", false)) continue
                val item = AniListMapper.parseMediaSummary(mediaObj)
                allSchedules += Triple(airingAt, ep, item)
            }
        }

        val firstVars = JSONObject().apply {
            put("start", queryStart - 1L)
            put("end", queryEnd)
            put("page", 1)
        }
        val firstRoot = postGraphQl(gql, firstVars)
        val firstPageObj = firstRoot.optJSONObject("data")?.optJSONObject("Page")
        appendPageSchedules(firstPageObj)
        val hasMoreAfterFirst = firstPageObj?.optJSONObject("pageInfo")?.optBoolean("hasNextPage", false) == true
        if (hasMoreAfterFirst && maxPages > 1) {
            val extraPages = kotlinx.coroutines.coroutineScope {
                (2..maxPages).map { p ->
                    async {
                        runCatching {
                            val vars = JSONObject().apply {
                                put("start", queryStart - 1L)
                                put("end", queryEnd)
                                put("page", p)
                            }
                            postGraphQl(gql, vars).optJSONObject("data")?.optJSONObject("Page")
                        }.getOrNull()
                    }
                }.mapNotNull { it.await() }
            }
            extraPages.forEach(::appendPageSchedules)
        }

        val nowSec = nowMs / 1000L
        val existingByIso = cachedScheduleWindow
            ?.takeIf { it.hideAdult == hideAdult }
            ?.days
            ?.associateBy { it.dateIso }
            .orEmpty()

        val builtDays = windowDays.map { day ->
            if (targetWindow != null && day.dateIso != targetWindow.dateIso) {
                existingByIso[day.dateIso] ?: ScheduleDay(
                    dayName = day.dayName,
                    shortName = day.shortName,
                    dateNumber = day.dateNumber,
                    dateIso = day.dateIso,
                    slots = emptyList()
                )
            } else {
                val slots = allSchedules
                    .asSequence()
                    .filter { (airingAt, _, _) -> airingAt >= day.startSec && airingAt < day.endSec }
                    .distinctBy { (airingAt, _, item) -> airingAt to item.id }
                    .map { (airingAt, ep, item) ->
                        ScheduleSlot(
                            anime = item,
                            episodeNumber = ep,
                            airTime = timeFmt.format(Date(airingAt * 1000L)),
                            isAired = airingAt <= nowSec
                        )
                    }
                    .toList()
                ScheduleDay(
                    dayName = day.dayName,
                    shortName = day.shortName,
                    dateNumber = day.dateNumber,
                    dateIso = day.dateIso,
                    slots = slots
                )
            }
        }

        if (targetWindow == null) {
            cachedScheduleWindow = CachedScheduleEntry(nowMs, hideAdult, builtDays)
        } else if (cachedScheduleWindow != null) {
            cachedScheduleWindow = CachedScheduleEntry(nowMs, hideAdult, builtDays)
        }

        return ScheduleResponse(days = builtDays)
    }

    suspend fun fetchNotifications(
        anilistToken: String? = null,
        hideAdult: Boolean = true
    ): NotificationsResponse {
        val nowSec = System.currentTimeMillis() / 1000L
        val viewerNotifications = if (!anilistToken.isNullOrBlank()) {
            runCatching { fetchAuthenticatedNotifications(anilistToken) }.getOrDefault(emptyList())
        } else {
            emptyList()
        }
        if (viewerNotifications.isNotEmpty()) {
            return NotificationsResponse(notifications = viewerNotifications)
        }

        val twoDaysAgoSec = nowSec - (48L * 3600L)
        val gql = """
            query (${'$'}start: Int, ${'$'}end: Int) {
              Page(page: 1, perPage: 25) {
                airingSchedules(airingAt_greater: ${'$'}start, airingAt_lesser: ${'$'}end, sort: [TIME_DESC]) {
                  episode
                  airingAt
                  media { $MEDIA_LIST_FIELDS }
                }
              }
            }
        """.trimIndent()
        val vars = JSONObject().apply {
            put("start", twoDaysAgoSec)
            put("end", nowSec + 1L)
        }
        val root = postGraphQl(gql, vars)
        val arr = root.optJSONObject("data")
            ?.optJSONObject("Page")
            ?.optJSONArray("airingSchedules")
        val list = buildList {
            val seen = HashSet<String>()
            if (arr != null) {
                for (i in 0 until arr.length()) {
                    val sched = arr.optJSONObject(i) ?: continue
                    val airingAt = sched.optLong("airingAt", 0L)
                    val ep = sched.optInt("episode", 1)
                    val mediaObj = sched.optJSONObject("media") ?: continue
                    if (hideAdult && mediaObj.optBoolean("isAdult", false)) continue
                    val item = AniListMapper.parseMediaSummary(mediaObj)
                    if (!seen.add("${item.id}_$ep")) continue
                    add(
                        AppNotification(
                            id = "al_${item.id}_$ep",
                            animeId = item.id,
                            title = item.title,
                            message = "Episode $ep aired and is ready to watch.",
                            posterKey = item.posterKey,
                            timeAgo = formatRelativeAgo(nowSec - airingAt),
                            episodeBadge = "EP $ep"
                        )
                    )
                }
            }
        }
        return NotificationsResponse(notifications = list)
    }

    private suspend fun fetchAuthenticatedNotifications(token: String): List<AppNotification> {
        val nowSec = System.currentTimeMillis() / 1000L
        val mediaFields = "media { id title { romaji english userPreferred } coverImage { large extraLarge } }"
        val gql = """
            query {
              Page(page: 1, perPage: 30) {
                notifications(type: AIRING, resetNotificationCount: false) {
                  ... on AiringNotification {
                    id
                    createdAt
                    episode
                    $mediaFields
                  }
                }
              }
            }
        """.trimIndent()
        val root = postGraphQl(gql, authToken = token)
        val arr = root.optJSONObject("data")?.optJSONObject("Page")?.optJSONArray("notifications")
            ?: return emptyList()
        return buildList {
            for (i in 0 until arr.length()) {
                val n = arr.optJSONObject(i) ?: continue
                val media = n.optJSONObject("media") ?: continue
                val mediaId = media.optInt("id", 0)
                if (mediaId <= 0) continue
                val ep = n.optInt("episode", 1)
                val createdAt = n.optLong("createdAt", nowSec)
                val titleObj = media.optJSONObject("title")
                val title = titleObj?.optString("english")?.takeIf { it.isNotBlank() && it != "null" }
                    ?: titleObj?.optString("userPreferred")?.takeIf { it.isNotBlank() && it != "null" }
                    ?: titleObj?.optString("romaji")
                    ?: "Anime #$mediaId"
                val poster = media.optJSONObject("coverImage")?.let { c ->
                    c.optString("extraLarge").takeIf { it.isNotBlank() && it != "null" }
                        ?: c.optString("large").takeIf { it.isNotBlank() && it != "null" }
                }.orEmpty()
                add(
                    AppNotification(
                        id = n.optInt("id", i).toString(),
                        animeId = mediaId.toString(),
                        title = title,
                        message = "Episode $ep aired on your AniList.",
                        posterKey = poster,
                        timeAgo = formatRelativeAgo(nowSec - createdAt),
                        episodeBadge = "EP $ep"
                    )
                )
            }
        }
    }

    suspend fun fetchMediaByMalIds(malIds: List<Int>): List<AnimeItem> {
        val clean = malIds.filter { it > 0 }.distinct()
        if (clean.isEmpty()) return emptyList()
        val gql = """
            query (${'$'}ids: [Int]) {
              Page(page: 1, perPage: 50) {
                media(type: ANIME, idMal_in: ${'$'}ids) { $MEDIA_LIST_FIELDS }
              }
            }
        """.trimIndent()
        return clean.chunked(50).flatMap { chunk ->
            val vars = JSONObject().apply {
                put("ids", JSONArray(chunk))
            }
            val root = runCatching { postGraphQl(gql, vars) }.getOrNull()
            val arr = root?.optJSONObject("data")?.optJSONObject("Page")?.optJSONArray("media")
            AniListMapper.parseJsonArrayOfMedia(arr)
        }
    }

    suspend fun fetchMediaByIds(ids: List<Int>): List<AnimeItem> {
        val clean = ids.filter { it > 0 }.distinct()
        if (clean.isEmpty()) return emptyList()
        val gql = """
            query (${'$'}ids: [Int]) {
              Page(page: 1, perPage: 50) {
                media(type: ANIME, id_in: ${'$'}ids) { $MEDIA_LIST_FIELDS }
              }
            }
        """.trimIndent()
        return clean.chunked(50).flatMap { chunk ->
            val vars = JSONObject().apply {
                put("ids", JSONArray(chunk))
            }
            val root = runCatching { postGraphQl(gql, vars) }.getOrNull()
            val arr = root?.optJSONObject("data")?.optJSONObject("Page")?.optJSONArray("media")
            AniListMapper.parseJsonArrayOfMedia(arr)
        }
    }

    suspend fun resolveAniListIdByMalId(malId: Int): Int? {
        if (malId <= 0) return null
        AniListMapper.peekAniListIdByMalId(malId)?.toIntOrNull()?.let { return it }
        val gql = """
            query (${'$'}idMal: Int) {
              Media(idMal: ${'$'}idMal, type: ANIME) {
                id
                idMal
              }
            }
        """.trimIndent()
        val id = withTimeoutOrNull(3_200L) {
            runCatching {
                postGraphQl(gql, JSONObject().put("idMal", malId))
                    .optJSONObject("data")
                    ?.optJSONObject("Media")
                    ?.optInt("id", 0)
                    ?.takeIf { it > 0 }
            }.getOrNull()
        }
        if (id != null) {
            AniListMapper.cacheMalId(id.toString(), malId)
        }
        return id
    }

    suspend fun resolveMalIdByAniListId(aniListId: Int): Int? {
        if (aniListId <= 0) return null
        AniListMapper.peekMalId(aniListId.toString())?.let { return it }
        val gql = """
            query (${'$'}id: Int) {
              Media(id: ${'$'}id, type: ANIME) {
                id
                idMal
              }
            }
        """.trimIndent()
        val malId = withTimeoutOrNull(2_200L) {
            runCatching {
                postGraphQl(gql, JSONObject().put("id", aniListId))
                    .optJSONObject("data")
                    ?.optJSONObject("Media")
                    ?.optInt("idMal", 0)
                    ?.takeIf { it > 0 }
            }.getOrNull()
        }
        if (malId != null) {
            AniListMapper.cacheMalId(aniListId.toString(), malId)
        }
        return malId
    }

    suspend fun resolveAniListNumericId(animeId: String): Int? {
        if (animeId.startsWith("mal_")) {
            val malId = animeId.removePrefix("mal_").toIntOrNull()
            if (malId != null) {
                return resolveAniListIdByMalId(malId)
            }
        }
        val direct = animeId.removePrefix("al_").trim().toIntOrNull()
        if (direct != null && direct > 0) return direct
        val searchTerm = animeId
            .replace('_', ' ')
            .replace('-', ' ')
            .trim()
        if (searchTerm.isBlank()) return null
        val page = runCatching {
            discoverCatalog(query = searchTerm, perPage = 3, adultFilter = null)
        }.getOrNull()
        return page?.items?.firstOrNull()?.id?.toIntOrNull()
    }

    private suspend fun awaitRateSlot() {
        val delayMs = rateMutex.withLock {
            val now = System.currentTimeMillis()
            val slot = maxOf(now, nextSlotMs)
            val gap = when {
                rateRemaining in 0..3 && rateResetMs > now -> (rateResetMs - now).coerceAtMost(4_000L)
                rateRemaining in 4..10 -> 450L
                else -> 120L
            }
            nextSlotMs = slot + gap
            slot - now
        }
        if (delayMs > 0L) delay(delayMs)
    }

    private fun recordRateHeaders(remaining: String?, reset: String?) {
        remaining?.toIntOrNull()?.let { rateRemaining = it }
        reset?.toLongOrNull()?.let { rateResetMs = it * 1000L }
    }

    private fun extractGraphQlErrors(body: String): List<String> {
        if (body.isBlank()) return emptyList()
        val root = runCatching { JSONObject(body) }.getOrNull() ?: return emptyList()
        val arr = root.optJSONArray("errors") ?: return emptyList()
        return buildList {
            for (i in 0 until arr.length()) {
                val msg = arr.optJSONObject(i)?.optString("message")?.takeIf { it.isNotBlank() }
                if (msg != null) add(msg)
            }
        }
    }

    internal fun mapGenreOrTagFilter(genre: String?): Pair<String?, List<String>> {
        val clean = genre?.trim()?.takeIf { it.isNotBlank() && !it.equals("All", ignoreCase = true) }
            ?: return null to emptyList()
        val liveOfficial = officialServerGenres.ifEmpty { AniListMapper.OFFICIAL_ANILIST_GENRES }
        val normalizedAlias = when (clean.lowercase(Locale.US)) {
            "dark fantasy" -> "Fantasy"
            "suspense" -> "Thriller"
            "scifi", "sci fi" -> "Sci-Fi"
            "erotica" -> "Ecchi"
            "avant garde", "dementia" -> "Psychological"
            "magic" -> "Fantasy"
            "magical girl", "magical girls" -> "Mahou Shoujo"
            else -> clean
        }
        // Check live server GenreCollection first (handles Girls Love/Boys Love as official genre if AniList serves them there).
        val official = liveOfficial.firstOrNull {
            it.equals(normalizedAlias, ignoreCase = true)
        } ?: liveOfficial.firstOrNull {
            it.replace("'", "").equals(normalizedAlias.replace("'", ""), ignoreCase = true)
        }
        if (official != null) {
            return official to emptyList()
        }
        val tags = when (normalizedAlias.lowercase(Locale.US).replace("'", "")) {
            "girls love", "yuri" -> listOf("Yuri")
            "boys love", "yaoi", "bl" -> listOf("Boys' Love")
            "gourmet", "food" -> listOf("Food")
            "school" -> listOf("School")
            "shounen" -> listOf("Shounen")
            "shoujo" -> listOf("Shoujo")
            "seinen" -> listOf("Seinen")
            "josei" -> listOf("Josei")
            "kids" -> listOf("Kids")
            "harem", "male harem" -> listOf("Male Harem")
            "reverse harem", "female harem" -> listOf("Female Harem")
            "time travel", "time manipulation" -> listOf("Time Manipulation")
            "video game", "video games", "game" -> listOf("Video Games")
            "work life", "workplace", "work" -> listOf("Work")
            "team sports", "combat sports", "athletics" -> listOf("Athletics")
            "racing", "cars" -> listOf("Cars")
            "super power", "superpower" -> listOf("Super Power")
            "martial arts" -> listOf("Martial Arts")
            "historical" -> listOf("Historical")
            "military" -> listOf("Military")
            "parody" -> listOf("Parody")
            "samurai" -> listOf("Samurai")
            "space" -> listOf("Space")
            "vampire" -> listOf("Vampire")
            "isekai" -> listOf("Isekai")
            "demons", "mythology" -> listOf("Mythology")
            "police", "detective" -> listOf("Detective")
            "gore" -> listOf("Gore")
            "survival" -> listOf("Survival")
            "reincarnation" -> listOf("Reincarnation")
            "love polygon", "love triangle" -> listOf("Love Triangle")
            "cgdct", "cute girls doing cute things" -> listOf("Cute Girls Doing Cute Things")
            "idols (female)", "idols (male)", "idols", "idol" -> listOf("Idol")
            "otaku culture" -> listOf("Otaku Culture")
            "medical", "medicine" -> listOf("Medicine")
            "organized crime", "crime" -> listOf("Crime")
            "performing arts", "showbiz", "acting" -> listOf("Acting")
            "urban fantasy" -> listOf("Urban Fantasy")
            "villainess" -> listOf("Villainess")
            "crossdressing" -> listOf("Crossdressing")
            "delinquents" -> listOf("Delinquents")
            "educational" -> listOf("Educational")
            "high stakes game", "strategy game", "card battle" -> listOf("Card Battle")
            "anthropomorphic", "kemonomimi" -> listOf("Kemonomimi")
            "iyashikei" -> listOf("Iyashikei")
            "gag humor", "slapstick" -> listOf("Slapstick")
            "pets", "animals" -> listOf("Animals")
            "visual arts", "drawing" -> listOf("Drawing")
            "romantic subtext", "unrequited love" -> listOf("Unrequited Love")
            "award winning" -> emptyList()
            else -> listOf(normalizedAlias)
        }
        return null to tags
    }

    private fun mapFormatEnum(type: String?): String? = when (type?.trim()?.uppercase(Locale.US)) {
        null, "", "ALL" -> null
        "TV" -> "TV"
        "TV SHORT", "TV_SHORT" -> "TV_SHORT"
        "MOVIE" -> "MOVIE"
        "ONA" -> "ONA"
        "OVA" -> "OVA"
        "SPECIAL" -> "SPECIAL"
        else -> null
    }

    private fun mapStatusEnum(status: String?): String? = when (status?.trim()?.uppercase(Locale.US)) {
        null, "", "ALL" -> null
        "ONGOING", "RELEASING", "AIRING" -> "RELEASING"
        "COMPLETED", "FINISHED" -> "FINISHED"
        "UPCOMING", "NOT YET AIRED", "NOT_YET_RELEASED" -> "NOT_YET_RELEASED"
        else -> null
    }

    private fun mapSeasonEnum(season: String?): String? = when (season?.trim()?.uppercase(Locale.US)) {
        null, "", "ALL" -> null
        "WINTER" -> "WINTER"
        "SPRING" -> "SPRING"
        "SUMMER" -> "SUMMER"
        "FALL", "AUTUMN" -> "FALL"
        else -> null
    }

    private fun mapCountryCode(country: String?): String? = when (country?.trim()?.uppercase(Locale.US)) {
        null, "", "ALL" -> null
        "JAPAN", "JP" -> "JP"
        "CHINA", "CN" -> "CN"
        "KOREA", "SOUTH KOREA", "KR" -> "KR"
        else -> null
    }

    private fun mapYearFilter(yearFilter: String?): Triple<Int?, Int?, Int?> {
        val clean = yearFilter?.trim()?.takeIf { it.isNotBlank() && !it.equals("All", ignoreCase = true) }
            ?: return Triple(null, null, null)
        val exact = clean.toIntOrNull()
        if (exact != null && exact in 1940..2035) {
            return Triple(exact, null, null)
        }
        return when (clean) {
            "2010s" -> Triple(null, 20091231, 20200101)
            "2000s" -> Triple(null, 19991231, 20100101)
            "Classic" -> Triple(null, null, 20000101)
            else -> Triple(null, null, null)
        }
    }

    private fun mapSortEnum(sort: SortOption, hasSearch: Boolean): String = when (sort) {
        SortOption.POPULARITY -> if (hasSearch) "SEARCH_MATCH" else "POPULARITY_DESC"
        SortOption.TRENDING -> "TRENDING_DESC"
        SortOption.RATING -> "SCORE_DESC"
        SortOption.LATEST -> "START_DATE_DESC"
        SortOption.FAVORITES -> "FAVOURITES_DESC"
        SortOption.TITLE_AZ -> "TITLE_ROMAJI"
    }

    private fun formatRelativeAgo(deltaSec: Long): String {
        val safe = deltaSec.coerceAtLeast(0L)
        return when {
            safe < 60L -> "Just now"
            safe < 3600L -> "${safe / 60L}m ago"
            safe < 86_400L -> "${safe / 3600L}h ago"
            else -> "${safe / 86_400L}d ago"
        }
    }

    private data class DayWindowMeta(
        val dayName: String,
        val shortName: String,
        val dateNumber: String,
        val dateIso: String,
        val startSec: Long,
        val endSec: Long
    )

    companion object {
        const val ANILIST_URL = "https://graphql.anilist.co"
        private const val USER_AGENT = "AniLab/1.1.7 (Android)"
        private const val HOME_CACHE_TTL_MS = 5L * 60 * 1000
        private const val SCHEDULE_CACHE_TTL_MS = 10L * 60 * 1000
        private const val DETAIL_CACHE_TTL_MS = 10L * 60 * 1000

        private val MEDIA_LIST_FIELDS = """
            id
            idMal
            type
            title { romaji english native userPreferred }
            coverImage { large extraLarge color }
            bannerImage
            trailer { thumbnail }
            format
            season
            seasonYear
            episodes
            duration
            status
            averageScore
            popularity
            isAdult
            countryOfOrigin
            genres
            studios(isMain: true) { nodes { id name isAnimationStudio } }
            nextAiringEpisode { episode airingAt timeUntilAiring }
            startDate { year month day }
        """.trimIndent()

        private val MEDIA_SPOTLIGHT_FIELDS = """
            $MEDIA_LIST_FIELDS
            description(asHtml: false)
        """.trimIndent()

        private val MEDIA_FULL_FIELDS = """
            id
            idMal
            title { romaji english native userPreferred }
            synonyms
            description(asHtml: false)
            coverImage { large extraLarge color }
            bannerImage
            format
            season
            seasonYear
            episodes
            duration
            status
            averageScore
            popularity
            favourites
            isAdult
            countryOfOrigin
            genres
            tags { name rank isMediaSpoiler isGeneralSpoiler }
            studios { nodes { id name isAnimationStudio } }
            trailer { id site thumbnail }
            nextAiringEpisode { episode airingAt timeUntilAiring }
            startDate { year month day }
            streamingEpisodes { title thumbnail url site }
            relations {
              edges {
                relationType
                node { $MEDIA_LIST_FIELDS }
              }
            }
            recommendations(page: 1, perPage: 16, sort: [RATING_DESC]) {
              nodes {
                mediaRecommendation {
                  type
                  $MEDIA_LIST_FIELDS
                }
              }
            }
            characters(sort: [ROLE, FAVOURITES_DESC], perPage: 20) {
              edges {
                role
                node {
                  id
                  name { full }
                  image { large medium }
                }
              }
            }
        """.trimIndent()
    }
}
