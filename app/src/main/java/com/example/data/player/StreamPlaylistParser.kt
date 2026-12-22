package com.example.data.player

import com.example.data.model.DetectedAudioOption
import com.example.data.model.DetectedQualityOption
import com.example.data.model.DetectedSubtitleOption
import com.example.data.model.StreamDownloadOptions
import com.example.data.model.StreamServer
import com.example.data.model.SubtitleTrack
import com.example.data.remote.network.MegaPlayCdnHealth
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request

data class ParsedHlsMaster(
    val isMaster: Boolean,
    val variants: List<DetectedQualityOption>,
    val audioTracks: List<DetectedAudioOption>,
    val subtitleTracks: List<DetectedSubtitleOption>
)

object StreamPlaylistParser {

    private val attrRegex = Regex("""([A-Z0-9-]+)=("([^"]*)"|[^,\s]+)""")

    fun parseHlsMaster(masterUrl: String, content: String): ParsedHlsMaster {
        val lines = content.replace("\r\n", "\n").lines()
        val variants = mutableListOf<DetectedQualityOption>()
        val audioTracks = mutableListOf<DetectedAudioOption>()
        val subtitleTracks = mutableListOf<DetectedSubtitleOption>()

        var isMaster = false
        var i = 0
        while (i < lines.size) {
            val line = lines[i].trim()
            if (line.startsWith("#EXT-X-MEDIA:")) {
                isMaster = true
                val attrs = parseAttributes(line.removePrefix("#EXT-X-MEDIA:"))
                val type = attrs["TYPE"].orEmpty().uppercase()
                val name = attrs["NAME"].orEmpty().ifBlank { attrs["LANGUAGE"].orEmpty().uppercase() }
                val lang = attrs["LANGUAGE"].orEmpty().ifBlank { "und" }
                val groupId = attrs["GROUP-ID"].orEmpty()
                val uri = resolveUrl(masterUrl, attrs["URI"].orEmpty())
                when (type) {
                    "AUDIO" -> {
                        val audioType = classifyAudioTrackType(name, lang, defaultType = "Sub")
                        audioTracks.add(
                            DetectedAudioOption(
                                label = name.ifBlank { audioType },
                                audioType = audioType,
                                groupId = groupId,
                                language = lang,
                                uri = uri
                            )
                        )
                    }
                    "SUBTITLES" -> {
                        val subLabel = name.ifBlank { lang }
                        subtitleTracks.add(
                            DetectedSubtitleOption(
                                id = com.example.data.model.buildDetectedSubtitleId(uri, subLabel, "hls"),
                                label = subLabel,
                                language = lang,
                                url = uri,
                                providerId = "hls"
                            )
                        )
                    }
                }
            } else if (line.startsWith("#EXT-X-STREAM-INF:")) {
                isMaster = true
                val attrs = parseAttributes(line.removePrefix("#EXT-X-STREAM-INF:"))
                val bandwidth = attrs["BANDWIDTH"]?.toLongOrNull() ?: 0L
                val resolution = attrs["RESOLUTION"].orEmpty()
                val height = resolution.substringAfter('x', "").toIntOrNull()
                    ?: when {
                        bandwidth >= 4_500_000L -> 1080
                        bandwidth >= 2_200_000L -> 720
                        bandwidth >= 950_000L -> 480
                        bandwidth > 0L -> 360
                        else -> 0
                    }
                var nextUrl = ""
                var j = i + 1
                while (j < lines.size) {
                    val candidate = lines[j].trim()
                    if (candidate.isNotEmpty() && !candidate.startsWith("#")) {
                        nextUrl = resolveUrl(masterUrl, candidate)
                        break
                    }
                    j++
                }
                if (nextUrl.isNotBlank()) {
                    val label = if (height > 0) "${height}P" else "Auto"
                    variants.add(
                        DetectedQualityOption(
                            label = label,
                            height = height,
                            bandwidth = bandwidth,
                            streamUrl = nextUrl
                        )
                    )
                }
                i = j
            }
            i++
        }

        val distinctVariants = variants
            .distinctBy { it.label to it.streamUrl }
            .sortedByDescending { it.height }

        return ParsedHlsMaster(
            isMaster = isMaster,
            variants = distinctVariants,
            audioTracks = audioTracks.distinctBy { "${it.label}|${it.language}|${it.uri}" },
            subtitleTracks = subtitleTracks.distinctBy { "${it.label}|${it.language}|${it.url}" }
        )
    }

    fun readableLanguageName(rawLang: String): String {
        val code = rawLang.trim().lowercase().substringBefore('-').substringBefore('_')
        return when (code) {
            "en", "eng", "english" -> "English"
            "ja", "jp", "jpn", "japanese" -> "Japanese"
            "es", "spa", "spanish" -> "Spanish"
            "fr", "fra", "fre", "french" -> "French"
            "de", "deu", "ger", "german" -> "German"
            "pt", "por", "portuguese" -> "Portuguese"
            "it", "ita", "italian" -> "Italian"
            "hi", "hin", "hindi" -> "Hindi"
            "ar", "ara", "arabic" -> "Arabic"
            "ko", "kor", "korean" -> "Korean"
            "zh", "zho", "chi", "chinese" -> "Chinese"
            "ru", "rus", "russian" -> "Russian"
            "id", "ind", "indonesian" -> "Indonesian"
            "tr", "tur", "turkish" -> "Turkish"
            else -> rawLang.trim().replaceFirstChar { it.uppercase() }.ifBlank { "Japanese" }
        }
    }

    fun isJapaneseAudioTrack(label: String, language: String): Boolean {
        val l = label.trim().lowercase()
        val code = language.trim().lowercase().substringBefore('-').substringBefore('_')
        return code in setOf("ja", "jp", "jpn", "japanese") ||
            l.contains("japan") ||
            l.contains("original") ||
            l == "jp" || l == "ja" || l == "jpn"
    }

    fun classifyAudioTrackType(label: String, language: String, defaultType: String = "Sub"): String {
        val l = label.trim().lowercase()
        val code = language.trim().lowercase().substringBefore('-').substringBefore('_')
        return when {
            isJapaneseAudioTrack(label, language) -> "Sub"
            code.isNotBlank() && code != "und" && code != "unknown" -> "Dub"
            l.isNotBlank() && l != "sub" && l != "default" && l != "unknown" -> "Dub"
            l.contains("dub") -> "Dub"
            else -> defaultType
        }
    }

    fun inferServerAudioOptions(server: StreamServer): List<DetectedAudioOption> {
        val declared = com.example.data.remote.providers.ProviderCatalog.get(server.providerId)
            ?.declaredLanguage.orEmpty().trim()
        val isDub = server.audioType.equals("Dub", ignoreCase = true)
        return buildList {
            if (declared.isNotBlank()) {
                val readable = readableLanguageName(declared)
                add(
                    DetectedAudioOption(
                        label = readable,
                        audioType = classifyAudioTrackType(readable, declared, if (isDub) "Dub" else "Sub"),
                        language = declared.lowercase()
                    )
                )
            } else {
                add(
                    DetectedAudioOption(
                        label = if (isDub) "English (Dub)" else "Japanese (Sub)",
                        audioType = if (isDub) "Dub" else "Sub",
                        language = if (isDub) "en" else "ja"
                    )
                )
            }
        }
    }

    fun mergeAudioOptions(
        base: List<DetectedAudioOption>,
        extra: List<DetectedAudioOption>
    ): List<DetectedAudioOption> {
        return (base + extra)
            .filter { it.label.isNotBlank() }
            .distinctBy {
                val normLang = it.language.trim().lowercase().substringBefore('-')
                val normLabel = it.label.trim().lowercase()
                "${it.audioType.lowercase()}|${normLang.ifBlank { normLabel }}|$normLabel"
            }
    }

    fun parseDashManifest(manifestUrl: String, xml: String): ParsedHlsMaster {
        val variants = mutableListOf<DetectedQualityOption>()
        val audioTracks = mutableListOf<DetectedAudioOption>()
        val subtitleTracks = mutableListOf<DetectedSubtitleOption>()

        val adaptationSetRegex = Regex("""<AdaptationSet\b([^>]*)>([\s\S]*?)</AdaptationSet>""", RegexOption.IGNORE_CASE)
        val xmlAttrRegex = Regex("""([a-zA-Z0-9:_-]+)="([^"]*)"""")
        val repRegex = Regex("""<Representation\b([^>]*)/?>""", RegexOption.IGNORE_CASE)
        val labelTagRegex = Regex("""<Label[^>]*>([^<]+)</Label>""", RegexOption.IGNORE_CASE)

        adaptationSetRegex.findAll(xml).forEach { match ->
            val attrsStr = match.groupValues[1]
            val body = match.groupValues[2]
            val attrs = xmlAttrRegex.findAll(attrsStr).associate { it.groupValues[1].lowercase() to it.groupValues[2] }
            val contentType = attrs["contenttype"].orEmpty().lowercase()
            val mimeType = attrs["mimetype"].orEmpty().lowercase()
            val lang = attrs["lang"].orEmpty().ifBlank { "und" }
            val labelText = labelTagRegex.find(body)?.groupValues?.get(1)?.trim().orEmpty()

            when {
                contentType == "audio" || mimeType.startsWith("audio/") -> {
                    val readable = labelText.ifBlank { readableLanguageName(lang) }
                    val audioType = classifyAudioTrackType(readable, lang, "Sub")
                    audioTracks.add(
                        DetectedAudioOption(
                            label = readable,
                            audioType = audioType,
                            groupId = attrs["id"].orEmpty(),
                            language = lang,
                            uri = ""
                        )
                    )
                }
                contentType == "text" || mimeType.contains("vtt") || mimeType.contains("ttml") -> {
                    val readable = labelText.ifBlank { readableLanguageName(lang) }
                    subtitleTracks.add(
                        DetectedSubtitleOption(
                            id = com.example.data.model.buildDetectedSubtitleId(manifestUrl, readable, "dash"),
                            label = readable,
                            language = lang,
                            url = "",
                            providerId = "dash"
                        )
                    )
                }
                contentType == "video" || mimeType.startsWith("video/") -> {
                    repRegex.findAll(body).forEach { rep ->
                        val rAttrs = xmlAttrRegex.findAll(rep.groupValues[1]).associate { it.groupValues[1].lowercase() to it.groupValues[2] }
                        val height = rAttrs["height"]?.toIntOrNull() ?: 0
                        val bw = rAttrs["bandwidth"]?.toLongOrNull() ?: 0L
                        val label = if (height > 0) "${height}P" else "Auto"
                        variants.add(
                            DetectedQualityOption(
                                label = label,
                                height = height,
                                bandwidth = bw,
                                streamUrl = manifestUrl
                            )
                        )
                    }
                }
            }
        }

        return ParsedHlsMaster(
            isMaster = variants.isNotEmpty() || audioTracks.isNotEmpty() || subtitleTracks.isNotEmpty(),
            variants = variants.distinctBy { it.label }.sortedByDescending { it.height },
            audioTracks = audioTracks.distinctBy { "${it.label.lowercase()}|${it.language.lowercase()}" },
            subtitleTracks = subtitleTracks.distinctBy { "${it.label.lowercase()}|${it.language.lowercase()}" }
        )
    }

    suspend fun fetchAndParseManifest(
        client: OkHttpClient,
        manifestUrl: String,
        referer: String = "",
        headers: Map<String, String> = emptyMap(),
        playlistKey: String = ""
    ): ParsedHlsMaster? = withContext(Dispatchers.IO) {
        val url = manifestUrl.trim()
        if (url.isBlank() || url.startsWith("file://")) return@withContext null
        runCatching {
            val effectiveRef = referer.ifBlank {
                headers.entries.firstOrNull { it.key.equals("Referer", ignoreCase = true) }?.value.orEmpty()
            }
            val effectiveUrl = MegaPlayCdnHealth.rewrite(url, effectiveRef.takeIf { it.isNotBlank() })
            val reqHeaders = mediaRequestHeaders(
                referer = effectiveRef.takeIf { it.isNotBlank() },
                userAgent = PlayerMediaCache.STREAM_USER_AGENT,
                extraHeaders = headers
            )
            val req = Request.Builder()
                .url(effectiveUrl)
                .header(
                    com.example.data.remote.network.CloudflareInterceptor.NO_CF_PROMPT_HEADER,
                    "1"
                )
                .header("User-Agent", PlayerMediaCache.STREAM_USER_AGENT)
                .apply {
                    reqHeaders.forEach { (k, v) ->
                        if (k.isNotBlank() && v.isNotBlank()) header(k, v)
                    }
                }
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    null
                } else {
                    val rawBytes = resp.body?.bytes() ?: ByteArray(0)
                    val decoded = decodeFlixcloudPlaylist(rawBytes, playlistKey) ?: rawBytes
                    val text = decoded.toString(Charsets.UTF_8)
                    val contentType = resp.header("Content-Type").orEmpty().lowercase()
                    if (effectiveUrl.contains(".mpd", true) || contentType.contains("dash+xml") || text.contains("<MPD", true)) {
                        parseDashManifest(effectiveUrl, text)
                    } else {
                        parseHlsMaster(effectiveUrl, text)
                    }
                }
            }
        }.getOrNull()
    }

    suspend fun probeServerOptions(
        client: OkHttpClient,
        servers: List<StreamServer>,
        preferredServerId: String,
        subtitles: List<SubtitleTrack>,
        requestedAudio: String = "",
        extraAudioOptions: List<DetectedAudioOption> = emptyList(),
        excludeEmbeds: Boolean = false,
        scopeAudioToActiveServer: Boolean = false
    ): StreamDownloadOptions = withContext(Dispatchers.IO) {
        val eligibleServers = servers.filter {
            val isEmbed = it.kind.equals("embed", ignoreCase = true) ||
                it.kind.equals("iframe", ignoreCase = true) ||
                it.url.contains("/embed", ignoreCase = true)
            (!excludeEmbeds || !isEmbed) &&
                (it.url.isNotBlank() || it.kind.equals("ondemand", ignoreCase = true))
        }.sortedWith(
            compareBy<StreamServer> { it.kind.equals("ondemand", ignoreCase = true) }
                .thenBy { it.kind.equals("embed", ignoreCase = true) || it.kind.equals("iframe", ignoreCase = true) }
        )

        val validDirectServers = eligibleServers.filter {
            it.url.isNotBlank() && !it.kind.equals("ondemand", ignoreCase = true)
        }
        val audioMatchedDirect = if (requestedAudio.isNotBlank()) {
            validDirectServers.filter { it.audioType.equals(requestedAudio, ignoreCase = true) }
        } else {
            emptyList()
        }
        val activeServer = validDirectServers.firstOrNull { it.id == preferredServerId }
            ?: audioMatchedDirect.firstOrNull()
            ?: validDirectServers.firstOrNull()

        val inferredAudios = if (scopeAudioToActiveServer) {
            activeServer?.let { inferServerAudioOptions(it) }.orEmpty()
        } else {
            eligibleServers.flatMap { inferServerAudioOptions(it) }
        }
        val defaultAudios = mergeAudioOptions(inferredAudios, if (scopeAudioToActiveServer) emptyList() else extraAudioOptions)
            .ifEmpty {
                listOf(DetectedAudioOption(label = "Japanese (Sub)", audioType = "Sub", language = "ja"))
            }

        val baseSubs = buildList {
            add(DetectedSubtitleOption(id = "SUB_OFF", label = "Off", language = "off", url = ""))
            subtitles.forEach {
                val cleanUrl = it.url.trim()
                val label = it.language.trim().ifBlank { it.code.ifBlank { "English" } }
                add(
                    DetectedSubtitleOption(
                        id = com.example.data.model.buildDetectedSubtitleId(cleanUrl, label, it.providerId),
                        label = label,
                        language = it.code.ifBlank { label },
                        url = cleanUrl,
                        providerId = it.providerId,
                        referer = it.referer,
                        headers = it.headers
                    )
                )
            }
        }

        if (activeServer == null) {
            return@withContext StreamDownloadOptions(
                servers = eligibleServers,
                qualities = listOf(
                    DetectedQualityOption(label = "1080P", height = 1080),
                    DetectedQualityOption(label = "720P", height = 720),
                    DetectedQualityOption(label = "480P", height = 480)
                ),
                audioOptions = defaultAudios,
                subtitles = baseSubs,
                selectedServerId = preferredServerId.ifBlank { eligibleServers.firstOrNull()?.id.orEmpty() },
                isProbing = false
            )
        }

        val url = activeServer.url.trim()
        val isEmbed = activeServer.kind.equals("embed", true) || activeServer.kind.equals("iframe", true)
        val isHls = activeServer.kind.equals("hls", ignoreCase = true) || url.contains(".m3u8", ignoreCase = true)
        val isDash = activeServer.kind.equals("dash", ignoreCase = true) || url.contains(".mpd", ignoreCase = true)
        if (isEmbed || (!isHls && !isDash) || url.startsWith("file://")) {
            val singleHeight = activeServer.quality.filter { it.isDigit() }.toIntOrNull() ?: 1080
            return@withContext StreamDownloadOptions(
                servers = eligibleServers,
                qualities = listOf(
                    DetectedQualityOption(
                        label = if (singleHeight > 0) "${singleHeight}P" else "Source",
                        height = singleHeight,
                        streamUrl = url
                    )
                ),
                audioOptions = defaultAudios,
                subtitles = if (isEmbed) listOf(DetectedSubtitleOption(id = "SUB_OFF", label = "Off", language = "off", url = "")) else baseSubs,
                selectedServerId = activeServer.id,
                isProbing = false
            )
        }

        val parsed = fetchAndParseManifest(
            client = client,
            manifestUrl = url,
            referer = activeServer.referer,
            headers = activeServer.extraHeaders,
            playlistKey = activeServer.playlistKey
        )

        val probedQualities = if (parsed != null && parsed.variants.isNotEmpty()) {
            parsed.variants
        } else {
            val fallbackHeight = activeServer.quality.filter { it.isDigit() }.toIntOrNull() ?: 1080
            listOf(
                DetectedQualityOption(
                    label = "${fallbackHeight}P",
                    height = fallbackHeight,
                    streamUrl = url
                )
            )
        }

        val mergedAudios = if (scopeAudioToActiveServer) {
            val manifestAudios = parsed?.audioTracks.orEmpty()
            if (manifestAudios.isNotEmpty()) {
                manifestAudios
            } else {
                defaultAudios
            }
        } else {
            mergeAudioOptions(defaultAudios, parsed?.audioTracks.orEmpty())
        }

        val rawMergedSubs = (baseSubs + (parsed?.subtitleTracks?.map {
            it.copy(referer = activeServer.referer, headers = activeServer.extraHeaders)
        } ?: emptyList()))
            .distinctBy { if (it.language.equals("off", true)) "OFF" else it.url.trim().ifBlank { "${it.label}|${it.language}" } }

        val mergedSubs = disambiguateSubtitleOptions(rawMergedSubs)

        StreamDownloadOptions(
            servers = eligibleServers,
            qualities = probedQualities,
            audioOptions = mergedAudios,
            subtitles = mergedSubs,
            selectedServerId = activeServer.id,
            isProbing = false
        )
    }

    fun disambiguateSubtitleOptions(options: List<DetectedSubtitleOption>): List<DetectedSubtitleOption> {
        val nonOff = options.filterNot { it.language.equals("off", true) }
        val off = options.filter { it.language.equals("off", true) }
        val labelTotals = HashMap<String, Int>()
        nonOff.forEach { opt ->
            val clean = opt.label.trim().ifBlank { "Subtitle" }.lowercase()
            labelTotals[clean] = (labelTotals[clean] ?: 0) + 1
        }
        val seenCounts = HashMap<String, Int>()
        val disambiguated = nonOff.map { opt ->
            val base = opt.label.trim().ifBlank { "Subtitle" }
            val key = base.lowercase()
            val withProv = if ((labelTotals[key] ?: 0) > 1 && opt.providerId.isNotBlank() && opt.providerId != "hls") {
                val provName = com.example.data.remote.providers.ProviderCatalog.findById(opt.providerId)?.displayName
                    ?: opt.providerId.replaceFirstChar { it.uppercase() }
                "$base ($provName)"
            } else {
                base
            }
            val countKey = withProv.lowercase()
            val n = (seenCounts[countKey] ?: 0) + 1
            seenCounts[countKey] = n
            val finalLabel = if (n == 1) withProv else "$withProv ($n)"
            val safeId = opt.id.ifBlank {
                com.example.data.model.buildDetectedSubtitleId(opt.url, finalLabel, opt.providerId)
            }
            opt.copy(id = safeId, label = finalLabel)
        }
        return off + disambiguated
    }

    suspend fun fetchAndParseHlsMaster(
        client: OkHttpClient,
        masterUrl: String,
        referer: String = "",
        headers: Map<String, String> = emptyMap(),
        playlistKey: String = ""
    ): ParsedHlsMaster? = withContext(Dispatchers.IO) {
        val url = masterUrl.trim()
        if (url.isBlank() || url.startsWith("file://")) return@withContext null
        runCatching {
            val effectiveRef = referer.ifBlank {
                headers.entries.firstOrNull { it.key.equals("Referer", ignoreCase = true) }?.value.orEmpty()
            }
            val effectiveUrl = MegaPlayCdnHealth.rewrite(url, effectiveRef.takeIf { it.isNotBlank() })
            val reqHeaders = mediaRequestHeaders(
                referer = effectiveRef.takeIf { it.isNotBlank() },
                userAgent = PlayerMediaCache.STREAM_USER_AGENT,
                extraHeaders = headers
            )
            val req = Request.Builder()
                .url(effectiveUrl)
                .header("User-Agent", PlayerMediaCache.STREAM_USER_AGENT)
                .apply {
                    reqHeaders.forEach { (k, v) ->
                        if (k.isNotBlank() && v.isNotBlank()) header(k, v)
                    }
                }
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    null
                } else {
                    val rawBytes = resp.body?.bytes() ?: ByteArray(0)
                    val decoded = decodeFlixcloudPlaylist(rawBytes, playlistKey) ?: rawBytes
                    parseHlsMaster(effectiveUrl, decoded.toString(Charsets.UTF_8))
                }
            }
        }.getOrNull()
    }

    fun resolveUrl(baseUrl: String, relativeOrAbsolute: String): String {
        val raw = relativeOrAbsolute.trim().replace(" ", "%20")
        if (raw.isEmpty()) return ""
        if (raw.startsWith("http://") || raw.startsWith("https://") || raw.startsWith("file://")) {
            return raw
        }
        val base = baseUrl.toHttpUrlOrNull() ?: return raw
        return base.resolve(raw)?.toString() ?: raw
    }

    private fun parseAttributes(input: String): Map<String, String> {
        val map = LinkedHashMap<String, String>()
        attrRegex.findAll(input).forEach { match ->
            val key = match.groupValues[1]
            val quoted = match.groupValues[3]
            val raw = match.groupValues[2]
            map[key] = if (quoted.isNotEmpty() || raw.startsWith("\"")) quoted else raw
        }
        return map
    }
}
