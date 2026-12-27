package com.example.data.remote.anilist

import com.example.data.model.AnimeDetail
import com.example.data.model.AnimeItem
import com.example.data.model.EpisodeItem
import com.example.data.remote.NetworkTimeZoneResolver
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

data class AniListRichMedia(
    val item: AnimeItem,
    val allTitles: List<String>,
    val synopsis: String,
    val tags: List<String>,
    val recommendations: List<AnimeItem>,
    val relations: List<AnimeItem>,
    val streamingEpisodes: List<EpisodeItem>,
    val nextAiringEpisode: Int?,
    val nextAiringAtSec: Long?
)

object AniListMapper {
    private val malIdCache = ConcurrentHashMap<String, Int>()
    private val malToAniListCache = ConcurrentHashMap<Int, String>()
    private val richMediaCache = ConcurrentHashMap<String, AniListRichMedia>()
    private val summaryCache = ConcurrentHashMap<String, AnimeItem>()
    private val ageRatingByAnimeId = ConcurrentHashMap<String, String>()
    private val ageRatingByMalId = ConcurrentHashMap<Int, String>()

    private val HTML_TAG_REGEX = Regex("<[^>]*>")
    private val MULTI_BLANK_LINE_REGEX = Regex("\\n{3,}")

    val OFFICIAL_ANILIST_GENRES = listOf(
        "Action",
        "Adventure",
        "Comedy",
        "Drama",
        "Ecchi",
        "Fantasy",
        "Hentai",
        "Horror",
        "Mahou Shoujo",
        "Mecha",
        "Music",
        "Mystery",
        "Psychological",
        "Romance",
        "Sci-Fi",
        "Slice of Life",
        "Sports",
        "Supernatural",
        "Thriller"
    )

    val EXTRA_TAG_GENRES = listOf(
        "Boys Love",
        "Girls Love"
    )

    val DEFAULT_ANILIST_GENRES = (OFFICIAL_ANILIST_GENRES + EXTRA_TAG_GENRES).sorted()

    fun normalizeGenreDisplay(raw: String): String {
        val trimmed = raw.trim().replace(Regex("\\s+"), " ")
        return when (trimmed.replace("'", "").lowercase(Locale.US)) {
            "boys love" -> "Boys Love"
            "girls love" -> "Girls Love"
            else -> trimmed
        }
    }

    fun dedupeGenres(genres: Iterable<String>): List<String> {
        return genres
            .map { normalizeGenreDisplay(it) }
            .filter { it.isNotBlank() && !it.equals("All", ignoreCase = true) }
            .distinctBy { it.replace("'", "").replace("-", " ").replace(Regex("\\s+"), " ").lowercase(Locale.US) }
            .sortedBy { it.lowercase(Locale.US) }
    }

    fun cacheMalId(animeId: String, malId: Int?) {
        if (malId != null && malId > 0) {
            malIdCache[animeId] = malId
            if (!animeId.startsWith("mal_")) {
                malToAniListCache[malId] = animeId
            }
        }
    }

    fun getCachedMalId(animeId: String): Int? = malIdCache[animeId]

    fun peekMalId(animeId: String): Int? = getCachedMalId(animeId)

    fun peekAniListIdByMalId(malId: Int): String? = malToAniListCache[malId]

    fun getCachedSummary(animeId: String): AnimeItem? = summaryCache[animeId]

    fun peekSummary(animeId: String): AnimeItem? = getCachedSummary(animeId)

    fun cacheSummaryIfAbsent(item: AnimeItem) {
        rememberAgeRating(item.id, item.malId, item.ageRating, item.isAdult, item.genres)
        summaryCache.putIfAbsent(item.id, item)
        val malId = item.malId
        if (malId != null && malId > 0) {
            malIdCache.putIfAbsent(item.id, malId)
            if (!item.id.startsWith("mal_")) {
                malToAniListCache.putIfAbsent(malId, item.id)
            }
        }
    }

    fun upgradeSummaryMetadata(item: AnimeItem) {
        rememberAgeRating(item.id, item.malId, item.ageRating, item.isAdult, item.genres)
        val keys = buildList {
            add(item.id)
            item.malId?.let { malId ->
                malToAniListCache[malId]?.let(::add)
                add("mal_$malId")
            }
        }.distinct()
        keys.forEach { key ->
            val prev = summaryCache[key]
            if (prev == null) {
                summaryCache[key] = item.copy(id = key)
            } else {
                val mergedAdult = prev.isAdult || item.isAdult || item.ageRating == "Rx" || prev.ageRating == "Rx"
                val mergedAge = resolvePreferredAgeRating(
                    candidate = item.ageRating,
                    previous = prev.ageRating,
                    isAdult = mergedAdult,
                    genres = (prev.genres + item.genres).distinct()
                )
                summaryCache[key] = prev.copy(
                    malId = prev.malId ?: item.malId,
                    rating = item.rating.takeIf { it > 0.0 } ?: prev.rating,
                    ageRating = mergedAge,
                    isAdult = mergedAdult || mergedAge == "Rx",
                    posterKey = prev.posterKey.ifBlank { item.posterKey },
                    bannerKey = prev.bannerKey.ifBlank { item.bannerKey },
                    synopsis = prev.synopsis.ifBlank { item.synopsis }
                )
            }
        }
        cacheMalId(item.id, item.malId)
    }

    fun updateSummary(item: AnimeItem) {
        val mergedAdult = item.isAdult || item.ageRating == "Rx" ||
            item.genres.any { it.equals("Hentai", ignoreCase = true) }
        val prevSummary = summaryCache[item.id]
        val prevAge = peekPreferredAgeRating(item.id, item.malId)
        val resolvedAge = resolvePreferredAgeRating(
            candidate = item.ageRating,
            previous = prevAge,
            isAdult = mergedAdult,
            genres = item.genres
        )
        // Keep shared summary art as AniList/MAL so Home & Continue Watching never flip to ani.zip art.
        val safePoster = if (prevSummary != null &&
            prevSummary.posterKey.isNotBlank() &&
            com.example.ui.components.PosterResolver.isAniZipArtworkUrl(item.posterKey) &&
            !com.example.ui.components.PosterResolver.isAniZipArtworkUrl(prevSummary.posterKey)
        ) {
            prevSummary.posterKey
        } else {
            item.posterKey
        }
        val safeBanner = if (prevSummary != null &&
            prevSummary.bannerKey.isNotBlank() &&
            com.example.ui.components.PosterResolver.isAniZipArtworkUrl(item.bannerKey) &&
            !com.example.ui.components.PosterResolver.isAniZipArtworkUrl(prevSummary.bannerKey)
        ) {
            prevSummary.bannerKey
        } else {
            item.bannerKey
        }
        val normalized = item.copy(
            posterKey = safePoster,
            bannerKey = safeBanner,
            ageRating = resolvedAge,
            isAdult = mergedAdult || resolvedAge == "Rx"
        )
        rememberAgeRating(normalized.id, normalized.malId, normalized.ageRating, normalized.isAdult, normalized.genres)
        summaryCache[normalized.id] = normalized
        cacheMalId(normalized.id, normalized.malId)
    }

    fun peekPreferredAgeRating(animeId: String, malId: Int? = null): String? {
        ageRatingByAnimeId[animeId]?.let { return it }
        summaryCache[animeId]?.ageRating?.takeIf { it.isNotBlank() && it != "PG-13" }?.let { return it }
        val resolvedMal = malId ?: malIdCache[animeId]
        if (resolvedMal != null && resolvedMal > 0) {
            ageRatingByMalId[resolvedMal]?.let { return it }
            summaryCache["mal_$resolvedMal"]?.ageRating?.takeIf { it.isNotBlank() && it != "PG-13" }?.let { return it }
            malToAniListCache[resolvedMal]?.let { alId ->
                ageRatingByAnimeId[alId]?.let { return it }
                summaryCache[alId]?.ageRating?.takeIf { it.isNotBlank() && it != "PG-13" }?.let { return it }
            }
        }
        return null
    }

    private fun rememberAgeRating(
        animeId: String,
        malId: Int?,
        ageRating: String?,
        isAdult: Boolean,
        genres: List<String>
    ) {
        val effective = when {
            isAdult || genres.any { it.equals("Hentai", ignoreCase = true) } -> "Rx"
            !ageRating.isNullOrBlank() && ageRating != "PG-13" -> ageRating
            else -> null
        } ?: return
        val existing = ageRatingByAnimeId[animeId]
        if (existing != "Rx" || effective == "Rx") {
            ageRatingByAnimeId[animeId] = effective
        }
        if (malId != null && malId > 0) {
            val existingMal = ageRatingByMalId[malId]
            if (existingMal != "Rx" || effective == "Rx") {
                ageRatingByMalId[malId] = effective
            }
        }
    }

    fun resolvePreferredAgeRating(
        candidate: String?,
        previous: String?,
        isAdult: Boolean,
        genres: List<String> = emptyList()
    ): String {
        val cleanCand = candidate?.trim().orEmpty()
        val cleanPrev = previous?.trim().orEmpty()
        val hasHentai = isAdult ||
            cleanCand.equals("Rx", ignoreCase = true) ||
            cleanPrev.equals("Rx", ignoreCase = true) ||
            genres.any { it.equals("Hentai", ignoreCase = true) }
        return when {
            hasHentai -> "Rx"
            cleanCand.isNotBlank() && cleanCand != "PG-13" -> cleanCand
            cleanPrev.isNotBlank() && cleanPrev != "PG-13" -> cleanPrev
            cleanCand.isNotBlank() -> cleanCand
            cleanPrev.isNotBlank() -> cleanPrev
            else -> "PG-13"
        }
    }

    fun getCachedRichMedia(animeId: String): AniListRichMedia? = richMediaCache[animeId]

    fun parseMediaSummary(obj: JSONObject, trendingRank: Int = 0): AnimeItem {
        val idInt = obj.optInt("id", 0)
        val id = idInt.toString()
        val malId = obj.optInt("idMal", 0).takeIf { it > 0 }
        cacheMalId(id, malId)

        val titleObj = obj.optJSONObject("title")
        val english = titleObj?.optString("english")?.takeIf { it.isNotBlank() && it != "null" }
        val userPreferred = titleObj?.optString("userPreferred")?.takeIf { it.isNotBlank() && it != "null" }
        val romaji = titleObj?.optString("romaji")?.takeIf { it.isNotBlank() && it != "null" }
        val nativeTitle = titleObj?.optString("native")?.takeIf { it.isNotBlank() && it != "null" }
        val displayTitle = english ?: userPreferred ?: romaji ?: nativeTitle ?: "Anime #$id"

        val coverObj = obj.optJSONObject("coverImage")
        val posterUrl = coverObj?.optString("extraLarge")?.takeIf { it.isNotBlank() && it != "null" }
            ?: coverObj?.optString("large")?.takeIf { it.isNotBlank() && it != "null" }
            ?: ""
        val bannerUrl = obj.optString("bannerImage").takeIf { it.isNotBlank() && it != "null" }
            ?: posterUrl.ifBlank { null }
            ?: obj.optJSONObject("trailer")?.optString("thumbnail")?.takeIf { it.isNotBlank() && it != "null" }
            ?: ""
        val accentHex = coverObj?.optString("color")
            ?.takeIf { it.startsWith("#") && (it.length == 7 || it.length == 9) }
            ?: "#D9232E"

        val scoreRaw = obj.optInt("averageScore", 0)
        val rating = if (scoreRaw > 0) ((scoreRaw / 10.0) * 10.0).toInt() / 10.0 else 0.0

        val startYear = obj.optJSONObject("startDate")?.optInt("year", 0)?.takeIf { it > 0 }
        val year = obj.optInt("seasonYear", 0).takeIf { it > 0 } ?: startYear ?: 0
        val season = formatSeason(obj.optString("season"), year)
        val format = formatMediaType(obj.optString("format"))
        val status = formatMediaStatus(obj.optString("status"))
        val totalEpisodes = obj.optInt("episodes", 0).coerceAtLeast(0)
        val nextAiringObj = obj.optJSONObject("nextAiringEpisode")
        val nextEp = nextAiringObj?.optInt("episode", 0)?.takeIf { it > 0 }
        val nextAiringAt = nextAiringObj?.optLong("airingAt", 0L)?.takeIf { it > 0L }

        val releasedCount = when {
            nextEp != null && nextEp > 1 -> nextEp - 1
            totalEpisodes > 0 && status == "Completed" -> totalEpisodes
            totalEpisodes > 0 -> totalEpisodes
            else -> 0
        }

        val (releaseDay, releaseTime) = formatAiringDayAndTime(nextAiringAt)
        val studioNodes = obj.optJSONObject("studios")?.optJSONArray("nodes")
        val studiosList = mutableListOf<String>()
        if (studioNodes != null) {
            for (i in 0 until studioNodes.length()) {
                val node = studioNodes.optJSONObject(i) ?: continue
                val name = node.optString("name").takeIf { it.isNotBlank() } ?: continue
                if (node.optBoolean("isAnimationStudio", true)) {
                    studiosList.add(0, name)
                } else {
                    studiosList.add(name)
                }
            }
        }
        val primaryStudio = studiosList.firstOrNull() ?: ""
        val genresArr = obj.optJSONArray("genres")
        val genres = buildList {
            if (genresArr != null) {
                for (i in 0 until genresArr.length()) {
                    val g = genresArr.optString(i).takeIf { it.isNotBlank() } ?: continue
                    add(g)
                }
            }
        }
        val duration = obj.optInt("duration", 24).takeIf { it > 0 } ?: 24
        val previous = summaryCache[id]
        val previousAge = peekPreferredAgeRating(id, malId)
        val isAdult = obj.optBoolean("isAdult", false) ||
            genres.any { it.equals("Hentai", ignoreCase = true) } ||
            previous?.isAdult == true ||
            previousAge == "Rx"
        val resolvedAgeRating = resolvePreferredAgeRating(
            candidate = if (isAdult) "Rx" else null,
            previous = previousAge,
            isAdult = isAdult,
            genres = genres
        )
        val resolvedScore = if (rating > 0.0) rating else (previous?.rating ?: 0.0)
        val country = obj.optString("countryOfOrigin").takeIf { it.isNotBlank() && it != "null" }
        val synopsis = cleanDescription(obj.optString("description"))

        val item = AnimeItem(
            id = id,
            title = displayTitle,
            japaneseTitle = nativeTitle ?: romaji.orEmpty(),
            synopsis = synopsis,
            posterKey = posterUrl,
            bannerKey = bannerUrl,
            accentColor = accentHex,
            rating = resolvedScore,
            year = year,
            season = season,
            studio = primaryStudio,
            status = status,
            type = format,
            subEpisodes = releasedCount,
            dubEpisodes = 0,
            totalEpisodes = maxOf(totalEpisodes, releasedCount),
            durationMinutes = duration,
            quality = "HD",
            ageRating = resolvedAgeRating,
            trendingRank = trendingRank,
            releaseDay = releaseDay,
            releaseTime = releaseTime,
            genres = genres,
            malId = malId,
            countryOfOrigin = country,
            studios = studiosList.distinct(),
            isAdult = isAdult || resolvedAgeRating == "Rx"
        )
        rememberAgeRating(id, malId, item.ageRating, item.isAdult, item.genres)
        summaryCache[id] = item
        return item
    }

    fun parseFullDetail(
        obj: JSONObject,
        aniZip: AniZipMappingsResult,
        fillerEpisodes: Set<Int>
    ): AniListRichMedia {
        val summary = parseMediaSummary(obj)
        val effectiveMalId = summary.malId ?: aniZip.malId
        val updatedSummary = summary.copy(
            malId = effectiveMalId,
            posterKey = aniZip.posterUrl?.takeIf { it.isNotBlank() } ?: summary.posterKey,
            bannerKey = aniZip.fanartUrl?.takeIf { it.isNotBlank() }
                ?: aniZip.bannerUrl?.takeIf { it.isNotBlank() }
                ?: summary.bannerKey
        )
        cacheMalId(updatedSummary.id, effectiveMalId)
        summaryCache[updatedSummary.id] = summary.copy(malId = effectiveMalId)

        val titleObj = obj.optJSONObject("title")
        val synonymsArr = obj.optJSONArray("synonyms")
        val allTitles = buildList {
            titleObj?.optString("english")?.takeIf { it.isNotBlank() && it != "null" }?.let(::add)
            titleObj?.optString("romaji")?.takeIf { it.isNotBlank() && it != "null" }?.let(::add)
            titleObj?.optString("userPreferred")?.takeIf { it.isNotBlank() && it != "null" }?.let(::add)
            titleObj?.optString("native")?.takeIf { it.isNotBlank() && it != "null" }?.let(::add)
            if (synonymsArr != null) {
                for (i in 0 until synonymsArr.length()) {
                    synonymsArr.optString(i).takeIf { it.isNotBlank() && it != "null" }?.let(::add)
                }
            }
        }.distinct()

        val tagsArr = obj.optJSONArray("tags")
        val tags = buildList {
            if (tagsArr != null) {
                for (i in 0 until tagsArr.length()) {
                    val t = tagsArr.optJSONObject(i) ?: continue
                    if (t.optBoolean("isMediaSpoiler", false) || t.optBoolean("isGeneralSpoiler", false)) continue
                    val name = t.optString("name").takeIf { it.isNotBlank() } ?: continue
                    add(name)
                }
            }
        }.take(10)

        val nextAiringObj = obj.optJSONObject("nextAiringEpisode")
        val nextEp = nextAiringObj?.optInt("episode", 0)?.takeIf { it > 0 }
        val nextAtSec = nextAiringObj?.optLong("airingAt", 0L)?.takeIf { it > 0L }

        val relations = mutableListOf<AnimeItem>()
        val relEdges = obj.optJSONObject("relations")?.optJSONArray("edges")
        if (relEdges != null) {
            for (i in 0 until relEdges.length()) {
                val edge = relEdges.optJSONObject(i) ?: continue
                val node = edge.optJSONObject("node") ?: continue
                val type = node.optString("type")
                if (type.isNotBlank() && !type.equals("ANIME", ignoreCase = true)) continue
                val format = node.optString("format")
                if (isNonAnimeFormat(format)) continue
                relations.add(parseMediaSummary(node))
            }
        }

        val recommendations = mutableListOf<AnimeItem>()
        val recNodes = obj.optJSONObject("recommendations")?.optJSONArray("nodes")
        if (recNodes != null) {
            for (i in 0 until recNodes.length()) {
                val recNode = recNodes.optJSONObject(i) ?: continue
                val mediaRec = recNode.optJSONObject("mediaRecommendation") ?: continue
                val type = mediaRec.optString("type")
                if (type.isNotBlank() && !type.equals("ANIME", ignoreCase = true)) continue
                val format = mediaRec.optString("format")
                if (isNonAnimeFormat(format)) continue
                recommendations.add(parseMediaSummary(mediaRec))
            }
        }

        val streamingEpsArr = obj.optJSONArray("streamingEpisodes")
        val streamingEpisodeTitles = mutableMapOf<Int, String>()
        if (streamingEpsArr != null) {
            for (i in 0 until streamingEpsArr.length()) {
                val se = streamingEpsArr.optJSONObject(i) ?: continue
                val rawTitle = se.optString("title").takeIf { it.isNotBlank() } ?: continue
                val epMatch = Regex("""Episode\s+(\d+)\s*[-:]?\s*(.*)""", RegexOption.IGNORE_CASE).find(rawTitle)
                if (epMatch != null) {
                    val epNum = epMatch.groupValues[1].toIntOrNull()
                    val clean = epMatch.groupValues[2].trim()
                    if (epNum != null && clean.isNotBlank()) {
                        streamingEpisodeTitles[epNum] = clean
                    }
                }
            }
        }

        val maxStreamingEp = streamingEpisodeTitles.keys.filter { it > 0 }.maxOrNull() ?: 0
        val rawMaxAniZipEp = aniZip.episodes.keys.filter { it > 0 }.maxOrNull() ?: 0
        val declaredTotal = updatedSummary.totalEpisodes.coerceAtLeast(0)
        // Guard against ani.zip TVDB mappings merging all seasons into one season (e.g., Re:Zero S1 showing 66 instead of 25).
        val safeAniZipEp = if (declaredTotal > 0 && rawMaxAniZipEp > declaredTotal) {
            declaredTotal
        } else {
            rawMaxAniZipEp
        }
        val availableCount = when {
            updatedSummary.status == "Upcoming" -> 0
            updatedSummary.status == "Completed" && declaredTotal > 0 ->
                declaredTotal
            nextEp != null && nextEp > 1 -> {
                val aired = nextEp - 1
                val base = maxOf(aired, maxStreamingEp, safeAniZipEp)
                if (declaredTotal > 0) base.coerceAtMost(declaredTotal) else base
            }
            nextEp == 1 -> maxOf(maxStreamingEp, safeAniZipEp)
            declaredTotal > 0 ->
                declaredTotal
            else -> maxOf(maxStreamingEp, safeAniZipEp)
        }.coerceAtLeast(0)

        val defaultDurSec = (updatedSummary.durationMinutes.coerceAtLeast(1)) * 60
        val episodeList = if (availableCount > 0) {
            (1..availableCount).map { num ->
                val zipMeta = aniZip.episodes[num]
                val epTitle = zipMeta?.title?.takeIf { it.isNotBlank() }
                    ?: streamingEpisodeTitles[num]
                    ?: "Episode $num"
                val durSec = (zipMeta?.runtimeMinutes?.times(60)) ?: defaultDurSec
                EpisodeItem(
                    number = num,
                    title = epTitle,
                    durationSeconds = durSec,
                    isFiller = num in fillerEpisodes,
                    releasedAt = zipMeta?.airDate.orEmpty()
                )
            }
        } else {
            emptyList()
        }

        val rich = AniListRichMedia(
            item = updatedSummary.copy(
                subEpisodes = availableCount,
                totalEpisodes = maxOf(updatedSummary.totalEpisodes, availableCount)
            ),
            allTitles = allTitles,
            synopsis = updatedSummary.synopsis.ifBlank { "No synopsis available yet." },
            tags = tags,
            recommendations = recommendations.distinctBy { it.id },
            relations = relations.distinctBy { it.id },
            streamingEpisodes = episodeList,
            nextAiringEpisode = nextEp,
            nextAiringAtSec = nextAtSec
        )
        richMediaCache[updatedSummary.id] = rich
        return rich
    }

    fun toAnimeDetail(rich: AniListRichMedia): AnimeDetail {
        val item = rich.item
        return AnimeDetail(
            id = item.id,
            title = item.title,
            japaneseTitle = item.japaneseTitle,
            synopsis = rich.synopsis,
            posterKey = item.posterKey,
            bannerKey = item.bannerKey,
            accentColor = item.accentColor,
            rating = item.rating,
            year = item.year,
            season = item.season,
            studio = item.studio,
            status = item.status,
            type = item.type,
            subEpisodes = item.subEpisodes,
            dubEpisodes = item.dubEpisodes,
            totalEpisodes = item.totalEpisodes,
            durationMinutes = item.durationMinutes,
            quality = item.quality,
            ageRating = item.ageRating,
            trendingRank = item.trendingRank,
            releaseDay = item.releaseDay,
            releaseTime = item.releaseTime,
            genres = item.genres,
            episodes = rich.streamingEpisodes,
            malId = item.malId,
            countryOfOrigin = item.countryOfOrigin,
            studios = item.studios,
            isAdult = item.isAdult
        )
    }

    fun parseJsonArrayOfMedia(arr: JSONArray?): List<AnimeItem> {
        if (arr == null) return emptyList()
        return buildList {
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                add(parseMediaSummary(obj, trendingRank = i + 1))
            }
        }
    }

    fun cleanDescription(raw: String?): String {
        if (raw.isNullOrBlank() || raw == "null") return ""
        val withNewlines = raw
            .replace("<br>", "\n", ignoreCase = true)
            .replace("<br/>", "\n", ignoreCase = true)
            .replace("<br />", "\n", ignoreCase = true)
            .replace("&quot;", "\"")
            .replace("&#039;", "'")
            .replace("&amp;", "&")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
        return HTML_TAG_REGEX.replace(withNewlines, "")
            .replace(MULTI_BLANK_LINE_REGEX, "\n\n")
            .trim()
    }

    private fun formatSeason(season: String?, year: Int): String {
        val clean = when (season?.uppercase(Locale.US)) {
            "WINTER" -> "Winter"
            "SPRING" -> "Spring"
            "SUMMER" -> "Summer"
            "FALL" -> "Fall"
            else -> ""
        }
        return when {
            clean.isNotBlank() && year > 0 -> "$clean $year"
            clean.isNotBlank() -> clean
            year > 0 -> year.toString()
            else -> ""
        }
    }

    fun isNonAnimeFormat(format: String?): Boolean {
        val norm = format?.trim()?.uppercase(Locale.US).orEmpty()
        return norm in setOf(
            "MANGA", "NOVEL", "LIGHT_NOVEL", "ONE_SHOT", "ONESHOT",
            "DOUJINSHI", "MANHWA", "MANHUA", "MUSIC", "CM", "PV"
        )
    }

    private val SEQUEL_TITLE_REGEX = Regex(
        """(\bseason\s*[2-9]\b|\b[2-9](?:nd|rd|th)\s+season\b|\bpart\s*[2-9]\b|\bcour\s*[2-9]\b|\bfinal\s+season\b|\bthe\s+movie\b|\bmovie\s*\d*\b|\bova\b|\boad\b|\bspecial(?:s)?\b|\brecap\b|:\s*0\b|\s+0\s*$|:\s*ii\b|\s+ii\s*$|\s+iii\s*$|\s+iv\s*$|\s+v\s*$|\b2nd\b|\b3rd\b|\b4th\b)""",
        RegexOption.IGNORE_CASE
    )

    fun isSequelOrDerivedTitle(title: String?, mediaType: String? = null): Boolean {
        val cleanTitle = title?.trim().orEmpty()
        if (cleanTitle.isEmpty()) return false
        val upperType = mediaType?.trim()?.uppercase(Locale.US).orEmpty()
        if (upperType == "OVA" || upperType == "SPECIAL") return true
        return SEQUEL_TITLE_REGEX.containsMatchIn(cleanTitle)
    }

    fun hasPrequelOrParentInRelations(obj: JSONObject?): Boolean {
        val relEdges = obj?.optJSONObject("relations")?.optJSONArray("edges") ?: return false
        for (i in 0 until relEdges.length()) {
            val edge = relEdges.optJSONObject(i) ?: continue
            val relType = edge.optString("relationType").uppercase(Locale.US)
            if (relType == "PREQUEL" || relType == "PARENT") return true
        }
        return false
    }

    fun formatMediaType(format: String?): String = when (format?.uppercase(Locale.US)) {
        "TV" -> "TV"
        "TV_SHORT" -> "TV Short"
        "MOVIE" -> "Movie"
        "SPECIAL" -> "Special"
        "OVA" -> "OVA"
        "ONA" -> "ONA"
        "MUSIC" -> "Music"
        else -> format?.takeIf { it.isNotBlank() && it != "null" } ?: "TV"
    }

    fun formatMediaStatus(status: String?): String = when (status?.uppercase(Locale.US)) {
        "RELEASING" -> "Ongoing"
        "FINISHED" -> "Completed"
        "NOT_YET_RELEASED" -> "Upcoming"
        "CANCELLED" -> "Cancelled"
        "HIATUS" -> "Hiatus"
        else -> "Completed"
    }

    private fun formatAiringDayAndTime(airingAtSec: Long?): Pair<String, String> {
        if (airingAtSec == null || airingAtSec <= 0L) return "" to ""
        val tz = NetworkTimeZoneResolver.currentTimeZone()
        val date = Date(airingAtSec * 1000L)
        val dayFmt = SimpleDateFormat("EEEE", Locale.US).apply { timeZone = tz }
        val timeFmt = SimpleDateFormat("HH:mm", Locale.US).apply { timeZone = tz }
        return dayFmt.format(date) to timeFmt.format(date)
    }
}
