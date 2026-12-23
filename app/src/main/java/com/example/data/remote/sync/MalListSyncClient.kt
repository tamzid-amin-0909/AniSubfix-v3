package com.example.data.remote.sync

import com.example.data.local.WatchProgressEntity
import com.example.data.local.WatchlistEntity
import com.example.data.model.AnimeItem
import com.example.data.model.WatchlistStatus
import com.example.data.remote.anilist.AniListGraphQlClient
import com.example.data.remote.anilist.AniListMapper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

data class MalImportedEntry(
    val anime: AnimeItem,
    val status: WatchlistStatus,
    val watchedEpisodes: Int
)

/**
 * Imports public MyAnimeList anime lists via MAL load.json and resolves them
 * cleanly into AniList media records, plus builds standards-compliant MAL XML/JSON/TEXT exports.
 */
class MalListSyncClient(
    private val client: OkHttpClient,
    private val aniListClient: AniListGraphQlClient
) {
    private data class RawMalRow(
        val malId: Int,
        val title: String,
        val statusCode: Int,
        val watchedEpisodes: Int
    )

    suspend fun fetchPublicUserList(username: String): List<MalImportedEntry> = withContext(Dispatchers.IO) {
        val cleanUser = username.trim()
        require(cleanUser.isNotBlank()) { "Please enter a valid MAL username." }

        val rawRows = fetchFromMalLoadJson(cleanUser)
        if (rawRows.isEmpty()) {
            error("No anime found for MAL user '$cleanUser' (make sure the list is public).")
        }

        val malIds = rawRows.map { it.malId }.distinct().take(MAX_IMPORT_ITEMS)
        val aniListMedia = aniListClient.fetchMediaByMalIds(malIds)
        val byMalId = aniListMedia.mapNotNull { item ->
            item.malId?.let { it to item }
        }.toMap()

        rawRows.mapNotNull { row ->
            val matched = byMalId[row.malId] ?: return@mapNotNull null
            MalImportedEntry(
                anime = matched,
                status = mapMalStatusCode(row.statusCode),
                watchedEpisodes = row.watchedEpisodes.coerceAtLeast(0)
            )
        }.distinctBy { it.anime.id }
    }

    private fun fetchFromMalLoadJson(username: String): List<RawMalRow> {
        val encodedUser = URLEncoder.encode(username, "UTF-8")
        val rows = mutableListOf<RawMalRow>()
        for (page in 0 until 3) {
            val offset = page * 300
            val url = "https://myanimelist.net/animelist/$encodedUser/load.json?offset=$offset&status=7"
            val req = Request.Builder()
                .url(url)
                .header("Accept", "application/json")
                .header("Referer", "https://myanimelist.net/animelist/$encodedUser")
                .header("User-Agent", USER_AGENT)
                .build()
            val body = runCatching {
                client.newBuilder()
                    .callTimeout(10, TimeUnit.SECONDS)
                    .build()
                    .newCall(req)
                    .execute()
                    .use { resp ->
                        if (!resp.isSuccessful) return@use ""
                        resp.body?.string().orEmpty()
                    }
            }.getOrDefault("")

            if (body.isBlank() || !body.trimStart().startsWith("[")) break
            val arr = runCatching { JSONArray(body) }.getOrNull() ?: break
            if (arr.length() == 0) break
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val malId = obj.optInt("anime_id", 0)
                if (malId <= 0) continue
                rows += RawMalRow(
                    malId = malId,
                    title = obj.optString("anime_title"),
                    statusCode = obj.optInt("status", 6),
                    watchedEpisodes = obj.optInt("num_watched_episodes", 0)
                )
            }
            if (arr.length() < 300) break
        }
        return rows
    }

    suspend fun resolveMalIdsForExport(watchlist: List<WatchlistEntity>): Map<String, Int> {
        val missingIds = watchlist.mapNotNull { entry ->
            if (AniListMapper.getCachedMalId(entry.animeId) != null) null
            else entry.animeId.toIntOrNull()
        }
        if (missingIds.isNotEmpty()) {
            aniListClient.fetchMediaByIds(missingIds)
        }
        return watchlist.mapNotNull { entry ->
            val malId = AniListMapper.getCachedMalId(entry.animeId) ?: return@mapNotNull null
            entry.animeId to malId
        }.toMap()
    }

    fun buildExportPayload(
        format: String,
        watchlist: List<WatchlistEntity>,
        progressByAnimeId: Map<String, WatchProgressEntity>,
        malIdsByAnimeId: Map<String, Int>
    ): String {
        if (watchlist.isEmpty()) {
            return when (format.uppercase()) {
                "JSON" -> "[]"
                "XML" -> "<myanimelist>\n  <myinfo><user_export_type>1</user_export_type></myinfo>\n</myanimelist>"
                else -> "No titles currently in My List."
            }
        }
        return when (format.uppercase()) {
            "JSON" -> {
                val arr = JSONArray()
                watchlist.forEach { entry ->
                    val malId = malIdsByAnimeId[entry.animeId] ?: AniListMapper.getCachedMalId(entry.animeId)
                    val watched = progressByAnimeId[entry.animeId]?.episodeNumber ?: 0
                    arr.put(
                        JSONObject().apply {
                            put("anilist_id", entry.animeId)
                            if (malId != null) put("mal_id", malId)
                            put("title", entry.title)
                            put("status", entry.status)
                            put("watched_episodes", watched)
                            put(
                                "url",
                                if (malId != null) "https://myanimelist.net/anime/$malId"
                                else "https://anilist.co/anime/${entry.animeId}"
                            )
                        }
                    )
                }
                arr.toString(2)
            }
            "XML" -> buildString {
                append("<myanimelist>\n")
                append("  <myinfo>\n")
                append("    <user_export_type>1</user_export_type>\n")
                append("    <user_total_anime>${watchlist.size}</user_total_anime>\n")
                append("  </myinfo>\n")
                watchlist.forEach { entry ->
                    val malId = malIdsByAnimeId[entry.animeId] ?: AniListMapper.getCachedMalId(entry.animeId) ?: 0
                    val watched = progressByAnimeId[entry.animeId]?.episodeNumber ?: 0
                    val malStatus = toMalXmlStatus(entry.status)
                    val safeTitle = entry.title.replace("]]>", "]]&gt;")
                    append("  <anime>\n")
                    append("    <series_animedb_id>$malId</series_animedb_id>\n")
                    append("    <series_title><![CDATA[$safeTitle]]></series_title>\n")
                    append("    <series_episodes>${entry.totalEpisodes}</series_episodes>\n")
                    append("    <my_watched_episodes>$watched</my_watched_episodes>\n")
                    append("    <my_status>$malStatus</my_status>\n")
                    append("    <update_on_import>1</update_on_import>\n")
                    append("  </anime>\n")
                }
                append("</myanimelist>")
            }
            else -> watchlist.joinToString("\n") { entry ->
                val malId = malIdsByAnimeId[entry.animeId] ?: AniListMapper.getCachedMalId(entry.animeId)
                val url = if (malId != null) {
                    "https://myanimelist.net/anime/$malId"
                } else {
                    "https://anilist.co/anime/${entry.animeId}"
                }
                "$url — ${entry.title} (${toMalXmlStatus(entry.status)})"
            }
        }
    }

    internal fun mapMalStatusCode(code: Int): WatchlistStatus = when (code) {
        2 -> WatchlistStatus.COMPLETED
        6 -> WatchlistStatus.PLAN_TO_WATCH
        else -> WatchlistStatus.WATCHING
    }

    private fun toMalXmlStatus(status: String): String = when (status.uppercase()) {
        "COMPLETED" -> "Completed"
        "PLAN_TO_WATCH" -> "Plan to Watch"
        else -> "Watching"
    }

    private companion object {
        const val USER_AGENT = "AniLab/1.1.7 (Android)"
        const val MAX_IMPORT_ITEMS = 250
    }
}
