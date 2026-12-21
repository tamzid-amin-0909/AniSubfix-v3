package com.example.data.remote.providers

import com.example.data.model.StreamServer
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import java.net.URI
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

internal object ToonHubParser {
    data class SearchResult(val url: String, val title: String)
    data class Link(val url: String, val label: String, val height: Int?)
    data class Episode(val number: Int, val links: List<Link>)

    private data class EpisodeHead(val start: Int, val end: Int, val number: Int)

    private val A_TAG = Regex("""<a\b[^>]*>""", RegexOption.IGNORE_CASE)
    private val IFRAME_TAG = Regex("""<iframe\b[^>]*>""", RegexOption.IGNORE_CASE)
    private val P_TAG = Regex("""<p\b[^>]*>[\s\S]*?</p>""", RegexOption.IGNORE_CASE)
    private val SPAN_TAG = Regex("""<span\b[^>]*>[\s\S]*?</span>""", RegexOption.IGNORE_CASE)
    private val EPISODE_TEXT = Regex("""^Episode\s*0*(\d+)\b""", RegexOption.IGNORE_CASE)
    private val QUALITY = Regex("""\b(2160p|1080p|720p|480p|360p|4k)\b""", RegexOption.IGNORE_CASE)
    private val WHITESPACE = Regex("""\s+""")
    private val FILE_PATH = Regex("""/file/""", RegexOption.IGNORE_CASE)
    private val EPISODE_SUFFIX = Regex("""(-\d+x)\d+(?=/|$)""", RegexOption.IGNORE_CASE)
    private val REDIRECT_TARGET = Regex("""[?&]url=([A-Za-z0-9+/=_-]+)""")
    private val TRAILER_HOSTS = setOf("youtube.com", "youtu.be", "youtube-nocookie.com")
    private val SERIES_TITLE_CUT = Regex(
        """\s*(?:[-–—:|]\s*)?\b(?:Season\s*\d+|Episodes?|Hindi|Tamil|Telugu|Multi\s*Audio|Dual\s*Audio|Download|Watch|Movie|Film)\b""",
        RegexOption.IGNORE_CASE
    )

    fun parseSearchJson(body: String): List<SearchResult>? {
        val arr = runCatching { JSONArray(body) }.getOrNull() ?: return null
        return (0 until arr.length()).mapNotNull { i ->
            val obj = arr.optJSONObject(i) ?: return@mapNotNull null
            val subtype = obj.optString("subtype")
            if (subtype.isNotBlank() && !subtype.equals("post", ignoreCase = true)) return@mapNotNull null
            val url = obj.optString("url").trim().takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val title = obj.optString("title")
                .let(ProviderCryptoAndParsers::decodeEntities)
                .trim()
                .takeIf { it.isNotBlank() } ?: return@mapNotNull null
            SearchResult(url = url, title = title)
        }.distinctBy { it.url }
    }

    fun parseEpisodes(html: String, base: String): List<Episode> {
        val heads = P_TAG.findAll(html).mapNotNull { paragraph ->
            val number = EPISODE_TEXT.find(ProviderCryptoAndParsers.stripTags(paragraph.value))
                ?.groupValues?.get(1)?.toIntOrNull()
                ?: return@mapNotNull null
            EpisodeHead(paragraph.range.first, paragraph.range.last + 1, number)
        }.toList()
        return heads.mapIndexedNotNull { index, head ->
            val end = heads.getOrNull(index + 1)?.start ?: html.length
            val segment = html.substring(head.end, end)
            val links = parseWatchLinks(segment, base, head.number) + parseLinks(segment, base)
            Episode(head.number, links).takeIf { links.isNotEmpty() }
        }.distinctBy { it.number }
    }

    fun parseLinks(html: String, base: String): List<Link> = P_TAG.findAll(html).flatMap { paragraph ->
        val text = ProviderCryptoAndParsers.stripTags(paragraph.value)
        val quality = QUALITY.find(text)?.value?.uppercase(Locale.US)?.replace("P", "p")
        val height = quality?.removeSuffix("p")?.toIntOrNull()
            ?: if (quality.equals("4K", ignoreCase = true)) 2160 else null
        val anchorLabel = text.substringBefore('–').substringBefore('-').trim()
        A_TAG.findAll(paragraph.value).mapNotNull { anchor ->
            val raw = ProviderCryptoAndParsers.attr(anchor.value, "href").takeIf { it.isNotBlank() }
                ?: return@mapNotNull null
            val absolute = ProviderCryptoAndParsers.absoluteUrl(base, raw)
            val embed = when {
                absolute.contains("/file/", ignoreCase = true) -> absolute.replace(FILE_PATH, "/embed/")
                absolute.contains("/embed/", ignoreCase = true) -> absolute
                else -> return@mapNotNull null
            }
            Link(
                url = embed,
                label = quality ?: anchorLabel.takeIf { it.isNotBlank() } ?: "Mirror",
                height = height
            )
        }
    }.distinctBy { it.url }.toList()

    fun isWatchLink(url: String): Boolean = runCatching {
        val host = URI(url).host.orEmpty()
        host.contains("toonstream", ignoreCase = true) || host.contains("toon-stream", ignoreCase = true)
    }.getOrDefault(false)

    fun redirectsToAds(url: String): Boolean = runCatching {
        URI(url).host.orEmpty().contains("gdmirrorbot", ignoreCase = true)
    }.getOrDefault(false)

    fun followRedirect(url: String): String {
        if (!url.contains("/redirect/", ignoreCase = true)) return url
        val encoded = REDIRECT_TARGET.find(url)?.groupValues?.get(1) ?: return url
        val decoded = runCatching { String(Base64Compat.decode(encoded), Charsets.UTF_8) }.getOrNull() ?: return url
        return decoded.takeIf {
            it.startsWith("http://", ignoreCase = true) || it.startsWith("https://", ignoreCase = true)
        } ?: url
    }

    fun parsePlayerEmbeds(html: String, pageUrl: String): List<Link> {
        val labels = SPAN_TAG.findAll(html).mapNotNull { span ->
            val isServer = ProviderCryptoAndParsers.attr(span.value, "class")
                .split(WHITESPACE)
                .any { it.equals("server", ignoreCase = true) }
            ProviderCryptoAndParsers.stripTags(span.value).takeIf { isServer && it.isNotBlank() }
        }.toList()
        return IFRAME_TAG.findAll(html).mapNotNull { iframe ->
            val raw = ProviderCryptoAndParsers.attr(iframe.value, "src")
                .ifBlank { ProviderCryptoAndParsers.attr(iframe.value, "data-src") }
                .trim()
                .takeIf { it.isNotBlank() }
                ?: return@mapNotNull null
            val absolute = ProviderCryptoAndParsers.absoluteUrl(pageUrl, raw)
            val uri = runCatching { URI(absolute) }.getOrNull() ?: return@mapNotNull null
            val host = uri.host.orEmpty().removePrefix("www.")
            val isHttp = uri.scheme.equals("http", true) || uri.scheme.equals("https", true)
            if (!isHttp || host.isBlank() || absolute.equals(pageUrl, true)) return@mapNotNull null
            if (TRAILER_HOSTS.any { host == it || host.endsWith(".$it") }) return@mapNotNull null
            Link(absolute, "", null)
        }.mapIndexed { idx, link ->
            link.copy(label = labels.getOrNull(idx)?.takeIf { it.isNotBlank() } ?: "Server ${idx + 1}")
        }.distinctBy { it.url }.sortedBy { playerRank(it.label) }.toList()
    }

    fun isWrappedPlayer(url: String, pageUrl: String): Boolean = runCatching {
        val target = URI(url)
        val page = URI(pageUrl)
        target.host.orEmpty().equals(page.host.orEmpty(), ignoreCase = true) &&
            target.path.orEmpty().startsWith("/embed/", ignoreCase = true)
    }.getOrDefault(false)

    fun parseWrappedPlayer(html: String, pageUrl: String): String? = IFRAME_TAG.findAll(html)
        .mapNotNull { iframe ->
            val raw = ProviderCryptoAndParsers.attr(iframe.value, "src")
                .ifBlank { ProviderCryptoAndParsers.attr(iframe.value, "data-src") }
                .trim()
                .takeIf { it.isNotBlank() }
                ?: return@mapNotNull null
            val absolute = ProviderCryptoAndParsers.absoluteUrl(pageUrl, raw)
            val uri = runCatching { URI(absolute) }.getOrNull() ?: return@mapNotNull null
            absolute.takeIf {
                (uri.scheme.equals("http", true) || uri.scheme.equals("https", true)) &&
                    !uri.host.isNullOrBlank() &&
                    !absolute.equals(pageUrl, true)
            }
        }.firstOrNull()

    private fun playerRank(label: String): Int = when {
        label.contains("short", ignoreCase = true) -> 0
        label.contains("moly", ignoreCase = true) -> 1
        label.contains("turbo", ignoreCase = true) -> 2
        label.contains("ruby", ignoreCase = true) -> 3
        label.contains("multi", ignoreCase = true) -> 4
        label.equals("play", ignoreCase = true) -> 5
        label.contains("cloud", ignoreCase = true) -> 6
        label.contains("strm", ignoreCase = true) -> 7
        label.contains("watch", ignoreCase = true) -> 20
        else -> 10
    }

    private fun parseWatchLinks(html: String, base: String, episode: Int): List<Link> =
        A_TAG.findAll(html).mapNotNull { anchor ->
            val raw = ProviderCryptoAndParsers.attr(anchor.value, "href").takeIf { it.isNotBlank() }
                ?: return@mapNotNull null
            val absolute = followRedirect(ProviderCryptoAndParsers.absoluteUrl(base, raw))
            if (!isWatchLink(absolute)) return@mapNotNull null
            Link(absolute.replace(EPISODE_SUFFIX, "$1$episode"), "Hindi Stream", null)
        }.distinctBy { it.url }.toList()

    fun seriesTitle(title: String): String {
        val cut = SERIES_TITLE_CUT.find(title)?.range?.first ?: title.length
        return title.substring(0, cut).trim().trim('-', '–', '—', ':', '|', '(', '[').trim()
    }
}

internal class ToonHubClient(private val http: ProviderHttpHelper) {
    private data class Catalog(val pageUrl: String, val episodes: List<ToonHubParser.Episode>)

    private val catalogCache = ConcurrentHashMap<Int, Catalog>()

    suspend fun extract(media: ProviderResolveMedia, ep: Int): NativeProviderResult? {
        val catalog = catalogCache[media.anilistId] ?: buildCatalog(media)?.also {
            catalogCache[media.anilistId] = it
        } ?: return null
        val entry = catalog.episodes.firstOrNull { it.number == ep } ?: return null
        val watchLinks = entry.links.filter { ToonHubParser.isWatchLink(it.url) }
        val directLinks = entry.links.filterNot {
            ToonHubParser.isWatchLink(it.url) || ToonHubParser.redirectsToAds(it.url)
        }

        val resolved = mutableListOf<StreamServer>()
        watchLinks.take(2).forEachIndexed { wIdx, w ->
            val pageResp = runCatching {
                http.getBytes(w.url, referer = catalog.pageUrl, userAgent = UA)
            }.getOrNull()
            if (pageResp != null && pageResp.isSuccessful) {
                val pageUrl = pageResp.finalUrl.ifBlank { w.url }
                val wrappers = ToonHubParser.parsePlayerEmbeds(pageResp.text(), pageUrl)
                val unwrapped = coroutineScope {
                    wrappers.take(6).mapIndexed { idx, link ->
                        async {
                            if (ToonHubParser.isWrappedPlayer(link.url, pageUrl)) {
                                withTimeoutOrNull(4_000L) {
                                    val wResp = runCatching {
                                        http.getBytes(link.url, referer = pageUrl, userAgent = UA)
                                    }.getOrNull()
                                    val wUrl = wResp?.finalUrl?.ifBlank { link.url } ?: link.url
                                    val playerUrl = wResp?.takeIf { it.isSuccessful }?.let {
                                        ToonHubParser.parseWrappedPlayer(it.text(), wUrl)
                                    }
                                    if (!playerUrl.isNullOrBlank()) {
                                        link.copy(url = playerUrl) to wUrl
                                    } else {
                                        null
                                    }
                                }
                            } else {
                                null
                            }
                        }
                    }.awaitAll()
                }
                wrappers.take(6).forEachIndexed { idx, link ->
                    val pair = unwrapped.getOrNull(idx)
                    val target = pair?.first ?: link
                    val ref = pair?.second ?: pageUrl
                    resolved += StreamServer(
                        id = "toonhub_dub_w${wIdx}_$idx",
                        name = "ToonHub (${target.label})",
                        quality = if (target.height != null) "${target.height}p" else "Hindi",
                        audioType = "Dub",
                        latencyMs = 115 + idx * 5,
                        kind = "embed",
                        url = target.url,
                        referer = ref,
                        extraHeaders = mapOf("Referer" to ref),
                        providerId = "toonhub",
                        audioCode = "dub"
                    )
                }
            }
        }
        directLinks.take(4).forEachIndexed { idx, link ->
            resolved += StreamServer(
                id = "toonhub_dub_d_$idx",
                name = "ToonHub (${link.label})",
                quality = if (link.height != null) "${link.height}p" else "Hindi",
                audioType = "Dub",
                latencyMs = 135 + idx * 5,
                kind = "embed",
                url = link.url,
                referer = "$BASE/",
                extraHeaders = mapOf("Referer" to "$BASE/"),
                providerId = "toonhub",
                audioCode = "dub"
            )
        }
        val finalServers = resolved.distinctBy { it.url }
        return if (finalServers.isNotEmpty()) NativeProviderResult(finalServers) else null
    }

    private suspend fun buildCatalog(media: ProviderResolveMedia): Catalog? {
        val queries = media.titles
            .flatMap { listOf(ProviderCryptoAndParsers.baseSeriesTitle(it), it.substringBefore(':').trim(), it) }
            .map { it.trim() }
            .filter { it.length >= 3 }
            .distinctBy { it.lowercase(Locale.US) }
            .take(3)

        val candidates = queries.flatMap { q ->
            runCatching {
                ToonHubParser.parseSearchJson(
                    http.getText("$BASE/wp-json/wp/v2/search?search=${ProviderHttpHelper.enc(q)}&per_page=20", referer = "$BASE/", userAgent = UA)
                ).orEmpty()
            }.getOrDefault(emptyList())
        }.distinctBy { it.url }
        if (candidates.isEmpty()) return null

        val requestedSeason = media.titles.firstNotNullOfOrNull(RareAnimesParser::seasonNumber) ?: 1
        val singleVideo = media.totalEpisodes <= 1
        val ranked = candidates.map { cand ->
            var sc = media.titles.maxOfOrNull { q ->
                maxOf(
                    ProviderCryptoAndParsers.titleSelectionScore(q, cand.title),
                    ProviderCryptoAndParsers.titleSelectionScore(q, ToonHubParser.seriesTitle(cand.title))
                )
            } ?: 0.0
            if (!singleVideo) {
                RareAnimesParser.seasonNumber(cand.title)?.let { cs ->
                    sc *= if (cs == requestedSeason) 1.2 else 0.45
                }
            } else if (cand.title.contains("movie", ignoreCase = true)) {
                sc *= 1.1
            }
            cand to sc.coerceAtMost(1.0)
        }.filter { it.second >= 0.28 }.sortedByDescending { it.second }

        for ((cand, _) in ranked.take(5)) {
            val html = runCatching { http.getText(cand.url, referer = "$BASE/", userAgent = UA) }.getOrNull() ?: continue
            var episodes = ToonHubParser.parseEpisodes(html, BASE)
            if (episodes.isEmpty() && singleVideo) {
                ToonHubParser.parseLinks(html, BASE).takeIf { it.isNotEmpty() }?.let { links ->
                    episodes = listOf(ToonHubParser.Episode(1, links))
                }
            }
            if (episodes.isNotEmpty()) return Catalog(cand.url, episodes)
        }
        return null
    }

    private companion object {
        const val BASE = "https://toonhub4u.co"
        const val UA =
            "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/137.0.0.0 Mobile Safari/537.36"
    }
}

internal object AnimekhorParser {
    data class SearchResult(val url: String, val title: String, val type: String) {
        val isComic: Boolean get() = type.equals("Comic", ignoreCase = true)
        val isMovie: Boolean get() = type.equals("Movie", ignoreCase = true)
    }

    data class Mirror(val label: String, val url: String)

    private val ARTICLE = Regex("""<article\b[^>]*>([\s\S]*?)</article>""", RegexOption.IGNORE_CASE)
    private val A_TAG = Regex("""<a\b[^>]*>""", RegexOption.IGNORE_CASE)
    private val TYPE_BADGE = Regex("""<div\b[^>]*class=["'][^"']*\btypez\b\s*([^"']*)["']""", RegexOption.IGNORE_CASE)
    private val EPISODE_LIST = Regex("""<div\b[^>]*class=["'][^"']*\beplister\b[^"']*["'][^>]*>""", RegexOption.IGNORE_CASE)
    private val LI = Regex("""<li\b[^>]*>([\s\S]*?)</li>""", RegexOption.IGNORE_CASE)
    private val EPISODE_NUMBER = Regex("""<div\b[^>]*class=["'][^"']*\bepl-num\b[^"']*["'][^>]*>([\s\S]*?)</div>""", RegexOption.IGNORE_CASE)
    private val MIRROR_LIST = Regex("""<div\b[^>]*class=["'][^"']*\bmobius\b[^"']*["'][^>]*>""", RegexOption.IGNORE_CASE)
    private val OPTION = Regex("""<option\b[^>]*value=["']([^"']*)["'][^>]*>([\s\S]*?)</option>""", RegexOption.IGNORE_CASE)
    private val IFRAME = Regex("""<iframe\b[^>]*>""", RegexOption.IGNORE_CASE)
    private val SEASON_PREFIX = Regex("""^S\d+\s*""", RegexOption.IGNORE_CASE)
    private val EP_PREFIX = Regex("""\bE(?=\d)""", RegexOption.IGNORE_CASE)
    private val DIGITS = Regex("""\d+""")

    fun parseSearch(html: String): List<SearchResult> = ARTICLE.findAll(html).mapNotNull { article ->
        val block = article.groupValues[1]
        val link = A_TAG.find(block) ?: return@mapNotNull null
        val url = ProviderCryptoAndParsers.attr(link.value, "href").takeIf { it.contains("/anime/") }
            ?: return@mapNotNull null
        val title = ProviderCryptoAndParsers.attr(link.value, "title")
            .let(ProviderCryptoAndParsers::decodeEntities)
            .trim()
            .takeIf { it.isNotBlank() } ?: return@mapNotNull null
        SearchResult(url, title, TYPE_BADGE.find(block)?.groupValues?.get(1)?.trim().orEmpty())
    }.distinctBy { it.url }.toList()

    fun parseEpisodes(html: String): Map<Int, String> {
        val listStart = EPISODE_LIST.find(html) ?: return emptyMap()
        val listEnd = html.indexOf("</ul>", listStart.range.last + 1, ignoreCase = true)
            .takeIf { it >= 0 } ?: html.length
        val list = html.substring(listStart.range.last + 1, listEnd)
        val episodes = sortedMapOf<Int, String>()
        LI.findAll(list).forEach { item ->
            val block = item.groupValues[1]
            val link = A_TAG.find(block) ?: return@forEach
            val url = ProviderCryptoAndParsers.attr(link.value, "href").takeIf { it.isNotBlank() }
                ?: return@forEach
            val label = EPISODE_NUMBER.find(block)?.groupValues?.get(1)
                ?.let(ProviderCryptoAndParsers::stripTags) ?: return@forEach
            episodeNumbers(label).forEach { number -> episodes.putIfAbsent(number, url) }
        }
        return episodes
    }

    fun episodeNumbers(label: String): List<Int> {
        val body = label.trim().replace(SEASON_PREFIX, "").replace(EP_PREFIX, "")
        val numbers = DIGITS.findAll(body).mapNotNull { it.value.toIntOrNull() }.toList()
        return when {
            numbers.isEmpty() -> emptyList()
            numbers.size == 1 -> listOf(numbers.first())
            else -> {
                val first = numbers.first()
                val last = numbers.last()
                if (last in first..(first + 26)) (first..last).toList() else listOf(first)
            }
        }
    }

    fun parseMirrors(html: String): List<Mirror> {
        val listStart = MIRROR_LIST.find(html)
        val segment = if (listStart != null) {
            val end = html.indexOf("</select>", listStart.range.last + 1, ignoreCase = true)
                .takeIf { it >= 0 } ?: html.length
            html.substring(listStart.range.last + 1, end)
        } else {
            ""
        }
        val mirrors = OPTION.findAll(segment).mapNotNull { option ->
            val encoded = option.groupValues[1].trim().takeIf { it.length >= 16 } ?: return@mapNotNull null
            val decoded = runCatching { String(Base64Compat.decode(encoded), Charsets.UTF_8) }.getOrNull()
                ?: return@mapNotNull null
            val url = iframeSrc(decoded) ?: return@mapNotNull null
            val label = ProviderCryptoAndParsers.stripTags(option.groupValues[2]).trim()
            Mirror(label.ifBlank { hostLabel(url) }, url)
        }.distinctBy { it.url }.toList()
        if (mirrors.isNotEmpty()) return mirrors
        return iframeSrc(html)?.let { listOf(Mirror(hostLabel(it), it)) }.orEmpty()
    }

    private fun iframeSrc(html: String): String? = IFRAME.findAll(html).firstNotNullOfOrNull { tag ->
        val src = ProviderCryptoAndParsers.attr(tag.value, "src")
            .ifBlank { ProviderCryptoAndParsers.attr(tag.value, "data-src") }
            .trim()
            .takeIf { it.isNotEmpty() } ?: return@firstNotNullOfOrNull null
        if (src.startsWith("//")) "https:$src" else ProviderCryptoAndParsers.absoluteUrl(BASE, src)
    }

    private fun hostLabel(url: String): String {
        val host = runCatching { URI(url).host.orEmpty().removePrefix("www.") }.getOrDefault("")
        return host.substringBefore('.').replaceFirstChar { it.uppercase() }.ifBlank { "Mirror" }
    }

    private const val BASE = "https://animekhor.org"
}

internal class AnimekhorClient(private val http: ProviderHttpHelper) {
    private val episodeMaps = ConcurrentHashMap<Int, Map<Int, String>>()

    suspend fun extract(media: ProviderResolveMedia, ep: Int): NativeProviderResult? {
        val episodes = episodeMaps[media.anilistId] ?: buildCatalog(media)?.also {
            episodeMaps[media.anilistId] = it
        } ?: return null
        val page = episodes[ep] ?: return null
        val html = runCatching { http.getText(page, referer = "$BASE/", userAgent = UA) }.getOrNull() ?: return null
        val mirrors = AnimekhorParser.parseMirrors(html)
        if (mirrors.isEmpty()) return null
        return NativeProviderResult(
            servers = mirrors.take(8).mapIndexed { idx, mirror ->
                StreamServer(
                    id = "animekhor_sub_$idx",
                    name = "AnimeKhor (${mirror.label})",
                    quality = "Auto",
                    audioType = "Sub",
                    latencyMs = 120 + idx * 5,
                    kind = "embed",
                    url = mirror.url,
                    referer = page,
                    extraHeaders = mapOf("Referer" to page),
                    providerId = "animekhor",
                    audioCode = "sub"
                )
            }
        )
    }

    private suspend fun buildCatalog(media: ProviderResolveMedia): Map<Int, String>? {
        val queries = media.titles
            .flatMap { listOf(it, it.substringBefore(':').trim()) }
            .map { it.trim() }
            .filter { it.length >= 3 }
            .distinctBy { it.lowercase(Locale.US) }
            .take(3)
        val candidates = queries.firstNotNullOfOrNull { q ->
            runCatching {
                AnimekhorParser.parseSearch(
                    http.getText("$BASE/?s=${ProviderHttpHelper.enc(q)}", referer = "$BASE/", userAgent = UA)
                )
            }.getOrDefault(emptyList()).takeIf { it.isNotEmpty() }
        }.orEmpty()
        if (candidates.isEmpty()) return null

        val expected = media.totalEpisodes.takeIf { it > 0 }
        val singleVideo = expected == 1
        val ranked = candidates.distinctBy { it.url }
            .map { cand ->
                val raw = if (cand.isComic) 0.0 else {
                    media.titles.maxOfOrNull { ProviderCryptoAndParsers.titleSelectionScore(it, cand.title) } ?: 0.0
                }
                val weighted = if (singleVideo == cand.isMovie) raw else raw * 0.65
                cand to weighted.coerceAtMost(1.0)
            }
            .filter { it.second >= 0.28 }
            .sortedByDescending { it.second }
            .take(3)

        return ranked.mapNotNull { (cand, score) ->
            val html = runCatching { http.getText(cand.url, referer = "$BASE/", userAgent = UA) }.getOrNull()
                ?: return@mapNotNull null
            val eps = AnimekhorParser.parseEpisodes(html)
            if (eps.isEmpty()) return@mapNotNull null
            val agreement = if (expected != null && expected > 0) {
                val ratio = minOf(eps.size, expected).toDouble() / maxOf(eps.size, expected).toDouble()
                0.45 + 0.55 * ratio
            } else {
                1.0
            }
            eps to (score * agreement)
        }.maxByOrNull { it.second }?.first
    }

    private companion object {
        const val BASE = "https://animekhor.org"
        const val UA =
            "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/137.0.0.0 Mobile Safari/537.36"
    }
}
