package com.example.data.player

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener
import com.example.util.AniLabDiagnosticLogger
import java.util.concurrent.atomic.AtomicInteger

@UnstableApi
internal class UniqueStreamKeyDataSource(
    private val upstream: DataSource,
    private val playlistKey: () -> String?
) : DataSource {
    private var buffered: ByteArray? = null
    private var bufferedPosition = 0
    private var requestedUri: Uri? = null
    private var upstreamOpen = false

    override fun addTransferListener(transferListener: TransferListener) {
        upstream.addTransferListener(transferListener)
    }

    override fun open(dataSpec: DataSpec): Long {
        buffered = null
        bufferedPosition = 0
        requestedUri = null
        upstreamOpen = false
        runCatching { upstream.close() }

        val keyBytes = uniqueStreamKeyBytes(playlistKey())
        val path = dataSpec.uri.path.orEmpty()
        if (keyBytes == null || dataSpec.position != 0L || !path.endsWith("key.bin", ignoreCase = true)) {
            val length = upstream.open(dataSpec)
            upstreamOpen = true
            return length
        }
        if (synthesizedLogCount.getAndIncrement() < 3) {
            AniLabDiagnosticLogger.logWatchingEpisode(
                "UNIQUESTREAM_KEY",
                "Synthesized key.bin host=${dataSpec.uri.host ?: "unknown"}"
            )
        }
        requestedUri = dataSpec.uri
        buffered = keyBytes
        return keyBytes.size.toLong()
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        val data = buffered ?: return upstream.read(buffer, offset, length)
        if (bufferedPosition >= data.size) return C.RESULT_END_OF_INPUT
        val count = minOf(length, data.size - bufferedPosition)
        data.copyInto(buffer, offset, bufferedPosition, bufferedPosition + count)
        bufferedPosition += count
        return count
    }

    override fun getUri(): Uri? = requestedUri ?: upstream.uri

    override fun getResponseHeaders(): Map<String, List<String>> =
        if (buffered != null) emptyMap() else upstream.responseHeaders

    override fun close() {
        buffered = null
        bufferedPosition = 0
        requestedUri = null
        if (upstreamOpen) {
            upstreamOpen = false
            upstream.close()
        }
    }

    private companion object {
        val synthesizedLogCount = AtomicInteger(0)
    }
}

/**
 * The AES-128 segment key for a `uniquestream:<mediaId>` playlist key: the 32-char media id hex-decoded.
 */
internal fun uniqueStreamKeyBytes(playlistKey: String?): ByteArray? {
    val mediaId = playlistKey
        ?.takeIf { it.startsWith("uniquestream:") }
        ?.removePrefix("uniquestream:")
        ?: return null
    if (mediaId.length != 32) return null
    return runCatching {
        ByteArray(16) { index ->
            mediaId.substring(index * 2, index * 2 + 2).toInt(16).toByte()
        }
    }.getOrNull()
}
