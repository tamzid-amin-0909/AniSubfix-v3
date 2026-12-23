package com.example.data.remote.providers

import com.example.data.model.EpisodeStreamResponse
import com.example.data.model.StreamServer
import com.example.data.model.SubtitleTrack
import com.example.data.player.VttSubtitleParser
import com.example.data.remote.anilist.AniListGraphQlClient
import com.example.data.remote.anilist.AniListMapper
import com.example.util.AniLabDiagnosticLogger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.ConnectException
import java.net.URI
import java.net.UnknownHostException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

internal class StreamAggregatorRepository(
    okHttpClient: OkHttpClient,
    private val aniListClient: AniListGraphQlClient,
    private val useAnililiBackend: Boolean = false
) {
    private val http = ProviderHttpHelper(okHttpClient)
    private val probeClient = okHttpClient.newBuilder()
        .addInterceptor { chain ->
            val req = chain.request().newBuilder()
                .header(com.example.data.remote.network.CloudflareInterceptor.NO_CF_PROMPT_HEADER, "1")
                .build()
            chain.proceed(req)
        }
        .connectTimeout(3000, TimeUnit.MILLISECONDS)
        .readTimeout(3200, TimeUnit.MILLISECONDS)
        .callTimeout(4500, TimeUnit.MILLISECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()
    private val miruro = MiruroCatalogExtractor(http)
    private val part1 = NativeStreamProvidersPart1(http)
    private val part2 = NativeStreamProvidersPart2(http, part1)
    private val aniSkip = AniSkipClient(okHttpClient)
    private val bgScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private data class CachedEpisodeResult(
        val response: EpisodeStreamResponse,
        val timestampMs: Long
    )

    internal data class ReachabilityEntry(
        val keep: Boolean,
        val verifiedWorking: Boolean,
        val timestampMs: Long
    )

    private val episodeCache = ConcurrentHashMap<String, CachedEpisodeResult>()
    private val resolveMediaCache = ConcurrentHashMap<Int, ProviderResolveMedia>()
    private val resolveMediaByKeyCache = ConcurrentHashMap<String, ProviderResolveMedia>()
    private val subtitleProbeCache = ConcurrentHashMap<String, ReachabilityEntry>()
    private val serverProbeCache = ConcurrentHashMap<String, ReachabilityEntry>()
    private val failedProviderCache = ConcurrentHashMap<String, Long>()

    fun invalidateAnime(animeId: String) {
        val prefix = "${animeId}_"
        val colonPrefix = "${animeId}:"
        episodeCache.keys.filter { it.startsWith(prefix) }.forEach { episodeCache.remove(it) }
        failedProviderCache.keys.filter { it.startsWith(colonPrefix) }.forEach { failedProviderCache.remove(it) }
    }

    private fun markProviderFailed(animeId: String, episodeNumber: Int, providerId: String, audio: String) {
        val key = "${animeId}:${episodeNumber}:${providerId.lowercase()}:${audio.lowercase()}"
        failedProviderCache[key] = System.currentTimeMillis()
    }

    private fun isProviderRecentlyFailed(animeId: String, episodeNumber: Int, providerId: String, audio: String): Boolean {
        val key = "${animeId}:${episodeNumber}:${providerId.lowercase()}:${audio.lowercase()}"
        val ts = failedProviderCache[key] ?: return false
        if (System.currentTimeMillis() - ts > CACHE_TTL_MS) {
            failedProviderCache.remove(key)
            return false
        }
        return true
    }

    private suspend fun resolveMediaContext(animeId: String): Pair<ProviderResolveMedia, com.example.data.model.AnimeDetail?> {
        val malFromPrefix = animeId.takeIf { it.startsWith("mal_") }
            ?.removePrefix("mal_")
            ?.toIntOrNull()
        val numericId = if (malFromPrefix == null) animeId.removePrefix("al_").toIntOrNull() else null

        val cachedDetail = aniListClient.peekCachedDetail(animeId)?.anime
        val summary = AniListMapper.peekSummary(animeId)

        var resolvedAniListId = numericId
            ?: malFromPrefix?.let { AniListMapper.peekAniListIdByMalId(it)?.toIntOrNull() }
            ?: 0
        var resolvedMalId = cachedDetail?.malId
            ?: malFromPrefix
            ?: AniListMapper.peekMalId(animeId)

        val needDetailFetch = cachedDetail == null && (summary == null || summary.title.isBlank())
        val fetchedDetail = if (needDetailFetch) {
            withTimeoutOrNull(2_200L) {
                runCatching {
                    aniListClient.fetchAnimeDetail(
                        animeId = animeId,
                        preferMalPrimary = malFromPrefix != null,
                        skipSlowEnrichment = true
                    ).anime
                }.getOrNull()
            }
        } else null

        val effectiveDetail = cachedDetail ?: fetchedDetail
        if (resolvedMalId == null) {
            resolvedMalId = effectiveDetail?.malId ?: AniListMapper.peekMalId(animeId)
        }
        if (resolvedAniListId <= 0 && resolvedMalId != null && resolvedMalId > 0) {
            resolvedAniListId = AniListMapper.peekAniListIdByMalId(resolvedMalId)?.toIntOrNull()
                ?: withTimeoutOrNull(1_800L) {
                    aniListClient.resolveAniListIdByMalId(resolvedMalId)
                }
                ?: 0
        }

        val titles = buildList {
            effectiveDetail?.title?.takeIf { it.isNotBlank() }?.let { add(it) }
            effectiveDetail?.japaneseTitle?.takeIf { it.isNotBlank() }?.let { add(it) }
            summary?.title?.takeIf { it.isNotBlank() }?.let { add(it) }
            summary?.japaneseTitle?.takeIf { it.isNotBlank() }?.let { add(it) }
        }.ifEmpty { listOf("Anime $animeId") }.distinct()

        val media = ProviderResolveMedia(
            anilistId = resolvedAniListId,
            malId = resolvedMalId,
            titles = titles,
            year = effectiveDetail?.year ?: summary?.year?.takeIf { it > 0 },
            totalEpisodes = (effectiveDetail?.totalEpisodes ?: summary?.totalEpisodes ?: 12)
        )
        if (resolvedAniListId > 0) {
            resolveMediaCache[resolvedAniListId] = media
        }
        resolveMediaByKeyCache[animeId] = media
        return media to effectiveDetail
    }

    internal fun isDirectPlayableServer(server: StreamServer): Boolean =
        server.url.isNotBlank() &&
            !server.kind.equals("embed", ignoreCase = true) &&
            !server.kind.equals("iframe", ignoreCase = true) &&
            !server.kind.equals("ondemand", ignoreCase = true)

    internal fun isDownloadableDirectServer(server: StreamServer): Boolean =
        isDirectPlayableServer(server) &&
            !server.url.contains("/embed", ignoreCase = true) &&
            !server.url.startsWith("file://", ignoreCase = true)

    internal suspend fun filterWorkingServers(servers: List<StreamServer>): List<StreamServer> =
        verifyServersBatch(servers)

    internal suspend fun verifyServerReachability(server: StreamServer): ReachabilityEntry {
        val rawUrl = server.url.trim()
        if (rawUrl.isBlank()) {
            return ReachabilityEntry(keep = false, verifiedWorking = false, timestampMs = System.currentTimeMillis())
        }
        if (rawUrl.startsWith("file://", true) || server.kind.equals("ondemand", true)) {
            return ReachabilityEntry(keep = true, verifiedWorking = true, timestampMs = System.currentTimeMillis())
        }
        if (!rawUrl.startsWith("http://", true) && !rawUrl.startsWith("https://", true)) {
            return ReachabilityEntry(keep = false, verifiedWorking = false, timestampMs = System.currentTimeMillis())
        }
        val now = System.currentTimeMillis()
        serverProbeCache[rawUrl]?.let { cached ->
            if (now - cached.timestampMs < PROBE_CACHE_TTL_MS) return cached
        }

        fun applyCommonHeaders(builder: Request.Builder) {
            val seenHeaders = mutableSetOf<String>()
            var resolvedReferer = server.referer.trim()
            server.extraHeaders.forEach { (k, v) ->
                if (k.isNotBlank() && v.isNotBlank()) {
                    builder.header(k, v)
                    seenHeaders += k.lowercase()
                    if (k.equals("Referer", ignoreCase = true) && resolvedReferer.isBlank()) {
                        resolvedReferer = v.trim()
                    }
                }
            }
            if (resolvedReferer.isNotBlank() && "referer" !in seenHeaders) {
                builder.header("Referer", resolvedReferer)
            }
        }

        fun readPreviewBytes(resp: okhttp3.Response, maxBytes: Int = 2048): ByteArray {
            val source = resp.body?.source() ?: return ByteArray(0)
            return runCatching {
                val buffer = okio.Buffer()
                var total = 0L
                while (total < maxBytes) {
                    val read = source.read(buffer, (maxBytes - total).coerceAtLeast(1L))
                    if (read <= 0L) break
                    total += read
                }
                buffer.readByteArray()
            }.getOrElse { ByteArray(0) }
        }

        if (server.kind.equals("embed", true) || server.kind.equals("iframe", true)) {
            val req = Request.Builder()
                .url(rawUrl)
                .header("User-Agent", PROBE_UA)
                .header("Accept", "text/html,application/xhtml+xml,*/*;q=0.9")
                .apply { applyCommonHeaders(this) }
                .get()
                .build()
            var shouldCacheResult = true
            val entry = runCatching {
                probeClient.newCall(req).execute().use { resp ->
                    if (resp.code == 403 || resp.code == 429 || resp.code in 502..504) {
                        shouldCacheResult = false
                        return@use ReachabilityEntry(keep = true, verifiedWorking = false, timestampMs = now)
                    }
                    if (!resp.isSuccessful) {
                        return@use ReachabilityEntry(keep = false, verifiedWorking = false, timestampMs = now)
                    }
                    val bytes = readPreviewBytes(resp)
                    if (bytes.isEmpty()) {
                        return@use ReachabilityEntry(keep = false, verifiedWorking = false, timestampMs = now)
                    }
                    val preview = String(bytes, Charsets.UTF_8).lowercase()
                    val deadEmbedText = preview.contains("video not found") ||
                        preview.contains("file was deleted") ||
                        preview.contains("file has been deleted") ||
                        preview.contains("no longer available") ||
                        preview.contains("error code: 232011") ||
                        preview.contains("<title>404") ||
                        preview.contains("404 not found") ||
                        preview.contains("access denied")
                    ReachabilityEntry(
                        keep = !deadEmbedText,
                        verifiedWorking = !deadEmbedText,
                        timestampMs = now
                    )
                }
            }.getOrElse { err ->
                shouldCacheResult = false
                val transientTimeout = err is java.io.InterruptedIOException
                ReachabilityEntry(keep = transientTimeout, verifiedWorking = false, timestampMs = now)
            }
            if (shouldCacheResult) {
                serverProbeCache[rawUrl] = entry
            }
            return entry
        }

        val resolvedReferer = server.referer.trim().ifBlank {
            server.extraHeaders.entries.firstOrNull { it.key.equals("Referer", ignoreCase = true) }?.value?.trim().orEmpty()
        }
        val probeUrl = com.example.data.remote.network.MegaPlayCdnHealth.rewrite(
            rawUrl,
            resolvedReferer.takeIf { it.isNotBlank() }
        )

        val isFlixcloudEncrypted = server.playlistKey.isNotBlank() && ':' !in server.playlistKey

        fun isFlixcloudEncryptedPreviewValid(rawBytes: ByteArray, trimmedStart: String): Boolean {
            if (!isFlixcloudEncrypted) return false
            val fullDecoded = com.example.data.player.decodeFlixcloudPlaylist(rawBytes, server.playlistKey)
            if (fullDecoded != null) return true
            val prefixLen = (trimmedStart.length / 4) * 4
            if (prefixLen < 4) return false
            return runCatching {
                val key = com.example.data.player.decodeBase64StrictOrUrlSafe(server.playlistKey)
                val enc = com.example.data.player.decodeBase64StrictOrUrlSafe(trimmedStart.substring(0, prefixLen))
                if (key.isEmpty() || enc.size < 7) return@runCatching false
                val decodedPrefix = ByteArray(7) { idx ->
                    (enc[idx].toInt() xor key[idx % key.size].toInt()).toByte()
                }
                String(decodedPrefix, Charsets.UTF_8).startsWith("#EXTM3U", ignoreCase = true)
            }.getOrDefault(false)
        }

        val directHeaders = com.example.data.player.mediaRequestHeaders(
            referer = resolvedReferer.takeIf { it.isNotBlank() },
            userAgent = PROBE_UA,
            extraHeaders = server.extraHeaders
        )

        var shouldCacheResult = true

        fun evaluateDirectResponse(resp: okhttp3.Response): ReachabilityEntry {
            val code = resp.code
            if (code == 403 || code == 429 || code in 502..504) {
                shouldCacheResult = false
                return ReachabilityEntry(keep = true, verifiedWorking = false, timestampMs = now)
            }
            if (!resp.isSuccessful && code != 206) {
                return ReachabilityEntry(keep = false, verifiedWorking = false, timestampMs = now)
            }
            val bytes = readPreviewBytes(resp)
            if (bytes.isEmpty()) {
                return ReachabilityEntry(keep = false, verifiedWorking = false, timestampMs = now)
            }
            val preview = String(bytes, Charsets.UTF_8)
            val trimmedStart = preview.trimStart('\uFEFF', ' ', '\t', '\r', '\n')
            val flixcloudDecoded = isFlixcloudEncryptedPreviewValid(bytes, trimmedStart)
            val looksHtml = VttSubtitleParser.looksLikeHtmlOrErrorPage(preview) &&
                !trimmedStart.startsWith("#EXTM3U", ignoreCase = true) &&
                !flixcloudDecoded
            if (looksHtml) {
                return ReachabilityEntry(keep = false, verifiedWorking = false, timestampMs = now)
            }
            val contentType = resp.header("Content-Type").orEmpty().lowercase()
            val isM3u8Expected = server.kind.equals("hls", ignoreCase = true) ||
                probeUrl.contains(".m3u8", ignoreCase = true) ||
                contentType.contains("mpegurl")
            if (isM3u8Expected &&
                !preview.contains("#EXTM3U", ignoreCase = true) &&
                !flixcloudDecoded &&
                !isFlixcloudEncrypted
            ) {
                return ReachabilityEntry(keep = false, verifiedWorking = false, timestampMs = now)
            }
            val isDashExpected = server.kind.equals("dash", ignoreCase = true) ||
                probeUrl.contains(".mpd", ignoreCase = true) ||
                contentType.contains("dash+xml")
            if (isDashExpected && !preview.contains("<MPD", ignoreCase = true)) {
                return ReachabilityEntry(keep = false, verifiedWorking = false, timestampMs = now)
            }
            return ReachabilityEntry(keep = true, verifiedWorking = true, timestampMs = now)
        }

        val rangeReq = Request.Builder()
            .url(probeUrl)
            .header("User-Agent", PROBE_UA)
            .header("Accept", "*/*")
            .header("Range", "bytes=0-2047")
            .apply {
                directHeaders.forEach { (k, v) ->
                    if (k.isNotBlank() && v.isNotBlank()) header(k, v)
                }
            }
            .get()
            .build()

        val entry = runCatching {
            var result: ReachabilityEntry? = null
            var retryPlainGet = false
            probeClient.newCall(rangeReq).execute().use { resp ->
                if (resp.code == 400 || resp.code == 403 || resp.code == 405 || resp.code == 416 || resp.code == 500 || resp.code == 501) {
                    retryPlainGet = true
                } else {
                    result = evaluateDirectResponse(resp)
                }
            }
            if (retryPlainGet) {
                val plainReq = Request.Builder()
                    .url(probeUrl)
                    .header("User-Agent", PROBE_UA)
                    .header("Accept", "*/*")
                    .apply {
                        directHeaders.forEach { (k, v) ->
                            if (k.isNotBlank() && v.isNotBlank()) header(k, v)
                        }
                    }
                    .get()
                    .build()
                probeClient.newCall(plainReq).execute().use { resp2 ->
                    result = evaluateDirectResponse(resp2)
                }
            }
            result ?: ReachabilityEntry(keep = false, verifiedWorking = false, timestampMs = now)
        }.getOrElse { err ->
            shouldCacheResult = false
            val transientOrHostQuirk = err is java.io.InterruptedIOException ||
                err is javax.net.ssl.SSLException ||
                err is java.net.ProtocolException
            ReachabilityEntry(keep = transientOrHostQuirk, verifiedWorking = false, timestampMs = now)
        }
        if (shouldCacheResult) {
            serverProbeCache[rawUrl] = entry
        }
        return entry
    }

    private suspend fun isDeadSubtitleHead(track: SubtitleTrack): Boolean {
        val normalizedUrl = VttSubtitleParser.normalizeSubtitleUrl(track.url)
        if (!normalizedUrl.startsWith("http://", true) && !normalizedUrl.startsWith("https://", true)) {
            return true
        }
        val allowMaskedExtension = ProviderCatalog.isMiruro(track.providerId)
        if (!allowMaskedExtension &&
            (normalizedUrl.endsWith(".jpg", true) ||
                normalizedUrl.endsWith(".png", true) ||
                normalizedUrl.endsWith(".webp", true))
        ) {
            return true
        }
        val now = System.currentTimeMillis()
        subtitleProbeCache[normalizedUrl]?.let { cached ->
            if (now - cached.timestampMs < PROBE_CACHE_TTL_MS) return !cached.keep
        }

        val reqBuilder = Request.Builder()
            .url(normalizedUrl)
            .header("User-Agent", PROBE_UA)
            .header("Accept", "text/vtt,application/x-subrip,text/plain,*/*")
            .head()
        val addedKeys = mutableSetOf<String>()
        track.headers.forEach { (k, v) ->
            if (k.isBlank() || v.isBlank()) return@forEach
            reqBuilder.header(k, v)
            addedKeys += k.lowercase()
        }
        if (track.referer.isNotBlank() && "referer" !in addedKeys) {
            reqBuilder.header("Referer", track.referer)
        }

        val dead = runCatching {
            probeClient.newCall(reqBuilder.build()).execute().use { resp ->
                val code = resp.code
                val isGone = code == 404 || code == 410
                if (isGone) {
                    AniLabDiagnosticLogger.logSubtitle(
                        "SUB_HEAD_404_DROP",
                        "code=$code lang='${track.language}' url=${normalizedUrl.take(110)}"
                    )
                }
                isGone
            }
        }.getOrElse { false }
        subtitleProbeCache[normalizedUrl] = ReachabilityEntry(
            keep = !dead,
            verifiedWorking = !dead,
            timestampMs = now
        )
        return dead
    }

    private suspend fun verifyServersBatch(servers: List<StreamServer>): List<StreamServer> {
        if (servers.isEmpty()) return emptyList()
        return coroutineScope {
            servers.map { srv ->
                async {
                    val entry = verifyServerReachability(srv)
                    if (entry.keep) srv to entry.verifiedWorking else null
                }
            }.awaitAll()
                .filterNotNull()
                .sortedByDescending { it.second }
                .map { it.first }
        }
    }

    private fun isCandidateSubtitleUrlValid(url: String, providerId: String = ""): Boolean {
        val norm = VttSubtitleParser.normalizeSubtitleUrl(url)
        if (!norm.startsWith("http://", true) && !norm.startsWith("https://", true)) return false
        if (ProviderCatalog.isMiruro(providerId)) return true
        return !norm.endsWith(".jpg", true) &&
            !norm.endsWith(".png", true) &&
            !norm.endsWith(".webp", true)
    }

    suspend fun getEpisodeStream(
        animeId: String,
        episodeNumber: Int,
        showAdultServers: Boolean = true,
        onlyEnglishAndJapaneseSubs: Boolean = true,
        onProgressiveUpdate: ((EpisodeStreamResponse) -> Unit)? = null
    ): EpisodeStreamResponse {
        val streamStartMs = System.nanoTime() / 1_000_000L
        val effectiveShowAdult = true
        val cacheKey = "${animeId}_${episodeNumber}_${effectiveShowAdult}_$onlyEnglishAndJapaneseSubs"
        val now = System.currentTimeMillis()
        episodeCache[cacheKey]?.let { cached ->
            val cacheCompleteEnough = onProgressiveUpdate != null || cached.response.isResolutionComplete
            if (cacheCompleteEnough &&
                now - cached.timestampMs < CACHE_TTL_MS &&
                cached.response.servers.any { isDirectPlayableServer(it) }
            ) {
                val cachedDetail = aniListClient.peekCachedDetail(animeId)?.anime
                val freshTotal = maxOf(
                    cached.response.totalAvailableEpisodes,
                    cachedDetail?.episodes?.maxOfOrNull { it.number } ?: 0,
                    cachedDetail?.totalEpisodes ?: 0,
                    episodeNumber
                ).coerceAtLeast(1)
                val cachedAlId = animeId.removePrefix("al_").toIntOrNull()
                    ?.takeIf { !animeId.startsWith("mal_") && it > 0 }
                val freshFillers = cachedDetail?.episodes
                    ?.filter { it.isFiller }
                    ?.map { it.number }
                    ?.toSet()
                    ?.takeIf { it.isNotEmpty() }
                    ?: aniListClient.peekFillerEpisodes(cachedAlId, cachedDetail?.malId ?: cached.response.malId)
                        ?.takeIf { it.isNotEmpty() }
                    ?: cached.response.fillerEpisodes
                val liveFilteredServers = cached.response.servers.filter { srv ->
                    if (srv.kind.equals("ondemand", ignoreCase = true)) {
                        !isProviderRecentlyFailed(animeId, episodeNumber, srv.providerId, srv.audioCode)
                    } else {
                        serverProbeCache[srv.url.trim()]?.keep != false
                    }
                }
                if (liveFilteredServers.any { isDirectPlayableServer(it) }) {
                    return cached.response.copy(
                        servers = liveFilteredServers,
                        totalAvailableEpisodes = freshTotal,
                        nextEpisodeNumber = if (episodeNumber < freshTotal) episodeNumber + 1 else null,
                        fillerEpisodes = freshFillers,
                        isResolutionComplete = cached.response.isResolutionComplete
                    )
                }
            }
        }

        val (resolvedMediaBase, detail) = resolveMediaContext(animeId)
        val summary = AniListMapper.peekSummary(animeId)
        val resolveMedia = resolvedMediaBase.copy(
            totalEpisodes = resolvedMediaBase.totalEpisodes.coerceAtLeast(episodeNumber)
        )

        val stateMutex = Mutex()
        val resolvedServers = mutableListOf<StreamServer>()
        val collectedSubs = mutableListOf<SubtitleTrack>()
        val deadServerUrls = mutableSetOf<String>()
        val deadSubtitleUrls = mutableSetOf<String>()
        var introStart: Int? = null
        var introEnd: Int? = null
        var outroStart: Int? = null
        var outroEnd: Int? = null
        var recapStart: Int? = null
        var recapEnd: Int? = null

        val isRxOrHentai = detail?.isAdult == true ||
            detail?.ageRating?.startsWith("Rx", ignoreCase = true) == true ||
            detail?.genres?.any { it.equals("Hentai", ignoreCase = true) || it.equals("Erotica", ignoreCase = true) } == true ||
            summary?.isAdult == true ||
            summary?.ageRating?.startsWith("Rx", ignoreCase = true) == true ||
            summary?.genres?.any { it.equals("Hentai", ignoreCase = true) || it.equals("Erotica", ignoreCase = true) } == true
        val fastNativeIds = if (isRxOrHentai) {
            ProviderCatalog.rxPriorityOrder
        } else {
            listOf("anipm", "anichan", "zoko", "anikoto", "animeheaven")
        }
        val checkedSubProviders = fastNativeIds.toMutableSet()
        val checkedDubProviders = (fastNativeIds - setOf("animeheaven", "hanime", "hstream", "hentaihaven")).toMutableSet()
        val miruroDone = AtomicBoolean(isRxOrHentai || (resolveMedia.anilistId <= 0 && (resolveMedia.malId ?: 0) <= 0))
        val detailFillersInitial = detail?.episodes?.filter { it.isFiller }?.map { it.number }?.toSet().orEmpty()
        var resolvedFillerEpisodes: Set<Int> = detailFillersInitial.ifEmpty {
            aniListClient.peekFillerEpisodes(resolveMedia.anilistId, resolveMedia.malId).orEmpty()
        }

        fun buildSnapshot(isResolutionComplete: Boolean): EpisodeStreamResponse {
            val miruroMatched = miruroDone.get() || ((resolveMedia.anilistId > 0 || (resolveMedia.malId ?: 0) > 0) &&
                resolvedServers.any { ProviderCatalog.isMiruro(it.providerId) })
            val effectiveCheckedSub = checkedSubProviders.toMutableSet().apply {
                if (miruroMatched) addAll(ProviderCatalog.miruroKeys)
            }
            val effectiveCheckedDub = checkedDubProviders.toMutableSet().apply {
                if (miruroMatched) addAll(ProviderCatalog.miruroKeys)
            }

            val hasMetadataDubHint = (detail?.dubEpisodes ?: summary?.dubEpisodes ?: 0) >= episodeNumber
            val hasResolvedDub = resolvedServers.any {
                it.audioType.equals("Dub", ignoreCase = true) && it.url.isNotBlank()
            }
            val isEpisodeDubAvailable = hasResolvedDub || hasMetadataDubHint
            val isUnreleasedUpcoming = (detail?.status ?: summary?.status).equals("Upcoming", ignoreCase = true) &&
                resolvedServers.isEmpty()

            // Keep ALL resolved servers (working first, then non-working last so users can still inspect/try them)
            val allResolved = resolvedServers.filter { it.url.isNotBlank() }
            val liveResolved = allResolved.sortedWith(
                compareByDescending<StreamServer> {
                    it.url !in deadServerUrls && serverProbeCache[it.url]?.keep != false
                }
                    .thenByDescending { serverProbeCache[it.url]?.verifiedWorking == true }
                    .thenBy { it.kind.equals("embed", true) || it.kind.equals("iframe", true) }
                    .thenBy { srv ->
                        if (isRxOrHentai) {
                            ProviderCatalog.rxPriorityIndex(srv.providerId)
                        } else {
                            // Prefer ready non-embed Miruro servers ahead of AniKoto and other native servers
                            if (ProviderCatalog.isMiruro(srv.providerId) &&
                                !srv.kind.equals("embed", true) &&
                                !srv.kind.equals("iframe", true)
                            ) 0 else 1
                        }
                    }
                    .thenBy { ProviderCatalog.findById(it.providerId)?.priority ?: 50 }
                    .thenBy { it.latencyMs }
            )

            val readyKeys = liveResolved.map { "${it.providerId.lowercase()}:${it.audioCode.lowercase()}" }.toSet()
            val catalogSpecs = if (isUnreleasedUpcoming) {
                emptyList()
            } else {
                val base = ProviderCatalog.serversForSettings(effectiveShowAdult)
                    .filter { spec ->
                        spec.id != "onepace" || resolveMedia.anilistId == 21
                    }
                if (isRxOrHentai) {
                    base.sortedWith(
                        compareBy<ProviderDescriptor> { ProviderCatalog.rxPriorityIndex(it.id) }
                            .thenBy { it.priority }
                    )
                } else {
                    base
                }
            }

            val onDemandServers = mutableListOf<StreamServer>()
            catalogSpecs.forEach { spec ->
                if (!spec.supportsSub && !spec.supportsDub) return@forEach
                // Always keep unresolved providers (including Hanime, HStream/HDash, Hentai Haven,
                // AnimePahe, Ani.pm, Zoko, etc.) visible in the server list as retryable on-demand
                // entries rather than hiding them after an initial timeout or failure.
                if (spec.supportsSub && "${spec.id}:sub" !in readyKeys) {
                    onDemandServers += StreamServer(
                        id = "ondemand_${spec.id}_sub",
                        name = spec.label,
                        quality = "On-Demand",
                        audioType = "Sub",
                        latencyMs = spec.priority * 15,
                        kind = "ondemand",
                        url = "",
                        referer = "",
                        providerId = spec.id,
                        audioCode = "sub",
                        isAdult = spec.isAdult
                    )
                }
                if (isEpisodeDubAvailable &&
                    spec.supportsDub &&
                    "${spec.id}:dub" !in readyKeys
                ) {
                    onDemandServers += StreamServer(
                        id = "ondemand_${spec.id}_dub",
                        name = spec.label,
                        quality = "On-Demand",
                        audioType = "Dub",
                        latencyMs = spec.priority * 15 + 5,
                        kind = "ondemand",
                        url = "",
                        referer = "",
                        providerId = spec.id,
                        audioCode = "dub",
                        isAdult = spec.isAdult
                    )
                }
            }

            val rawMerged = (liveResolved + onDemandServers)
                .distinctBy { "${it.id}_${it.audioCode}" }
            // Strip "• somename" suffix and number duplicate server names within each audio tab
            val cleaned = rawMerged.map { srv ->
                val clean = ProviderCatalog.cleanBaseName(srv.name)
                if (clean != srv.name) srv.copy(name = clean) else srv
            }
            val totalsByAudioAndName = cleaned.groupingBy {
                "${it.audioCode.lowercase()}|${it.name.lowercase()}"
            }.eachCount()
            val seenByAudioAndName = HashMap<String, Int>()
            val mergedServers = cleaned.map { srv ->
                val key = "${srv.audioCode.lowercase()}|${srv.name.lowercase()}"
                if ((totalsByAudioAndName[key] ?: 0) > 1) {
                    val idx = (seenByAudioAndName[key] ?: 0) + 1
                    seenByAudioAndName[key] = idx
                    srv.copy(name = "${srv.name} • $idx")
                } else {
                    srv
                }
            }

            val directUrlsByProvider = liveResolved
                .filter { isDirectPlayableServer(it) }
                .associate { it.providerId.lowercase() to it.url }
            val fallbackDirectUrl = liveResolved.firstOrNull { isDirectPlayableServer(it) }?.url.orEmpty()

            val rewrittenSubs = collectedSubs.mapNotNull { rawSub ->
                val rawUrl = rawSub.url.trim()
                if (rawUrl.isBlank() || rawSub.code.equals("OFF", ignoreCase = true)) return@mapNotNull null
                val streamForHost = directUrlsByProvider[rawSub.providerId.lowercase()].orEmpty()
                    .ifBlank { fallbackDirectUrl }
                val rewrittenUrl = if (streamForHost.isNotBlank()) {
                    ProviderCryptoAndParsers.megaPlaySubtitleOnStreamHost(rawUrl, streamForHost)
                } else {
                    rawUrl
                }
                val normUrl = VttSubtitleParser.normalizeSubtitleUrl(rewrittenUrl)
                if (!isCandidateSubtitleUrlValid(normUrl, rawSub.providerId) ||
                    normUrl in deadSubtitleUrls ||
                    subtitleProbeCache[normUrl]?.keep == false
                ) {
                    return@mapNotNull null
                }
                if (normUrl != rawSub.url) rawSub.copy(url = normUrl) else rawSub
            }.distinctBy { it.url.trim() }

            val filteredSubs = VttSubtitleParser.filterSubtitlesForMenu(
                tracks = rewrittenSubs,
                onlyEnJa = onlyEnglishAndJapaneseSubs
            )
            AniLabDiagnosticLogger.logSubtitle(
                "SUB_SNAPSHOT",
                "ep=$episodeNumber complete=$isResolutionComplete raw=${collectedSubs.size} filtered=${filteredSubs.size} onlyEnJa=$onlyEnglishAndJapaneseSubs"
            )

            val finalSubs = filteredSubs + listOf(
                SubtitleTrack(language = "Off", code = "OFF", sampleCue = "", url = "")
            )

            val epItem = detail?.episodes?.firstOrNull { it.number == episodeNumber }
            val totalEps = maxOf(
                resolveMedia.totalEpisodes,
                detail?.episodes?.maxOfOrNull { it.number } ?: 0,
                episodeNumber
            ).coerceAtLeast(1)

            val resolvedFillers = if (resolvedFillerEpisodes.isNotEmpty()) {
                resolvedFillerEpisodes
            } else {
                aniListClient.peekFillerEpisodes(resolveMedia.anilistId, resolveMedia.malId).orEmpty()
            }

            return EpisodeStreamResponse(
                animeId = animeId,
                animeTitle = detail?.title ?: resolveMedia.titles.first(),
                posterKey = detail?.posterKey ?: summary?.posterKey.orEmpty(),
                accentColor = detail?.accentColor ?: summary?.accentColor ?: "#D9232E",
                episodeNumber = episodeNumber,
                episodeTitle = epItem?.title?.ifBlank { null } ?: "Episode $episodeNumber",
                durationSeconds = ((detail?.durationMinutes ?: summary?.durationMinutes) ?: 24).coerceAtLeast(1) * 60,
                servers = mergedServers,
                subtitles = finalSubs,
                introStartSeconds = introStart,
                introEndSeconds = introEnd,
                outroStartSeconds = outroStart,
                outroEndSeconds = outroEnd,
                recapStartSeconds = recapStart,
                recapEndSeconds = recapEnd,
                malId = resolveMedia.malId,
                prevEpisodeNumber = if (episodeNumber > 1) episodeNumber - 1 else null,
                nextEpisodeNumber = if (episodeNumber < totalEps) episodeNumber + 1 else null,
                totalAvailableEpisodes = totalEps,
                fillerEpisodes = resolvedFillers,
                isResolutionComplete = isResolutionComplete
            )
        }

        suspend fun processAndMergeResult(res: NativeProviderResult) {
            val verifiedServers = verifyServersBatch(res.servers)
            val verifiedUrls = verifiedServers.map { it.url }.toSet()
            val failedBatch = res.servers.filter { it.url.isNotBlank() && it.url !in verifiedUrls }
            val deadUrlsFromBatch = failedBatch.map { it.url }.toSet()

            val directForRewrite = verifiedServers.firstOrNull { isDirectPlayableServer(it) }?.url.orEmpty()
            val candidateSubs = res.subtitles.mapNotNull { sub ->
                val rewritten = if (directForRewrite.isNotBlank()) {
                    ProviderCryptoAndParsers.megaPlaySubtitleOnStreamHost(sub.url, directForRewrite)
                } else {
                    sub.url
                }
                val norm = VttSubtitleParser.normalizeSubtitleUrl(rewritten)
                if (!isCandidateSubtitleUrlValid(norm, sub.providerId) || subtitleProbeCache[norm]?.keep == false) {
                    return@mapNotNull null
                }
                if (norm != sub.url) sub.copy(url = norm) else sub
            }

            if (candidateSubs.isNotEmpty()) {
                AniLabDiagnosticLogger.logSubtitle(
                    "SUB_COLLECTED_BATCH",
                    "ep=$episodeNumber count=${candidateSubs.size} langs=${candidateSubs.take(4).joinToString { "${it.language}:${it.code}" }}"
                )
            }

            stateMutex.withLock {
                deadServerUrls += deadUrlsFromBatch
                resolvedServers += verifiedServers
                resolvedServers += failedBatch
                collectedSubs += candidateSubs
                if (introStart == null && res.introRange != null) {
                    introStart = res.introRange.first
                    introEnd = res.introRange.second
                }
                if (outroStart == null && res.outroRange != null) {
                    outroStart = res.outroRange.first
                    outroEnd = res.outroRange.second
                }
            }
        }

        fun hasPlayableDirectServer(): Boolean = resolvedServers.any {
            isDirectPlayableServer(it) && it.url !in deadServerUrls
        }

        if (onProgressiveUpdate != null) {
            val firstPlayableReady = CompletableDeferred<Unit>()
            val firstEmitted = AtomicBoolean(false)
            val allBackgroundDone = AtomicBoolean(false)

            if (resolvedFillerEpisodes.isEmpty()) {
                bgScope.launch {
                    val fetched = withTimeoutOrNull(4_000L) {
                        aniListClient.resolveFillerEpisodes(resolveMedia.anilistId, resolveMedia.malId)
                    }.orEmpty()
                    if (fetched.isNotEmpty()) {
                        val updated = stateMutex.withLock {
                            resolvedFillerEpisodes = fetched
                            if (firstEmitted.get()) {
                                buildSnapshot(isResolutionComplete = allBackgroundDone.get())
                            } else {
                                null
                            }
                        }
                        if (updated != null) {
                            episodeCache[cacheKey] = CachedEpisodeResult(updated, System.currentTimeMillis())
                            onProgressiveUpdate(updated)
                        }
                    }
                }
            }

            val miruroJob: Job? = if (!isRxOrHentai && (resolveMedia.anilistId > 0 || (resolveMedia.malId ?: 0) > 0)) {
                bgScope.launch {
                    val res = withTimeoutOrNull(22_000L) {
                        fetchMiruroViaAnililiOrFallback(
                            anilistId = resolveMedia.anilistId,
                            malId = resolveMedia.malId,
                            episodeNumber = episodeNumber,
                            allowCfPrompt = false
                        )
                    }
                    if (res != null) {
                        processAndMergeResult(res)
                        if (hasPlayableDirectServer()) firstPlayableReady.complete(Unit)
                    }
                    miruroDone.set(true)
                    if (firstEmitted.get()) {
                        val updated = stateMutex.withLock { buildSnapshot(isResolutionComplete = allBackgroundDone.get()) }
                        episodeCache[cacheKey] = CachedEpisodeResult(updated, System.currentTimeMillis())
                        onProgressiveUpdate(updated)
                    }
                }
            } else null

            val nativeJobs = fastNativeIds.flatMap { pid ->
                listOf("sub", "dub").mapNotNull { audio ->
                    if ((pid == "animeheaven" || pid in ProviderCatalog.adultKeys) && audio == "dub") return@mapNotNull null
                    val timeoutMs = when {
                        pid in ProviderCatalog.adultKeys || pid == "animepahe" -> 35_000L
                        pid == "anipm" || pid == "uniquestream" || pid == "2dhive" -> 20_000L
                        else -> 12_000L
                    }
                    bgScope.launch {
                        val res = withTimeoutOrNull(timeoutMs) {
                            runCatching {
                                resolveProviderRaw(pid, resolveMedia, episodeNumber, audio, effectiveShowAdult)
                            }.getOrNull()
                        }
                        if (res != null) {
                            processAndMergeResult(res)
                            if (hasPlayableDirectServer()) firstPlayableReady.complete(Unit)
                            if (firstEmitted.get()) {
                                val updated = stateMutex.withLock { buildSnapshot(isResolutionComplete = allBackgroundDone.get()) }
                                episodeCache[cacheKey] = CachedEpisodeResult(updated, System.currentTimeMillis())
                                onProgressiveUpdate(updated)
                            }
                        }
                    }
                }
            }

            val skipJob = bgScope.launch {
                val mal = resolveMedia.malId ?: return@launch
                val skip = withTimeoutOrNull(2_500L) { aniSkip.fetchSkipTimes(mal, episodeNumber) } ?: return@launch
                stateMutex.withLock {
                    introStart = skip.intro?.first ?: introStart
                    introEnd = skip.intro?.second ?: introEnd
                    outroStart = skip.outro?.first ?: outroStart
                    outroEnd = skip.outro?.second ?: outroEnd
                    recapStart = skip.recap?.first ?: recapStart
                    recapEnd = skip.recap?.second ?: recapEnd
                }
                if (firstEmitted.get()) {
                    val updated = stateMutex.withLock { buildSnapshot(isResolutionComplete = allBackgroundDone.get()) }
                    episodeCache[cacheKey] = CachedEpisodeResult(updated, System.currentTimeMillis())
                    onProgressiveUpdate(updated)
                }
            }

            // Full background orchestrator continues seamlessly even after 1s player entry
            val backgroundOrchestrator = bgScope.launch {
                miruroJob?.join()
                nativeJobs.forEach { it.join() }

                if (!stateMutex.withLock { hasPlayableDirectServer() }) {
                    val tier2Ids = listOf("hianime", "allanime", "animekai", "sudatchi", "kaa", "animeonsen", "uniquestream", "anizone")
                    coroutineScope {
                        tier2Ids.map { pid ->
                            async {
                                stateMutex.withLock { checkedSubProviders.add(pid) }
                                val res = withTimeoutOrNull(6_000L) {
                                    runCatching {
                                        resolveProviderRaw(pid, resolveMedia, episodeNumber, "sub", effectiveShowAdult)
                                    }.getOrNull()
                                }
                                if (res != null) {
                                    processAndMergeResult(res)
                                    if (hasPlayableDirectServer()) firstPlayableReady.complete(Unit)
                                    if (firstEmitted.get()) {
                                        val updated = stateMutex.withLock { buildSnapshot(isResolutionComplete = false) }
                                        episodeCache[cacheKey] = CachedEpisodeResult(updated, System.currentTimeMillis())
                                        onProgressiveUpdate(updated)
                                    }
                                }
                            }
                        }.awaitAll()
                    }
                }

                val needsDubCheck = stateMutex.withLock {
                    resolvedServers.none {
                        it.audioType.equals("Dub", ignoreCase = true) && isDirectPlayableServer(it) && it.url !in deadServerUrls
                    }
                }
                if (needsDubCheck) {
                    coroutineScope {
                        listOf("hianime", "allanime", "animekai").map { pid ->
                            async {
                                stateMutex.withLock { checkedDubProviders.add(pid) }
                                val res = withTimeoutOrNull(4_500L) {
                                    runCatching {
                                        resolveProviderRaw(pid, resolveMedia, episodeNumber, "dub", effectiveShowAdult)
                                    }.getOrNull()
                                }
                                if (res != null && res.servers.isNotEmpty()) {
                                    processAndMergeResult(res)
                                    if (firstEmitted.get()) {
                                        val updated = stateMutex.withLock { buildSnapshot(isResolutionComplete = false) }
                                        episodeCache[cacheKey] = CachedEpisodeResult(updated, System.currentTimeMillis())
                                        onProgressiveUpdate(updated)
                                    }
                                }
                            }
                        }.awaitAll()
                    }
                }

                runCatching { skipJob.join() }

                // Lightweight non-blocking HEAD check: only prune HTTP 404/410 tracks, never drop on Range/CORS quirks
                val snapshotForHead = stateMutex.withLock {
                    collectedSubs.filter { track ->
                        track.url !in deadSubtitleUrls &&
                            (!onlyEnglishAndJapaneseSubs || VttSubtitleParser.isEnglishOrJapaneseSubtitle(track.language, track.code))
                    }.distinctBy { it.url }
                }
                if (snapshotForHead.isNotEmpty()) {
                    val newlyDead = coroutineScope {
                        snapshotForHead.map { track ->
                            async { if (isDeadSubtitleHead(track)) track.url else null }
                        }.awaitAll().filterNotNull().toSet()
                    }
                    if (newlyDead.isNotEmpty()) {
                        stateMutex.withLock { deadSubtitleUrls += newlyDead }
                    }
                }

                val shouldEmitFinal = stateMutex.withLock {
                    allBackgroundDone.set(true)
                    firstEmitted.get()
                }
                firstPlayableReady.complete(Unit)
                if (shouldEmitFinal) {
                    val finalSnap = stateMutex.withLock { buildSnapshot(isResolutionComplete = true) }
                    episodeCache[cacheKey] = CachedEpisodeResult(finalSnap, System.currentTimeMillis())
                    onProgressiveUpdate(finalSnap)
                }
            }

            // Strictly cap initial play loading to ~1 second total, then enter PlayerScreen immediately
            val elapsedSetupMs = (System.nanoTime() / 1_000_000L) - streamStartMs
            val waitBudgetMs = (950L - elapsedSetupMs).coerceIn(450L, 950L)
            withTimeoutOrNull(waitBudgetMs) {
                firstPlayableReady.await()
                val usedMs = (System.nanoTime() / 1_000_000L) - streamStartMs
                val graceMs = (980L - usedMs).coerceIn(0L, 180L)
                if (graceMs > 0L) delay(graceMs)
            }

            val initial = stateMutex.withLock {
                firstEmitted.set(true)
                buildSnapshot(isResolutionComplete = allBackgroundDone.get())
            }
            episodeCache[cacheKey] = CachedEpisodeResult(initial, System.currentTimeMillis())
            return initial
        }

        // Synchronous path (e.g., download probe or tests)
        coroutineScope {
            val miruroDeferred = if (!isRxOrHentai && (resolveMedia.anilistId > 0 || (resolveMedia.malId ?: 0) > 0)) {
                async {
                    withTimeoutOrNull(22_000L) {
                        fetchMiruroViaAnililiOrFallback(
                            anilistId = resolveMedia.anilistId,
                            malId = resolveMedia.malId,
                            episodeNumber = episodeNumber,
                            allowCfPrompt = false
                        )
                    }
                }
            } else null

            val nativeDeferreds = fastNativeIds.flatMap { pid ->
                listOf("sub", "dub").mapNotNull { audio ->
                    if ((pid == "animeheaven" || pid in ProviderCatalog.adultKeys) && audio == "dub") return@mapNotNull null
                    val timeoutMs = when {
                        pid in ProviderCatalog.adultKeys || pid == "animepahe" -> 35_000L
                        pid == "anipm" || pid == "uniquestream" || pid == "2dhive" -> 20_000L
                        else -> 12_000L
                    }
                    async {
                        withTimeoutOrNull(timeoutMs) {
                            runCatching {
                                resolveProviderRaw(pid, resolveMedia, episodeNumber, audio, effectiveShowAdult)
                            }.getOrNull()
                        }
                    }
                }
            }

            val skipDeferred = async {
                val mal = resolveMedia.malId ?: return@async null
                withTimeoutOrNull(2_500L) {
                    aniSkip.fetchSkipTimes(mal, episodeNumber)
                }
            }

            miruroDeferred?.await()?.let { res ->
                processAndMergeResult(res)
            }
            miruroDone.set(true)

            nativeDeferreds.awaitAll().filterNotNull().forEach { res ->
                processAndMergeResult(res)
            }

            skipDeferred.await()?.let { skipResult ->
                introStart = skipResult.intro?.first ?: introStart
                introEnd = skipResult.intro?.second ?: introEnd
                outroStart = skipResult.outro?.first ?: outroStart
                outroEnd = skipResult.outro?.second ?: outroEnd
                recapStart = skipResult.recap?.first
                recapEnd = skipResult.recap?.second
            }
        }

        if (resolvedServers.none { isDirectPlayableServer(it) }) {
            val tier2Ids = listOf("hianime", "allanime", "animekai", "sudatchi", "kaa", "animeonsen", "uniquestream", "anizone")
            coroutineScope {
                tier2Ids.map { pid ->
                    checkedSubProviders.add(pid)
                    async {
                        withTimeoutOrNull(6_000L) {
                            runCatching {
                                resolveProviderRaw(pid, resolveMedia, episodeNumber, "sub", effectiveShowAdult)
                            }.getOrNull()
                        }
                    }
                }.awaitAll().filterNotNull().forEach { res ->
                    processAndMergeResult(res)
                }
            }
        }

        if (resolvedServers.none { it.audioType.equals("Dub", ignoreCase = true) && isDirectPlayableServer(it) }) {
            val quickDubIds = listOf("hianime", "allanime", "animekai")
            coroutineScope {
                quickDubIds.map { pid ->
                    checkedDubProviders.add(pid)
                    async {
                        withTimeoutOrNull(4_500L) {
                            runCatching {
                                resolveProviderRaw(pid, resolveMedia, episodeNumber, "dub", effectiveShowAdult)
                            }.getOrNull()
                        }
                    }
                }.awaitAll().filterNotNull().forEach { res ->
                    processAndMergeResult(res)
                }
            }
        }

        if (resolvedFillerEpisodes.isEmpty()) {
            val fetched = withTimeoutOrNull(2_000L) {
                aniListClient.resolveFillerEpisodes(resolveMedia.anilistId, resolveMedia.malId)
            }.orEmpty()
            if (fetched.isNotEmpty()) {
                resolvedFillerEpisodes = fetched
            }
        }

        val response = buildSnapshot(isResolutionComplete = true)
        episodeCache[cacheKey] = CachedEpisodeResult(response, System.currentTimeMillis())
        return response
    }

    internal data class DownloadServerBatchResult(
        val servers: List<StreamServer>,
        val subtitles: List<SubtitleTrack>,
        val triedProviderIds: Set<String>,
        val hasDubAvailable: Boolean
    )

    internal fun peekCachedEpisodeServers(
        animeId: String,
        episodeNumber: Int,
        onlyEnglishAndJapaneseSubs: Boolean = true
    ): DownloadServerBatchResult? {
        val now = System.currentTimeMillis()
        val cached = episodeCache["${animeId}_${episodeNumber}_true_$onlyEnglishAndJapaneseSubs"]
            ?: episodeCache["${animeId}_${episodeNumber}_true_${!onlyEnglishAndJapaneseSubs}"]
            ?: return null
        if (now - cached.timestampMs >= CACHE_TTL_MS) return null
        val resp = cached.response
        val direct = resp.servers.filter {
            isDownloadableDirectServer(it) && serverProbeCache[it.url.trim()]?.keep != false
        }
        if (direct.isEmpty()) return null
        val onDemand = resp.servers.filter { it.kind.equals("ondemand", ignoreCase = true) }
        val filteredSubs = VttSubtitleParser.filterSubtitlesForMenu(
            tracks = resp.subtitles.filter { !it.code.equals("OFF", ignoreCase = true) && it.url.isNotBlank() },
            onlyEnJa = onlyEnglishAndJapaneseSubs
        )
        return DownloadServerBatchResult(
            servers = (direct + onDemand).distinctBy { "${it.id}_${it.audioCode}" },
            subtitles = filteredSubs,
            triedProviderIds = direct.map { it.providerId.lowercase() }.toSet(),
            hasDubAvailable = direct.any { it.audioType.equals("Dub", ignoreCase = true) }
        )
    }

    suspend fun resolveDownloadServerBatch(
        animeId: String,
        episodeNumber: Int,
        alreadyTriedProviderIds: Set<String> = emptySet(),
        clickedOnDemandServer: StreamServer? = null,
        requestedAudio: String = "Sub",
        targetWorkingCount: Int = 5,
        onlyEnglishAndJapaneseSubs: Boolean = true,
        onProgressUpdate: (suspend (DownloadServerBatchResult) -> Unit)? = null
    ): DownloadServerBatchResult {
        val startMs = System.currentTimeMillis()
        val (resolvedMediaBase, detail) = resolveMediaContext(animeId)
        val summary = AniListMapper.peekSummary(animeId)
        val resolveMedia = resolvedMediaBase.copy(
            totalEpisodes = resolvedMediaBase.totalEpisodes.coerceAtLeast(episodeNumber)
        )

        val triedIds = alreadyTriedProviderIds.map { it.lowercase() }.toMutableSet()
        val workingDirectServers = mutableListOf<StreamServer>()
        val workingProvidersThisBatch = mutableSetOf<String>()
        val collectedSubs = mutableListOf<SubtitleTrack>()

        fun extractCandidateSubs(rawSubs: List<SubtitleTrack>, verified: List<StreamServer>): List<SubtitleTrack> {
            val directForRewrite = verified.firstOrNull { isDownloadableDirectServer(it) }?.url.orEmpty()
            return rawSubs.mapNotNull { sub ->
                val rewritten = if (directForRewrite.isNotBlank()) {
                    ProviderCryptoAndParsers.megaPlaySubtitleOnStreamHost(sub.url, directForRewrite)
                } else {
                    sub.url
                }
                val norm = VttSubtitleParser.normalizeSubtitleUrl(rewritten)
                if (!isCandidateSubtitleUrlValid(norm) || subtitleProbeCache[norm]?.keep == false) {
                    return@mapNotNull null
                }
                if (norm != sub.url) sub.copy(url = norm) else sub
            }
        }

        val clickedPid = clickedOnDemandServer?.let { srv ->
            srv.providerId.ifBlank {
                srv.id.removePrefix("ondemand_").substringBefore("_")
            }.lowercase()
        }?.takeIf { it.isNotBlank() }

        val catalogSpecs = ProviderCatalog.serversForSettings(true)
            .filter { spec -> spec.id != "onepace" || resolveMedia.anilistId == 21 }

        fun buildCurrentResult(): DownloadServerBatchResult {
            val hasDubAvailable = workingDirectServers.any {
                isDownloadableDirectServer(it) && it.audioType.equals("Dub", ignoreCase = true)
            }

            val readyDirectKeys = workingDirectServers
                .map { "${it.providerId.lowercase()}:${it.audioCode.lowercase()}" }
                .toSet()

            val remainingOnDemand = mutableListOf<StreamServer>()
            catalogSpecs.forEach { spec ->
                val pid = spec.id.lowercase()
                if (pid in triedIds) return@forEach
                if (spec.supportsSub && "$pid:sub" !in readyDirectKeys) {
                    remainingOnDemand += StreamServer(
                        id = "ondemand_${spec.id}_sub",
                        name = spec.label,
                        quality = "On-Demand",
                        audioType = "Sub",
                        latencyMs = spec.priority * 15,
                        kind = "ondemand",
                        url = "",
                        referer = "",
                        providerId = spec.id,
                        audioCode = "sub",
                        isAdult = spec.isAdult
                    )
                }
                if (hasDubAvailable && spec.supportsDub && "$pid:dub" !in readyDirectKeys) {
                    remainingOnDemand += StreamServer(
                        id = "ondemand_${spec.id}_dub",
                        name = spec.label,
                        quality = "On-Demand",
                        audioType = "Dub",
                        latencyMs = spec.priority * 15 + 5,
                        kind = "ondemand",
                        url = "",
                        referer = "",
                        providerId = spec.id,
                        audioCode = "dub",
                        isAdult = spec.isAdult
                    )
                }
            }

            // Guarantee we never present an empty server list when direct servers were unavailable
            val fallbackOnDemand = if (workingDirectServers.isEmpty() && remainingOnDemand.isEmpty()) {
                catalogSpecs.flatMap { spec ->
                    buildList {
                        if (spec.supportsSub) {
                            add(
                                StreamServer(
                                    id = "ondemand_${spec.id}_sub",
                                    name = spec.label,
                                    quality = "On-Demand",
                                    audioType = "Sub",
                                    latencyMs = spec.priority * 15,
                                    kind = "ondemand",
                                    url = "",
                                    referer = "",
                                    providerId = spec.id,
                                    audioCode = "sub",
                                    isAdult = spec.isAdult
                                )
                            )
                        }
                        if (hasDubAvailable && spec.supportsDub) {
                            add(
                                StreamServer(
                                    id = "ondemand_${spec.id}_dub",
                                    name = spec.label,
                                    quality = "On-Demand",
                                    audioType = "Dub",
                                    latencyMs = spec.priority * 15 + 5,
                                    kind = "ondemand",
                                    url = "",
                                    referer = "",
                                    providerId = spec.id,
                                    audioCode = "dub",
                                    isAdult = spec.isAdult
                                )
                            )
                        }
                    }
                }
            } else {
                remainingOnDemand
            }

            val sortedDirect = workingDirectServers
                .distinctBy { "${it.providerId}:${it.audioCode}:${it.url}" }
                .sortedWith(
                    compareByDescending<StreamServer> {
                        serverProbeCache[it.url]?.keep != false
                    }
                        .thenByDescending { serverProbeCache[it.url]?.verifiedWorking == true }
                        .thenBy { it.kind.equals("embed", true) || it.kind.equals("iframe", true) }
                        .thenBy { ProviderCatalog.findById(it.providerId)?.priority ?: 50 }
                        .thenBy { it.latencyMs }
                )

            val rawMerged = (sortedDirect + fallbackOnDemand)
                .distinctBy { "${it.id}_${it.audioCode}" }
                .map { srv ->
                    val clean = ProviderCatalog.cleanBaseName(srv.name)
                    if (clean != srv.name) srv.copy(name = clean) else srv
                }
            val totalsByAudioAndName = rawMerged.groupingBy {
                "${it.audioCode.lowercase()}|${it.name.lowercase()}"
            }.eachCount()
            val seenByAudioAndName = HashMap<String, Int>()
            val numberedMerged = rawMerged.map { srv ->
                val key = "${srv.audioCode.lowercase()}|${srv.name.lowercase()}"
                if ((totalsByAudioAndName[key] ?: 0) > 1) {
                    val idx = (seenByAudioAndName[key] ?: 0) + 1
                    seenByAudioAndName[key] = idx
                    srv.copy(name = "${srv.name} • $idx")
                } else {
                    srv
                }
            }

            val filteredSubs = VttSubtitleParser.filterSubtitlesForMenu(
                tracks = collectedSubs.distinctBy { VttSubtitleParser.normalizeSubtitleUrl(it.url) },
                onlyEnJa = onlyEnglishAndJapaneseSubs
            )

            return DownloadServerBatchResult(
                servers = numberedMerged,
                subtitles = filteredSubs,
                triedProviderIds = triedIds.toSet(),
                hasDubAvailable = hasDubAvailable
            )
        }

        if (clickedPid == null && alreadyTriedProviderIds.isEmpty()) {
            peekCachedEpisodeServers(animeId, episodeNumber, onlyEnglishAndJapaneseSubs)?.let { cached ->
                val cachedDirect = cached.servers.filter(::isDownloadableDirectServer)
                if (cachedDirect.isNotEmpty()) {
                    workingDirectServers += cachedDirect
                    cachedDirect.forEach { srv ->
                        if (srv.audioType.equals(requestedAudio, ignoreCase = true) || requestedAudio.isBlank()) {
                            workingProvidersThisBatch += srv.providerId.lowercase()
                        }
                    }
                    collectedSubs += cached.subtitles
                    onProgressUpdate?.invoke(buildCurrentResult())
                }
            }
        }

        val isRxOrHentai = detail?.isAdult == true ||
            detail?.ageRating?.startsWith("Rx", ignoreCase = true) == true ||
            detail?.genres?.any { it.equals("Hentai", ignoreCase = true) || it.equals("Erotica", ignoreCase = true) } == true ||
            summary?.isAdult == true ||
            summary?.ageRating?.startsWith("Rx", ignoreCase = true) == true ||
            summary?.genres?.any { it.equals("Hentai", ignoreCase = true) || it.equals("Erotica", ignoreCase = true) } == true

        val fastNativeIds = if (isRxOrHentai) {
            ProviderCatalog.rxPriorityOrder
        } else {
            listOf("anipm", "anichan", "zoko", "anikoto", "animeheaven")
        }

        // Launch Miruro + fast native providers concurrently (matching playback's parallel fan-out)
        // and stream each provider result sequentially through a Channel so UI updates immediately.
        val wantsMiruro = !isRxOrHentai &&
            "miruro_catalog" !in triedIds &&
            (resolveMedia.anilistId > 0 || (resolveMedia.malId ?: 0) > 0) &&
            (clickedPid == null || ProviderCatalog.isMiruro(clickedPid))

        val initialNativeSpecs = buildList {
            if (clickedPid != null && clickedPid !in triedIds && !ProviderCatalog.isMiruro(clickedPid)) {
                catalogSpecs.firstOrNull { it.id.equals(clickedPid, ignoreCase = true) }?.let { add(it) }
            } else if (clickedPid == null) {
                val fastSet = fastNativeIds.map { it.lowercase() }.toSet()
                val fastSpecs = fastNativeIds.mapNotNull { fid ->
                    catalogSpecs.firstOrNull { it.id.equals(fid, ignoreCase = true) }
                }.filter { spec ->
                    spec.sourceKind != ProviderSourceKind.MIRURO &&
                        spec.id.lowercase() !in triedIds &&
                        (!requestedAudio.equals("Dub", true) || spec.supportsDub)
                }
                val extraSpecs = catalogSpecs.filter { spec ->
                    val pid = spec.id.lowercase()
                    spec.sourceKind != ProviderSourceKind.MIRURO &&
                        pid !in triedIds &&
                        pid !in fastSet &&
                        (!requestedAudio.equals("Dub", true) || spec.supportsDub) &&
                        !isProviderRecentlyFailed(animeId, episodeNumber, spec.id, requestedAudio.lowercase())
                }.sortedWith(
                    compareBy<ProviderDescriptor> { spec ->
                        if (isRxOrHentai) ProviderCatalog.rxPriorityIndex(spec.id) else 0
                    }.thenBy { it.priority }
                ).take(3)
                addAll(fastSpecs)
                addAll(extraSpecs)
            }
        }.distinctBy { it.id.lowercase() }

        val maxProbeWallMs = if (clickedPid != null) 25_000L else if (isRxOrHentai) 18_000L else 12_000L
        val providerTimeoutFor: (String) -> Long = { pid ->
            when {
                pid in ProviderCatalog.adultKeys || pid == "animepahe" -> 25_000L
                pid == "anipm" || pid == "uniquestream" || pid == "2dhive" -> 14_000L
                else -> 10_000L
            }
        }

        data class ProbeOutcome(
            val pid: String,
            val audio: String,
            val isMiruro: Boolean,
            val supportsSub: Boolean,
            val result: NativeProviderResult?
        )

        suspend fun mergeOutcome(outcome: ProbeOutcome): Boolean {
            if (outcome.isMiruro) {
                triedIds += "miruro_catalog"
                triedIds += ProviderCatalog.miruroKeys
                val miruroRes = outcome.result
                if (miruroRes != null && (miruroRes.servers.isNotEmpty() || miruroRes.subtitles.isNotEmpty())) {
                    val downloadableMiruro = miruroRes.servers.filter(::isDownloadableDirectServer)
                    val verified = verifyServersBatch(downloadableMiruro)
                    val mergedMiruro = (verified + downloadableMiruro).distinctBy { it.url }
                    workingDirectServers += mergedMiruro
                    verified.filter(::isDownloadableDirectServer).forEach { srv ->
                        if (srv.audioType.equals(requestedAudio, ignoreCase = true) || requestedAudio.isBlank()) {
                            workingProvidersThisBatch += srv.providerId.lowercase()
                        }
                    }
                    collectedSubs += extractCandidateSubs(miruroRes.subtitles, verified)
                    return mergedMiruro.isNotEmpty() || collectedSubs.isNotEmpty()
                }
                return false
            }

            triedIds += outcome.pid
            val res = outcome.result
            if (res == null || res.servers.isEmpty()) {
                markProviderFailed(animeId, episodeNumber, outcome.pid, outcome.audio)
                return false
            }
            val downloadableOnly = res.servers.filter(::isDownloadableDirectServer)
            val verified = verifyServersBatch(downloadableOnly)
            val allResolved = (verified + downloadableOnly).distinctBy { it.url }
            workingDirectServers += allResolved
            if (allResolved.isNotEmpty()) {
                collectedSubs += extractCandidateSubs(res.subtitles, verified)
            }
            if (verified.any(::isDownloadableDirectServer)) {
                if (outcome.audio.equals(requestedAudio, ignoreCase = true) ||
                    (requestedAudio.equals("Sub", true) && !outcome.supportsSub) ||
                    requestedAudio.isBlank()
                ) {
                    workingProvidersThisBatch += outcome.pid
                }
            } else {
                markProviderFailed(animeId, episodeNumber, outcome.pid, outcome.audio)
            }
            return allResolved.isNotEmpty()
        }

        supervisorScope {
            val outcomes = Channel<ProbeOutcome>(capacity = Channel.UNLIMITED)
            val activeJobs = mutableListOf<Job>()

            if (wantsMiruro) {
                activeJobs += launch {
                    val miruroRes = withTimeoutOrNull(22_000L) {
                        fetchMiruroViaAnililiOrFallback(
                            anilistId = resolveMedia.anilistId,
                            malId = resolveMedia.malId,
                            episodeNumber = episodeNumber,
                            allowCfPrompt = clickedPid != null && ProviderCatalog.isMiruro(clickedPid)
                        )
                    }
                    outcomes.send(
                        ProbeOutcome(
                            pid = "miruro_catalog",
                            audio = requestedAudio.lowercase(),
                            isMiruro = true,
                            supportsSub = true,
                            result = miruroRes
                        )
                    )
                }
            }

            for (spec in initialNativeSpecs) {
                val pid = spec.id.lowercase()
                val audiosToFetch = buildList {
                    if (spec.supportsSub) add("sub")
                    if (spec.supportsDub &&
                        pid != "animeheaven" &&
                        pid !in ProviderCatalog.adultKeys &&
                        (clickedOnDemandServer == null || requestedAudio.equals("Dub", true))
                    ) {
                        add("dub")
                    }
                }.ifEmpty { listOf("sub") }
                val timeoutMs = providerTimeoutFor(pid)
                for (audio in audiosToFetch) {
                    activeJobs += launch {
                        val res = withTimeoutOrNull(timeoutMs) {
                            try {
                                resolveProviderRaw(pid, resolveMedia, episodeNumber, audio, true)
                            } catch (ce: kotlinx.coroutines.CancellationException) {
                                throw ce
                            } catch (_: Exception) {
                                null
                            }
                        }
                        outcomes.send(
                            ProbeOutcome(
                                pid = pid,
                                audio = audio,
                                isMiruro = false,
                                supportsSub = spec.supportsSub,
                                result = res
                            )
                        )
                    }
                }
            }

            var received = 0
            val totalExpected = activeJobs.size
            while (received < totalExpected) {
                val remainingMs = (maxProbeWallMs - (System.currentTimeMillis() - startMs)).coerceAtLeast(0L)
                if (remainingMs == 0L && workingDirectServers.isNotEmpty()) break
                val outcome = if (workingDirectServers.isEmpty()) {
                    withTimeoutOrNull(remainingMs.coerceAtLeast(1_000L)) { outcomes.receive() }
                } else {
                    withTimeoutOrNull(remainingMs) { outcomes.receive() }
                } ?: break
                received++
                val added = mergeOutcome(outcome)
                if (added) {
                    onProgressUpdate?.invoke(buildCurrentResult())
                }
                val hasRequestedWorking = workingDirectServers.any {
                    isDownloadableDirectServer(it) &&
                        (requestedAudio.isBlank() || it.audioType.equals(requestedAudio, ignoreCase = true))
                }
                if (workingProvidersThisBatch.size >= targetWorkingCount && hasRequestedWorking) {
                    break
                }
            }
            activeJobs.forEach { it.cancel() }
            outcomes.close()
        }

        // Tier-2 parallel fallback if primary fast fan-out yielded zero downloadable servers (matches playback tier-2)
        if (clickedPid == null && workingDirectServers.isEmpty()) {
            val tier2Ids = listOf("hianime", "allanime", "animekai", "sudatchi", "kaa", "animeonsen", "uniquestream", "anizone")
                .filter { it !in triedIds }
            if (tier2Ids.isNotEmpty()) {
                supervisorScope {
                    val outcomes = Channel<ProbeOutcome>(capacity = Channel.UNLIMITED)
                    val tier2Jobs = tier2Ids.flatMap { pid ->
                        val spec = catalogSpecs.firstOrNull { it.id.equals(pid, ignoreCase = true) }
                        val supportsSub = spec?.supportsSub ?: true
                        val audios = buildList {
                            if (supportsSub) add("sub")
                            if (requestedAudio.equals("Dub", true) && (spec?.supportsDub ?: true)) add("dub")
                        }.ifEmpty { listOf("sub") }
                        audios.map { audio ->
                            launch {
                                val res = withTimeoutOrNull(6_000L) {
                                    try {
                                        resolveProviderRaw(pid, resolveMedia, episodeNumber, audio, true)
                                    } catch (ce: kotlinx.coroutines.CancellationException) {
                                        throw ce
                                    } catch (_: Exception) {
                                        null
                                    }
                                }
                                outcomes.send(
                                    ProbeOutcome(
                                        pid = pid,
                                        audio = audio,
                                        isMiruro = false,
                                        supportsSub = supportsSub,
                                        result = res
                                    )
                                )
                            }
                        }
                    }
                    var received = 0
                    while (received < tier2Jobs.size) {
                        val outcome = withTimeoutOrNull(6_500L) { outcomes.receive() } ?: break
                        received++
                        val added = mergeOutcome(outcome)
                        if (added) {
                            onProgressUpdate?.invoke(buildCurrentResult())
                        }
                        if (workingProvidersThisBatch.size >= targetWorkingCount) break
                    }
                    tier2Jobs.forEach { it.cancel() }
                    outcomes.close()
                }
            }
        }

        // Ensure Dub-capable fallback providers run if Dub was requested and none found yet
        if (clickedPid == null &&
            requestedAudio.equals("Dub", true) &&
            workingDirectServers.none { isDownloadableDirectServer(it) && it.audioType.equals("Dub", ignoreCase = true) }
        ) {
            val dubFallbacks = listOf("hianime", "allanime", "animekai").filter { pid ->
                workingDirectServers.none { it.providerId.equals(pid, ignoreCase = true) && it.audioType.equals("Dub", true) }
            }
            if (dubFallbacks.isNotEmpty()) {
                supervisorScope {
                    val outcomes = Channel<ProbeOutcome>(capacity = Channel.UNLIMITED)
                    val dubJobs = dubFallbacks.map { pid ->
                        launch {
                            val res = withTimeoutOrNull(5_000L) {
                                try {
                                    resolveProviderRaw(pid, resolveMedia, episodeNumber, "dub", true)
                                } catch (ce: kotlinx.coroutines.CancellationException) {
                                    throw ce
                                } catch (_: Exception) {
                                    null
                                }
                            }
                            outcomes.send(
                                ProbeOutcome(
                                    pid = pid,
                                    audio = "dub",
                                    isMiruro = false,
                                    supportsSub = true,
                                    result = res
                                )
                            )
                        }
                    }
                    repeat(dubJobs.size) {
                        val outcome = withTimeoutOrNull(5_500L) { outcomes.receive() } ?: return@repeat
                        if (mergeOutcome(outcome)) {
                            onProgressUpdate?.invoke(buildCurrentResult())
                        }
                    }
                    dubJobs.forEach { it.cancel() }
                    outcomes.close()
                }
            }
        }

        return buildCurrentResult()
    }

    suspend fun resolveOnDemandServer(
        animeId: String,
        episodeNumber: Int,
        server: StreamServer,
        showAdultServers: Boolean = true
    ): NativeProviderResult? {
        if (server.url.isNotBlank() && !server.kind.equals("ondemand", ignoreCase = true)) {
            return NativeProviderResult(servers = listOf(server))
        }
        val providerId = server.providerId.ifBlank {
            server.id.removePrefix("ondemand_").substringBefore("_")
        }
        val media = resolveMediaByKeyCache[animeId]
            ?: animeId.toIntOrNull()?.let { resolveMediaCache[it] }
            ?: resolveMediaContext(animeId).first

        val audio = server.audioCode.ifBlank {
            if (server.audioType.equals("Dub", ignoreCase = true)) "dub" else "sub"
        }
        val resolveTimeoutMs = when {
            ProviderCatalog.isMiruro(providerId) ||
                providerId.equals("animepahe", ignoreCase = true) ||
                providerId.lowercase() in ProviderCatalog.adultKeys -> 45_000L
            providerId.equals("anipm", ignoreCase = true) -> 22_000L
            else -> 18_000L
        }
        val rawResult = withTimeoutOrNull(resolveTimeoutMs) {
            resolveProviderRaw(providerId, media, episodeNumber, audio, true, allowCfPrompt = true)
        } ?: return null

        val verified = verifyServersBatch(rawResult.servers)
        val combined = (verified + rawResult.servers.filter { it.url.isNotBlank() }).distinctBy { it.url }
        if (combined.isEmpty()) {
            return null
        }
        val directForRewrite = combined.firstOrNull { isDirectPlayableServer(it) }?.url.orEmpty()
        val candidateSubs = rawResult.subtitles.mapNotNull { sub ->
            val rewritten = if (directForRewrite.isNotBlank()) {
                ProviderCryptoAndParsers.megaPlaySubtitleOnStreamHost(sub.url, directForRewrite)
            } else {
                sub.url
            }
            val norm = VttSubtitleParser.normalizeSubtitleUrl(rewritten)
            if (!isCandidateSubtitleUrlValid(norm, sub.providerId) || subtitleProbeCache[norm]?.keep == false) {
                return@mapNotNull null
            }
            if (norm != sub.url) sub.copy(url = norm) else sub
        }
        return rawResult.copy(servers = combined, subtitles = candidateSubs)
    }

    private fun toAnililiMedia(
        media: ProviderResolveMedia,
        detail: com.example.data.model.AnimeDetail? = null
    ): com.anilili.data.model.Media {
        val primaryTitle = detail?.title?.takeIf { it.isNotBlank() }
            ?: media.titles.firstOrNull { it.isNotBlank() }
        val altTitle = media.titles.firstOrNull { it.isNotBlank() && !it.equals(primaryTitle, ignoreCase = true) }
        // Never stuff a MAL ID into Media.id (which Anilife treats as an AniList ID).
        // Zero means "AniList ID unknown" so AniKoto/Pahe/cache maps never cross-match shows.
        val resolvedId = media.anilistId.takeIf { it > 0 } ?: 0
        return com.anilili.data.model.Media(
            id = resolvedId,
            idMal = media.malId,
            title = com.anilili.data.model.MediaTitle(
                romaji = primaryTitle,
                english = altTitle ?: primaryTitle,
                native = detail?.japaneseTitle?.takeIf { it.isNotBlank() },
                userPreferred = primaryTitle
            ),
            format = detail?.type?.uppercase()?.replace(" ", "_"),
            episodes = media.totalEpisodes.takeIf { it > 0 },
            status = detail?.status?.uppercase(),
            isAdult = detail?.isAdult == true || detail?.ageRating?.startsWith("Rx", ignoreCase = true) == true,
            genres = detail?.genres.orEmpty(),
            countryOfOrigin = detail?.countryOfOrigin
        )
    }

    private suspend fun fetchMiruroViaAnililiOrFallback(
        anilistId: Int,
        malId: Int?,
        episodeNumber: Int,
        allowCfPrompt: Boolean
    ): NativeProviderResult? {
        if (anilistId <= 0 && (malId == null || malId <= 0)) return null
        if (useAnililiBackend && com.anilili.data.AppGraph.isReady) {
            val bundle = runCatching {
                com.anilili.data.AppGraph.pipe.getAllSourcesForEpisode(
                    anilistId = anilistId,
                    malId = malId,
                    episodeNumber = episodeNumber
                )
            }.getOrNull()
            if (bundle != null && bundle.entries.isNotEmpty()) {
                val mappedServers = mutableListOf<StreamServer>()
                val mappedSubs = mutableListOf<SubtitleTrack>()
                val introRange = bundle.skip?.introStart?.let { s ->
                    bundle.skip.introEnd?.let { e -> s.toInt() to e.toInt() }
                }
                val outroRange = bundle.skip?.outroStart?.let { s ->
                    bundle.skip.outroEnd?.let { e -> s.toInt() to e.toInt() }
                }
                bundle.entries.forEach { entry ->
                    val safeProvider = entry.providerLabel.lowercase()
                    val safeAudio = if (entry.variant == com.anilili.data.model.SourceVariant.DUB) "dub" else "sub"
                    val audioLabel = if (safeAudio == "dub") "Dub" else "Sub"
                    val displayName = ProviderCatalog.cleanBaseName(ProviderCatalog.label(safeProvider))
                    val priority = ProviderCatalog.findById(safeProvider)?.priority ?: 15
                    entry.sources.streams.forEachIndexed { idx, s ->
                        val kind = s.type.lowercase().ifBlank {
                            when {
                                s.url.contains(".m3u8", true) -> "hls"
                                s.url.contains(".mpd", true) -> "dash"
                                else -> "mp4"
                            }
                        }
                        mappedServers += StreamServer(
                            id = "miruro_${safeProvider}_${safeAudio}_pipe_$idx",
                            name = displayName,
                            quality = s.quality?.takeIf { it.isNotBlank() } ?: s.height?.let { "${it}p" } ?: "1080p",
                            audioType = audioLabel,
                            latencyMs = (if (kind == "embed") 75 else 45) + priority * 6 + idx,
                            kind = kind,
                            url = s.url,
                            referer = s.referer.orEmpty(),
                            providerId = safeProvider,
                            audioCode = safeAudio,
                            isAdult = false,
                            extraHeaders = s.headers,
                            playlistKey = s.playlistKey.orEmpty()
                        )
                    }
                    entry.sources.subtitles.forEach { sub ->
                        mappedSubs += SubtitleTrack(
                            language = sub.label,
                            code = sub.language.ifBlank { "en" },
                            sampleCue = "",
                            url = sub.url,
                            providerId = safeProvider,
                            referer = sub.referer.orEmpty(),
                            headers = sub.headers
                        )
                    }
                }
                if (mappedServers.isNotEmpty()) {
                    val sortedServers = mappedServers
                        .distinctBy { "${it.providerId}_${it.audioCode}_${it.url}" }
                        .sortedWith(
                            compareBy<StreamServer> {
                                if (it.kind.equals("embed", true) || it.kind.equals("iframe", true)) 1 else 0
                            }.thenBy { ProviderCatalog.findById(it.providerId)?.priority ?: 50 }
                        )
                    return NativeProviderResult(
                        servers = sortedServers,
                        subtitles = mappedSubs.distinctBy { it.url },
                        introRange = introRange,
                        outroRange = outroRange
                    )
                }
            }
        }
        val fallback = runCatching {
            miruro.extractEpisode(
                anilistId = anilistId,
                episodeNumber = episodeNumber,
                malId = malId,
                allowCfPrompt = allowCfPrompt
            )
        }.getOrNull() ?: return null
        return NativeProviderResult(
            servers = fallback.servers,
            subtitles = fallback.subtitles,
            introRange = fallback.introRange,
            outroRange = fallback.outroRange
        )
    }

    private suspend fun resolveProviderRaw(
        providerId: String,
        media: ProviderResolveMedia,
        episode: Int,
        audio: String,
        allowAdult: Boolean,
        allowCfPrompt: Boolean = false
    ): NativeProviderResult? {
        val spec = ProviderCatalog.findById(providerId)
        val safeProvider = providerId.lowercase()
        val safeAudio = if (audio.equals("dub", true)) "dub" else "sub"
        val cachedDetail = (media.anilistId.takeIf { it > 0 }?.let { aniListClient.peekCachedDetail("al_$it") }
            ?: media.malId?.takeIf { it > 0 }?.let { aniListClient.peekCachedDetail("mal_$it") }
            ?: media.anilistId.takeIf { it > 0 }?.let { aniListClient.peekCachedDetail(it.toString()) })?.anime

        if (spec != null && spec.sourceKind == ProviderSourceKind.MIRURO) {
            if (media.anilistId <= 0 && (media.malId ?: 0) <= 0) return null
            if (useAnililiBackend && com.anilili.data.AppGraph.isReady) {
                val pipeResult = runCatching {
                    val epRes = com.anilili.data.AppGraph.pipe.getEpisodes(
                        anilistId = media.anilistId,
                        malId = media.malId,
                        isMovie = cachedDetail?.type.equals("Movie", true)
                    )
                    val provData = epRes.providers.firstOrNull { it.name.equals(safeProvider, ignoreCase = true) }
                    val epItems = if (safeAudio == "dub") provData?.dub.orEmpty() else provData?.sub.orEmpty()
                    val epItem = epItems.firstOrNull { it.number.toInt() == episode || it.displayNumber == episode.toString() }
                    if (epItem != null) {
                        val variant = if (safeAudio == "dub") {
                            com.anilili.data.model.SourceVariant.DUB
                        } else {
                            com.anilili.data.model.SourceVariant.GENERIC_SUB
                        }
                        val src = com.anilili.data.AppGraph.pipe.getSources(
                            pipeId = epItem.pipeId,
                            provider = safeProvider,
                            variant = variant,
                            anilistId = media.anilistId
                        )
                        val mappedServers = src.streams.mapIndexed { idx, s ->
                            StreamServer(
                                id = "${safeProvider}_${safeAudio}_pipe_$idx",
                                name = ProviderCatalog.cleanBaseName(ProviderCatalog.label(safeProvider)),
                                quality = s.quality?.takeIf { it.isNotBlank() } ?: s.height?.let { "${it}p" } ?: "HD",
                                audioType = if (safeAudio == "dub") "Dub" else "Sub",
                                latencyMs = 150 + idx * 15,
                                kind = normalizeAnililiStreamKind(s.type, s.url),
                                url = s.url,
                                referer = s.referer.orEmpty(),
                                providerId = safeProvider,
                                audioCode = safeAudio,
                                isAdult = false,
                                extraHeaders = s.headers,
                                playlistKey = s.playlistKey.orEmpty()
                            )
                        }
                        val mappedSubs = src.subtitles.map { sub ->
                            SubtitleTrack(
                                language = sub.label,
                                code = sub.language.ifBlank { "en" },
                                sampleCue = "",
                                url = sub.url,
                                providerId = safeProvider,
                                referer = sub.referer.orEmpty(),
                                headers = sub.headers
                            )
                        }
                        val introRange = src.skip?.introStart?.let { s ->
                            src.skip.introEnd?.let { e -> s.toInt() to e.toInt() }
                        }
                        val outroRange = src.skip?.outroStart?.let { s ->
                            src.skip.outroEnd?.let { e -> s.toInt() to e.toInt() }
                        }
                        if (mappedServers.isNotEmpty()) {
                            NativeProviderResult(
                                servers = mappedServers,
                                subtitles = mappedSubs,
                                introRange = introRange,
                                outroRange = outroRange
                            )
                        } else null
                    } else null
                }.getOrNull()
                if (pipeResult != null && pipeResult.servers.isNotEmpty()) return pipeResult
            }

            val mRes = miruro.extractEpisode(
                anilistId = media.anilistId,
                episodeNumber = episode,
                malId = media.malId,
                allowCfPrompt = allowCfPrompt
            ) ?: return null
            val matching = mRes.servers.filter {
                it.providerId.equals(providerId, ignoreCase = true) &&
                    it.audioCode.equals(audio, ignoreCase = true)
            }.ifEmpty { mRes.servers.filter { it.providerId.equals(providerId, ignoreCase = true) } }
            return if (matching.isNotEmpty()) {
                NativeProviderResult(
                    servers = matching,
                    subtitles = mRes.subtitles,
                    introRange = mRes.introRange,
                    outroRange = mRes.outroRange
                )
            } else {
                null
            }
        }

        // Prefer exact Anilife AppGraph.anivexa backend parity for all supported Anivexa providers
        if (useAnililiBackend && com.anilili.data.AppGraph.isReady && safeProvider !in setOf("hianime", "sudatchi", "gogoanime")) {
            val resolvedAniListForAnivexa = media.anilistId.takeIf { it > 0 }
                ?: media.malId?.takeIf { it > 0 }?.let { malId ->
                    AniListMapper.peekAniListIdByMalId(malId)?.toIntOrNull()
                        ?: withTimeoutOrNull(2_000L) { aniListClient.resolveAniListIdByMalId(malId) }
                }
                ?: 0
            val mediaForAnivexa = if (resolvedAniListForAnivexa > 0 && media.anilistId <= 0) {
                media.copy(anilistId = resolvedAniListForAnivexa)
            } else {
                media
            }
            // AniList-ID-keyed providers must never run with a MAL ID or synthetic fallback ID.
            val canQueryAnivexa = when (safeProvider) {
                "anipm", "anichan" -> mediaForAnivexa.anilistId > 0
                "onepace" -> true
                else -> mediaForAnivexa.anilistId > 0 || (mediaForAnivexa.malId ?: 0) > 0
            }
            if (canQueryAnivexa) {
                val anililiMedia = toAnililiMedia(mediaForAnivexa, cachedDetail)
                val effectiveId = anililiMedia.id
                val anivexaRes = runCatching {
                    val episodeId = "watch/$safeProvider/$effectiveId/$safeAudio/ep-$episode"
                    val res = com.anilili.data.AppGraph.anivexa.getSources(
                        episodeId = episodeId,
                        seedMedia = anililiMedia,
                        allowInteractiveChallenges = allowCfPrompt
                    )
                    val mappedServers = res.streams.mapIndexed { idx, s ->
                        StreamServer(
                            id = "${safeProvider}_al_${safeAudio}_$idx",
                            name = ProviderCatalog.cleanBaseName(ProviderCatalog.label(safeProvider)),
                            quality = s.quality?.takeIf { it.isNotBlank() } ?: s.height?.let { "${it}p" } ?: "HD",
                            audioType = if (safeAudio == "dub") "Dub" else "Sub",
                            latencyMs = 180 + idx * 15,
                            kind = normalizeAnililiStreamKind(s.type, s.url),
                            url = s.url,
                            referer = s.referer.orEmpty(),
                            providerId = safeProvider,
                            audioCode = safeAudio,
                            isAdult = safeProvider in ProviderCatalog.adultKeys,
                            extraHeaders = s.headers,
                            playlistKey = s.playlistKey.orEmpty()
                        )
                    }
                    val mappedSubs = res.subtitles.map { sub ->
                        SubtitleTrack(
                            language = sub.label,
                            code = sub.language.ifBlank { "en" },
                            sampleCue = "",
                            url = sub.url,
                            providerId = safeProvider,
                            referer = sub.referer.orEmpty(),
                            headers = sub.headers
                        )
                    }
                    val introRange = res.skip?.introStart?.let { s ->
                        res.skip.introEnd?.let { e -> s.toInt() to e.toInt() }
                    }
                    val outroRange = res.skip?.outroStart?.let { s ->
                        res.skip.outroEnd?.let { e -> s.toInt() to e.toInt() }
                    }
                    if (mappedServers.isNotEmpty()) {
                        NativeProviderResult(
                            servers = mappedServers,
                            subtitles = mappedSubs,
                            introRange = introRange,
                            outroRange = outroRange
                        )
                    } else null
                }.onFailure { err ->
                    AniLabDiagnosticLogger.logWatchingEpisode(
                        "ANIVEXA_FAIL",
                        "provider=$safeProvider ep=$episode audio=$safeAudio err=${err.javaClass.simpleName}:${err.message?.take(120)}"
                    )
                }.getOrNull()
                if (anivexaRes != null && anivexaRes.servers.isNotEmpty()) return anivexaRes
            }
        }

        // Prevent wrong non-adult fallbacks when a native provider has no AniList ID for ani.pm
        if (safeProvider == "anipm" && media.anilistId <= 0) return null

        return part1.resolve(providerId, media, episode, audio)
            ?: part2.resolve(providerId, media, episode, audio, true)
    }

    private fun normalizeAnililiStreamKind(rawType: String, url: String): String {
        return when (val t = rawType.trim().lowercase()) {
            "video", "mp4" -> "mp4"
            "hls", "m3u8" -> "hls"
            "dash", "mpd" -> "dash"
            "embed", "iframe" -> t
            "" -> when {
                url.contains(".mpd", ignoreCase = true) -> "dash"
                url.contains(".m3u8", ignoreCase = true) -> "hls"
                else -> "mp4"
            }
            else -> t
        }
    }

    fun lastMiruroDiagnostic(): String = miruro.lastDiagnostic

    companion object {
        private const val CACHE_TTL_MS = 3L * 60L * 1000L
        private const val PROBE_CACHE_TTL_MS = 4L * 60L * 1000L
        private const val PROBE_UA = com.example.data.player.PlayerMediaCache.STREAM_USER_AGENT
    }
}
