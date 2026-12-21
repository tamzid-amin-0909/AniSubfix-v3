package com.example.data.remote.providers

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.util.concurrent.TimeUnit
import kotlin.math.abs

/**
 * Fetches community-submitted intro, outro, and recap timestamps from https://api.aniskip.com/v2.
 */
class AniSkipClient(
    private val client: OkHttpClient
) {
    private data class Segment(
        val type: String,
        val start: Double,
        val end: Double,
        val episodeLength: Double?
    )

    suspend fun fetchSkipTimes(
        malId: Int?,
        episodeNumber: Int,
        episodeLengthSeconds: Int = 1440
    ): ProviderSkipCandidate? = withContext(Dispatchers.IO) {
        if (malId == null || malId <= 0 || episodeNumber <= 0) return@withContext null
        val requestedLen = episodeLengthSeconds.coerceAtLeast(60).toDouble()
        val segments = runCatching { querySegments(malId, episodeNumber, requestedLen, ALL_TYPES) }
            .getOrNull()
            ?: runCatching { querySegments(malId, episodeNumber, requestedLen, CORE_TYPES) }.getOrNull()
            ?: return@withContext null
        if (segments.isEmpty()) return@withContext null
        val op = pickSegment(segments, "op", "mixed-op", requestedLen)
        val ed = pickSegment(segments, "ed", "mixed-ed", requestedLen)
        val recap = pickSegment(segments, "recap", "recap", requestedLen)
        if (op == null && ed == null && recap == null) return@withContext null
        ProviderSkipCandidate(
            introStart = op?.start?.toInt(),
            introEnd = op?.end?.toInt(),
            outroStart = ed?.start?.toInt(),
            outroEnd = ed?.end?.toInt(),
            recapStart = recap?.start?.toInt(),
            recapEnd = recap?.end?.toInt()
        )
    }

    private fun querySegments(
        malId: Int,
        episode: Int,
        episodeLength: Double,
        types: List<String>
    ): List<Segment> {
        val url = "https://api.aniskip.com/v2/skip-times/$malId/$episode".toHttpUrl().newBuilder()
            .apply { types.forEach { addQueryParameter("types[]", it) } }
            .addQueryParameter("episodeLength", episodeLength.toString())
            .build()
        val req = Request.Builder()
            .url(url)
            .header("Accept", "application/json")
            .build()
        client.newBuilder()
            .callTimeout(3, TimeUnit.SECONDS)
            .build()
            .newCall(req)
            .execute()
            .use { resp ->
                if (resp.code == 404 || !resp.isSuccessful) return emptyList()
                val body = resp.body?.string().orEmpty()
                if (body.isBlank()) return emptyList()
                val root = JSONObject(body)
                if (!root.optBoolean("found", false)) return emptyList()
                val arr = root.optJSONArray("results") ?: return emptyList()
                return buildList {
                    for (i in 0 until arr.length()) {
                        val obj = arr.optJSONObject(i) ?: continue
                        val type = obj.optString("skipType")
                        val interval = obj.optJSONObject("interval") ?: continue
                        val start = interval.optDouble("startTime", -1.0)
                        val end = interval.optDouble("endTime", -1.0)
                        if (start < 0.0 || end <= start) continue
                        val len = obj.optDouble("episodeLength", Double.NaN)
                            .takeIf { it.isFinite() && it > 0.0 }
                        add(Segment(type = type, start = start, end = end, episodeLength = len))
                    }
                }
            }
    }

    private fun pickSegment(
        segments: List<Segment>,
        primaryType: String,
        fallbackType: String,
        requestedLen: Double
    ): Segment? {
        val candidates = segments.filter { it.type == primaryType }
            .ifEmpty { segments.filter { it.type == fallbackType } }
        return candidates.minByOrNull { seg ->
            seg.episodeLength?.let { abs(it - requestedLen) } ?: Double.MAX_VALUE
        }
    }

    private companion object {
        val ALL_TYPES = listOf("op", "ed", "mixed-op", "mixed-ed", "recap")
        val CORE_TYPES = listOf("op", "ed")
    }
}
