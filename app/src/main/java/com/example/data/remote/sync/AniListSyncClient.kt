package com.example.data.remote.sync

import com.example.data.model.AnimeItem
import com.example.data.model.WatchlistStatus
import com.example.data.remote.anilist.AniListGraphQlClient
import com.example.data.remote.anilist.AniListMapper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

data class AniListViewerProfile(
    val id: Int,
    val name: String
)

data class AniListImportedEntry(
    val anime: AnimeItem,
    val status: WatchlistStatus,
    val progress: Int
)

/**
 * Supports AniList OAuth token verification, username/viewer MediaListCollection import,
 * and automatic progress/status mutation via SaveMediaListEntry.
 */
class AniListSyncClient(
    private val aniListClient: AniListGraphQlClient
) {
    suspend fun fetchViewerProfile(accessToken: String): AniListViewerProfile = withContext(Dispatchers.IO) {
        val clean = accessToken.trim().removePrefix("Bearer ").trim()
        require(clean.isNotBlank()) { "AniList token cannot be empty." }
        val gql = """
            query {
              Viewer {
                id
                name
              }
            }
        """.trimIndent()
        val root = aniListClient.postGraphQl(gql, authToken = clean)
        val viewer = root.optJSONObject("data")?.optJSONObject("Viewer")
            ?: error("Could not verify AniList account token.")
        val id = viewer.optInt("id", 0)
        val name = viewer.optString("name").takeIf { it.isNotBlank() } ?: "AniList User"
        require(id > 0) { "Invalid AniList Viewer ID returned." }
        AniListViewerProfile(id = id, name = name)
    }

    suspend fun fetchUserAnimeList(
        username: String? = null,
        userId: Int? = null,
        accessToken: String? = null
    ): List<AniListImportedEntry> = withContext(Dispatchers.IO) {
        val cleanUser = username?.trim()?.takeIf { it.isNotBlank() }
        val validUserId = userId?.takeIf { it > 0 }
        require(cleanUser != null || validUserId != null) {
            "Enter an AniList username or link an AniList token first."
        }
        val gql = """
            query (${'$'}userId: Int, ${'$'}userName: String) {
              MediaListCollection(
                userId: ${'$'}userId,
                userName: ${'$'}userName,
                type: ANIME,
                status_in: [CURRENT, REPEATING, PLANNING, PAUSED, COMPLETED, DROPPED]
              ) {
                lists {
                  status
                  entries {
                    progress
                    status
                    media {
                      id
                      idMal
                      title { romaji english native userPreferred }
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
                      isAdult
                      countryOfOrigin
                      genres
                      studios(isMain: true) { nodes { id name isAnimationStudio } }
                      nextAiringEpisode { episode airingAt timeUntilAiring }
                      startDate { year month day }
                    }
                  }
                }
              }
            }
        """.trimIndent()

        val vars = JSONObject().apply {
            validUserId?.let { put("userId", it) }
            if (validUserId == null && cleanUser != null) {
                put("userName", cleanUser)
            }
        }
        val root = aniListClient.postGraphQl(gql, vars, authToken = accessToken)
        val lists = root.optJSONObject("data")
            ?.optJSONObject("MediaListCollection")
            ?.optJSONArray("lists")
            ?: error("No AniList anime list found.")

        val entries = mutableListOf<AniListImportedEntry>()
        for (i in 0 until lists.length()) {
            val listObj = lists.optJSONObject(i) ?: continue
            val arr = listObj.optJSONArray("entries") ?: continue
            for (j in 0 until arr.length()) {
                val entryObj = arr.optJSONObject(j) ?: continue
                val mediaObj = entryObj.optJSONObject("media") ?: continue
                val anime = AniListMapper.parseMediaSummary(mediaObj)
                val statusStr = entryObj.optString("status")
                val progress = entryObj.optInt("progress", 0).coerceAtLeast(0)
                entries += AniListImportedEntry(
                    anime = anime,
                    status = mapAniListStatus(statusStr),
                    progress = progress
                )
            }
        }
        entries.distinctBy { it.anime.id }
    }

    suspend fun saveMediaListEntry(
        accessToken: String,
        mediaId: Int,
        status: WatchlistStatus? = null,
        progress: Int? = null
    ) = withContext(Dispatchers.IO) {
        val cleanToken = accessToken.trim().removePrefix("Bearer ").trim()
        if (cleanToken.isBlank() || mediaId <= 0) return@withContext
        val gql = """
            mutation (${'$'}mediaId: Int, ${'$'}status: MediaListStatus, ${'$'}progress: Int) {
              SaveMediaListEntry(mediaId: ${'$'}mediaId, status: ${'$'}status, progress: ${'$'}progress) {
                id
                status
                progress
              }
            }
        """.trimIndent()
        val vars = JSONObject().apply {
            put("mediaId", mediaId)
            status?.let { put("status", toAniListStatusEnum(it)) }
            progress?.let { put("progress", it.coerceAtLeast(0)) }
        }
        runCatching { aniListClient.postGraphQl(gql, vars, authToken = cleanToken) }
    }

    internal fun mapAniListStatus(raw: String): WatchlistStatus = when (raw.uppercase()) {
        "COMPLETED" -> WatchlistStatus.COMPLETED
        "PLANNING" -> WatchlistStatus.PLAN_TO_WATCH
        else -> WatchlistStatus.WATCHING
    }

    internal fun toAniListStatusEnum(status: WatchlistStatus): String = when (status) {
        WatchlistStatus.WATCHING -> "CURRENT"
        WatchlistStatus.PLAN_TO_WATCH -> "PLANNING"
        WatchlistStatus.COMPLETED -> "COMPLETED"
    }
}
