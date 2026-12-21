package com.example.data.player

import android.content.Context
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.datasource.TransferListener
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.datasource.okhttp.OkHttpDataSource
import com.example.data.remote.network.MegaPlayCdnHealth
import okhttp3.OkHttpClient
import java.io.File

@OptIn(UnstableApi::class)
object PlayerMediaCache {

    const val MAX_CACHE_BYTES = 30L * 1024L * 1024L
    const val STREAM_USER_AGENT =
        "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/137.0.0.0 Mobile Safari/537.36"

    @Volatile
    private var simpleCache: SimpleCache? = null

    fun getCache(context: Context): SimpleCache {
        return simpleCache ?: synchronized(this) {
            simpleCache ?: run {
                val appContext = context.applicationContext
                val cacheDir = File(appContext.cacheDir, "anilab_video_cache").apply { mkdirs() }
                SimpleCache(
                    cacheDir,
                    LeastRecentlyUsedCacheEvictor(MAX_CACHE_BYTES),
                    StandaloneDatabaseProvider(appContext)
                ).also { cache ->
                    trimCacheToLimit(cache, MAX_CACHE_BYTES)
                    simpleCache = cache
                }
            }
        }
    }

    internal fun trimCacheToLimit(cache: SimpleCache, maxBytes: Long = MAX_CACHE_BYTES) {
        runCatching {
            if (cache.cacheSpace <= maxBytes) return
            val keysByAge = cache.keys.map { key ->
                val oldestTouch = cache.getCachedSpans(key)
                    .minOfOrNull { it.lastTouchTimestamp } ?: 0L
                key to oldestTouch
            }.sortedBy { it.second }

            for ((key, _) in keysByAge) {
                if (cache.cacheSpace <= maxBytes) break
                cache.removeResource(key)
            }
        }
    }

    fun clearCache(context: Context) {
        runCatching {
            val cache = simpleCache ?: return
            cache.keys.toList().forEach { key ->
                runCatching { cache.removeResource(key) }
            }
        }
    }

    fun isLocalUri(uri: Uri?): Boolean {
        val scheme = uri?.scheme?.lowercase()
        return scheme == null || scheme in setOf("file", "content", "asset", "android.resource")
    }

    fun buildDataSourceFactory(
        context: Context,
        okHttpClient: OkHttpClient,
        referer: String = "",
        activeHeadersProvider: () -> Map<String, String> = { emptyMap() },
        activePlaylistKeyProvider: () -> String? = { null }
    ): DataSource.Factory {
        val baseHeaders = mediaRequestHeaders(
            referer = referer.takeIf { it.isNotBlank() },
            userAgent = STREAM_USER_AGENT
        )
        val okHttpFactory = OkHttpDataSource.Factory(okHttpClient)
            .setUserAgent(STREAM_USER_AGENT)
            .apply {
                if (baseHeaders.isNotEmpty()) {
                    setDefaultRequestProperties(baseHeaders)
                }
            }
        val cooldowns = HostCooldowns()
        val rateLimitedFactory = DataSource.Factory {
            RateLimitBackoffDataSource(okHttpFactory.createDataSource(), cooldowns)
        }
        val resolvingFactory = ResolvingDataSource.Factory(rateLimitedFactory) { dataSpec ->
            val currentHeaders = activeHeadersProvider()
            val refHeader = dataSpec.httpRequestHeaders.entries
                .firstOrNull { it.key.equals("Referer", ignoreCase = true) }?.value
                ?: currentHeaders.entries.firstOrNull { it.key.equals("Referer", ignoreCase = true) }?.value
                ?: referer.takeIf { it.isNotBlank() }
            val mergedRequestHeaders = mediaRequestHeaders(
                referer = refHeader,
                userAgent = STREAM_USER_AGENT,
                extraHeaders = currentHeaders + dataSpec.httpRequestHeaders
            )
            val originalUrl = dataSpec.uri.toString()
            val rewrittenUrl = MegaPlayCdnHealth.rewrite(originalUrl, refHeader)
            var spec = if (rewrittenUrl != originalUrl) {
                dataSpec.withUri(Uri.parse(rewrittenUrl))
            } else {
                dataSpec
            }
            if (mergedRequestHeaders.isNotEmpty()) {
                spec = spec.withAdditionalHeaders(mergedRequestHeaders)
            }
            spec
        }

        val defaultFactory = DefaultDataSource.Factory(context.applicationContext, resolvingFactory)
        val cacheFactory = CacheDataSource.Factory()
            .setCache(getCache(context))
            .setUpstreamDataSourceFactory(defaultFactory)
            .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)

        return DataSource.Factory {
            val baseSource = RoutingCacheDataSource(
                directDataSource = defaultFactory.createDataSource(),
                cachedDataSource = cacheFactory.createDataSource()
            )
            KwikPlaylistDataSource(
                UniqueStreamKeyDataSource(
                    FlixcloudPlaylistDataSource(baseSource, activePlaylistKeyProvider),
                    activePlaylistKeyProvider
                )
            )
        }
    }

    private class RoutingCacheDataSource(
        private val directDataSource: DataSource,
        private val cachedDataSource: DataSource
    ) : DataSource {
        private var activeSource: DataSource? = null

        override fun addTransferListener(transferListener: TransferListener) {
            directDataSource.addTransferListener(transferListener)
            cachedDataSource.addTransferListener(transferListener)
        }

        override fun open(dataSpec: DataSpec): Long {
            val target = if (isLocalUri(dataSpec.uri)) directDataSource else cachedDataSource
            activeSource = target
            return target.open(dataSpec)
        }

        override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
            return activeSource?.read(buffer, offset, length) ?: -1
        }

        override fun getUri(): Uri? = activeSource?.uri

        override fun getResponseHeaders(): Map<String, List<String>> {
            return activeSource?.responseHeaders ?: emptyMap()
        }

        override fun close() {
            try {
                activeSource?.close()
            } finally {
                activeSource = null
            }
        }
    }
}
