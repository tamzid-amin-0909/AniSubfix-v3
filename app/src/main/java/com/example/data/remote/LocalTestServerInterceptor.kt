package com.example.data.remote

import android.content.Context
import com.example.data.model.AnimeComment
import com.example.data.model.AnimeDetail
import com.example.data.model.AnimeDetailResponse
import com.example.data.model.AppNotification
import com.example.data.model.CatalogResponse
import com.example.data.model.CatalogSeedEnvelope
import com.example.data.model.CommentReply
import com.example.data.model.CommentsResponse
import com.example.data.model.EpisodeStreamResponse
import com.example.data.model.HomeFeedResponse
import com.example.data.model.NotificationsResponse
import com.example.data.model.ScheduleDay
import com.example.data.model.ScheduleResponse
import com.example.data.model.ScheduleSlot
import com.example.data.model.ServerErrorResponse
import com.example.data.model.ServerMode
import com.example.data.model.StreamServer
import com.example.data.model.SubtitleTrack
import com.squareup.moshi.Moshi
import okhttp3.HttpUrl
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import java.util.concurrent.atomic.AtomicReference

/**
 * Local OkHttp interceptor acting as an embedded AniLab REST server for testing.
 * Reads seed data from assets/mock_api/anime_catalog.json and serves live filtered
 * JSON responses for every endpoint while supporting configurable test modes.
 */
class LocalTestServerInterceptor(
    private val moshi: Moshi,
    private val seedJsonLoader: () -> String
) : Interceptor {

    constructor(context: Context, moshi: Moshi) : this(
        moshi = moshi,
        seedJsonLoader = {
            context.assets.open("mock_api/anime_catalog.json")
                .bufferedReader()
                .use { it.readText() }
        }
    )

    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()
    private val serverModeRef = AtomicReference(ServerMode.NORMAL)

    private val seedAnimes: List<AnimeDetail> by lazy {
        val rawJson = seedJsonLoader()
        val adapter = moshi.adapter(CatalogSeedEnvelope::class.java)
        adapter.fromJson(rawJson)?.animes.orEmpty()
    }

    fun setServerMode(mode: ServerMode) {
        serverModeRef.set(mode)
    }

    fun getServerMode(): ServerMode = serverModeRef.get()

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val url = request.url
        val mode = serverModeRef.get()

        if (mode == ServerMode.SLOW_NETWORK) {
            Thread.sleep(1200L)
        }

        if (mode == ServerMode.SERVER_ERROR) {
            val errorJson = moshi.adapter(ServerErrorResponse::class.java).toJson(
                ServerErrorResponse(
                    code = 500,
                    error = "LOCAL_TEST_SERVER_500",
                    message = "Simulated 500 Internal Server Error from Local Test Server. Switch mode in Profile or tap Retry."
                )
            )
            return Response.Builder()
                .request(request)
                .protocol(Protocol.HTTP_1_1)
                .code(500)
                .message("Internal Server Error (Simulated)")
                .body(errorJson.toResponseBody(jsonMediaType))
                .build()
        }

        val pathSegments = url.pathSegments.filter { it.isNotBlank() }
        val endpointSegments = if (pathSegments.size >= 2 && pathSegments[0] == "api" && pathSegments[1] == "v1") {
            pathSegments.drop(2)
        } else {
            pathSegments
        }

        val (statusCode, jsonPayload) = when {
            endpointSegments.firstOrNull() == "home" -> {
                200 to buildHomeJson(mode == ServerMode.EMPTY)
            }
            endpointSegments.firstOrNull() == "catalog" -> {
                200 to buildCatalogJson(url, mode == ServerMode.EMPTY)
            }
            endpointSegments.firstOrNull() == "schedule" -> {
                200 to buildScheduleJson(mode == ServerMode.EMPTY)
            }
            endpointSegments.firstOrNull() == "notifications" -> {
                200 to buildNotificationsJson(mode == ServerMode.EMPTY)
            }
            endpointSegments.firstOrNull() == "anime" && endpointSegments.size == 3 && endpointSegments[2] == "comments" -> {
                val animeId = endpointSegments[1]
                val commentsJson = buildCommentsJson(animeId, mode == ServerMode.EMPTY)
                if (commentsJson != null) {
                    200 to commentsJson
                } else {
                    404 to moshi.adapter(ServerErrorResponse::class.java).toJson(
                        ServerErrorResponse(404, "NOT_FOUND", "Comments for '$animeId' not found.")
                    )
                }
            }
            endpointSegments.firstOrNull() == "anime" && endpointSegments.size >= 2 -> {
                val animeId = endpointSegments[1]
                val detailJson = buildAnimeDetailJson(animeId)
                if (detailJson != null) {
                    200 to detailJson
                } else {
                    404 to moshi.adapter(ServerErrorResponse::class.java).toJson(
                        ServerErrorResponse(404, "NOT_FOUND", "Anime '$animeId' was not found on local test server.")
                    )
                }
            }
            endpointSegments.firstOrNull() == "stream" && endpointSegments.size >= 3 -> {
                val animeId = endpointSegments[1]
                val episodeNumber = endpointSegments[2].toIntOrNull() ?: 1
                val streamJson = buildStreamJson(animeId, episodeNumber)
                if (streamJson != null) {
                    200 to streamJson
                } else {
                    404 to moshi.adapter(ServerErrorResponse::class.java).toJson(
                        ServerErrorResponse(404, "STREAM_NOT_FOUND", "Stream for '$animeId' ep $episodeNumber not found.")
                    )
                }
            }
            else -> {
                404 to moshi.adapter(ServerErrorResponse::class.java).toJson(
                    ServerErrorResponse(404, "UNKNOWN_ENDPOINT", "Unknown local test server endpoint: ${url.encodedPath}")
                )
            }
        }

        return Response.Builder()
            .request(request)
            .protocol(Protocol.HTTP_1_1)
            .code(statusCode)
            .message(if (statusCode in 200..299) "OK" else "Error")
            .body(jsonPayload.toResponseBody(jsonMediaType))
            .build()
    }

    private fun buildHomeJson(isEmpty: Boolean): String {
        val response = if (isEmpty) {
            HomeFeedResponse(
                spotlight = emptyList(),
                trending = emptyList(),
                latestEpisodes = emptyList(),
                topAiring = emptyList(),
                popularMovies = emptyList(),
                genres = emptyList(),
                serverTimestamp = "Local Test Server • Empty Mode"
            )
        } else {
            val allGenres = seedAnimes.flatMap { it.genres }.distinct().sorted()
            HomeFeedResponse(
                spotlight = seedAnimes.filter { it.isSpotlight }.map { it.toSummary() },
                trending = seedAnimes.sortedBy { it.trendingRank }.take(10).map { it.toSummary() },
                latestEpisodes = seedAnimes.filter { it.isLatest }.map { it.toSummary() },
                topAiring = seedAnimes.filter { it.isTopAiring }.map { it.toSummary() },
                popularMovies = seedAnimes.filter { it.type.equals("Movie", ignoreCase = true) }.map { it.toSummary() },
                genres = allGenres,
                serverTimestamp = "Local Test Server • 200 OK"
            )
        }
        return moshi.adapter(HomeFeedResponse::class.java).toJson(response)
    }

    private fun buildCatalogJson(url: HttpUrl, isEmpty: Boolean): String {
        val allGenres = seedAnimes.flatMap { it.genres }.distinct().sorted()
        if (isEmpty) {
            return moshi.adapter(CatalogResponse::class.java).toJson(
                CatalogResponse(items = emptyList(), totalCount = 0, availableGenres = allGenres)
            )
        }

        val query = url.queryParameter("q")?.trim().orEmpty()
        val queryTokens = query.split(Regex("""\s+""")).filter { it.isNotBlank() }
        val genre = url.queryParameter("genre")?.trim().orEmpty()
        val type = url.queryParameter("type")?.trim().orEmpty()
        val status = url.queryParameter("status")?.trim().orEmpty()
        val sort = url.queryParameter("sort")?.trim().orEmpty()

        val filtered = seedAnimes.asSequence()
            .filter { anime ->
                if (query.isBlank()) {
                    true
                } else {
                    val haystack = buildString {
                        append(anime.title).append(' ')
                        append(anime.japaneseTitle).append(' ')
                        append(anime.studio).append(' ')
                        append(anime.genres.joinToString(" "))
                    }
                    haystack.contains(query, ignoreCase = true) ||
                        queryTokens.all { tok -> haystack.contains(tok, ignoreCase = true) }
                }
            }
            .filter { anime ->
                genre.isBlank() || genre.equals("All", ignoreCase = true) ||
                    anime.genres.any { it.equals(genre, ignoreCase = true) }
            }
            .filter { anime ->
                type.isBlank() || type.equals("All", ignoreCase = true) ||
                    anime.type.equals(type, ignoreCase = true)
            }
            .filter { anime ->
                status.isBlank() || status.equals("All", ignoreCase = true) ||
                    anime.status.equals(status, ignoreCase = true)
            }
            .toList()

        val sorted = when (sort.lowercase()) {
            "rating" -> filtered.sortedByDescending { it.rating }
            "latest" -> filtered.sortedWith(compareByDescending<AnimeDetail> { it.year }.thenByDescending { it.subEpisodes })
            "title" -> filtered.sortedBy { it.title }
            else -> filtered.sortedBy { it.trendingRank }
        }.map { it.toSummary() }

        return moshi.adapter(CatalogResponse::class.java).toJson(
            CatalogResponse(
                items = sorted,
                totalCount = sorted.size,
                availableGenres = allGenres
            )
        )
    }

    private fun buildScheduleJson(isEmpty: Boolean): String {
        val tz = NetworkTimeZoneResolver.currentTimeZone()
        val isoFmt = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { timeZone = tz }
        val fullDayFmt = SimpleDateFormat("EEEE", Locale.ENGLISH).apply { timeZone = tz }
        val shortDayFmt = SimpleDateFormat("EEE", Locale.ENGLISH).apply { timeZone = tz }
        val dateNumFmt = SimpleDateFormat("d", Locale.ENGLISH).apply { timeZone = tz }
        val base = Calendar.getInstance(tz)

        val days = (-7..7).map { offset ->
            val cal = (base.clone() as Calendar).apply { add(Calendar.DAY_OF_YEAR, offset) }
            val fullName = fullDayFmt.format(cal.time)
            val shortName = shortDayFmt.format(cal.time)
            val dateNum = dateNumFmt.format(cal.time)
            val dateIso = isoFmt.format(cal.time)
            val slots = if (isEmpty) {
                emptyList()
            } else {
                seedAnimes.filter { it.releaseDay.equals(fullName, ignoreCase = true) }
                    .distinctBy { it.id }
                    .sortedBy { it.releaseTime }
                    .map { anime ->
                        ScheduleSlot(
                            anime = anime.toSummary(),
                            episodeNumber = (anime.subEpisodes + 1).coerceAtMost(anime.totalEpisodes),
                            airTime = anime.releaseTime,
                            isAired = NetworkTimeZoneResolver.isSlotPassed(dateIso, anime.releaseTime, base)
                        )
                    }
            }
            ScheduleDay(
                dayName = fullName,
                shortName = shortName,
                dateNumber = dateNum,
                dateIso = dateIso,
                slots = slots
            )
        }
        return moshi.adapter(ScheduleResponse::class.java).toJson(ScheduleResponse(days = days))
    }

    private fun buildNotificationsJson(isEmpty: Boolean): String {
        val list = if (isEmpty) {
            emptyList()
        } else {
            val tz = NetworkTimeZoneResolver.currentTimeZone()
            val nowCal = Calendar.getInstance(tz)
            val isoFmt = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { timeZone = tz }
            val dayFmt = SimpleDateFormat("EEEE", Locale.ENGLISH).apply { timeZone = tz }
            val todayIso = isoFmt.format(nowCal.time)
            val todayName = dayFmt.format(nowCal.time)

            val passedToday = seedAnimes
                .filter { it.releaseDay.equals(todayName, ignoreCase = true) }
                .filter { NetworkTimeZoneResolver.isSlotPassed(todayIso, it.releaseTime, nowCal) }
                .sortedByDescending { NetworkTimeZoneResolver.parseAirTimeMinutesOfDay(it.releaseTime, tz) ?: 0 }

            if (passedToday.isNotEmpty()) {
                passedToday.distinctBy { it.id }.map { anime ->
                    val epNum = (anime.subEpisodes + 1).coerceAtMost(anime.totalEpisodes)
                    val elapsed = NetworkTimeZoneResolver.formatElapsedToday(anime.releaseTime, nowCal)
                    AppNotification(
                        id = "notif_${todayIso}_${anime.id}_ep$epNum",
                        animeId = anime.id,
                        title = anime.title,
                        message = "Scheduled Episode $epNum aired at ${anime.releaseTime} and is ready to stream in ${anime.quality}.",
                        posterKey = anime.posterKey,
                        timeAgo = elapsed,
                        episodeBadge = "Ep $epNum • Aired"
                    )
                }
            } else {
                val yesterdayCal = (nowCal.clone() as Calendar).apply { add(Calendar.DAY_OF_YEAR, -1) }
                val yesterdayName = dayFmt.format(yesterdayCal.time)
                val yesterdayIso = isoFmt.format(yesterdayCal.time)
                val yesterdayPassed = seedAnimes.filter { it.releaseDay.equals(yesterdayName, ignoreCase = true) }
                val source = (if (yesterdayPassed.isNotEmpty()) yesterdayPassed else seedAnimes.filter { it.isLatest }.take(6))
                    .distinctBy { it.id }
                source.mapIndexed { idx, anime ->
                    val epNum = (anime.subEpisodes + 1).coerceAtMost(anime.totalEpisodes)
                    AppNotification(
                        id = "notif_${yesterdayIso}_${anime.id}_ep$epNum",
                        animeId = anime.id,
                        title = anime.title,
                        message = "Episode $epNum aired at ${anime.releaseTime} and is now streaming in ${anime.quality}.",
                        posterKey = anime.posterKey,
                        timeAgo = if (yesterdayPassed.isNotEmpty()) "Yesterday" else "${idx + 1}h ago",
                        episodeBadge = "Ep $epNum • Aired"
                    )
                }
            }
        }
        return moshi.adapter(NotificationsResponse::class.java).toJson(NotificationsResponse(list))
    }

    private fun buildCommentsJson(animeId: String, isEmpty: Boolean): String? {
        val target = seedAnimes.find { it.id == animeId } ?: return null
        val comments = if (isEmpty) {
            emptyList()
        } else {
            listOf(
                AnimeComment(
                    id = "${animeId}_c1",
                    author = "Kaito_Senpai",
                    avatarInitials = "KS",
                    content = "${target.title} animation quality in the latest episode is unreal. ${target.studio} cooked with the lighting and OST.",
                    timeAgo = "2h ago",
                    likes = 148,
                    episodeTag = "Ep ${target.subEpisodes}",
                    replies = listOf(
                        CommentReply(
                            id = "${animeId}_c1_r1",
                            author = "SoraVFX",
                            avatarInitials = "SV",
                            content = "That sakuga cut near the 14-minute mark was next level.",
                            timeAgo = "1h ago",
                            likes = 27
                        ),
                        CommentReply(
                            id = "${animeId}_c1_r2",
                            author = "Yuki_Aoi",
                            avatarInitials = "YA",
                            content = "Totally agree, the soundtrack drop gave chills.",
                            timeAgo = "42m ago",
                            likes = 11
                        )
                    )
                ),
                AnimeComment(
                    id = "${animeId}_c2",
                    author = "MikaChan99",
                    avatarInitials = "MC",
                    content = "Anyone else rewatching from Episode 1 while waiting for the next ${target.releaseDay} drop? That cliffhanger hit hard.",
                    timeAgo = "5h ago",
                    likes = 64,
                    episodeTag = "Ep ${(target.subEpisodes - 1).coerceAtLeast(1)}"
                ),
                AnimeComment(
                    id = "${animeId}_c3",
                    author = "RenZero",
                    avatarInitials = "RZ",
                    content = "Both Sub and Dub voice acting fit the characters really well. Easily top ${target.genres.firstOrNull() ?: "anime"} of ${target.year}.",
                    timeAgo = "1d ago",
                    likes = 39,
                    episodeTag = null
                )
            )
        }
        return moshi.adapter(CommentsResponse::class.java).toJson(
            CommentsResponse(
                animeId = animeId,
                totalCount = comments.size,
                comments = comments
            )
        )
    }

    private fun buildAnimeDetailJson(animeId: String): String? {
        val target = seedAnimes.find { it.id == animeId } ?: return null
        val related = seedAnimes
            .filter { it.id != target.id }
            .sortedByDescending { candidate -> candidate.genres.count { it in target.genres } }
            .take(6)
            .map { it.toSummary() }

        return moshi.adapter(AnimeDetailResponse::class.java).toJson(
            AnimeDetailResponse(anime = target, related = related)
        )
    }

    private fun buildStreamJson(animeId: String, episodeNumber: Int): String? {
        val target = seedAnimes.find { it.id == animeId } ?: return null
        val episode = target.episodes.find { it.number == episodeNumber }
            ?: EpisodeDetailFallback.forNumber(target, episodeNumber)

        val hlsUrl =
            "https://hls.dramahot.top/v/scxqicy/ta9t4m1bhw/cm72fkvbpx/09qmw7k6mi5nzd/master.m3u8?v=fec1995a77"
        val vttUrl =
            "https://hls.dramahot.top/v/scxqicy/ta9t4m1bhw/cm72fkvbpx/09qmw7k6mi5nzd/subs/6e4a0p3k8ehe9eee.vtt"
        val mediaReferer = "https://zokoanime.video/"

        val servers = buildList {
            add(
                StreamServer(
                    id = "anilab-sub",
                    name = "Anilab",
                    quality = "1080P",
                    audioType = "Sub",
                    latencyMs = 28,
                    kind = "hls",
                    url = hlsUrl,
                    referer = mediaReferer
                )
            )
            add(
                StreamServer(
                    id = "hd1-sub",
                    name = "HD-1",
                    quality = "1080P",
                    audioType = "Sub",
                    latencyMs = 42,
                    kind = "iframe",
                    url = "https://megaplay.buzz/stream/s-2/2142/sub?s=tcdn",
                    embedUrl = "/app/embed/105921/2?track=sub"
                )
            )
            add(
                StreamServer(
                    id = "vidstream2-sub",
                    name = "Vidstream-2",
                    quality = "1080P",
                    audioType = "Sub",
                    latencyMs = 54,
                    kind = "iframe",
                    url = "https://megaplay.buzz/stream/s-2/2142/sub",
                    embedUrl = "/app/embed/105921/3?track=sub"
                )
            )
            add(
                StreamServer(
                    id = "vidstream1-sub",
                    name = "Vidstream-1",
                    quality = "1080P",
                    audioType = "Sub",
                    latencyMs = 60,
                    kind = "iframe",
                    url = "https://megaplay.buzz/videojs/stream/s-2/2142/sub",
                    embedUrl = "/app/embed/105921/4?track=sub"
                )
            )

            // Dub servers always available in test payload so Sub <-> Dub switching can be tested
            add(
                StreamServer(
                    id = "anilab-dub",
                    name = "Anilab",
                    quality = "1080P",
                    audioType = "Dub",
                    latencyMs = 30,
                    kind = "hls",
                    url = hlsUrl,
                    referer = mediaReferer
                )
            )
            add(
                StreamServer(
                    id = "hd1-dub",
                    name = "HD-1",
                    quality = "1080P",
                    audioType = "Dub",
                    latencyMs = 46,
                    kind = "iframe",
                    url = "https://megaplay.buzz/stream/s-2/2142/dub?s=tcdn",
                    embedUrl = "/app/embed/105921/2?track=dub"
                )
            )
            add(
                StreamServer(
                    id = "vidstream2-dub",
                    name = "Vidstream-2",
                    quality = "1080P",
                    audioType = "Dub",
                    latencyMs = 58,
                    kind = "iframe",
                    url = "https://megaplay.buzz/stream/s-2/2142/dub",
                    embedUrl = "/app/embed/105921/3?track=dub"
                )
            )
            add(
                StreamServer(
                    id = "vidstream1-dub",
                    name = "Vidstream-1",
                    quality = "1080P",
                    audioType = "Dub",
                    latencyMs = 64,
                    kind = "iframe",
                    url = "https://megaplay.buzz/videojs/stream/s-2/2142/dub",
                    embedUrl = "/app/embed/105921/4?track=dub"
                )
            )
        }
        val filteredServers = servers.filter { it.url.isNotBlank() }
        val subtitles = listOf(
            SubtitleTrack(
                language = "English",
                code = "EN",
                sampleCue = "「${episode.title}」 — Let's break past our limits right here!",
                url = vttUrl
            ),
            SubtitleTrack(
                language = "Off",
                code = "OFF",
                sampleCue = "",
                url = ""
            )
        )

        val totalAvailable = target.subEpisodes
            .coerceAtLeast(target.totalEpisodes)
            .coerceAtLeast(target.episodes.size)
        val actualDurationSec = episode.durationSeconds.coerceAtLeast(60)
        val isLongFeature = actualDurationSec >= 3000 || target.type.equals("Movie", ignoreCase = true)
        val resolvedOutroStart: Int? = if (isLongFeature || actualDurationSec < 300) {
            null
        } else {
            (actualDurationSec - 95).coerceAtLeast(180)
        }
        val resolvedOutroEnd: Int? = if (resolvedOutroStart != null) {
            (actualDurationSec - 10).coerceAtLeast(resolvedOutroStart + 10)
        } else {
            null
        }
        val sampleFillers = buildSet {
            addAll(target.episodes.filter { it.isFiller }.map { it.number })
            if (target.id == "eternal-grand-voyage") {
                addAll(listOf(3, 4, 5, 8, 9, 10, 303, 304, 305, 308, 309))
                addAll(311..320)
            }
        }
        val response = EpisodeStreamResponse(
            animeId = target.id,
            animeTitle = target.title,
            posterKey = target.posterKey,
            accentColor = target.accentColor,
            episodeNumber = episodeNumber,
            episodeTitle = episode.title,
            durationSeconds = actualDurationSec,
            servers = filteredServers,
            subtitles = subtitles,
            prevEpisodeNumber = if (episodeNumber > 1) episodeNumber - 1 else null,
            nextEpisodeNumber = if (episodeNumber < totalAvailable) episodeNumber + 1 else null,
            totalAvailableEpisodes = totalAvailable,
            introStartSeconds = if (isLongFeature) null else 31,
            introEndSeconds = if (isLongFeature) null else 111,
            outroStartSeconds = resolvedOutroStart,
            outroEndSeconds = resolvedOutroEnd,
            fillerEpisodes = sampleFillers
        )
        return moshi.adapter(EpisodeStreamResponse::class.java).toJson(response)
    }

    private object EpisodeDetailFallback {
        fun forNumber(anime: AnimeDetail, number: Int) = com.example.data.model.EpisodeItem(
            number = number,
            title = "Episode $number • ${anime.title.substringBefore(":")}",
            durationSeconds = anime.durationMinutes * 60,
            isFiller = false,
            releasedAt = anime.season
        )
    }
}
