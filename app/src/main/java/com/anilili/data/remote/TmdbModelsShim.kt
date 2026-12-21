package com.anilili.data.remote

data class TmdbRef(
    val id: Int,
    val type: String? = null,
)

data class TvdbRef(
    val id: Int,
    val season: Int? = null,
)

data class TmdbSeasonSummary(
    val season_number: Int,
    val episode_count: Int,
    val air_date: String? = null,
)

fun pickSeason(
    seasons: List<TmdbSeasonSummary>,
    wantedEpisodes: Int?,
    wantedYear: Int?,
): TmdbSeasonSummary? {
    val candidates = seasons.filter { it.season_number > 0 }
    if (candidates.isEmpty()) return null
    val exactMatch = if (wantedEpisodes != null) {
        candidates.filter { it.episode_count == wantedEpisodes }
    } else {
        emptyList()
    }
    if (exactMatch.size == 1) return exactMatch.first()
    if (wantedYear != null) {
        val byYear = (exactMatch.ifEmpty { candidates }).firstOrNull {
            it.air_date?.take(4)?.toIntOrNull() == wantedYear
        }
        if (byYear != null) return byYear
    }
    return exactMatch.firstOrNull()
}
