package com.example.data.remote.network

import com.example.data.remote.network.LegacyTrustAnchors.withLegacyTrustAnchors
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

private const val HEALTH_POLL_MS = 30_000L
private const val FAILED_HOST_STICKY_MS = 5 * 60_000L
private val MEGAPLAY_MEDIA_PATH = Regex("^/anime/[a-f0-9]{32}/[a-f0-9]{32}/", RegexOption.IGNORE_CASE)
private val HEALTH_HOST_LABEL = Regex("[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?")

internal fun isMegaPlayMedia(url: HttpUrl, referer: String?): Boolean =
    url.isHttps && url.port == 443 &&
        referer?.toHttpUrlOrNull()?.host == "megaplay.buzz" &&
        MEGAPLAY_MEDIA_PATH.containsMatchIn(url.encodedPath)

private fun healthHost(value: String?): String? {
    val host = value?.lowercase()?.trim()?.removeSuffix(".") ?: return null
    if (host.length !in 4..253 || !host.contains('.')) return null
    if (!host.last().isLetter() ||
        host.endsWith(".localhost") ||
        host.endsWith(".local") ||
        host.endsWith(".internal") ||
        host.endsWith(".test") ||
        host.endsWith(".invalid")
    ) {
        return null
    }
    return host.takeIf { it.split('.').all(HEALTH_HOST_LABEL::matches) }
}

/**
 * Sticky 5-minute failed-host rewrite memory for MegaPlay CDN edges,
 * ported from anilifecommunity/android-and-tv.
 */
internal class MegaPlayHealthState(private val nowMs: () -> Long) {
    private val failedUntil = linkedMapOf<String, Long>()
    private var fallback: String? = null

    @Synchronized
    fun accept(body: String): Boolean {
        if (body.length > 16_384) return false
        val root = runCatching { JSONObject(body) }.getOrNull() ?: return false
        val replacement = healthHost(root.optString("fallback", "").takeIf { it.isNotBlank() }) ?: return false
        val failedArr: JSONArray = root.optJSONArray("failed") ?: return false
        if (failedArr.length() > 64) return false
        val hosts = ArrayList<String>(failedArr.length())
        for (i in 0 until failedArr.length()) {
            val h = healthHost(failedArr.optString(i, "").takeIf { it.isNotBlank() }) ?: return false
            hosts += h
        }
        val now = nowMs()
        failedUntil.entries.removeAll { it.value <= now }
        fallback = replacement
        hosts.filterNot { it == replacement }.forEach { failedUntil[it] = now + FAILED_HOST_STICKY_MS }
        while (failedUntil.size > 64) {
            failedUntil.remove(failedUntil.keys.first())
        }
        return true
    }

    @Synchronized
    fun rewrite(url: HttpUrl): HttpUrl {
        val replacement = fallback ?: return url
        if ((failedUntil[url.host] ?: 0L) <= nowMs()) return url
        if (url.host == replacement || url.host.endsWith(".$replacement")) return url
        return url.newBuilder().host(replacement).build()
    }
}

object MegaPlayCdnHealth {
    private fun nowMs(): Long = System.nanoTime() / 1_000_000L
    private val state = MegaPlayHealthState(::nowMs)
    private val lock = Any()
    private var nextRefreshMs = 0L
    private var refreshing = false

    private val client by lazy {
        OkHttpClient.Builder()
            .withLegacyTrustAnchors()
            .dns(AppDns)
            .addInterceptor(AppDns.InterceptionRetry)
            .connectTimeout(3, TimeUnit.SECONDS)
            .readTimeout(3, TimeUnit.SECONDS)
            .callTimeout(3, TimeUnit.SECONDS)
            .build()
    }

    fun rewrite(url: String, referer: String?): String {
        if (referer == null) return url
        val parsed = url.toHttpUrlOrNull() ?: return url
        if (!isMegaPlayMedia(parsed, referer)) return url
        refreshIfNeeded()
        return state.rewrite(parsed).toString()
    }

    fun refreshIfNeeded() {
        synchronized(lock) {
            val now = nowMs()
            if (refreshing || now < nextRefreshMs) return
            refreshing = true
            nextRefreshMs = now + HEALTH_POLL_MS
        }
        try {
            val request = Request.Builder()
                .url("https://megaplay.buzz/lib/check_domain.json?cache_burst=${System.currentTimeMillis()}")
                .header("Accept", "application/json")
                .header("Cache-Control", "no-cache")
                .build()
            client.newCall(request).enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) = finished()
                override fun onResponse(call: Call, response: Response) {
                    runCatching {
                        response.use {
                            if (!it.isSuccessful) return@use
                            val source = it.body?.source() ?: return@use
                            if (source.request(16_385)) return@use
                            state.accept(source.readUtf8())
                        }
                    }
                    finished()
                }
            })
        } catch (_: Exception) {
            finished()
        }
    }

    private fun finished() {
        synchronized(lock) { refreshing = false }
    }
}

class MegaPlayCdnHealthInterceptor : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val original = chain.request()
        val rewritten = MegaPlayCdnHealth.rewrite(original.url.toString(), original.header("Referer"))
        val request = if (rewritten == original.url.toString()) {
            original
        } else {
            original.newBuilder().url(rewritten).build()
        }
        return chain.proceed(request)
    }
}
