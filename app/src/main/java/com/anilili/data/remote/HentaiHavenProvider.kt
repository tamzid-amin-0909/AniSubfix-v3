package com.anilili.data.remote

import com.anilili.data.cache.AppCache
import com.anilili.data.model.Media
import com.anilili.data.model.SourcesResult
import com.anilili.data.model.StreamItem
import com.anilili.diagnostics.DiagnosticsLog
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * Hentai Haven, since the site left WordPress for Next.js.
 *
 * The four-hop unwrapping this provider used to do is gone with the plugin that needed it:
 * `wp-content/plugins/player-logic/player.php` and `api.php` both 404 now, so there is no
 * `data=` iframe, no `x-secure-token`, no ROT13-and-base64 rounds and no per-playback
 * authorization token. What replaced it is a single GET — **the episode page carries the HLS URL
 * in its own HTML**, and the manifest is served without a User-Agent, Referer or age cookie.
 *
 * Two manifest backends appear, and both are ordinary master playlists, so neither needs telling
 * apart beyond finding the URL:
 *
 *  - `octopusmanifest.org/{uuid}/playlist.m3u8` — 720p and 360p fMP4 (segments are still *named*
 *    `.jpg` and still sniff as fMP4), plus subtitle renditions in around twenty languages.
 *  - `master-lengs.org/api/v3/hh/{slug}-{n}/master.m3u8` — 480/720/1080, no subtitles.
 *
 * Those subtitles are `EXT-X-MEDIA` renditions *inside* the manifest, so they arrive as text
 * tracks the player already offers and must not also be sideloaded — downloading a rendition URL
 * as though it were a file is the mistake that once wrote subtitle playlists into the video cache.
 *
 * Titles still carry no MAL or AniList id, so a series is bound by name. That part could no longer
 * be done by asking the site: `/search/?q=` returns **the same eighteen entries for every query,
 * including nonsense**, because the server-rendered page is a fixed grid and the real search is
 * behind a Turnstile challenge. Scoring against a fixed grid would clear the bar by luck sooner or
 * later, and a wrong hentai match is worse than none, so the slug list comes from the sitemap
 * instead and the match is made on the device — the same shape [HanimeProvider] already uses.
 */
internal class HentaiHavenProvider(
    private val client: OkHttpClient,
    private val cache: AppCache,
) {
    /** Slug per AniList id. Cheap to hold and it saves a catalogue pass on every episode change. */
    private val slugs = ConcurrentHashMap<Int, String>()

    suspend fun episodeAvailability(media: Media): EpisodeAvailability {
        val slug = seriesSlug(media) ?: error("Hentai Haven has no match for this title")
        val episodes = HentaiHavenParser.episodeNumbers(getMirrorPath("/watch/$slug/"), slug)
        if (episodes.isEmpty()) error("Hentai Haven listed no episodes for $slug")
        return EpisodeAvailability(episodes, emptySet())
    }

    suspend fun sources(media: Media, episode: Int): SourcesResult {
        val candidates = buildList {
            seriesSlug(media)?.let { add(it) }
            directSlugCandidates(media).forEach { if (it !in this) add(it) }
        }
        if (candidates.isEmpty()) error("Hentai Haven has no match for this title")
        var lastError: Throwable? = null
        val epPaths = listOf(
            "episode-$episode",
            "episode-${episode.toString().padStart(2, '0')}",
            "ep-$episode"
        ).distinct()
        for (slug in candidates.take(4)) {
            for (mirror in MIRRORS) {
                for (epSegment in epPaths) {
                    val episodePath = "/watch/$slug/$epSegment/"
                    val html = runCatching { get("$mirror$episodePath", mirror) }
                        .onFailure { lastError = it }
                        .getOrNull() ?: continue
                    val streamUrl = HentaiHavenParser.manifestUrl(html)
                        ?: HentaiHavenParser.escapedManifestUrl(html)
                        ?: HentaiHavenParser.videoFileUrl(html)
                    if (!streamUrl.isNullOrBlank()) {
                        if (media.id > 0) slugs[media.id] = slug
                        val streamKind = if (streamUrl.contains(".mp4", ignoreCase = true) && !streamUrl.contains(".m3u8", ignoreCase = true)) "mp4" else "hls"
                        val stream = StreamItem(
                            url = streamUrl,
                            type = streamKind,
                            quality = "Hentai Haven",
                            audio = null,
                            referer = "$mirror/",
                            isActive = true,
                            width = null,
                            height = null,
                            avoidCronet = true,
                        )
                        DiagnosticsLog.event("HentaiHaven resolved slug=$slug episode=$episode mirror=$mirror host=${streamUrl.hostOrBlank()}")
                        return SourcesResult(listOf(stream), emptyList(), null, null)
                    }
                }
            }
        }
        throw IllegalStateException("Hentai Haven episode $episode carried no manifest", lastError)
    }

    private suspend fun seriesSlug(media: Media): String? {
        if (media.id > 0) slugs[media.id]?.let { return it }
        val candidates = aniListTitleCandidates(media)
        if (candidates.isEmpty()) return null
        val catalogue = runCatching { catalogue() }.getOrElse {
            DiagnosticsLog.throwable("Hentai Haven catalogue unavailable", it)
            emptyList()
        }
        val found = catalogue
            .mapNotNull { slug ->
                val title = slugAsTitle(slug)
                val score = candidates.maxOf { titleSimilarity(it, title) }
                if (score >= MATCH_THRESHOLD) slug to score else null
            }
            .maxByOrNull { it.second }
            ?.first
            ?: directSlugCandidates(media).firstOrNull()
        return found?.also { if (media.id > 0) slugs[media.id] = it }
    }

    private fun directSlugCandidates(media: Media): List<String> =
        listOfNotNull(media.title.romaji, media.title.english, media.title.userPreferred)
            .map { raw ->
                raw.lowercase()
                    .replace(Regex("[^a-z0-9]+"), "-")
                    .trim('-')
            }
            .filter { it.length >= 3 }
            .distinct()

    private suspend fun catalogue(): List<String> = cache.getOrFetch(
        key = CACHE_KEY,
        serializer = ListSerializer(String.serializer()),
        ttlMs = CATALOGUE_TTL_MS,
        cacheIf = { it.isNotEmpty() },
    ) { downloadCatalogue() }

    private suspend fun downloadCatalogue(): List<String> {
        val collected = mutableListOf<String>()
        for (mirror in MIRRORS) {
            for (sitemap in SERIES_SITEMAPS) {
                val xml = runCatching { get("$mirror/$sitemap", mirror) }
                    .onFailure { DiagnosticsLog.throwable("Hentai Haven sitemap $mirror/$sitemap failed", it) }
                    .getOrNull() ?: continue
                collected += HentaiHavenParser.sitemapSlugs(xml)
            }
            if (collected.isNotEmpty()) break
        }
        val slugs = collected.distinct()
        DiagnosticsLog.event("HentaiHaven catalogue downloaded series=${slugs.size}")
        return slugs
    }

    private suspend fun getMirrorPath(path: String): String {
        var lastError: Throwable? = null
        for (mirror in MIRRORS) {
            runCatching { return get("$mirror$path", mirror) }
                .onFailure { lastError = it }
        }
        throw IllegalStateException("Hentai Haven mirrors unavailable for $path", lastError)
    }

    private suspend fun get(url: String, mirror: String = BASE): String = runInterruptible(Dispatchers.IO) {
        val host = runCatching { java.net.URI(url).host }.getOrNull().orEmpty()
        val clearance = if (host.isNotBlank()) CloudflareClearanceStore.clearance(host) else null
        val ua = clearance?.userAgent?.takeIf { it.isNotBlank() }
            ?: CloudflareClearanceStore.browserUserAgent()
            ?: USER_AGENT
        val requestBuilder = Request.Builder().url(url)
            .header("User-Agent", ua)
            .header("Referer", "$mirror/")
            .header("Accept", "text/html,application/xml,*/*")
            .header("Accept-Language", "en-US,en;q=0.9")
        val cookie = clearance?.cookie?.takeIf { it.isNotBlank() }
        if (cookie != null) {
            requestBuilder.header("Cookie", cookie)
        }
        client.newCall(requestBuilder.get().build()).execute().use { response ->
            val text = response.body?.string().orEmpty()
            if (!response.isSuccessful) error("Hentai Haven HTTP ${response.code}")
            text
        }
    }

    private fun String.hostOrBlank(): String =
        runCatching { java.net.URI(this).host }.getOrNull().orEmpty()

    companion object {
        private const val BASE = "https://hentaihaven.xxx"
        private val MIRRORS = listOf(
            "https://hentaihaven.xxx",
            "https://hentaihaven.red",
            "https://hentaihaven.com",
        )
        private const val USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) " +
                "Chrome/124.0.0.0 Safari/537.36"

        private val SERIES_SITEMAPS = listOf(
            "en-manga-sitemap-1.xml",
            "en-manga-sitemap-2.xml",
            "sitemap_index.xml",
            "wp-sitemap.xml",
        )
        private const val CACHE_KEY = "hentaihaven-series-v2"
        private const val CATALOGUE_TTL_MS = 24L * 60 * 60 * 1000
        private const val MATCH_THRESHOLD = 0.60

        fun slugAsTitle(slug: String): String = slug.replace('-', ' ')
    }
}

internal object HentaiHavenParser {
    fun manifestUrl(html: String): String? =
        MANIFEST.find(html)?.value?.takeIf(String::isNotBlank)

    fun escapedManifestUrl(html: String): String? =
        ESCAPED_MANIFEST.find(html)?.value
            ?.replace("\\/", "/")
            ?.takeIf(String::isNotBlank)

    fun videoFileUrl(html: String): String? =
        SOURCE_OR_FILE.find(html)?.groupValues?.getOrNull(1)
            ?.replace("\\/", "/")
            ?.takeIf { it.startsWith("http", ignoreCase = true) }

    fun sitemapSlugs(xml: String): List<String> =
        SITEMAP_ENTRY.mapMatches(xml) { match -> match.group(1) }.distinct()

    fun episodeNumbers(html: String, slug: String): Set<Int> {
        val scoped = Regex("""/watch/${Regex.escape(slug)}/episode-(\d+)""")
        return scoped.mapMatches(html) { match -> match.group(1)?.toIntOrNull() }.toSet()
    }

    private val MANIFEST = Regex("""https?://[A-Za-z0-9.-]+/[A-Za-z0-9/_.,=?&%-]+\.m3u8(?:\?[^"'\s<>]*)?""")
    private val ESCAPED_MANIFEST = Regex("""https?:\\/\\/[A-Za-z0-9.-]+(?:\\/[A-Za-z0-9_.,=?&%-]+)+\.m3u8(?:\?[^"'\s<>]*)?""")
    private val SOURCE_OR_FILE = Regex("""(?:src|file)\s*[:=]\s*["'](https?(?::\\/|://)[^"']+\.(?:m3u8|mp4)[^"']*)["']""", RegexOption.IGNORE_CASE)
    private val SITEMAP_ENTRY = Regex("""https?://hentaihaven\.[a-z]+/watch/([a-z0-9-]+)/?(?:\s|<)""")
}
