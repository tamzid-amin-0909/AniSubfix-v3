package com.example.data.player

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener
import com.example.data.model.StreamServer
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.URLEncoder

@UnstableApi
internal class KwikPlaylistDataSource(
    private val upstream: DataSource
) : DataSource {
    private var buffered: ByteArray? = null
    private var bufferedPosition = 0
    private var upstreamOpen = false
    private var resolvedUri: Uri? = null
    private var responseHeaders: Map<String, List<String>> = emptyMap()

    override fun addTransferListener(transferListener: TransferListener) {
        upstream.addTransferListener(transferListener)
    }

    override fun open(dataSpec: DataSpec): Long {
        buffered = null
        bufferedPosition = 0
        resolvedUri = null
        responseHeaders = emptyMap()
        releaseUpstream()
        val length = upstream.open(dataSpec)
        upstreamOpen = true

        val path = dataSpec.uri.path.orEmpty()
        if (dataSpec.position != 0L || !path.endsWith(".m3u8", ignoreCase = true)) return length

        val raw = try {
            readBounded(length)
        } catch (error: Exception) {
            releaseUpstream()
            throw error
        }

        val text = raw.toString(Charsets.UTF_8)
        resolvedUri = upstream.uri
        responseHeaders = upstream.responseHeaders
        upstream.close()
        upstreamOpen = false

        val rewritten = rewriteKwikPlaylistIvs(text)?.toByteArray(Charsets.UTF_8)
        buffered = rewritten ?: raw
        return buffered!!.size.toLong()
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        val data = buffered ?: return upstream.read(buffer, offset, length)
        if (bufferedPosition >= data.size) return C.RESULT_END_OF_INPUT
        val count = minOf(length, data.size - bufferedPosition)
        data.copyInto(buffer, offset, bufferedPosition, bufferedPosition + count)
        bufferedPosition += count
        return count
    }

    override fun getUri(): Uri? = resolvedUri ?: upstream.uri

    override fun getResponseHeaders(): Map<String, List<String>> =
        if (responseHeaders.isNotEmpty()) responseHeaders else upstream.responseHeaders

    override fun close() {
        buffered = null
        bufferedPosition = 0
        resolvedUri = null
        responseHeaders = emptyMap()
        if (upstreamOpen) {
            upstreamOpen = false
            upstream.close()
        }
    }

    private fun releaseUpstream() {
        upstreamOpen = false
        runCatching { upstream.close() }
    }

    private fun readBounded(reportedLength: Long): ByteArray {
        if (reportedLength > MAX_PLAYLIST_BYTES) {
            throw IOException("Playlist exceeds the $MAX_PLAYLIST_BYTES byte safety limit")
        }
        return ByteArrayOutputStream(32 * 1_024).use { output ->
            val chunk = ByteArray(16 * 1_024)
            while (true) {
                val read = upstream.read(chunk, 0, chunk.size)
                if (read == C.RESULT_END_OF_INPUT) break
                if (read > 0) {
                    if (output.size() + read > MAX_PLAYLIST_BYTES) {
                        throw IOException("Playlist exceeds the $MAX_PLAYLIST_BYTES byte safety limit")
                    }
                    output.write(chunk, 0, read)
                }
            }
            output.toByteArray()
        }
    }

    private companion object {
        const val MAX_PLAYLIST_BYTES = 2 * 1_024 * 1_024
    }
}

internal fun rewriteKwikPlaylistIvs(playlist: String): String? {
    if (!playlist.startsWith("#EXTM3U")) return null
    val lines = playlist.split("\n")
    val keyLine = lines.map(String::trim).firstOrNull { it.startsWith(KWIK_KEY_TAG) } ?: return null
    if (!keyLine.contains("METHOD=AES-128", ignoreCase = true)) return null
    if (keyLine.contains(",IV=", ignoreCase = true)) return null

    val sequences = HashMap<Int, Long>()
    lines.forEachIndexed { index, line ->
        val uri = line.trim()
        if (uri.isEmpty() || uri.startsWith("#")) return@forEachIndexed
        val sequence = KWIK_SEGMENT_NAME.find(uri)?.groupValues?.get(1)?.toLongOrNull() ?: return null
        sequences[index] = sequence
    }
    if (sequences.isEmpty()) return null
    val eol = if (playlist.contains("\r\n")) "\r\n" else "\n"
    return lines.mapIndexed { index, line ->
        val sequence = sequences[index] ?: return@mapIndexed line
        "$keyLine,IV=${hlsIv(sequence)}$eol$line"
    }.joinToString("\n")
}

internal fun kwikProgressiveMp4(server: StreamServer, fileName: String): StreamServer? {
    if (!server.kind.equals("hls", ignoreCase = true) && !server.url.contains(".m3u8", ignoreCase = true)) {
        return null
    }
    val withoutScheme = server.url.substringAfter("://", missingDelimiterValue = "")
    if (withoutScheme.isEmpty()) return null
    val scheme = server.url.substringBefore("://")
    val authority = withoutScheme.substringBefore('/')
    val path = withoutScheme.substring(authority.length).substringBefore('?').substringBefore('#')
    if (!authority.lowercase().startsWith("vault-")) return null
    if (!path.startsWith("/stream/") || !path.endsWith("/uwu.m3u8")) return null
    val mp4Path = path.removeSuffix("/uwu.m3u8").replaceFirst("/stream/", "/mp4/")
    val encodedName = URLEncoder.encode(fileName, "UTF-8").replace("+", "%20")
    return server.copy(url = "$scheme://$authority$mp4Path?file=$encodedName", kind = "mp4")
}

internal fun hlsIv(sequence: Long): String = "0x" + "%032x".format(sequence)

private const val KWIK_KEY_TAG = "#EXT-X-KEY:"
private val KWIK_SEGMENT_NAME = Regex("""(?:^|/)segment-(\d+)-""", RegexOption.IGNORE_CASE)
