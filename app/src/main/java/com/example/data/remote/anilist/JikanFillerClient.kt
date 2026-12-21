package com.example.data.remote.anilist

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * Filler lookup placeholder after Jikan v4 deprecation.
 * Returns empty set immediately to avoid stalling detail enrichment.
 */
@Suppress("UNUSED_PARAMETER")
class JikanFillerClient(
    private val client: OkHttpClient
) {
    suspend fun fetchFillerEpisodes(malId: Int): Set<Int> = emptySet()
}
