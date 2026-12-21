package com.example.data.remote.providers

import com.example.data.model.StreamServer
import com.example.data.model.SubtitleTrack
import com.example.data.player.VttSubtitleParser
import com.example.data.remote.network.CloudflareInterceptor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

internal class NativeStreamProvidersPart2(
    private val http: ProviderHttpHelper,
    private val part1: NativeStreamProvidersPart1
) {

    private val slugCache = ConcurrentHashMap<String, String>()
    private val babaTokenPool by lazy { BabaStreamTokenPool(http.client) }
    private val babaClient by lazy { BabaStreamClient(http.client, babaTokenPool) }
    private val externalExtractor by lazy { AllAnimeExternalExtractor(http.client) }
    private val aniDbAppClient by lazy { AniDbAppClient(http) }
    private val rareAnimesClient by lazy { RareAnimesClient(http) }
    private val animeDekhoClient by lazy { AnimeDekhoClient(http) }
    private val toonHubClient by lazy { ToonHubClient(http) }
    private val animekhorClient by lazy { AnimekhorClient(http) }
    private val xfdmClient by lazy { XfdmClient(http) }
    private val riftClient by lazy { RiftClient(http) }

    @Volatile
    private var preferredKartoonsBase: String? = null

    @Volatile
    private var preferredPaheBase: String? = null

    @Volatile
    private var preferredGogoBase: String? = null

    @Volatile
    private var cachedHStreamSitemap: Pair<String, Long>? = null

    suspend fun resolve(
        providerId: String,
        media: ProviderResolveMedia,
        episode: Int,
        audio: String,
        allowAdult: Boolean
    ): NativeProviderResult? {
        val channel = if (audio.equals("dub", ignoreCase = true)) "dub" else "sub"
        return when (providerId.lowercase()) {
            "anizone" -> extractAniZone(media, episode, channel)
            "animegg" -> extractAnimeGg(media, episode, channel)
            "anineko" -> extractAniNeko(media, episode, channel)
            "reanime" -> extractReanime(media, episode, channel)
            "gogoanime" -> extractGoGoAnime(media, episode, channel)
            "2dhive" -> extract2Dhive(media, episode, channel)
            "xfdm" -> extractXfdm(media, episode)
            "uniquestream" -> extractUniqueStream(media, episode, channel)
            "anidbapp" -> extractAniDbApp(media, episode, channel)
            "rareanimes" -> rareAnimesClient.extract(media, episode)
            "animedekho" -> animeDekhoClient.extract(media, episode)
            "toonhub" -> toonHubClient.extract(media, episode)
            "animekhor" -> animekhorClient.extract(media, episode)
            "kartoons" -> extractKartoons(media, episode)
            "animeav1" -> extractAnimeAv1(media, episode, channel)
            "rift" -> extractRift(media, episode, channel)
            "animepahe" -> extractAnimePahe(media, episode, channel)
            "onepace" -> extractOnePace(media, episode)
            "hanime" -> if (allowAdult) extractHanime(media, episode) else null
            "hentaihaven" -> if (allowAdult) extractHentaiHaven(media, episode) else null
            "hstream" -> if (allowAdult) extractHStream(media, episode) else null
            else -> null
        }
    }

    // 10. AniZone -> anizone.to/anime?search=... -> /anime/{slug}/{ep} -> HLS + tracks
    private suspend fun extractAniZone(media: ProviderResolveMedia, ep: Int, channel: String): NativeProviderResult? {
        if (channel == "dub") return null
        val base = "https://anizone.to"
        val cacheKey = "anizone_${media.anilistId}"
        var slug = slugCache[cacheKey]
        if (slug.isNullOrBlank()) {
            val q = media.titles.firstOrNull { it.isNotBlank() } ?: return null
            val html = runCatching { http.getText("$base/anime?search=${ProviderHttpHelper.enc(q)}", "$base/") }.getOrNull() ?: return null
            val best = ANIZONE_CARD_REGEX.findAll(html).mapNotNull { m ->
                val sl = m.groupValues[1].ifBlank { return@mapNotNull null }
                val title = ProviderCryptoAndParsers.stripTags(m.groupValues[2]).ifBlank { sl.replace('-', ' ') }
                val sc = media.titles.maxOf { ProviderCryptoAndParsers.titleSelectionScore(it, title) }
                sl to sc
            }.maxByOrNull { it.second } ?: return null
            if (best.second < 0.32) return null
            slug = best.first
            slugCache[cacheKey] = slug
        }
        val watchHtml = runCatching { http.getText("$base/anime/$slug/$ep", "$base/anime/$slug") }.getOrNull() ?: return null
        val hls = ProviderCryptoAndParsers.extractHlsUrls(watchHtml).firstOrNull()?.let {
            ProviderCryptoAndParsers.absoluteUrl(base, it)
        } ?: return null
        val subs = extractHtmlVttTracks(watchHtml, base)
        return NativeProviderResult(
            servers = listOf(
                StreamServer(
                    id = "anizone_sub",
                    name = "AniZone",
                    quality = "1080p",
                    audioType = "Sub",
                    latencyMs = 95,
                    kind = "hls",
                    url = hls,
                    referer = "$base/",
                    extraHeaders = mapOf("Referer" to "$base/"),
                    providerId = "anizone",
                    audioCode = "sub"
                )
            ),
            subtitles = subs
        )
    }

    // 11. AnimeGG -> animegg.org/search/?q= -> series/{slug} -> <li> anm_det_pop -> embed/{id} -> HLS / MP4 / playable embed
    private suspend fun extractAnimeGg(media: ProviderResolveMedia, ep: Int, channel: String): NativeProviderResult? {
        val base = "https://www.animegg.org"
        val cacheKey = "animegg_${media.anilistId}"
        var slug = slugCache[cacheKey]
        if (slug.isNullOrBlank()) {
            val queries = media.titles.filter { it.isNotBlank() }.distinct().take(3)
            var best: Pair<String, Double>? = null
            for (q in queries) {
                val html = runCatching { http.getText("$base/search/?q=${ProviderHttpHelper.enc(q)}", "$base/") }.getOrNull() ?: continue
                val candidate = ANIMEGG_CARD_REGEX.findAll(html).mapNotNull { m ->
                    val href = ProviderCryptoAndParsers.attr(m.groupValues[1], "href")
                    val sl = Regex("""^/series/([^/?#"']+)""").find(href)?.groupValues?.get(1) ?: return@mapNotNull null
                    val strong = ANIMEGG_STRONG_REGEX.find(m.groupValues[2])?.groupValues?.get(1)
                    val title = strong?.let(ProviderCryptoAndParsers::stripTags)?.ifBlank { null }
                        ?: ProviderCryptoAndParsers.stripTags(m.groupValues[2]).ifBlank { sl.replace('-', ' ') }
                    val sc = media.titles.maxOf { ProviderCryptoAndParsers.titleSelectionScore(it, title) }
                    sl to sc
                }.maxByOrNull { it.second }
                if (candidate != null && (best == null || candidate.second > best.second)) {
                    best = candidate
                }
                if ((best?.second ?: 0.0) >= 0.75) break
            }
            if (best == null || best.second < 0.30) return null
            slug = best.first
            slugCache[cacheKey] = slug
        }
        val seriesHtml = runCatching { http.getText("$base/series/$slug", "$base/") }.getOrNull() ?: return null
        val epPath = ANIMEGG_LI_REGEX.findAll(seriesHtml).firstNotNullOfOrNull { liMatch ->
            val block = liMatch.groupValues[1]
            if (!block.contains("anm_det_pop")) return@firstNotNullOfOrNull null
            val num = ANIMEGG_EP_STRONG_REGEX.find(block)?.groupValues?.get(1)?.toIntOrNull()
                ?: return@firstNotNullOfOrNull null
            if (num != ep) return@firstNotNullOfOrNull null
            val anchorTag = ANIMEGG_DETAIL_ANCHOR_REGEX.find(block)?.value ?: return@firstNotNullOfOrNull null
            ProviderCryptoAndParsers.attr(anchorTag, "href").trimStart('/').substringBefore('#').takeIf { it.isNotBlank() }
        } ?: return null
        val watchHtml = runCatching { http.getText("$base/$epPath", "$base/") }.getOrNull() ?: return null

        val tabs = Regex("""<a\b[^>]*data-toggle=["']tab["'][^>]*>""", RegexOption.IGNORE_CASE)
            .findAll(watchHtml)
            .mapNotNull { m ->
                val id = ProviderCryptoAndParsers.attr(m.value, "data-id").ifBlank { return@mapNotNull null }
                val ver = ProviderCryptoAndParsers.attr(m.value, "data-version")
                val tabAudio = if (ver.startsWith("dub", true)) "dub" else "sub"
                if (tabAudio != channel) return@mapNotNull null
                id to ProviderCryptoAndParsers.attr(m.value, "data-mirror").ifBlank { "AnimeGG" }
            }.toList()

        val streams = mutableListOf<StreamServer>()
        val audioLabel = if (channel == "dub") "Dub" else "Sub"
        for ((idx, pair) in tabs.take(4).withIndex()) {
            val (id, mirror) = pair
            val embed = "$base/embed/$id"
            val embHtml = runCatching { http.getText(embed, "$base/") }.getOrNull().orEmpty()
            val unpacked = ProviderCryptoAndParsers.extractMiruroEmbedStream(embed, embHtml)
            val hlsList = ProviderCryptoAndParsers.extractHlsUrls(embHtml)
                .map { ProviderCryptoAndParsers.absoluteUrl(embed, it) }
            val mp4List = Regex("""(?:file|src)\s*:\s*["']([^"']+\.mp4[^"']*)["']""", RegexOption.IGNORE_CASE)
                .findAll(embHtml)
                .map { ProviderCryptoAndParsers.absoluteUrl(embed, it.groupValues[1]) }
                .toList()
            val ggHeaders = mapOf("Referer" to embed, "Origin" to base)
            if (unpacked != null && unpacked.streamUrl.isNotBlank()) {
                val resolvedUrl = ProviderCryptoAndParsers.absoluteUrl(embed, unpacked.streamUrl)
                val resolvedRef = unpacked.referer.ifBlank { embed }
                val resolvedHdrs = linkedMapOf<String, String>().apply {
                    putAll(unpacked.headers)
                    put("Referer", resolvedRef)
                    ProviderHttpHelper.originFrom(resolvedRef).takeIf { it.isNotBlank() }?.let { put("Origin", it) }
                }
                streams += StreamServer(
                    id = "animegg_${channel}_ext_$idx",
                    name = "AnimeGG ($mirror)",
                    quality = "720p",
                    audioType = audioLabel,
                    latencyMs = 95 + idx * 8,
                    kind = unpacked.kind,
                    url = resolvedUrl,
                    referer = resolvedRef,
                    extraHeaders = resolvedHdrs,
                    providerId = "animegg",
                    audioCode = channel,
                    playlistKey = unpacked.playlistKey
                )
            }
            hlsList.forEachIndexed { hIdx, absUrl ->
                streams += StreamServer(
                    id = "animegg_${channel}_hls_${idx}_$hIdx",
                    name = "AnimeGG ($mirror)",
                    quality = "720p",
                    audioType = audioLabel,
                    latencyMs = 100 + idx * 8,
                    kind = "hls",
                    url = absUrl,
                    referer = embed,
                    extraHeaders = ggHeaders,
                    providerId = "animegg",
                    audioCode = channel
                )
            }
            mp4List.forEachIndexed { mIdx, absUrl ->
                streams += StreamServer(
                    id = "animegg_${channel}_mp4_${idx}_$mIdx",
                    name = "AnimeGG ($mirror)",
                    quality = "720p",
                    audioType = audioLabel,
                    latencyMs = 105 + idx * 8,
                    kind = "mp4",
                    url = absUrl,
                    referer = embed,
                    extraHeaders = ggHeaders,
                    providerId = "animegg",
                    audioCode = channel
                )
            }
            val foundMedia = (unpacked != null && unpacked.streamUrl.isNotBlank()) || hlsList.isNotEmpty() || mp4List.isNotEmpty()
            if (animeGgEmbedCanPlay(embHtml, foundMedia)) {
                streams += StreamServer(
                    id = "animegg_${channel}_embed_$idx",
                    name = "AnimeGG ($mirror) Embed",
                    quality = "Auto",
                    audioType = audioLabel,
                    latencyMs = 130 + idx * 5,
                    kind = "embed",
                    url = embed,
                    referer = "$base/",
                    providerId = "animegg",
                    audioCode = channel
                )
            }
        }
        return if (streams.isNotEmpty()) NativeProviderResult(streams.distinctBy { it.url }) else null
    }

    private fun animeGgEmbedCanPlay(html: String, hasExtractedMedia: Boolean): Boolean {
        if (hasExtractedMedia) return true
        if (html.isBlank()) return false
        val explicitlyEmpty = Regex("""\b(?:var|let|const)\s+videoSources\s*=\s*\[\s*]\s*;?""", RegexOption.IGNORE_CASE)
            .containsMatchIn(html)
        if (explicitlyEmpty) return false
        return html.contains("jwplayer", ignoreCase = true) ||
            Regex("""<iframe\b[^>]*src=["'][^"']+["']""", RegexOption.IGNORE_CASE).containsMatchIn(html)
    }

    // 12. AniNeko -> anineko.to/browser?keyword= -> /watch/{slug}/ep-{ep} -> HLS + query subtitles
    private suspend fun extractAniNeko(media: ProviderResolveMedia, ep: Int, channel: String): NativeProviderResult? {
        val base = "https://anineko.to"
        val cacheKey = "anineko_${media.anilistId}"
        var slug = slugCache[cacheKey]
        if (slug.isNullOrBlank()) {
            val q = media.titles.firstOrNull { it.isNotBlank() } ?: return null
            val html = runCatching { http.getText("$base/browser?keyword=${ProviderHttpHelper.enc(q)}", "$base/") }.getOrNull() ?: return null
            val best = ANINEKO_CARD_REGEX.findAll(html).mapNotNull { m ->
                val sl = m.groupValues[1].ifBlank { return@mapNotNull null }
                val title = ProviderCryptoAndParsers.stripTags(m.groupValues[2]).ifBlank { sl.replace('-', ' ') }
                val sc = media.titles.maxOf { ProviderCryptoAndParsers.titleSelectionScore(it, title) }
                sl to sc
            }.maxByOrNull { it.second } ?: return null
            if (best.second < 0.30) return null
            slug = best.first
            slugCache[cacheKey] = slug
        }
        val html = runCatching { http.getText("$base/watch/$slug/ep-$ep", "$base/watch/$slug") }.getOrNull() ?: return null
        val embeds = mutableListOf<String>()
        Regex("""<div\b[^>]*class=["'][^"']*nv-server-grid[^"']*["'][^>]*data-id=["']([^"']+)["'][^>]*>([\s\S]*?)(?=<div\b[^>]*class=["'][^"']*nv-server-grid|$)""", RegexOption.IGNORE_CASE)
            .findAll(html)
            .forEach { panel ->
                val pAudio = if (panel.groupValues[1].contains("dub", true)) "dub" else "sub"
                if (pAudio == channel) {
                    Regex("""data-video=["']([^"']+)["']""", RegexOption.IGNORE_CASE)
                        .findAll(panel.groupValues[2])
                        .forEach { embeds += ProviderCryptoAndParsers.decodeEntities(it.groupValues[1]) }
                }
            }
        val streams = mutableListOf<StreamServer>()
        val subs = mutableListOf<SubtitleTrack>()
        val audioLabel = if (channel == "dub") "Dub" else "Sub"
        for ((idx, emb) in embeds.distinct().take(3).withIndex()) {
            val embHtml = runCatching { http.getText(emb, "$base/") }.getOrNull().orEmpty()
            val extracted = ProviderCryptoAndParsers.extractMiruroEmbedStream(emb, embHtml)
            if (extracted != null && extracted.streamUrl.isNotBlank()) {
                val origin = ProviderHttpHelper.originFrom(emb)
                val ref = extracted.referer.ifBlank { if (origin.isNotBlank()) "$origin/" else "$base/" }
                val hdrs = linkedMapOf<String, String>().apply {
                    putAll(extracted.headers)
                    put("Referer", ref)
                    ProviderHttpHelper.originFrom(ref).takeIf { it.isNotBlank() }?.let { put("Origin", it) }
                }
                streams += StreamServer(
                    id = "anineko_${channel}_$idx",
                    name = "AniNeko",
                    quality = "1080p",
                    audioType = audioLabel,
                    latencyMs = 90 + idx * 10,
                    kind = extracted.kind,
                    url = ProviderCryptoAndParsers.absoluteUrl(emb, extracted.streamUrl),
                    referer = ref,
                    extraHeaders = hdrs,
                    providerId = "anineko",
                    audioCode = channel,
                    playlistKey = extracted.playlistKey
                )
                extracted.subtitles.forEach { s ->
                    val sUrl = ProviderCryptoAndParsers.absoluteUrl(emb, s.url).replace(" ", "%20")
                    if (sUrl.startsWith("http", ignoreCase = true)) {
                        subs += SubtitleTrack(
                            language = s.label,
                            code = VttSubtitleParser.inferSubtitleCode(s.label, s.language),
                            sampleCue = "",
                            url = sUrl,
                            providerId = "anineko",
                            referer = ref,
                            headers = hdrs
                        )
                    }
                }
            }
            // Extract softsub query parameter (?sub=...)
            val subQuery = Regex("""[?&]sub=(https?[^&]+)""").find(emb)?.groupValues?.get(1)
            if (!subQuery.isNullOrBlank()) {
                subs += SubtitleTrack(
                    language = "English",
                    code = "EN",
                    sampleCue = "",
                    url = java.net.URLDecoder.decode(subQuery, "UTF-8"),
                    providerId = "anineko",
                    referer = "$base/"
                )
            }
        }
        if (streams.isEmpty() && embeds.isNotEmpty()) {
            streams += StreamServer(
                id = "anineko_${channel}_embed",
                name = "AniNeko Embed",
                quality = "Auto",
                audioType = audioLabel,
                latencyMs = 120,
                kind = "embed",
                url = embeds.first(),
                referer = "$base/",
                providerId = "anineko",
                audioCode = channel
            )
        }
        return if (streams.isNotEmpty()) NativeProviderResult(streams, subs.distinctBy { it.url }) else null
    }

    // 13. Reanime -> /api/flix/{anilistId}/{ep} + FlixcloudResolver native HLS + bracket-safe subtitles/skip + embed fallback
    private suspend fun extractReanime(media: ProviderResolveMedia, ep: Int, channel: String): NativeProviderResult? {
        val base = "https://reanime.to"
        var anilistId = media.anilistId
        if (anilistId <= 0) {
            val q = media.titles.firstOrNull { it.isNotBlank() } ?: return null
            val searchJson = runCatching {
                JSONObject(http.getText("$base/api/v1/search?q=${ProviderHttpHelper.enc(q)}", "$base/"))
            }.getOrNull()
            val results = searchJson?.optJSONArray("results") ?: searchJson?.optJSONArray("data")
            val firstSlug = results?.optJSONObject(0)?.optString("slug").orEmpty()
            if (firstSlug.isNotBlank()) {
                val animeJson = runCatching {
                    JSONObject(http.getText("$base/api/v1/anime/$firstSlug", "$base/"))
                }.getOrNull()
                anilistId = animeJson?.optInt("anilistId", 0) ?: 0
            }
        }
        if (anilistId <= 0) return null

        val flix = runCatching {
            JSONObject(http.getText("$base/api/flix/$anilistId/$ep", "$base/"))
        }.getOrNull() ?: return null
        val serverArr = flix.optJSONArray("servers") ?: return null
        val accepted = if (channel == "dub") setOf("dub", "s-dub") else setOf("sub", "s-sub")

        data class ReanimeEmbed(val url: String, val name: String)
        val embeds = buildList {
            for (i in 0 until serverArr.length()) {
                val obj = serverArr.optJSONObject(i) ?: continue
                val kind = obj.optString("dataType").trim().lowercase(Locale.US)
                if (kind !in accepted) continue
                var url = obj.optString("dataLink").trim()
                if (!url.startsWith("http", ignoreCase = true)) continue
                if (channel == "dub" && !url.contains(Regex("""[?&]a="""))) {
                    url += if ('?' in url) "&a=1" else "?a=1"
                }
                add(ReanimeEmbed(url, obj.optString("serverName").ifBlank { "ReAnime" }))
            }
        }.distinctBy { it.url }.sortedWith(
            compareBy<ReanimeEmbed> { if (it.name.equals("HD-2", true)) 0 else 1 }
                .thenBy { it.name }
        )
        if (embeds.isEmpty()) return null

        var resolvedEmbed = embeds.first()
        var (embedHtml, nativeHls) = coroutineScope {
            val htmlDeferred = async { runCatching { http.getText(resolvedEmbed.url, "$base/") }.getOrNull().orEmpty() }
            val hlsDeferred = async {
                withTimeoutOrNull(4_800L) {
                    runCatching { FlixcloudResolver.resolve(resolvedEmbed.url, "$base/", timeoutMs = 4_500L) }.getOrNull()
                }
            }
            htmlDeferred.await() to hlsDeferred.await()
        }
        if ((nativeHls == null || nativeHls!!.url.isBlank()) && embeds.size > 1) {
            val secondary = embeds[1]
            val (secHtml, secHls) = coroutineScope {
                val htmlDeferred = async { runCatching { http.getText(secondary.url, "$base/") }.getOrNull().orEmpty() }
                val hlsDeferred = async {
                    withTimeoutOrNull(4_200L) {
                        runCatching { FlixcloudResolver.resolve(secondary.url, "$base/", timeoutMs = 4_000L) }.getOrNull()
                    }
                }
                htmlDeferred.await() to hlsDeferred.await()
            }
            if (secHls != null && secHls.url.isNotBlank()) {
                resolvedEmbed = secondary
                embedHtml = secHtml
                nativeHls = secHls
            } else if (embedHtml.isBlank() && secHtml.isNotBlank()) {
                resolvedEmbed = secondary
                embedHtml = secHtml
            }
        }
        val audioLabel = if (channel == "dub") "Dub" else "Sub"
        val embOrigin = ProviderHttpHelper.originFrom(resolvedEmbed.url).ifBlank { base }
        val flixSubHeaders = mapOf("Referer" to "$embOrigin/", "Origin" to embOrigin)
        val subtitles = ReanimeFlixcloudParser.subtitles(embedHtml, channel).map { sub ->
            SubtitleTrack(
                language = sub.label,
                code = VttSubtitleParser.inferSubtitleCode(sub.label, sub.code),
                sampleCue = "",
                url = sub.url,
                providerId = "reanime",
                referer = "$embOrigin/",
                headers = flixSubHeaders
            )
        }
        val skip = ReanimeFlixcloudParser.skip(embedHtml)
        val servers = mutableListOf<StreamServer>()
        if (nativeHls != null && nativeHls!!.url.isNotBlank()) {
            servers += StreamServer(
                id = "reanime_${channel}_native",
                name = "${resolvedEmbed.name} (Reanime)",
                quality = "1080p",
                audioType = audioLabel,
                latencyMs = 90,
                kind = "hls",
                url = nativeHls!!.url,
                referer = "$embOrigin/",
                extraHeaders = flixSubHeaders,
                providerId = "reanime",
                audioCode = channel,
                playlistKey = nativeHls!!.playlistKey.orEmpty()
            )
        }
        embeds.take(4).forEachIndexed { idx, emb ->
            servers += StreamServer(
                id = "reanime_${channel}_embed_$idx",
                name = "${emb.name} Embed",
                quality = "Auto",
                audioType = audioLabel,
                latencyMs = 115 + idx * 5,
                kind = "embed",
                url = emb.url,
                referer = "$base/",
                providerId = "reanime",
                audioCode = channel
            )
        }
        return NativeProviderResult(
            servers = servers.distinctBy { it.url },
            subtitles = subtitles,
            introRange = skip?.intro,
            outroRange = skip?.outro
        )
    }

    // 13b. Anitaku (GoGoAnime) -> search.html -> movie_id -> ajax.gogocdn.net load-list-episode -> anime_muti_link embeds
    private suspend fun extractGoGoAnime(media: ProviderResolveMedia, ep: Int, channel: String): NativeProviderResult? {
        val titles = media.titles.filter { it.isNotBlank() }.distinct().take(3)
        if (titles.isEmpty()) return null
        val mirrors = (listOfNotNull(preferredGogoBase) + GOGO_MIRRORS).distinct()
        val probeHeaders = mapOf(
            CloudflareInterceptor.NO_CF_PROMPT_HEADER to "1",
            "Accept-Language" to "en-US,en;q=0.9"
        )
        val cacheKey = "gogoanime_${media.anilistId}_$channel"
        var epUrl: String? = slugCache[cacheKey]
        var activeBase = preferredGogoBase ?: GOGO_MIRRORS.first()

        if (epUrl.isNullOrBlank()) {
            var matchedSlug: Pair<String, String>? = null
            for (mirror in mirrors) {
                var bestHref = ""
                var bestScore = 0.0
                for (q in titles) {
                    val searchHtml = runCatching {
                        http.getText("$mirror/search.html?keyword=${ProviderHttpHelper.enc(q)}", "$mirror/", probeHeaders)
                    }.getOrNull() ?: continue
                    GOGO_SEARCH_CARD_REGEX.findAll(searchHtml).forEach { m ->
                        val href = ProviderCryptoAndParsers.attr(m.groupValues[1], "href")
                        val rawTitle = ProviderCryptoAndParsers.stripTags(m.groupValues[2])
                        if (href.isBlank() || rawTitle.isBlank()) return@forEach
                        val isDubItem = rawTitle.contains("(Dub)", ignoreCase = true) ||
                            href.endsWith("-dub", ignoreCase = true)
                        if (channel == "dub" && !isDubItem) return@forEach
                        if (channel == "sub" && isDubItem) return@forEach
                        val cleanTitle = rawTitle.replace(Regex("""\s*\(Dub\)\s*""", RegexOption.IGNORE_CASE), "").trim()
                        val sc = titles.maxOf { ProviderCryptoAndParsers.titleSelectionScore(it, cleanTitle) }
                        if (sc > bestScore) {
                            bestScore = sc
                            bestHref = ProviderCryptoAndParsers.absoluteUrl(mirror, href)
                        }
                    }
                    if (bestScore >= 0.72) break
                }
                if (bestScore >= 0.35 && bestHref.isNotBlank()) {
                    matchedSlug = mirror to bestHref
                    preferredGogoBase = mirror
                    break
                }
            }
            val (base, categoryUrl) = matchedSlug ?: return null
            activeBase = base
            val catHtml = runCatching { http.getText(categoryUrl, "$base/", probeHeaders) }.getOrNull() ?: return null
            val movieId = Regex("""<input[^>]+id=["']movie_id["'][^>]+value=["'](\d+)["']""", RegexOption.IGNORE_CASE)
                .find(catHtml)?.groupValues?.get(1)
            val epEnd = Regex("""ep_end=["'](\d+)["']""", RegexOption.IGNORE_CASE)
                .findAll(catHtml).mapNotNull { it.groupValues[1].toIntOrNull() }.maxOrNull() ?: (ep + 10)
            if (!movieId.isNullOrBlank()) {
                val listHtml = runCatching {
                    http.getText(
                        "https://ajax.gogocdn.net/ajax/load-list-episode?ep_start=0&ep_end=$epEnd&id=$movieId",
                        "$base/",
                        probeHeaders
                    )
                }.getOrNull().orEmpty()
                epUrl = Regex("""<a\b[^>]*href=["']([^"']+)["'][^>]*>[\s\S]*?<div\b[^>]*class=["'][^"']*name[^"']*["'][^>]*>\s*(?:<span>\s*EP\s*</span>\s*)?(\d+)\s*</div>""", RegexOption.IGNORE_CASE)
                    .findAll(listHtml)
                    .firstOrNull { it.groupValues[2].toIntOrNull() == ep }
                    ?.groupValues?.get(1)?.trim()
                    ?.let { ProviderCryptoAndParsers.absoluteUrl(base, it) }
            }
            if (epUrl.isNullOrBlank()) {
                val slugTail = categoryUrl.substringAfterLast('/').trim('/')
                if (slugTail.isNotBlank()) {
                    epUrl = "$base/$slugTail-episode-$ep"
                }
            }
            if (!epUrl.isNullOrBlank()) {
                slugCache[cacheKey] = epUrl
            }
        }
        val watchUrl = epUrl ?: return null
        activeBase = ProviderHttpHelper.originFrom(watchUrl).ifBlank { activeBase }
        val watchHtml = runCatching { http.getText(watchUrl, "$activeBase/", probeHeaders) }.getOrNull() ?: return null
        val serverLinks = GOGO_MULTI_LINK_REGEX.findAll(watchHtml).mapNotNull { m ->
            val rawUrl = ProviderCryptoAndParsers.attr(m.groupValues[1], "data-video").trim()
            if (rawUrl.isBlank()) return@mapNotNull null
            val abs = ProviderCryptoAndParsers.absoluteUrl(watchUrl, rawUrl)
            val label = ProviderCryptoAndParsers.stripTags(m.groupValues[2])
                .replace(Regex("""Choose this server.*""", RegexOption.IGNORE_CASE), "")
                .trim()
                .ifBlank { "Mirror" }
            label to abs
        }.distinctBy { it.second }.toList()
        if (serverLinks.isEmpty()) return null

        val audioLabel = if (channel == "dub") "Dub" else "Sub"
        val streams = mutableListOf<StreamServer>()
        val subs = mutableListOf<SubtitleTrack>()
        for ((idx, pair) in serverLinks.take(4).withIndex()) {
            val (label, embUrl) = pair
            val embHtml = runCatching { http.getText(embUrl, watchUrl, probeHeaders, desktopUa = true) }.getOrNull().orEmpty()
            val extracted = ProviderCryptoAndParsers.extractMiruroEmbedStream(embUrl, embHtml)
            if (extracted != null && extracted.streamUrl.isNotBlank()) {
                val embOrig = ProviderHttpHelper.originFrom(embUrl)
                val ref = extracted.referer.ifBlank { if (embOrig.isNotBlank()) "$embOrig/" else watchUrl }
                val hdrs = linkedMapOf<String, String>().apply {
                    putAll(extracted.headers)
                    put("Referer", ref)
                    ProviderHttpHelper.originFrom(ref).takeIf { it.isNotBlank() }?.let { put("Origin", it) }
                }
                streams += StreamServer(
                    id = "gogoanime_${channel}_$idx",
                    name = "Anitaku ($label)",
                    quality = "1080p",
                    audioType = audioLabel,
                    latencyMs = 95 + idx * 8,
                    kind = extracted.kind,
                    url = ProviderCryptoAndParsers.absoluteUrl(embUrl, extracted.streamUrl),
                    referer = ref,
                    extraHeaders = hdrs,
                    providerId = "gogoanime",
                    audioCode = channel,
                    playlistKey = extracted.playlistKey
                )
                extracted.subtitles.forEach { s ->
                    val sUrl = ProviderCryptoAndParsers.absoluteUrl(embUrl, s.url).replace(" ", "%20")
                    if (sUrl.startsWith("http", ignoreCase = true)) {
                        subs += SubtitleTrack(
                            language = s.label,
                            code = VttSubtitleParser.inferSubtitleCode(s.label, s.language),
                            sampleCue = "",
                            url = sUrl,
                            providerId = "gogoanime",
                            referer = ref,
                            headers = hdrs
                        )
                    }
                }
            }
            streams += StreamServer(
                id = "gogoanime_${channel}_embed_$idx",
                name = "Anitaku ($label) Embed",
                quality = "Auto",
                audioType = audioLabel,
                latencyMs = 125 + idx * 8,
                kind = "embed",
                url = embUrl,
                referer = watchUrl,
                providerId = "gogoanime",
                audioCode = channel
            )
        }
        return if (streams.isNotEmpty()) NativeProviderResult(streams.distinctBy { it.url }, subs.distinctBy { it.url }) else null
    }

    // 14. 2Dhive -> Astro props (BabaStream Cap PoW + HAdfree) + hiAnime + MegaPlay mal fallback
    private suspend fun extract2Dhive(media: ProviderResolveMedia, ep: Int, channel: String): NativeProviderResult? {
        val malId = media.malId ?: return null
        val base = "https://2dhive.com"
        val referer = "$base/episode?anime=$malId&ep_num=$ep"
        val streams = mutableListOf<StreamServer>()
        val subs = mutableListOf<SubtitleTrack>()
        val audioLabel = if (channel == "dub") "Dub" else "Sub"

        val epHtml = runCatching { http.getText(referer, "$base/") }.getOrNull().orEmpty()
        val astroProps = extract2DhiveAstroProps(epHtml)
        val rawServers = astroProps?.optJSONArray("servers")
        val matchingServers = buildList<JSONObject> {
            if (rawServers != null) {
                for (i in 0 until rawServers.length()) {
                    val srv = rawServers.optJSONObject(i) ?: continue
                    val isDub = srv.optBoolean("dub", false)
                    if (isDub == (channel == "dub")) add(srv)
                }
            }
        }

        val babaEmbeds = matchingServers
            .map { it.optString("slug").trim() }
            .filter { BABASTREAM_EMBED_REGEX.containsMatchIn(it) }
            .distinct()
        babaEmbeds.forEachIndexed { idx, embedUrl ->
            val resolved = runCatching { babaClient.resolve(embedUrl, referer) }.getOrNull()
            if (resolved != null && resolved.url.isNotBlank()) {
                val orig = resolved.origin.ifBlank { ProviderHttpHelper.originFrom(embedUrl) }
                val isHls = resolved.type.equals("hls", ignoreCase = true)
                val streamReferer = if (isHls && orig.isNotBlank()) "$orig/" else ""
                streams += StreamServer(
                    id = "2dhive_baba_${channel}_$idx",
                    name = "2Dhive (BabaStream)",
                    quality = "1080p",
                    audioType = audioLabel,
                    latencyMs = 75 + idx * 5,
                    kind = if (isHls) "hls" else if (resolved.type.equals("embed", ignoreCase = true)) "embed" else "mp4",
                    url = resolved.url,
                    referer = streamReferer,
                    extraHeaders = if (streamReferer.isNotBlank()) mapOf("Referer" to streamReferer) else emptyMap(),
                    providerId = "2dhive",
                    audioCode = channel
                )
            }
            streams += StreamServer(
                id = "2dhive_baba_embed_${channel}_$idx",
                name = "BabaStream Embed",
                quality = "Auto",
                audioType = audioLabel,
                latencyMs = 120 + idx * 5,
                kind = "embed",
                url = embedUrl,
                referer = referer,
                providerId = "2dhive",
                audioCode = channel
            )
        }

        val hadfreeSlugs = matchingServers
            .filter { it.optString("server_name").equals("HAdfree", ignoreCase = true) }
            .mapNotNull { it.optString("slug").trim().takeIf(String::isNotBlank) }
            .take(3)
        hadfreeSlugs.forEachIndexed { idx, slug ->
            val direct = runCatching {
                JSONObject(http.getText("$base/api/hadfree?slug=${ProviderHttpHelper.enc(slug)}", referer))
                    .optString("streamUrl").trim()
            }.getOrNull().orEmpty()
            if (direct.startsWith("http", ignoreCase = true)) {
                streams += StreamServer(
                    id = "2dhive_hadfree_${channel}_$idx",
                    name = "2Dhive (HAdfree)",
                    quality = "1080p",
                    audioType = audioLabel,
                    latencyMs = 80 + idx * 5,
                    kind = if (direct.contains(".m3u8", true)) "hls" else "mp4",
                    url = direct,
                    referer = referer,
                    extraHeaders = mapOf("Referer" to referer),
                    providerId = "2dhive",
                    audioCode = channel
                )
            }
        }

        if (channel == "sub") {
            val hiJson = runCatching {
                JSONObject(http.getText("$base/api/hianime?mal_id=$malId&ep_num=$ep", referer))
            }.getOrNull()
            val m3u8 = hiJson?.optString("m3u8").orEmpty().trim()
            if (m3u8.startsWith("http", ignoreCase = true) && http.isPlayableHls(m3u8, referer)) {
                streams += StreamServer(
                    id = "2dhive_hianime_$channel",
                    name = "2Dhive (hiAnime)",
                    quality = "1080p",
                    audioType = audioLabel,
                    latencyMs = 85,
                    kind = "hls",
                    url = m3u8,
                    referer = referer,
                    extraHeaders = mapOf("Referer" to referer),
                    providerId = "2dhive",
                    audioCode = channel
                )
                val rawSub = hiJson?.optString("subtitle").orEmpty().trim()
                val sub = if (rawSub.startsWith("//")) "https:$rawSub" else rawSub
                if (sub.startsWith("http", ignoreCase = true)) {
                    subs += SubtitleTrack(
                        language = "English",
                        code = "EN",
                        sampleCue = "",
                        url = sub,
                        providerId = "2dhive",
                        referer = referer
                    )
                }
            }
        }

        val mp = part1.resolveMegaPlayUrl(
            embedUrl = "https://megaplay.buzz/stream/mal/$malId/$ep/$channel",
            referer = referer,
            label = "2Dhive",
            audio = channel
        )
        if (mp != null) {
            streams += mp.servers.map { it.copy(providerId = "2dhive") }
            subs += mp.subtitles
        }
        return if (streams.isNotEmpty()) NativeProviderResult(streams.distinctBy { it.url }, subs.distinctBy { it.url }) else null
    }

    private fun extract2DhiveAstroProps(html: String): JSONObject? {
        val marker = html.indexOf("prefetchedHls")
        val raw = if (marker >= 0) {
            val valStart = html.lastIndexOf("props=\"", marker).takeIf { it >= 0 }?.plus(7) ?: return null
            val valEnd = html.indexOf('"', valStart).takeIf { it > valStart } ?: return null
            ProviderCryptoAndParsers.decodeEntities(html.substring(valStart, valEnd))
        } else {
            return ProviderCryptoAndParsers.extractAstroProps(html)?.let { astroDecodeObject(it) }
        }
        val obj = runCatching { JSONObject(raw) }.getOrNull() ?: return null
        return astroDecodeObject(obj)
    }

    private fun astroDecodeValue(value: Any?): Any? {
        if (value is JSONObject) return astroDecodeObject(value)
        if (value !is JSONArray || value.length() < 2) return value
        val type = (value.opt(0) as? Number)?.toInt() ?: value.optString(0).toIntOrNull() ?: return value
        val data = value.opt(1)
        return when (type) {
            0 -> if (data is JSONObject) astroDecodeObject(data) else data
            1 -> if (data is JSONArray) {
                JSONArray().apply {
                    for (i in 0 until data.length()) put(astroDecodeValue(data.opt(i)))
                }
            } else data
            else -> data
        }
    }

    private fun astroDecodeObject(obj: JSONObject): JSONObject {
        val out = JSONObject()
        val keys = obj.keys()
        while (keys.hasNext()) {
            val k = keys.next()
            out.put(k, astroDecodeValue(obj.opt(k)) ?: JSONObject.NULL)
        }
        return out
    }

    // 15. Xfdm -> Konoha/XFDM catalog + player_aaaa MP4
    private suspend fun extractXfdm(media: ProviderResolveMedia, ep: Int): NativeProviderResult? {
        return xfdmClient.extract(media, ep)
    }

    // 16. UniqueStream -> Multi-saga seasons + paginated episode catalog + Chrome UA without Referer
    private suspend fun extractUniqueStream(media: ProviderResolveMedia, ep: Int, channel: String): NativeProviderResult? {
        val base = "https://anime.uniquestream.net/api/v1"
        val desiredLocale = if (channel == "dub") "en-US" else "ja-JP"
        val cacheKey = "us_ep_${media.anilistId}_$ep"
        var epContentId = slugCache[cacheKey]
        if (epContentId.isNullOrBlank()) {
            val queries = media.titles.filter { it.isNotBlank() }.distinct().take(3)
            var candidates = emptyList<UniqueStreamParser.SearchCandidate>()
            for (q in queries) {
                val found = runCatching {
                    UniqueStreamParser.parseSearch(
                        http.getText(
                            url = "$base/search?query=${ProviderHttpHelper.enc(q)}&limit=20",
                            desktopUa = true,
                            headers = mapOf("Accept" to "application/json, */*")
                        )
                    )
                }.getOrDefault(emptyList())
                if (found.isNotEmpty()) {
                    candidates = found
                    break
                }
            }
            if (candidates.isEmpty()) return null
            val ranked = candidates.distinctBy { it.contentId }.sortedByDescending { cand ->
                media.titles.maxOfOrNull { ProviderCryptoAndParsers.titleSelectionScore(it, cand.title) } ?: 0.0
            }
            val topScore = media.titles.maxOfOrNull {
                ProviderCryptoAndParsers.titleSelectionScore(it, ranked.first().title)
            } ?: 0.0
            val malStr = media.malId?.toString()
            if (malStr == null && topScore < 0.35) return null

            val allSeasons = mutableListOf<UniqueStreamParser.Season>()
            for (cand in ranked.take(4)) {
                val seriesJson = runCatching {
                    JSONObject(
                        http.getText(
                            url = "$base/series/${cand.contentId}",
                            desktopUa = true,
                            headers = mapOf("Accept" to "application/json, */*")
                        )
                    )
                }.getOrNull() ?: continue
                allSeasons += UniqueStreamParser.parseSeasons(seriesJson)
                if (malStr != null && allSeasons.any { it.malId == malStr }) break
            }
            val selectedSeasons = UniqueStreamParser.selectSeasons(
                seasons = allSeasons.distinctBy { it.contentId },
                malId = malStr,
                titles = media.titles
            )
            if (selectedSeasons.isEmpty()) return null

            val prioritizedSeason = UniqueStreamParser.seasonForEpisode(selectedSeasons, ep)
            val orderedSeasons = if (prioritizedSeason != null) {
                listOf(prioritizedSeason) + selectedSeasons.filterNot { it.contentId == prioritizedSeason.contentId }
            } else {
                selectedSeasons
            }
            var pageBudget = 15
            for (season in orderedSeasons) {
                if (pageBudget <= 0) break
                var page = 1
                var fetched = 0
                while (pageBudget > 0) {
                    pageBudget--
                    val epArr = runCatching {
                        JSONArray(
                            http.getText(
                                url = "$base/season/${season.contentId}/episodes?limit=20&page=$page",
                                desktopUa = true,
                                headers = mapOf("Accept" to "application/json, */*")
                            )
                        )
                    }.getOrNull() ?: break
                    val parsedEps = UniqueStreamParser.parseEpisodes(epArr)
                    val match = parsedEps.firstOrNull { it.number == ep }
                    if (match != null) {
                        epContentId = match.contentId
                        slugCache[cacheKey] = epContentId
                        break
                    }
                    fetched += epArr.length()
                    val expected = season.episodeCount
                    if (epArr.length() < 20 || (expected != null && fetched >= expected)) break
                    page++
                }
                if (!epContentId.isNullOrBlank()) break
            }
        }
        if (epContentId.isNullOrBlank()) return null

        val mediaJson = runCatching {
            JSONObject(
                http.getText(
                    url = "$base/episode/$epContentId/media/hls/$desiredLocale",
                    desktopUa = true,
                    headers = mapOf("Accept" to "application/json, */*")
                )
            )
        }.getOrNull() ?: return null
        val mediaResult = UniqueStreamParser.parseMedia(mediaJson) ?: return null
        val playback = UniqueStreamParser.choosePlayback(mediaResult, channel) ?: return null
        val audioLabel = if (channel == "dub") "Dub" else "Sub"
        val playlistKey = mediaResult.mediaId?.let { "uniquestream:$it" }.orEmpty()
        val subs = playback.subtitles.map { sub ->
            SubtitleTrack(
                language = sub.label,
                code = VttSubtitleParser.inferSubtitleCode(sub.label, sub.code),
                sampleCue = "",
                url = sub.url,
                providerId = "uniquestream",
                referer = "",
                headers = emptyMap()
            )
        }
        return NativeProviderResult(
            servers = listOf(
                StreamServer(
                    id = "uniquestream_$channel",
                    name = "UniqueStream",
                    quality = if (playback.burntIn && channel == "sub") "1080p HardSub" else "1080p",
                    audioType = audioLabel,
                    latencyMs = 95,
                    kind = "hls",
                    url = playback.url,
                    referer = "",
                    extraHeaders = emptyMap(),
                    providerId = "uniquestream",
                    audioCode = channel,
                    playlistKey = playlistKey
                )
            ),
            subtitles = subs
        )
    }

    // 17. AniDB App -> delegated to AniDbAppClient (play.anidb.app / anidb.app / anilab2.amdapi.click)
    private suspend fun extractAniDbApp(media: ProviderResolveMedia, ep: Int, channel: String): NativeProviderResult? {
        return aniDbAppClient.extract(media, ep, channel)
    }

    // 22. Kartoons -> api.kartoons.to / api.kartoons.me Hindi Dub catalog + KartoonsParser
    private suspend fun extractKartoons(media: ProviderResolveMedia, ep: Int): NativeProviderResult? {
        val queries = media.titles.filter { it.isNotBlank() }
            .flatMap { listOf(ProviderCryptoAndParsers.baseSeriesTitle(it), it.substringBefore(':').trim(), it) }
            .map(KartoonsParser::searchable)
            .filter { it.length >= 3 }
            .distinctBy { it.lowercase(Locale.US) }
            .take(3)
        if (queries.isEmpty()) return null

        val bases = listOfNotNull(preferredKartoonsBase) +
            listOf("https://api.kartoons.to/api", "https://api.kartoons.me/api").filterNot { it == preferredKartoonsBase }
        var activeBase: String? = null
        val candidates = mutableListOf<Pair<String, Double>>()

        for (base in bases) {
            var answered = false
            for (q in queries) {
                val text = runCatching {
                    http.getText("$base/shows?search=${ProviderHttpHelper.enc(q)}", "https://kartoons.to/")
                }.getOrNull() ?: continue
                answered = true
                val searchArr = runCatching {
                    if (text.trimStart().startsWith("[")) JSONArray(text) else JSONObject(text).optJSONArray("shows")
                }.getOrNull() ?: continue
                for (i in 0 until searchArr.length()) {
                    val obj = searchArr.optJSONObject(i) ?: continue
                    if (!KartoonsParser.isAnimeCategory(obj.optString("category").ifBlank { null })) continue
                    val id = obj.optString("id").ifBlank { obj.optString("_id") }.ifBlank { continue }
                    val rawTitle = obj.optString("title").ifBlank { obj.optString("name") }
                    val cleaned = KartoonsParser.searchable(KartoonsParser.cleanTitle(rawTitle))
                    val rawScore = media.titles
                        .map(KartoonsParser::searchable)
                        .flatMap { listOf(it, ProviderCryptoAndParsers.baseSeriesTitle(it)) }
                        .maxOfOrNull { ProviderCryptoAndParsers.titleSelectionScore(it, cleaned) } ?: 0.0
                    val weighted = if (KartoonsParser.isChannelVariant(rawTitle)) rawScore * 0.95 else rawScore
                    if (weighted >= 0.40) candidates += id to weighted
                }
            }
            if (answered) {
                activeBase = base
                preferredKartoonsBase = base
                break
            }
        }
        val base = activeBase ?: return null
        val showId = candidates.maxByOrNull { it.second }?.first ?: return null
        val showJson = runCatching { JSONObject(http.getText("$base/shows/$showId", "https://kartoons.to/")) }.getOrNull() ?: return null
        val seasons = showJson.optJSONArray("seasons") ?: return null
        val seasonHintNum = KartoonsParser.seasonHint(media.titles)
        var seasonId: String? = null
        if (seasonHintNum != null) {
            for (i in 0 until seasons.length()) {
                val s = seasons.optJSONObject(i) ?: continue
                if (s.optInt("seasonNumber", s.optInt("number", -1)) == seasonHintNum) {
                    seasonId = s.optString("id").ifBlank { s.optString("_id") }
                    break
                }
            }
        }
        if (seasonId.isNullOrBlank()) {
            seasonId = seasons.optJSONObject(0)?.optString("id")?.ifBlank { seasons.optJSONObject(0)?.optString("_id").orEmpty() }
        }
        if (seasonId.isNullOrBlank()) return null

        val epArr = runCatching {
            JSONArray(http.getText("$base/shows/$showId/season/$seasonId/all-episodes", "https://kartoons.to/"))
        }.getOrNull() ?: return null
        val epId = (0 until epArr.length()).firstNotNullOfOrNull { i ->
            val obj = epArr.optJSONObject(i) ?: return@firstNotNullOfOrNull null
            if (obj.optInt("episodeNumber", obj.optInt("episode", -1)) == ep) {
                obj.optString("id").ifBlank { obj.optString("_id") }.takeIf(String::isNotBlank)
            } else null
        } ?: return null

        val linksBody = runCatching {
            http.getText("$base/cloudstream/episode/$epId/links", "https://kartoons.to/")
        }.getOrNull() ?: return null
        val links = KartoonsParser.parseLinks(linksBody)
        if (links.isEmpty()) return null

        val streams = links.mapIndexed { idx, (u, qualityLabel) ->
            StreamServer(
                id = "kartoons_hindi_$idx",
                name = "Kartoons (Hindi)",
                quality = qualityLabel,
                audioType = "Dub",
                latencyMs = 110 + idx * 5,
                kind = if (u.contains(".mp4", true) && !u.contains(".m3u8", true)) "mp4" else "hls",
                url = u,
                referer = "",
                providerId = "kartoons",
                audioCode = "dub"
            )
        }
        return NativeProviderResult(streams)
    }

    // 23. AnimeAV1 -> SvelteKit __data.json hydration (VOE -> YourUpload -> MP4Upload) + HTML fallback
    private suspend fun extractAnimeAv1(media: ProviderResolveMedia, ep: Int, channel: String): NativeProviderResult? {
        val base = "https://animeav1.com"
        val cacheKey = "animeav1_${media.anilistId}"
        var slug = slugCache[cacheKey]
        if (slug.isNullOrBlank()) {
            for (q in media.titles.filter { it.isNotBlank() }.distinct().take(2)) {
                val searchData = runCatching {
                    http.getText("$base/catalogo/__data.json?search=${ProviderHttpHelper.enc(q)}", "$base/")
                }.getOrNull()?.let(AnimeAv1SvelteParser::pageData)
                if (searchData != null) {
                    val hits = AnimeAv1SvelteParser.searchResults(searchData)
                        .sortedByDescending { hit ->
                            media.titles.maxOf { ProviderCryptoAndParsers.titleSelectionScore(it, hit.title) }
                        }
                    val confirmed = if (media.malId != null) {
                        hits.take(4).firstOrNull { hit ->
                            val mediaPage = runCatching {
                                http.getText("$base/media/${hit.slug}/__data.json", "$base/")
                            }.getOrNull()?.let(AnimeAv1SvelteParser::pageData)
                            mediaPage != null && AnimeAv1SvelteParser.mediaMalId(mediaPage) == media.malId
                        }
                    } else null
                    val best = confirmed ?: hits.firstOrNull { hit ->
                        media.titles.maxOf { ProviderCryptoAndParsers.titleSelectionScore(it, hit.title) } >= 0.35
                    }
                    if (best != null) {
                        slug = best.slug
                        slugCache[cacheKey] = slug
                        break
                    }
                }
            }
        }

        val audioLabel = if (channel == "dub") "Dub" else "Sub"
        if (!slug.isNullOrBlank()) {
            val epPage = runCatching {
                http.getText("$base/media/$slug/$ep/__data.json", "$base/")
            }.getOrNull()?.let(AnimeAv1SvelteParser::pageData)
            if (epPage != null) {
                val category = if (channel == "dub") "DUB" else "SUB"
                val embeds = AnimeAv1SvelteParser.embeds(epPage, category)
                    .sortedBy { AnimeAv1SvelteParser.hostRank(it.server) }
                    .filter { AnimeAv1SvelteParser.hostRank(it.server) < Int.MAX_VALUE }
                val streams = mutableListOf<StreamServer>()
                for ((idx, emb) in embeds.withIndex()) {
                    when (emb.server.trim().lowercase(Locale.US)) {
                        "voe" -> {
                            var voeHtml = runCatching { http.getText(emb.url, "$base/", desktopUa = true) }.getOrNull().orEmpty()
                            val redirect = AnimeAv1SvelteParser.voeRedirect(voeHtml)
                            var voeRef = emb.url
                            if (!redirect.isNullOrBlank()) {
                                voeRef = redirect
                                voeHtml = runCatching { http.getText(redirect, "$base/", desktopUa = true) }.getOrNull().orEmpty()
                            }
                            val src = AnimeAv1SvelteParser.voeSource(voeHtml)
                                ?: ProviderCryptoAndParsers.extractHlsUrls(voeHtml).firstOrNull()
                            if (!src.isNullOrBlank()) {
                                streams += StreamServer(
                                    id = "animeav1_voe_${channel}_$idx",
                                    name = "AnimeAV1 (VOE)",
                                    quality = "1080p",
                                    audioType = audioLabel,
                                    latencyMs = 95,
                                    kind = if (src.contains(".mp4", true) && !src.contains(".m3u8", true)) "mp4" else "hls",
                                    url = src,
                                    referer = "",
                                    extraHeaders = emptyMap(),
                                    providerId = "animeav1",
                                    audioCode = channel
                                )
                                break
                            }
                        }
                        "yourupload" -> {
                            val yuHtml = runCatching { http.getText(emb.url, "$base/") }.getOrNull().orEmpty()
                            val mp4 = AnimeAv1SvelteParser.ogVideo(yuHtml)
                            if (!mp4.isNullOrBlank()) {
                                streams += StreamServer(
                                    id = "animeav1_yu_${channel}_$idx",
                                    name = "AnimeAV1 (YourUpload)",
                                    quality = "720p",
                                    audioType = audioLabel,
                                    latencyMs = 110,
                                    kind = "mp4",
                                    url = mp4,
                                    referer = emb.url,
                                    extraHeaders = mapOf("Referer" to emb.url),
                                    providerId = "animeav1",
                                    audioCode = channel
                                )
                                break
                            }
                        }
                        "mp4upload" -> {
                            val resolved = withContext(Dispatchers.IO) {
                                externalExtractor.resolve(emb.url, "MP4Upload", channel)
                            }
                            if (resolved.isNotEmpty()) {
                                streams += resolved.map {
                                    it.copy(
                                        id = "animeav1_mp4u_${channel}_$idx",
                                        name = "AnimeAV1 (MP4Upload)",
                                        providerId = "animeav1"
                                    )
                                }
                                break
                            }
                        }
                    }
                }
                if (streams.isNotEmpty()) return NativeProviderResult(streams)
            }
        }

        // Legacy HTML fallback
        val q = media.titles.firstOrNull { it.isNotBlank() } ?: return null
        val html = runCatching { http.getText("$base/catalogo?search=${ProviderHttpHelper.enc(q)}", "$base/") }.getOrNull() ?: return null
        val fallbackSlug = slug ?: Regex("""href=["']/media/([a-z0-9-]+)["'][^>]*>([\s\S]*?)</a>""", RegexOption.IGNORE_CASE)
            .findAll(html)
            .mapNotNull { m ->
                val sl = m.groupValues[1]
                val t = ProviderCryptoAndParsers.stripTags(m.groupValues[2]).ifBlank { sl.replace('-', ' ') }
                sl to media.titles.maxOf { ProviderCryptoAndParsers.titleSelectionScore(it, t) }
            }
            .maxByOrNull { it.second }
            ?.takeIf { it.second >= 0.35 }
            ?.first ?: return null
        val watchHtml = runCatching { http.getText("$base/media/$fallbackSlug/$ep", "$base/") }.getOrNull() ?: return null
        val hls = ProviderCryptoAndParsers.extractHlsUrls(watchHtml).firstOrNull() ?: return null
        return NativeProviderResult(
            servers = listOf(
                StreamServer(
                    id = "animeav1_$channel",
                    name = "AnimeAV1",
                    quality = "1080p",
                    audioType = audioLabel,
                    latencyMs = 115,
                    kind = "hls",
                    url = ProviderCryptoAndParsers.absoluteUrl(base, hls),
                    referer = "$base/",
                    extraHeaders = mapOf("Referer" to "$base/"),
                    providerId = "animeav1",
                    audioCode = channel
                )
            )
        )
    }

    // 24. Rift -> delegated to RiftClient (Firebase + Remote Config + gateway /library API)
    private suspend fun extractRift(media: ProviderResolveMedia, ep: Int, channel: String): NativeProviderResult? {
        return riftClient.extract(media, ep, channel)
    }

    // 25. AnimePahe -> animepahe.pw/si/ru mirrors + ID confirm + PaheParser variants + Kwik JS unpack + playlistKey = "kwik"
    private suspend fun extractAnimePahe(media: ProviderResolveMedia, ep: Int, channel: String): NativeProviderResult? {
        val bases = listOfNotNull(preferredPaheBase) + PAHE_MIRRORS.filterNot { it == preferredPaheBase }
        val cacheKey = "animepahe_${media.anilistId}"
        var base = preferredPaheBase ?: PAHE_MIRRORS.first()
        var session = slugCache[cacheKey]
        if (session.isNullOrBlank()) {
            val queries = media.titles.filter { it.isNotBlank() }.distinct().take(2)
            outer@ for (candBase in bases) {
                for (q in queries) {
                    val searchJson = runCatching {
                        JSONObject(http.getText("$candBase/api?m=search&l=8&q=${ProviderHttpHelper.enc(q)}", "$candBase/"))
                    }.getOrNull() ?: continue
                    preferredPaheBase = candBase
                    base = candBase
                    val data = searchJson.optJSONArray("data") ?: continue
                    val hits = buildList {
                        for (i in 0 until data.length()) {
                            val obj = data.optJSONObject(i) ?: continue
                            val sess = obj.optString("session").ifBlank { continue }
                            val title = obj.optString("title")
                            val sc = media.titles.maxOf { ProviderCryptoAndParsers.titleSelectionScore(it, title) }
                            add(sess to sc)
                        }
                    }.sortedByDescending { it.second }
                    val confirmed = hits.take(3).firstNotNullOfOrNull { (sess, _) ->
                        val pageHtml = runCatching { http.getText("$candBase/anime/$sess", "$candBase/") }.getOrNull().orEmpty()
                        val (pageAni, pageMal) = PaheParser.parseIds(pageHtml)
                        val match = (pageAni != null && pageAni == media.anilistId) ||
                            (pageMal != null && media.malId != null && pageMal == media.malId)
                        if (match) sess else null
                    } ?: hits.firstOrNull { it.second >= 0.45 }?.first
                    if (!confirmed.isNullOrBlank()) {
                        session = confirmed
                        slugCache[cacheKey] = session
                        break@outer
                    }
                }
            }
        }
        if (session.isNullOrBlank()) return null

        val firstRel = runCatching {
            JSONObject(http.getText("$base/api?m=release&id=$session&sort=episode_asc&page=1", "$base/anime/$session"))
        }.getOrNull() ?: return null
        val firstData = firstRel.optJSONArray("data") ?: return null
        val epOffset = PaheParser.resolveEpisodeOffset(firstData)
        var epSession = PaheParser.findEpisodeSession(firstData, ep, epOffset)
        if (epSession.isNullOrBlank()) {
            val perPage = firstRel.optInt("per_page", 30).coerceAtLeast(1)
            val lastPage = firstRel.optInt("last_page", 1).coerceAtLeast(1)
            val guessPage = (((ep - 1) / perPage) + 1).coerceIn(1, lastPage)
            val pagesToCheck = (listOf(guessPage) + (2..lastPage)).distinct().filterNot { it == 1 }.take(4)
            for (p in pagesToCheck) {
                val pJson = runCatching {
                    JSONObject(http.getText("$base/api?m=release&id=$session&sort=episode_asc&page=$p", "$base/anime/$session"))
                }.getOrNull() ?: continue
                epSession = pJson.optJSONArray("data")?.let { PaheParser.findEpisodeSession(it, ep, epOffset) }
                if (!epSession.isNullOrBlank()) break
            }
        }
        if (epSession.isNullOrBlank()) return null

        val playHtml = runCatching { http.getText("$base/play/$session/$epSession", "$base/anime/$session") }.getOrNull() ?: return null
        val variants = PaheParser.variants(playHtml)
        val chosenVariant = PaheParser.variantFor(variants, channel)
        val kwikEmbed = chosenVariant?.kwikUrl
            ?: PaheParser.kwikUrl(playHtml)
            ?: Regex("""(https?://[^"'\s]*kwik\.[^/]+/e/[A-Za-z0-9]+)""", RegexOption.IGNORE_CASE)
                .find(playHtml)?.groupValues?.get(1)
            ?: return null

        val kwikHtml = runCatching { http.getText(kwikEmbed, "$base/", desktopUa = true) }.getOrNull() ?: return null
        val unpacked = ProviderCryptoAndParsers.extractPackedJs(kwikHtml).orEmpty()
        val m3u8 = ProviderCryptoAndParsers.extractHlsUrls(unpacked).firstOrNull()
            ?: ProviderCryptoAndParsers.extractHlsUrls(kwikHtml).firstOrNull()
            ?: return null
        val kwikOrigin = ProviderHttpHelper.originFrom(kwikEmbed).ifBlank { "https://kwik.cx" }
        val audioLabel = if (channel == "dub") "Dub" else "Sub"
        val resLabel = chosenVariant?.resolution?.let { "${it}p" } ?: "1080p"
        return NativeProviderResult(
            servers = listOf(
                StreamServer(
                    id = "animepahe_$channel",
                    name = "AnimePahe",
                    quality = resLabel,
                    audioType = audioLabel,
                    latencyMs = 110,
                    kind = "hls",
                    url = m3u8,
                    referer = "$kwikOrigin/",
                    extraHeaders = mapOf("Referer" to "$kwikOrigin/", "Origin" to kwikOrigin),
                    providerId = "animepahe",
                    audioCode = channel,
                    playlistKey = "kwik"
                )
            )
        )
    }

    // 26. One Pace -> onepace.net/en/watch RSC -> pixeldrain.net/api/file/{id} (One Piece AniList ID 21)
    private suspend fun extractOnePace(media: ProviderResolveMedia, ep: Int): NativeProviderResult? {
        if (media.anilistId != 21) return null
        val rsc = runCatching {
            http.getText("https://onepace.net/en/watch", "https://onepace.net/", headers = mapOf("RSC" to "1"))
        }.getOrNull() ?: return null
        val fileIds = Regex("""pixeldrain\.net/(?:u|api/file)/([A-Za-z0-9]+)""").findAll(rsc)
            .map { it.groupValues[1] }
            .distinct()
            .toList()
        val chosen = fileIds.getOrNull((ep - 1).coerceAtLeast(0)) ?: return null
        return NativeProviderResult(
            servers = listOf(
                StreamServer(
                    id = "onepace_sub",
                    name = "One Pace",
                    quality = "1080p",
                    audioType = "Sub",
                    latencyMs = 125,
                    kind = "mp4",
                    url = "https://pixeldrain.net/api/file/$chosen",
                    referer = "",
                    providerId = "onepace",
                    audioCode = "sub"
                )
            )
        )
    }

    // Adult-Gated 18+ Providers (ONLY queried when user enables showAdultServers in Player Settings)
    private suspend fun extractHanime(media: ProviderResolveMedia, ep: Int): NativeProviderResult? {
        val origin = "https://hanime.tv"
        val q = media.titles.firstOrNull { it.isNotBlank() } ?: return null
        val body = JSONObject().apply {
            put("search_text", q)
            put("tags", JSONArray())
            put("page", 0)
            put("order_by", "views")
            put("ordering", "desc")
        }.toString()
        val resp = runCatching {
            http.postJson("https://guest.freeanimehentai.net/api/v11/search_hvs", body, referer = "$origin/")
        }.getOrNull() ?: return null
        if (!resp.isSuccessful) return null
        val hits = runCatching { JSONArray(JSONObject(resp.text()).optString("hits")) }.getOrNull() ?: return null
        val slug = (0 until hits.length()).mapNotNull { i ->
            val obj = hits.optJSONObject(i) ?: return@mapNotNull null
            val candidateSlug = obj.optString("slug").takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val candidateName = obj.optString("name").ifBlank { candidateSlug.replace('-', ' ') }
            val score = media.titles.maxOfOrNull {
                ProviderCryptoAndParsers.titleSelectionScore(it, candidateName)
            } ?: 0.0
            if (score >= 0.45) candidateSlug to score else null
        }.maxByOrNull { it.second }?.first ?: return null
        val watchHtml = runCatching { http.getText("$origin/videos/hentai/$slug", "$origin/") }.getOrNull() ?: return null
        val hls = ProviderCryptoAndParsers.extractHlsUrls(watchHtml).firstOrNull() ?: return null
        return NativeProviderResult(
            servers = listOf(
                StreamServer(
                    id = "hanime_sub",
                    name = "Hanime (18+)",
                    quality = "720p",
                    audioType = "Sub",
                    latencyMs = 140,
                    kind = "hls",
                    url = ProviderCryptoAndParsers.absoluteUrl(origin, hls),
                    referer = "$origin/",
                    extraHeaders = mapOf("Referer" to "$origin/"),
                    providerId = "hanime",
                    audioCode = "sub",
                    isAdult = true
                )
            )
        )
    }

    private suspend fun extractHentaiHaven(media: ProviderResolveMedia, ep: Int): NativeProviderResult? {
        val mirrors = listOf("https://hentaihaven.xxx", "https://hentaihaven.red", "https://hentaihaven.com")
        val directSlugs = media.titles.mapNotNull { title ->
            title.lowercase()
                .replace(Regex("[^a-z0-9]+"), "-")
                .trim('-')
                .takeIf { it.length >= 3 }
        }.distinct()
        val sitemapSlugs = mirrors.firstNotNullOfOrNull { mirror ->
            val xml = listOf("en-manga-sitemap-1.xml", "en-manga-sitemap-2.xml")
                .mapNotNull { path -> runCatching { http.getText("$mirror/$path", "$mirror/") }.getOrNull() }
                .joinToString("\n")
            val found = Regex("""/watch/([a-z0-9-]+)/?(?:\s|<)""").findAll(xml).map { it.groupValues[1] }.distinct().toList()
            found.takeIf { it.isNotEmpty() }
        }.orEmpty()
        val matchedFromSitemap = if (sitemapSlugs.isNotEmpty()) {
            sitemapSlugs
                .map { sl ->
                    val score = media.titles.maxOf { ProviderCryptoAndParsers.titleSelectionScore(it, sl.replace('-', ' ')) }
                    sl to score
                }
                .filter { it.second >= 0.58 }
                .sortedByDescending { it.second }
                .map { it.first }
        } else {
            emptyList()
        }
        val candidates = (matchedFromSitemap + directSlugs).distinct().take(4)
        val epPaths = listOf("episode-$ep", "episode-${ep.toString().padStart(2, '0')}", "ep-$ep").distinct()
        for (slug in candidates) {
            for (mirror in mirrors) {
                for (epPath in epPaths) {
                    val watchUrl = "$mirror/watch/$slug/$epPath/"
                    val watchHtml = runCatching { http.getText(watchUrl, "$mirror/") }.getOrNull() ?: continue
                    val streamUrl = ProviderCryptoAndParsers.extractHlsUrls(watchHtml).firstOrNull()
                        ?: Regex("""https?://[A-Za-z0-9.-]+/[A-Za-z0-9/_.,=?&%-]+\.m3u8(?:\?[^"'\s<>]*)?""")
                            .find(watchHtml.replace("\\/", "/"))?.value
                        ?: Regex("""(?:src|file)\s*[:=]\s*["'](https?://[^"']+\.mp4[^"']*)["']""", RegexOption.IGNORE_CASE)
                            .find(watchHtml.replace("\\/", "/"))?.groupValues?.getOrNull(1)
                    if (!streamUrl.isNullOrBlank()) {
                        val isMp4 = streamUrl.contains(".mp4", ignoreCase = true) && !streamUrl.contains(".m3u8", ignoreCase = true)
                        return NativeProviderResult(
                            servers = listOf(
                                StreamServer(
                                    id = "hentaihaven_sub",
                                    name = "HentaiHaven",
                                    quality = "720p",
                                    audioType = "Sub",
                                    latencyMs = 145,
                                    kind = if (isMp4) "mp4" else "hls",
                                    url = streamUrl,
                                    referer = "$mirror/",
                                    extraHeaders = mapOf("Referer" to "$mirror/"),
                                    providerId = "hentaihaven",
                                    audioCode = "sub",
                                    isAdult = true
                                )
                            )
                        )
                    }
                }
            }
        }
        return null
    }

    private suspend fun extractHStream(media: ProviderResolveMedia, ep: Int): NativeProviderResult? {
        val base = "https://hstream.moe"
        val now = System.currentTimeMillis()
        val sitemap = cachedHStreamSitemap?.takeIf { now < it.second }?.first ?: runCatching {
            http.getText("$base/sitemap.xml", "$base/").also {
                cachedHStreamSitemap = it to (now + 3L * 60L * 60L * 1_000L)
            }
        }.getOrNull()

        var epPath: String? = null
        if (!sitemap.isNullOrBlank()) {
            val entries = HSTREAM_SITEMAP_REGEX.findAll(sitemap).map { it.groupValues[1] }.toHashSet()
            val seriesSlugs = entries.filter { slug ->
                val trailing = HSTREAM_TRAILING_NUM_REGEX.matchEntire(slug)
                trailing == null || trailing.groupValues[1] !in entries
            }
            val bestSeries = seriesSlugs.maxByOrNull { sl ->
                media.titles.maxOf { ProviderCryptoAndParsers.titleSelectionScore(it, sl.replace('-', ' ')) }
            }
            val bestScore = bestSeries?.let { sl ->
                media.titles.maxOf { ProviderCryptoAndParsers.titleSelectionScore(it, sl.replace('-', ' ')) }
            } ?: 0.0
            if (bestSeries != null && bestScore >= 0.40) {
                val candidate = "$bestSeries-$ep"
                if (candidate in entries) epPath = "$base/hentai/$candidate"
            }
        }
        if (epPath.isNullOrBlank()) {
            val q = media.titles.firstOrNull { it.isNotBlank() } ?: return null
            val html = runCatching { http.getText("$base/search?search=${ProviderHttpHelper.enc(q)}", "$base/") }.getOrNull() ?: return null
            val href = Regex("""href=["'](https://hstream\.moe/hentai/[^"']+)["']""", RegexOption.IGNORE_CASE)
                .find(html)?.groupValues?.get(1) ?: return null
            epPath = href.replace(Regex("""-\d+$"""), "-$ep")
        }

        val epResp = runCatching { http.getBytes(epPath, "$base/") }.getOrNull() ?: return null
        if (!epResp.isSuccessful) return null
        val watchHtml = epResp.text()
        val eId = HSTREAM_EID_REGEX.find(watchHtml)?.groupValues?.get(1)
        val csrf = (HSTREAM_DATA_CSRF_REGEX.find(watchHtml) ?: HSTREAM_META_CSRF_REGEX.find(watchHtml))?.groupValues?.get(1)
        val cookie = epResp.setCookies.map { it.substringBefore(';').trim() }.filter { '=' in it }.joinToString("; ")
        if (!eId.isNullOrBlank() && !csrf.isNullOrBlank()) {
            val apiHeaders = buildMap {
                put("X-CSRF-TOKEN", csrf)
                put("X-Requested-With", "XMLHttpRequest")
                if (cookie.isNotBlank()) put("Cookie", cookie)
            }
            val apiResp = runCatching {
                http.postJson("$base/player/api", JSONObject().apply { put("episode_id", eId) }.toString(), epPath, apiHeaders)
            }.getOrNull()
            if (apiResp != null && apiResp.isSuccessful) {
                val root = runCatching { JSONObject(apiResp.text()) }.getOrNull()
                val streamPath = root?.optString("stream_url")?.trim('/')?.takeIf(String::isNotBlank)
                val domainsArr = root?.optJSONArray("stream_domains")
                val mirrors = buildList {
                    if (domainsArr != null) {
                        for (i in 0 until domainsArr.length()) {
                            domainsArr.optString(i).trimEnd('/').takeIf { it.startsWith("https://") }?.let { add(it) }
                        }
                    }
                }
                if (streamPath != null && mirrors.isNotEmpty()) {
                    fun fileUrl(idx: Int, name: String) = "${mirrors[idx % mirrors.size]}/$streamPath/$name"
                    val servers = listOf(
                        StreamServer(
                            id = "hstream_sub_dash",
                            name = "HStream 720p (DASH)",
                            quality = "720p",
                            audioType = "Sub",
                            latencyMs = 140,
                            kind = "dash",
                            url = fileUrl(0, "720/manifest.mpd"),
                            referer = "$base/",
                            extraHeaders = mapOf("Referer" to "$base/"),
                            providerId = "hstream",
                            audioCode = "sub",
                            isAdult = true
                        ),
                        StreamServer(
                            id = "hstream_sub_mp4",
                            name = "HStream 720p (MP4)",
                            quality = "720p",
                            audioType = "Sub",
                            latencyMs = 145,
                            kind = "mp4",
                            url = fileUrl(1, "x264.720p.mp4"),
                            referer = "$base/",
                            extraHeaders = mapOf("Referer" to "$base/"),
                            providerId = "hstream",
                            audioCode = "sub",
                            isAdult = true
                        )
                    )
                    val subs = mutableListOf(
                        SubtitleTrack(
                            language = "English",
                            code = "EN",
                            sampleCue = "",
                            url = fileUrl(0, "eng.vtt"),
                            providerId = "hstream",
                            referer = "$base/",
                            headers = mapOf("Referer" to "$base/")
                        )
                    )
                    root.optJSONObject("extra_subtitles")?.let { extraObj ->
                        val keys = extraObj.keys()
                        while (keys.hasNext()) {
                            val code = keys.next()
                            val label = extraObj.optString(code).takeIf(String::isNotBlank) ?: continue
                            subs += SubtitleTrack(
                                language = "$label (auto)",
                                code = code.uppercase(Locale.US),
                                sampleCue = "",
                                url = fileUrl(0, "autotrans/$code.ass"),
                                providerId = "hstream",
                                referer = "$base/",
                                headers = mapOf("Referer" to "$base/")
                            )
                        }
                    }
                    return NativeProviderResult(servers, subs.distinctBy { it.url })
                }
            }
        }

        val hls = ProviderCryptoAndParsers.extractHlsUrls(watchHtml).firstOrNull() ?: return null
        return NativeProviderResult(
            servers = listOf(
                StreamServer(
                    id = "hstream_sub",
                    name = "HStream (18+)",
                    quality = "1080p",
                    audioType = "Sub",
                    latencyMs = 150,
                    kind = "hls",
                    url = hls,
                    referer = "$base/",
                    extraHeaders = mapOf("Referer" to "$base/"),
                    providerId = "hstream",
                    audioCode = "sub",
                    isAdult = true
                )
            )
        )
    }

    private fun extractHtmlVttTracks(html: String, base: String, providerId: String = ""): List<SubtitleTrack> {
        return Regex("""<track[^>]+src=["']([^"']+\.(?:vtt|ass|srt)[^"']*)["'][^>]*>""", RegexOption.IGNORE_CASE)
            .findAll(html)
            .map { m ->
                val url = ProviderCryptoAndParsers.absoluteUrl(base, ProviderCryptoAndParsers.decodeEntities(m.groupValues[1]))
                    .replace(" ", "%20")
                val label = ProviderCryptoAndParsers.attr(m.value, "label").ifBlank { "English" }
                val lang = VttSubtitleParser.inferSubtitleCode(
                    label = label,
                    rawCode = ProviderCryptoAndParsers.attr(m.value, "srclang")
                )
                SubtitleTrack(
                    language = label,
                    code = lang,
                    sampleCue = "",
                    url = url,
                    providerId = providerId,
                    referer = "$base/"
                )
            }
            .distinctBy { it.url }
            .toList()
    }

    companion object {
        private val BABASTREAM_EMBED_REGEX = Regex("""babastream\.[^/]+/embed/""", RegexOption.IGNORE_CASE)
        private val PAHE_MIRRORS = listOf("https://animepahe.pw", "https://animepahe.si", "https://animepahe.ru")
        private val HSTREAM_SITEMAP_REGEX = Regex("""<loc>https://hstream\.moe/hentai/([a-z0-9-]+)/?</loc>""")
        private val HSTREAM_TRAILING_NUM_REGEX = Regex("""(.+)-(\d+)""")
        private val HSTREAM_EID_REGEX = Regex("""<input[^>]*\bid="e_id"[^>]*\bvalue="(\d+)"""")
        private val HSTREAM_DATA_CSRF_REGEX = Regex("""data-csrf="([^"]+)"""")
        private val HSTREAM_META_CSRF_REGEX = Regex("""<meta name="csrf-token" content="([^"]+)"""")
        private val ANIZONE_CARD_REGEX = Regex(
            """<a\b[^>]*href=["'](?:https://anizone\.to)?/anime/([a-z0-9-]+)(?:[/?#][^"']*)?["'][^>]*>([\s\S]*?)</a>""",
            RegexOption.IGNORE_CASE
        )
        private val ANIMEGG_CARD_REGEX = Regex(
            """<a\b([^>]*class=["'][^"']*\bmse\b[^"']*["'][^>]*)>([\s\S]*?)</a>""",
            RegexOption.IGNORE_CASE
        )
        private val ANIMEGG_STRONG_REGEX = Regex("""<strong[^>]*>([\s\S]*?)</strong>""", RegexOption.IGNORE_CASE)
        private val ANIMEGG_LI_REGEX = Regex("""<li\b[^>]*>([\s\S]*?)</li>""", RegexOption.IGNORE_CASE)
        private val ANIMEGG_EP_STRONG_REGEX = Regex("""<strong[^>]*>[\s\S]*?(\d+)\s*</strong>""", RegexOption.IGNORE_CASE)
        private val ANIMEGG_DETAIL_ANCHOR_REGEX = Regex(
            """<a\b[^>]*class=["'][^"']*anm_det_pop[^"']*["'][^>]*>""",
            RegexOption.IGNORE_CASE
        )
        private val ANINEKO_CARD_REGEX = Regex(
            """<a\b[^>]*href=["']/watch/([^/?#"']+)["'][^>]*>([\s\S]*?)</a>""",
            RegexOption.IGNORE_CASE
        )
        private val GOGO_MIRRORS = listOf(
            "https://anitaku.bz",
            "https://anitaku.pe",
            "https://gogoanime3.co",
            "https://gogoanimes.fi"
        )
        private val GOGO_SEARCH_CARD_REGEX = Regex(
            """<p\b[^>]*class=["'][^"']*\bname\b[^"']*["'][^>]*>\s*<a\b([^>]+)>([\s\S]*?)</a>""",
            setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
        )
        private val GOGO_MULTI_LINK_REGEX = Regex(
            """<a\b([^>]*data-video=["'][^"']+["'][^>]*)>([\s\S]*?)</a>""",
            setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
        )
    }
}
