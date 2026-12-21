package com.example.data.player

import android.net.Uri
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.TransferListener
import java.io.IOException
import java.io.InterruptedIOException
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

@UnstableApi
internal class RateLimitBackoffDataSource(
    private val upstream: DataSource,
    private val cooldowns: HostCooldowns
) : DataSource {
    override fun addTransferListener(transferListener: TransferListener) {
        upstream.addTransferListener(transferListener)
    }

    override fun open(dataSpec: DataSpec): Long {
        val host = dataSpec.uri.host.orEmpty()
        return openWithRateLimitBackoff(
            host = host,
            cooldowns = cooldowns,
            rateLimit = ::rateLimitOf
        ) {
            runCatching { upstream.close() }
            upstream.open(dataSpec)
        }
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int =
        upstream.read(buffer, offset, length)

    override fun getUri(): Uri? = upstream.uri

    override fun getResponseHeaders(): Map<String, List<String>> = upstream.responseHeaders

    override fun close() {
        upstream.close()
    }
}

internal data class RateLimited(val retryAfter: String?)

@UnstableApi
private fun rateLimitOf(error: IOException): RateLimited? {
    if (error !is HttpDataSource.InvalidResponseCodeException) return null
    if (error.responseCode != HTTP_TOO_MANY_REQUESTS) return null
    return RateLimited(
        error.headerFields.entries
            .firstOrNull { it.key.equals("Retry-After", ignoreCase = true) }
            ?.value?.firstOrNull()
    )
}

internal fun <T> openWithRateLimitBackoff(
    host: String,
    cooldowns: HostCooldowns,
    rateLimit: (IOException) -> RateLimited?,
    nowMs: () -> Long = System::currentTimeMillis,
    onBackoff: (attempt: Int, delayMs: Long, retryAfter: String?) -> Unit = { _, _, _ -> },
    open: () -> T
): T {
    var attempt = 0
    while (true) {
        cooldowns.awaitClear(host)
        try {
            return open()
        } catch (error: IOException) {
            val limited = rateLimit(error)
            if (limited == null || attempt >= MAX_RATE_LIMIT_RETRIES) throw error
            val delayMs = rateLimitDelayMs(attempt, limited.retryAfter, nowMs())
            cooldowns.coolDown(host, delayMs)
            attempt++
            onBackoff(attempt, delayMs, limited.retryAfter)
        }
    }
}

internal class HostCooldowns(
    private val clock: () -> Long = System::currentTimeMillis,
    private val sleep: (Long) -> Unit = Thread::sleep
) {
    private val until = ConcurrentHashMap<String, Long>()

    fun coolDown(host: String, delayMs: Long) {
        val target = clock() + delayMs
        until.merge(host, target) { current, proposed -> maxOf(current, proposed) }
    }

    fun awaitClear(host: String) {
        while (true) {
            val remaining = (until[host] ?: return) - clock()
            if (remaining <= 0) {
                until.remove(host)
                return
            }
            try {
                sleep(remaining)
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
                throw InterruptedIOException("Cancelled while waiting out a rate limit")
            }
        }
    }
}

internal fun rateLimitDelayMs(attempt: Int, retryAfter: String?, nowMs: Long): Long {
    val advertised = retryAfter?.trim()?.let { value ->
        value.toLongOrNull()?.times(1_000L)
            ?: runCatching {
                SimpleDateFormat("EEE, dd MMM yyyy HH:mm:ss zzz", Locale.US).parse(value)!!.time - nowMs
            }.getOrNull()
    }
    val delay = advertised ?: (BASE_RATE_LIMIT_WAIT_MS shl attempt.coerceIn(0, 10))
    return delay.coerceIn(MIN_RATE_LIMIT_WAIT_MS, MAX_RATE_LIMIT_WAIT_MS)
}

private const val HTTP_TOO_MANY_REQUESTS = 429
internal const val MAX_RATE_LIMIT_RETRIES = 4
private const val BASE_RATE_LIMIT_WAIT_MS = 5_000L
private const val MIN_RATE_LIMIT_WAIT_MS = 1_000L
private const val MAX_RATE_LIMIT_WAIT_MS = 120_000L
