package com.example.data.remote.anilist

import com.example.data.model.AnimeDetail
import com.example.data.model.AnimeItem
import com.example.data.model.EpisodeItem
import com.example.data.model.HomeFeedResponse
import com.example.data.model.SortOption
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

data class MalPagedResult(
    val items: List<AnimeItem>,
    val currentPage: Int,
    val hasNextPage: Boolean,
    val totalItems: Int,
    val succeeded: Boolean = true
)

data class MalQuickMeta(
    val malId: Int,
    val score: Double?,
    val ageRating: String?,
    val totalEpisodes: Int?,
    val year: Int?,
    val synopsis: String?
)

data class MalFullDetailResult(
    val detail: AnimeDetail,
    val related: List<AnimeItem>
)

/**
 * Official MyAnimeList API v2 REST client (https://api.myanimelist.net/v2):
 * Uses Android Client ID via X-MAL-CLIENT-ID header and optional OAuth2 Bearer token for /anime/suggestions.
 */
class MalApiClient(
    private val client: OkHttpClient
) {
    private val listCache = ConcurrentHashMap<String, Pair<Long, MalPagedResult>>()
    private val homeCache = ConcurrentHashMap<String, Pair<Long, HomeFeedResponse>>()
    private val quickMetaCache = ConcurrentHashMap<Int, Pair<Long, MalQuickMeta>>()
    private val fullDetailCache = ConcurrentHashMap<Int, Pair<Long, MalFullDetailResult>>()

    fun peekCachedHomeFeed(hideAdult: Boolean = true, malAccessToken: String = ""): HomeFeedResponse? {
        val now = System.currentTimeMillis()
        val key = "${hideAdult}_${malAccessToken.isNotBlank()}"
        return homeCache[key]?.takeIf { now - it.first < LIST_CACHE_TTL_MS }?.second
    }

    suspend fun fetchHomeFeed(
        hideAdult: Boolean = true,
        malAccessToken: String = "",
        forceRefresh: Boolean = false,
        onPartialUpdate: ((HomeFeedResponse) -> Unit)? = null
    ): HomeFeedResponse? = coroutineScope {
        val now = System.currentTimeMillis()
        val cacheKey = "${hideAdult}_${malAccessToken.isNotBlank()}"
        if (!forceRefresh) {
            homeCache[cacheKey]?.let { (ts, cached) ->
                if (now - ts < LIST_CACHE_TTL_MS) return@coroutineScope cached
            }
        }

        val includeNsfw = true
        val nowIso = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).format(Date(now))

        // Eager phase: Hero (from New Releases) + Top TV Series + New Releases + Most Favorite + Top Hits Anime
        val tvDeferred = async { fetchRanking("tv", page = 1, limit = 18, includeNsfw = includeNsfw) }
        val airingDeferred = async { fetchRanking("airing", page = 1, limit = 18, includeNsfw = includeNsfw) }
        val favoriteDeferred = async { fetchRanking("favorite", page = 1, limit = 18, includeNsfw = includeNsfw) }
        val popDeferred = async { fetchRanking("bypopularity", page = 1, limit = 18, includeNsfw = includeNsfw) }

        val tvRes = tvDeferred.await()
        val airingRes = airingDeferred.await()
        val favRes = favoriteDeferred.await()
        val popRes = popDeferred.await()

        val heroItems = airingRes.items.ifEmpty { popRes.items }.ifEmpty { tvRes.items }.take(6)
        if (heroItems.isEmpty() && tvRes.items.isEmpty() && popRes.items.isEmpty()) {
            return@coroutineScope null
        }

        val partialFeed = HomeFeedResponse(
            spotlight = heroItems,
            trending = favRes.items.ifEmpty { popRes.items },
            latestEpisodes = airingRes.items.ifEmpty { tvRes.items },
            topAiring = popRes.items.ifEmpty { airingRes.items },
            popularMovies = emptyList(),
            top100Mal = emptyList(),
            topTvSeries = tvRes.items,
            seasonalAnime = emptyList(),
            seasonalTitle = "",
            topUpcoming = emptyList(),
            genres = AniListMapper.DEFAULT_ANILIST_GENRES,
            serverTimestamp = nowIso
        )
        onPartialUpdate?.invoke(partialFeed)

        // Secondary phase in parallel: Top All-Time, Top Movies, Top OVA, Top Specials, Suggestions (Top Upcoming & Fall 2026 removed)
        val allDeferred = async { fetchRanking("all", page = 1, limit = 25, includeNsfw = includeNsfw) }
        val movieDeferred = async { fetchRanking("movie", page = 1, limit = 18, includeNsfw = includeNsfw) }
        val ovaDeferred = async { fetchRanking("ova", page = 1, limit = 18, includeNsfw = includeNsfw) }
        val specialDeferred = async { fetchRanking("special", page = 1, limit = 18, includeNsfw = includeNsfw) }
        val suggestionsDeferred = async {
            if (malAccessToken.isNotBlank()) {
                fetchPersonalizedSuggestions(malAccessToken, page = 1, limit = 18, includeNsfw = includeNsfw)
            } else {
                MalPagedResult(emptyList(), 1, false, 0)
            }
        }

        val allRes = allDeferred.await()
        val movieRes = movieDeferred.await()
        val ovaRes = ovaDeferred.await()
        val specialRes = specialDeferred.await()
        val suggestionsRes = suggestionsDeferred.await()

        val finalFeed = partialFeed.copy(
            seasonalAnime = emptyList(),
            seasonalTitle = "",
            top100Mal = allRes.items,
            topUpcoming = emptyList(),
            popularMovies = movieRes.items,
            topOva = ovaRes.items,
            topSpecials = specialRes.items,
            personalizedSuggestions = suggestionsRes.items
        )
        homeCache[cacheKey] = System.currentTimeMillis() to finalFeed
        onPartialUpdate?.invoke(finalFeed)
        finalFeed
    }

    suspend fun fetchRanking(
        rankingType: String,
        page: Int = 1,
        limit: Int = 25,
        includeNsfw: Boolean = true
    ): MalPagedResult {
        val safePage = page.coerceAtLeast(1)
        val safeLimit = limit.coerceIn(1, 100)
        val offset = (safePage - 1) * safeLimit
        val cacheKey = "rank_${rankingType}_${safePage}_${safeLimit}_$includeNsfw"
        val now = System.currentTimeMillis()
        listCache[cacheKey]?.let { (ts, cached) ->
            if (now - ts < LIST_CACHE_TTL_MS) return cached
        }

        val builder = "$BASE_URL/anime/ranking".toHttpUrl().newBuilder()
            .addQueryParameter("ranking_type", rankingType)
            .addQueryParameter("limit", safeLimit.toString())
            .addQueryParameter("offset", offset.toString())
            .addQueryParameter("fields", LIST_FIELDS)
        if (includeNsfw) {
            builder.addQueryParameter("nsfw", "true")
        }

        val root = executeJson(builder.build().toString())
            ?: return MalPagedResult(emptyList(), safePage, false, 0, succeeded = false)
        val parsed = parseListResponse(root, requestedPage = safePage, rankOffset = offset, pageSize = safeLimit)
        if (parsed.items.isNotEmpty()) {
            listCache[cacheKey] = now to parsed
        }
        return parsed
    }

    suspend fun fetchSeasonal(
        year: Int,
        season: String,
        sort: String = "anime_num_list_users",
        page: Int = 1,
        limit: Int = 25,
        includeNsfw: Boolean = true
    ): MalPagedResult {
        val safePage = page.coerceAtLeast(1)
        val safeLimit = limit.coerceIn(1, 100)
        val offset = (safePage - 1) * safeLimit
        val cleanSeason = season.trim().lowercase(Locale.US).ifBlank { currentSeasonInfo().second }
        val cacheKey = "season_${year}_${cleanSeason}_${sort}_${safePage}_${safeLimit}_$includeNsfw"
        val now = System.currentTimeMillis()
        listCache[cacheKey]?.let { (ts, cached) ->
            if (now - ts < LIST_CACHE_TTL_MS) return cached
        }

        val builder = "$BASE_URL/anime/season/$year/$cleanSeason".toHttpUrl().newBuilder()
            .addQueryParameter("sort", sort)
            .addQueryParameter("limit", safeLimit.toString())
            .addQueryParameter("offset", offset.toString())
            .addQueryParameter("fields", LIST_FIELDS)
        if (includeNsfw) {
            builder.addQueryParameter("nsfw", "true")
        }

        val root = executeJson(builder.build().toString())
            ?: return MalPagedResult(emptyList(), safePage, false, 0, succeeded = false)
        val parsed = parseListResponse(root, requestedPage = safePage, rankOffset = offset, pageSize = safeLimit)
        if (parsed.items.isNotEmpty()) {
            listCache[cacheKey] = now to parsed
        }
        return parsed
    }

    suspend fun fetchPersonalizedSuggestions(
        malAccessToken: String,
        page: Int = 1,
        limit: Int = 25,
        includeNsfw: Boolean = true
    ): MalPagedResult {
        val cleanToken = malAccessToken.trim().removePrefix("Bearer ").trim()
        if (cleanToken.isBlank()) {
            return MalPagedResult(emptyList(), page, false, 0, succeeded = true)
        }
        val safePage = page.coerceAtLeast(1)
        val safeLimit = limit.coerceIn(1, 100)
        val offset = (safePage - 1) * safeLimit
        val builder = "$BASE_URL/anime/suggestions".toHttpUrl().newBuilder()
            .addQueryParameter("limit", safeLimit.toString())
            .addQueryParameter("offset", offset.toString())
            .addQueryParameter("fields", LIST_FIELDS)
        if (includeNsfw) {
            builder.addQueryParameter("nsfw", "true")
        }
        val root = executeJson(builder.build().toString(), bearerToken = cleanToken)
            ?: return MalPagedResult(emptyList(), safePage, false, 0, succeeded = false)
        return parseListResponse(root, requestedPage = safePage, rankOffset = offset, pageSize = safeLimit)
    }

    suspend fun searchAnime(
        query: String? = null,
        categoryKey: String? = null,
        genre: String? = null,
        type: String? = null,
        status: String? = null,
        season: String? = null,
        yearFilter: String? = null,
        minScore: Double? = null,
        ageRating: String? = null,
        includeNsfw: Boolean = true,
        nsfwOnly: Boolean = false,
        sort: SortOption = SortOption.POPULARITY,
        malAccessToken: String = "",
        page: Int = 1,
        limit: Int = 25
    ): MalPagedResult {
        val safePage = page.coerceAtLeast(1)
        val safeLimit = limit.coerceIn(1, 50)
        val cleanQuery = query?.trim()?.takeIf { it.isNotEmpty() }
        val wantsNsfw = includeNsfw || nsfwOnly || ageRating.equals("Rx", ignoreCase = true) ||
            genre.equals("Hentai", ignoreCase = true) || genre.equals("Ecchi", ignoreCase = true)

        val hasLocalFilters = (!genre.isNullOrBlank() && !genre.equals("All", true)) ||
            (!type.isNullOrBlank() && !type.equals("All", true)) ||
            (!status.isNullOrBlank() && !status.equals("All", true)) ||
            (!season.isNullOrBlank() && !season.equals("All", true)) ||
            (!yearFilter.isNullOrBlank() && !yearFilter.equals("All", true)) ||
            (minScore != null && minScore > 0.0) ||
            (!ageRating.isNullOrBlank() && !ageRating.equals("All", true)) ||
            nsfwOnly ||
            !includeNsfw ||
            (cleanQuery != null && cleanQuery.length < 3)

        val fetchLimit = if (hasLocalFilters) 100 else safeLimit
        val fetchOffset = (safePage - 1) * fetchLimit

        // Direct MAL search endpoint accepts queries of length >= 3; ageRating / keywordless filters use Jikan v4
        val rawResult = when {
            (cleanQuery == null || cleanQuery.length < 3) && (
                (!ageRating.isNullOrBlank() && !ageRating.equals("All", true)) ||
                    (!genre.isNullOrBlank() && !genre.equals("All", true))
            ) -> {
                fetchJikanByRating(
                    query = cleanQuery,
                    ageRating = ageRating,
                    genre = genre,
                    type = type,
                    status = status,
                    minScore = minScore,
                    yearFilter = yearFilter,
                    page = safePage,
                    limit = safeLimit.coerceAtMost(25),
                    sort = sort
                )
            }
            cleanQuery != null && cleanQuery.length >= 3 -> {
                val builder = "$BASE_URL/anime".toHttpUrl().newBuilder()
                    .addQueryParameter("q", cleanQuery)
                    .addQueryParameter("limit", fetchLimit.toString())
                    .addQueryParameter("offset", fetchOffset.toString())
                    .addQueryParameter("fields", LIST_FIELDS)
                if (wantsNsfw) builder.addQueryParameter("nsfw", "true")
                val root = executeJson(builder.build().toString())
                    ?: return MalPagedResult(emptyList(), safePage, false, 0, succeeded = false)
                parseListResponse(root, requestedPage = safePage, rankOffset = fetchOffset, pageSize = fetchLimit)
            }
            categoryKey == "mal_suggestions" -> {
                fetchPersonalizedSuggestions(
                    malAccessToken = malAccessToken,
                    page = safePage,
                    limit = fetchLimit,
                    includeNsfw = wantsNsfw
                )
            }
            categoryKey?.startsWith("seasonal_") == true -> {
                val (targetYear, targetSeason) = parseSeasonalCategoryKey(categoryKey)
                val malSort = if (sort == SortOption.RATING) "anime_score" else "anime_num_list_users"
                fetchSeasonal(
                    year = targetYear,
                    season = targetSeason,
                    sort = malSort,
                    page = safePage,
                    limit = fetchLimit,
                    includeNsfw = wantsNsfw
                )
            }
            yearFilter?.toIntOrNull() != null && !season.isNullOrBlank() && !season.equals("All", true) -> {
                val malSort = if (sort == SortOption.RATING) "anime_score" else "anime_num_list_users"
                fetchSeasonal(
                    year = yearFilter.toInt(),
                    season = season.lowercase(Locale.US),
                    sort = malSort,
                    page = safePage,
                    limit = fetchLimit,
                    includeNsfw = wantsNsfw
                )
            }
            else -> {
                val rankingType = resolveRankingType(
                    categoryKey = categoryKey,
                    type = type,
                    status = status,
                    sort = sort
                )
                fetchRanking(
                    rankingType = rankingType,
                    page = safePage,
                    limit = fetchLimit,
                    includeNsfw = wantsNsfw
                )
            }
        }

        if (!rawResult.succeeded) return rawResult

        val filtered = rawResult.items.filter { item ->
            matchesFilters(
                item = item,
                query = if (cleanQuery != null && cleanQuery.length < 3) cleanQuery else null,
                genre = genre,
                type = type,
                status = status,
                season = season,
                yearFilter = yearFilter,
                minScore = minScore,
                ageRating = ageRating,
                includeNsfw = includeNsfw,
                nsfwOnly = nsfwOnly
            )
        }
        val sorted = sortItems(filtered, sort, hasQuery = cleanQuery != null)
        return MalPagedResult(
            items = sorted,
            currentPage = rawResult.currentPage,
            hasNextPage = rawResult.hasNextPage,
            totalItems = sorted.size,
            succeeded = true
        )
    }

    private fun mapJikanGenreId(genre: String?): Int? = when (genre?.trim()?.lowercase(Locale.US)) {
        "action" -> 1
        "adventure" -> 2
        "racing", "cars" -> 3
        "comedy" -> 4
        "avant garde", "dementia" -> 5
        "mythology", "demons" -> 6
        "mystery" -> 7
        "drama" -> 8
        "ecchi" -> 9
        "fantasy", "dark fantasy", "magic" -> 10
        "strategy game" -> 11
        "hentai" -> 12
        "historical" -> 13
        "horror" -> 14
        "kids" -> 15
        "martial arts" -> 17
        "mecha" -> 18
        "music" -> 19
        "parody" -> 20
        "samurai" -> 21
        "romance" -> 22
        "school" -> 23
        "sci-fi", "scifi" -> 24
        "shoujo" -> 25
        "girls love", "girls' love" -> 26
        "shounen" -> 27
        "boys love", "boys' love" -> 28
        "space" -> 29
        "sports" -> 30
        "super power" -> 31
        "vampire" -> 32
        "harem" -> 35
        "slice of life" -> 36
        "supernatural" -> 37
        "military" -> 38
        "detective", "police" -> 39
        "psychological" -> 40
        "suspense", "thriller" -> 41
        "seinen" -> 42
        "josei" -> 43
        "award winning" -> 46
        "gourmet" -> 47
        "workplace", "work life" -> 48
        "erotica" -> 49
        "adult cast" -> 50
        "anthropomorphic" -> 51
        "cgdct" -> 52
        "childcare" -> 53
        "combat sports" -> 54
        "delinquents" -> 55
        "educational" -> 56
        "gag humor" -> 57
        "gore" -> 58
        "high stakes game" -> 59
        "idols (female)", "idols" -> 60
        "idols (male)" -> 61
        "isekai" -> 62
        "iyashikei" -> 63
        "love polygon" -> 64
        "magical sex shift" -> 65
        "mahou shoujo" -> 66
        "medical" -> 67
        "organized crime" -> 68
        "otaku culture" -> 69
        "performing arts" -> 70
        "pets" -> 71
        "reincarnation" -> 72
        "reverse harem" -> 73
        "romantic subtext", "love status quo" -> 74
        "showbiz" -> 75
        "survival" -> 76
        "team sports" -> 77
        "time travel" -> 78
        "video game", "game" -> 79
        "visual arts" -> 80
        "crossdressing" -> 81
        "urban fantasy" -> 82
        "villainess" -> 83
        else -> null
    }

    suspend fun fetchJikanByRating(
        query: String? = null,
        ageRating: String? = null,
        genre: String? = null,
        type: String? = null,
        status: String? = null,
        minScore: Double? = null,
        yearFilter: String? = null,
        page: Int = 1,
        limit: Int = 25,
        sort: SortOption = SortOption.POPULARITY
    ): MalPagedResult = withContext(Dispatchers.IO) {
        val jikanRating = when (ageRating?.trim()?.uppercase(Locale.US)) {
            "G" -> "g"
            "PG" -> "pg"
            "PG-13", "PG13" -> "pg13"
            "R", "R-17+", "R17" -> "r17"
            "R+", "RPLUS" -> "r"
            "RX" -> "rx"
            else -> null
        }
        val jikanGenreId = mapJikanGenreId(genre)
        if (jikanRating == null && jikanGenreId == null) {
            return@withContext MalPagedResult(emptyList(), page, false, 0, succeeded = false)
        }
        val safePage = page.coerceAtLeast(1)
        val safeLimit = limit.coerceIn(1, 25)
        val orderBy = when (sort) {
            SortOption.RATING -> "score"
            SortOption.FAVORITES -> "favorites"
            SortOption.LATEST -> "start_date"
            SortOption.TITLE_AZ -> "title"
            else -> "members"
        }
        val sortDir = if (sort == SortOption.TITLE_AZ) "asc" else "desc"
        val urlBuilder = "https://api.jikan.moe/v4/anime".toHttpUrl().newBuilder()
            .addQueryParameter("page", safePage.toString())
            .addQueryParameter("limit", safeLimit.toString())
            .addQueryParameter("order_by", orderBy)
            .addQueryParameter("sort", sortDir)
        query?.trim()?.takeIf { it.isNotEmpty() }?.let { urlBuilder.addQueryParameter("q", it) }
        jikanRating?.let { urlBuilder.addQueryParameter("rating", it) }
        jikanGenreId?.let { urlBuilder.addQueryParameter("genres", it.toString()) }
        when (type?.trim()?.uppercase(Locale.US)) {
            "TV" -> urlBuilder.addQueryParameter("type", "tv")
            "MOVIE" -> urlBuilder.addQueryParameter("type", "movie")
            "OVA" -> urlBuilder.addQueryParameter("type", "ova")
            "SPECIAL" -> urlBuilder.addQueryParameter("type", "special")
            "ONA" -> urlBuilder.addQueryParameter("type", "ona")
            "TV SHORT", "TV_SHORT" -> urlBuilder.addQueryParameter("type", "tv")
        }
        when (status?.trim()?.uppercase(Locale.US)) {
            "ONGOING", "AIRING", "RELEASING" -> urlBuilder.addQueryParameter("status", "airing")
            "COMPLETED", "FINISHED" -> urlBuilder.addQueryParameter("status", "complete")
            "UPCOMING", "NOT YET AIRED" -> urlBuilder.addQueryParameter("status", "upcoming")
        }
        minScore?.takeIf { it > 0.0 }?.let {
            urlBuilder.addQueryParameter("min_score", String.format(Locale.US, "%.1f", it))
        }
        yearFilter?.trim()?.toIntOrNull()?.let { yr ->
            urlBuilder.addQueryParameter("start_date", "$yr-01-01")
            urlBuilder.addQueryParameter("end_date", "$yr-12-31")
        }
        val url = urlBuilder.build().toString()

        val callClient = client.newBuilder()
            .callTimeout(12, TimeUnit.SECONDS)
            .readTimeout(10, TimeUnit.SECONDS)
            .build()
        val req = Request.Builder()
            .url(url)
            .header("Accept", "application/json")
            .header("User-Agent", "AniLab/1.1.6 (Android)")
            .build()

        val root = runCatching {
            callClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                val body = resp.body?.string().orEmpty()
                if (body.isBlank()) null else JSONObject(body)
            }
        }.getOrNull() ?: return@withContext MalPagedResult(emptyList(), safePage, false, 0, succeeded = false)

        val data = root.optJSONArray("data") ?: JSONArray()
        val items = buildList {
            for (i in 0 until data.length()) {
                val obj = data.optJSONObject(i) ?: continue
                val malId = obj.optInt("mal_id", 0)
                if (malId <= 0) continue
                val mappedAniListId = AniListMapper.peekAniListIdByMalId(malId)
                val title = obj.optString("title_english").takeIf { it.isNotBlank() && it != "null" }
                    ?: obj.optString("title").takeIf { it.isNotBlank() && it != "null" }
                    ?: "MAL #$malId"
                val jpTitle = obj.optString("title_japanese").takeIf { it.isNotBlank() && it != "null" }.orEmpty()
                val images = obj.optJSONObject("images")?.optJSONObject("jpg")
                val poster = images?.optString("large_image_url")?.takeIf { it.startsWith("http") }
                    ?: images?.optString("image_url")?.takeIf { it.startsWith("http") }.orEmpty()
                val genres = buildList {
                    listOf("genres", "explicit_genres", "themes", "demographics").forEach { key ->
                        val arr = obj.optJSONArray(key)
                        if (arr != null) {
                            for (j in 0 until arr.length()) {
                                arr.optJSONObject(j)?.optString("name")?.takeIf { it.isNotBlank() }?.let(::add)
                            }
                        }
                    }
                }.distinct()
                val score = obj.optDouble("score", 0.0).let { if (it.isNaN() || it <= 0.0) 0.0 else it }
                val year = obj.optInt("year", 0).takeIf { it > 0 }
                    ?: obj.optJSONObject("aired")?.optJSONObject("prop")?.optJSONObject("from")?.optInt("year", 0)
                        ?.takeIf { it > 0 } ?: 0
                val episodes = obj.optInt("episodes", 0).coerceAtLeast(0)
                val rawRating = obj.optString("rating").takeIf { it.isNotBlank() && it != "null" }
                val normalizedAge = formatMalAgeRating(rawRating, genres)
                val isAdult = normalizedAge == "Rx" || genres.any { it.equals("Hentai", true) }
                add(
                    AnimeItem(
                        id = mappedAniListId ?: "mal_$malId",
                        title = title,
                        japaneseTitle = jpTitle,
                        synopsis = obj.optString("synopsis").takeIf { it.isNotBlank() && it != "null" }.orEmpty(),
                        posterKey = poster,
                        bannerKey = poster,
                        accentColor = "#D9232E",
                        rating = (score * 10.0).toInt() / 10.0,
                        year = year,
                        season = year.takeIf { it > 0 }?.toString().orEmpty(),
                        studio = obj.optJSONArray("studios")?.optJSONObject(0)?.optString("name").orEmpty(),
                        status = formatMalStatus(if (obj.optBoolean("airing", false)) "currently_airing" else obj.optString("status")),
                        type = formatMalMediaType(obj.optString("type")),
                        subEpisodes = episodes,
                        dubEpisodes = 0,
                        totalEpisodes = episodes,
                        durationMinutes = 24,
                        quality = "HD",
                        ageRating = normalizedAge,
                        trendingRank = (safePage - 1) * safeLimit + i + 1,
                        releaseDay = "",
                        releaseTime = "",
                        genres = genres,
                        malId = malId,
                        countryOfOrigin = "JP",
                        studios = emptyList(),
                        isAdult = isAdult
                    )
                )
            }
        }
        val hasNext = root.optJSONObject("pagination")?.optBoolean("has_next_page", false) == true
        MalPagedResult(
            items = items,
            currentPage = safePage,
            hasNextPage = hasNext,
            totalItems = items.size,
            succeeded = true
        )
    }

    suspend fun fetchQuickMeta(malId: Int): MalQuickMeta? {
        if (malId <= 0) return null
        val now = System.currentTimeMillis()
        quickMetaCache[malId]?.let { (ts, meta) ->
            if (now - ts < DETAIL_CACHE_TTL_MS) return meta
        }
        fullDetailCache[malId]?.let { (ts, cached) ->
            if (now - ts < DETAIL_CACHE_TTL_MS) {
                return MalQuickMeta(
                    malId = malId,
                    score = cached.detail.rating.takeIf { it > 0.0 },
                    ageRating = cached.detail.ageRating.takeIf { it.isNotBlank() },
                    totalEpisodes = cached.detail.totalEpisodes.takeIf { it > 0 },
                    year = cached.detail.year.takeIf { it > 0 },
                    synopsis = cached.detail.synopsis.takeIf { it.isNotBlank() }
                ).also { quickMetaCache[malId] = now to it }
            }
        }
        val url = "$BASE_URL/anime/$malId".toHttpUrl().newBuilder()
            .addQueryParameter("fields", "$LIST_FIELDS,average_episode_duration,studios")
            .addQueryParameter("nsfw", "true")
            .build()
            .toString()
        val root = executeJson(url) ?: return null
        val summary = parseAnimeNode(root) ?: return null
        return MalQuickMeta(
            malId = malId,
            score = summary.rating.takeIf { it > 0.0 },
            ageRating = summary.ageRating.takeIf { it.isNotBlank() },
            totalEpisodes = summary.totalEpisodes.takeIf { it > 0 },
            year = summary.year.takeIf { it > 0 },
            synopsis = summary.synopsis.takeIf { it.isNotBlank() }
        ).also { quickMetaCache[malId] = now to it }
    }

    fun peekFullDetailCache(malId: Int): MalFullDetailResult? =
        fullDetailCache[malId]?.takeIf { System.currentTimeMillis() - it.first < DETAIL_CACHE_TTL_MS }?.second

    suspend fun fetchFullAnimeDetail(
        malId: Int,
        fillerEpisodes: Set<Int> = emptySet(),
        forceRefresh: Boolean = false
    ): MalFullDetailResult? {
        if (malId <= 0) return null
        val now = System.currentTimeMillis()
        if (!forceRefresh) {
            fullDetailCache[malId]?.let { (ts, cached) ->
                if (now - ts < DETAIL_CACHE_TTL_MS) {
                    if (fillerEpisodes.isEmpty()) return cached
                    return cached.copy(
                        detail = cached.detail.copy(
                            episodes = cached.detail.episodes.map { ep ->
                                if (ep.number in fillerEpisodes) ep.copy(isFiller = true) else ep
                            }
                        )
                    )
                }
            }
        }

        val url = "$BASE_URL/anime/$malId".toHttpUrl().newBuilder()
            .addQueryParameter("fields", DETAIL_FIELDS)
            .addQueryParameter("nsfw", "true")
            .build()
            .toString()
        val root = executeJson(url) ?: return null
        val parsed = parseFullDetailJson(root, fillerEpisodes) ?: return null

        val finalRelated = if (parsed.related.isNotEmpty()) {
            parsed.related
        } else {
            val primaryGenre = parsed.detail.genres.firstOrNull()?.takeIf { it.length >= 3 }
            if (primaryGenre != null) {
                val fallbackUrl = "$BASE_URL/anime".toHttpUrl().newBuilder()
                    .addQueryParameter("q", primaryGenre)
                    .addQueryParameter("limit", "14")
                    .addQueryParameter("fields", LIST_FIELDS)
                    .addQueryParameter("nsfw", "true")
                    .build()
                    .toString()
                val fallbackRoot = executeJson(fallbackUrl)
                fallbackRoot?.let {
                    parseListResponse(it, requestedPage = 1, pageSize = 14).items
                        .filter { rel -> rel.id != parsed.detail.id && rel.malId != malId }
                        .distinctBy { rel -> rel.id }
                        .take(14)
                }.orEmpty()
            } else {
                emptyList()
            }
        }

        val finalResult = parsed.copy(related = finalRelated)
        quickMetaCache[malId] = now to MalQuickMeta(
            malId = malId,
            score = finalResult.detail.rating.takeIf { it > 0.0 },
            ageRating = finalResult.detail.ageRating.takeIf { it.isNotBlank() },
            totalEpisodes = finalResult.detail.totalEpisodes.takeIf { it > 0 },
            year = finalResult.detail.year.takeIf { it > 0 },
            synopsis = finalResult.detail.synopsis.takeIf { it.isNotBlank() }
        )
        fullDetailCache[malId] = now to finalResult
        return finalResult
    }

    internal fun parseListResponse(
        root: JSONObject,
        requestedPage: Int,
        rankOffset: Int = 0,
        pageSize: Int = 25
    ): MalPagedResult {
        val data = root.optJSONArray("data") ?: JSONArray()
        val list = buildList {
            for (i in 0 until data.length()) {
                val row = data.optJSONObject(i) ?: continue
                val node = row.optJSONObject("node") ?: row
                val rank = row.optJSONObject("ranking")?.optInt("rank", 0)?.takeIf { it > 0 }
                    ?: (rankOffset + i + 1)
                parseAnimeNode(node, trendingRank = rank)?.let(::add)
            }
        }
        val paging = root.optJSONObject("paging")
        val hasNext = paging?.optString("next")?.isNotBlank() == true || list.size >= pageSize
        return MalPagedResult(
            items = list,
            currentPage = requestedPage,
            hasNextPage = hasNext,
            totalItems = list.size,
            succeeded = true
        )
    }

    internal fun parseAnimeNode(node: JSONObject, trendingRank: Int = 0): AnimeItem? {
        val malId = node.optInt("id", 0)
        if (malId <= 0) return null

        val mappedAniListId = AniListMapper.peekAniListIdByMalId(malId)
        val effectiveId = mappedAniListId ?: "mal_$malId"

        val altTitles = node.optJSONObject("alternative_titles")
        val titleEn = altTitles?.optString("en")?.takeIf { it.isNotBlank() && it != "null" }
        val titleDefault = node.optString("title").takeIf { it.isNotBlank() && it != "null" }
        val titleJa = altTitles?.optString("ja")?.takeIf { it.isNotBlank() && it != "null" }
        val displayTitle = titleEn ?: titleDefault ?: titleJa ?: "MAL #$malId"

        val mainPic = node.optJSONObject("main_picture")
        val posterUrl = mainPic?.optString("large")?.takeIf { it.startsWith("http") }
            ?: mainPic?.optString("medium")?.takeIf { it.startsWith("http") }
            ?: ""

        val meanRaw = node.optDouble("mean", 0.0)
        val rating = if (meanRaw.isNaN() || meanRaw <= 0.0) 0.0 else (meanRaw * 10.0).toInt() / 10.0

        val genresArr = node.optJSONArray("genres")
        val genres = buildList {
            if (genresArr != null) {
                for (i in 0 until genresArr.length()) {
                    genresArr.optJSONObject(i)?.optString("name")
                        ?.takeIf { it.isNotBlank() }
                        ?.let(::add)
                }
            }
        }.distinct()

        val rawRating = node.optString("rating").takeIf { it.isNotBlank() && it != "null" }
        val rawNsfw = node.optString("nsfw").takeIf { it.isNotBlank() && it != "null" }
        val ageRating = formatMalAgeRating(rawRating, genres)
        val isAdult = ageRating == "Rx" ||
            rawNsfw.equals("black", ignoreCase = true) ||
            genres.any { it.equals("Hentai", ignoreCase = true) }

        val studiosArr = node.optJSONArray("studios")
        val studios = buildList {
            if (studiosArr != null) {
                for (i in 0 until studiosArr.length()) {
                    studiosArr.optJSONObject(i)?.optString("name")
                        ?.takeIf { it.isNotBlank() }
                        ?.let(::add)
                }
            }
        }

        val startSeason = node.optJSONObject("start_season")
        val year = startSeason?.optInt("year", 0)?.takeIf { it > 0 } ?: 0
        val seasonName = startSeason?.optString("season")?.takeIf { it.isNotBlank() && it != "null" }
            ?.replaceFirstChar { it.uppercase(Locale.US) }
            .orEmpty()
        val season = when {
            seasonName.isNotBlank() && year > 0 -> "$seasonName $year"
            seasonName.isNotBlank() -> seasonName
            year > 0 -> year.toString()
            else -> ""
        }

        val status = formatMalStatus(node.optString("status"))
        val mediaType = formatMalMediaType(node.optString("media_type"))
        val episodes = node.optInt("num_episodes", 0).coerceAtLeast(0)
        val avgDurSec = node.optInt("average_episode_duration", 0)
        val durMinutes = if (avgDurSec >= 60) (avgDurSec / 60).coerceAtLeast(1) else 24
        val synopsis = node.optString("synopsis").takeIf { it.isNotBlank() && it != "null" }.orEmpty()

        val item = AnimeItem(
            id = effectiveId,
            title = displayTitle,
            japaneseTitle = titleJa ?: titleDefault.orEmpty(),
            synopsis = synopsis,
            posterKey = posterUrl,
            bannerKey = posterUrl,
            accentColor = "#D9232E",
            rating = rating,
            year = year,
            season = season,
            studio = studios.firstOrNull().orEmpty(),
            status = status,
            type = mediaType,
            subEpisodes = episodes,
            dubEpisodes = 0,
            totalEpisodes = episodes,
            durationMinutes = durMinutes,
            quality = "HD",
            ageRating = ageRating,
            trendingRank = trendingRank,
            releaseDay = "",
            releaseTime = "",
            genres = genres,
            malId = malId,
            countryOfOrigin = "JP",
            studios = studios,
            isAdult = isAdult
        )
        AniListMapper.upgradeSummaryMetadata(item)
        return item
    }

    internal fun parseFullDetailJson(
        obj: JSONObject,
        fillerEpisodes: Set<Int>
    ): MalFullDetailResult? {
        val summary = parseAnimeNode(obj) ?: return null
        val epCount = summary.totalEpisodes.coerceAtLeast(0)
        val durSec = summary.durationMinutes.coerceAtLeast(1) * 60
        val episodeList = if (epCount > 0) {
            (1..epCount).map { num ->
                EpisodeItem(
                    number = num,
                    title = "Episode $num",
                    durationSeconds = durSec,
                    isFiller = num in fillerEpisodes,
                    releasedAt = ""
                )
            }
        } else {
            emptyList()
        }
        val detail = AnimeDetail(
            id = summary.id,
            title = summary.title,
            japaneseTitle = summary.japaneseTitle,
            synopsis = summary.synopsis.ifBlank { "No synopsis available." },
            posterKey = summary.posterKey,
            bannerKey = summary.bannerKey,
            accentColor = summary.accentColor,
            rating = summary.rating,
            year = summary.year,
            season = summary.season,
            studio = summary.studio,
            status = summary.status,
            type = summary.type,
            subEpisodes = epCount,
            dubEpisodes = 0,
            totalEpisodes = epCount,
            durationMinutes = summary.durationMinutes,
            quality = summary.quality,
            ageRating = summary.ageRating,
            trendingRank = summary.trendingRank,
            releaseDay = summary.releaseDay,
            releaseTime = summary.releaseTime,
            genres = summary.genres,
            episodes = episodeList,
            malId = summary.malId,
            countryOfOrigin = summary.countryOfOrigin,
            studios = summary.studios,
            isAdult = summary.isAdult
        )

        val seenIds = hashSetOf(summary.malId ?: 0)
        val relatedItems = mutableListOf<AnimeItem>()

        val recs = obj.optJSONArray("recommendations")
        if (recs != null) {
            for (i in 0 until recs.length()) {
                val recNode = recs.optJSONObject(i)?.optJSONObject("node") ?: continue
                val rel = parseAnimeNode(recNode) ?: continue
                if (rel.malId != null && seenIds.add(rel.malId)) {
                    relatedItems += rel
                }
            }
        }
        val rels = obj.optJSONArray("related_anime")
        if (rels != null) {
            for (i in 0 until rels.length()) {
                val relNode = rels.optJSONObject(i)?.optJSONObject("node") ?: continue
                val rel = parseAnimeNode(relNode) ?: continue
                if (rel.malId != null && seenIds.add(rel.malId)) {
                    relatedItems += rel
                }
            }
        }

        return MalFullDetailResult(
            detail = detail,
            related = relatedItems.take(18)
        )
    }

    private suspend fun executeJson(url: String, bearerToken: String? = null): JSONObject? = withContext(Dispatchers.IO) {
        val callClient = client.newBuilder()
            .callTimeout(12, TimeUnit.SECONDS)
            .readTimeout(10, TimeUnit.SECONDS)
            .build()
        for (attempt in 0..1) {
            val reqBuilder = Request.Builder()
                .url(url)
                .header("Accept", "application/json")
                .header("X-MAL-CLIENT-ID", ANDROID_MAL_CLIENT_ID)
                .header("User-Agent", "AniLab/1.1.6 (Android)")
            val cleanToken = bearerToken?.trim()?.removePrefix("Bearer ")?.trim()
            if (!cleanToken.isNullOrBlank()) {
                reqBuilder.header("Authorization", "Bearer $cleanToken")
            }

            var retryWaitMs = 0L
            val parsed = try {
                callClient.newCall(reqBuilder.build()).execute().use { resp ->
                    when {
                        (resp.code == 429 || resp.code in 500..599) && attempt == 0 -> {
                            retryWaitMs = 700L
                            null
                        }
                        !resp.isSuccessful -> return@withContext null
                        else -> {
                            val body = resp.body?.string().orEmpty()
                            if (body.isBlank()) return@withContext null
                            JSONObject(body)
                        }
                    }
                }
            } catch (_: Exception) {
                if (attempt == 0) {
                    retryWaitMs = 500L
                    null
                } else {
                    return@withContext null
                }
            }

            if (parsed != null) return@withContext parsed
            if (retryWaitMs > 0L) delay(retryWaitMs) else return@withContext null
        }
        null
    }

    private fun resolveRankingType(
        categoryKey: String?,
        type: String?,
        status: String?,
        sort: SortOption
    ): String {
        when (categoryKey?.trim()?.lowercase(Locale.US)) {
            "top_tv", "tv_series", "tv" -> return "tv"
            "latest", "airing", "new_releases" -> return "airing"
            "most_favorite", "favorite", "trending" -> return "favorite"
            "top_hits", "bypopularity" -> return "bypopularity"
            "top_all_time", "all", "top_100_mal" -> return "all"
            "top_upcoming", "upcoming", "top_airing_upcoming" -> return "upcoming"
            "movies", "movie" -> return "movie"
            "top_ova", "ova" -> return "ova"
            "top_specials", "special" -> return "special"
        }
        when (type?.trim()?.uppercase(Locale.US)) {
            "MOVIE" -> return "movie"
            "OVA" -> return "ova"
            "SPECIAL" -> return "special"
            "TV" -> if (status.isNullOrBlank() || status.equals("All", true)) return "tv"
        }
        when (status?.trim()?.uppercase(Locale.US)) {
            "ONGOING", "AIRING", "RELEASING" -> return "airing"
            "UPCOMING" -> return "upcoming"
        }
        return when (sort) {
            SortOption.RATING -> "all"
            SortOption.FAVORITES -> "favorite"
            SortOption.LATEST -> "airing"
            else -> "bypopularity"
        }
    }

    private fun parseSeasonalCategoryKey(categoryKey: String): Pair<Int, String> {
        val match = Regex("""seasonal_(\d{4})_(winter|spring|summer|fall)""", RegexOption.IGNORE_CASE)
            .find(categoryKey)
        if (match != null) {
            val yr = match.groupValues[1].toIntOrNull() ?: currentSeasonInfo().first
            val sn = match.groupValues[2].lowercase(Locale.US)
            return yr to sn
        }
        return currentSeasonInfo()
    }

    private fun matchesFilters(
        item: AnimeItem,
        query: String?,
        genre: String?,
        type: String?,
        status: String?,
        season: String?,
        yearFilter: String?,
        minScore: Double?,
        ageRating: String?,
        includeNsfw: Boolean,
        nsfwOnly: Boolean
    ): Boolean {
        if (!query.isNullOrBlank()) {
            val hit = item.title.contains(query, ignoreCase = true) ||
                item.japaneseTitle.contains(query, ignoreCase = true)
            if (!hit) return false
        }
        if (!genre.isNullOrBlank() && !genre.equals("All", true)) {
            val targetNorm = genre.trim().replace("'", "").lowercase(Locale.US)
            val gMatch = item.genres.any { raw ->
                val gNorm = raw.trim().replace("'", "").lowercase(Locale.US)
                gNorm == targetNorm ||
                    (targetNorm == "thriller" && gNorm == "suspense") ||
                    (targetNorm == "suspense" && gNorm == "thriller") ||
                    (targetNorm == "dark fantasy" && gNorm == "fantasy")
            }
            if (!gMatch) return false
        }
        if (!type.isNullOrBlank() && !type.equals("All", true)) {
            if (!item.type.equals(type, ignoreCase = true)) return false
        }
        if (!status.isNullOrBlank() && !status.equals("All", true)) {
            if (!item.status.equals(status, ignoreCase = true)) return false
        }
        if (!season.isNullOrBlank() && !season.equals("All", true)) {
            if (!item.season.contains(season, ignoreCase = true)) return false
        }
        if (!yearFilter.isNullOrBlank() && !yearFilter.equals("All", true)) {
            val y = item.year
            val ok = when (yearFilter) {
                "2010s" -> y in 2010..2019
                "2000s" -> y in 2000..2009
                "Classic" -> y in 1..1999
                else -> yearFilter.toIntOrNull()?.let { it == y } ?: true
            }
            if (!ok) return false
        }
        if (minScore != null && minScore > 0.0) {
            if (item.rating < minScore) return false
        }
        if (!ageRating.isNullOrBlank() && !ageRating.equals("All", true)) {
            val normItem = item.ageRating.uppercase(Locale.US)
            val normTarget = ageRating.trim().uppercase(Locale.US)
            val ageOk = when (normTarget) {
                "R", "R-17+" -> normItem == "R" || normItem == "R-17+"
                else -> normItem == normTarget
            }
            if (!ageOk) return false
        }
        if (nsfwOnly && !item.isAdult && item.ageRating != "Rx") return false
        if (!includeNsfw && (item.isAdult || item.ageRating == "Rx")) return false
        return true
    }

    private fun sortItems(items: List<AnimeItem>, sort: SortOption, hasQuery: Boolean): List<AnimeItem> {
        if (hasQuery && sort == SortOption.POPULARITY) return items
        return when (sort) {
            SortOption.RATING -> items.sortedByDescending { it.rating }
            SortOption.TITLE_AZ -> items.sortedBy { it.title.lowercase(Locale.US) }
            SortOption.LATEST -> items.sortedWith(compareByDescending<AnimeItem> { it.year }.thenBy { it.trendingRank })
            else -> items
        }
    }

    companion object {
        const val BASE_URL = "https://api.myanimelist.net/v2"
        const val ANDROID_MAL_CLIENT_ID = "1a1ee6a4bc7d71346357cf22bcd660b1"
        private const val LIST_CACHE_TTL_MS = 10L * 60 * 1000L
        private const val DETAIL_CACHE_TTL_MS = 6L * 60 * 60 * 1000L

        private const val LIST_FIELDS =
            "id,title,alternative_titles,main_picture,rating,mean,num_episodes,media_type,genres,status,start_season,nsfw,synopsis"

        private const val DETAIL_FIELDS =
            "id,title,alternative_titles,main_picture,synopsis,mean,rank,media_type,status,genres,num_episodes,rating,studios,average_episode_duration,start_season,nsfw,related_anime{id,title,alternative_titles,main_picture,rating,mean,num_episodes,media_type,genres,status},recommendations{id,title,alternative_titles,main_picture,rating,mean,num_episodes,media_type,genres,status}"

        fun currentSeasonInfo(nowMillis: Long = System.currentTimeMillis()): Pair<Int, String> {
            val cal = Calendar.getInstance().apply { timeInMillis = nowMillis }
            val month = cal.get(Calendar.MONTH) + 1
            val year = cal.get(Calendar.YEAR)
            val season = when (month) {
                in 1..3 -> "winter"
                in 4..6 -> "spring"
                in 7..9 -> "summer"
                else -> "fall"
            }
            return year to season
        }

        fun formatMalAgeRating(raw: String?, genres: List<String> = emptyList()): String {
            val lower = raw.orEmpty().trim().lowercase(Locale.US)
            return when {
                lower == "g" || lower.startsWith("g ") || lower.contains("all ages") -> "G"
                lower == "pg" || lower.startsWith("pg ") || lower.contains("children") -> "PG"
                lower == "pg_13" || lower == "pg-13" || lower == "pg13" || lower.contains("teens 13") -> "PG-13"
                lower == "r" || lower == "r17" || lower.startsWith("r - 17") || lower.startsWith("r-17") -> "R"
                lower == "r+" || lower.contains("mild nudity") -> "R+"
                lower == "rx" || lower.contains("hentai") -> "Rx"
                genres.any { it.equals("Hentai", ignoreCase = true) || it.equals("Erotica", ignoreCase = true) } -> "Rx"
                genres.any { it.equals("Ecchi", ignoreCase = true) } -> "R+"
                else -> "PG-13"
            }
        }

        fun formatMalStatus(raw: String?): String = when (raw?.trim()?.lowercase(Locale.US)) {
            "currently_airing" -> "Ongoing"
            "not_yet_aired" -> "Upcoming"
            "finished_airing" -> "Completed"
            else -> "Completed"
        }

        fun formatMalMediaType(raw: String?): String = when (raw?.trim()?.lowercase(Locale.US)) {
            "tv", "tv_special" -> "TV"
            "movie" -> "Movie"
            "ova" -> "OVA"
            "ona" -> "ONA"
            "special" -> "Special"
            "music" -> "Music"
            else -> "TV"
        }
    }
}
