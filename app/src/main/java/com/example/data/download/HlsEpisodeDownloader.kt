package com.example.data.download

import android.content.Context
import com.example.data.model.DetectedAudioOption
import com.example.data.model.StreamServer
import com.example.data.player.PlayerMediaCache
import com.example.data.player.StreamPlaylistParser
import com.example.data.player.VttSubtitleParser
import com.example.data.player.decodeFlixcloudPlaylist
import com.example.data.player.decodeFlixcloudSegment
import com.example.data.player.kwikProgressiveMp4
import com.example.data.player.mediaRequestHeaders
import com.example.data.player.rateLimitDelayMs
import com.example.data.player.rewriteKwikPlaylistIvs
import com.example.data.player.uniqueStreamKeyBytes
import com.example.data.remote.network.MegaPlayCdnHealth
import com.example.util.AniLabDiagnosticLogger
import com.example.util.NetworkUtils
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import kotlin.coroutines.coroutineContext
import kotlin.math.roundToInt

data class SubtitleDownloadTarget(
    val language: String,
    val code: String,
    val url: String,
    val referer: String = "",
    val headers: Map<String, String> = emptyMap()
)

data class OfflineSubtitleEntry(
    val language: String,
    val code: String,
    val fileUri: String
)

data class DownloadedEpisodeArtifact(
    val localMediaUri: String,
    val localSubtitleUri: String?,
    val sizeMb: Int,
    val savedSubtitles: List<OfflineSubtitleEntry> = emptyList()
)

class HlsEpisodeDownloader(
    private val context: Context,
    private val okHttpClient: OkHttpClient
) {

    private val uriAttrRegex = Regex("""URI="([^"]+)"""")
    @Volatile
    private var activeExtraHeaders: Map<String, String> = emptyMap()
    @Volatile
    private var activePlaylistKey: String = ""

    suspend fun downloadEpisode(
        animeId: String,
        episodeNumber: Int,
        streamUrl: String,
        referer: String,
        subtitleUrl: String? = null,
        targetHeight: Int = 0,
        streamKind: String = "hls",
        audioType: String = "Sub",
        resetExisting: Boolean = false,
        extraHeaders: Map<String, String> = emptyMap(),
        playlistKey: String = "",
        subtitleReferer: String = "",
        subtitleHeaders: Map<String, String> = emptyMap(),
        subtitleLanguage: String = "",
        subtitleTargets: List<SubtitleDownloadTarget> = emptyList(),
        onProgress: suspend (Int) -> Unit
    ): DownloadedEpisodeArtifact = withContext(Dispatchers.IO) {
        activeExtraHeaders = extraHeaders
        activePlaylistKey = playlistKey
        val initialCleanUrl = streamUrl.trim()
        require(initialCleanUrl.isNotBlank()) { "Stream URL is empty" }
        require(!initialCleanUrl.contains("/embed", ignoreCase = true)) {
            "Embed iframe URLs cannot be downloaded directly"
        }

        // Kwik progressive MP4 optimization for AnimePahe downloads
        val upgradedKwik = kwikProgressiveMp4(
            server = StreamServer(
                id = "dl",
                name = "dl",
                quality = "1080p",
                audioType = audioType,
                latencyMs = 0,
                kind = streamKind,
                url = initialCleanUrl,
                referer = referer
            ),
            fileName = "${animeId}_ep_$episodeNumber.mp4"
        )
        val cleanUrl = upgradedKwik?.url ?: initialCleanUrl
        val effectiveKind = upgradedKwik?.kind ?: streamKind

        val safeAnimeId = animeId.replace(Regex("""[^a-zA-Z0-9_-]"""), "_")
        val targetDir = File(context.filesDir, "downloads/${safeAnimeId}_ep_$episodeNumber").apply {
            if (resetExisting && exists()) {
                deleteRecursively()
            }
            mkdirs()
        }

        var totalBytes = 0L
        onProgress(2)

        val isExplicitHls = isHlsUrlOrKind(cleanUrl, effectiveKind) ||
            peekLooksLikeHls(cleanUrl, referer)

        val localMediaFile: File = if (isExplicitHls) {
            downloadHlsToFolder(
                initialUrl = cleanUrl,
                referer = referer,
                folder = targetDir,
                targetHeight = targetHeight,
                audioType = audioType,
                onBytesAdded = { totalBytes += it },
                onProgress = onProgress
            )
        } else {
            val pathNoQuery = cleanUrl.substringBefore('?').lowercase()
            val ext = when {
                pathNoQuery.endsWith(".mkv") -> "mkv"
                pathNoQuery.endsWith(".webm") -> "webm"
                pathNoQuery.endsWith(".ts") -> "ts"
                pathNoQuery.endsWith(".mov") -> "mov"
                else -> "mp4"
            }
            val outFile = File(targetDir, "episode.$ext")
            val bytes = downloadResumableBinaryFile(
                url = cleanUrl,
                referer = referer,
                destFile = outFile,
                onPercent = { pct -> onProgress(pct.coerceIn(5, 95)) }
            )
            totalBytes += bytes
            outFile
        }

        require(localMediaFile.exists() && localMediaFile.length() > 0L) {
            "Downloaded video file is empty or missing"
        }

        val effectiveTargets = when {
            subtitleTargets.isNotEmpty() -> subtitleTargets.distinctBy {
                VttSubtitleParser.normalizeSubtitleUrl(it.url)
            }
            !subtitleUrl.isNullOrBlank() -> listOf(
                SubtitleDownloadTarget(
                    language = subtitleLanguage.ifBlank { "English" },
                    code = VttSubtitleParser.inferSubtitleCode(subtitleLanguage, ""),
                    url = subtitleUrl,
                    referer = subtitleReferer,
                    headers = subtitleHeaders
                )
            )
            else -> emptyList()
        }

        val savedOfflineSubs = ArrayList<OfflineSubtitleEntry>(effectiveTargets.size)
        effectiveTargets.forEachIndexed { idx, subTarget ->
            val fileBase = if (idx == 0) "subtitle" else "subtitle_$idx"
            val savedSub = downloadSubtitleAsset(
                rawSubtitleUrl = subTarget.url,
                videoReferer = referer,
                subtitleReferer = subTarget.referer,
                subtitleHeaders = subTarget.headers,
                targetDir = targetDir,
                languageHint = subTarget.language,
                fileBaseName = fileBase
            )
            if (savedSub != null && savedSub.exists() && savedSub.length() > 0L) {
                totalBytes += savedSub.length()
                savedOfflineSubs += OfflineSubtitleEntry(
                    language = subTarget.language.ifBlank { "English" },
                    code = subTarget.code.ifBlank { "SUB" },
                    fileUri = "file://${savedSub.absolutePath}"
                )
            }
        }
        if (savedOfflineSubs.isNotEmpty()) {
            writeOfflineSubtitlesManifest(targetDir, savedOfflineSubs)
        }
        val localSubUri = savedOfflineSubs.firstOrNull()?.fileUri

        onProgress(100)
        val folderBytes = computeFolderSizeBytes(targetDir).coerceAtLeast(totalBytes)
        val sizeMb = (folderBytes / (1024.0 * 1024.0)).roundToInt().coerceAtLeast(1)
        DownloadedEpisodeArtifact(
            localMediaUri = "file://${localMediaFile.absolutePath}",
            localSubtitleUri = localSubUri,
            sizeMb = sizeMb,
            savedSubtitles = savedOfflineSubs
        )
    }

    fun deleteDownloadedFiles(localMediaPath: String) {
        runCatching {
            val clean = localMediaPath.removePrefix("file://")
            if (clean.isBlank()) return
            val file = File(clean)
            val parent = file.parentFile
            if (parent != null && parent.absolutePath.contains("${File.separator}downloads${File.separator}")) {
                parent.deleteRecursively()
            } else if (file.exists()) {
                file.delete()
            }
        }
    }

    fun deleteEpisodeFolder(animeId: String, episodeNumber: Int) {
        runCatching {
            val safeAnimeId = animeId.replace(Regex("""[^a-zA-Z0-9_-]"""), "_")
            val targetDir = File(context.filesDir, "downloads/${safeAnimeId}_ep_$episodeNumber")
            if (targetDir.exists()) targetDir.deleteRecursively()
        }
    }

    private fun peekLooksLikeHls(url: String, referer: String): Boolean {
        return runCatching {
            val req = buildRequest(url, referer).newBuilder()
                .header("Range", "bytes=0-511")
                .build()
            okHttpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@runCatching false
                val contentType = resp.header("Content-Type").orEmpty().lowercase()
                if (contentType.contains("mpegurl")) return@runCatching true
                if (contentType.contains("text/html")) {
                    error("Server returned HTML page instead of video stream")
                }
                val snippet = resp.body?.string().orEmpty().trimStart()
                if (looksLikeHtmlPayload(snippet)) {
                    error("Server returned HTML page instead of video stream")
                }
                snippet.startsWith("#EXTM3U")
            }
        }.getOrElse { err ->
            if (err.message?.contains("HTML", ignoreCase = true) == true) throw err
            false
        }
    }

    private suspend fun downloadHlsToFolder(
        initialUrl: String,
        referer: String,
        folder: File,
        targetHeight: Int,
        audioType: String,
        onBytesAdded: (Long) -> Unit,
        onProgress: suspend (Int) -> Unit
    ): File {
        var videoPlaylistUrl = initialUrl
        var videoPlaylistText = fetchTextWithRetry(videoPlaylistUrl, referer)
        var parsed = StreamPlaylistParser.parseHlsMaster(videoPlaylistUrl, videoPlaylistText)

        var selectedAudioTrack: DetectedAudioOption? = null
        var resolutionDepth = 0
        while (parsed.isMaster && parsed.variants.isNotEmpty() && resolutionDepth < 2) {
            resolutionDepth++
            if (selectedAudioTrack == null && parsed.audioTracks.isNotEmpty()) {
                val wantDub = audioType.equals("Dub", ignoreCase = true) ||
                    audioType.contains("dub", ignoreCase = true) ||
                    audioType.contains("english", ignoreCase = true)
                val usableTracks = parsed.audioTracks.filter { it.uri.isNotBlank() }
                selectedAudioTrack = if (wantDub) {
                    usableTracks.firstOrNull {
                        it.audioType.equals("Dub", ignoreCase = true) &&
                            (it.language.startsWith("en", ignoreCase = true) ||
                                it.label.contains("english", ignoreCase = true) ||
                                it.label.contains("dub", ignoreCase = true))
                    } ?: usableTracks.firstOrNull {
                        it.audioType.equals("Dub", ignoreCase = true)
                    } ?: usableTracks.firstOrNull {
                        it.language.startsWith("en", ignoreCase = true) ||
                            it.label.contains("english", ignoreCase = true) ||
                            it.label.contains("dub", ignoreCase = true)
                    } ?: usableTracks.firstOrNull {
                        !StreamPlaylistParser.isJapaneseAudioTrack(it.label, it.language)
                    } ?: usableTracks.firstOrNull()
                } else {
                    usableTracks.firstOrNull {
                        StreamPlaylistParser.isJapaneseAudioTrack(it.label, it.language)
                    } ?: usableTracks.firstOrNull {
                        it.audioType.equals("Sub", ignoreCase = true)
                    } ?: usableTracks.firstOrNull()
                }
            }
            val selected = if (targetHeight > 0) {
                parsed.variants.minByOrNull { kotlin.math.abs(it.height - targetHeight) }
                    ?: parsed.variants.first()
            } else {
                parsed.variants.first()
            }
            if (selected.streamUrl.isNotBlank() && selected.streamUrl != videoPlaylistUrl) {
                videoPlaylistUrl = selected.streamUrl
                videoPlaylistText = fetchTextWithRetry(videoPlaylistUrl, referer)
                parsed = StreamPlaylistParser.parseHlsMaster(videoPlaylistUrl, videoPlaylistText)
            } else {
                break
            }
        }

        if (selectedAudioTrack != null && selectedAudioTrack.uri.isNotBlank()) {
            val videoDir = File(folder, "video").apply { mkdirs() }
            val audioDir = File(folder, "audio").apply { mkdirs() }

            val localVideoPlaylist = downloadMediaPlaylist(
                playlistUrl = videoPlaylistUrl,
                playlistText = videoPlaylistText,
                referer = referer,
                folder = videoDir,
                playlistFileName = "video.m3u8",
                progressStart = 5,
                progressEnd = 82,
                onBytesAdded = onBytesAdded,
                onProgress = onProgress
            )

            val audioPlaylistText = fetchTextWithRetry(selectedAudioTrack.uri, referer)
            val localAudioPlaylist = downloadMediaPlaylist(
                playlistUrl = selectedAudioTrack.uri,
                playlistText = audioPlaylistText,
                referer = referer,
                folder = audioDir,
                playlistFileName = "audio.m3u8",
                progressStart = 82,
                progressEnd = 96,
                onBytesAdded = onBytesAdded,
                onProgress = onProgress
            )

            val groupId = selectedAudioTrack.groupId.ifBlank { "audio" }
            val lang = selectedAudioTrack.language.ifBlank { "und" }
            val name = selectedAudioTrack.label.ifBlank { audioType }
            val bandwidth = when {
                targetHeight >= 1080 -> 4_500_000
                targetHeight >= 720 -> 2_400_000
                else -> 1_400_000
            }
            val masterFile = File(folder, "local.m3u8")
            val masterContent = buildString {
                appendLine("#EXTM3U")
                appendLine("#EXT-X-VERSION:3")
                appendLine(
                    """#EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID="$groupId",NAME="$name",LANGUAGE="$lang",DEFAULT=YES,AUTOSELECT=YES,URI="audio/${localAudioPlaylist.name}""""
                )
                appendLine("""#EXT-X-STREAM-INF:BANDWIDTH=$bandwidth,AUDIO="$groupId"""")
                appendLine("video/${localVideoPlaylist.name}")
            }
            masterFile.writeText(masterContent)
            return masterFile
        }

        return downloadMediaPlaylist(
            playlistUrl = videoPlaylistUrl,
            playlistText = videoPlaylistText,
            referer = referer,
            folder = folder,
            playlistFileName = "local.m3u8",
            progressStart = 5,
            progressEnd = 96,
            onBytesAdded = onBytesAdded,
            onProgress = onProgress
        )
    }

    private suspend fun downloadMediaPlaylist(
        playlistUrl: String,
        playlistText: String,
        referer: String,
        folder: File,
        playlistFileName: String,
        progressStart: Int,
        progressEnd: Int,
        onBytesAdded: (Long) -> Unit,
        onProgress: suspend (Int) -> Unit
    ): File {
        val normalizedPlaylistText = rewriteKwikPlaylistIvs(playlistText) ?: playlistText
        val lines = normalizedPlaylistText.replace("\r\n", "\n").lines()
        val segmentLinesCount = lines.count { line ->
            val trimmed = line.trim()
            trimmed.isNotEmpty() && !trimmed.startsWith("#")
        }
        require(segmentLinesCount > 0) { "HLS playlist contains no playable media segments" }

        val rewrittenLines = ArrayList<String>(lines.size)
        var segmentIdx = 0
        var keyIdx = 0
        var mapIdx = 0
        val progressSpan = (progressEnd - progressStart).coerceAtLeast(1)

        for (rawLine in lines) {
            coroutineContext.ensureActive()
            val trimmed = rawLine.trim()
            when {
                trimmed.startsWith("#EXT-X-KEY:") -> {
                    val uriMatch = uriAttrRegex.find(trimmed)
                    if (uriMatch != null) {
                        val keyUrl = StreamPlaylistParser.resolveUrl(playlistUrl, uriMatch.groupValues[1])
                        val keyName = "key_${keyIdx++}.bin"
                        val keyFile = File(folder, keyName)
                        val synthesizedKey = if (keyUrl.substringBefore('?').endsWith("key.bin", ignoreCase = true)) {
                            uniqueStreamKeyBytes(activePlaylistKey)
                        } else {
                            null
                        }
                        val bytes = when {
                            keyFile.exists() && keyFile.length() > 0L -> keyFile.length()
                            synthesizedKey != null -> {
                                keyFile.writeBytes(synthesizedKey)
                                synthesizedKey.size.toLong()
                            }
                            else -> downloadBinaryWithRetry(keyUrl, referer, keyFile, rejectHtml = true) {}
                        }
                        onBytesAdded(bytes)
                        rewrittenLines.add(uriAttrRegex.replace(trimmed, """URI="$keyName""""))
                    } else {
                        rewrittenLines.add(trimmed)
                    }
                }
                trimmed.startsWith("#EXT-X-MAP:") -> {
                    val uriMatch = uriAttrRegex.find(trimmed)
                    if (uriMatch != null) {
                        val mapUrl = StreamPlaylistParser.resolveUrl(playlistUrl, uriMatch.groupValues[1])
                        val mapName = "init_${mapIdx++}.mp4"
                        val mapFile = File(folder, mapName)
                        val bytes = if (mapFile.exists() && mapFile.length() > 0L) {
                            mapFile.length()
                        } else {
                            downloadBinaryWithRetry(mapUrl, referer, mapFile, rejectHtml = true) {}
                        }
                        onBytesAdded(bytes)
                        rewrittenLines.add(uriAttrRegex.replace(trimmed, """URI="$mapName""""))
                    } else {
                        rewrittenLines.add(trimmed)
                    }
                }
                trimmed.isEmpty() || trimmed.startsWith("#") -> {
                    rewrittenLines.add(trimmed)
                }
                else -> {
                    val segUrl = StreamPlaylistParser.resolveUrl(playlistUrl, trimmed)
                    val pathLower = segUrl.substringBefore('?').lowercase()
                    val isImageWrapped = pathLower.endsWith(".png") || pathLower.endsWith(".webp")
                    val segExt = when {
                        pathLower.endsWith(".m4s") -> "m4s"
                        pathLower.endsWith(".aac") -> "aac"
                        pathLower.endsWith(".mp4") -> "mp4"
                        else -> "ts"
                    }
                    val segName = String.format("seg_%05d.%s", segmentIdx, segExt)
                    val segFile = File(folder, segName)
                    val bytes = if (segFile.exists() && segFile.length() > 0L) {
                        segFile.length()
                    } else {
                        val downloaded = downloadBinaryWithRetry(
                            url = segUrl,
                            referer = referer,
                            destFile = segFile,
                            rejectHtml = true
                        ) {}
                        if (isImageWrapped || activePlaylistKey.isNotBlank() && ':' !in activePlaylistKey) {
                            val rawBytes = segFile.readBytes()
                            val unwrapped = decodeFlixcloudSegment(rawBytes)
                            if (unwrapped != null && unwrapped.isNotEmpty()) {
                                segFile.writeBytes(unwrapped)
                                unwrapped.size.toLong()
                            } else {
                                downloaded
                            }
                        } else {
                            downloaded
                        }
                    }
                    require(bytes > 0L) { "Downloaded empty HLS segment $segName" }
                    onBytesAdded(bytes)
                    rewrittenLines.add(segName)
                    segmentIdx++
                    val pct = progressStart + ((segmentIdx * progressSpan.toFloat()) / segmentLinesCount).roundToInt()
                    onProgress(pct.coerceIn(progressStart, progressEnd))
                }
            }
        }

        val localPlaylist = File(folder, playlistFileName)
        val tmpPlaylist = File(folder, "$playlistFileName.tmp")
        tmpPlaylist.writeText(rewrittenLines.joinToString("\n"))
        if (localPlaylist.exists()) localPlaylist.delete()
        if (!tmpPlaylist.renameTo(localPlaylist)) {
            localPlaylist.writeText(tmpPlaylist.readText())
            tmpPlaylist.delete()
        }
        return localPlaylist
    }

    private suspend fun fetchTextWithRetry(url: String, referer: String, maxAttempts: Int = 4): String {
        var lastErr: Throwable? = null
        val flixKey = activePlaylistKey.takeIf { it.isNotBlank() && ':' !in it }
        for (attempt in 1..maxAttempts) {
            coroutineContext.ensureActive()
            try {
                val req = buildRequest(url, referer)
                var retryAfterHeader: String? = null
                var rateLimited = false
                val decodedText = okHttpClient.newCall(req).execute().use { resp ->
                    if (resp.code == 429 && attempt < maxAttempts) {
                        rateLimited = true
                        retryAfterHeader = resp.header("Retry-After")
                        return@use ""
                    }
                    if (!resp.isSuccessful) error("HTTP ${resp.code} fetching $url")
                    val contentType = resp.header("Content-Type").orEmpty().lowercase()
                    if (contentType.contains("text/html")) {
                        error("Server returned an HTML page instead of a playlist")
                    }
                    val rawBytes = resp.body?.bytes() ?: ByteArray(0)
                    if (flixKey != null) {
                        decodeFlixcloudPlaylist(rawBytes, flixKey)?.toString(Charsets.UTF_8)
                            ?: rawBytes.toString(Charsets.UTF_8)
                    } else {
                        rawBytes.toString(Charsets.UTF_8)
                    }
                }
                if (rateLimited) {
                    val waitMs = rateLimitDelayMs(attempt - 1, retryAfterHeader, System.currentTimeMillis())
                    delay(waitMs)
                    continue
                }
                if (decodedText.isEmpty()) error("Empty playlist returned by $url")
                if (true) {
                    if (looksLikeHtmlPayload(decodedText)) {
                        error("Server returned an HTML page instead of a playlist")
                    }
                    if (!decodedText.contains("#EXTM3U")) {
                        error("Invalid HLS playlist returned by server")
                    }
                    return decodedText
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                lastErr = t
                if (t.message?.contains("HTML", ignoreCase = true) == true) throw t
                if (attempt < maxAttempts) {
                    delay(350L * attempt)
                }
            }
        }
        throw lastErr ?: IllegalStateException("Failed to fetch playlist $url")
    }

    private suspend fun downloadBinaryWithRetry(
        url: String,
        referer: String,
        destFile: File,
        rejectHtml: Boolean = true,
        maxAttempts: Int = 4,
        onPercent: suspend (Int) -> Unit
    ): Long {
        var lastErr: Throwable? = null
        for (attempt in 1..maxAttempts) {
            coroutineContext.ensureActive()
            try {
                return downloadBinaryToTempAndRename(
                    url = url,
                    referer = referer,
                    destFile = destFile,
                    rejectHtml = rejectHtml,
                    onPercent = onPercent
                )
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                lastErr = t
                if (t.message?.contains("HTML", ignoreCase = true) == true) throw t
                if (attempt < maxAttempts) {
                    val waitMs = if (t.message?.contains("HTTP 429") == true) {
                        rateLimitDelayMs(attempt - 1, null, System.currentTimeMillis())
                    } else {
                        350L * attempt
                    }
                    delay(waitMs)
                }
            }
        }
        throw lastErr ?: IllegalStateException("Failed to download $url")
    }

    private suspend fun downloadResumableBinaryFile(
        url: String,
        referer: String,
        destFile: File,
        maxAttempts: Int = 3,
        onPercent: suspend (Int) -> Unit
    ): Long {
        if (destFile.exists() && destFile.length() > 0L) {
            onPercent(95)
            return destFile.length()
        }
        val partFile = File(destFile.parentFile, "${destFile.name}.part")
        var lastErr: Throwable? = null
        for (attempt in 1..maxAttempts) {
            coroutineContext.ensureActive()
            try {
                val existingBytes = if (partFile.exists()) partFile.length() else 0L
                val reqBuilder = buildRequest(url, referer).newBuilder()
                if (existingBytes > 0L) {
                    reqBuilder.header("Range", "bytes=$existingBytes-")
                }
                okHttpClient.newCall(reqBuilder.build()).execute().use { resp ->
                    if (resp.code == 416 && existingBytes > 0L) {
                        partFile.delete()
                        error("Range unsatisfiable; restarting")
                    }
                    if (!resp.isSuccessful) error("HTTP ${resp.code} downloading $url")
                    val contentType = resp.header("Content-Type").orEmpty().lowercase()
                    if (contentType.contains("text/html")) {
                        partFile.delete()
                        error("Selected server returned an HTML page instead of a video file")
                    }
                    val body = resp.body ?: error("Empty body downloading $url")
                    val appendMode = resp.code == 206 && existingBytes > 0L
                    val remainingLength = body.contentLength()
                    val totalExpected = if (appendMode && remainingLength > 0L) {
                        existingBytes + remainingLength
                    } else {
                        remainingLength
                    }
                    var copied = if (appendMode) existingBytes else 0L
                    var lastReported = -1
                    var checkedPrefix = appendMode

                    body.byteStream().use { input ->
                        FileOutputStream(partFile, appendMode).use { output ->
                            val buffer = ByteArray(32 * 1024)
                            while (true) {
                                coroutineContext.ensureActive()
                                val read = input.read(buffer)
                                if (read < 0) break
                                if (!checkedPrefix && read > 0) {
                                    checkedPrefix = true
                                    val head = String(buffer, 0, read.coerceAtMost(256), Charsets.UTF_8)
                                    if (looksLikeHtmlPayload(head)) {
                                        partFile.delete()
                                        error("Selected server returned HTML instead of video bytes")
                                    }
                                }
                                output.write(buffer, 0, read)
                                copied += read
                                if (totalExpected > 0L) {
                                    val pct = ((copied * 100L) / totalExpected).toInt()
                                    if (pct != lastReported && pct % 3 == 0) {
                                        lastReported = pct
                                        onPercent(pct)
                                    }
                                }
                            }
                        }
                    }
                    require(partFile.exists() && partFile.length() > 0L) {
                        "Downloaded empty media file"
                    }
                    if (destFile.exists()) destFile.delete()
                    if (!partFile.renameTo(destFile)) {
                        partFile.copyTo(destFile, overwrite = true)
                        partFile.delete()
                    }
                    return destFile.length()
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                lastErr = t
                if (t.message?.contains("HTML", ignoreCase = true) == true) throw t
                if (attempt < maxAttempts) {
                    delay(400L * attempt)
                }
            }
        }
        throw lastErr ?: IllegalStateException("Failed to download $url")
    }

    private suspend fun downloadBinaryToTempAndRename(
        url: String,
        referer: String,
        destFile: File,
        rejectHtml: Boolean,
        onPercent: suspend (Int) -> Unit
    ): Long {
        val tmpFile = File(destFile.parentFile, "${destFile.name}.tmp")
        if (tmpFile.exists()) tmpFile.delete()
        val req = buildRequest(url, referer)
        okHttpClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) error("HTTP ${resp.code} downloading $url")
            val contentType = resp.header("Content-Type").orEmpty().lowercase()
            if (rejectHtml && contentType.contains("text/html")) {
                error("Server returned HTML page instead of binary media")
            }
            val body = resp.body ?: error("Empty body downloading $url")
            val contentLength = body.contentLength()
            var copied = 0L
            var lastReported = -1
            var checkedPrefix = false
            body.byteStream().use { input ->
                FileOutputStream(tmpFile).use { output ->
                    val buffer = ByteArray(16 * 1024)
                    while (true) {
                        coroutineContext.ensureActive()
                        val read = input.read(buffer)
                        if (read < 0) break
                        if (rejectHtml && !checkedPrefix && read > 0) {
                            checkedPrefix = true
                            val head = String(buffer, 0, read.coerceAtMost(256), Charsets.UTF_8)
                            if (looksLikeHtmlPayload(head)) {
                                tmpFile.delete()
                                error("Server returned HTML page instead of binary media")
                            }
                        }
                        output.write(buffer, 0, read)
                        copied += read
                        if (contentLength > 0L) {
                            val pct = ((copied * 100L) / contentLength).toInt()
                            if (pct != lastReported && pct % 4 == 0) {
                                lastReported = pct
                                onPercent(pct)
                            }
                        }
                    }
                }
            }
            require(copied > 0L && tmpFile.exists()) { "Empty download response for $url" }
            if (destFile.exists()) destFile.delete()
            if (!tmpFile.renameTo(destFile)) {
                tmpFile.copyTo(destFile, overwrite = true)
                tmpFile.delete()
            }
            return destFile.length()
        }
    }

    private fun computeFolderSizeBytes(dir: File): Long {
        if (!dir.exists()) return 0L
        var sum = 0L
        dir.walkTopDown().forEach { f ->
            if (f.isFile) sum += f.length()
        }
        return sum
    }

    private fun buildRequest(url: String, referer: String): Request {
        val rewritten = MegaPlayCdnHealth.rewrite(url, referer.takeIf { it.isNotBlank() })
        val headers = mediaRequestHeaders(
            referer = referer.takeIf { it.isNotBlank() },
            userAgent = PlayerMediaCache.STREAM_USER_AGENT,
            extraHeaders = activeExtraHeaders
        )
        return Request.Builder()
            .url(rewritten)
            .header("User-Agent", PlayerMediaCache.STREAM_USER_AGENT)
            .apply {
                headers.forEach { (k, v) ->
                    if (k.isNotBlank() && v.isNotBlank()) header(k, v)
                }
            }
            .build()
    }

    suspend fun downloadSubtitleAsset(
        rawSubtitleUrl: String,
        videoReferer: String,
        subtitleReferer: String,
        subtitleHeaders: Map<String, String>,
        targetDir: File,
        languageHint: String,
        fileBaseName: String = "subtitle"
    ): File? = withContext(Dispatchers.IO) {
        val normalizedUrl = VttSubtitleParser.normalizeSubtitleUrl(rawSubtitleUrl)
        if (normalizedUrl.isBlank()) return@withContext null

        val pathNoQuery = normalizedUrl.substringBefore('?').lowercase()
        val rawExt = when {
            pathNoQuery.endsWith(".srt") -> "srt"
            pathNoQuery.endsWith(".ass") || pathNoQuery.endsWith(".ssa") -> "ass"
            else -> "vtt"
        }

        val existingCandidate = listOf("vtt", "srt", "ass")
            .map { File(targetDir, "$fileBaseName.$it") }
            .firstOrNull { it.exists() && it.length() > 0L }
        if (existingCandidate != null) {
            return@withContext existingCandidate
        }

        val subOrigin = NetworkUtils.originFromUrl(normalizedUrl)
        val mergedHeaders = LinkedHashMap<String, String>().apply {
            subtitleHeaders.forEach { (k, v) -> if (k.isNotBlank() && v.isNotBlank()) put(k, v) }
            if (subtitleReferer.isNotBlank() && keys.none { it.equals("Referer", ignoreCase = true) }) {
                put("Referer", subtitleReferer)
            }
        }

        val profiles = buildList {
            if (mergedHeaders.isNotEmpty()) add(mergedHeaders)
            if (videoReferer.isNotBlank()) {
                val videoMap = linkedMapOf("Referer" to videoReferer)
                NetworkUtils.originFromUrl(videoReferer).takeIf { it.isNotBlank() }?.let {
                    videoMap["Origin"] = it
                }
                add(videoMap)
            }
            if (subOrigin.isNotBlank()) {
                add(mapOf("Referer" to "$subOrigin/"))
            }
            add(emptyMap())
        }.distinct()

        for (profile in profiles) {
            val bytes = runCatching {
                val req = Request.Builder()
                    .url(normalizedUrl)
                    .header("User-Agent", PlayerMediaCache.STREAM_USER_AGENT)
                    .header("Accept", "text/vtt,application/x-subrip,text/plain,*/*")
                    .apply {
                        profile.forEach { (k, v) ->
                            if (k.isNotBlank() && v.isNotBlank()) header(k, v)
                        }
                    }
                    .build()
                okHttpClient.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) null else resp.body?.bytes()
                }
            }.getOrNull() ?: continue

            if (bytes.isEmpty()) continue
            val decoded = VttSubtitleParser.decodeSubtitleBytes(bytes, languageHint)
            if (decoded.isBlank() || VttSubtitleParser.looksLikeHtmlOrErrorPage(decoded)) continue

            val trimmed = decoded.trimStart('\uFEFF', ' ', '\t', '\r', '\n')
            if (trimmed.startsWith("#EXTM3U", ignoreCase = true)) {
                val refToTry = profile.entries.firstOrNull { it.key.equals("Referer", ignoreCase = true) }?.value
                    ?: subtitleReferer.ifBlank { videoReferer }
                val cues = VttSubtitleParser.fetchAndParse(
                    client = okHttpClient,
                    url = normalizedUrl,
                    referer = refToTry,
                    headers = profile,
                    languageHint = languageHint
                )
                if (cues.isNotEmpty()) {
                    val outFile = File(targetDir, "$fileBaseName.vtt")
                    outFile.writeText(VttSubtitleParser.serializeAsWebVtt(cues), Charsets.UTF_8)
                    AniLabDiagnosticLogger.logSubtitle(
                        "SUB_DOWNLOAD_SAVED",
                        "kind=hls cues=${cues.size} bytes=${outFile.length()} lang='$languageHint' file=${outFile.name}"
                    )
                    return@withContext outFile
                }
                continue
            }

            val parsedCues = VttSubtitleParser.parse(decoded)
            if (parsedCues.isNotEmpty()) {
                val outFile = File(targetDir, "$fileBaseName.$rawExt")
                outFile.writeText(decoded, Charsets.UTF_8)
                AniLabDiagnosticLogger.logSubtitle(
                    "SUB_DOWNLOAD_SAVED",
                    "kind=$rawExt cues=${parsedCues.size} bytes=${outFile.length()} lang='$languageHint' file=${outFile.name}"
                )
                return@withContext outFile
            }
        }

        AniLabDiagnosticLogger.logSubtitle(
            "SUB_DOWNLOAD_FAILED",
            "lang='$languageHint' url=${normalizedUrl.take(120)}"
        )
        null
    }

    private fun writeOfflineSubtitlesManifest(targetDir: File, entries: List<OfflineSubtitleEntry>) {
        runCatching {
            val arr = JSONArray()
            entries.forEach { entry ->
                arr.put(
                    JSONObject().apply {
                        put("language", entry.language)
                        put("code", entry.code)
                        put("fileUri", entry.fileUri)
                    }
                )
            }
            File(targetDir, SUBTITLES_MANIFEST_FILE).writeText(arr.toString(), Charsets.UTF_8)
        }
    }

    companion object {
        private const val SUBTITLES_MANIFEST_FILE = "subtitles_manifest.json"

        fun readOfflineSubtitlesManifest(
            localMediaPath: String?,
            localSubtitlePath: String?
        ): List<OfflineSubtitleEntry> {
            val mediaParent = localMediaPath?.removePrefix("file://")?.takeIf { it.isNotBlank() }?.let { File(it).parentFile }
            val subParent = localSubtitlePath?.removePrefix("file://")?.takeIf { it.isNotBlank() }?.let { File(it).parentFile }
            val dir = mediaParent ?: subParent ?: return emptyList()
            val manifestFile = File(dir, SUBTITLES_MANIFEST_FILE)
            if (!manifestFile.exists() || manifestFile.length() == 0L) return emptyList()
            return runCatching {
                val arr = JSONArray(manifestFile.readText(Charsets.UTF_8))
                buildList {
                    for (i in 0 until arr.length()) {
                        val obj = arr.optJSONObject(i) ?: continue
                        val fileUri = obj.optString("fileUri").trim()
                        val file = File(fileUri.removePrefix("file://"))
                        if (fileUri.isNotBlank() && file.exists() && file.length() > 0L) {
                            add(
                                OfflineSubtitleEntry(
                                    language = obj.optString("language").ifBlank { "English" },
                                    code = obj.optString("code").ifBlank { "SUB" },
                                    fileUri = fileUri
                                )
                            )
                        }
                    }
                }
            }.getOrDefault(emptyList())
        }

        fun isHlsUrlOrKind(url: String, kind: String): Boolean {
            return kind.equals("hls", ignoreCase = true) ||
                url.contains(".m3u8", ignoreCase = true)
        }

        fun looksLikeHtmlPayload(sample: String): Boolean {
            val trimmed = sample.trimStart().lowercase()
            return trimmed.startsWith("<!doctype html") ||
                trimmed.startsWith("<html") ||
                trimmed.startsWith("<head") ||
                trimmed.startsWith("<script")
        }
    }
}
