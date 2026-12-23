package com.example.data.remote.anilist

import com.anilili.data.AppGraph
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap

/**
 * Resolves filler episode numbers using the exact AniLife/AniLili pipeline:
 *
 * 1. Primary: `KonohaClient.fillerIndex()` (`data/filler-index.json` on jsDelivr), keyed by
 *    AniList ID. A title present with an empty array `[]` is an authoritative "no filler" answer.
 * 2. Fallback: Miruro catalog `canon_type` (`PipeClient.getFillerEpisodes`), marking only exact
 *    `filler` episodes (never `mixed_canon/filler`).
 */
internal class FillerEpisodeResolver(
    private val client: OkHttpClient
) {
    private val perTitleCache = ConcurrentHashMap<String, Pair<Long, Set<Int>>>()
    @Volatile private var directIndexMemo: Pair<Long, Map<Int, Set<Int>>>? = null

    fun peekCached(aniListId: Int?, malId: Int?): Set<Int>? {
        val now = System.currentTimeMillis()
        cacheKey(aniListId, malId)?.let { key ->
            perTitleCache[key]?.takeIf { now - it.first < TITLE_CACHE_TTL_MS }?.let { return it.second }
        }
        val alId = aniListId?.takeIf { it > 0 } ?: return null
        directIndexMemo?.takeIf { now - it.first < INDEX_MEMO_MS }?.second?.let { idx ->
            if (idx.containsKey(alId)) return idx[alId].orEmpty()
        }
        return null
    }

    suspend fun resolve(aniListId: Int?, malId: Int?): Set<Int> {
        val key = cacheKey(aniListId, malId)
        val now = System.currentTimeMillis()
        if (key != null) {
            perTitleCache[key]?.takeIf { now - it.first < TITLE_CACHE_TTL_MS }?.let { return it.second }
        }

        val resolvedAniListId = resolveAniListId(aniListId, malId)

        // 1. Primary source: AniLife/AniLili Konoha filler-index.json (keyed by AniList ID).
        if (resolvedAniListId != null && resolvedAniListId > 0) {
            val index = fetchFillerIndex()
            val fromIndex = lookupInIndex(index, resolvedAniListId)
            if (fromIndex != null) {
                storeCache(resolvedAniListId, malId, fromIndex)
                return fromIndex
            }
        }

        // 2. Fallback source: AniLife/AniLili Miruro catalog canon_type ("filler" only).
        if (AppGraph.isReady && ((resolvedAniListId ?: 0) > 0 || (malId ?: 0) > 0)) {
            val fromMiruro = withTimeoutOrNull(MIRURO_TIMEOUT_MS) {
                runCatching {
                    AppGraph.pipe.getFillerEpisodes(
                        anilistId = resolvedAniListId ?: 0,
                        malId = malId
                    )
                }.getOrNull()
            }
            if (fromMiruro != null) {
                storeCache(resolvedAniListId, malId, fromMiruro)
                return fromMiruro
            }
        }

        return emptySet()
    }

    private suspend fun resolveAniListId(aniListId: Int?, malId: Int?): Int? {
        if (aniListId != null && aniListId > 0) return aniListId
        if (malId == null || malId <= 0) return null
        if (!AppGraph.isReady) return null
        return withTimeoutOrNull(ID_MAP_TIMEOUT_MS) {
            runCatching { AppGraph.konoha.resolveAnilistIdFromMal(malId) }.getOrNull()
        }
    }

    private suspend fun fetchFillerIndex(): Map<Int, Set<Int>>? {
        if (AppGraph.isReady) {
            val fromKonoha = withTimeoutOrNull(INDEX_TIMEOUT_MS) {
                runCatching { AppGraph.konoha.fillerIndex() }.getOrNull()
            }
            if (fromKonoha != null && fromKonoha.isNotEmpty()) {
                directIndexMemo = System.currentTimeMillis() to fromKonoha
                return fromKonoha
            }
        }

        val now = System.currentTimeMillis()
        directIndexMemo?.takeIf { now - it.first < INDEX_MEMO_MS }?.let { return it.second }

        val direct = withTimeoutOrNull(INDEX_TIMEOUT_MS) {
            withContext(Dispatchers.IO) {
                runCatching {
                    val req = Request.Builder()
                        .url(FILLER_INDEX_URL)
                        .header("Accept", "application/json")
                        .build()
                    client.newCall(req).execute().use { resp ->
                        if (!resp.isSuccessful) return@use null
                        val body = resp.body?.string().orEmpty()
                        if (body.length > MAX_FILLER_INDEX_BYTES) return@use null
                        parseFillerIndexJson(body)
                    }
                }.getOrNull()
            }
        }
        if (direct != null && direct.isNotEmpty()) {
            directIndexMemo = now to direct
        }
        return direct
    }

    private fun storeCache(aniListId: Int?, malId: Int?, fillers: Set<Int>) {
        val ts = System.currentTimeMillis()
        if (aniListId != null && aniListId > 0) {
            perTitleCache["al:$aniListId"] = ts to fillers
        }
        if (malId != null && malId > 0) {
            perTitleCache["mal:$malId"] = ts to fillers
        }
    }

    private fun cacheKey(aniListId: Int?, malId: Int?): String? = when {
        aniListId != null && aniListId > 0 -> "al:$aniListId"
        malId != null && malId > 0 -> "mal:$malId"
        else -> null
    }

    companion object {
        private const val KONOHA_DATA_BASE =
            "https://cdn.jsdelivr.net/gh/anilifecommunity/media-index@main/data"
        private const val MAX_FILLER_INDEX_BYTES = 2_000_000L
        const val FILLER_INDEX_URL = "$KONOHA_DATA_BASE/filler-index.json"
        private const val INDEX_MEMO_MS = 60L * 60 * 1000L
        private const val TITLE_CACHE_TTL_MS = 6L * 60 * 60 * 1000L
        private const val INDEX_TIMEOUT_MS = 4_000L
        private const val ID_MAP_TIMEOUT_MS = 2_000L
        private const val MIRURO_TIMEOUT_MS = 3_500L

        /**
         * Returns the authoritative filler set when [aniListId] exists in [index] (including an
         * empty set when the title was verified to have zero fillers), or `null` when absent so
         * callers fall back to Miruro `canon_type`.
         */
        internal fun lookupInIndex(index: Map<Int, Set<Int>>?, aniListId: Int): Set<Int>? {
            if (index.isNullOrEmpty() || aniListId <= 0) return null
            if (!index.containsKey(aniListId)) return null
            return index[aniListId].orEmpty()
        }

        /** Parses `{"v":1,"titles":{"20":[26,97,...],"154587":[]}}` matching KonohaClient. */
        internal fun parseFillerIndexJson(raw: String): Map<Int, Set<Int>> {
            if (raw.isBlank()) return emptyMap()
            return runCatching {
                val root = JSONObject(raw)
                val titles = root.optJSONObject("titles") ?: return@runCatching emptyMap()
                val out = HashMap<Int, Set<Int>>(titles.length())
                val keys = titles.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    val id = key.toIntOrNull()?.takeIf { it > 0 } ?: continue
                    val arr = titles.optJSONArray(key) ?: continue
                    if (arr.length() == 0) {
                        out[id] = emptySet()
                    } else {
                        val set = LinkedHashSet<Int>(arr.length())
                        for (i in 0 until arr.length()) {
                            val ep = arr.optInt(i, 0)
                            if (ep > 0) set.add(ep)
                        }
                        out[id] = set
                    }
                }
                out
            }.getOrDefault(emptyMap())
        }
    }
}
