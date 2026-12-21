package com.anilili.data.remote

import com.anilili.data.model.CoverImage
import com.anilili.data.model.FuzzyDate
import com.anilili.data.model.Media
import com.anilili.data.model.MediaTitle
import com.example.data.remote.anilist.AniListGraphQlClient

/**
 * Lean AniList client that delegates lookups to the host app's [AniListGraphQlClient]
 * without pulling in account/auth/OAuth code.
 */
class AniListClient(
    private val delegate: () -> AniListGraphQlClient? = { null },
) {
    suspend fun animeInfo(id: Int): Media? {
        val client = delegate() ?: return null
        val detail = runCatching { client.fetchAnimeDetail("al_$id").anime }.getOrNull() ?: return null
        val anilistId = detail.id.removePrefix("al_").toIntOrNull() ?: id
        return Media(
            id = anilistId,
            idMal = detail.malId,
            title = MediaTitle(
                romaji = detail.title,
                english = detail.title.takeIf { it.isNotBlank() },
                native = detail.japaneseTitle.takeIf { it.isNotBlank() },
            ),
            format = detail.type.takeIf { it.isNotBlank() }?.uppercase(),
            episodes = detail.totalEpisodes.takeIf { it > 0 },
            status = detail.status.takeIf { it.isNotBlank() }?.uppercase(),
            seasonYear = detail.year.takeIf { it > 0 },
            coverImage = CoverImage(
                extraLarge = detail.posterKey.takeIf { it.isNotBlank() },
                large = detail.posterKey.takeIf { it.isNotBlank() },
            ),
            bannerImage = detail.bannerKey.takeIf { it.isNotBlank() },
            genres = detail.genres,
            isAdult = detail.ageRating.startsWith("Rx", ignoreCase = true) ||
                detail.genres.any { it.equals("Hentai", ignoreCase = true) },
        )
    }
}
