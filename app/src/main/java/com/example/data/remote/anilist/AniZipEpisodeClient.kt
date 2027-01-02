package com.example.data.remote.anilist

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

data class AniZipEpisodeMeta(
    val episodeNumber: Int,
    val title: String,
    val airDate: String = "",
    val runtimeMinutes: Int? = null,
    val imageUrl: String = ""
)

data class AniZipMappingsResult(
    val malId: Int? = null,
    val episodes: Map<Int, AniZipEpisodeMeta> = emptyMap(),
    val fanartUrl: String? = null,
    val posterUrl: String? = null,
    val bannerUrl: String? = null,
    val logoUrl: String? = null
)

/**
 * Queries https://api.ani.zip/mappings?anilist_id={id} for episode titles, air dates,
 * MAL ID mapping, clear logo wordmarks, and high-res posters/banners/fanart.
 */
class AniZipEpisodeClient(
    private val client: OkHttpClient
) {
    private val cache = ConcurrentHashMap<Int, CachedResult>()
    private val malCache = ConcurrentHashMap<Int, CachedResult>()

    private data class CachedResult(
        val data: AniZipMappingsResult,
        val fetchedAtMs: Long
    )

    suspend fun fetchMappingsByMalId(malId: Int): AniZipMappingsResult = withContext(Dispatchers.IO) {
        if (malId <= 0) return@withContext AniZipMappingsResult()
        val now = System.currentTimeMillis()
        malCache[malId]?.let { cached ->
            if (now - cached.fetchedAtMs < CACHE_TTL_MS) return@withContext cached.data
        }
        val parsed = runCatching {
            val req = Request.Builder()
                .url("https://api.ani.zip/mappings?mal_id=$malId")
                .header("Accept", "application/json")
                .build()
            client.newBuilder()
                .callTimeout(5, TimeUnit.SECONDS)
                .build()
                .newCall(req)
                .execute()
                .use { resp ->
                    if (!resp.isSuccessful) return@use AniZipMappingsResult()
                    val body = resp.body?.string().orEmpty()
                    if (body.isBlank()) return@use AniZipMappingsResult()
                    parseMappingsJson(body)
                }
        }.getOrDefault(AniZipMappingsResult())

        if (parsed.episodes.isNotEmpty() ||
            parsed.malId != null ||
            !parsed.posterUrl.isNullOrBlank() ||
            !parsed.fanartUrl.isNullOrBlank() ||
            !parsed.bannerUrl.isNullOrBlank() ||
            !parsed.logoUrl.isNullOrBlank()
        ) {
            malCache[malId] = CachedResult(parsed, now)
        }
        parsed
    }

    suspend fun fetchMappings(anilistId: Int): AniZipMappingsResult = withContext(Dispatchers.IO) {
        if (anilistId <= 0) return@withContext AniZipMappingsResult()
        val now = System.currentTimeMillis()
        cache[anilistId]?.let { cached ->
            if (now - cached.fetchedAtMs < CACHE_TTL_MS) return@withContext cached.data
        }
        val parsed = runCatching {
            val req = Request.Builder()
                .url("https://api.ani.zip/mappings?anilist_id=$anilistId")
                .header("Accept", "application/json")
                .build()
            client.newBuilder()
                .callTimeout(5, TimeUnit.SECONDS)
                .build()
                .newCall(req)
                .execute()
                .use { resp ->
                    if (!resp.isSuccessful) return@use AniZipMappingsResult()
                    val body = resp.body?.string().orEmpty()
                    if (body.isBlank()) return@use AniZipMappingsResult()
                    parseMappingsJson(body)
                }
        }.getOrDefault(AniZipMappingsResult())

        if (parsed.episodes.isNotEmpty() ||
            parsed.malId != null ||
            !parsed.posterUrl.isNullOrBlank() ||
            !parsed.fanartUrl.isNullOrBlank() ||
            !parsed.bannerUrl.isNullOrBlank() ||
            !parsed.logoUrl.isNullOrBlank()
        ) {
            cache[anilistId] = CachedResult(parsed, now)
        }
        parsed
    }

    internal fun parseMappingsJson(raw: String): AniZipMappingsResult {
        val root = runCatching { JSONObject(raw) }.getOrNull() ?: return AniZipMappingsResult()
        val mappingsObj = root.optJSONObject("mappings")
        val malId = mappingsObj?.optInt("mal_id", 0)?.takeIf { it > 0 }
        var fanart: String? = null
        var poster: String? = null
        var banner: String? = null
        var logo: String? = null
        root.optJSONArray("images")?.let { arr ->
            for (i in 0 until arr.length()) {
                val imgObj = arr.optJSONObject(i) ?: continue
                val coverType = imgObj.optString("coverType")
                val url = imgObj.optString("url")
                    .takeIf { it.startsWith("http", ignoreCase = true) }
                    ?: continue
                when {
                    coverType.equals("Poster", ignoreCase = true) && poster == null -> poster = url
                    coverType.equals("Fanart", ignoreCase = true) && fanart == null -> fanart = url
                    coverType.equals("Banner", ignoreCase = true) && banner == null -> banner = url
                    (coverType.equals("ClearLogo", ignoreCase = true) ||
                        coverType.equals("Clearlogo", ignoreCase = true) ||
                        coverType.equals("Logo", ignoreCase = true)) && logo == null -> logo = url
                }
            }
        }
        val episodesObj = root.optJSONObject("episodes")
        val episodeMap = linkedMapOf<Int, AniZipEpisodeMeta>()
        if (episodesObj != null) {
            val keys = episodesObj.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                val epNum = key.toIntOrNull() ?: continue
                if (epNum <= 0) continue
                val epObj = episodesObj.optJSONObject(key) ?: continue
                val titleObj = epObj.optJSONObject("title")
                val epTitle = titleObj?.optString("en")?.takeIf { it.isNotBlank() }
                    ?: titleObj?.optString("x-jat")?.takeIf { it.isNotBlank() }
                    ?: titleObj?.optString("ja")?.takeIf { it.isNotBlank() }
                    ?: "Episode $epNum"
                val airDate = epObj.optString("airDate").takeIf { it.isNotBlank() }.orEmpty()
                val runtime = epObj.optInt("length", 0).takeIf { it > 0 }
                val imageUrl = epObj.optString("image")
                    .trim()
                    .takeIf { it.startsWith("http", ignoreCase = true) }
                    .orEmpty()
                episodeMap[epNum] = AniZipEpisodeMeta(
                    episodeNumber = epNum,
                    title = epTitle,
                    airDate = airDate,
                    runtimeMinutes = runtime,
                    imageUrl = imageUrl
                )
            }
        }
        return AniZipMappingsResult(
            malId = malId,
            episodes = episodeMap,
            fanartUrl = fanart,
            posterUrl = poster,
            bannerUrl = banner,
            logoUrl = logo
        )
    }

    private companion object {
        const val CACHE_TTL_MS = 6L * 60 * 60 * 1000
    }
}
