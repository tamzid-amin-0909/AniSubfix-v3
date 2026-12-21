package com.example.data.remote.providers

import com.example.data.model.StreamServer
import com.example.data.model.SubtitleTrack
import com.example.data.player.PlayerMediaCache
import com.example.data.player.VttSubtitleParser
import com.example.data.remote.network.CloudflareInterceptor
import com.example.data.remote.network.MegaPlayCdnHealth
import com.example.util.AniLabDiagnosticLogger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

internal data class MiruroExtractionResult(
    val servers: List<StreamServer>,
    val subtitles: List<SubtitleTrack>,
    val activeOrigin: String,
    val introRange: Pair<Int, Int>? = null,
    val outroRange: Pair<Int, Int>? = null
)

internal class MiruroCatalogExtractor(private val http: ProviderHttpHelper) {

    private val probeHttp: ProviderHttpHelper = ProviderHttpHelper(
        http.client.newBuilder()
            .connectTimeout(2_500, TimeUnit.MILLISECONDS)
            .readTimeout(3_000, TimeUnit.MILLISECONDS)
            .writeTimeout(2_500, TimeUnit.MILLISECONDS)
            .callTimeout(3_800, TimeUnit.MILLISECONDS)
            .build()
    )
    private val babaTokenPool = BabaStreamTokenPool(probeHttp.client)
    private val babaClient = BabaStreamClient(probeHttp.client, babaTokenPool)

    private val originMutex = Mutex()

    @Volatile
    private var stickyOrigin: String? = null
    private val animeIdCache = ConcurrentHashMap<String, String>()
    private val configChildrenByParent = ConcurrentHashMap<String, List<String>>()
    private val configLabelsByKey = ConcurrentHashMap<String, String>()
    private val episodeCache = ConcurrentHashMap<String, CachedEpisodeEntry>()

    @Volatile
    var lastDiagnostic: String = ""
        private set

    suspend fun extractEpisode(
        anilistId: Int,
        episodeNumber: Int,
        malId: Int? = null,
        allowCfPrompt: Boolean = false
    ): MiruroExtractionResult? {
        if (anilistId <= 0 && (malId == null || malId <= 0)) {
            lastDiagnostic = "missing_id"
            return null
        }
        lastDiagnostic = ""
        val okHttpTrace = java.util.Collections.synchronizedList(mutableListOf<String>())
        val cacheKey = "${anilistId}:${malId ?: 0}:$episodeNumber"
        val now = System.currentTimeMillis()
        episodeCache[cacheKey]?.let { cached ->
            if (now - cached.timestampMs < EPISODE_CACHE_TTL_MS &&
                cached.result.servers.any { !it.kind.equals("embed", true) && !it.kind.equals("iframe", true) }
            ) {
                return cached.result
            }
        }

        runCatching { MegaPlayCdnHealth.refreshIfNeeded() }
        val currentSticky = stickyOrigin
        val candidates = (listOfNotNull(currentSticky) + MIRURO_MIRRORS).distinct()

        suspend fun trySingleOrigin(
            clientHelper: ProviderHttpHelper,
            candidateOrigin: String,
            promptCf: Boolean
        ): ResolvedPlayPayload? {
            val (canonicalOrigin, miruroId) = resolveMiruroIdForOrigin(
                clientHelper = clientHelper,
                origin = candidateOrigin,
                anilistId = anilistId,
                malId = malId,
                allowCfPrompt = promptCf,
                trace = okHttpTrace
            ) ?: return null
            val encId = ProviderHttpHelper.enc(miruroId)
            val playUrl = "$canonicalOrigin/api/v1/anime/$encId/episodes/$episodeNumber/play"
            val resp = runCatching {
                clientHelper.getBytes(
                    url = playUrl,
                    referer = "$canonicalOrigin/",
                    headers = catalogHeaders(allowCfPrompt = promptCf),
                    userAgent = MIRURO_UA
                )
            }.getOrElse { err ->
                if (err is CancellationException) throw err
                okHttpTrace += "${shortHost(canonicalOrigin)}:play_${err.javaClass.simpleName.take(10)}"
                return null
            }

            if (!resp.isSuccessful || resp.bytes.isEmpty()) {
                okHttpTrace += "${shortHost(canonicalOrigin)}:play_${resp.code}"
                return null
            }
            val resolvedOrigin = ProviderHttpHelper.originFrom(resp.finalUrl).ifBlank { canonicalOrigin }
            refreshEmbedMappingIfEmpty(clientHelper, resolvedOrigin, promptCf)
            val parsed = parsePlayBytes(resolvedOrigin, resp.bytes, resp.contentType) ?: run {
                okHttpTrace += "${shortHost(resolvedOrigin)}:play_parse"
                return null
            }
            originMutex.withLock { stickyOrigin = resolvedOrigin }
            return parsed
        }

        suspend fun tryOriginsParallel(origins: List<String>): ResolvedPlayPayload? {
            if (origins.isEmpty()) return null
            val firstSticky = currentSticky
            val remaining = if (!firstSticky.isNullOrBlank() && firstSticky in origins) {
                val stickyHit = withTimeoutOrNull(2_500L) {
                    trySingleOrigin(probeHttp, firstSticky, promptCf = false)
                }
                if (stickyHit != null) return stickyHit
                originMutex.withLock {
                    if (stickyOrigin == firstSticky) stickyOrigin = null
                }
                origins.filterNot { it == firstSticky }
            } else {
                origins
            }

            for (batch in remaining.chunked(5)) {
                val winner = supervisorScope {
                    val resultDeferred = CompletableDeferred<ResolvedPlayPayload?>()
                    val jobs = mutableListOf<Job>()
                    batch.forEach { originCandidate ->
                        jobs += launch {
                            val res = runCatching {
                                trySingleOrigin(probeHttp, originCandidate, promptCf = false)
                            }.getOrNull()
                            if (res != null) {
                                resultDeferred.complete(res)
                            }
                        }
                    }
                    val allDoneJob = launch {
                        jobs.forEach { runCatching { it.join() } }
                        if (!resultDeferred.isCompleted) {
                            resultDeferred.complete(null)
                        }
                    }
                    val matched = resultDeferred.await()
                    jobs.forEach { it.cancel() }
                    allDoneJob.cancel()
                    matched
                }
                if (winner != null) return winner
            }
            return null
        }

        suspend fun tryOriginsSequential(origins: List<String>, promptCf: Boolean): ResolvedPlayPayload? {
            for (candidateOrigin in origins) {
                val matched = trySingleOrigin(http, candidateOrigin, promptCf)
                if (matched != null) return matched
            }
            return null
        }

        // Cap OkHttp parallel mirror racing so WebView fallback and visible CF prompt keep budget.
        val okHttpBudgetMs = if (allowCfPrompt) 3_500L else 4_500L
        var playPayload = withTimeoutOrNull(okHttpBudgetMs) { tryOriginsParallel(candidates) }
        if (playPayload != null) {
            lastDiagnostic = "okhttp:${shortHost(playPayload.origin)}"
            AniLabDiagnosticLogger.logWatchingEpisode("MIRURO_OKHTTP_HIT", "origin=${playPayload.origin} al=$anilistId ep=$episodeNumber")
        } else {
            AniLabDiagnosticLogger.logWatchingEpisode("MIRURO_OKHTTP_MISS", "al=$anilistId mal=${malId ?: 0} ep=$episodeNumber trace=${okHttpTrace.take(6).joinToString(",")}")
        }

        val wvCandidateOrigins = listOfNotNull(
            currentSticky,
            "https://www.miruro.cx",
            "https://www.miruro.to",
            "https://www.miruro.tv",
            "https://www.miruro.moe",
            "https://www.miruro.com"
        ).distinct()

        val wvCatalogBudgetMs = if (allowCfPrompt) 7_500L else 10_500L
        if (playPayload == null) {
            val wvPayload = withTimeoutOrNull(wvCatalogBudgetMs) {
                MiruroWebViewResolver.fetchCatalogAndPlay(
                    candidateOrigins = wvCandidateOrigins,
                    anilistId = anilistId,
                    malId = malId,
                    episodeNumber = episodeNumber,
                    totalTimeoutMs = (wvCatalogBudgetMs - 400L).coerceAtLeast(3_000L),
                    perOriginTimeoutMs = if (allowCfPrompt) 3_600L else 4_500L
                )
            }
            if (wvPayload?.playBytes != null && wvPayload.playBytes.isNotEmpty()) {
                wvPayload.configBytes?.let { cfg ->
                    if (cfg.isNotEmpty()) parseConfigJsonText(decodeMiruroPayload(cfg, "application/json"))
                }
                playPayload = parsePlayBytes(wvPayload.origin, wvPayload.playBytes, "application/octet-stream")
                if (playPayload != null) {
                    originMutex.withLock { stickyOrigin = playPayload.origin }
                }
            }
        }

        val wvWatchBudgetMs = if (allowCfPrompt) 6_500L else 8_500L
        if (playPayload == null && anilistId > 0) {
            val watchPayload = withTimeoutOrNull(wvWatchBudgetMs) {
                MiruroWebViewResolver.sniffWatchPage(
                    candidateOrigins = wvCandidateOrigins.take(3),
                    anilistId = anilistId,
                    episodeNumber = episodeNumber,
                    totalTimeoutMs = (wvWatchBudgetMs - 400L).coerceAtLeast(3_000L),
                    perOriginTimeoutMs = if (allowCfPrompt) 3_500L else 4_500L
                )
            }
            if (watchPayload?.playBytes != null && watchPayload.playBytes.isNotEmpty()) {
                playPayload = parsePlayBytes(watchPayload.origin, watchPayload.playBytes, "application/octet-stream")
                if (playPayload != null) {
                    originMutex.withLock { stickyOrigin = playPayload.origin }
                }
            } else if (watchPayload?.sniffedStream != null && watchPayload.sniffedStream.streamUrl.isNotBlank()) {
                val stream = watchPayload.sniffedStream
                originMutex.withLock { stickyOrigin = watchPayload.origin }
                val subs = stream.subtitles.mapNotNull { sub ->
                    val subUrl = ProviderCryptoAndParsers.absoluteUrl(watchPayload.origin, sub.url)
                        .trim().replace(" ", "%20")
                    if (!subUrl.startsWith("http", ignoreCase = true)) return@mapNotNull null
                    SubtitleTrack(
                        language = sub.label.ifBlank { "English" },
                        code = VttSubtitleParser.inferSubtitleCode(sub.label, sub.language),
                        sampleCue = "",
                        url = subUrl,
                        providerId = "bee",
                        referer = stream.referer.ifBlank { "${watchPayload.origin}/" },
                        headers = stream.headers
                    )
                }.distinctBy { it.url }
                val directServer = StreamServer(
                    id = "miruro_bee_sub_watch_0",
                    name = "Bee",
                    quality = "1080p",
                    audioType = "Sub",
                    latencyMs = 55,
                    kind = stream.kind,
                    url = stream.streamUrl,
                    referer = stream.referer.ifBlank { "${watchPayload.origin}/" },
                    extraHeaders = stream.headers,
                    providerId = "bee",
                    audioCode = "sub",
                    playlistKey = stream.playlistKey
                )
                val sniffResult = MiruroExtractionResult(
                    servers = listOf(directServer),
                    subtitles = subs,
                    activeOrigin = watchPayload.origin
                )
                episodeCache[cacheKey] = CachedEpisodeEntry(sniffResult, System.currentTimeMillis())
                lastDiagnostic = "watch:${shortHost(watchPayload.origin)}"
                AniLabDiagnosticLogger.logWatchingEpisode("MIRURO_WATCH_SNIFF_HIT", "origin=${watchPayload.origin} kind=${stream.kind}")
                return sniffResult
            }
        }

        if (playPayload == null && allowCfPrompt) {
            playPayload = tryOriginsSequential(wvCandidateOrigins.take(2), promptCf = true)
        }

        if (playPayload == null) {
            val parts = buildList {
                val okSummary = synchronized(okHttpTrace) { okHttpTrace.take(3).joinToString(",") }
                if (okSummary.isNotBlank()) add("http:$okSummary")
                MiruroWebViewResolver.lastCatalogTrace.takeIf { it.isNotBlank() }?.let { add("wv:$it") }
                MiruroWebViewResolver.lastWatchTrace.takeIf { it.isNotBlank() }?.let { add("watch:$it") }
            }
            lastDiagnostic = parts.joinToString(" | ").take(160)
            AniLabDiagnosticLogger.logWatchingEpisode("MIRURO_EMPTY", "al=$anilistId mal=${malId ?: 0} ep=$episodeNumber cf=$allowCfPrompt diag=$lastDiagnostic")
            return null
        }

        val origin = playPayload.origin
        val root = playPayload.root
        val tracks = playPayload.tracks
        var introRange: Pair<Int, Int>? = extractSkipRange(root, isIntro = true)
        var outroRange: Pair<Int, Int>? = extractSkipRange(root, isIntro = false)

        val subtitles = mutableListOf<SubtitleTrack>()
        val rawCandidates = mutableListOf<RawServerCandidate>()

        for (i in 0 until tracks.length()) {
            val trackObj = tracks.optJSONObject(i) ?: continue
            if (introRange == null) introRange = extractSkipRange(trackObj, isIntro = true)
            if (outroRange == null) outroRange = extractSkipRange(trackObj, isIntro = false)

            val trackName = trackObj.optString("track")
                .ifBlank { trackObj.optString("type") }
                .ifBlank { "sub" }
                .lowercase(Locale.US)
            val audioLabel = if (trackName == "dub") "Dub" else "Sub"
            val isSoftSub = trackName == "ssub" || trackName == "sub"

            val providers = trackObj.optJSONArray("providers") ?: continue
            for (p in 0 until providers.length()) {
                val provObj = providers.optJSONObject(p) ?: continue
                val rawProviderKey = provObj.optString("provider")
                    .ifBlank { provObj.optString("id") }
                    .ifBlank { "bee" }
                    .lowercase(Locale.US)
                val providerId = configLabelsByKey[rawProviderKey]
                    ?: rawProviderKey.takeIf { ProviderCatalog.isMiruro(it) }
                    ?: rawProviderKey
                val providerLabel = ProviderCatalog.findById(providerId)?.label
                    ?: providerId.replaceFirstChar { it.uppercase() }
                val embedChildIds = configChildrenByParent[providerId]
                    ?: configChildrenByParent[rawProviderKey]
                    ?: DEFAULT_EMBED_CHILDREN_BY_PARENT[providerId]
                    ?: emptyList()

                val serverList = provObj.optJSONArray("servers") ?: JSONArray().apply {
                    if (provObj.has("streams") || provObj.has("embed") || provObj.has("embedUrl") || provObj.has("sources")) {
                        put(provObj)
                    }
                }
                var defaultProvReferer = "$origin/"
                var defaultProvHeaders: Map<String, String> = emptyMap()
                for (s in 0 until serverList.length()) {
                    val srvObj = serverList.optJSONObject(s) ?: continue
                    if (introRange == null) introRange = extractSkipRange(srvObj, isIntro = true)
                    if (outroRange == null) outroRange = extractSkipRange(srvObj, isIntro = false)

                    val headerMap = mutableMapOf<String, String>()
                    srvObj.optJSONObject("headers")?.let { hObj ->
                        val keys = hObj.keys()
                        while (keys.hasNext()) {
                            val k = keys.next()
                            val v = hObj.optString(k)
                            if (v.isNotBlank()) headerMap[k] = v
                        }
                    }
                    val streamReferer = srvObj.optString("referer")
                        .ifBlank {
                            headerMap.entries.firstOrNull { it.key.equals("Referer", ignoreCase = true) }?.value
                                ?: "$origin/"
                        }
                    if (streamReferer.isNotBlank() && headerMap.keys.none { it.equals("Referer", ignoreCase = true) }) {
                        headerMap["Referer"] = streamReferer
                    }
                    val derivedOrigin = ProviderHttpHelper.originFrom(streamReferer)
                    if (derivedOrigin.isNotBlank() && headerMap.keys.none { it.equals("Origin", ignoreCase = true) }) {
                        headerMap["Origin"] = derivedOrigin
                    }
                    if (s == 0) {
                        defaultProvReferer = streamReferer
                        defaultProvHeaders = headerMap.toMap()
                    }

                    val rawSubs = srvObj.optJSONArray("subtitles") ?: srvObj.optJSONArray("tracks")
                    if (rawSubs != null && (audioLabel == "Sub" || subtitles.isEmpty())) {
                        appendMiruroSubtitleArray(
                            rawSubs = rawSubs,
                            origin = origin,
                            providerId = providerId,
                            referer = streamReferer,
                            headers = headerMap,
                            out = subtitles
                        )
                    }

                    val streamsArr = srvObj.optJSONArray("streams") ?: srvObj.optJSONArray("sources")
                    val streamEmbedUrls = mutableListOf<String>()
                    var addedDirect = false
                    if (streamsArr != null) {
                        for (stIdx in 0 until streamsArr.length()) {
                            val stObj = streamsArr.optJSONObject(stIdx) ?: continue
                            extractEmbedUrl(stObj)?.let { streamEmbedUrls += it }
                            val rawStreamUrl = stObj.optString("url")
                                .ifBlank { stObj.optString("file") }
                                .ifBlank { stObj.optString("src") }
                                .ifBlank { stObj.optString("hls") }
                                .trim()
                            val streamUrl = ProviderCryptoAndParsers.absoluteUrl(origin, rawStreamUrl)
                            if (streamUrl.isBlank()) continue
                            val streamHeaders = mutableMapOf<String, String>().apply {
                                putAll(headerMap)
                                stObj.optJSONObject("headers")?.let { sh ->
                                    val ks = sh.keys()
                                    while (ks.hasNext()) {
                                        val k = ks.next()
                                        val v = sh.optString(k)
                                        if (v.isNotBlank()) put(k, v)
                                    }
                                }
                            }
                            val effectiveRef = streamHeaders.entries.firstOrNull { it.key.equals("Referer", true) }?.value
                                ?: streamReferer
                            val effectiveOrig = ProviderHttpHelper.originFrom(effectiveRef).ifBlank { derivedOrigin }
                            if (effectiveOrig.isNotBlank() && streamHeaders.keys.none { it.equals("Origin", true) }) {
                                streamHeaders["Origin"] = effectiveOrig
                            }
                            val rawFormat = stObj.optString("format")
                                .ifBlank { stObj.optString("type") }
                                .lowercase(Locale.US)
                            val kind = rawFormat.ifBlank {
                                when {
                                    streamUrl.contains(".m3u8", true) -> "hls"
                                    streamUrl.contains(".mpd", true) -> "dash"
                                    else -> "mp4"
                                }
                            }
                            val quality = stObj.optString("quality")
                                .ifBlank { stObj.optString("label") }
                                .ifBlank { srvObj.optString("server") }
                                .ifBlank { if (isSoftSub && audioLabel == "Sub") "1080p Soft" else "1080p" }
                            val stKey = stObj.optString("playlistKey")
                                .ifBlank { stObj.optString("key") }
                                .ifBlank { srvObj.optString("playlistKey") }
                            val stSubs = stObj.optJSONArray("subtitles") ?: stObj.optJSONArray("tracks")
                            if (stSubs != null && (audioLabel == "Sub" || subtitles.isEmpty())) {
                                appendMiruroSubtitleArray(
                                    rawSubs = stSubs,
                                    origin = origin,
                                    providerId = providerId,
                                    referer = effectiveRef,
                                    headers = streamHeaders,
                                    out = subtitles
                                )
                            }
                            rawCandidates += RawServerCandidate(
                                server = StreamServer(
                                    id = "miruro_${providerId}_${trackName}_$s$stIdx",
                                    name = if (streamsArr.length() > 1) "$providerLabel ${stIdx + 1}" else providerLabel,
                                    quality = quality,
                                    audioType = audioLabel,
                                    latencyMs = 45 + p * 8,
                                    kind = kind,
                                    url = streamUrl,
                                    referer = effectiveRef,
                                    extraHeaders = streamHeaders,
                                    providerId = providerId,
                                    audioCode = if (audioLabel == "Dub") "dub" else "sub",
                                    playlistKey = stKey
                                ),
                                embedUrl = ""
                            )
                            addedDirect = true
                        }
                    }

                    val allEmbedUrls = (listOfNotNull(extractEmbedUrl(srvObj)) + streamEmbedUrls)
                        .map { ProviderCryptoAndParsers.absoluteUrl(origin, it.trim()) }
                        .filter { it.isNotBlank() }
                        .distinct()

                    if (!addedDirect && allEmbedUrls.isNotEmpty()) {
                        allEmbedUrls.forEachIndexed { eIdx, embedUrl ->
                            rawCandidates += RawServerCandidate(
                                server = StreamServer(
                                    id = if (eIdx == 0) {
                                        "miruro_${providerId}_${trackName}_embed_$s"
                                    } else {
                                        "miruro_${providerId}_${trackName}_embed_${s}_$eIdx"
                                    },
                                    name = if (allEmbedUrls.size > 1) "$providerLabel ${eIdx + 1}" else providerLabel,
                                    quality = "1080p",
                                    audioType = audioLabel,
                                    latencyMs = 70 + p * 10 + eIdx,
                                    kind = "embed",
                                    url = embedUrl,
                                    referer = streamReferer,
                                    extraHeaders = headerMap,
                                    providerId = providerId,
                                    audioCode = if (audioLabel == "Dub") "dub" else "sub"
                                ),
                                embedUrl = embedUrl
                            )
                        }
                    }

                    if (allEmbedUrls.isNotEmpty() && embedChildIds.isNotEmpty()) {
                        embedChildIds.forEach { childId ->
                            val childLabel = ProviderCatalog.findById(childId)?.label
                                ?: childId.replaceFirstChar { it.uppercase() }
                            allEmbedUrls.forEachIndexed { eIdx, embedUrl ->
                                rawCandidates += RawServerCandidate(
                                    server = StreamServer(
                                        id = "miruro_${childId}_${trackName}_embed_${s}_$eIdx",
                                        name = if (allEmbedUrls.size > 1) "$childLabel ${eIdx + 1}" else childLabel,
                                        quality = "1080p",
                                        audioType = audioLabel,
                                        latencyMs = 75 + p * 10 + eIdx,
                                        kind = "embed",
                                        url = embedUrl,
                                        referer = streamReferer,
                                        extraHeaders = headerMap,
                                        providerId = childId,
                                        audioCode = if (audioLabel == "Dub") "dub" else "sub"
                                    ),
                                    embedUrl = embedUrl
                                )
                            }
                        }
                    }
                }
                val provSubs = provObj.optJSONArray("subtitles") ?: provObj.optJSONArray("tracks")
                if (provSubs != null && (audioLabel == "Sub" || subtitles.isEmpty())) {
                    appendMiruroSubtitleArray(
                        rawSubs = provSubs,
                        origin = origin,
                        providerId = providerId,
                        referer = defaultProvReferer,
                        headers = defaultProvHeaders,
                        out = subtitles
                    )
                }
            }
        }

        val resolved = resolveEmbedCandidates(origin, rawCandidates, subtitles, allowCfPrompt)
        val sortedServers = resolved
            .distinctBy { "${it.providerId}:${it.audioType}:${it.url}" }
            .sortedWith(
                compareBy<StreamServer> { it.kind == "embed" || it.kind == "iframe" }
                    .thenBy { ProviderCatalog.findById(it.providerId)?.priority ?: 50 }
                    .thenBy { it.latencyMs }
            )

        val directStreamUrls = sortedServers
            .filter { it.url.isNotBlank() && !it.kind.equals("embed", true) && !it.kind.equals("iframe", true) }
            .map { it.providerId to it.url }

        val normalizedSubs = subtitles.map { sub ->
            val matchedStream = directStreamUrls.firstOrNull { (pid, _) ->
                pid.equals(sub.providerId, ignoreCase = true)
            }?.second ?: directStreamUrls.firstOrNull()?.second.orEmpty()
            val rewrittenUrl = if (matchedStream.isNotBlank()) {
                ProviderCryptoAndParsers.megaPlaySubtitleOnStreamHost(sub.url, matchedStream)
            } else {
                sub.url
            }
            if (rewrittenUrl != sub.url) sub.copy(url = rewrittenUrl) else sub
        }.distinctBy { it.url }

        val result = MiruroExtractionResult(
            servers = sortedServers,
            subtitles = normalizedSubs,
            activeOrigin = origin,
            introRange = introRange,
            outroRange = outroRange
        )
        if (sortedServers.any { !it.kind.equals("embed", true) && !it.kind.equals("iframe", true) }) {
            episodeCache[cacheKey] = CachedEpisodeEntry(result, System.currentTimeMillis())
        }
        return result
    }

    private fun parsePlayBytes(origin: String, bytes: ByteArray, contentType: String): ResolvedPlayPayload? {
        val jsonText = decodeMiruroPayload(bytes, contentType)
        val parsedRoot = runCatching { JSONObject(jsonText) }.getOrNull() ?: return null
        val tracks = normalizeTracksArray(parsedRoot) ?: return null
        return ResolvedPlayPayload(origin = origin, root = parsedRoot, tracks = tracks)
    }

    private fun normalizeTracksArray(root: JSONObject): JSONArray? {
        root.optJSONArray("tracks")?.takeIf { it.length() > 0 }?.let { return it }
        root.optJSONArray("providers")?.takeIf { it.length() > 0 }?.let { provs ->
            return JSONArray().apply {
                put(JSONObject().apply {
                    put("track", "sub")
                    put("providers", provs)
                })
            }
        }
        val directArr = root.optJSONArray("streams") ?: root.optJSONArray("sources")
        if (directArr != null && directArr.length() > 0) {
            val serverObj = JSONObject().apply {
                put("server", "Bee")
                put("streams", directArr)
                root.optJSONArray("subtitles")?.let { put("subtitles", it) }
            }
            return JSONArray().apply {
                put(JSONObject().apply {
                    put("track", "sub")
                    put("providers", JSONArray().apply {
                        put(JSONObject().apply {
                            put("provider", "bee")
                            put("servers", JSONArray().apply { put(serverObj) })
                        })
                    })
                })
            }
        }
        return null
    }

    private fun extractSkipRange(obj: JSONObject?, isIntro: Boolean): Pair<Int, Int>? {
        if (obj == null) return null
        val directObj = if (isIntro) {
            obj.optJSONObject("intro") ?: obj.optJSONObject("op") ?: obj.optJSONObject("opening")
        } else {
            obj.optJSONObject("outro") ?: obj.optJSONObject("ed") ?: obj.optJSONObject("ending")
        }
        val nested = obj.optJSONObject("timestamps")?.let { ts ->
            if (isIntro) ts.optJSONObject("intro") ?: ts.optJSONObject("op") else ts.optJSONObject("outro") ?: ts.optJSONObject("ed")
        }
        val target = directObj ?: nested ?: return null
        val start = target.optInt("start", -1)
        val end = target.optInt("end", -1)
        return if (start >= 0 && end > start) start to end else null
    }

    private suspend fun refreshEmbedMappingIfEmpty(
        clientHelper: ProviderHttpHelper,
        origin: String,
        allowCfPrompt: Boolean = false
    ) {
        if (configLabelsByKey.isNotEmpty() && configChildrenByParent.isNotEmpty()) return
        val resp = withTimeoutOrNull(2_500L) {
            runCatching {
                clientHelper.getBytes(
                    url = "$origin/api/config",
                    referer = "$origin/",
                    headers = catalogHeaders(allowCfPrompt = allowCfPrompt),
                    userAgent = MIRURO_UA
                )
            }.getOrElse { err ->
                if (err is CancellationException) throw err
                null
            }
        } ?: return
        if (!resp.isSuccessful || resp.bytes.isEmpty()) return
        parseConfigJsonText(decodeMiruroPayload(resp.bytes, resp.contentType))
    }

    private fun parseConfigJsonText(text: String) {
        val root = runCatching { JSONObject(text) }.getOrNull() ?: return
        val streamingObj = root.optJSONObject("streaming")
        if (streamingObj != null) {
            val labels = mutableMapOf<String, String>()
            val visibleKeys = mutableSetOf<String>()
            val rawEmbeds = mutableListOf<Pair<String, String>>()
            val keys = streamingObj.keys()
            while (keys.hasNext()) {
                val rawKey = keys.next()
                val item = streamingObj.optJSONObject(rawKey) ?: continue
                val key = rawKey.lowercase(Locale.US)
                val label = item.optString("label").ifBlank { rawKey }.lowercase(Locale.US)
                val visible = item.optBoolean("visible", true)
                val isEmbed = item.optString("relationship").equals("embed", ignoreCase = true) ||
                    item.optBoolean("is_embed", false) ||
                    item.optBoolean("isEmbed", false)
                val parent = item.optString("parent").lowercase(Locale.US)
                labels[key] = label
                if (visible) visibleKeys += key
                if (isEmbed && visible && parent.isNotBlank()) {
                    rawEmbeds += parent to label
                }
            }
            configLabelsByKey.putAll(labels)
            val map = mutableMapOf<String, MutableList<String>>()
            rawEmbeds.forEach { (parentKey, childLabel) ->
                if (parentKey in visibleKeys || parentKey in labels) {
                    val parentLabel = labels[parentKey] ?: parentKey
                    map.getOrPut(parentLabel) { mutableListOf() }.add(childLabel)
                }
            }
            map.forEach { (parent, children) ->
                configChildrenByParent[parent] = children.distinct()
            }
            return
        }
        val arr = root.optJSONArray("streaming") ?: return
        val map = mutableMapOf<String, MutableList<String>>()
        for (i in 0 until arr.length()) {
            val item = arr.optJSONObject(i) ?: continue
            val isEmbed = item.optString("relationship").equals("embed", ignoreCase = true) ||
                item.optBoolean("is_embed", false) ||
                item.optBoolean("isEmbed", false)
            val key = item.optString("key").ifBlank { item.optString("id") }.lowercase(Locale.US)
            val label = item.optString("label").ifBlank { key }.lowercase(Locale.US)
            val parent = item.optString("parent").lowercase(Locale.US)
            if (key.isNotBlank()) configLabelsByKey[key] = label
            if (isEmbed && label.isNotBlank() && parent.isNotBlank()) {
                map.getOrPut(parent) { mutableListOf() }.add(label)
            }
        }
        map.forEach { (parent, children) ->
            configChildrenByParent[parent] = children.distinct()
        }
    }

    private fun catalogHeaders(allowCfPrompt: Boolean = false): Map<String, String> = buildMap {
        put("Sec-Fetch-Site", "same-origin")
        put("Sec-Fetch-Mode", "cors")
        put("Sec-Fetch-Dest", "empty")
        put("Accept", "application/json, application/octet-stream;q=0.9, */*;q=0.8")
        put("Accept-Language", "en-US,en;q=0.9")
        if (!allowCfPrompt) {
            put(CloudflareInterceptor.NO_CF_PROMPT_HEADER, "1")
        }
    }

    private fun extractEmbedUrl(obj: JSONObject): String? {
        val rawEmbed = obj.opt("embed")
        val fromField = when (rawEmbed) {
            is JSONObject -> rawEmbed.optString("url")
            is String -> rawEmbed
            null -> ""
            else -> ""
        }.trim()
        return fromField.ifBlank { obj.optString("embedUrl").trim() }
            .ifBlank { obj.optString("iframe").trim() }
            .takeIf { it.isNotBlank() }
    }

    private fun shortHost(url: String): String =
        runCatching { java.net.URI(url).host.orEmpty().removePrefix("www.") }.getOrDefault(url.take(20))

    private suspend fun resolveMiruroIdForOrigin(
        clientHelper: ProviderHttpHelper,
        origin: String,
        anilistId: Int,
        malId: Int?,
        allowCfPrompt: Boolean = false,
        trace: MutableList<String>? = null
    ): Pair<String, String>? {
        val cacheKey = "$origin:$anilistId:${malId ?: 0}"
        animeIdCache[cacheKey]?.let { return origin to it }

        suspend fun queryLookup(lookupUrl: String): Pair<String, String>? {
            val resp = runCatching {
                clientHelper.getBytes(
                    url = lookupUrl,
                    referer = "$origin/",
                    headers = catalogHeaders(allowCfPrompt = allowCfPrompt),
                    userAgent = MIRURO_UA
                )
            }.getOrElse { err ->
                if (err is CancellationException) throw err
                trace?.add("${shortHost(origin)}=${err.javaClass.simpleName.take(10)}")
                return null
            }
            if (!resp.isSuccessful || resp.bytes.isEmpty()) {
                trace?.add("${shortHost(origin)}=${resp.code}")
                return null
            }
            val canonicalOrigin = ProviderHttpHelper.originFrom(resp.finalUrl).ifBlank { origin }
            val text = decodeMiruroPayload(resp.bytes, resp.contentType)
            val data = extractLookupArray(text) ?: run {
                trace?.add("${shortHost(canonicalOrigin)}=noarr")
                return null
            }
            var fallbackId: String? = null
            for (i in 0 until data.length()) {
                val item = data.optJSONObject(i) ?: continue
                val id = item.optString("id")
                    .ifBlank { item.optString("_id") }
                    .ifBlank { item.optString("slug") }
                    .trim()
                if (id.isBlank()) continue
                if (fallbackId == null) fallbackId = id
                val itemAnilist = item.optInt("anilist_id", item.optInt("anilistId", -1))
                val itemMal = item.optInt("mal_id", item.optInt("malId", -1))
                if ((anilistId > 0 && itemAnilist == anilistId) || (malId != null && malId > 0 && itemMal == malId)) {
                    return canonicalOrigin to id
                }
            }
            return fallbackId?.let { canonicalOrigin to it }
        }

        val byAnilist = if (anilistId > 0) {
            queryLookup("$origin/api/v1/anime?anilist_id_in=$anilistId&limit=100")
        } else {
            null
        }
        val match = byAnilist ?: if (malId != null && malId > 0) {
            queryLookup("$origin/api/v1/anime?mal_id_in=$malId&limit=100")
        } else {
            null
        }
        if (match != null) {
            animeIdCache[cacheKey] = match.second
            animeIdCache["${match.first}:$anilistId:${malId ?: 0}"] = match.second
        }
        return match
    }

    private fun extractLookupArray(text: String): JSONArray? {
        val trimmed = text.trim()
        if (trimmed.startsWith("[")) {
            return runCatching { JSONArray(trimmed) }.getOrNull()
        }
        val obj = runCatching { JSONObject(trimmed) }.getOrNull() ?: return null
        return obj.optJSONArray("data")
            ?: obj.optJSONArray("results")
            ?: obj.optJSONArray("items")
            ?: obj.optJSONArray("anime")
    }

    private suspend fun resolveEmbedCandidates(
        origin: String,
        candidates: List<RawServerCandidate>,
        subtitlesOut: MutableList<SubtitleTrack>,
        allowCfPrompt: Boolean = false
    ): List<StreamServer> = coroutineScope {
        val embedFetchHeaders = if (allowCfPrompt) {
            mapOf("Accept-Language" to "en-US,en;q=0.9")
        } else {
            mapOf(
                "Accept-Language" to "en-US,en;q=0.9",
                CloudflareInterceptor.NO_CF_PROMPT_HEADER to "1"
            )
        }
        val resolverHelper = if (allowCfPrompt) http else probeHttp
        val dedupCache = ConcurrentHashMap<String, CompletableDeferred<Pair<String, MiruroEmbedStream>?>>()

        suspend fun resolveSingleEmbedUrl(
            embedUrl: String,
            referer: String,
            depth: Int
        ): Pair<String, MiruroEmbedStream>? {
            if (embedUrl.isBlank() || depth > 2) return null

            if (embedUrl.contains("megaplay", ignoreCase = true) || MEGAPLAY_PATH_ID_RE.containsMatchIn(embedUrl)) {
                tryMegaPlayEmbed(resolverHelper, embedUrl, referer, "", embedFetchHeaders)?.let {
                    return embedUrl to it
                }
            }

            val embedResp = runCatching {
                resolverHelper.getBytes(
                    url = embedUrl,
                    referer = referer,
                    headers = embedFetchHeaders,
                    userAgent = MIRURO_UA
                )
            }.getOrElse { err ->
                if (err is CancellationException) throw err
                null
            }

            val embedFinalUrl = embedResp?.finalUrl?.ifBlank { embedUrl } ?: embedUrl
            val embedHtml = if (embedResp != null && embedResp.isSuccessful) embedResp.text() else ""
            val nextReferer = ProviderHttpHelper.originFrom(embedFinalUrl).let {
                if (it.isNotBlank()) "$it/" else embedFinalUrl
            }

            if (embedHtml.isNotBlank()) {
                // 1. MegaPlay JSON/AES player
                if (embedFinalUrl.contains("megaplay", true) ||
                    embedHtml.contains("megaplay", true) ||
                    embedHtml.contains("data-id=", true) && embedHtml.contains("getSources", true)
                ) {
                    tryMegaPlayEmbed(resolverHelper, embedFinalUrl, referer, embedHtml, embedFetchHeaders)?.let {
                        return embedFinalUrl to it
                    }
                }

                // 2. BabaStream / 2dhive AES-GCM + Cap PoW player
                if (parseBabaStreamConfig(embedHtml) != null) {
                    val baba = runCatching { babaClient.resolve(embedFinalUrl, referer) }.getOrNull()
                    if (baba != null && baba.url.startsWith("http", ignoreCase = true)) {
                        val hdrs = mapOf(
                            "Referer" to nextReferer,
                            "Origin" to baba.origin.ifBlank { ProviderHttpHelper.originFrom(embedFinalUrl) }
                        ).filterValues { it.isNotBlank() }
                        return embedFinalUrl to MiruroEmbedStream(
                            streamUrl = baba.url,
                            kind = baba.type,
                            subtitles = ProviderCryptoAndParsers.extractEmbedSubtitles(embedFinalUrl, embedHtml),
                            referer = nextReferer,
                            headers = hdrs
                        )
                    }
                }

                // 3. Flixcloud WebView player
                if (embedFinalUrl.contains("flixcloud", true) ||
                    embedHtml.contains("flixcloud", true) ||
                    embedHtml.contains("window.__pk", true)
                ) {
                    val flix = FlixcloudResolver.resolve(embedFinalUrl, referer, timeoutMs = 6_000L)
                    if (flix != null && flix.url.startsWith("http", ignoreCase = true)) {
                        val embedOrigin = ProviderHttpHelper.originFrom(embedFinalUrl)
                        val hdrs = buildMap {
                            put("Referer", nextReferer)
                            if (embedOrigin.isNotBlank()) put("Origin", embedOrigin)
                        }
                        return embedFinalUrl to MiruroEmbedStream(
                            streamUrl = flix.url,
                            kind = "hls",
                            subtitles = ProviderCryptoAndParsers.extractEmbedSubtitles(embedFinalUrl, embedHtml),
                            referer = nextReferer,
                            headers = hdrs,
                            playlistKey = flix.playlistKey.orEmpty()
                        )
                    }
                }

                // 4. Generic packed JS / VidHide / VibePlayer / sources / m3u8-proxy extractor
                val direct = ProviderCryptoAndParsers.extractMiruroEmbedStream(embedFinalUrl, embedHtml)
                if (direct != null && direct.streamUrl.isNotBlank()) {
                    return embedFinalUrl to direct
                }

                // 5. Follow up to 2 nested iframe hops
                if (depth < 2) {
                    val nestedIframes = ProviderCryptoAndParsers.extractIframeSrcs(embedHtml)
                        .map { ProviderCryptoAndParsers.absoluteUrl(embedFinalUrl, it) }
                        .filter { it.startsWith("http", true) && !it.equals(embedFinalUrl, true) }
                        .take(2)
                    for (nestedUrl in nestedIframes) {
                        resolveSingleEmbedUrl(nestedUrl, embedFinalUrl, depth + 1)?.let { return it }
                    }
                }
            }

            // 6. Last-resort Chromium WebView embed sniffer (only at root depth, safe no-op without Android Context)
            if (depth == 0) {
                val sniffed = MiruroWebViewResolver.sniffEmbedStream(
                    embedUrl = embedFinalUrl,
                    referer = referer,
                    timeoutMs = 5_500L
                )
                if (sniffed != null && sniffed.streamUrl.isNotBlank()) {
                    return embedFinalUrl to sniffed
                }
            }
            return null
        }

        candidates.map { candidate ->
            async {
                if (candidate.embedUrl.isBlank()) {
                    return@async listOf(candidate.server)
                }
                val cacheKey = "${candidate.embedUrl}|${candidate.server.referer}"
                val newDeferred = CompletableDeferred<Pair<String, MiruroEmbedStream>?>()
                val existing = dedupCache.putIfAbsent(cacheKey, newDeferred)
                val resolvedPair = if (existing != null) {
                    withTimeoutOrNull(8_500L) { existing.await() }
                } else {
                    val outcome = withTimeoutOrNull(8_500L) {
                        runCatching {
                            resolveSingleEmbedUrl(
                                embedUrl = candidate.embedUrl,
                                referer = candidate.server.referer.ifBlank { "$origin/" },
                                depth = 0
                            )
                        }.getOrNull()
                    }
                    newDeferred.complete(outcome)
                    outcome
                }

                val effectiveEmbedUrl = resolvedPair?.first ?: candidate.embedUrl
                val extracted = resolvedPair?.second
                if (extracted != null && extracted.streamUrl.isNotBlank()) {
                    val embedOrigin = ProviderHttpHelper.originFrom(effectiveEmbedUrl)
                    val resolvedReferer = extracted.referer.ifBlank {
                        if (embedOrigin.isNotBlank()) "$embedOrigin/" else candidate.server.referer.ifBlank { "$origin/" }
                    }
                    val resolvedOrigin = ProviderHttpHelper.originFrom(resolvedReferer).ifBlank { embedOrigin }
                    val mergedHeaders = linkedMapOf<String, String>().apply {
                        putAll(candidate.server.extraHeaders)
                        putAll(extracted.headers)
                        if (resolvedReferer.isNotBlank() && keys.none { it.equals("Referer", ignoreCase = true) }) {
                            put("Referer", resolvedReferer)
                        }
                        if (resolvedOrigin.isNotBlank() && keys.none { it.equals("Origin", ignoreCase = true) }) {
                            put("Origin", resolvedOrigin)
                        }
                    }
                    extracted.subtitles.forEach { sub ->
                        val subUrl = ProviderCryptoAndParsers.absoluteUrl(effectiveEmbedUrl, sub.url)
                            .trim().replace(" ", "%20")
                        if (subUrl.startsWith("http", ignoreCase = true)) {
                            val fileLang = ProviderCryptoAndParsers.subtitleLanguageFromFilename(subUrl)
                            val mapped = fileLang?.let { ProviderCryptoAndParsers.MIRURO_SUBTITLE_LANGUAGES[it] }
                            val displayLabel = sub.label.takeIf {
                                it.isNotBlank() && !it.equals("Subtitle", true)
                            } ?: mapped?.second ?: "English"
                            val rawLang = sub.language.takeIf {
                                it.isNotBlank() && !it.equals("und", true)
                            } ?: mapped?.first ?: fileLang.orEmpty()
                            synchronized(subtitlesOut) {
                                subtitlesOut += SubtitleTrack(
                                    language = displayLabel,
                                    code = VttSubtitleParser.inferSubtitleCode(displayLabel, rawLang),
                                    sampleCue = "",
                                    url = subUrl,
                                    providerId = candidate.server.providerId,
                                    referer = resolvedReferer,
                                    headers = mergedHeaders
                                )
                            }
                        }
                    }
                    listOf(
                        candidate.server.copy(
                            kind = extracted.kind,
                            url = extracted.streamUrl,
                            referer = resolvedReferer,
                            extraHeaders = mergedHeaders,
                            playlistKey = extracted.playlistKey.ifBlank { candidate.server.playlistKey },
                            latencyMs = candidate.server.latencyMs - 10
                        ),
                        candidate.server.copy(
                            id = "${candidate.server.id}_fallback",
                            name = "${candidate.server.name} Embed"
                        )
                    )
                } else {
                    listOf(candidate.server)
                }
            }
        }.awaitAll().flatten()
    }

    private suspend fun tryMegaPlayEmbed(
        helper: ProviderHttpHelper,
        embedUrl: String,
        referer: String,
        pageHtml: String,
        baseHeaders: Map<String, String>
    ): MiruroEmbedStream? {
        val origin = ProviderHttpHelper.originFrom(embedUrl).ifBlank { "https://megaplay.buzz" }
        val sourceId = MEGAPLAY_DATA_ID_RE.find(pageHtml)?.groupValues?.get(1)
            ?: MEGAPLAY_PATH_ID_RE.find(embedUrl)?.groupValues?.get(1)
            ?: return null
        val encId = ProviderHttpHelper.enc(sourceId)
        val reqHeaders = baseHeaders + mapOf("X-Requested-With" to "XMLHttpRequest")
        val routeCandidates = buildList {
            MEGAPLAY_ROUTE_RE.findAll(pageHtml).forEach { add(it.groupValues[1].trimStart('/')) }
            add("stream/getSources")
        }.distinct()
        for (route in routeCandidates) {
            val url = "$origin/$route?id=$encId"
            val resp = runCatching {
                helper.getBytes(
                    url = url,
                    referer = "$origin/",
                    headers = reqHeaders,
                    userAgent = MIRURO_UA
                )
            }.getOrNull() ?: continue
            if (!resp.isSuccessful || resp.bytes.isEmpty()) continue
            val json = runCatching { JSONObject(resp.text()) }.getOrNull() ?: continue

            val subs = mutableListOf<MiruroEmbedSubtitle>()
            fun parseSubArray(arr: JSONArray?) {
                if (arr == null) return
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val u = o.optString("file").ifBlank { o.optString("url") }.trim()
                    if (!u.startsWith("http", true)) continue
                    val lbl = o.optString("label").ifBlank { "English" }
                    if (lbl.contains("thumbnail", true)) continue
                    subs += MiruroEmbedSubtitle(
                        label = lbl,
                        language = o.optString("kind").ifBlank { "en" },
                        url = u
                    )
                }
            }
            parseSubArray(json.optJSONArray("tracks") ?: json.optJSONArray("subtitles"))

            val plainDirect = when (val src = json.opt("sources")) {
                is JSONObject -> src.optString("file").ifBlank { src.optString("url") }
                is JSONArray -> src.optJSONObject(0)?.optString("file").orEmpty()
                    .ifBlank { src.optJSONObject(0)?.optString("url").orEmpty() }
                null -> ""
                else -> ""
            }.trim()

            var resolvedUrl = plainDirect
            if (resolvedUrl.isBlank()) {
                val enc = json.optString("enc").ifBlank { json.optString("sources") }.trim()
                if (enc.isNotBlank()) {
                    val decrypted = if (!enc.startsWith("[") && !enc.startsWith("{")) {
                        runCatching { ProviderCryptoAndParsers.decryptMegaPlayEnc(enc) }.getOrNull()
                    } else {
                        enc
                    }.orEmpty().trim()
                    resolvedUrl = when {
                        decrypted.startsWith("[") -> {
                            val arr = runCatching { JSONArray(decrypted) }.getOrNull()
                            arr?.optJSONObject(0)?.optString("file").orEmpty()
                                .ifBlank { arr?.optJSONObject(0)?.optString("url").orEmpty() }
                        }
                        decrypted.startsWith("{") -> {
                            val obj = runCatching { JSONObject(decrypted) }.getOrNull()
                            parseSubArray(obj?.optJSONArray("tracks") ?: obj?.optJSONArray("subtitles"))
                            obj?.optString("file").orEmpty()
                                .ifBlank { obj?.optJSONArray("sources")?.optJSONObject(0)?.optString("file").orEmpty() }
                        }
                        decrypted.startsWith("http", true) -> decrypted
                        else -> ""
                    }
                }
            }
            if (resolvedUrl.startsWith("http", true)) {
                val rewritten = MegaPlayCdnHealth.rewrite(resolvedUrl, "$origin/")
                val normalizedSubs = subs.map { sub ->
                    sub.copy(url = ProviderCryptoAndParsers.megaPlaySubtitleOnStreamHost(sub.url, rewritten))
                }
                val kind = if (rewritten.contains(".mp4", true) && !rewritten.contains(".m3u8", true)) "mp4" else "hls"
                return MiruroEmbedStream(
                    streamUrl = rewritten,
                    kind = kind,
                    subtitles = normalizedSubs,
                    referer = "$origin/",
                    headers = mapOf("Referer" to "$origin/", "Origin" to origin)
                )
            }
        }
        return null
    }

    private fun decodeMiruroPayload(bytes: ByteArray, contentType: String): String {
        val rawText = bytes.toString(Charsets.UTF_8).trimStart()
        val decoded = if (!contentType.contains("octet-stream", ignoreCase = true) &&
            (rawText.startsWith("{") || rawText.startsWith("["))
        ) {
            rawText
        } else {
            runCatching {
                ProviderCryptoAndParsers.decodeMiruroCatalogBody(bytes)
            }.getOrElse {
                rawText
            }
        }
        // Unwrap base64-encoded JSON envelopes if a mirror wraps payload under data/body/payload string.
        val trimmed = decoded.trimStart()
        if (trimmed.startsWith("{")) {
            val env = runCatching { JSONObject(trimmed) }.getOrNull()
            if (env != null && !env.has("tracks") && !env.has("providers") && !env.has("streams") && !env.has("sources") && !env.has("streaming")) {
                val b64 = (env.opt("data") as? String)
                    ?: (env.opt("payload") as? String)
                    ?: (env.opt("body") as? String)
                if (!b64.isNullOrBlank() && b64.length > 24 && !b64.trimStart().startsWith("{")) {
                    val innerBytes = runCatching { Base64Compat.decode(b64.trim()) }.getOrNull()
                    if (innerBytes != null && innerBytes.isNotEmpty()) {
                        val inner = runCatching {
                            ProviderCryptoAndParsers.decodeMiruroCatalogBody(innerBytes)
                        }.getOrElse { innerBytes.toString(Charsets.UTF_8) }
                        if (inner.trimStart().startsWith("{") || inner.trimStart().startsWith("[")) {
                            return inner
                        }
                    }
                }
            }
        }
        return decoded
    }

    private fun appendMiruroSubtitleArray(
        rawSubs: JSONArray,
        origin: String,
        providerId: String,
        referer: String,
        headers: Map<String, String>,
        out: MutableList<SubtitleTrack>
    ) {
        for (subIdx in 0 until rawSubs.length()) {
            val subObj = rawSubs.optJSONObject(subIdx) ?: continue
            val rawSubUrl = subObj.optString("file")
                .ifBlank { subObj.optString("url") }
                .ifBlank { subObj.optString("src") }
                .trim()
            if (rawSubUrl.isBlank()) continue
            val subUrl = when {
                rawSubUrl.startsWith("//") -> "https:$rawSubUrl"
                rawSubUrl.startsWith("/") -> "$origin$rawSubUrl"
                else -> rawSubUrl
            }.replace(" ", "%20")
            if (!subUrl.startsWith("http", ignoreCase = true)) continue
            val fileLang = ProviderCryptoAndParsers.subtitleLanguageFromFilename(subUrl)
            val fileMapped = fileLang?.let { ProviderCryptoAndParsers.MIRURO_SUBTITLE_LANGUAGES[it] }
            val rawCode = subObj.optString("srclang")
                .ifBlank { subObj.optString("language") }
                .ifBlank { subObj.optString("lang") }
                .ifBlank { fileMapped?.first ?: fileLang.orEmpty() }
            val label = subObj.optString("label")
                .ifBlank { subObj.optString("name") }
                .ifBlank { subObj.optString("language") }
                .ifBlank { subObj.optString("lang") }
                .ifBlank { subObj.optString("srclang") }
                .ifBlank { fileMapped?.second ?: fileLang?.uppercase(Locale.US) ?: "English" }
            val subKind = subObj.optString("kind")
            val subFormat = subObj.optString("format").lowercase(Locale.US)
            val hasExplicitSubFormat = subFormat == "vtt" || subFormat == "webvtt" || subFormat == "srt" || subFormat == "ass"
            val looksLikeImage = subUrl.endsWith(".jpg", true) ||
                subUrl.endsWith(".png", true) ||
                subUrl.endsWith(".webp", true)
            if (subKind.equals("thumbnails", true) ||
                subKind.equals("chapters", true) ||
                label.contains("thumbnail", true) ||
                subUrl.contains("sprite", true) ||
                subUrl.contains("/thumbnails", true) ||
                (looksLikeImage && !hasExplicitSubFormat)
            ) continue
            val code = VttSubtitleParser.inferSubtitleCode(label, rawCode)
            out += SubtitleTrack(
                language = label,
                code = code,
                sampleCue = "",
                url = subUrl,
                providerId = providerId,
                referer = referer,
                headers = headers
            )
        }
    }

    private data class ResolvedPlayPayload(
        val origin: String,
        val root: JSONObject,
        val tracks: JSONArray
    )

    private data class CachedEpisodeEntry(
        val result: MiruroExtractionResult,
        val timestampMs: Long
    )

    private data class RawServerCandidate(
        val server: StreamServer,
        val embedUrl: String
    )

    companion object {
        private const val MIRURO_UA = PlayerMediaCache.STREAM_USER_AGENT
        private const val EPISODE_CACHE_TTL_MS = 120_000L
        private val MEGAPLAY_DATA_ID_RE = Regex("""data-id\s*=\s*["'](\d+)["']""", RegexOption.IGNORE_CASE)
        private val MEGAPLAY_PATH_ID_RE = Regex("""/stream/s-\d+/(\d+)""", RegexOption.IGNORE_CASE)
        private val MEGAPLAY_ROUTE_RE = Regex("""["'](stream/getSources[\w/-]*)""", RegexOption.IGNORE_CASE)

        val DEFAULT_EMBED_CHILDREN_BY_PARENT = mapOf(
            "ally" to listOf("nun"),
            "bee" to listOf("bun"),
            "bonk" to listOf("twin"),
            "moo" to listOf("cog")
        )

        val MIRURO_MIRRORS = listOf(
            "https://www.miruro.cx",
            "https://miruro.cx",
            "https://www.miruro.to",
            "https://miruro.to",
            "https://www.miruro.tv",
            "https://miruro.tv",
            "https://www.miruro.com",
            "https://miruro.com",
            "https://www.miruro.moe",
            "https://miruro.moe",
            "https://www.miruro.bz",
            "https://miruro.bz",
            "https://www.miruro.ru",
            "https://miruro.ru",
            "https://www.miruro.online",
            "https://miruro.online",
            "https://www.miruro.net",
            "https://www.miruro.org",
            "https://www.miruro.pw"
        )
    }
}
