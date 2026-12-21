package com.example.data.remote.providers

import android.content.Context
import com.example.data.model.StreamServer
import com.example.data.model.SubtitleTrack
import com.example.data.player.VttSubtitleParser
import org.json.JSONArray
import org.json.JSONObject
import java.net.URI
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlin.random.Random

internal object XfdmParser {
    data class Episode(val number: Int, val channel: Int, val watchPath: String)
    data class BangumiInfo(val id: Int?, val searchNames: List<String>)
    data class ShippedSources(val base: String, val episodes: Map<Int, String>) {
        fun urlFor(ep: Int): String? = episodes[ep]?.takeIf { it.isNotBlank() }?.let { base + it }
    }

    private val CARD_START = Regex(
        """<div\b[^>]*\bclass\s*=\s*['"][^'"]*\bpublic-list-box\b[^'"]*\bsearch-box\b""",
        RegexOption.IGNORE_CASE
    )
    private val COVER_ID = Regex(
        """/pic/cover/[^"'\s)]*?/(\d+)_[^"'\s)]*\.(?:jpg|jpeg|png|webp)""",
        RegexOption.IGNORE_CASE
    )
    private val SUBJECT_HREF = Regex("""href\s*=\s*['"](/bangumi/\d+\.html)['"]""", RegexOption.IGNORE_CASE)
    private val WATCH_ANCHOR = Regex(
        """<a\b[^>]*\bhref\s*=\s*['"](/watch/\d+/(\d+)/\d+\.html)['"][^>]*>([\s\S]*?)</a>""",
        RegexOption.IGNORE_CASE
    )
    private val EPISODE_NUM = Regex("""第\s*0*(\d+)\s*[话話集]""")
    private val PLAYER_CONFIG = Regex("""player_\w+\s*=\s*(\{[\s\S]*?\})\s*[;<]""", RegexOption.IGNORE_CASE)
    private val PLAYER_URL = Regex("""["']url["']\s*:\s*"((?:[^"\\]|\\.)*)"""")

    fun parseBangumi(indexJson: JSONObject?): BangumiInfo? {
        val b = indexJson?.optJSONObject("bangumi") ?: return null
        val id = b.optInt("id", -1).takeIf { it > 0 }
        val namesArr = b.optJSONArray("search_names")
        val names = mutableListOf<String>()
        if (namesArr != null) {
            for (i in 0 until namesArr.length()) {
                namesArr.optString(i).trim().takeIf { it.isNotBlank() }?.let { names += it }
            }
        }
        b.optString("name_cn").trim().takeIf { it.isNotBlank() }?.let { if (it !in names) names += it }
        b.optString("name").trim().takeIf { it.isNotBlank() }?.let { if (it !in names) names += it }
        return if (id == null && names.isEmpty()) null else BangumiInfo(id, names.distinct())
    }

    fun parseLili(liliJson: JSONObject?): ShippedSources? {
        val base = liliJson?.optString("base").orEmpty()
        val epsObj = liliJson?.optJSONObject("episodes") ?: return null
        val map = LinkedHashMap<Int, String>()
        val keys = epsObj.keys()
        while (keys.hasNext()) {
            val k = keys.next()
            val num = k.toIntOrNull() ?: continue
            val path = epsObj.optString(k).trim()
            if (path.isNotBlank()) map[num] = path
        }
        return if (map.isEmpty()) null else ShippedSources(base, map)
    }

    fun subjectPathForBangumiId(root: JSONObject?, bangumiId: Int): String? {
        val needle = bangumiId.toString()
        val rows = root?.optJSONArray("list") ?: return null
        for (i in 0 until rows.length()) {
            val row = rows.optJSONObject(i) ?: continue
            val pic = row.optString("pic")
            if (COVER_ID.find(pic)?.groupValues?.get(1) == needle) {
                val id = row.optInt("id", -1).takeIf { it > 0 } ?: continue
                return "/bangumi/$id.html"
            }
        }
        return null
    }

    fun subjectPathInSearchPage(html: String, bangumiId: Int): String? {
        val needle = bangumiId.toString()
        val starts = CARD_START.findAll(html).map { it.range.first }.toList()
        for (idx in starts.indices) {
            val card = html.substring(starts[idx], starts.getOrNull(idx + 1) ?: html.length)
            if (COVER_ID.find(card)?.groupValues?.get(1) != needle) continue
            SUBJECT_HREF.find(card)?.groupValues?.get(1)?.let { return it }
        }
        return null
    }

    fun parseEpisodes(html: String): List<Episode> = WATCH_ANCHOR.findAll(html).mapNotNull { m ->
        val path = m.groupValues[1]
        val channel = m.groupValues[2].toIntOrNull() ?: 0
        val label = ProviderCryptoAndParsers.stripTags(m.groupValues[3])
        val number = EPISODE_NUM.find(label)?.groupValues?.get(1)?.toIntOrNull() ?: return@mapNotNull null
        Episode(number = number, channel = channel, watchPath = path)
    }.distinctBy { it.channel to it.number }
        .sortedWith(compareBy({ it.number }, { it.channel }))
        .toList()

    fun videoUrl(html: String): String? {
        val config = PLAYER_CONFIG.find(html)?.groupValues?.get(1) ?: return null
        val raw = PLAYER_URL.find(config)?.groupValues?.get(1) ?: return null
        return raw.replace("\\/", "/").replace("\\\\", "\\").trim().takeIf { it.startsWith("http") }
    }
}

internal class XfdmClient(private val http: ProviderHttpHelper) {
    private val bangumiCache = ConcurrentHashMap<Int, XfdmParser.BangumiInfo>()
    private val liliCache = ConcurrentHashMap<Int, XfdmParser.ShippedSources>()
    private val episodeCache = ConcurrentHashMap<Int, List<XfdmParser.Episode>>()
    private val subjectPathCache = ConcurrentHashMap<Int, String>()

    suspend fun extract(media: ProviderResolveMedia, ep: Int): NativeProviderResult? {
        if (media.anilistId > 0) {
            val shipped = loadShipped(media.anilistId)
            val shippedUrl = shipped?.urlFor(ep)
            if (!shippedUrl.isNullOrBlank()) {
                return buildResult(listOf(shippedUrl))
            }
        }

        val bangumi = if (media.anilistId > 0) loadBangumi(media.anilistId) else null
        val subjectId = bangumi?.id ?: return null
        val episodes = episodeCache[media.anilistId] ?: buildEpisodes(media.anilistId, subjectId, bangumi.searchNames)
            ?.also { episodeCache[media.anilistId] = it } ?: return null

        val channels = episodes.filter { it.number == ep }
        if (channels.isEmpty()) return null

        val urls = mutableListOf<String>()
        for (channel in channels.take(2)) {
            val html = runCatching {
                http.getText("$BASE${channel.watchPath}", referer = "$BASE/", userAgent = UA)
            }.getOrNull() ?: continue
            val url = XfdmParser.videoUrl(html) ?: continue
            urls += url
            val host = runCatching { URI(url).host.orEmpty().lowercase(Locale.US) }.getOrDefault("")
            if (host !in SLOW_HOSTS) break
        }
        val ordered = urls.sortedBy { u ->
            val host = runCatching { URI(u).host.orEmpty().lowercase(Locale.US) }.getOrDefault("")
            if (host in SLOW_HOSTS) 1 else 0
        }
        return if (ordered.isNotEmpty()) buildResult(ordered) else null
    }

    private fun buildResult(urls: List<String>): NativeProviderResult = NativeProviderResult(
        servers = urls.mapIndexed { idx, url ->
            StreamServer(
                id = if (idx == 0) "xfdm_sub" else "xfdm_sub_$idx",
                name = if (idx == 0) "XFDM" else "XFDM Mirror ${idx + 1}",
                quality = "1080p",
                audioType = "Sub",
                latencyMs = 110 + idx * 10,
                kind = if (url.contains(".m3u8", true)) "hls" else "mp4",
                url = url,
                referer = "",
                extraHeaders = emptyMap(),
                providerId = "xfdm",
                audioCode = "sub"
            )
        }
    )

    private suspend fun loadShipped(anilistId: Int): XfdmParser.ShippedSources? {
        liliCache[anilistId]?.let { return it }
        val bucket = anilistId / 1000
        val resp = runCatching {
            http.getBytes("$KONOHA_BASE/anime/$bucket/$anilistId/lili.json")
        }.getOrNull() ?: return null
        if (!resp.isSuccessful) return null
        val parsed = runCatching { XfdmParser.parseLili(JSONObject(resp.text())) }.getOrNull() ?: return null
        liliCache[anilistId] = parsed
        return parsed
    }

    private suspend fun loadBangumi(anilistId: Int): XfdmParser.BangumiInfo? {
        bangumiCache[anilistId]?.let { return it }
        val bucket = anilistId / 1000
        val resp = runCatching {
            http.getBytes("$KONOHA_BASE/anime/$bucket/$anilistId/index.json")
        }.getOrNull() ?: return null
        if (!resp.isSuccessful) return null
        val parsed = runCatching { XfdmParser.parseBangumi(JSONObject(resp.text())) }.getOrNull() ?: return null
        bangumiCache[anilistId] = parsed
        return parsed
    }

    private suspend fun buildEpisodes(
        anilistId: Int,
        subjectId: Int,
        searchNames: List<String>
    ): List<XfdmParser.Episode>? {
        subjectPathCache[anilistId]?.let { known ->
            val eps = runCatching {
                XfdmParser.parseEpisodes(http.getText("$BASE$known", referer = "$BASE/", userAgent = UA))
            }.getOrDefault(emptyList())
            if (eps.isNotEmpty()) return eps
            subjectPathCache.remove(anilistId)
        }
        for (query in searchNames.filter { it.isNotBlank() }.take(3)) {
            val suggestPath = runCatching {
                val json = JSONObject(
                    http.getText(
                        "$BASE/index.php/ajax/suggest?mid=1&wd=${ProviderHttpHelper.enc(query)}&limit=50",
                        referer = "$BASE/",
                        userAgent = UA
                    )
                )
                XfdmParser.subjectPathForBangumiId(json, subjectId)
            }.getOrNull()
            val path = suggestPath ?: runCatching {
                val html = http.getText(
                    "$BASE/search.html?wd=${ProviderHttpHelper.enc(query)}",
                    referer = "$BASE/",
                    userAgent = UA
                )
                XfdmParser.subjectPathInSearchPage(html, subjectId)
            }.getOrNull()
            if (!path.isNullOrBlank()) {
                val eps = runCatching {
                    XfdmParser.parseEpisodes(http.getText("$BASE$path", referer = "$BASE/", userAgent = UA))
                }.getOrDefault(emptyList())
                if (eps.isNotEmpty()) {
                    subjectPathCache[anilistId] = path
                    return eps
                }
            }
        }
        return null
    }

    private companion object {
        const val KONOHA_BASE = "https://cdn.jsdelivr.net/gh/anilifecommunity/media-index@main/data"
        const val BASE = "https://dm1.xfdm.pro"
        val SLOW_HOSTS = setOf("apn.moedot.net")
        const val UA =
            "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/137.0.0.0 Mobile Safari/537.36"
    }
}

internal object RiftParser {
    const val INSTALLATIONS = "https://firebaseinstallations.googleapis.com/v1/projects/anime-rift-4142e/installations"
    const val REMOTE_CONFIG = "https://firebaseremoteconfig.googleapis.com/v1/projects/536921039715/namespaces/firebase:fetch"
    const val GATEWAY_ENTRY = "anime_rift_android_gateway_base_url_v4"
    const val ANDROID_PACKAGE = "com.riftapps.animerift"
    const val ANDROID_CERT = "AF40CE82A52AA4107F311D8B9727D01C8D02250B"
    const val INSTALL_SOURCE = "IS_INSTALLED_FROM_PLAY_PACKAGE_INSTALLER"
    const val FIREBASE_APP_ID = "1:536921039715:android:78825c96b74de921b8e956"
    const val FIREBASE_CLIENT = "H4sIAAAAAAAA_6tWykhNLCpJSk0sKVayio7VUSpLLSrOzM9TslIyUqoFAFyivEQfAAAA"
    const val APP_BUILD = "68"
    const val DART_USER_AGENT = "Dart/3.10 (dart:io)"
    const val DEFAULT_BUILD_ID = "AP2A.240805.015"
    const val APP_VERSION = "99.0.0"
    const val GATEWAY_FALLBACK = "https://gateway.embrassme.top/api/v4"

    private val ANILIST_ID = Regex(
        "anilistcdn/media/anime/(?:cover|banner)/[^/]+/(?:bx|b|nx|n)?(\\d+)(?:-[^/]*)?\\.(?:jpg|png|webp)",
        RegexOption.IGNORE_CASE
    )
    private val QUALITY = Regex("""(\d{3,4})""")
    private val TOKEN_ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789"
    private val DEVICE_PROFILES = listOf(
        Triple("google", "Google", "Pixel 8 Pro"),
        Triple("google", "Google", "Pixel 7"),
        Triple("samsung", "samsung", "Galaxy S23"),
        Triple("xiaomi", "Xiaomi", "Xiaomi 13")
    )

    data class Session(
        val fid: String,
        val firebaseToken: String,
        val gateway: String,
        val deviceId: String,
        val buildId: String
    ) {
        fun usable(): Boolean = fid.isNotBlank() && gateway.isNotBlank() && deviceId.isNotBlank()
    }

    data class RiftCandidate(
        val id: String,
        val title: String,
        val alternativeTitle: String?,
        val year: Int?,
        val anilistId: Int?
    ) {
        val names: List<String> get() = listOfNotNull(title, alternativeTitle)
    }

    data class RiftEpisode(val id: String, val number: Int, val intro: Pair<Int, Int>?, val outro: Pair<Int, Int>?)
    data class RiftHost(
        val id: String,
        val provider: String,
        val server: String,
        val audio: String,
        val qualities: List<String>,
        val rank: Int
    )

    data class RiftLink(val url: String?, val headers: Map<String, String>, val tracks: List<SubtitleTrack>)

    fun searchItems(root: JSONObject?): List<RiftCandidate> {
        val arr = root?.optJSONArray("items") ?: return emptyList()
        return (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            val id = o.optString("_id").trim().takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val ani = listOf("medium_picture", "large_picture", "thumbnail_picture").firstNotNullOfOrNull { f ->
                ANILIST_ID.find(o.optString(f))?.groupValues?.get(1)?.toIntOrNull()
            }
            RiftCandidate(
                id = id,
                title = o.optString("title"),
                alternativeTitle = o.optString("alternative_title").takeIf { it.isNotBlank() },
                year = if (o.has("release_year") && !o.isNull("release_year")) o.optInt("release_year") else null,
                anilistId = ani
            )
        }
    }

    fun best(candidates: List<RiftCandidate>, titles: List<String>, year: Int?, anilistId: Int): RiftCandidate? {
        if (anilistId > 0) candidates.firstOrNull { it.anilistId == anilistId }?.let { return it }
        return candidates.maxByOrNull { cand ->
            var sc = titles.maxOfOrNull { q ->
                cand.names.maxOfOrNull { ProviderCryptoAndParsers.titleSelectionScore(q, it) } ?: 0.0
            } ?: 0.0
            if (year != null && cand.year != null) {
                sc *= if (cand.year == year) 1.15 else 0.55
            }
            if (anilistId > 0 && cand.anilistId != null && cand.anilistId != anilistId) sc *= 0.4
            sc.coerceAtMost(1.0)
        }?.takeIf { cand ->
            var sc = titles.maxOfOrNull { q ->
                cand.names.maxOfOrNull { ProviderCryptoAndParsers.titleSelectionScore(q, it) } ?: 0.0
            } ?: 0.0
            if (year != null && cand.year != null) {
                sc *= if (cand.year == year) 1.15 else 0.55
            }
            sc >= 0.55
        }
    }

    fun episodes(root: JSONObject?): List<RiftEpisode> {
        val arr = root?.optJSONArray("items") ?: return emptyList()
        return (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            val id = o.optString("_id").trim().takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val num = o.optInt("episode_number", -1).takeIf { it > 0 } ?: return@mapNotNull null
            fun win(name: String): Pair<Int, Int>? {
                val w = o.optJSONObject(name) ?: return null
                val s = w.optDouble("start", -1.0).toInt()
                val e = w.optDouble("end", -1.0).toInt()
                return if (s >= 0 && e > s) s to e else null
            }
            RiftEpisode(id, num, win("intro"), win("outro"))
        }.sortedBy { it.number }
    }

    fun hosts(root: JSONObject?, wanted: String): List<RiftHost> {
        val priorities = mutableMapOf<String, Int>()
        val cfgArr = root?.optJSONArray("configs")
        if (cfgArr != null) {
            for (i in 0 until cfgArr.length()) {
                val c = cfgArr.optJSONObject(i) ?: continue
                val key = c.optString("server_key").trim()
                if (key.isNotBlank() && c.has("priority")) priorities[key] = c.optInt("priority", 50)
            }
        }
        val arr = root?.optJSONArray("items") ?: return emptyList()
        return (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            val id = o.optString("_id").trim().takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val audio = o.optString("sub_title")
            val match = audio.startsWith(wanted) || (wanted == "ar_sub" && audio.isBlank())
            if (!match) return@mapNotNull null
            val provider = o.optString("provider")
            val qArr = o.optJSONArray("qualities")
            val qualities = if (qArr != null) {
                (0 until qArr.length()).mapNotNull { qIdx -> qArr.optString(qIdx).takeIf { it.isNotBlank() } }
            } else {
                emptyList()
            }
            RiftHost(id, provider, o.optString("server_name"), audio, qualities, priorities[provider] ?: 50)
        }.sortedWith(
            compareBy<RiftHost> { if (it.provider == "streamtape") 1 else 0 }
                .thenBy { it.rank }
                .thenBy { if (it.audio.isBlank()) 1 else 0 }
                .thenByDescending { h -> h.qualities.maxOfOrNull { qualityHeight(it) ?: 0 } ?: 0 }
        )
    }

    fun qualityOrder(qualities: List<String>): List<String> =
        if (qualities.isEmpty()) listOf("720P") else qualities.distinct().sortedByDescending { qualityHeight(it) ?: 0 }

    fun qualityHeight(quality: String): Int? = QUALITY.find(quality)?.groupValues?.get(1)?.toIntOrNull()

    fun link(root: JSONObject?): RiftLink {
        if (root == null) return RiftLink(null, emptyMap(), emptyList())
        val tracks = mutableListOf<SubtitleTrack>()
        val tArr = root.optJSONArray("tracks")
        if (tArr != null) {
            for (i in 0 until tArr.length()) {
                val t = tArr.optJSONObject(i) ?: continue
                val url = t.optString("file").ifBlank { t.optString("url") }.trim()
                if (!url.startsWith("http", ignoreCase = true)) continue
                val label = t.optString("label").ifBlank { t.optString("language") }.ifBlank { "Arabic" }
                tracks += SubtitleTrack(
                    language = label,
                    code = VttSubtitleParser.inferSubtitleCode(label),
                    sampleCue = "",
                    url = url.replace(" ", "%20"),
                    providerId = "rift"
                )
            }
        }
        val headers = mutableMapOf<String, String>()
        root.optJSONObject("http_headers")?.let { hObj ->
            val keys = hObj.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                val v = hObj.optString(k)
                if (v.isNotBlank()) headers[k] = v
            }
        }
        val url = if (root.optBoolean("url_response", false)) root.optString("videoUrl").trim() else null
        return RiftLink(url?.takeIf { it.startsWith("http", true) }, headers, tracks.distinctBy { it.url })
    }

    fun syntheticDevice(): Pair<String, String> {
        val (brand, manufacturer, model) = DEVICE_PROFILES.random()
        val buildId = "AP2A.240805.${Random.nextInt(100000, 999999)}.015"
        val tag = UUID.randomUUID().toString().take(8)
        val info = JSONObject().apply {
            put("model", model); put("brand", brand); put("manufacturer", manufacturer)
            put("device", brand); put("hardware", "qcom"); put("product", brand)
            put("androidVersion", "14"); put("sdkInt", 34); put("securityPatch", "2025-01-01")
            put("isPhysicalDevice", true); put("supportedAbis", JSONArray(listOf("arm64-v8a")))
            put("tags", "release-keys"); put("type", "user"); put("buildId", buildId)
            put("host", "build-server-$tag")
            put("fingerprint", "$brand/$model/$brand:14/$buildId/V.1e9a_$tag:user/release-keys")
        }
        return buildId to info.toString()
    }

    fun fcmToken(): String = "APA91b" + (1..80).map { TOKEN_ALPHABET.random() }.joinToString("")

    fun deviceTimezone(): String {
        val now = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US).format(Date())
        return "$now.${Random.nextInt(0, 999999).toString().padStart(6, '0')}"
    }
}

internal class RiftClient(private val http: ProviderHttpHelper) {
    private val titleIds = ConcurrentHashMap<Int, String>()
    private val prefs by lazy {
        FlixcloudResolver.getAppContext()?.getSharedPreferences("rift_session", Context.MODE_PRIVATE)
    }
    @Volatile
    private var session: RiftParser.Session? = null

    private fun configuredFirebaseApiKey(): String = runCatching {
        com.example.BuildConfig::class.java.getField("RIFT_FIREBASE_API_KEY").get(null) as? String
    }.getOrNull()?.trim().orEmpty()

    suspend fun extract(media: ProviderResolveMedia, ep: Int, channel: String): NativeProviderResult? {
        val apiKey = configuredFirebaseApiKey()
        if (apiKey.isBlank()) return null

        val titleId = resolveTitleId(media, apiKey) ?: return null
        val epJson = apiGet("/library/episodes/$titleId?sort_by_latest=1&with_arcs=true&with_favorites=true", apiKey)
            ?: return null
        val row = RiftParser.episodes(epJson).firstOrNull { it.number == ep } ?: return null
        val hostsJson = apiPost(
            "/library/episode/sources",
            JSONObject().apply { put("animeId", titleId); put("episodeId", row.id); put("episode_number", row.number) },
            apiKey
        ) ?: return null

        val wanted = if (channel == "dub") "ar_dub" else "ar_sub"
        val hosts = RiftParser.hosts(hostsJson, wanted).filterNot { it.provider == "streamtape" }
        val servers = mutableListOf<StreamServer>()
        val subs = mutableListOf<SubtitleTrack>()
        val audioLabel = if (channel == "dub") "Dub" else "Sub"
        var servedBy: String? = null
        for (host in hosts) {
            if (servers.size >= 6) break
            if (servedBy != null && host.provider != servedBy) break
            val canPlay = apiPost(
                "/library/episode/source/can_play",
                JSONObject().apply {
                    put("episodeId", row.id); put("hostId", host.id)
                    put("is_download", false); put("event_name", "play_episode_unlocked")
                },
                apiKey
            ) ?: continue
            val sessionId = canPlay.optString("sessionId").trim().takeIf { it.isNotBlank() } ?: continue
            for (q in RiftParser.qualityOrder(host.qualities)) {
                if (servers.size >= 6) break
                val linkJson = apiPost(
                    "/library/episode/source/direct_link",
                    JSONObject().apply {
                        put("id", host.id); put("quality", q)
                        put("with_internal_player", "1"); put("sessionId", sessionId)
                    },
                    apiKey
                ) ?: continue
                val link = RiftParser.link(linkJson)
                val u = link.url ?: continue
                val height = RiftParser.qualityHeight(q)
                servers += StreamServer(
                    id = "rift_${channel}_${servers.size}",
                    name = "Rift (${host.server.ifBlank { host.provider }})",
                    quality = height?.let { "${it}p" } ?: q,
                    audioType = audioLabel,
                    latencyMs = 115 + servers.size * 5,
                    kind = if (u.contains(".m3u8", true)) "hls" else "mp4",
                    url = u,
                    referer = "",
                    extraHeaders = link.headers,
                    providerId = "rift",
                    audioCode = channel
                )
                servedBy = host.provider
                subs += link.tracks
            }
        }
        if (servers.isEmpty()) return null
        return NativeProviderResult(
            servers = servers.distinctBy { it.url },
            subtitles = subs.distinctBy { it.url },
            introRange = row.intro,
            outroRange = row.outro
        )
    }

    private suspend fun resolveTitleId(media: ProviderResolveMedia, apiKey: String): String? {
        titleIds[media.anilistId]?.let { return it }
        val titles = media.titles.map { it.trim() }.filter { it.isNotBlank() }.distinct()
        if (titles.isEmpty()) return null
        val candidates = mutableListOf<RiftParser.RiftCandidate>()
        for (q in titles.take(3)) {
            val root = apiPost(
                "/library/search?page=0&sort_by=release_year&sort_direction=1&text_direction=jp",
                JSONObject().apply { put("query", q) },
                apiKey
            ) ?: continue
            candidates += RiftParser.searchItems(root)
            RiftParser.best(candidates, titles, media.year, media.anilistId)?.let {
                titleIds[media.anilistId] = it.id
                return it.id
            }
        }
        val chosen = RiftParser.best(candidates.distinctBy { it.id }, titles, media.year, media.anilistId)
            ?: return null
        titleIds[media.anilistId] = chosen.id
        return chosen.id
    }

    private suspend fun ensureSession(apiKey: String): RiftParser.Session? {
        session?.let { return it }
        val stored = prefs?.let { p ->
            RiftParser.Session(
                fid = p.getString("fid", null).orEmpty(),
                firebaseToken = p.getString("firebaseToken", null).orEmpty(),
                gateway = p.getString("gateway", null).orEmpty(),
                deviceId = p.getString("deviceId", null).orEmpty(),
                buildId = p.getString("buildId", null).orEmpty()
            )
        }
        if (stored != null && stored.usable()) {
            session = stored
            return stored
        }
        val inst = runCatching {
            http.postJson(
                url = RiftParser.INSTALLATIONS,
                jsonBody = JSONObject().apply {
                    put("fid", ""); put("appId", RiftParser.FIREBASE_APP_ID)
                    put("authVersion", "FIS_v2"); put("sdkVersion", "a:19.1.0")
                }.toString(),
                headers = mapOf(
                    "X-Android-Package" to RiftParser.ANDROID_PACKAGE,
                    "X-Android-Cert" to RiftParser.ANDROID_CERT,
                    "x-goog-api-key" to apiKey,
                    "x-firebase-client" to RiftParser.FIREBASE_CLIENT
                ),
                userAgent = FIREBASE_UA
            )
        }.getOrNull() ?: return null
        val instJson = runCatching { JSONObject(inst.text()) }.getOrNull() ?: return null
        val fid = instJson.optString("fid").trim()
        val token = instJson.optJSONObject("authToken")?.optString("token").orEmpty().trim()
        if (fid.isBlank() || token.isBlank()) return null

        val rc = runCatching {
            http.postJson(
                url = RiftParser.REMOTE_CONFIG,
                jsonBody = JSONObject().apply {
                    put("appVersion", RiftParser.APP_VERSION)
                    put("appInstanceIdToken", token)
                    put("appBuild", RiftParser.APP_BUILD)
                    put("appInstanceId", fid)
                    put("analyticsUserProperties", JSONObject())
                    put("appId", RiftParser.FIREBASE_APP_ID)
                    put("platformVersion", "34")
                    put("sdkVersion", "23.0.1")
                    put("packageName", RiftParser.ANDROID_PACKAGE)
                }.toString(),
                headers = mapOf(
                    "X-Goog-Api-Key" to apiKey,
                    "X-Android-Package" to RiftParser.ANDROID_PACKAGE,
                    "X-Android-Cert" to RiftParser.ANDROID_CERT,
                    "X-Goog-Firebase-Installations-Auth" to token
                ),
                userAgent = FIREBASE_UA
            )
        }.getOrNull()
        val gateway = runCatching {
            JSONObject(rc?.text().orEmpty()).optJSONObject("entries")
                ?.optString(RiftParser.GATEWAY_ENTRY)?.replace("\"", "")?.trim()
        }.getOrNull()?.takeIf { !it.isNullOrBlank() } ?: RiftParser.GATEWAY_FALLBACK

        val (buildId, deviceInfo) = RiftParser.syntheticDevice()
        val deviceId = "$fid:${RiftParser.fcmToken()}"
        val regBody = JSONObject().apply {
            put("deviceId", deviceId)
            put("current_app_version", RiftParser.APP_VERSION)
            put("device_os", "android")
            put("device_environment", "production")
            put("device_info", deviceInfo)
            put("install_source", RiftParser.INSTALL_SOURCE)
            put("deviceOsId", buildId)
            put("firebaseInstallationId", fid)
            put("apn_token", JSONObject.NULL)
            put("install_mode", 2)
        }.toString()
        val regResp = runCatching {
            http.postJson(
                url = "$gateway/auth/register/device",
                jsonBody = regBody,
                headers = gatewayHeaders(fid, deviceId, buildId),
                userAgent = RiftParser.DART_USER_AGENT
            )
        }.getOrNull() ?: return null
        val regJson = runCatching { JSONObject(regResp.text()) }.getOrNull() ?: return null
        if (regJson.optString("errorCode").isNotBlank() || regJson.optString("sessionKey").isBlank()) return null

        val built = RiftParser.Session(fid, token, gateway, deviceId, buildId)
        prefs?.edit()?.apply {
            putString("fid", built.fid); putString("firebaseToken", built.firebaseToken)
            putString("gateway", built.gateway); putString("deviceId", built.deviceId)
            putString("buildId", built.buildId)
        }?.apply()
        session = built
        return built
    }

    private suspend fun apiGet(path: String, apiKey: String): JSONObject? {
        val sess = ensureSession(apiKey) ?: return null
        val resp = runCatching {
            http.getBytes("${sess.gateway}$path", headers = gatewayHeaders(sess.fid, sess.deviceId, sess.buildId), userAgent = RiftParser.DART_USER_AGENT)
        }.getOrNull() ?: return null
        val obj = runCatching { JSONObject(resp.text()) }.getOrNull() ?: return null
        return obj.takeIf { resp.isSuccessful && it.optString("errorCode").isBlank() }
    }

    private suspend fun apiPost(path: String, body: JSONObject, apiKey: String): JSONObject? {
        val sess = ensureSession(apiKey) ?: return null
        val resp = runCatching {
            http.postJson("${sess.gateway}$path", body.toString(), headers = gatewayHeaders(sess.fid, sess.deviceId, sess.buildId), userAgent = RiftParser.DART_USER_AGENT)
        }.getOrNull() ?: return null
        val obj = runCatching { JSONObject(resp.text()) }.getOrNull() ?: return null
        return obj.takeIf { resp.isSuccessful && it.optString("errorCode").isBlank() }
    }

    private fun gatewayHeaders(fid: String, deviceId: String, buildId: String): Map<String, String> = mapOf(
        "x-device-os-id" to buildId.ifBlank { RiftParser.DEFAULT_BUILD_ID },
        "x-device-release-version" to RiftParser.APP_VERSION,
        "x-firebase-app-check" to "null",
        "authorization" to "Bearer null",
        "x-installation-source" to RiftParser.INSTALL_SOURCE,
        "accept" to "application/json",
        "x-firebase-id" to fid,
        "x-device-id" to deviceId,
        "x-device-timezone" to RiftParser.deviceTimezone(),
        "x-device-language" to "ar",
        "x-platform" to "Mobile",
        "x-os" to "android"
    )

    private companion object {
        const val FIREBASE_UA = "Dalvik/2.1.0 (Linux; U; Android 14; Pixel 8 Pro Build/AP2A.240805.015)"
    }
}
