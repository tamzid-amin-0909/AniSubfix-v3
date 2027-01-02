package com.example.data.remote

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

data class AniListHomeSectionConfig(
    val field: String,
    val displayName: String,
    val seeAllKey: String = "",
    val isLatestSchedule: Boolean = false
)

data class AniListHomeConfig(
    val query: String = "",
    val sections: List<AniListHomeSectionConfig> = emptyList()
)

data class MalHomeSectionConfig(
    val id: String,
    val displayName: String,
    val url: String = "",
    val rankingType: String = "",
    val limit: Int = 18,
    val seeAllKey: String = "",
    val requiresAuth: Boolean = false,
    val isSeasonal: Boolean = false
)

data class MalHomeConfig(
    val sections: List<MalHomeSectionConfig> = emptyList()
)

/**
 * Parses and caches remote home feed definitions served from
 * https://anilab-server.pages.dev/anilist.json and mal.json.
 */
object RemoteHomeConfigParser {

    fun parseAniListConfig(rawJson: String?): AniListHomeConfig? {
        if (rawJson.isNullOrBlank()) return null
        return runCatching {
            val root = JSONObject(rawJson)
            val query = root.optString("query").trim()
            val sectionsArr = root.optJSONArray("sections") ?: JSONArray()
            val sections = buildList {
                for (i in 0 until sectionsArr.length()) {
                    val obj = sectionsArr.optJSONObject(i) ?: continue
                    val field = obj.optString("field")
                        .ifBlank { obj.optString("id") }
                        .ifBlank { obj.optString("key") }
                        .trim()
                    val displayName = obj.optString("displayName")
                        .ifBlank { obj.optString("title") }
                        .ifBlank { obj.optString("name") }
                        .trim()
                    if (field.isEmpty() || displayName.isEmpty()) continue
                    val seeAllKey = obj.optString("seeAllKey")
                        .ifBlank { obj.optString("categoryKey") }
                        .trim()
                    val isSchedule = obj.optBoolean("isLatestSchedule", false) ||
                        field.equals("latestSchedules", ignoreCase = true) ||
                        obj.optString("type").equals("airingSchedules", ignoreCase = true)
                    add(
                        AniListHomeSectionConfig(
                            field = field,
                            displayName = displayName,
                            seeAllKey = seeAllKey,
                            isLatestSchedule = isSchedule
                        )
                    )
                }
            }
            if (query.isEmpty() && sections.isEmpty()) null
            else AniListHomeConfig(query = query, sections = sections)
        }.getOrNull()
    }

    fun parseMalConfig(rawJson: String?): MalHomeConfig? {
        if (rawJson.isNullOrBlank()) return null
        return runCatching {
            val root = JSONObject(rawJson)
            val sectionsArr = root.optJSONArray("sections") ?: JSONArray()
            val sections = buildList {
                for (i in 0 until sectionsArr.length()) {
                    val obj = sectionsArr.optJSONObject(i) ?: continue
                    val id = obj.optString("id")
                        .ifBlank { obj.optString("key") }
                        .ifBlank { obj.optString("rankingType") }
                        .ifBlank { obj.optString("ranking_type") }
                        .trim()
                    val displayName = obj.optString("displayName")
                        .ifBlank { obj.optString("title") }
                        .ifBlank { obj.optString("name") }
                        .trim()
                    if (displayName.isEmpty()) continue
                    val url = obj.optString("url")
                        .ifBlank { obj.optString("query") }
                        .trim()
                    val rankingType = obj.optString("rankingType")
                        .ifBlank { obj.optString("ranking_type") }
                        .trim()
                    val isSeasonal = obj.optBoolean("isSeasonal", false) ||
                        id.equals("seasonal", ignoreCase = true) ||
                        id.equals("seasonalAnime", ignoreCase = true)
                    if (url.isEmpty() && rankingType.isEmpty() && !isSeasonal && !obj.optBoolean("requiresAuth", false)) {
                        continue
                    }
                    val safeId = id.ifBlank { displayName.lowercase().replace(Regex("[^a-z0-9]+"), "_") }
                    val limit = obj.optInt("limit", 18).coerceIn(1, 50)
                    val seeAllKey = obj.optString("seeAllKey")
                        .ifBlank { obj.optString("categoryKey") }
                        .trim()
                    val requiresAuth = obj.optBoolean("requiresAuth", false) ||
                        url.contains("/anime/suggestions", ignoreCase = true)
                    add(
                        MalHomeSectionConfig(
                            id = safeId,
                            displayName = displayName,
                            url = url,
                            rankingType = rankingType,
                            limit = limit,
                            seeAllKey = seeAllKey,
                            requiresAuth = requiresAuth,
                            isSeasonal = isSeasonal
                        )
                    )
                }
            }
            if (sections.isEmpty()) null else MalHomeConfig(sections = sections)
        }.getOrNull()
    }

    fun normalizeSectionMatchKey(displayName: String): String =
        displayName.trim().lowercase().replace(Regex("\\s+"), " ")
}

class RemoteHomeConfigRepository(
    private val remoteConfigService: RemoteConfigService
) {
    @Volatile private var cachedAniList: Pair<Long, AniListHomeConfig>? = null
    @Volatile private var cachedMal: Pair<Long, MalHomeConfig>? = null

    fun peekAniListConfig(): AniListHomeConfig? = cachedAniList?.second
    fun peekMalConfig(): MalHomeConfig? = cachedMal?.second

    suspend fun fetchAniListConfig(
        overrideUrl: String? = null,
        forceRefresh: Boolean = false
    ): AniListHomeConfig? = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        if (!forceRefresh) {
            cachedAniList?.let { (ts, cfg) ->
                if (now - ts < CACHE_TTL_MS) return@withContext cfg
            }
        }
        val targetUrl = overrideUrl?.trim()?.takeIf { it.startsWith("http", true) }
            ?: AniLabLinks.ANILIST_CONFIG_URL
        val parsed = RemoteHomeConfigParser.parseAniListConfig(
            remoteConfigService.fetchRawJson(targetUrl)
        )
        if (parsed != null) {
            cachedAniList = now to parsed
        }
        parsed ?: cachedAniList?.second
    }

    suspend fun fetchMalConfig(
        overrideUrl: String? = null,
        forceRefresh: Boolean = false
    ): MalHomeConfig? = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        if (!forceRefresh) {
            cachedMal?.let { (ts, cfg) ->
                if (now - ts < CACHE_TTL_MS) return@withContext cfg
            }
        }
        val targetUrl = overrideUrl?.trim()?.takeIf { it.startsWith("http", true) }
            ?: AniLabLinks.MAL_CONFIG_URL
        val parsed = RemoteHomeConfigParser.parseMalConfig(
            remoteConfigService.fetchRawJson(targetUrl)
        )
        if (parsed != null) {
            cachedMal = now to parsed
        }
        parsed ?: cachedMal?.second
    }

    private companion object {
        const val CACHE_TTL_MS = 10L * 60 * 1000L
    }
}
