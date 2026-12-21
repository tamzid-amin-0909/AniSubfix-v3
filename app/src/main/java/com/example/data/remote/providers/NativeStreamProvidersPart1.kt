package com.example.data.remote.providers

import com.example.data.model.StreamServer
import com.example.data.model.SubtitleTrack
import com.example.data.player.VttSubtitleParser
import com.example.data.remote.network.CloudflareInterceptor
import com.example.data.remote.network.MegaPlayCdnHealth
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

data class ProviderResolveMedia(
    val anilistId: Int,
    val malId: Int?,
    val titles: List<String>,
    val year: Int? = null,
    val totalEpisodes: Int = 12
)

data class NativeProviderResult(
    val servers: List<StreamServer>,
    val subtitles: List<SubtitleTrack> = emptyList(),
    val introRange: Pair<Int, Int>? = null,
    val outroRange: Pair<Int, Int>? = null
)

internal class NativeStreamProvidersPart1(private val http: ProviderHttpHelper) {

    private val slugCache = ConcurrentHashMap<String, String>()
    private val megaPlayRouteCache = ConcurrentHashMap<String, Pair<List<String>, Long>>()
    @Volatile
    private var animeKaiMirrorCursor = 0
    private val allAnimeSession by lazy { AllAnimeSessionClient(http) }
    private val animeHeavenClient by lazy { AnimeHeavenClient(http) }
    private val animeOnsenSearchToken = java.util.concurrent.atomic.AtomicReference<String?>(null)
    private val animeOnsenAccessToken = java.util.concurrent.atomic.AtomicReference<String?>(null)
    private val aniChanSessionMutex = kotlinx.coroutines.sync.Mutex()
    @Volatile
    private var aniChanSession: Pair<String, Long>? = null
    @Volatile
    private var preferredKaaBase: String? = null

    suspend fun resolve(
        providerId: String,
        media: ProviderResolveMedia,
        episode: Int,
        audio: String
    ): NativeProviderResult? {
        val channel = if (audio.equals("dub", ignoreCase = true)) "dub" else "sub"
        return when (providerId.lowercase()) {
            "anipm" -> extractAniPm(media.anilistId, episode, channel)
            "anichan" -> extractAniChan(media.anilistId, episode, channel)
            "zoko" -> extractZoko(media.malId, episode, channel)
            "anikoto" -> extractAniKoto(media, episode, channel)
            "allanime" -> extractAllAnime(media, episode, channel)
            "kaa" -> extractKickAssAnime(media, episode, channel)
            "animeonsen" -> extractAnimeOnsen(media, episode, channel)
            "animekai" -> extractAnimeKai(media, episode, channel)
            "animeheaven" -> extractAnimeHeaven(media, episode)
            "hianime" -> extractHiAnime(media, episode, channel)
            "sudatchi" -> extractSudatchi(media, episode, channel)
            else -> null
        }
    }

    // 1. Ani.pm -> playback-bootstrap -> settlar/session -> embed.settlar.io/api/embed/session
    private suspend fun extractAniPm(anilistId: Int, ep: Int, channel: String): NativeProviderResult? {
        val bootstrapUrl = "https://ani.pm/api/anime/playback-bootstrap/anilist/$anilistId?ep=$ep&lang=$channel&core=0"
        val boot = runCatching {
            JSONObject(http.getText(bootstrapUrl, referer = "https://ani.pm/"))
        }.getOrNull() ?: return null
        val effectiveLang = boot.optString("effectiveLanguage").trim()
        if (effectiveLang.isEmpty() || !effectiveLang.equals(channel, ignoreCase = true)) return null
        val selection = boot.optString("settlarSelection")
            .ifBlank { boot.optString("selection") }
            .ifBlank { boot.optJSONObject("data")?.optString("settlarSelection").orEmpty() }
            .ifBlank { boot.optJSONObject("data")?.optString("selection").orEmpty() }
        if (selection.isBlank()) return null

        val skipObj = boot.optJSONObject("skip")
        val intro = parseSkipObj(skipObj?.optJSONObject("op"))
        val outro = parseSkipObj(skipObj?.optJSONObject("ed"))

        val sessionUrl =
            "https://ani.pm/api/anime/settlar/session?selection=${ProviderHttpHelper.enc(selection)}&provider=anipm&ep=$ep&channel=$channel&telemetry=0"
        val sess = runCatching {
            JSONObject(http.getText(sessionUrl, referer = "https://ani.pm/"))
        }.getOrNull() ?: return null
        val embedUrl = sess.optString("embedUrl").ifBlank { return null }
        val token = embedUrl.substringAfter("t=", "").substringBefore("&").ifBlank { return null }
        val embedOrigin = ProviderHttpHelper.originFrom(embedUrl).ifBlank { "https://embed.settlar.io" }
        val embedData = runCatching {
            JSONObject(http.getText("$embedOrigin/api/embed/session?t=${ProviderHttpHelper.enc(token)}", referer = "https://ani.pm/"))
        }.getOrNull() ?: return null

        val source = embedData.optString("source").ifBlank {
            embedData.optJSONArray("sources")?.optJSONObject(0)?.optString("file").orEmpty()
        }.ifBlank { return null }

        val embedHeaders = mapOf("Referer" to "$embedOrigin/", "Origin" to embedOrigin)
        val subs = parseGenericSubtitleArray(
            arr = embedData.optJSONArray("subtitles") ?: embedData.optJSONArray("tracks"),
            providerId = "anipm",
            referer = "$embedOrigin/",
            headers = embedHeaders
        )
        val audioLabel = if (channel == "dub") "Dub" else "Sub"
        // Upstream AniPmProvider leaves Referer and Origin unset on Settlar HLS masters.
        return NativeProviderResult(
            servers = listOf(
                StreamServer(
                    id = "anipm_$channel",
                    name = "Ani.pm",
                    quality = "1080p",
                    audioType = audioLabel,
                    latencyMs = 55,
                    kind = if (source.contains(".m3u8", true)) "hls" else "mp4",
                    url = source,
                    referer = "",
                    extraHeaders = emptyMap(),
                    providerId = "anipm",
                    audioCode = channel
                )
            ),
            subtitles = subs,
            introRange = intro,
            outroRange = outro
        )
    }

    // 2. AniChan -> cached POST watch/session (cookie) -> GET watch/servers (1 retry on 401)
    private suspend fun getAniChanCookie(base: String, forceRefresh: Boolean = false): String? {
        if (!forceRefresh) {
            aniChanSession?.takeIf { System.currentTimeMillis() < it.second }?.let { return it.first }
        }
        return kotlinx.coroutines.sync.Mutex::class.let { _ ->
            val guard = aniChanSessionMutex
            guard.lock()
            try {
                if (!forceRefresh) {
                    aniChanSession?.takeIf { System.currentTimeMillis() < it.second }?.let { return it.first }
                } else {
                    aniChanSession = null
                }
                val sessResp = runCatching {
                    http.postJson("$base/api/watch/session", """{"token":""}""", referer = "$base/")
                }.getOrNull() ?: return null
                val cookiePair = sessResp.setCookies
                    .map { it.substringBefore(';').trim() }
                    .firstOrNull { it.startsWith("anichan_ws=") }
                    ?.takeIf { it.isNotBlank() }
                    ?: return null
                val expSec = runCatching { JSONObject(sessResp.text()).optDouble("exp", Double.NaN) }
                    .getOrNull()?.takeIf { !it.isNaN() && it > 0.0 }
                val expMs = expSec?.times(1000.0)?.toLong() ?: (System.currentTimeMillis() + 7_200_000L)
                aniChanSession = cookiePair to (expMs - 60_000L)
                cookiePair
            } finally {
                guard.unlock()
            }
        }
    }

    private suspend fun extractAniChan(anilistId: Int, ep: Int, channel: String): NativeProviderResult? {
        val base = "https://anichan.to"
        val cookie = getAniChanCookie(base) ?: return null
        val srvUrl = "$base/api/watch/servers?anilistId=$anilistId&ep=$ep&category=$channel"
        var resp = runCatching {
            http.getBytes(srvUrl, referer = "$base/", headers = mapOf("Accept" to "application/json", "Cookie" to cookie))
        }.getOrNull() ?: return null
        if (resp.code == 401) {
            val freshCookie = getAniChanCookie(base, forceRefresh = true) ?: return null
            resp = runCatching {
                http.getBytes(srvUrl, referer = "$base/", headers = mapOf("Accept" to "application/json", "Cookie" to freshCookie))
            }.getOrNull() ?: return null
        }
        if (!resp.isSuccessful) return null
        val json = runCatching { JSONObject(resp.text()) }.getOrNull() ?: return null

        val serversArr = json.optJSONArray("servers") ?: return null
        val orderedRaw = (0 until serversArr.length())
            .mapNotNull { serversArr.optJSONObject(it) }
            .filter { item ->
                val srvName = item.optString("name").trim()
                val rawStream = item.optString("stream").ifBlank { item.optString("url") }.trim()
                !srvName.startsWith("megaplay", true) &&
                    !srvName.equals("vidhawk", true) &&
                    rawStream.isNotBlank() &&
                    !rawStream.contains("/embed", true)
            }
            .sortedBy { it.optInt("rank", Int.MAX_VALUE) }
        if (orderedRaw.isEmpty()) return null

        val subs = (parseGenericSubtitleArray(
            arr = orderedRaw.first().optJSONArray("subtitles") ?: orderedRaw.first().optJSONArray("tracks"),
            providerId = "anichan",
            referer = "",
            headers = emptyMap(),
            baseUrl = base
        ).ifEmpty {
            parseGenericSubtitleArray(
                arr = json.optJSONArray("subtitles") ?: json.optJSONArray("tracks"),
                providerId = "anichan",
                referer = "",
                headers = emptyMap(),
                baseUrl = base
            )
        }).distinctBy { it.url }

        val audioLabel = if (channel == "dub") "Dub" else "Sub"
        val list = orderedRaw.mapIndexed { idx, item ->
            val srvName = item.optString("name").ifBlank { "AniChan" }
            val rawStream = item.optString("stream").ifBlank { item.optString("url") }.trim()
            val stream = ProviderCryptoAndParsers.absoluteUrl(base, rawStream).replace(" ", "%20")
            val qualityLabel = item.optString("label").trim().trimStart('★').trim()
                .ifBlank { item.optString("quality").trim() }
                .ifBlank { srvName }
            StreamServer(
                id = "anichan_${channel}_$idx",
                name = if (idx == 0) "AniChan" else "AniChan $srvName",
                quality = qualityLabel,
                audioType = audioLabel,
                latencyMs = 60 + idx * 10,
                kind = if (stream.contains(".m3u8", true)) "hls" else "mp4",
                url = stream,
                referer = "",
                extraHeaders = emptyMap(),
                providerId = "anichan",
                audioCode = channel
            )
        }
        return NativeProviderResult(list, subs)
    }

    // 3. Zoko -> zokoanime.video/stream/mal/{malId}/{ep}/{sub|dub} -> window.__P XOR "otaku-embed-v1"
    private suspend fun extractZoko(malId: Int?, ep: Int, channel: String): NativeProviderResult? {
        val mId = malId ?: return null
        val base = "https://zokoanime.video"
        val pageUrl = "$base/stream/mal/$mId/$ep/$channel"
        val html = runCatching { http.getText(pageUrl) }.getOrNull() ?: return null
        val obj = ProviderCryptoAndParsers.decodeZokoPayload(html) ?: return null

        val sourcesArr = obj.optJSONArray("sources")
        val rawUrl = obj.optString("src").trim()
            .ifBlank {
                if (sourcesArr != null && sourcesArr.length() > 0) {
                    val first = sourcesArr.optJSONObject(0)
                    first?.optString("src").orEmpty()
                        .ifBlank { first?.optString("file").orEmpty() }
                        .ifBlank { first?.optString("url").orEmpty() }
                } else {
                    obj.optString("file").ifBlank { obj.optString("url") }
                }
            }.trim()
        if (!rawUrl.startsWith("http", ignoreCase = true)) return null

        val zokoHeaders = mapOf("Referer" to "$base/", "Origin" to base)
        val rawSubArr = obj.optJSONArray("subtitles") ?: obj.optJSONArray("tracks")
        val sortedSubsJson = if (rawSubArr != null) {
            val rows = (0 until rawSubArr.length()).mapNotNull { rawSubArr.optJSONObject(it) }
                .sortedByDescending { it.optBoolean("default", false) }
            JSONArray().apply { rows.forEach { put(it) } }
        } else null
        val subs = parseGenericSubtitleArray(
            arr = sortedSubsJson,
            providerId = "zoko",
            referer = "$base/",
            headers = zokoHeaders
        )
        val skipObj = obj.optJSONObject("skip")
        val intro = parseSkipObj(skipObj?.optJSONObject("intro")) ?: parseSkipObj(obj.optJSONObject("intro"))
        val outro = parseSkipObj(skipObj?.optJSONObject("outro")) ?: parseSkipObj(obj.optJSONObject("outro"))
        val audioLabel = if (channel == "dub") "Dub" else "Sub"
        return NativeProviderResult(
            servers = listOf(
                StreamServer(
                    id = "zoko_$channel",
                    name = "Zoko",
                    quality = "1080p",
                    audioType = audioLabel,
                    latencyMs = 65,
                    kind = if (rawUrl.contains(".m3u8", true)) "hls" else "mp4",
                    url = rawUrl,
                    referer = "$base/",
                    extraHeaders = zokoHeaders,
                    providerId = "zoko",
                    audioCode = channel
                )
            ),
            subtitles = subs,
            introRange = intro,
            outroRange = outro
        )
    }

    // 4. AniKoto / MegaPlay -> megaplay.buzz/stream/ani/{id}/{ep}/{audio} or mal + anikototv.to AJAX fallback
    private suspend fun extractAniKoto(
        media: ProviderResolveMedia,
        ep: Int,
        channel: String
    ): NativeProviderResult? {
        runCatching { MegaPlayCdnHealth.refreshIfNeeded() }
        val primary = if (media.anilistId > 0) {
            val primaryUrl = "https://megaplay.buzz/stream/ani/${media.anilistId}/$ep/$channel"
            resolveMegaPlayUrl(primaryUrl, referer = "https://hianimes.re/", label = "AniKoto", audio = channel)
        } else {
            null
        }
        if (primary != null && primary.servers.any { it.kind.equals("hls", true) }) {
            return primary
        }
        if (media.malId != null) {
            val malUrl = "https://megaplay.buzz/stream/mal/${media.malId}/$ep/$channel"
            val malResult = resolveMegaPlayUrl(malUrl, referer = "https://hianimes.re/", label = "AniKoto", audio = channel)
            if (malResult != null && malResult.servers.any { it.kind.equals("hls", true) }) {
                return malResult
            }
        }
        val siteEmbed = resolveAniKotoSiteEmbed(media, ep, channel)
        if (siteEmbed != null) {
            val siteResult = resolveMegaPlayUrl(
                embedUrl = siteEmbed.first,
                referer = siteEmbed.second,
                label = "AniKoto",
                audio = channel,
                extraIntroOutro = siteEmbed.third
            )
            if (siteResult != null && siteResult.servers.any { it.kind.equals("hls", true) }) {
                return siteResult
            }
            if (siteResult != null && primary == null) return siteResult
        }
        return primary
    }

    private suspend fun resolveAniKotoSiteEmbed(
        media: ProviderResolveMedia,
        ep: Int,
        channel: String
    ): Triple<String, String, Pair<Pair<Int, Int>?, Pair<Int, Int>?>>? {
        val base = "https://anikototv.to"
        val xhrHeaders = mapOf("X-Requested-With" to "XMLHttpRequest")
        val cacheKey = if (media.anilistId > 0) "anikoto_site_${media.anilistId}" else null
        val cachedSlug = cacheKey?.let { slugCache[it] }
        val candidates = mutableListOf<Pair<String, Double>>()
        if (!cachedSlug.isNullOrBlank()) {
            candidates += cachedSlug to 1.0
        }
        for (query in media.titles.filter { it.isNotBlank() }.distinct().take(3)) {
            val json = runCatching {
                JSONObject(http.getText("$base/ajax/anime/search?keyword=${ProviderHttpHelper.enc(query)}", "$base/", xhrHeaders))
            }.getOrNull() ?: continue
            val html = json.optString("html").ifBlank { json.optString("result") }
            ANIKOTO_SEARCH_ANCHOR_REGEX.findAll(html).forEach { m ->
                val href = ProviderCryptoAndParsers.attr(m.groupValues[1], "href")
                val slug = Regex("""/watch/([^/?#"']+)""").find(href)?.groupValues?.get(1) ?: return@forEach
                val title = ProviderCryptoAndParsers.stripTags(m.groupValues[2]).ifBlank { slug.replace('-', ' ') }
                val score = media.titles.maxOfOrNull { ProviderCryptoAndParsers.titleSelectionScore(it, title) } ?: 0.0
                if (score >= 0.40) candidates += slug to score
            }
        }
        for ((slug, _) in candidates.distinctBy { it.first }.sortedByDescending { it.second }.take(6)) {
            val watchUrl = "$base/watch/$slug/ep-$ep"
            val watchHtml = runCatching { http.getText(watchUrl, "$base/") }.getOrNull() ?: continue
            val animeId = Regex("""data-anime-id=["'](\d+)["']""", RegexOption.IGNORE_CASE)
                .find(watchHtml)?.groupValues?.get(1) ?: continue
            val epJson = runCatching {
                JSONObject(http.getText("$base/ajax/episode/list/$animeId", watchUrl, xhrHeaders))
            }.getOrNull() ?: continue
            val epHtml = epJson.optString("html").ifBlank { epJson.optString("result") }
            val epTag = findAniKotoEpisodeTag(epHtml, media.malId, channel, ep) ?: continue
            val serverToken = ProviderCryptoAndParsers.attr(epTag, "data-ids").ifBlank { continue }
            val srvJson = runCatching {
                JSONObject(http.getText("$base/ajax/server/list?servers=${ProviderHttpHelper.enc(serverToken)}", watchUrl, xhrHeaders))
            }.getOrNull() ?: continue
            val srvHtml = srvJson.optString("html").ifBlank { srvJson.optString("result") }
            val linkId = findAniKotoServerLink(srvHtml, channel) ?: continue
            val resolved = runCatching {
                JSONObject(http.getText("$base/ajax/server?get=${ProviderHttpHelper.enc(linkId)}", watchUrl, xhrHeaders))
            }.getOrNull() ?: continue
            val resObj = resolved.optJSONObject("result") ?: resolved
            val embedUrl = resObj.optString("url").trim()
            if (embedUrl.startsWith("http", ignoreCase = true)) {
                if (cacheKey != null) slugCache[cacheKey] = slug
                val skipObj = resObj.optJSONObject("skip_data")
                val introArr = skipObj?.optJSONArray("intro")
                val outroArr = skipObj?.optJSONArray("outro")
                val intro = if (introArr != null && introArr.length() >= 2) {
                    introArr.optInt(0, -1).takeIf { it >= 0 }?.let { s ->
                        introArr.optInt(1, -1).takeIf { it > s }?.let { e -> s to e }
                    }
                } else null
                val outro = if (outroArr != null && outroArr.length() >= 2) {
                    outroArr.optInt(0, -1).takeIf { it >= 0 }?.let { s ->
                        outroArr.optInt(1, -1).takeIf { it > s }?.let { e -> s to e }
                    }
                } else null
                return Triple(embedUrl, "$base/", intro to outro)
            }
        }
        return null
    }

    internal fun findAniKotoEpisodeTag(html: String, malId: Int?, audio: String, ep: Int): String? {
        val audioAttr = if (audio == "dub") "data-dub" else "data-sub"
        val matches = ANIKOTO_ANY_ANCHOR_REGEX.findAll(html).mapNotNull { m ->
            val tag = m.value
            val num = ProviderCryptoAndParsers.attr(tag, "data-num").toIntOrNull()
            val slugNum = ProviderCryptoAndParsers.attr(tag, "data-slug").toIntOrNull()
            val wanted = (num == ep || slugNum == ep) &&
                ProviderCryptoAndParsers.attr(tag, audioAttr).let { it.isBlank() || it == "1" }
            tag.takeIf { wanted }
        }.toList()
        if (malId != null) {
            return matches.firstOrNull { ProviderCryptoAndParsers.attr(it, "data-mal") == malId.toString() }
        }
        return matches.firstOrNull()
    }

    private fun findAniKotoServerLink(html: String, audio: String): String? {
        fun items(fragment: String) = ANIKOTO_SERVER_ITEM_REGEX.findAll(fragment).map { it.value }.toList()
        val groups = ANIKOTO_SERVER_BLOCK_REGEX.findAll(html)
            .map { it.groupValues[1] to it.groupValues[2] }
            .toList()
        val candidates = if (groups.isEmpty()) {
            items(html)
        } else {
            groups.firstOrNull { (type, _) -> type.trim().equals(audio, ignoreCase = true) }
                ?.let { (_, fragment) -> items(fragment) }
                ?: return null
        }
        val preferred = candidates.firstOrNull {
            ProviderCryptoAndParsers.attr(it, "data-sv-id").equals("e54", ignoreCase = true) ||
                it.contains("Vidstream", ignoreCase = true)
        } ?: candidates.firstOrNull()
        return preferred?.let { ProviderCryptoAndParsers.attr(it, "data-link-id").takeIf(String::isNotBlank) }
    }

    suspend fun resolveMegaPlayUrl(
        embedUrl: String,
        referer: String,
        label: String,
        audio: String,
        extraIntroOutro: Pair<Pair<Int, Int>?, Pair<Int, Int>?>? = null
    ): NativeProviderResult? {
        runCatching { MegaPlayCdnHealth.refreshIfNeeded() }
        var effectiveEmbedUrl = embedUrl
        var html = runCatching { http.getText(effectiveEmbedUrl, referer = referer) }.getOrNull().orEmpty()
        var dataId = MEGAPLAY_DATA_ID_REGEX.find(html)?.groupValues?.get(1)
        if (dataId.isNullOrBlank()) {
            val iframeSrc = ProviderCryptoAndParsers.extractIframeSrcs(html).firstOrNull()
            if (!iframeSrc.isNullOrBlank()) {
                effectiveEmbedUrl = ProviderCryptoAndParsers.absoluteUrl(effectiveEmbedUrl, iframeSrc)
                html = runCatching { http.getText(effectiveEmbedUrl, referer = referer) }.getOrNull().orEmpty()
                dataId = MEGAPLAY_DATA_ID_REGEX.find(html)?.groupValues?.get(1)
            }
        }
        if (html.isBlank()) return null
        val hostOrigin = ProviderHttpHelper.originFrom(effectiveEmbedUrl).ifBlank { "https://megaplay.buzz" }
        val mpHeaders = mapOf("Referer" to "$hostOrigin/", "Origin" to hostOrigin)

        var metadataJson: JSONObject? = null
        var rawStreamUrl = ""
        val extraSubs = mutableListOf<SubtitleTrack>()

        if (!dataId.isNullOrBlank()) {
            val routes = discoverMegaPlayRoutes(hostOrigin, effectiveEmbedUrl, html)
            val encId = ProviderHttpHelper.enc(dataId)
            for (route in routes) {
                val cleanRoute = route.trimStart('/')
                val sourcesUrl = "$hostOrigin/$cleanRoute?id=$encId&id=$encId"
                val json = runCatching {
                    JSONObject(
                        http.getText(
                            sourcesUrl,
                            referer = "$hostOrigin/",
                            headers = mapOf("X-Requested-With" to "XMLHttpRequest")
                        )
                    )
                }.getOrNull() ?: continue
                if (metadataJson == null) metadataJson = json

                val extracted = extractMegaPlayStreamFromJson(json, hostOrigin, mpHeaders, extraSubs)
                if (extracted.isNotBlank()) {
                    metadataJson = json
                    rawStreamUrl = extracted
                    break
                }
            }
        }

        val subs = (extraSubs + parseGenericSubtitleArray(
            arr = metadataJson?.optJSONArray("tracks") ?: metadataJson?.optJSONArray("subtitles"),
            providerId = "anikoto",
            referer = "$hostOrigin/",
            headers = mpHeaders
        ))
        val intro = parseSkipObj(metadataJson?.optJSONObject("intro")) ?: extraIntroOutro?.first
        val outro = parseSkipObj(metadataJson?.optJSONObject("outro")) ?: extraIntroOutro?.second

        var verifiedUrl = rawStreamUrl
        if (verifiedUrl.isNotBlank() && verifiedUrl.contains(".m3u8", true) &&
            !http.isPlayableHls(verifiedUrl, "$hostOrigin/", mpHeaders)
        ) {
            val sibling = ProviderCryptoAndParsers.megaPlaySiblingRenditionUrl(verifiedUrl)
            verifiedUrl = if (sibling != null && http.isPlayableHls(sibling, "$hostOrigin/", mpHeaders)) {
                sibling
            } else {
                ""
            }
        }

        val normalizedSubs = subs.map { sub ->
            if (verifiedUrl.isNotBlank()) {
                sub.copy(url = ProviderCryptoAndParsers.megaPlaySubtitleOnStreamHost(sub.url, verifiedUrl))
            } else {
                sub
            }
        }.distinctBy { it.url }

        val servers = mutableListOf<StreamServer>()
        val audioLabel = if (audio == "dub") "Dub" else "Sub"
        if (verifiedUrl.isNotBlank()) {
            servers += StreamServer(
                id = "${label.lowercase(Locale.US).replace(" ", "_")}_$audio",
                name = label,
                quality = "1080p",
                audioType = audioLabel,
                latencyMs = 70,
                kind = "hls",
                url = verifiedUrl,
                referer = "$hostOrigin/",
                extraHeaders = mpHeaders,
                providerId = "anikoto",
                audioCode = audio
            )
        }
        val embedPageAvailable = !dataId.isNullOrBlank() ||
            html.contains("jwplayer", ignoreCase = true) ||
            html.contains("<video", ignoreCase = true)
        if (embedPageAvailable) {
            servers += StreamServer(
                id = "${label.lowercase(Locale.US).replace(" ", "_")}_embed_$audio",
                name = "$label Embed",
                quality = "Auto",
                audioType = audioLabel,
                latencyMs = if (servers.isEmpty()) 105 else 135,
                kind = "embed",
                url = effectiveEmbedUrl,
                referer = referer,
                providerId = "anikoto",
                audioCode = audio
            )
        }
        return if (servers.isNotEmpty()) {
            NativeProviderResult(
                servers = servers,
                subtitles = normalizedSubs,
                introRange = intro,
                outroRange = outro
            )
        } else {
            null
        }
    }

    private suspend fun discoverMegaPlayRoutes(
        origin: String,
        embedUrl: String,
        pageHtml: String
    ): List<String> {
        val now = System.currentTimeMillis()
        megaPlayRouteCache[origin]?.takeIf { now < it.second }?.let { return it.first }
        val inlineRoutes = MEGAPLAY_ROUTE_REGEX.findAll(pageHtml).map { it.groupValues[1] }.toList()
        val scriptUrls = HTML_SCRIPT_SRC_REGEX.findAll(pageHtml)
            .map { ProviderCryptoAndParsers.absoluteUrl(embedUrl, it.groupValues[1]) }
            .filter { it.startsWith("$origin/") }
            .distinct()
            .sortedByDescending { it.contains("newclient", ignoreCase = true) }
            .take(3)
            .toList()
        val scriptRoutes = scriptUrls.firstNotNullOfOrNull { scriptUrl ->
            val js = runCatching { http.getText(scriptUrl, referer = embedUrl) }.getOrNull() ?: return@firstNotNullOfOrNull null
            MEGAPLAY_ROUTE_REGEX.findAll(js).map { it.groupValues[1] }.distinct().takeIf { it.any() }?.toList()
        }.orEmpty()
        val combined = (scriptRoutes + inlineRoutes)
            .distinct()
            .sortedWith(compareByDescending<String> { it.length }.thenBy { it }) + "stream/getSources"
        val finalRoutes = combined.distinct()
        if (scriptRoutes.isNotEmpty()) {
            megaPlayRouteCache[origin] = finalRoutes to (now + 10L * 60L * 1_000L)
        }
        return finalRoutes
    }

    private fun extractMegaPlayStreamFromJson(
        json: JSONObject,
        hostOrigin: String,
        mpHeaders: Map<String, String>,
        extraSubs: MutableList<SubtitleTrack>
    ): String {
        val plain = when (val srcNode = json.opt("sources")) {
            is JSONObject -> srcNode.optString("file").ifBlank { srcNode.optString("url") }
            is JSONArray -> srcNode.optJSONObject(0)?.optString("file").orEmpty()
                .ifBlank { srcNode.optJSONObject(0)?.optString("url").orEmpty() }
            else -> ""
        }.trim()
        if (plain.startsWith("http", ignoreCase = true)) return plain

        val encPayload = json.optString("enc").ifBlank { json.optString("sources") }.trim()
        if (encPayload.isBlank()) return ""
        val decryptedText = if (!encPayload.startsWith("[") && !encPayload.startsWith("{")) {
            runCatching { ProviderCryptoAndParsers.decryptMegaPlayEnc(encPayload) }.getOrNull()
        } else {
            encPayload
        } ?: return ""
        val trimmed = decryptedText.trim()
        return when {
            trimmed.startsWith("[") -> {
                val arr = runCatching { JSONArray(trimmed) }.getOrNull()
                arr?.optJSONObject(0)?.optString("file").orEmpty()
                    .ifBlank { arr?.optJSONObject(0)?.optString("url").orEmpty() }
            }
            trimmed.startsWith("{") -> {
                val obj = runCatching { JSONObject(trimmed) }.getOrNull()
                obj?.optJSONArray("tracks")?.let {
                    extraSubs += parseGenericSubtitleArray(
                        arr = it,
                        providerId = "anikoto",
                        referer = "$hostOrigin/",
                        headers = mpHeaders
                    )
                }
                obj?.optString("file").orEmpty()
                    .ifBlank { obj?.optJSONArray("sources")?.optJSONObject(0)?.optString("file").orEmpty() }
            }
            trimmed.startsWith("http", ignoreCase = true) -> trimmed
            else -> ""
        }
    }

    // 5. MKissa (AllAnime) -> dynamic bundle crypto + current route (api.mkissa.net) + legacy fallback + external extractors
    private suspend fun extractAllAnime(media: ProviderResolveMedia, ep: Int, channel: String): NativeProviderResult? {
        return allAnimeSession.extractEpisode(media, ep, channel)
    }

    // 6. KickAssAnime -> kaa.al (with kaa.lt fallback) API search -> episodes -> VidStreaming / player HTML -> krussdomi HLS
    private suspend fun extractKickAssAnime(media: ProviderResolveMedia, ep: Int, channel: String): NativeProviderResult? {
        val candidateBases = (listOfNotNull(preferredKaaBase) + listOf("https://kaa.al", "https://kaa.lt")).distinct()
        val playerOrigin = "https://krussdomi.com"
        val hlsBase = "https://hls.krussdomi.com/manifest"
        val cacheKey = "kaa_${media.anilistId}"
        var activeBase = preferredKaaBase ?: "https://kaa.al"
        var slug = slugCache[cacheKey]?.let { encoded ->
            if ('|' in encoded) {
                activeBase = encoded.substringBefore('|').ifBlank { activeBase }
                encoded.substringAfter('|')
            } else {
                encoded
            }
        }
        if (slug.isNullOrBlank()) {
            val queries = media.titles.filter { it.isNotBlank() }.distinct().take(3)
            val candidates = mutableListOf<Triple<String, String, Int?>>()
            for (candBase in candidateBases) {
                val candApi = "$candBase/api"
                var answered = false
                for (q in queries) {
                    val searchResp = runCatching {
                        http.postJson("$candApi/fsearch", JSONObject().apply { put("query", q) }.toString(), referer = "$candBase/")
                    }.getOrNull() ?: continue
                    if (!searchResp.isSuccessful) continue
                    answered = true
                    val finalBase = ProviderHttpHelper.originFrom(searchResp.finalUrl).ifBlank { candBase }
                    activeBase = finalBase
                    preferredKaaBase = finalBase
                    val arr = runCatching { JSONObject(searchResp.text()).optJSONArray("result") }.getOrNull() ?: continue
                    for (i in 0 until arr.length()) {
                        val item = arr.optJSONObject(i) ?: continue
                        val sl = item.optString("slug").ifBlank { continue }
                        val cand = item.optString("title_en").ifBlank { item.optString("title") }.ifBlank { sl }
                        val year = if (item.has("year") && !item.isNull("year")) item.optInt("year") else null
                        candidates += Triple(sl, cand, year)
                    }
                }
                if (answered && candidates.isNotEmpty()) break
            }
            var bestSlug: String? = null
            var bestScore = -1.0
            for ((sl, title, year) in candidates.distinctBy { it.first }) {
                var sc = media.titles.maxOf { ProviderCryptoAndParsers.titleSelectionScore(it, title) }
                if (media.year != null && year != null) {
                    sc = (sc * if (media.year == year) 1.15 else 0.55).coerceAtMost(1.0)
                }
                if (sc > bestScore) {
                    bestScore = sc
                    bestSlug = sl
                }
            }
            if (bestSlug.isNullOrBlank() || bestScore < 0.28) return null
            slug = bestSlug
            slugCache[cacheKey] = "$activeBase|$slug"
        }

        val base = activeBase
        val api = "$base/api"
        val locale = if (channel == "dub") "en-US" else "ja-JP"
        val epResp = runCatching {
            JSONObject(http.getText("$api/show/$slug/episodes?ep=$ep&lang=$locale", referer = "$base/"))
        }.getOrNull() ?: return null
        val epArr = epResp.optJSONArray("result") ?: return null
        var epSlug: String? = null
        for (i in 0 until epArr.length()) {
            val row = epArr.optJSONObject(i) ?: continue
            if (row.optDouble("episode_number", -1.0).toInt() == ep) {
                epSlug = row.optString("slug")
                break
            }
        }
        if (epSlug.isNullOrBlank()) return null

        val watchJson = runCatching {
            JSONObject(http.getText("$api/show/$slug/episode/$epSlug", referer = "$base/"))
        }.getOrNull() ?: return null
        val serversArr = watchJson.optJSONArray("servers") ?: return null
        val orderedServers = buildList<JSONObject> {
            for (i in 0 until serversArr.length()) {
                serversArr.optJSONObject(i)?.let { add(it) }
            }
        }.sortedByDescending { srv ->
            val name = srv.optString("name")
            val src = srv.optString("src")
            name.equals("VidStreaming", true) || src.contains("source=vidstream", true)
        }

        val streams = mutableListOf<StreamServer>()
        val subs = mutableListOf<SubtitleTrack>()
        val audioLabel = if (channel == "dub") "Dub" else "Sub"
        for ((i, srv) in orderedServers.withIndex()) {
            val srcUrl = srv.optString("src").ifBlank { continue }
            val srvName = srv.optString("name").ifBlank { "HD" }
            val isVidStreaming = srvName.equals("VidStreaming", true) || srcUrl.contains("source=vidstream", true)
            val playerId = KAA_PLAYER_ID_REGEX.find(srcUrl)?.groupValues?.get(1)
            val playerHtml = runCatching { http.getText(srcUrl, referer = "$base/") }.getOrNull().orEmpty()
            val origin = ProviderHttpHelper.originFrom(srcUrl).ifBlank { playerOrigin }
            val refHeader = "$origin/"
            val decodedPlayerHtml = ProviderCryptoAndParsers.decodeEntities(playerHtml)
            KAA_SUBTITLE_REGEX.findAll(decodedPlayerHtml).forEach { m ->
                val langRaw = m.groupValues[1].trim()
                val nameRaw = m.groupValues[2].trim().ifBlank { langRaw.ifBlank { "English" } }
                val subUrl = ProviderCryptoAndParsers.absoluteUrl(srcUrl, m.groupValues[3]).replace(" ", "%20")
                if (subUrl.startsWith("http", ignoreCase = true)) {
                    subs += SubtitleTrack(
                        language = nameRaw,
                        code = VttSubtitleParser.inferSubtitleCode(nameRaw, langRaw),
                        sampleCue = "",
                        url = subUrl,
                        providerId = "kaa",
                        referer = refHeader,
                        headers = mapOf("Referer" to refHeader)
                    )
                }
            }
            extractInlineSubtitleTracks(playerHtml, srcUrl, "kaa", refHeader, subs)

            if (isVidStreaming && !playerId.isNullOrBlank()) {
                val manifestUrl = "$hlsBase/$playerId/master.m3u8"
                streams += StreamServer(
                    id = "kaa_${channel}_kruss_$i",
                    name = "KickAssAnime ($srvName)",
                    quality = if (channel == "dub") "English" else "Japanese",
                    audioType = audioLabel,
                    latencyMs = 80,
                    kind = "hls",
                    url = manifestUrl,
                    referer = "$playerOrigin/",
                    extraHeaders = mapOf("Referer" to "$playerOrigin/", "Origin" to playerOrigin),
                    providerId = "kaa",
                    audioCode = channel
                )
            }
            val hlsList = ProviderCryptoAndParsers.extractHlsUrls(playerHtml)
            hlsList.firstOrNull()?.let { hls ->
                val absHls = ProviderCryptoAndParsers.absoluteUrl(srcUrl, hls)
                streams += StreamServer(
                    id = "kaa_${channel}_$i",
                    name = "KickAssAnime ($srvName)",
                    quality = "1080p",
                    audioType = audioLabel,
                    latencyMs = 95 + i * 5,
                    kind = "hls",
                    url = absHls,
                    referer = refHeader,
                    extraHeaders = mapOf("Referer" to refHeader, "Origin" to origin),
                    providerId = "kaa",
                    audioCode = channel
                )
            }
            if (streams.isNotEmpty()) break
        }
        if (streams.isEmpty()) {
            val firstSrc = orderedServers.firstOrNull()?.optString("src").orEmpty()
            if (firstSrc.isNotBlank()) {
                streams += StreamServer(
                    id = "kaa_${channel}_embed",
                    name = "KickAssAnime Embed",
                    quality = "Auto",
                    audioType = audioLabel,
                    latencyMs = 120,
                    kind = "embed",
                    url = firstSrc,
                    referer = "$base/",
                    providerId = "kaa",
                    audioCode = channel
                )
            }
        }
        return if (streams.isNotEmpty()) NativeProviderResult(streams.distinctBy { it.url }, subs.distinctBy { it.url }) else null
    }

    // 7. AnimeOnsen -> OAuth token + search token -> api.animeonsen.xyz/v4/content/{id}/video/{ep} -> DASH
    private suspend fun extractAnimeOnsen(media: ProviderResolveMedia, ep: Int, channel: String): NativeProviderResult? {
        if (channel == "dub") return null
        val cacheKey = "animeonsen_${media.anilistId}"
        var contentId = slugCache[cacheKey]
        val accessToken = getAnimeOnsenAccessToken() ?: return null

        if (contentId.isNullOrBlank()) {
            val searchTok = getAnimeOnsenSearchToken() ?: return null
            val q = media.titles.firstOrNull { it.isNotBlank() } ?: return null
            val searchResp = runCatching {
                http.postJson(
                    url = "https://search.animeonsen.xyz/indexes/content/search",
                    jsonBody = JSONObject().apply { put("q", q); put("limit", 12) }.toString(),
                    referer = "https://www.animeonsen.xyz/",
                    headers = mapOf("Authorization" to "Bearer $searchTok")
                )
            }.getOrNull() ?: return null
            if (!searchResp.isSuccessful) return null
            val hits = runCatching { JSONObject(searchResp.text()).optJSONArray("hits") }.getOrNull() ?: return null
            var bestId: String? = null
            var bestScore = -1.0
            for (i in 0 until hits.length()) {
                val h = hits.optJSONObject(i) ?: continue
                val id = h.optString("content_id").ifBlank { continue }
                val candTitles = listOf(
                    h.optString("content_title"),
                    h.optString("content_title_en"),
                    h.optString("content_title_jp")
                ).filter { it.isNotBlank() }
                val sc = candTitles.maxOfOrNull { ct ->
                    media.titles.maxOf { ProviderCryptoAndParsers.titleSelectionScore(it, ct) }
                } ?: 0.0
                if (sc > bestScore) {
                    bestScore = sc
                    bestId = id
                }
            }
            if (bestId.isNullOrBlank() || bestScore < 0.45) return null
            contentId = bestId
            slugCache[cacheKey] = contentId
        }

        val videoResp = runCatching {
            JSONObject(
                http.getText(
                    url = "https://api.animeonsen.xyz/v4/content/$contentId/video/$ep",
                    referer = "https://www.animeonsen.xyz/",
                    headers = mapOf(
                        "Authorization" to "Bearer $accessToken",
                        "Origin" to "https://www.animeonsen.xyz",
                        "Accept" to "application/json, text/plain, */*"
                    )
                )
            )
        }.getOrNull() ?: return null

        val uriObj = videoResp.optJSONObject("uri") ?: return null
        val streamUrl = uriObj.optString("stream").trim().ifBlank { return null }
        val subs = mutableListOf<SubtitleTrack>()
        uriObj.optJSONObject("subtitles")?.let { subObj ->
            val keys = subObj.keys()
            while (keys.hasNext()) {
                val tag = keys.next()
                val u = subObj.optString(tag).trim()
                if (u.startsWith("http")) {
                    val displayLang = when (tag) {
                        "ar-ME" -> "Arabic"
                        "de-DE" -> "German"
                        "en-US" -> "English"
                        "es-ES" -> "Spanish"
                        "es-LA" -> "Spanish (Latin America)"
                        "fr-FR" -> "French"
                        "it-IT" -> "Italian"
                        "pt-BR" -> "Portuguese (Brazil)"
                        "ru-RU" -> "Russian"
                        else -> if (tag.startsWith("en", true)) "English" else tag.uppercase()
                    }
                    subs += SubtitleTrack(
                        language = displayLang,
                        code = VttSubtitleParser.inferSubtitleCode(displayLang, tag),
                        sampleCue = "",
                        url = u,
                        providerId = "animeonsen",
                        referer = "https://www.animeonsen.xyz/",
                        headers = mapOf(
                            "Referer" to "https://www.animeonsen.xyz/",
                            "Origin" to "https://www.animeonsen.xyz"
                        )
                    )
                }
            }
        }
        val introSkip = run {
            val epMeta = videoResp.optJSONObject("metadata")?.optJSONArray("episode")?.optJSONObject(1)
            val s = epMeta?.optString("skipIntro_s")?.trim()?.toDoubleOrNull()?.toInt()
            val e = epMeta?.optString("skipIntro_e")?.trim()?.toDoubleOrNull()?.toInt()
            if (s != null && e != null && s >= 0 && e > s) s to e else null
        }
        return NativeProviderResult(
            servers = listOf(
                StreamServer(
                    id = "animeonsen_sub",
                    name = "AnimeOnsen",
                    quality = "1080p",
                    audioType = "Sub",
                    latencyMs = 75,
                    kind = if (streamUrl.contains(".mpd", true)) "dash" else "hls",
                    url = streamUrl,
                    referer = "https://www.animeonsen.xyz/",
                    extraHeaders = mapOf(
                        "Referer" to "https://www.animeonsen.xyz/",
                        "Origin" to "https://www.animeonsen.xyz"
                    ),
                    providerId = "animeonsen",
                    audioCode = "sub"
                )
            ),
            subtitles = subs,
            introRange = introSkip
        )
    }

    private suspend fun getAnimeOnsenAccessToken(): String? {
        animeOnsenAccessToken.get()?.let { return it }
        val resp = runCatching {
            http.postForm(
                url = "https://auth.animeonsen.xyz/oauth/token",
                formBody = "client_id=f296be26-28b5-4358-b5a1-6259575e23b7&client_secret=349038c4157d0480784753841217270c3c5b35f4281eaee029de21cb04084235&grant_type=client_credentials",
                referer = "https://www.animeonsen.xyz/"
            )
        }.getOrNull() ?: return null
        val tok = runCatching { JSONObject(resp.text()).optString("access_token") }.getOrNull()
        if (!tok.isNullOrBlank()) animeOnsenAccessToken.set(tok)
        return tok?.takeIf { it.isNotBlank() }
    }

    private suspend fun getAnimeOnsenSearchToken(): String? {
        animeOnsenSearchToken.get()?.let { return it }
        val html = runCatching { http.getText("https://www.animeonsen.xyz/") }.getOrNull() ?: return null
        val tok = ANIMEONSEN_TOKEN_REGEX.find(html)?.groupValues?.get(1)
            ?: ANIMEONSEN_TOKEN_REV_REGEX.find(html)?.groupValues?.get(1)
        if (!tok.isNullOrBlank()) animeOnsenSearchToken.set(tok)
        return tok?.takeIf { it.isNotBlank() }
    }

    // 8. AnimeKai -> rotating anikai.cc mirrors -> .aitem cards & MAL probe -> .server-items[data-id] -> HLS or embed
    private suspend fun extractAnimeKai(media: ProviderResolveMedia, ep: Int, channel: String): NativeProviderResult? {
        val mirrors = ANIMEKAI_MIRRORS
        val cacheKey = "animekai_${media.anilistId}"
        var matched = slugCache[cacheKey]?.let { encoded ->
            val base = encoded.substringBefore('|', "")
            val slug = encoded.substringAfter('|', "")
            if (base.isNotBlank() && slug.isNotBlank()) base to slug else null
        }

        val deadlineMs = System.currentTimeMillis() + 18_000L
        val mirrorHeaders = mapOf(CloudflareInterceptor.NO_CF_PROMPT_HEADER to "1")
        if (matched == null) {
            val titles = media.titles.filter { it.isNotBlank() }.distinct()
            if (titles.isEmpty()) return null
            for (offset in 0 until minOf(3, mirrors.size)) {
                if (System.currentTimeMillis() >= deadlineMs) break
                val base = mirrors[(animeKaiMirrorCursor + offset) % mirrors.size]
                val seen = mutableSetOf<String>()
                var probes = 0
                var best: Pair<String, Double>? = null
                for (q in titles) {
                    if (System.currentTimeMillis() >= deadlineMs) break
                    val html = runCatching {
                        http.getText("$base/browser?keyword=${ProviderHttpHelper.enc(q)}", referer = "$base/", headers = mirrorHeaders)
                    }.getOrNull() ?: continue
                    val cards = parseAnimeKaiCards(html).filter { seen.add(it.first) }
                    val ranked = cards.sortedByDescending { (_, title) ->
                        titles.maxOf { ProviderCryptoAndParsers.titleSelectionScore(it, title) }
                    }.take(7)
                    for ((sl, title) in ranked) {
                        val sc = titles.maxOf { ProviderCryptoAndParsers.titleSelectionScore(it, title) }
                        if (best == null || sc > best.second) best = sl to sc
                        if (media.malId == null || probes >= 4) continue
                        if (System.currentTimeMillis() >= deadlineMs) break
                        probes++
                        val watchHtml = runCatching { http.getText("$base/watch/$sl", referer = "$base/", headers = mirrorHeaders) }.getOrNull()
                        val pageMal = watchHtml?.let(::extractAnimeKaiMalId)
                        if (pageMal != null && pageMal == media.malId) {
                            matched = base to sl
                            animeKaiMirrorCursor = mirrors.indexOf(base).coerceAtLeast(0)
                            slugCache[cacheKey] = "$base|$sl"
                            break
                        }
                    }
                    if (matched != null) break
                    if (media.malId == null && (best?.second ?: 0.0) >= 0.35) break
                }
                if (matched != null) break
                val chosen = best?.takeIf { it.second >= 0.35 }
                if (chosen != null) {
                    matched = base to chosen.first
                    animeKaiMirrorCursor = mirrors.indexOf(base).coerceAtLeast(0)
                    slugCache[cacheKey] = "$base|${chosen.first}"
                    break
                }
            }
            if (matched == null) {
                animeKaiMirrorCursor = (animeKaiMirrorCursor + 2) % mirrors.size
                return null
            }
        }

        val (base, slug) = matched ?: return null
        val watchUrl = "$base/watch/$slug/ep-$ep"
        val watchHtml = runCatching { http.getText(watchUrl, referer = "$base/watch/$slug", headers = mirrorHeaders) }.getOrNull()
            ?: run {
                val otherBase = mirrors.firstOrNull { it != base } ?: return null
                runCatching { http.getText("$otherBase/watch/$slug/ep-$ep", referer = "$otherBase/watch/$slug", headers = mirrorHeaders) }.getOrNull()
            }
            ?: return null

        val parsedServers = parseAnimeKaiServers(watchHtml)
        val wantedLangs = if (channel == "dub") setOf("dub") else setOf("hsub", "sub", "softsub")
        val pool = parsedServers.filter { it.first in wantedLangs }.sortedBy { (lang, _, url) ->
            when {
                url.contains("megaup", true) -> 0
                lang == "hsub" -> 1
                else -> 2
            }
        }
        val audioLabel = if (channel == "dub") "Dub" else "Sub"
        val streams = mutableListOf<StreamServer>()
        val subs = mutableListOf<SubtitleTrack>()
        for ((idx, srv) in pool.take(8).withIndex()) {
            if (System.currentTimeMillis() >= deadlineMs) break
            val emb = ProviderCryptoAndParsers.absoluteUrl(base, srv.third)
            val embOrigin = ProviderHttpHelper.originFrom(emb)
            val subRef = if (embOrigin.isNotBlank()) "$embOrigin/" else "$base/"
            extractEmbedQuerySubtitles(emb, "animekai", subRef, subs)
            val embHtml = runCatching { http.getText(emb, referer = "$base/", headers = mirrorHeaders, desktopUa = true) }.getOrNull().orEmpty()
            extractInlineSubtitleTracks(embHtml, emb, "animekai", subRef, subs)
            var extracted = ProviderCryptoAndParsers.extractMiruroEmbedStream(emb, embHtml)
            var targetUrl = emb
            if (extracted == null || extracted.streamUrl.isBlank()) {
                val rawInnerIframe = ProviderCryptoAndParsers.extractIframeSrcs(embHtml).firstOrNull()
                if (!rawInnerIframe.isNullOrBlank()) {
                    val innerIframe = ProviderCryptoAndParsers.absoluteUrl(emb, rawInnerIframe)
                    val innerHtml = runCatching { http.getText(innerIframe, referer = subRef, headers = mirrorHeaders, desktopUa = true) }.getOrNull().orEmpty()
                    extractEmbedQuerySubtitles(innerIframe, "animekai", subRef, subs)
                    extractInlineSubtitleTracks(innerHtml, innerIframe, "animekai", subRef, subs)
                    val innerExtracted = ProviderCryptoAndParsers.extractMiruroEmbedStream(innerIframe, innerHtml)
                    if (innerExtracted != null && innerExtracted.streamUrl.isNotBlank()) {
                        extracted = innerExtracted
                        targetUrl = innerIframe
                    }
                }
            }
            if (extracted != null && extracted.streamUrl.isNotBlank()) {
                val absUrl = ProviderCryptoAndParsers.absoluteUrl(targetUrl, extracted.streamUrl)
                val targetOrigin = ProviderHttpHelper.originFrom(targetUrl).ifBlank { embOrigin }
                val streamRef = extracted.referer.ifBlank { if (targetOrigin.isNotBlank()) "$targetOrigin/" else "$base/" }
                val streamOrig = ProviderHttpHelper.originFrom(streamRef).ifBlank { targetOrigin }
                val streamHdrs = linkedMapOf<String, String>().apply {
                    putAll(extracted.headers)
                    if (streamRef.isNotBlank()) put("Referer", streamRef)
                    if (streamOrig.isNotBlank()) put("Origin", streamOrig)
                }
                extracted.subtitles.forEach { sub ->
                    val sUrl = ProviderCryptoAndParsers.absoluteUrl(targetUrl, sub.url).replace(" ", "%20")
                    if (sUrl.startsWith("http", ignoreCase = true)) {
                        subs += SubtitleTrack(
                            language = sub.label,
                            code = VttSubtitleParser.inferSubtitleCode(sub.label, sub.language),
                            sampleCue = "",
                            url = sUrl,
                            providerId = "animekai",
                            referer = streamRef,
                            headers = streamHdrs
                        )
                    }
                }
                streams += StreamServer(
                    id = "animekai_${channel}_$idx",
                    name = "AnimeKai (${srv.second})",
                    quality = "1080p",
                    audioType = audioLabel,
                    latencyMs = 95 + idx * 8,
                    kind = extracted.kind,
                    url = absUrl,
                    referer = streamRef,
                    extraHeaders = streamHdrs,
                    providerId = "animekai",
                    audioCode = channel,
                    playlistKey = extracted.playlistKey
                )
                break
            }
        }
        if (streams.isEmpty() && pool.isNotEmpty()) {
            pool.take(3).forEachIndexed { idx, srv ->
                val embUrl = ProviderCryptoAndParsers.absoluteUrl(base, srv.third)
                streams += StreamServer(
                    id = "animekai_${channel}_embed_$idx",
                    name = "AnimeKai ${srv.second}",
                    quality = "Auto",
                    audioType = audioLabel,
                    latencyMs = 125 + idx * 5,
                    kind = "embed",
                    url = embUrl,
                    referer = "$base/",
                    providerId = "animekai",
                    audioCode = channel
                )
            }
        }
        return if (streams.isNotEmpty()) NativeProviderResult(streams, subs.distinctBy { it.url }) else null
    }

    private fun parseAnimeKaiCards(html: String): List<Pair<String, String>> {
        val starts = ANIMEKAI_AITEM_REGEX.findAll(html).toList()
        if (starts.isEmpty()) {
            return ANIMEKAI_CARD_REGEX.findAll(html).mapNotNull { m ->
                val sl = m.groupValues[1].ifBlank { return@mapNotNull null }
                val title = ProviderCryptoAndParsers.stripTags(m.groupValues[2])
                sl to title
            }.distinctBy { it.first }.toList()
        }
        return starts.mapNotNull { match ->
            val end = starts.firstOrNull { it.range.first > match.range.first }?.range?.first
                ?: (match.range.first + 5_000).coerceAtMost(html.length)
            val block = html.substring(match.range.first, end)
            val href = Regex("""href=["'](/watch/[^"']+)["']""", RegexOption.IGNORE_CASE)
                .find(block)?.groupValues?.get(1) ?: return@mapNotNull null
            val slug = Regex("""/watch/([a-z0-9][a-z0-9-]*)""", RegexOption.IGNORE_CASE)
                .find(href)?.groupValues?.get(1) ?: return@mapNotNull null
            val titleTag = Regex("""<a\b[^>]*class=["'][^"']*\btitle\b[^"']*["'][^>]*>""", RegexOption.IGNORE_CASE)
                .find(block)?.value.orEmpty()
            val title = ProviderCryptoAndParsers.attr(titleTag, "data-en")
                .ifBlank { ProviderCryptoAndParsers.attr(titleTag, "title") }
                .ifBlank {
                    Regex("""<a\b[^>]*class=["'][^"']*\btitle\b[^"']*["'][^>]*>([\s\S]*?)</a>""", RegexOption.IGNORE_CASE)
                        .find(block)?.groupValues?.get(1)?.let(ProviderCryptoAndParsers::stripTags).orEmpty()
                }
                .ifBlank { slug.replace('-', ' ') }
            slug to title
        }.distinctBy { it.first }
    }

    private fun extractAnimeKaiMalId(html: String): Int? = (
        Regex("""myanimelist\.net/anime/(\d+)""", RegexOption.IGNORE_CASE).find(html)?.groupValues?.get(1)
            ?: Regex("""data-mal(?:-id)?=["'](\d+)["']""", RegexOption.IGNORE_CASE)
                .find(html)?.groupValues?.get(1)
        )?.toIntOrNull()

    private fun parseAnimeKaiServers(html: String): List<Triple<String, String, String>> {
        val groupTags = Regex("""<[a-z0-9]+\b[^>]*>""", RegexOption.IGNORE_CASE).findAll(html)
            .filter { tag ->
                val classes = ProviderCryptoAndParsers.attr(tag.value, "class")
                Regex("""(?:^|\s)server-items(?:\s|$)""", RegexOption.IGNORE_CASE).containsMatchIn(classes) &&
                    ProviderCryptoAndParsers.attr(tag.value, "data-id").isNotBlank()
            }.toList()
        if (groupTags.isEmpty()) {
            return ANIMEKAI_SERVER_REGEX.findAll(html).map { m ->
                val block = m.value.lowercase(Locale.US)
                val lang = if (block.contains("dub")) "dub" else "sub"
                Triple(lang, "Server", m.groupValues[1])
            }.toList()
        }
        val servers = mutableListOf<Triple<String, String, String>>()
        groupTags.forEachIndexed { index, group ->
            val language = ProviderCryptoAndParsers.attr(group.value, "data-id").lowercase(Locale.US)
            val end = groupTags.getOrNull(index + 1)?.range?.first ?: html.length
            val block = html.substring(group.range.last + 1, end)
            Regex("""<(?:span|div|li|a)\b[^>]*\bdata-video\s*=\s*(["']).*?\1[^>]*>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
                .findAll(block).forEach { tag ->
                    val video = ProviderCryptoAndParsers.attr(tag.value, "data-video")
                    if (video.isBlank()) return@forEach
                    val classes = ProviderCryptoAndParsers.attr(tag.value, "class")
                    if (!classes.contains("server", ignoreCase = true)) return@forEach
                    val name = ProviderCryptoAndParsers.attr(tag.value, "data-name")
                        .ifBlank { ProviderCryptoAndParsers.attr(tag.value, "title") }
                        .ifBlank { "Server" }
                    servers += Triple(language, name, video)
                }
        }
        return servers.distinctBy { "${it.first}:${it.third}" }
    }

    // 9. AnimeHeaven -> delegated to AnimeHeavenClient (decoy-filtered HTML + JS redirect + gate.php)
    private suspend fun extractAnimeHeaven(media: ProviderResolveMedia, ep: Int): NativeProviderResult? {
        return animeHeavenClient.extract(media, ep)
    }

    internal fun parseGenericSubtitleArray(
        arr: JSONArray?,
        providerId: String = "",
        referer: String = "",
        headers: Map<String, String> = emptyMap(),
        baseUrl: String = ""
    ): List<SubtitleTrack> {
        if (arr == null) return emptyList()
        val list = mutableListOf<SubtitleTrack>()
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val rawUrl = obj.optString("file")
                .ifBlank { obj.optString("url") }
                .ifBlank { obj.optString("src") }
                .ifBlank { obj.optString("link") }
                .trim()
            val resolved = when {
                rawUrl.startsWith("//") -> "https:$rawUrl"
                rawUrl.startsWith("/") && baseUrl.isNotBlank() -> "${baseUrl.trimEnd('/')}$rawUrl"
                else -> rawUrl
            }
            val url = resolved.replace(" ", "%20")
            if (!url.startsWith("http", ignoreCase = true)) continue
            val rawCode = obj.optString("srclang")
                .ifBlank { obj.optString("language") }
                .ifBlank { obj.optString("lang") }
                .ifBlank { obj.optString("code") }
            val label = obj.optString("label")
                .ifBlank { obj.optString("name") }
                .ifBlank { obj.optString("language") }
                .ifBlank { obj.optString("lang") }
                .ifBlank { obj.optString("srclang") }
                .ifBlank { "English" }
            val kind = obj.optString("kind")
            if (kind.equals("thumbnails", true) ||
                kind.equals("chapters", true) ||
                label.contains("thumbnail", true) ||
                url.contains("sprite", true) ||
                url.contains("/thumbnails", true) ||
                url.endsWith(".jpg", true) ||
                url.endsWith(".png", true) ||
                url.endsWith(".webp", true)
            ) {
                continue
            }
            val code = VttSubtitleParser.inferSubtitleCode(label, rawCode)
            list += SubtitleTrack(
                language = label,
                code = code,
                sampleCue = "",
                url = url,
                providerId = providerId,
                referer = referer,
                headers = headers
            )
        }
        return list.distinctBy { it.url }
    }

    private fun collectAllAnimeSubtitles(
        node: Any?,
        baseUrl: String,
        out: MutableList<SubtitleTrack>,
        inSubCollection: Boolean = false
    ) {
        when (node) {
            is JSONArray -> {
                for (i in 0 until node.length()) {
                    collectAllAnimeSubtitles(node.opt(i), baseUrl, out, inSubCollection)
                }
            }
            is JSONObject -> {
                val rawUrl = node.optString("src")
                    .ifBlank { node.optString("file") }
                    .ifBlank { node.optString("url") }
                    .trim()
                val kind = node.optString("kind")
                    .ifBlank { node.optString("type") }
                    .ifBlank { node.optString("trackType") }
                val isSubUrl = rawUrl.isNotBlank() && (
                    inSubCollection ||
                        SUBTITLE_EXT_REGEX.containsMatchIn(rawUrl) ||
                        kind.contains("sub", true) ||
                        kind.contains("caption", true)
                    )
                if (isSubUrl) {
                    val clean = ProviderCryptoAndParsers.absoluteUrl(baseUrl, rawUrl).replace(" ", "%20")
                    if (clean.startsWith("http", ignoreCase = true) && !kind.equals("thumbnails", true)) {
                        val rawCode = node.optString("srclang")
                            .ifBlank { node.optString("lang") }
                            .ifBlank { node.optString("language") }
                        val lang = node.optString("label")
                            .ifBlank { node.optString("name") }
                            .ifBlank { node.optString("language") }
                            .ifBlank { node.optString("lang") }
                            .ifBlank { rawCode }
                            .ifBlank { "English" }
                        val code = VttSubtitleParser.inferSubtitleCode(lang, rawCode)
                        out += SubtitleTrack(
                            language = lang,
                            code = code,
                            sampleCue = "",
                            url = clean,
                            providerId = "allanime",
                            referer = "$baseUrl/",
                            headers = mapOf("Referer" to "$baseUrl/")
                        )
                    }
                }
                val keys = node.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    val child = node.opt(key)
                    val normKey = key.lowercase()
                    val nextIsSub = inSubCollection ||
                        normKey.contains("subtitle") ||
                        normKey.contains("caption") ||
                        normKey == "tracks"
                    collectAllAnimeSubtitles(child, baseUrl, out, nextIsSub)
                }
            }
        }
    }

    private fun extractEmbedQuerySubtitles(
        embedUrl: String,
        providerId: String,
        referer: String,
        out: MutableList<SubtitleTrack>
    ) {
        val rawQuery = embedUrl.substringAfter('?', "")
        if (rawQuery.isBlank()) return
        val params = LinkedHashMap<String, String>()
        rawQuery.split('&').forEach { pair ->
            val key = pair.substringBefore('=')
            val rawVal = pair.substringAfter('=', "")
            if (key.isNotBlank() && rawVal.isNotBlank()) {
                val decoded = runCatching { java.net.URLDecoder.decode(rawVal, "UTF-8") }.getOrDefault(rawVal)
                params[key.lowercase()] = decoded.trim()
            }
        }
        listOf("sub", "caption_1", "c1_file", "sub_file", "subtitle").forEach { key ->
            val rawSub = params[key].orEmpty()
            if (rawSub.startsWith("http", true) || rawSub.startsWith("//") || rawSub.startsWith("/")) {
                val url = ProviderCryptoAndParsers.absoluteUrl(embedUrl, rawSub).replace(" ", "%20")
                val label = params["c1_label"]?.ifBlank { null }
                    ?: params["caption_label"]?.ifBlank { null }
                    ?: params["sub_1"]?.ifBlank { null }
                    ?: "English"
                out += SubtitleTrack(
                    language = label,
                    code = VttSubtitleParser.inferSubtitleCode(label),
                    sampleCue = "",
                    url = url,
                    providerId = providerId,
                    referer = referer,
                    headers = mapOf("Referer" to referer)
                )
            }
        }
    }

    private fun extractInlineSubtitleTracks(
        html: String,
        baseUrl: String,
        providerId: String,
        referer: String,
        out: MutableList<SubtitleTrack>
    ) {
        if (html.isBlank()) return
        INLINE_SUB_JS_REGEX.findAll(html).forEach { m ->
            val url = ProviderCryptoAndParsers.absoluteUrl(baseUrl, m.groupValues[1]).replace(" ", "%20")
            val label = m.groupValues[2].trim().ifBlank { "English" }
            if (url.startsWith("http", ignoreCase = true)) {
                out += SubtitleTrack(
                    language = label,
                    code = VttSubtitleParser.inferSubtitleCode(label),
                    sampleCue = "",
                    url = url,
                    providerId = providerId,
                    referer = referer,
                    headers = mapOf("Referer" to referer)
                )
            }
        }
        HTML_TRACK_SUB_REGEX.findAll(html).forEach { m ->
            val url = ProviderCryptoAndParsers.absoluteUrl(baseUrl, m.groupValues[1]).replace(" ", "%20")
            val label = ProviderCryptoAndParsers.attr(m.value, "label").ifBlank { "English" }
            val code = VttSubtitleParser.inferSubtitleCode(
                label = label,
                rawCode = ProviderCryptoAndParsers.attr(m.value, "srclang")
            )
            if (url.startsWith("http", ignoreCase = true)) {
                out += SubtitleTrack(
                    language = label,
                    code = code,
                    sampleCue = "",
                    url = url,
                    providerId = providerId,
                    referer = referer,
                    headers = mapOf("Referer" to referer)
                )
            }
        }
    }

    // 9a. HiAnime -> search -> ajax/v2/episode/list -> episode/servers -> episode/sources -> MegaPlay/Embed
    private suspend fun extractHiAnime(media: ProviderResolveMedia, ep: Int, channel: String): NativeProviderResult? {
        val titles = media.titles.filter { it.isNotBlank() }.distinct().take(3)
        if (titles.isEmpty()) return null
        val mirrors = listOfNotNull(preferredHiAnimeBase) + HIANIME_MIRRORS.filterNot { it == preferredHiAnimeBase }
        val probeHeaders = mapOf(
            CloudflareInterceptor.NO_CF_PROMPT_HEADER to "1",
            "Accept-Language" to "en-US,en;q=0.9"
        )
        val cacheKey = "hianime_${media.anilistId}"
        var matchedSlug: Pair<String, String>? = slugCache[cacheKey]?.let { encoded ->
            val b = encoded.substringBefore('|', "")
            val id = encoded.substringAfter('|', "")
            if (b.isNotBlank() && id.isNotBlank()) b to id else null
        }

        if (matchedSlug == null) {
            for (mirror in mirrors) {
                var best: Triple<String, String, Double>? = null
                for (query in titles) {
                    val html = runCatching {
                        http.getText(
                            "$mirror/search?keyword=${ProviderHttpHelper.enc(query)}",
                            referer = "$mirror/",
                            headers = probeHeaders
                        )
                    }.getOrNull() ?: continue
                    HIANIME_CARD_REGEX.findAll(html).forEach { m ->
                        val href = ProviderCryptoAndParsers.attr(m.groupValues[1], "href")
                        val dataId = ProviderCryptoAndParsers.attr(m.groupValues[1], "data-id")
                            .ifBlank { Regex("""-(\d+)(?:[/?#]|$)""").find(href)?.groupValues?.get(1).orEmpty() }
                        val title = ProviderCryptoAndParsers.attr(m.groupValues[1], "data-jname")
                            .ifBlank { ProviderCryptoAndParsers.stripTags(m.groupValues[2]) }
                        if (dataId.isBlank() || title.isBlank()) return@forEach
                        val score = titles.maxOf { ProviderCryptoAndParsers.titleSelectionScore(it, title) }
                        if (best == null || score > best!!.third) {
                            best = Triple(mirror, dataId, score)
                        }
                    }
                    if ((best?.third ?: 0.0) >= 0.72) break
                }
                if (best != null && best!!.third >= 0.35) {
                    matchedSlug = best!!.first to best!!.second
                    preferredHiAnimeBase = best!!.first
                    slugCache[cacheKey] = "${best!!.first}|${best!!.second}"
                    break
                }
            }
        }
        val (base, animeNumId) = matchedSlug ?: return null
        val ajaxHeaders = mapOf(
            "X-Requested-With" to "XMLHttpRequest",
            "Accept" to "application/json, text/javascript, */*; q=0.01",
            CloudflareInterceptor.NO_CF_PROMPT_HEADER to "1"
        )
        val epJson = runCatching {
            JSONObject(http.getText("$base/ajax/v2/episode/list/$animeNumId", "$base/", ajaxHeaders))
        }.getOrNull() ?: return null
        val epHtml = epJson.optString("html")
        val epId = HIANIME_EP_REGEX.findAll(epHtml).firstNotNullOfOrNull { m ->
            val tag = m.value
            val num = ProviderCryptoAndParsers.attr(tag, "data-number").toIntOrNull() ?: return@firstNotNullOfOrNull null
            if (num == ep) ProviderCryptoAndParsers.attr(tag, "data-id").ifBlank { null } else null
        } ?: return null

        val srvJson = runCatching {
            JSONObject(http.getText("$base/ajax/v2/episode/servers?episodeId=$epId", "$base/", ajaxHeaders))
        }.getOrNull() ?: return null
        val srvHtml = srvJson.optString("html")

        val serverItems = HIANIME_SRV_REGEX.findAll(srvHtml).mapNotNull { m ->
            val tag = m.groupValues[1]
            val label = ProviderCryptoAndParsers.stripTags(m.groupValues[2]).ifBlank { "Server" }
            val srvId = ProviderCryptoAndParsers.attr(tag, "data-id").ifBlank { return@mapNotNull null }
            val type = ProviderCryptoAndParsers.attr(tag, "data-type").lowercase(Locale.US)
            Triple(type, srvId, label)
        }.toList()

        val wantedTypes = if (channel == "dub") listOf("dub") else listOf("sub", "raw")
        val pool = serverItems.filter { it.first in wantedTypes }.sortedBy { (_, _, label) ->
            when {
                label.contains("HD-2", true) -> 0
                label.contains("HD-1", true) -> 1
                else -> 2
            }
        }
        if (pool.isEmpty()) return null

        val audioLabel = if (channel == "dub") "Dub" else "Sub"
        val streams = mutableListOf<StreamServer>()
        val subs = mutableListOf<SubtitleTrack>()
        var intro: Pair<Int, Int>? = null
        var outro: Pair<Int, Int>? = null

        for ((idx, item) in pool.take(3).withIndex()) {
            val (_, srvId, label) = item
            val srcJson = runCatching {
                JSONObject(http.getText("$base/ajax/v2/episode/sources?id=$srvId", "$base/", ajaxHeaders))
            }.getOrNull() ?: continue
            val link = srcJson.optString("link").trim()
            if (!link.startsWith("http", ignoreCase = true)) continue

            val megaResolved = resolveMegaPlayUrl(
                embedUrl = link,
                referer = "$base/",
                label = "HiAnime ($label)",
                audio = audioLabel
            )
            if (megaResolved != null && megaResolved.servers.isNotEmpty()) {
                megaResolved.servers.forEachIndexed { sIdx, srv ->
                    streams += srv.copy(
                        id = "hianime_${channel}_${idx}_$sIdx",
                        providerId = "hianime",
                        audioCode = channel,
                        latencyMs = 70 + idx * 10 + sIdx
                    )
                }
                subs += megaResolved.subtitles
                if (intro == null) intro = megaResolved.introRange
                if (outro == null) outro = megaResolved.outroRange
                continue
            }

            val embHtml = runCatching {
                http.getText(link, referer = "$base/", headers = probeHeaders, desktopUa = true)
            }.getOrNull().orEmpty()
            val extracted = ProviderCryptoAndParsers.extractMiruroEmbedStream(link, embHtml)
            if (extracted != null && extracted.streamUrl.isNotBlank()) {
                val embOrig = ProviderHttpHelper.originFrom(link)
                val ref = extracted.referer.ifBlank { if (embOrig.isNotBlank()) "$embOrig/" else "$base/" }
                val hdrs = linkedMapOf<String, String>().apply {
                    putAll(extracted.headers)
                    put("Referer", ref)
                    ProviderHttpHelper.originFrom(ref).takeIf { it.isNotBlank() }?.let { put("Origin", it) }
                }
                streams += StreamServer(
                    id = "hianime_${channel}_$idx",
                    name = "HiAnime ($label)",
                    quality = "1080p",
                    audioType = audioLabel,
                    latencyMs = 85 + idx * 10,
                    kind = extracted.kind,
                    url = extracted.streamUrl,
                    referer = ref,
                    extraHeaders = hdrs,
                    providerId = "hianime",
                    audioCode = channel,
                    playlistKey = extracted.playlistKey
                )
                extracted.subtitles.forEach { s ->
                    val sUrl = ProviderCryptoAndParsers.absoluteUrl(link, s.url).replace(" ", "%20")
                    if (sUrl.startsWith("http", ignoreCase = true)) {
                        subs += SubtitleTrack(
                            language = s.label,
                            code = VttSubtitleParser.inferSubtitleCode(s.label, s.language),
                            sampleCue = "",
                            url = sUrl,
                            providerId = "hianime",
                            referer = ref,
                            headers = hdrs
                        )
                    }
                }
            } else {
                streams += StreamServer(
                    id = "hianime_${channel}_embed_$idx",
                    name = "HiAnime ($label) Embed",
                    quality = "Auto",
                    audioType = audioLabel,
                    latencyMs = 115 + idx * 10,
                    kind = "embed",
                    url = link,
                    referer = "$base/",
                    providerId = "hianime",
                    audioCode = channel
                )
            }
        }
        return if (streams.isNotEmpty()) {
            NativeProviderResult(streams.distinctBy { it.url }, subs.distinctBy { it.url }, intro, outro)
        } else null
    }

    // 9b. Sudatchi -> /api/anime/{anilistId} or /api/directory?search -> /api/streams?episodeId=
    private suspend fun extractSudatchi(media: ProviderResolveMedia, ep: Int, channel: String): NativeProviderResult? {
        val base = "https://sudatchi.com"
        val headers = mapOf(
            CloudflareInterceptor.NO_CF_PROMPT_HEADER to "1",
            "Accept-Language" to "en-US,en;q=0.9"
        )
        var animeJson = if (media.anilistId > 0) {
            runCatching {
                JSONObject(http.getText("$base/api/anime/${media.anilistId}", "$base/", headers))
            }.getOrNull()
        } else null

        if (animeJson == null) {
            val q = media.titles.firstOrNull { it.isNotBlank() } ?: return null
            val dir = runCatching {
                JSONObject(http.getText("$base/api/directory?search=${ProviderHttpHelper.enc(q)}", "$base/", headers))
            }.getOrNull()
            val results = dir?.optJSONArray("animes") ?: dir?.optJSONArray("results") ?: JSONArray()
            var bestSlug = ""
            var bestScore = 0.0
            for (i in 0 until results.length()) {
                val obj = results.optJSONObject(i) ?: continue
                val title = obj.optString("titleRomaji").ifBlank { obj.optString("titleEnglish") }
                val slug = obj.optString("slug").ifBlank { obj.optString("id") }
                if (title.isBlank() || slug.isBlank()) continue
                val score = media.titles.maxOf { ProviderCryptoAndParsers.titleSelectionScore(it, title) }
                if (score > bestScore) {
                    bestScore = score
                    bestSlug = slug
                }
            }
            if (bestScore >= 0.35 && bestSlug.isNotBlank()) {
                animeJson = runCatching {
                    JSONObject(http.getText("$base/api/anime/$bestSlug", "$base/", headers))
                }.getOrNull()
            }
        }
        val epArr = animeJson?.optJSONArray("episodes") ?: return null
        var epId = ""
        for (i in 0 until epArr.length()) {
            val obj = epArr.optJSONObject(i) ?: continue
            val num = obj.optInt("number", obj.optInt("episodeNumber", -1))
            if (num == ep) {
                epId = obj.optString("id").ifBlank { obj.optString("episodeId") }
                break
            }
        }
        if (epId.isBlank()) return null

        val streamsJson = runCatching {
            JSONObject(http.getText("$base/api/streams?episodeId=${ProviderHttpHelper.enc(epId)}", "$base/", headers))
        }.getOrNull() ?: return null

        val streams = mutableListOf<StreamServer>()
        val directUrl = streamsJson.optString("url").trim()
        val audioLabel = if (channel == "dub") "Dub" else "Sub"
        if (directUrl.isNotBlank()) {
            val absUrl = ProviderCryptoAndParsers.absoluteUrl(base, directUrl)
            streams += StreamServer(
                id = "sudatchi_${channel}_0",
                name = "Sudatchi",
                quality = "1080p",
                audioType = audioLabel,
                latencyMs = 90,
                kind = if (absUrl.contains(".mp4", true)) "mp4" else "hls",
                url = absUrl,
                referer = "$base/",
                extraHeaders = mapOf("Referer" to "$base/", "Origin" to base),
                providerId = "sudatchi",
                audioCode = channel
            )
        }
        val arr = streamsJson.optJSONArray("streams") ?: JSONArray()
        for (i in 0 until arr.length()) {
            val sObj = arr.optJSONObject(i) ?: continue
            val sAudio = sObj.optString("audio").ifBlank { sObj.optString("type") }.lowercase(Locale.US)
            if (sAudio.isNotBlank() && ((channel == "dub" && !sAudio.contains("dub")) || (channel == "sub" && sAudio.contains("dub")))) {
                continue
            }
            val rawUrl = sObj.optString("url").ifBlank { sObj.optString("file") }.trim()
            if (rawUrl.isBlank()) continue
            val absUrl = ProviderCryptoAndParsers.absoluteUrl(base, rawUrl)
            val quality = sObj.optString("quality").ifBlank { "1080p" }
            streams += StreamServer(
                id = "sudatchi_${channel}_arr_$i",
                name = "Sudatchi ${i + 1}",
                quality = quality,
                audioType = audioLabel,
                latencyMs = 95 + i * 5,
                kind = if (absUrl.contains(".mp4", true)) "mp4" else "hls",
                url = absUrl,
                referer = "$base/",
                extraHeaders = mapOf("Referer" to "$base/", "Origin" to base),
                providerId = "sudatchi",
                audioCode = channel
            )
        }
        val subs = mutableListOf<SubtitleTrack>()
        val subsArr = streamsJson.optJSONArray("subtitles") ?: streamsJson.optJSONArray("subtitlesJson")
        if (subsArr != null) {
            for (i in 0 until subsArr.length()) {
                val subObj = subsArr.optJSONObject(i) ?: continue
                val subFile = subObj.optString("url").ifBlank { subObj.optString("file") }.trim()
                if (subFile.isBlank()) continue
                val absSub = ProviderCryptoAndParsers.absoluteUrl(base, subFile).replace(" ", "%20")
                val label = subObj.optJSONObject("SubtitlesName")?.optString("name")
                    ?: subObj.optString("label").ifBlank { subObj.optString("language") }.ifBlank { "English" }
                val langCode = subObj.optJSONObject("SubtitlesName")?.optString("language")
                    ?: subObj.optString("language").ifBlank { subObj.optString("lang") }
                subs += SubtitleTrack(
                    language = label,
                    code = VttSubtitleParser.inferSubtitleCode(label, langCode),
                    sampleCue = "",
                    url = absSub,
                    providerId = "sudatchi",
                    referer = "$base/",
                    headers = mapOf("Referer" to "$base/", "Origin" to base)
                )
            }
        }
        return if (streams.isNotEmpty()) NativeProviderResult(streams.distinctBy { it.url }, subs.distinctBy { it.url }) else null
    }

    private fun parseSkipObj(obj: JSONObject?): Pair<Int, Int>? {
        if (obj == null) return null
        val s = obj.optInt("start", -1)
        val e = obj.optInt("end", -1)
        return if (s >= 0 && e > s) s to e else null
    }

    companion object {
        @Volatile
        private var preferredHiAnimeBase: String? = null
        private val HIANIME_MIRRORS = listOf(
            "https://hianime.to",
            "https://hianime.sx",
            "https://hianime.bz",
            "https://hianime.pe",
            "https://aniwatchtv.to"
        )
        private val HIANIME_CARD_REGEX = Regex(
            """<a\b([^>]*class=["'][^"']*dynamic-name[^"']*["'][^>]*)>([\s\S]*?)</a>""",
            setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
        )
        private val HIANIME_EP_REGEX = Regex(
            """<a\b[^>]*class=["'][^"']*ep-item[^"']*["'][^>]*>""",
            RegexOption.IGNORE_CASE
        )
        private val HIANIME_SRV_REGEX = Regex(
            """<div\b([^>]*class=["'][^"']*server-item[^"']*["'][^>]*)>[\s\S]*?<a\b[^>]*>([\s\S]*?)</a>[\s\S]*?</div>""",
            setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
        )
        private val ZOKO_PAYLOAD_REGEX = Regex("""window\.__P\s*=\s*["']([^"']+)["']""")
        private val MEGAPLAY_DATA_ID_REGEX = Regex("""data-id=["']([^"']+)["']""")
        private val MEGAPLAY_ROUTE_REGEX = Regex("""["'](stream/getSources[\w/-]*)""", RegexOption.IGNORE_CASE)
        private val HTML_SCRIPT_SRC_REGEX = Regex("""<script\b[^>]*\bsrc=["']([^"']+)["']""", RegexOption.IGNORE_CASE)
        private val ANIKOTO_SEARCH_ANCHOR_REGEX = Regex(
            """<a\b([^>]*href=["'][^"']*/watch/[^"']+["'][^>]*)>([\s\S]*?)</a>""",
            setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
        )
        private val ANIKOTO_SERVER_BLOCK_REGEX = Regex(
            """<div\b[^>]*\bdata-type=["']([^"']+)["'][^>]*>([\s\S]*?)(?=<div\b[^>]*\bdata-type=|$)""",
            RegexOption.IGNORE_CASE
        )
        private val ANIKOTO_SERVER_ITEM_REGEX = Regex(
            """<li\b[^>]*\bdata-link-id=["'][^"']+["'][^>]*>[\s\S]*?</li>""",
            setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
        )
        private val ANIKOTO_ANY_ANCHOR_REGEX = Regex("""<a\b[^>]*>""", RegexOption.IGNORE_CASE)
        private val KAA_PLAYER_ID_REGEX = Regex("""[?&]id=([^&]+)""")
        private val ANIMEKAI_MIRRORS = listOf(
            "https://animekai.to",
            "https://animekai.cc",
            "https://www.animekai.cc",
            "https://anikai.to",
            "https://www3.anikai.cc",
            "https://www1.anikai.cc",
            "https://www2.anikai.cc",
            "https://anikai.cc"
        )
        private val ANIMEKAI_AITEM_REGEX = Regex(
            """<div\b[^>]*class=["'][^"']*\baitem\b[^"']*["'][^>]*>""",
            RegexOption.IGNORE_CASE
        )
        private val SUBTITLE_EXT_REGEX = Regex("""\.(?:vtt|srt|ass)(?:[?#].*)?$""", RegexOption.IGNORE_CASE)
        private val KAA_SUBTITLE_REGEX = Regex(
            """"language":\[0,"([^"]*)"\],"name":\[0,"([^"]*)"\],"src":\[0,"([^"]+\.(?:vtt|srt|ass)[^"]*)"\]""",
            RegexOption.IGNORE_CASE
        )
        private val INLINE_SUB_JS_REGEX = Regex(
            """file\s*:\s*["']([^"']+\.(?:vtt|srt|ass)[^"']*)["'][\s\S]{0,120}?label\s*:\s*["']([^"']*)["']""",
            RegexOption.IGNORE_CASE
        )
        private val HTML_TRACK_SUB_REGEX = Regex(
            """<track[^>]+src=["']([^"']+\.(?:vtt|srt|ass)[^"']*)["'][^>]*>""",
            RegexOption.IGNORE_CASE
        )
        private val ANIMEONSEN_TOKEN_REGEX = Regex(
            """<meta[^>]*\bname=["']ao-search-token["'][^>]*\bcontent=["']([^"']+)["']""",
            RegexOption.IGNORE_CASE
        )
        private val ANIMEONSEN_TOKEN_REV_REGEX = Regex(
            """<meta[^>]*\bcontent=["']([^"']+)["'][^>]*\bname=["']ao-search-token["']""",
            RegexOption.IGNORE_CASE
        )
        private val ANIMEKAI_CARD_REGEX = Regex(
            """<a\b[^>]*href=["'](?:/watch/)?([^"/?#]+)["'][^>]*>([\s\S]*?)</a>""",
            RegexOption.IGNORE_CASE
        )
        private val ANIMEKAI_SERVER_REGEX = Regex(
            """data-eid=["'][^"']*["'][^>]*data-url=["']([^"']+)["']""",
            RegexOption.IGNORE_CASE
        )
        private val ANIMEHEAVEN_CARD_REGEX = Regex(
            """<a\b[^>]*href=["']([^"']*anime\.php\?[^"']+)["'][^>]*>([\s\S]*?)</a>""",
            RegexOption.IGNORE_CASE
        )
        private val ANIMEHEAVEN_EP_REGEX = Regex(
            """(?:id=["']([A-Za-z0-9_-]+)["'][^>]*|onclick=["'][^"']*episode\(['"]([A-Za-z0-9_-]+)['"]\))[^>]*>([\s\S]*?)</a>""",
            RegexOption.IGNORE_CASE
        )
    }
}
