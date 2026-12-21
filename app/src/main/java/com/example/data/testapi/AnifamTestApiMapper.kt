package com.example.data.testapi

import com.example.data.model.AnimeDetail
import com.example.data.model.AnimeDetailResponse
import com.example.data.model.AnimeItem
import com.example.data.model.AppNotification
import com.example.data.model.EpisodeItem
import com.example.data.model.EpisodeStreamResponse
import com.example.data.model.HomeFeedResponse
import com.example.data.model.ScheduleDay
import com.example.data.model.ScheduleResponse
import com.example.data.model.ScheduleSlot
import com.example.data.model.StreamServer
import com.example.data.model.SubtitleTrack
import com.example.data.remote.NetworkTimeZoneResolver
import com.example.ui.components.PosterResolver
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

object AnifamTestApiMapper {

    private val accentPalette = listOf(
        "#FF5E3A",
        "#00D2FF",
        "#B06AB3",
        "#F7971E",
        "#E50914"
    )

    private val weekDays = listOf(
        "Monday",
        "Tuesday",
        "Wednesday",
        "Thursday",
        "Friday",
        "Saturday",
        "Sunday"
    )

    private val releaseTimes = listOf(
        "10:00",
        "13:30",
        "17:00",
        "19:30",
        "21:00",
        "23:30"
    )

    fun resolveAssetUrl(raw: String?): String {
        val clean = raw?.trim().orEmpty()
        if (clean.isEmpty()) return "img_anime_crimson"
        val host = PosterResolver.dynamicAssetHost
        return when {
            clean.startsWith("http://", ignoreCase = true) ||
                clean.startsWith("https://", ignoreCase = true) -> clean
            clean.startsWith("/") && host.isNotBlank() -> "$host$clean"
            host.isNotBlank() && !clean.startsWith("img_") -> "$host/$clean"
            else -> clean
        }
    }

    fun sanitizeBrandText(raw: String): String =
        raw.replace("anifam", "Anilab", ignoreCase = true)

    fun parseDurationMinutes(raw: String?): Int {
        val clean = raw?.trim()?.lowercase(Locale.ENGLISH).orEmpty()
        if (clean.isEmpty()) return 24
        val hoursMatch = Regex("(\\d+)\\s*h").find(clean)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0
        val minsMatch = Regex("(\\d+)\\s*m").find(clean)?.groupValues?.getOrNull(1)?.toIntOrNull()
        return when {
            minsMatch != null -> (hoursMatch * 60) + minsMatch
            hoursMatch > 0 -> hoursMatch * 60
            else -> clean.filter { it.isDigit() }.toIntOrNull()?.takeIf { it > 0 } ?: 24
        }
    }

    fun normalizeStatus(raw: String?): String {
        return when (raw?.trim()?.lowercase(Locale.ENGLISH)) {
            "airing", "ongoing", "currently airing" -> "Ongoing"
            "completed", "finished", "finished airing" -> "Completed"
            "upcoming", "not yet aired" -> "Upcoming"
            null, "" -> "Ongoing"
            else -> raw.trim().replaceFirstChar { it.uppercase(Locale.ENGLISH) }
        }
    }

    fun extractStudio(studios: Any?): String = when (studios) {
        is String -> studios.trim().ifBlank { "Anilab Studio" }
        is List<*> -> studios.mapNotNull { entry ->
            when (entry) {
                is String -> entry.trim().takeIf { it.isNotEmpty() }
                is Map<*, *> -> (entry["name"] as? String)?.trim()?.takeIf { it.isNotEmpty() }
                else -> null
            }
        }.joinToString(", ").ifBlank { "Anilab Studio" }
        else -> "Anilab Studio"
    }

    fun extractYear(aired: String?, season: String?): Int {
        val fromAired = aired?.let { Regex("(19|20)\\d{2}").find(it)?.value?.toIntOrNull() }
        if (fromAired != null) return fromAired
        val fromSeason = season?.let { Regex("(19|20)\\d{2}").find(it)?.value?.toIntOrNull() }
        return fromSeason ?: 2026
    }

    fun toAnimeItem(dto: AnifamAnimeDto, indexHint: Int = 0): AnimeItem {
        val safeId = dto.id.toString()
        val subCount = (dto.sub ?: 0).coerceAtLeast(0)
        val dubCount = (dto.dub ?: 0).coerceAtLeast(0)
        val totalCount = (dto.eps ?: maxOf(subCount, dubCount, 1)).coerceAtLeast(1)
        val posterUrl = resolveAssetUrl(dto.poster)
        val bannerUrl = dto.banner?.takeIf { it.isNotBlank() }?.let(::resolveAssetUrl) ?: posterUrl
        val genresList = dto.genres?.mapNotNull { it.name?.trim()?.takeIf(String::isNotEmpty) }.orEmpty()
        val idHash = kotlin.math.abs(dto.id.toInt())
        val day = weekDays[(idHash + indexHint) % weekDays.size]
        val time = releaseTimes[(idHash + indexHint) % releaseTimes.size]

        return AnimeItem(
            id = safeId,
            title = dto.title?.ifBlank { null } ?: dto.title_romaji?.ifBlank { null } ?: "Anime #${dto.id}",
            japaneseTitle = dto.title_jp?.ifBlank { null } ?: dto.title_romaji.orEmpty(),
            synopsis = dto.synopsis?.ifBlank { null }?.let(::sanitizeBrandText)
                ?: "Streaming on Anilab.",
            posterKey = posterUrl,
            bannerKey = bannerUrl,
            accentColor = accentPalette[idHash % accentPalette.size],
            rating = dto.score?.takeIf { it > 0.0 } ?: 8.4,
            year = extractYear(dto.aired, dto.season),
            season = dto.season?.ifBlank { null } ?: "Fall 2026",
            studio = sanitizeBrandText(extractStudio(dto.studios)),
            status = normalizeStatus(dto.status),
            type = dto.type?.ifBlank { null } ?: "TV",
            subEpisodes = subCount,
            dubEpisodes = dubCount,
            totalEpisodes = totalCount,
            durationMinutes = parseDurationMinutes(dto.duration),
            quality = "HD",
            ageRating = dto.rating?.ifBlank { null } ?: "PG-13",
            trendingRank = (indexHint + 1).coerceAtLeast(1),
            releaseDay = day,
            releaseTime = time,
            genres = if (genresList.isNotEmpty()) genresList else listOf("Action", "Adventure")
        )
    }

    fun mapHomeFeed(dto: AnifamHomeResponseDto): HomeFeedResponse {
        fun mapDistinct(list: List<AnifamAnimeDto>?): List<AnimeItem> =
            list.orEmpty()
                .mapIndexed { idx, item -> toAnimeItem(item, idx) }
                .distinctBy { it.id }

        val spotlight = mapDistinct(dto.spotlight)
        val trending = mapDistinct(dto.trending)
        val latest = mapDistinct(dto.latest)
        val topAiring = mapDistinct(dto.top_airing ?: dto.top10?.today ?: dto.new_releases ?: dto.trending)
        val movies = mapDistinct(dto.top_movies ?: dto.most_popular ?: dto.completed)

        val genres = listOfNotNull(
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
        ).flatten().flatMap { anime ->
            anime.genres?.mapNotNull { it.name?.trim()?.takeIf(String::isNotEmpty) }.orEmpty()
        }.distinct().sorted()

        return HomeFeedResponse(
            spotlight = spotlight,
            trending = trending,
            latestEpisodes = latest,
            topAiring = topAiring,
            popularMovies = movies,
            genres = if (genres.isNotEmpty()) genres else listOf("Action", "Adventure", "Comedy", "Drama", "Fantasy"),
            serverTimestamp = "Anilab Server"
        )
    }

    fun mapAnimeDetail(
        dto: AnifamAnimeDto,
        episodesDto: AnifamEpisodesResponseDto?
    ): AnimeDetailResponse {
        val summary = toAnimeItem(dto)
        val rawEpisodes = episodesDto?.data.orEmpty()
        val durationSec = summary.durationMinutes * 60
        val mappedEpisodes = if (rawEpisodes.isNotEmpty()) {
            rawEpisodes
                .sortedBy { it.number }
                .distinctBy { it.number }
                .map { ep ->
                    EpisodeItem(
                        number = ep.number,
                        title = ep.title?.ifBlank { null } ?: "Episode ${ep.number}",
                        durationSeconds = durationSec,
                        isFiller = ep.is_filler == true,
                        releasedAt = ep.aired_at?.ifBlank { null } ?: "Available"
                    )
                }
        } else {
            val count = maxOf(summary.totalEpisodes, summary.subEpisodes, summary.dubEpisodes, 1)
            (1..count).map { epNum ->
                EpisodeItem(
                    number = epNum,
                    title = "Episode $epNum",
                    durationSeconds = durationSec,
                    isFiller = false,
                    releasedAt = "Available"
                )
            }
        }

        val effectiveTotal = maxOf(
            episodesDto?.total ?: 0,
            episodesDto?.ranges?.maxOfOrNull { it.to ?: 0 } ?: 0,
            mappedEpisodes.size,
            summary.totalEpisodes
        )

        val detail = AnimeDetail(
            id = summary.id,
            title = summary.title,
            japaneseTitle = summary.japaneseTitle,
            synopsis = summary.synopsis,
            posterKey = summary.posterKey,
            bannerKey = summary.bannerKey,
            accentColor = summary.accentColor,
            rating = summary.rating,
            year = summary.year,
            season = summary.season,
            studio = summary.studio,
            status = summary.status,
            type = summary.type,
            subEpisodes = summary.subEpisodes,
            dubEpisodes = summary.dubEpisodes,
            totalEpisodes = effectiveTotal,
            durationMinutes = summary.durationMinutes,
            quality = summary.quality,
            ageRating = summary.ageRating,
            trendingRank = summary.trendingRank,
            isSpotlight = false,
            isLatest = false,
            isTopAiring = summary.status == "Ongoing",
            releaseDay = summary.releaseDay,
            releaseTime = summary.releaseTime,
            genres = summary.genres,
            episodes = mappedEpisodes
        )

        val relatedItems = (dto.recommended.orEmpty() + dto.related.orEmpty())
            .mapIndexed { idx, item -> toAnimeItem(item, idx) }
            .distinctBy { it.id }

        return AnimeDetailResponse(
            anime = detail,
            related = relatedItems
        )
    }

    fun mapSearchSuggest(dto: AnifamSearchSuggestResponseDto): List<AnimeItem> {
        return dto.resolvedItems()
            .mapIndexed { idx, item -> toAnimeItem(item, idx) }
            .distinctBy { it.id }
    }

    fun buildScheduleWindowIsoDates(centerDate: Calendar = Calendar.getInstance()): List<String> {
        val isoFmt = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
            timeZone = centerDate.timeZone
        }
        val base = (centerDate.clone() as Calendar).apply {
            set(Calendar.HOUR_OF_DAY, 12)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        return (-7..7).map { offset ->
            val cal = (base.clone() as Calendar).apply { add(Calendar.DAY_OF_YEAR, offset) }
            isoFmt.format(cal.time)
        }
    }

    fun mapScheduleResponse(
        dto: AnifamScheduleResponseDto?,
        selectedDateIso: String,
        fallbackPool: List<AnimeItem> = emptyList(),
        now: Calendar = Calendar.getInstance(NetworkTimeZoneResolver.currentTimeZone())
    ): ScheduleResponse {
        val tz: TimeZone = now.timeZone
        val isoFmt = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { timeZone = tz }
        val dayNameFmt = SimpleDateFormat("EEEE", Locale.ENGLISH).apply { timeZone = tz }
        val shortNameFmt = SimpleDateFormat("EEE", Locale.ENGLISH).apply { timeZone = tz }
        val dayNumFmt = SimpleDateFormat("d", Locale.ENGLISH).apply { timeZone = tz }

        val labelByIso = dto?.days.orEmpty()
            .mapNotNull { day ->
                val iso = day.date?.trim().orEmpty()
                if (iso.isEmpty()) null else iso to day.label.orEmpty()
            }.toMap()

        val activeIso = selectedDateIso.ifBlank { dto?.date?.trim().orEmpty() }
            .ifBlank { isoFmt.format(now.time) }

        val mappedItems = dto?.items.orEmpty().mapIndexed { idx, item ->
            val summary = toAnimeItem(
                AnifamAnimeDto(
                    id = item.id,
                    slug = item.slug,
                    title = item.title,
                    title_jp = item.title_jp,
                    title_romaji = item.title_romaji,
                    poster = item.poster,
                    type = item.type,
                    sub = item.sub,
                    dub = item.dub,
                    eps = item.eps,
                    rating = item.rating,
                    duration = item.duration,
                    status = item.status,
                    score = item.score
                ),
                idx
            )
            val resolvedTime = item.time?.takeIf { it.isNotBlank() }
                ?: item.airing_at?.takeIf { it.isNotBlank() }
                ?: summary.releaseTime
            ScheduleSlot(
                anime = summary,
                episodeNumber = (item.episode_number ?: maxOf(summary.subEpisodes, 1)).coerceAtLeast(1),
                airTime = resolvedTime,
                isAired = NetworkTimeZoneResolver.isSlotPassed(activeIso, resolvedTime, now)
            )
        }.distinctBy { "${it.anime.id}_${it.episodeNumber}" }
            .sortedBy { NetworkTimeZoneResolver.parseAirTimeMinutesOfDay(it.airTime, tz) ?: Int.MAX_VALUE }

        val windowDates = buildScheduleWindowIsoDates(now)
        val days = windowDates.map { iso ->
            val cal = (now.clone() as Calendar).apply {
                isoFmt.parse(iso)?.let { parsed ->
                    time = parsed
                    set(Calendar.HOUR_OF_DAY, 12)
                }
            }
            val serverLabel = labelByIso[iso].orEmpty()
            val parsedShort = serverLabel.substringBefore(',').trim().ifBlank { shortNameFmt.format(cal.time) }
            val parsedDateNum = serverLabel.substringAfterLast(' ').trim().ifBlank { dayNumFmt.format(cal.time) }
            val fullDayName = dayNameFmt.format(cal.time)
            val slotsForDay = if (iso == activeIso) {
                mappedItems
            } else {
                fallbackPool
                    .filter { it.releaseDay.equals(fullDayName, ignoreCase = true) }
                    .distinctBy { it.id }
                    .take(6)
                    .map { anime ->
                        ScheduleSlot(
                            anime = anime,
                            episodeNumber = maxOf(anime.subEpisodes, 1),
                            airTime = anime.releaseTime,
                            isAired = NetworkTimeZoneResolver.isSlotPassed(iso, anime.releaseTime, now)
                        )
                    }
                    .sortedBy { NetworkTimeZoneResolver.parseAirTimeMinutesOfDay(it.airTime, tz) ?: Int.MAX_VALUE }
            }
            ScheduleDay(
                dayName = fullDayName,
                shortName = parsedShort,
                dateNumber = parsedDateNum,
                dateIso = iso,
                slots = slotsForDay
            )
        }
        return ScheduleResponse(days = days)
    }

    fun mapScheduleToPassedNotifications(
        schedule: ScheduleResponse,
        now: Calendar,
        fallbackLatest: List<AnimeItem> = emptyList()
    ): List<AppNotification> {
        val tz = now.timeZone
        val isoFmt = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { timeZone = tz }
        val todayIso = isoFmt.format(now.time)
        val todayDay = schedule.days.firstOrNull { it.dateIso == todayIso }

        val passedTodaySlots = todayDay?.slots.orEmpty()
            .filter { slot -> NetworkTimeZoneResolver.isSlotPassed(todayIso, slot.airTime, now) }
            .sortedByDescending { slot -> NetworkTimeZoneResolver.parseAirTimeMinutesOfDay(slot.airTime, tz) ?: 0 }

        val todayNotifications = passedTodaySlots.map { slot ->
            val elapsed = NetworkTimeZoneResolver.formatElapsedToday(slot.airTime, now)
            AppNotification(
                id = "sched_${todayIso}_${slot.anime.id}_ep${slot.episodeNumber}",
                animeId = slot.anime.id,
                title = slot.anime.title,
                message = "Scheduled Episode ${slot.episodeNumber} aired at ${slot.airTime} and is ready to watch.",
                posterKey = slot.anime.posterKey,
                timeAgo = elapsed,
                episodeBadge = "EP ${slot.episodeNumber} • Aired"
            )
        }

        if (todayNotifications.isNotEmpty()) {
            return todayNotifications.distinctBy { it.animeId }
        }

        // If today's earliest scheduled episodes haven't reached air time yet, include yesterday's passed schedule
        val yesterdayIso = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { timeZone = tz }
            .format((now.clone() as Calendar).apply { add(Calendar.DAY_OF_YEAR, -1) }.time)
        val yesterdaySlots = schedule.days.firstOrNull { it.dateIso == yesterdayIso }?.slots.orEmpty()
        if (yesterdaySlots.isNotEmpty()) {
            return yesterdaySlots.reversed().distinctBy { it.anime.id }.take(8).map { slot ->
                AppNotification(
                    id = "sched_${yesterdayIso}_${slot.anime.id}_ep${slot.episodeNumber}",
                    animeId = slot.anime.id,
                    title = slot.anime.title,
                    message = "Scheduled Episode ${slot.episodeNumber} aired yesterday at ${slot.airTime}.",
                    posterKey = slot.anime.posterKey,
                    timeAgo = "Yesterday",
                    episodeBadge = "EP ${slot.episodeNumber} • Aired"
                )
            }
        }

        return fallbackLatest.distinctBy { it.id }.take(10).mapIndexed { idx, item ->
            val epNum = maxOf(item.subEpisodes, 1)
            AppNotification(
                id = "latest_${item.id}_$epNum",
                animeId = item.id,
                title = item.title,
                message = "Episode $epNum is now available to stream.",
                posterKey = item.posterKey,
                timeAgo = if (idx == 0) "Just now" else "${idx * 15}m ago",
                episodeBadge = "EP $epNum"
            )
        }
    }

    fun mapEpisodeStream(
        anime: AnimeItem,
        episodeNumber: Int,
        episodeTitle: String,
        totalAvailableEpisodes: Int,
        playResponses: List<AnifamPlayResponseDto>,
        fillerEpisodes: Set<Int> = emptySet()
    ): EpisodeStreamResponse {
        val servers = mutableListOf<StreamServer>()
        val subtitles = mutableListOf<SubtitleTrack>()
        var introStart: Int? = null
        var introEnd: Int? = null
        var outroStart: Int? = null
        var outroEnd: Int? = null
        var durationSeconds = (anime.durationMinutes * 60).coerceAtLeast(60)
        var prevEp: Int? = if (episodeNumber > 1) episodeNumber - 1 else null
        var nextEp: Int? = if (episodeNumber < totalAvailableEpisodes) episodeNumber + 1 else null

        playResponses.forEach { play ->
            val audioLabel = if (play.track.equals("dub", ignoreCase = true)) "Dub" else "Sub"
            play.prev_episode?.number?.let { prevEp = it }
            play.next_episode?.number?.let { nextEp = it }

            play.sources.orEmpty().forEachIndexed { idx, src ->
                val rawUrl = src.url.orEmpty().trim()
                if (rawUrl.isBlank()) {
                    return@forEachIndexed
                }
                val rawEmbed = src.embed_url?.trim()
                val kind = src.kind?.ifBlank { null } ?: "hls"
                val topQuality = src.qualities?.maxByOrNull { it.height ?: 0 }?.height
                    ?.let { "${it}P" }
                    ?: "1080P"
                val referer = src.media_headers?.entries
                    ?.firstOrNull { it.key.equals("Referer", ignoreCase = true) }
                    ?.value
                    .orEmpty()
                val cleanServerName = sanitizeBrandText(src.server?.ifBlank { null } ?: "Server ${idx + 1}")
                val rawServerId = src.server_id?.toString() ?: idx.toString()

                servers += StreamServer(
                    id = "${audioLabel.lowercase(Locale.ENGLISH)}_${rawServerId}_${sanitizeBrandText(src.server ?: idx.toString())}",
                    name = cleanServerName,
                    quality = topQuality,
                    audioType = audioLabel,
                    latencyMs = 42 + idx * 18,
                    kind = kind,
                    url = rawUrl,
                    referer = referer,
                    embedUrl = rawEmbed?.let(::resolveAssetUrl)
                )

                src.duration?.takeIf { it > 0 }?.let { durationSeconds = it }
                src.skip?.intro?.let { list ->
                    if (list.size >= 2) {
                        val s = list[0].coerceAtLeast(0)
                        val e = list[1]
                        if (e > s) {
                            introStart = s
                            introEnd = e
                        }
                    }
                }
                src.skip?.outro?.let { list ->
                    if (list.size >= 2) {
                        val s = list[0].coerceAtLeast(0)
                        val e = list[1]
                        if (e > s) {
                            outroStart = s
                            outroEnd = e
                        }
                    }
                }

                src.subtitles.orEmpty().forEach { sub ->
                    val subUrl = sub.url?.trim().orEmpty()
                    val code = (sub.lang?.takeIf { it.isNotBlank() } ?: "EN").uppercase(Locale.ENGLISH)
                    val label = sub.label?.takeIf { it.isNotBlank() } ?: code
                    if (subUrl.isNotBlank() && subtitles.none { it.code.equals(code, ignoreCase = true) }) {
                        subtitles += SubtitleTrack(
                            language = label,
                            code = code,
                            sampleCue = "",
                            url = resolveAssetUrl(subUrl)
                        )
                    }
                }
            }
        }

        if (subtitles.none { it.code == "OFF" }) {
            subtitles += SubtitleTrack(
                language = "Off",
                code = "OFF",
                sampleCue = "",
                url = ""
            )
        }

        return EpisodeStreamResponse(
            animeId = anime.id,
            animeTitle = anime.title,
            posterKey = anime.posterKey,
            accentColor = anime.accentColor,
            episodeNumber = episodeNumber,
            episodeTitle = episodeTitle,
            durationSeconds = durationSeconds.coerceAtLeast(1),
            servers = servers,
            subtitles = subtitles,
            prevEpisodeNumber = prevEp,
            nextEpisodeNumber = nextEp,
            totalAvailableEpisodes = totalAvailableEpisodes.coerceAtLeast(episodeNumber),
            introStartSeconds = introStart,
            introEndSeconds = introEnd,
            outroStartSeconds = outroStart,
            outroEndSeconds = outroEnd,
            fillerEpisodes = fillerEpisodes
        )
    }

    fun mapLatestToNotifications(latest: List<AnifamAnimeDto>?): List<AppNotification> {
        return latest.orEmpty()
            .distinctBy { it.id }
            .take(15)
            .mapIndexed { idx, dto ->
                val epNum = dto.episode_number ?: dto.sub ?: 1
                AppNotification(
                    id = "anilab_notif_${dto.id}_$epNum",
                    animeId = dto.id.toString(),
                    title = dto.title ?: "New Episode",
                    message = "Episode $epNum is now available to stream.",
                    posterKey = resolveAssetUrl(dto.poster),
                    timeAgo = if (idx == 0) "Just now" else "${idx * 12}m ago",
                    episodeBadge = "EP $epNum"
                )
            }
    }
}
