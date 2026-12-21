package com.example.data.remote.providers

import com.example.data.model.StreamServer
import org.json.JSONObject
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs

internal object AnimeHeavenParser {
    data class SearchResult(val path: String, val title: String)
    data class Episode(val number: Int, val gateKey: String)

    private val CARD_START = Regex(
        """<div\b[^>]*\bclass\s*=\s*['"][^'"]*\b(?:similarimg|chart)\b[^'"]*['"][^>]*>""",
        RegexOption.IGNORE_CASE
    )
    private val ANIME_ANCHOR = Regex(
        """<a\b[^>]*\bhref\s*=\s*['"]?(?:/)?(anime\.php\?[^'"\s>]+)""",
        RegexOption.IGNORE_CASE
    )
    private val NAME_ANCHOR = Regex(
        """<div\b[^>]*\bclass\s*=\s*['"][^'"]*\b(?:similarname|charttitle)\b[^'"]*['"][^>]*>\s*<a\b[^>]*>([\s\S]*?)</a>""",
        RegexOption.IGNORE_CASE
    )
    private val IMG_TAG = Regex("""<img\b[^>]*>""", RegexOption.IGNORE_CASE)
    private val GATE_ANCHOR = Regex(
        """gatea\(\s*(?:"|&quot;|')([0-9a-f]+)(?:"|&quot;|')\s*\)""",
        RegexOption.IGNORE_CASE
    )
    private val WATCH_NUMBER = Regex(
        """<div\b[^>]*\bwatch2\b[^>]*>\s*(\d+(?:\.\d+)?)\s*</div>""",
        RegexOption.IGNORE_CASE
    )
    private val SOURCE_TAG = Regex("""<source\b[^>]*>""", RegexOption.IGNORE_CASE)
    private val HTML_COMMENT = Regex("""<!--[\s\S]*?-->""")

    fun parseSearch(html: String): List<SearchResult> {
        val starts = CARD_START.findAll(html).map { it.range.last }.toList()
        return starts.mapIndexedNotNull { idx, start ->
            val end = starts.getOrNull(idx + 1) ?: html.length
            val block = html.substring(start, end)
            val path = ANIME_ANCHOR.find(block)?.groupValues?.get(1)?.takeIf { it.isNotBlank() }
                ?: return@mapIndexedNotNull null
            val title = NAME_ANCHOR.find(block)?.groupValues?.get(1)
                ?.let(ProviderCryptoAndParsers::stripTags)
                ?.takeIf { it.isNotBlank() }
                ?: IMG_TAG.find(block)?.value
                    ?.let { ProviderCryptoAndParsers.attr(it, "alt") }
                    ?.let(ProviderCryptoAndParsers::decodeEntities)
                    ?.takeIf { it.isNotBlank() }
                ?: return@mapIndexedNotNull null
            SearchResult(path = path.trimStart('/'), title = title.trim())
        }.distinctBy { it.path }
    }

    fun parseEpisodes(html: String): List<Episode> {
        val anchors = GATE_ANCHOR.findAll(html)
            .mapNotNull { m -> m.groupValues[1].takeIf { it.isNotBlank() }?.let { it to m.range.last } }
            .toList()
        return anchors.mapIndexedNotNull { idx, (gateKey, start) ->
            val end = anchors.getOrNull(idx + 1)?.second ?: html.length
            val number = WATCH_NUMBER.find(html.substring(start, end))
                ?.groupValues?.get(1)
                ?.toFloatOrNull()
                ?.toInt()
                ?: return@mapIndexedNotNull null
            Episode(number = number, gateKey = gateKey)
        }.distinctBy { it.number }.sortedBy { it.number }
    }

    fun videoUrls(html: String, gateKey: String? = null): List<String> {
        val cleaned = HTML_COMMENT.replace(html, "")
        val urls = SOURCE_TAG.findAll(cleaned).mapNotNull { tag ->
            ProviderCryptoAndParsers.attr(tag.value, "src")
                .let(ProviderCryptoAndParsers::decodeEntities)
                .trim()
                .takeIf { it.contains(".mp4", ignoreCase = true) }
        }.distinct().toList()
        if (gateKey.isNullOrBlank()) return urls
        val matched = urls.filter { it.contains("?$gateKey", ignoreCase = true) }
        return matched.ifEmpty { urls }
    }
}

internal class AnimeHeavenClient(private val http: ProviderHttpHelper) {
    private val pathCache = ConcurrentHashMap<Int, String>()

    suspend fun extract(media: ProviderResolveMedia, ep: Int): NativeProviderResult? {
        val base = BASE
        val queries = media.titles
            .flatMap { listOf(it, ProviderCryptoAndParsers.baseSeriesTitle(it)) }
            .map { it.trim() }
            .filter { it.length >= 2 }
            .distinctBy { it.lowercase(Locale.US) }
            .take(3)

        var animePath = pathCache[media.anilistId]
        if (animePath.isNullOrBlank()) {
            val candidates = queries.firstNotNullOfOrNull { q ->
                val html = runCatching {
                    http.getText("$base/search.php?s=${ProviderHttpHelper.enc(q)}", referer = "$base/")
                }.getOrNull() ?: return@firstNotNullOfOrNull null
                AnimeHeavenParser.parseSearch(html).takeIf { it.isNotEmpty() }
            }.orEmpty()
            val best = candidates.map { cand ->
                cand to (media.titles.maxOfOrNull {
                    ProviderCryptoAndParsers.titleSelectionScore(it, cand.title)
                } ?: 0.0)
            }.maxByOrNull { it.second } ?: return null
            if (best.second < 0.28) return null
            animePath = best.first.path
            pathCache[media.anilistId] = animePath
        }

        val animeHtml = runCatching {
            http.getText("$base/$animePath", referer = "$base/")
        }.getOrNull() ?: return null
        val episodes = AnimeHeavenParser.parseEpisodes(animeHtml)
        val entry = episodes.firstOrNull { it.number == ep } ?: return null

        val gateHtml = runCatching {
            http.getText(
                url = "$base/gate.php",
                referer = "$base/$animePath",
                headers = mapOf("Cookie" to "key=${entry.gateKey}")
            )
        }.getOrNull() ?: return null

        val urls = AnimeHeavenParser.videoUrls(gateHtml, entry.gateKey)
            .map { ProviderCryptoAndParsers.absoluteUrl(base, it) }
            .filter { it.startsWith("http", ignoreCase = true) }
            .distinct()
        if (urls.isEmpty()) return null

        return NativeProviderResult(
            servers = urls.mapIndexed { idx, url ->
                StreamServer(
                    id = "animeheaven_sub_$idx",
                    name = if (idx == 0) "AnimeHeaven" else "AnimeHeaven Mirror ${idx + 1}",
                    quality = "720p",
                    audioType = "Sub",
                    latencyMs = 70 + idx * 10,
                    kind = "mp4",
                    url = url,
                    referer = "",
                    extraHeaders = emptyMap(),
                    providerId = "animeheaven",
                    audioCode = "sub"
                )
            }
        )
    }

    private companion object {
        const val BASE = "https://animeheaven.me"
    }
}

internal object AniDbAppParser {
    data class Candidate(val slug: String, val siteId: Int, val title: String)
    data class ExternalIds(val anilistId: Int?, val malId: Int?)
    data class Episode(val id: Int, val number: Int)
    data class Server(val audio: String, val path: String)
    data class CataloguePost(val id: Int, val title: String, val type: String?, val year: Int?)

    private val SUGGESTION_ITEM = Regex(
        """<a\b[^>]*\bdata-search-item\b[^>]*>[\s\S]*?</a>""",
        RegexOption.IGNORE_CASE
    )
    private val OPEN_A = Regex("""<a\b[^>]*>""", RegexOption.IGNORE_CASE)
    private val SLUG_RE = Regex("""/anime/([^/?#]+)""", RegexOption.IGNORE_CASE)
    private val SITE_ID_RE = Regex("""-(\d+)$""")
    private val TITLE_P = Regex(
        """<p\b[^>]*class=["'][^"']*\btext-sm\b[^"']*["'][^>]*>([\s\S]*?)</p>""",
        RegexOption.IGNORE_CASE
    )
    private val ANILIST_RE = Regex("""https://anilist\.co/anime/(\d+)""", RegexOption.IGNORE_CASE)
    private val MAL_RE = Regex("""https://myanimelist\.net/anime/(\d+)""", RegexOption.IGNORE_CASE)
    private val YEAR_RE = Regex("""\b(\d{4})\b""")

    fun searchResults(html: String): List<Candidate> = SUGGESTION_ITEM.findAll(html).mapNotNull { m ->
        val openTag = OPEN_A.find(m.value)?.value ?: return@mapNotNull null
        val href = ProviderCryptoAndParsers.attr(openTag, "href")
        val slug = SLUG_RE.find(href)?.groupValues?.get(1) ?: return@mapNotNull null
        val siteId = SITE_ID_RE.find(slug)?.groupValues?.get(1)?.toIntOrNull() ?: return@mapNotNull null
        val title = TITLE_P.find(m.value)?.groupValues?.get(1)
            ?.let(ProviderCryptoAndParsers::stripTags)
            .orEmpty()
            .ifBlank { slug.replace('-', ' ') }
        Candidate(slug, siteId, title)
    }.distinctBy { it.slug }.toList()

    fun externalIds(html: String): ExternalIds = ExternalIds(
        anilistId = ANILIST_RE.find(html)?.groupValues?.get(1)?.toIntOrNull(),
        malId = MAL_RE.find(html)?.groupValues?.get(1)?.toIntOrNull()
    )

    fun episodes(root: JSONObject?): List<Episode> {
        val arr = root?.optJSONArray("list") ?: return emptyList()
        return (0 until arr.length()).mapNotNull { i ->
            val row = arr.optJSONObject(i) ?: return@mapNotNull null
            val id = row.optString("id").toIntOrNull() ?: row.optInt("id", -1)
            val num = row.optString("number").toIntOrNull() ?: row.optInt("number", -1)
            if (id <= 0 || num <= 0) return@mapNotNull null
            Episode(id = id, number = num)
        }.distinctBy { it.number }.sortedBy { it.number }
    }

    fun servers(root: JSONObject?): List<Server> {
        val arr = root?.optJSONArray("list") ?: return emptyList()
        return (0 until arr.length()).mapNotNull { i ->
            val row = arr.optJSONObject(i) ?: return@mapNotNull null
            val lang = row.optString("lang").trim().lowercase(Locale.US)
            val path = row.optString("id").trim()
            if (lang.isBlank() || path.isBlank()) return@mapNotNull null
            Server(audio = lang, path = path)
        }.distinctBy { it.path }
    }

    fun serverForAudio(servers: List<Server>, audio: String): Server? =
        servers.firstOrNull { it.audio.equals(audio, ignoreCase = true) }
            ?: servers.firstOrNull { it.path.endsWith(if (audio.equals("dub", true)) "/eng" else "/jpn") }

    fun catalogueSearch(root: JSONObject?): List<Int> {
        val posts = root?.optJSONArray("posts") ?: return emptyList()
        return (0 until posts.length()).mapNotNull { i ->
            posts.optJSONObject(i)?.optInt("id", -1)?.takeIf { it > 0 }
        }.distinct()
    }

    fun cataloguePost(root: JSONObject?): CataloguePost? {
        val obj = root ?: return null
        val id = obj.optInt("id", -1).takeIf { it > 0 } ?: return null
        val title = obj.optString("title").trim().takeIf { it.isNotBlank() } ?: return null
        val type = obj.optString("type").trim().takeIf { it.isNotBlank() }
        val year = YEAR_RE.find(obj.optString("premiered"))?.groupValues?.get(1)?.toIntOrNull()
        return CataloguePost(id = id, title = title, type = type, year = year)
    }

    fun yearDistance(a: Int?, b: Int?): Int = if (a == null || b == null) 0 else abs(a - b)

    fun inferOffset(numbers: List<Int>, expectedCount: Int): Int {
        val valid = numbers.filter { it > 0 }
        if (valid.isEmpty() || expectedCount <= 0) return 0
        val min = valid.min()
        val max = valid.max()
        return if (min > expectedCount || (min > 1 && max - min + 1 >= expectedCount)) min - 1 else 0
    }
}

internal class AniDbAppClient(private val http: ProviderHttpHelper) {
    private val exactPostIds = ConcurrentHashMap<Int, Int>()
    private val guessedPostIds = ConcurrentHashMap<Int, Int>()

    suspend fun extract(media: ProviderResolveMedia, ep: Int, channel: String): NativeProviderResult? {
        val postId = resolvePostId(media) ?: return null
        val epJson = playGet("anime/$postId/episodes") ?: return null
        val episodes = AniDbAppParser.episodes(epJson)
        if (episodes.isEmpty()) return null
        val offset = AniDbAppParser.inferOffset(episodes.map { it.number }, media.totalEpisodes)
        val targetEp = episodes.firstOrNull { it.number == ep + offset } ?: return null

        val srvJson = playGet("episode/${targetEp.id}/servers") ?: return null
        val servers = AniDbAppParser.servers(srvJson)
        val server = AniDbAppParser.serverForAudio(servers, channel) ?: return null

        val iframeJson = playGet("episode/${server.path}/iframe") ?: return null
        val link = iframeJson.optString("link").trim().takeIf { it.startsWith("http", ignoreCase = true) }
            ?: return null

        val audioLabel = if (channel == "dub") "Dub" else "Sub"
        return NativeProviderResult(
            servers = listOf(
                StreamServer(
                    id = "anidbapp_$channel",
                    name = "AniDB App",
                    quality = if (channel == "dub") "AniDB App English" else "AniDB App Japanese",
                    audioType = audioLabel,
                    latencyMs = 95,
                    kind = if (link.contains(".m3u8", true)) "hls" else "mp4",
                    url = link,
                    referer = "",
                    extraHeaders = emptyMap(),
                    providerId = "anidbapp",
                    audioCode = channel
                )
            )
        )
    }

    private suspend fun resolvePostId(media: ProviderResolveMedia): Int? {
        exactPostIds[media.anilistId]?.let { return it }
        guessedPostIds[media.anilistId]?.let { return it }

        val titles = media.titles.map { it.trim() }.filter { it.length >= 2 }.distinct()
        if (titles.isEmpty()) return null

        // 1. Try anidb.app suggestions when not redirecting to anilab.so
        val exact = tryExactWebsiteLookup(media, titles)
        if (exact != null) {
            exactPostIds[media.anilistId] = exact
            return exact
        }

        // 2. Fallback to anilab2.amdapi.click catalogue search + post detail
        val postIds = titles.firstNotNullOfOrNull { q ->
            val resp = runCatching {
                http.getBytes(
                    url = "$CATALOGUE_API/search?query=${ProviderHttpHelper.enc(q)}&page=1",
                    headers = mapOf("Accept" to "application/json, */*"),
                    userAgent = USER_AGENT
                )
            }.getOrNull() ?: return@firstNotNullOfOrNull null
            if (!resp.isSuccessful) return@firstNotNullOfOrNull null
            val ids = runCatching { AniDbAppParser.catalogueSearch(JSONObject(resp.text())) }
                .getOrDefault(emptyList())
            ids.takeIf { it.isNotEmpty() }
        }.orEmpty()
        if (postIds.isEmpty()) return null

        val posts = postIds.take(6).mapNotNull { id ->
            val resp = runCatching {
                http.getBytes(
                    url = "$CATALOGUE_API/post?id=$id",
                    headers = mapOf("Accept" to "application/json, */*"),
                    userAgent = USER_AGENT
                )
            }.getOrNull() ?: return@mapNotNull null
            if (!resp.isSuccessful) return@mapNotNull null
            runCatching { AniDbAppParser.cataloguePost(JSONObject(resp.text())) }.getOrNull()
        }
        val filtered = posts.filter { post ->
            AniDbAppParser.yearDistance(media.year, post.year) <= 1
        }.ifEmpty { posts }

        val best = filtered.map { post ->
            post to (titles.maxOfOrNull { ProviderCryptoAndParsers.titleSelectionScore(it, post.title) } ?: 0.0)
        }.filter { it.second >= 0.28 }
            .sortedWith(
                compareBy<Pair<AniDbAppParser.CataloguePost, Double>> {
                    AniDbAppParser.yearDistance(media.year, it.first.year)
                }.thenByDescending { it.second }
            ).firstOrNull()?.first ?: return null

        guessedPostIds[media.anilistId] = best.id
        return best.id
    }

    private suspend fun tryExactWebsiteLookup(media: ProviderResolveMedia, titles: List<String>): Int? {
        val candidates = linkedMapOf<String, AniDbAppParser.Candidate>()
        for (q in titles.take(2)) {
            val resp = runCatching {
                http.getBytes(
                    url = "$WEB_BASE/search/suggestions?q=${ProviderHttpHelper.enc(q)}",
                    referer = "$WEB_BASE/home",
                    headers = mapOf(
                        "Accept" to "text/html, */*",
                        "X-Requested-With" to "XMLHttpRequest"
                    ),
                    userAgent = USER_AGENT
                )
            }.getOrNull() ?: continue
            // If anidb.app 302-redirects to anilab.so landing page, abort website path immediately
            if (!resp.finalUrl.contains("anidb.app", ignoreCase = true) || !resp.isSuccessful) {
                return null
            }
            AniDbAppParser.searchResults(resp.text()).forEach { c ->
                candidates.putIfAbsent(c.slug, c)
            }
        }
        if (candidates.isEmpty()) return null
        val ordered = candidates.values.sortedByDescending { c ->
            titles.maxOfOrNull { ProviderCryptoAndParsers.titleSelectionScore(it, c.title) } ?: 0.0
        }
        for (c in ordered.take(6)) {
            val pageResp = runCatching {
                http.getBytes(
                    url = "$WEB_BASE/anime/${c.slug}",
                    referer = "$WEB_BASE/home",
                    headers = mapOf("Accept" to "text/html, */*"),
                    userAgent = USER_AGENT
                )
            }.getOrNull() ?: continue
            if (!pageResp.finalUrl.contains("anidb.app", ignoreCase = true) || !pageResp.isSuccessful) continue
            val ids = AniDbAppParser.externalIds(pageResp.text())
            val exactAni = ids.anilistId == media.anilistId
            val exactMal = ids.anilistId == null && media.malId != null && ids.malId == media.malId
            if (exactAni || exactMal) return POST_ID_BASE + c.siteId
        }
        return null
    }

    private suspend fun playGet(path: String): JSONObject? {
        val resp = runCatching {
            http.getBytes(
                url = "$PLAY_API/$path",
                referer = PLAY_REFERER,
                headers = mapOf(
                    "Accept" to "application/json, */*",
                    "X-Requested-With" to "PLAY"
                ),
                userAgent = USER_AGENT
            )
        }.getOrNull() ?: return null
        if (!resp.isSuccessful) return null
        return runCatching { JSONObject(resp.text()) }.getOrNull()
    }

    private companion object {
        const val WEB_BASE = "https://anidb.app"
        const val PLAY_API = "https://play.anidb.app/api"
        const val CATALOGUE_API = "https://anilab2.amdapi.click/api"
        const val PLAY_REFERER = "https://play.app/"
        const val POST_ID_BASE = 1_000_000_000
        const val USER_AGENT = "Miruro Android/1.0"
    }
}
