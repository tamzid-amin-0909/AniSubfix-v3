package com.example.data.remote.providers

import com.example.data.model.StreamServer
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withTimeoutOrNull
import java.net.URI
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

internal object RareAnimesParser {
    data class SearchResult(val url: String, val title: String)
    data class ServerLink(val url: String, val anchor: String)
    data class Episode(val number: Int, val languages: Map<String, List<ServerLink>>)

    private val EPISODE_HEAD = Regex(""">\s*Episode\s+0*(\d+)""", RegexOption.IGNORE_CASE)
    private val LANGUAGE = Regex("""\b(Hindi|Tamil|Telugu)\b""", RegexOption.IGNORE_CASE)
    private val TITLE_BOILERPLATE = Regex(
        """\s*(?:[-–—:|]\s*)?\b(?:Season|Episodes?|Hindi|Tamil|Telugu|Bengali|Malayalam|""" +
            """Dubbed|Dual\s+Audio|Download|Watch|Complete|Uncut|Movie|Film|Series)\b""",
        RegexOption.IGNORE_CASE
    )
    private val ZIPPER_LINK = Regex(
        """<a\b[^>]*?href="(https?://codedew\.com/zipper/\?url=[^"]+)"[^>]*>([\s\S]*?)</a>""",
        RegexOption.IGNORE_CASE
    )
    private val ENTRY_CONTENT = Regex("""<div\b[^>]*\bentry-content\b[^>]*>""", RegexOption.IGNORE_CASE)
    private val ENTRY_CONTENT_END = Regex("""herald-related|herald-single-tags|<footer\b""", RegexOption.IGNORE_CASE)
    private val IFRAME_EMBED = Regex(
        """<iframe\b[^>]*?\bsrc="(https?://[a-z0-9.-]+/embed/[A-Za-z0-9]+)"""",
        RegexOption.IGNORE_CASE
    )
    private val BARE_EMBED = Regex("""https://[a-z0-9.-]+/embed/[A-Za-z0-9]+""")
    private val FEED_ITEM = Regex("""<item>([\s\S]*?)</item>""", RegexOption.IGNORE_CASE)
    private val FEED_LINK = Regex("""<link>([\s\S]*?)</link>""", RegexOption.IGNORE_CASE)
    private val FEED_TITLE = Regex("""<title>([\s\S]*?)</title>""", RegexOption.IGNORE_CASE)
    private val CDATA = Regex("""<!\[CDATA\[|]]>""")
    private val SEASON_RE = Regex("""\bseason\s*0*(\d+)\b|\b(\d+)(?:st|nd|rd|th)\s+season\b|\bpart\s*0*(\d+)\b""", RegexOption.IGNORE_CASE)

    fun parseSearchFeed(body: String): List<SearchResult>? {
        if (!body.trimStart().startsWith("<?xml")) return null
        return FEED_ITEM.findAll(body).mapNotNull { item ->
            val block = item.groupValues[1]
            val url = FEED_LINK.find(block)?.groupValues?.get(1)?.trim()?.takeIf { it.isNotBlank() }
                ?: return@mapNotNull null
            val title = FEED_TITLE.find(block)?.groupValues?.get(1)
                ?.let { CDATA.replace(it, "") }
                ?.let(ProviderCryptoAndParsers::decodeEntities)
                ?.trim()
                ?.takeIf { it.isNotBlank() }
                ?: return@mapNotNull null
            SearchResult(url, title)
        }.distinctBy { it.url }.toList()
    }

    fun seriesTitle(postTitle: String): String {
        val cut = TITLE_BOILERPLATE.find(postTitle)?.range?.first ?: postTitle.length
        return postTitle.substring(0, cut).trim().trim('-', '–', '—', ':', '|', '(', '[').trim()
    }

    fun seasonNumber(title: String): Int? {
        val m = SEASON_RE.find(title) ?: return null
        return listOf(m.groupValues[1], m.groupValues[2], m.groupValues[3])
            .firstOrNull { it.isNotBlank() }
            ?.toIntOrNull()
    }

    fun parseEpisodes(html: String, defaultLanguage: String = "hindi"): List<Episode> {
        val heads = EPISODE_HEAD.findAll(html).toList()
        return heads.mapIndexed { index, head ->
            val end = heads.getOrNull(index + 1)?.range?.first ?: html.length
            val block = html.substring(head.range.first, end)
            val labels = LANGUAGE.findAll(block).toList()
            val languages = if (labels.isEmpty()) {
                links(block).takeIf { it.isNotEmpty() }?.let { mapOf(defaultLanguage to it) }.orEmpty()
            } else {
                labels.mapIndexedNotNull { labelIndex, label ->
                    val sectionEnd = labels.getOrNull(labelIndex + 1)?.range?.first ?: block.length
                    val sectionLinks = links(block.substring(label.range.first, sectionEnd))
                    if (sectionLinks.isEmpty()) null else label.value.lowercase(Locale.US) to sectionLinks
                }.toMap()
            }
            Episode(head.groupValues[1].toInt(), languages)
        }.filter { it.languages.isNotEmpty() }.distinctBy { it.number }
    }

    fun parseMovie(html: String, defaultLanguage: String = "hindi"): Episode? {
        val start = ENTRY_CONTENT.find(html)?.range?.last?.plus(1) ?: 0
        val end = ENTRY_CONTENT_END.find(html, start)?.range?.first ?: html.length
        val body = html.substring(start, end)
        val labels = LANGUAGE.findAll(body).toList()
        val languages = if (labels.isEmpty()) {
            decodableLinks(body).takeIf { it.isNotEmpty() }?.let { mapOf(defaultLanguage to it) }.orEmpty()
        } else {
            labels.mapIndexedNotNull { index, label ->
                val secEnd = labels.getOrNull(index + 1)?.range?.first ?: body.length
                decodableLinks(body.substring(label.range.first, secEnd))
                    .takeIf { it.isNotEmpty() }
                    ?.let { label.value.lowercase(Locale.US) to it }
            }.groupBy({ it.first }, { it.second }).mapValues { (_, lks) -> lks.flatten() }
        }
        return if (languages.isEmpty()) null else Episode(1, languages)
    }

    private fun decodableLinks(section: String): List<ServerLink> = links(section).filter {
        val letters = it.anchor.lowercase(Locale.US).filter(Char::isLetter)
        letters.contains("multiquality") || letters.contains("multquality")
    }

    private fun links(section: String): List<ServerLink> = ZIPPER_LINK.findAll(section).map { m ->
        ServerLink(
            url = ProviderCryptoAndParsers.decodeEntities(m.groupValues[1]),
            anchor = ProviderCryptoAndParsers.stripTags(m.groupValues[2])
        )
    }.toList()

    fun preferred(links: List<ServerLink>): ServerLink? =
        links.firstOrNull { it.anchor.lowercase(Locale.US).filter(Char::isLetter).contains("multiquality") }
            ?: links.firstOrNull { it.anchor.lowercase(Locale.US).filter(Char::isLetter).contains("multquality") }
            ?: links.firstOrNull { it.anchor.contains("watch", ignoreCase = true) }
            ?: links.firstOrNull()

    fun embedUrl(multiqualityHtml: String): String? =
        IFRAME_EMBED.find(multiqualityHtml)?.groupValues?.get(1)
            ?: BARE_EMBED.find(multiqualityHtml)?.value
}

internal class RareAnimesClient(private val http: ProviderHttpHelper) {
    private val catalogCache = ConcurrentHashMap<Int, List<RareAnimesParser.Episode>>()

    suspend fun extract(media: ProviderResolveMedia, ep: Int): NativeProviderResult? {
        val episodes = catalogCache[media.anilistId] ?: buildCatalog(media)?.also {
            catalogCache[media.anilistId] = it
        } ?: return null

        val episode = episodes.firstOrNull { it.number == ep } ?: return null
        val orderedLangs = listOf("hindi", "tamil", "telugu")
            .filter { !episode.languages[it].isNullOrEmpty() } +
            episode.languages.keys.filterNot { it in setOf("hindi", "tamil", "telugu") }

        val resolved = coroutineScope {
            orderedLangs.take(3).map { lang ->
                async {
                    val link = episode.languages[lang]?.let(RareAnimesParser::preferred) ?: return@async null
                    withTimeoutOrNull(4_500L) {
                        val multiquality = runCatching {
                            http.getText(link.url, referer = "$BASE/", userAgent = UA)
                        }.getOrNull() ?: return@withTimeoutOrNull null
                        val embedUrl = RareAnimesParser.embedUrl(multiquality) ?: return@withTimeoutOrNull null
                        StreamServer(
                            id = "rareanimes_${lang}_embed",
                            name = "RareAnimes (${lang.replaceFirstChar { it.uppercase() }})",
                            quality = "MultiQuality",
                            audioType = "Dub",
                            latencyMs = 120,
                            kind = "embed",
                            url = embedUrl,
                            referer = CODEDEW_ORIGIN,
                            extraHeaders = mapOf("Referer" to CODEDEW_ORIGIN),
                            providerId = "rareanimes",
                            audioCode = "dub"
                        )
                    }
                }
            }.awaitAll().filterNotNull()
        }
        return if (resolved.isNotEmpty()) NativeProviderResult(resolved.distinctBy { it.url }) else null
    }

    private suspend fun buildCatalog(media: ProviderResolveMedia): List<RareAnimesParser.Episode>? {
        val queries = media.titles
            .flatMap { listOf(ProviderCryptoAndParsers.baseSeriesTitle(it), it.substringBefore(':').trim(), it) }
            .map { it.trim() }
            .filter { it.length >= 3 }
            .distinctBy { it.lowercase(Locale.US) }
            .take(4)

        val rawHits = mutableListOf<RareAnimesParser.SearchResult>()
        for (q in queries) {
            for (page in 1..2) {
                val path = "$BASE/search/${ProviderHttpHelper.enc(q)}/feed/rss2/" +
                    if (page > 1) "?paged=$page" else ""
                val body = runCatching { http.getText(path, referer = "$BASE/", userAgent = UA) }.getOrNull() ?: break
                val parsed = RareAnimesParser.parseSearchFeed(body) ?: break
                rawHits += parsed
                if (parsed.size < 6) break
            }
            if (rawHits.isNotEmpty()) break
        }
        if (rawHits.isEmpty()) return null

        val explicitSeason = media.titles.firstNotNullOfOrNull(RareAnimesParser::seasonNumber)
        val ranked = rawHits.distinctBy { it.url }
            .map { cand ->
                val baseTitle = RareAnimesParser.seriesTitle(cand.title)
                val sc = media.titles.maxOfOrNull {
                    maxOf(
                        ProviderCryptoAndParsers.titleSelectionScore(it, baseTitle),
                        ProviderCryptoAndParsers.titleSelectionScore(it, cand.title)
                    )
                } ?: 0.0
                cand to sc
            }
            .filter { it.second >= 0.45 }
            .sortedWith(
                compareByDescending<Pair<RareAnimesParser.SearchResult, Double>> { (cand, _) ->
                    val cs = RareAnimesParser.seasonNumber(cand.title)
                    when {
                        explicitSeason == null -> 1
                        cs == explicitSeason -> 2
                        cs == null -> 1
                        else -> 0
                    }
                }.thenByDescending { it.second }
                    .thenBy { RareAnimesParser.seasonNumber(it.first.title) ?: 1 }
            )

        for ((cand, _) in ranked.take(5)) {
            val html = runCatching { http.getText(cand.url, referer = "$BASE/", userAgent = UA) }.getOrNull() ?: continue
            val eps = RareAnimesParser.parseEpisodes(html)
            if (eps.isNotEmpty()) return eps
            if (media.totalEpisodes <= 1) {
                val movie = RareAnimesParser.parseMovie(html)
                if (movie != null) return listOf(movie)
            }
        }
        return null
    }

    private companion object {
        const val BASE = "https://www.rareanimes.mov"
        const val CODEDEW_ORIGIN = "https://codedew.com/"
        const val UA =
            "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/137.0.0.0 Mobile Safari/537.36"
    }
}

internal object AnimeDekhoParser {
    data class SearchResult(val url: String, val title: String)
    data class Episode(val number: Int, val url: String, val mediaType: Int = 2)
    data class Season(val number: Int?, val year: Int?, val episodes: List<Episode>)

    private val ARTICLE = Regex("""<article\b[^>]*>([\s\S]*?)</article>""", RegexOption.IGNORE_CASE)
    private val SEASON_START = Regex("""<div\b[^>]*class=["'][^"']*\bseasons-bx\b[^"']*["'][^>]*>""", RegexOption.IGNORE_CASE)
    private val LIST_START = Regex("""<ul\b[^>]*class=["'][^"']*\bseasons-lst\b[^"']*["'][^>]*>""", RegexOption.IGNORE_CASE)
    private val LI = Regex("""<li\b[^>]*>([\s\S]*?)</li>""", RegexOption.IGNORE_CASE)
    private val A_TAG = Regex("""<a\b[^>]*>""", RegexOption.IGNORE_CASE)
    private val H2 = Regex("""<h2\b[^>]*>([\s\S]*?)</h2>""", RegexOption.IGNORE_CASE)
    private val IFRAME = Regex("""<iframe\b[^>]*>""", RegexOption.IGNORE_CASE)
    private val EPISODE_LABEL = Regex("""\bS(\d+)\s*[-–]\s*E(\d+)\b""", RegexOption.IGNORE_CASE)
    private val EPISODE_PATH = Regex("""-(\d+)x(\d+)(?:/|$)""", RegexOption.IGNORE_CASE)
    private val TERM_RE = Regex("""(?:term|postid)-(\d+)""", RegexOption.IGNORE_CASE)
    private val BODY_RE = Regex("""<body\b[^>]*>""", RegexOption.IGNORE_CASE)

    fun parseSearch(html: String): List<SearchResult> = ARTICLE.findAll(html).mapNotNull { art ->
        val block = art.groupValues[1]
        val link = A_TAG.findAll(block).firstOrNull {
            ProviderCryptoAndParsers.attr(it.value, "class")
                .split(Regex("""\s+"""))
                .any { cls -> cls.equals("lnk-blk", ignoreCase = true) }
        } ?: return@mapNotNull null
        val url = ProviderCryptoAndParsers.attr(link.value, "href").takeIf { it.isNotBlank() } ?: return@mapNotNull null
        val title = H2.find(block)?.groupValues?.get(1)?.let(ProviderCryptoAndParsers::stripTags)
            ?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
        SearchResult(url, title)
    }.distinctBy { it.url }.toList()

    fun parseSeasons(html: String): List<Season> {
        val starts = SEASON_START.findAll(html).toList()
        return starts.mapNotNull { start ->
            val next = starts.firstOrNull { it.range.first > start.range.first }?.range?.first ?: html.length
            val segment = html.substring(start.range.first, next)
            val listStart = LIST_START.find(segment) ?: return@mapNotNull null
            val listEnd = segment.indexOf("</ul>", listStart.range.last + 1, ignoreCase = true)
                .takeIf { it >= 0 } ?: segment.length
            val header = segment.substring(0, listStart.range.first)
            val list = segment.substring(listStart.range.last + 1, listEnd)
            val number = Regex("""\bSeason\s*(?:<[^>]+>\s*)*(\d+)""", RegexOption.IGNORE_CASE)
                .find(header)?.groupValues?.get(1)?.toIntOrNull()
            val year = Regex("""\b(?:19|20)\d{2}\b""").find(header)?.value?.toIntOrNull()
            val episodes = LI.findAll(list).mapNotNull { item ->
                val block = item.groupValues[1]
                val url = A_TAG.findAll(block).firstNotNullOfOrNull { a ->
                    ProviderCryptoAndParsers.attr(a.value, "href")
                        .takeIf { it.contains("/epi/", ignoreCase = true) }
                } ?: return@mapNotNull null
                val label = EPISODE_LABEL.find(ProviderCryptoAndParsers.stripTags(block))
                val path = EPISODE_PATH.find(url)
                val sNum = label?.groupValues?.get(1)?.toIntOrNull() ?: path?.groupValues?.get(1)?.toIntOrNull()
                val eNum = label?.groupValues?.get(2)?.toIntOrNull() ?: path?.groupValues?.get(2)?.toIntOrNull()
                    ?: return@mapNotNull null
                if (number != null && sNum != null && number != sNum) return@mapNotNull null
                Episode(eNum, url)
            }.distinctBy { it.number }.sortedBy { it.number }.toList()
            Season(number, year, episodes).takeIf { episodes.isNotEmpty() }
        }
    }

    fun termId(html: String): String? {
        val body = BODY_RE.find(html)?.value ?: return null
        return TERM_RE.find(body)?.groupValues?.get(1)
    }

    fun iframeUrls(html: String, base: String): List<String> = IFRAME.findAll(html).mapNotNull { iframe ->
        val src = ProviderCryptoAndParsers.attr(iframe.value, "src")
            .ifBlank { ProviderCryptoAndParsers.attr(iframe.value, "data-src") }
            .trim()
            .takeIf { it.isNotEmpty() }
            ?: return@mapNotNull null
        ProviderCryptoAndParsers.absoluteUrl(base, src)
    }.distinct().toList()

    fun orderMirrors(urls: List<String>, base: String): List<String> {
        val baseHost = runCatching { URI(base).host.orEmpty() }.getOrDefault("")
        return urls.distinct().withIndex().sortedWith(
            compareBy<IndexedValue<String>>(
                { priority(it.value, baseHost) },
                { it.index }
            )
        ).map { it.value }
    }

    private fun priority(url: String, baseHost: String): Int {
        val uri = runCatching { URI(url) }.getOrNull() ?: return 80
        val host = uri.host.orEmpty().removePrefix("www.")
        val path = uri.path.orEmpty()
        return when {
            host.contains("abyssplayer") -> 0
            host.contains("vidmoly") -> 1
            host.contains("gdmirror") -> 2
            host.contains("vidcloud") -> 3
            host.contains("emturbovid") -> 4
            host != baseHost -> 20
            path.contains("/aaa/pixel/", ignoreCase = true) -> 40
            path.contains("/aaa/down/", ignoreCase = true) -> 100
            else -> 50
        }
    }
}

internal class AnimeDekhoClient(private val http: ProviderHttpHelper) {
    private val catalogCache = ConcurrentHashMap<Int, List<AnimeDekhoParser.Episode>>()

    suspend fun extract(media: ProviderResolveMedia, ep: Int): NativeProviderResult? {
        val episodes = catalogCache[media.anilistId] ?: buildCatalog(media)?.also {
            catalogCache[media.anilistId] = it
        } ?: return null

        val entry = episodes.firstOrNull { it.number == ep } ?: return null
        val pageHtml = runCatching { http.getText(entry.url, referer = "$BASE/", userAgent = UA) }.getOrNull()
            ?: return null
        val term = AnimeDekhoParser.termId(pageHtml) ?: return null

        val rawEmbeds = coroutineScope {
            (0..10).map { idx ->
                async {
                    withTimeoutOrNull(4_000L) {
                        val endpoint = "$BASE/?trdekho=$idx&trid=$term&trtype=${entry.mediaType}"
                        val body = runCatching { http.getText(endpoint, referer = entry.url, userAgent = UA) }
                            .getOrNull().orEmpty()
                        AnimeDekhoParser.iframeUrls(body, BASE)
                    }.orEmpty()
                }
            }.awaitAll().flatten()
        }
        val embeds = AnimeDekhoParser.orderMirrors(rawEmbeds, BASE)
        if (embeds.isEmpty()) return null

        return NativeProviderResult(
            servers = embeds.take(8).mapIndexed { idx, url ->
                val host = runCatching { URI(url).host.orEmpty().removePrefix("www.") }.getOrDefault("")
                val label = host.substringBefore('.').replaceFirstChar { it.uppercase() }.ifBlank { "Mirror ${idx + 1}" }
                StreamServer(
                    id = "animedekho_dub_$idx",
                    name = "AnimeDekho ($label)",
                    quality = "Hindi",
                    audioType = "Dub",
                    latencyMs = 120 + idx * 5,
                    kind = "embed",
                    url = url,
                    referer = entry.url,
                    extraHeaders = mapOf("Referer" to entry.url),
                    providerId = "animedekho",
                    audioCode = "dub"
                )
            }
        )
    }

    private suspend fun buildCatalog(media: ProviderResolveMedia): List<AnimeDekhoParser.Episode>? {
        val queries = media.titles
            .flatMap { listOf(ProviderCryptoAndParsers.baseSeriesTitle(it), it.substringBefore(':').trim(), it) }
            .map { it.trim() }
            .filter { it.length >= 3 }
            .distinctBy { it.lowercase(Locale.US) }
            .take(3)

        val candidates = queries.firstNotNullOfOrNull { q ->
            val html = runCatching {
                http.getText("$BASE/?s=${ProviderHttpHelper.enc(q)}", referer = "$BASE/", userAgent = UA)
            }.getOrNull() ?: return@firstNotNullOfOrNull null
            AnimeDekhoParser.parseSearch(html).takeIf { it.isNotEmpty() }
        }.orEmpty()
        if (candidates.isEmpty()) return null

        val ranked = candidates.map { c ->
            var sc = media.titles.maxOfOrNull { ProviderCryptoAndParsers.titleSelectionScore(it, c.title) } ?: 0.0
            val single = media.totalEpisodes <= 1
            if (single && c.url.contains("/movie", true)) sc *= 1.12
            if (!single && c.url.contains("/series", true)) sc *= 1.12
            c to sc.coerceAtMost(1.0)
        }.filter { it.second >= 0.28 }.sortedByDescending { it.second }

        val hint = media.titles.firstNotNullOfOrNull(RareAnimesParser::seasonNumber)
        for ((cand, _) in ranked.take(4)) {
            val html = runCatching { http.getText(cand.url, referer = "$BASE/", userAgent = UA) }.getOrNull() ?: continue
            val seasons = AnimeDekhoParser.parseSeasons(html)
            val chosen = (hint?.let { h -> seasons.firstOrNull { it.number == h } }
                ?: media.year?.let { y -> seasons.filter { it.year == y }.singleOrNull() }
                ?: seasons.firstOrNull { it.number == 1 }
                ?: seasons.firstOrNull())
            if (chosen != null && chosen.episodes.isNotEmpty()) return chosen.episodes
            if (seasons.isEmpty() && media.totalEpisodes <= 1 && AnimeDekhoParser.termId(html) != null) {
                return listOf(AnimeDekhoParser.Episode(1, cand.url, mediaType = 1))
            }
        }
        return null
    }

    private companion object {
        const val BASE = "https://animedekho.app"
        const val UA =
            "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/137.0.0.0 Mobile Safari/537.36"
    }
}
