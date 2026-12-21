package com.example.data.testapi

import com.squareup.moshi.JsonClass

@JsonClass(generateAdapter = true)
data class AnifamGenreDto(
    val id: Long? = null,
    val slug: String? = null,
    val name: String? = null,
    val image: String? = null
)

@JsonClass(generateAdapter = true)
data class AnifamAnimeDto(
    val id: Long,
    val slug: String? = null,
    val title: String? = null,
    val title_jp: String? = null,
    val title_romaji: String? = null,
    val poster: String? = null,
    val banner: String? = null,
    val synopsis: String? = null,
    val type: String? = null,
    val sub: Int? = null,
    val dub: Int? = null,
    val eps: Int? = null,
    val rating: String? = null,
    val duration: String? = null,
    val status: String? = null,
    val score: Double? = null,
    val season: String? = null,
    val aired: String? = null,
    val studios: Any? = null,
    val genres: List<AnifamGenreDto>? = null,
    val recommended: List<AnifamAnimeDto>? = null,
    val related: List<AnifamAnimeDto>? = null,
    val episode_id: Long? = null,
    val episode_number: Int? = null
)

@JsonClass(generateAdapter = true)
data class AnifamTop10Dto(
    val today: List<AnifamAnimeDto>? = null,
    val week: List<AnifamAnimeDto>? = null,
    val month: List<AnifamAnimeDto>? = null
)

@JsonClass(generateAdapter = true)
data class AnifamHomeResponseDto(
    val spotlight: List<AnifamAnimeDto>? = null,
    val trending: List<AnifamAnimeDto>? = null,
    val latest: List<AnifamAnimeDto>? = null,
    val new_releases: List<AnifamAnimeDto>? = null,
    val top_airing: List<AnifamAnimeDto>? = null,
    val most_popular: List<AnifamAnimeDto>? = null,
    val completed: List<AnifamAnimeDto>? = null,
    val top_movies: List<AnifamAnimeDto>? = null,
    val top10: AnifamTop10Dto? = null
)

@JsonClass(generateAdapter = true)
data class AnifamEpisodeDto(
    val id: Long,
    val number: Int,
    val title: String? = null,
    val is_filler: Boolean? = null,
    val has_sub: Boolean? = null,
    val has_dub: Boolean? = null,
    val thumbnail: String? = null,
    val aired_at: String? = null
)

@JsonClass(generateAdapter = true)
data class AnifamEpisodeRangeDto(
    val from: Int? = null,
    val to: Int? = null
)

@JsonClass(generateAdapter = true)
data class AnifamEpisodesResponseDto(
    val data: List<AnifamEpisodeDto>? = null,
    val ranges: List<AnifamEpisodeRangeDto>? = null,
    val total: Int? = null,
    val last_page: Int? = null,
    val current_page: Int? = null
)

@JsonClass(generateAdapter = true)
data class AnifamPlayRequest(
    val track: String
)

@JsonClass(generateAdapter = true)
data class AnifamPlayQualityDto(
    val height: Int? = null,
    val bandwidth: Int? = null
)

@JsonClass(generateAdapter = true)
data class AnifamPlaySubtitleDto(
    val lang: String? = null,
    val label: String? = null,
    val url: String? = null,
    val default: Boolean? = null
)

@JsonClass(generateAdapter = true)
data class AnifamPlaySkipDto(
    val intro: List<Int>? = null,
    val outro: List<Int>? = null
)

@JsonClass(generateAdapter = true)
data class AnifamPlaySourceDto(
    val kind: String? = null,
    val server: String? = null,
    val server_id: Int? = null,
    val url: String? = null,
    val media_headers: Map<String, String>? = null,
    val qualities: List<AnifamPlayQualityDto>? = null,
    val subtitles: List<AnifamPlaySubtitleDto>? = null,
    val skip: AnifamPlaySkipDto? = null,
    val duration: Int? = null,
    val embed_url: String? = null
)

@JsonClass(generateAdapter = true)
data class AnifamPlayEpisodeRefDto(
    val id: Long? = null,
    val number: Int? = null
)

@JsonClass(generateAdapter = true)
data class AnifamPlayResponseDto(
    val episode_id: Long? = null,
    val track: String? = null,
    val tracks: List<String>? = null,
    val sources: List<AnifamPlaySourceDto>? = null,
    val next_episode: AnifamPlayEpisodeRefDto? = null,
    val prev_episode: AnifamPlayEpisodeRefDto? = null
)

@JsonClass(generateAdapter = true)
data class AnifamSearchMetaDto(
    val page: Int? = null,
    val per_page: Int? = null,
    val has_more: Boolean? = null,
    val total: Int? = null
)

@JsonClass(generateAdapter = true)
data class AnifamSearchSuggestResponseDto(
    val data: List<AnifamAnimeDto>? = null,
    val items: List<AnifamAnimeDto>? = null,
    val results: List<AnifamAnimeDto>? = null,
    val meta: AnifamSearchMetaDto? = null
) {
    fun resolvedItems(): List<AnifamAnimeDto> = data ?: items ?: results ?: emptyList()
}

@JsonClass(generateAdapter = true)
data class AnifamScheduleDayDto(
    val date: String? = null,
    val label: String? = null
)

@JsonClass(generateAdapter = true)
data class AnifamScheduleItemDto(
    val time: String? = null,
    val airing_at: String? = null,
    val episode_number: Int? = null,
    val id: Long,
    val slug: String? = null,
    val title: String? = null,
    val title_jp: String? = null,
    val title_romaji: String? = null,
    val poster: String? = null,
    val type: String? = null,
    val sub: Int? = null,
    val dub: Int? = null,
    val eps: Int? = null,
    val rating: String? = null,
    val duration: String? = null,
    val status: String? = null,
    val score: Double? = null
)

@JsonClass(generateAdapter = true)
data class AnifamScheduleResponseDto(
    val date: String? = null,
    val days: List<AnifamScheduleDayDto>? = null,
    val items: List<AnifamScheduleItemDto>? = null
)

