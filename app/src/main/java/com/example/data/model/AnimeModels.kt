package com.example.data.model

import androidx.compose.runtime.Immutable
import com.squareup.moshi.JsonClass

@Immutable
@JsonClass(generateAdapter = true)
data class CatalogSeedEnvelope(
    val animes: List<AnimeDetail>
)

@Immutable
@JsonClass(generateAdapter = true)
data class AnimeItem(
    val id: String,
    val title: String,
    val japaneseTitle: String,
    val synopsis: String,
    val posterKey: String,
    val bannerKey: String,
    val accentColor: String,
    val rating: Double,
    val year: Int,
    val season: String,
    val studio: String,
    val status: String,
    val type: String,
    val subEpisodes: Int,
    val dubEpisodes: Int,
    val totalEpisodes: Int,
    val durationMinutes: Int,
    val quality: String,
    val ageRating: String,
    val trendingRank: Int,
    val releaseDay: String,
    val releaseTime: String,
    val genres: List<String>,
    val malId: Int? = null,
    val countryOfOrigin: String? = null,
    val studios: List<String> = emptyList(),
    val isAdult: Boolean = false
)

@Immutable
@JsonClass(generateAdapter = true)
data class EpisodeItem(
    val number: Int,
    val title: String,
    val durationSeconds: Int,
    val isFiller: Boolean,
    val releasedAt: String,
    val thumbnailUrl: String = ""
)

@Immutable
@JsonClass(generateAdapter = true)
data class AnimeDetail(
    val id: String,
    val title: String,
    val japaneseTitle: String,
    val synopsis: String,
    val posterKey: String,
    val bannerKey: String,
    val accentColor: String,
    val rating: Double,
    val year: Int,
    val season: String,
    val studio: String,
    val status: String,
    val type: String,
    val subEpisodes: Int,
    val dubEpisodes: Int,
    val totalEpisodes: Int,
    val durationMinutes: Int,
    val quality: String,
    val ageRating: String,
    val trendingRank: Int,
    val isSpotlight: Boolean = false,
    val isLatest: Boolean = false,
    val isTopAiring: Boolean = false,
    val releaseDay: String,
    val releaseTime: String,
    val genres: List<String>,
    val episodes: List<EpisodeItem>,
    val malId: Int? = null,
    val countryOfOrigin: String? = null,
    val studios: List<String> = emptyList(),
    val isAdult: Boolean = false
) {
    fun toSummary(): AnimeItem = AnimeItem(
        id = id,
        title = title,
        japaneseTitle = japaneseTitle,
        synopsis = synopsis,
        posterKey = posterKey,
        bannerKey = bannerKey,
        accentColor = accentColor,
        rating = rating,
        year = year,
        season = season,
        studio = studio,
        status = status,
        type = type,
        subEpisodes = subEpisodes,
        dubEpisodes = dubEpisodes,
        totalEpisodes = totalEpisodes,
        durationMinutes = durationMinutes,
        quality = quality,
        ageRating = ageRating,
        trendingRank = trendingRank,
        releaseDay = releaseDay,
        releaseTime = releaseTime,
        genres = genres,
        malId = malId,
        countryOfOrigin = countryOfOrigin,
        studios = studios,
        isAdult = isAdult
    )
}

@Immutable
@JsonClass(generateAdapter = true)
data class HomeSectionBlock(
    val id: String,
    val title: String,
    val items: List<AnimeItem>,
    val source: String = "",
    val seeAllKey: String = ""
)

@Immutable
@JsonClass(generateAdapter = true)
data class HomeFeedResponse(
    val spotlight: List<AnimeItem>,
    val trending: List<AnimeItem>,
    val latestEpisodes: List<AnimeItem>,
    val topAiring: List<AnimeItem>,
    val popularMovies: List<AnimeItem>,
    val genres: List<String>,
    val serverTimestamp: String,
    val top100Mal: List<AnimeItem> = emptyList(),
    val topTvSeries: List<AnimeItem> = emptyList(),
    val seasonalAnime: List<AnimeItem> = emptyList(),
    val seasonalTitle: String = "",
    val topUpcoming: List<AnimeItem> = emptyList(),
    val topOva: List<AnimeItem> = emptyList(),
    val topSpecials: List<AnimeItem> = emptyList(),
    val personalizedSuggestions: List<AnimeItem> = emptyList(),
    val customSections: List<HomeSectionBlock> = emptyList()
)

@Immutable
@JsonClass(generateAdapter = true)
data class CatalogResponse(
    val items: List<AnimeItem>,
    val totalCount: Int,
    val availableGenres: List<String>,
    val currentPage: Int = 1,
    val hasNextPage: Boolean = false
)

@Immutable
@JsonClass(generateAdapter = true)
data class AnimeDetailResponse(
    val anime: AnimeDetail,
    val related: List<AnimeItem>
)

@Immutable
@JsonClass(generateAdapter = true)
data class ScheduleSlot(
    val anime: AnimeItem,
    val episodeNumber: Int,
    val airTime: String,
    val isAired: Boolean
)

@Immutable
@JsonClass(generateAdapter = true)
data class ScheduleDay(
    val dayName: String,
    val shortName: String,
    val dateNumber: String = "",
    val dateIso: String = "",
    val slots: List<ScheduleSlot>
)

@Immutable
@JsonClass(generateAdapter = true)
data class ScheduleResponse(
    val days: List<ScheduleDay>
)

@Immutable
@JsonClass(generateAdapter = true)
data class StreamServer(
    val id: String,
    val name: String,
    val quality: String,
    val audioType: String,
    val latencyMs: Int,
    val kind: String = "hls",
    val url: String = "",
    val referer: String = "",
    val embedUrl: String? = null,
    val extraHeaders: Map<String, String> = emptyMap(),
    val providerId: String = "",
    val audioCode: String = "",
    val isAdult: Boolean = false,
    val playlistKey: String = ""
)

@Immutable
@JsonClass(generateAdapter = true)
data class SubtitleTrack(
    val language: String,
    val code: String,
    val sampleCue: String,
    val url: String = "",
    val providerId: String = "",
    val referer: String = "",
    val headers: Map<String, String> = emptyMap()
)

@Immutable
@JsonClass(generateAdapter = true)
data class EpisodeStreamResponse(
    val animeId: String,
    val animeTitle: String,
    val posterKey: String,
    val accentColor: String,
    val episodeNumber: Int,
    val episodeTitle: String,
    val durationSeconds: Int,
    val servers: List<StreamServer>,
    val subtitles: List<SubtitleTrack>,
    val prevEpisodeNumber: Int?,
    val nextEpisodeNumber: Int?,
    val totalAvailableEpisodes: Int,
    val introStartSeconds: Int? = null,
    val introEndSeconds: Int? = null,
    val outroStartSeconds: Int? = null,
    val outroEndSeconds: Int? = null,
    val recapStartSeconds: Int? = null,
    val recapEndSeconds: Int? = null,
    val malId: Int? = null,
    val fillerEpisodes: Set<Int> = emptySet(),
    val downloadedEpisodeNumbers: Set<Int> = emptySet(),
    val isFromDownloads: Boolean = false,
    val isResolutionComplete: Boolean = true
)

@Immutable
@JsonClass(generateAdapter = true)
data class SharedAnimeCard(
    val id: String,
    val title: String,
    val posterUrl: String = "",
    val type: String = "TV",
    val episodeTag: String? = null
)

@Immutable
@JsonClass(generateAdapter = true)
data class GifItem(
    val url: String,
    val label: String = "",
    val source: String = "nekos.best"
)

@Immutable
@JsonClass(generateAdapter = true)
data class MalCharacterItem(
    val id: Int,
    val name: String,
    val role: String = "",
    val imageUrl: String
)

@Immutable
@JsonClass(generateAdapter = true)
data class CommentReply(
    val id: String,
    val author: String,
    val avatarInitials: String,
    val content: String,
    val timeAgo: String,
    val likes: Int = 0,
    val gifUrl: String? = null,
    val replyToAuthor: String? = null,
    val userId: String? = null,
    val createdAtMs: Long = 0L,
    val avatarUrl: String? = null
)

@Immutable
@JsonClass(generateAdapter = true)
data class AnimeComment(
    val id: String,
    val author: String,
    val avatarInitials: String,
    val content: String,
    val timeAgo: String,
    val likes: Int,
    val episodeTag: String? = null,
    val replies: List<CommentReply> = emptyList(),
    val gifUrl: String? = null,
    val userId: String? = null,
    val createdAtMs: Long = 0L,
    val avatarUrl: String? = null
)

@Immutable
@JsonClass(generateAdapter = true)
data class LiveChatMessage(
    val id: String,
    val userId: String = "",
    val author: String,
    val avatarInitials: String,
    val content: String,
    val timeAgo: String = "Just now",
    val likes: Int = 0,
    val gifUrl: String? = null,
    val replyToId: String? = null,
    val replyToAuthor: String? = null,
    val replyToPreview: String? = null,
    val attachedAnime: SharedAnimeCard? = null,
    val createdAtMs: Long = 0L,
    val avatarUrl: String? = null
)

@Immutable
@JsonClass(generateAdapter = true)
data class CommentsResponse(
    val animeId: String,
    val totalCount: Int,
    val comments: List<AnimeComment>,
    val likedCommentIds: List<String> = emptyList()
)

@Immutable
@JsonClass(generateAdapter = true)
data class AppNotification(
    val id: String,
    val animeId: String,
    val title: String,
    val message: String,
    val posterKey: String,
    val timeAgo: String,
    val episodeBadge: String
)

@Immutable
@JsonClass(generateAdapter = true)
data class NotificationsResponse(
    val notifications: List<AppNotification>
)

@Immutable
@JsonClass(generateAdapter = true)
data class ServerErrorResponse(
    val code: Int,
    val error: String,
    val message: String
)

enum class WatchlistStatus(val label: String) {
    WATCHING("Watching"),
    PLAN_TO_WATCH("Plan to Watch"),
    COMPLETED("Completed")
}

enum class AudioType(val label: String) {
    SUB("Sub"),
    DUB("Dub")
}

enum class VideoQuality(val label: String) {
    AUTO("AUTO"),
    P1080("1080P"),
    P720("720P"),
    P480("480P"),
    P360("360P")
}

enum class ServerMode(val label: String, val description: String) {
    NORMAL("Normal (200 OK)", "Instant local JSON server responses"),
    SLOW_NETWORK("Slow Network (1.2s)", "Simulates mobile latency & loading skeletons"),
    EMPTY("Empty Catalog (200 OK)", "Simulates empty server payload for empty-state QA"),
    SERVER_ERROR("Server Error (500)", "Simulates backend failure & retry flow")
}

enum class SortOption(val label: String, val apiValue: String) {
    POPULARITY("Popularity", "popularity"),
    TRENDING("Trending", "trending"),
    RATING("Top Rated", "rating"),
    LATEST("Latest", "latest"),
    FAVORITES("Favorites", "favorites"),
    TITLE_AZ("A-Z", "title")
}

enum class VideoAspectMode(val label: String) {
    FIT("Fit"),
    FILL("Fill"),
    RATIO_16_9("16:9"),
    RATIO_4_3("4:3"),
    CENTER("Center"),
    BEST_FIT("Best Fit")
}

@Immutable
data class DetectedQualityOption(
    val label: String,
    val height: Int,
    val bandwidth: Long = 0L,
    val streamUrl: String = ""
)

@Immutable
data class DetectedAudioOption(
    val label: String,
    val audioType: String,
    val groupId: String = "",
    val language: String = "",
    val uri: String = ""
)

@Immutable
data class DetectedSubtitleOption(
    val id: String = "",
    val label: String,
    val language: String,
    val url: String = "",
    val providerId: String = "",
    val referer: String = "",
    val headers: Map<String, String> = emptyMap()
)

@Immutable
data class DownloadSubtitleRequest(
    val id: String,
    val label: String,
    val language: String,
    val url: String = "",
    val providerId: String = "",
    val referer: String = "",
    val headers: Map<String, String> = emptyMap()
)

@Immutable
data class StreamDownloadOptions(
    val servers: List<StreamServer> = emptyList(),
    val qualities: List<DetectedQualityOption> = emptyList(),
    val audioOptions: List<DetectedAudioOption> = emptyList(),
    val subtitles: List<DetectedSubtitleOption> = emptyList(),
    val selectedServerId: String = "",
    val isProbing: Boolean = false,
    val isValidatingSubtitles: Boolean = false
)

fun buildDetectedSubtitleId(url: String, language: String, providerId: String = ""): String {
    val cleanUrl = url.trim()
    if (cleanUrl.isBlank() && language.equals("off", ignoreCase = true)) return "SUB_OFF"
    val rawKey = if (cleanUrl.isNotBlank()) cleanUrl else "${providerId.lowercase()}|${language.lowercase()}"
    val hash = rawKey.hashCode().toUInt().toString(16)
    val prov = providerId.ifBlank { "dl" }.lowercase()
    return "DL_SUB_${prov}_$hash"
}

