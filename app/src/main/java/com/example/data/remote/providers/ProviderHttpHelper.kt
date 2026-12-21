package com.example.data.remote.providers

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.net.URI
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.concurrent.TimeUnit

internal class ProviderHttpHelper(baseClient: OkHttpClient) {

    val client: OkHttpClient = baseClient.newBuilder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .writeTimeout(12, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    data class HttpBytesResponse(
        val code: Int,
        val contentType: String,
        val bytes: ByteArray,
        val finalUrl: String,
        val setCookies: List<String>
    ) {
        val isSuccessful: Boolean get() = code in 200..299
        fun text(): String = bytes.toString(Charsets.UTF_8)
    }

    suspend fun getBytes(
        url: String,
        referer: String = "",
        headers: Map<String, String> = emptyMap(),
        desktopUa: Boolean = false,
        userAgent: String? = null
    ): HttpBytesResponse = withContext(Dispatchers.IO) {
        val req = buildGetRequest(url, referer, headers, desktopUa, userAgent)
        client.newCall(req).execute().use { resp ->
            HttpBytesResponse(
                code = resp.code,
                contentType = resp.header("Content-Type").orEmpty(),
                bytes = resp.body?.bytes() ?: ByteArray(0),
                finalUrl = resp.request.url.toString(),
                setCookies = resp.headers("Set-Cookie")
            )
        }
    }

    suspend fun getText(
        url: String,
        referer: String = "",
        headers: Map<String, String> = emptyMap(),
        desktopUa: Boolean = false,
        userAgent: String? = null
    ): String {
        val resp = getBytes(url, referer, headers, desktopUa, userAgent)
        if (!resp.isSuccessful) error("HTTP ${resp.code} for $url")
        return resp.text()
    }

    suspend fun postJson(
        url: String,
        jsonBody: String,
        referer: String = "",
        headers: Map<String, String> = emptyMap(),
        userAgent: String? = null
    ): HttpBytesResponse = withContext(Dispatchers.IO) {
        val body = jsonBody.toRequestBody("application/json; charset=utf-8".toMediaType())
        val builder = Request.Builder()
            .url(url)
            .header("User-Agent", userAgent ?: MOBILE_UA)
            .header("Accept", "application/json,text/plain,*/*")
            .header("Content-Type", "application/json")
            .post(body)
        if (referer.isNotBlank()) {
            builder.header("Referer", referer)
            val origin = originFrom(referer)
            if (origin.isNotBlank() && headers.keys.none { it.equals("Origin", ignoreCase = true) }) {
                builder.header("Origin", origin)
            }
        }
        headers.forEach { (k, v) -> builder.header(k, v) }
        client.newCall(builder.build()).execute().use { resp ->
            HttpBytesResponse(
                code = resp.code,
                contentType = resp.header("Content-Type").orEmpty(),
                bytes = resp.body?.bytes() ?: ByteArray(0),
                finalUrl = resp.request.url.toString(),
                setCookies = resp.headers("Set-Cookie")
            )
        }
    }

    suspend fun postForm(
        url: String,
        formBody: String,
        referer: String = "",
        headers: Map<String, String> = emptyMap(),
        userAgent: String? = null
    ): HttpBytesResponse = withContext(Dispatchers.IO) {
        val body = formBody.toRequestBody("application/x-www-form-urlencoded; charset=utf-8".toMediaType())
        val builder = Request.Builder()
            .url(url)
            .header("User-Agent", userAgent ?: MOBILE_UA)
            .header("Accept", "application/json,text/plain,*/*")
            .post(body)
        if (referer.isNotBlank()) {
            builder.header("Referer", referer)
            val origin = originFrom(referer)
            if (origin.isNotBlank() && headers.keys.none { it.equals("Origin", ignoreCase = true) }) {
                builder.header("Origin", origin)
            }
        }
        headers.forEach { (k, v) -> builder.header(k, v) }
        client.newCall(builder.build()).execute().use { resp ->
            HttpBytesResponse(
                code = resp.code,
                contentType = resp.header("Content-Type").orEmpty(),
                bytes = resp.body?.bytes() ?: ByteArray(0),
                finalUrl = resp.request.url.toString(),
                setCookies = resp.headers("Set-Cookie")
            )
        }
    }

    suspend fun isPlayableHls(
        url: String,
        referer: String = "",
        headers: Map<String, String> = emptyMap()
    ): Boolean = runCatching {
        val resp = getBytes(url, referer, headers)
        if (!resp.isSuccessful) return@runCatching false
        resp.text().trimStart().startsWith("#EXTM3U")
    }.getOrDefault(false)

    private fun buildGetRequest(
        url: String,
        referer: String,
        headers: Map<String, String>,
        desktopUa: Boolean,
        userAgent: String?
    ): Request {
        val effectiveUa = userAgent ?: if (desktopUa) DESKTOP_UA else MOBILE_UA
        val builder = Request.Builder()
            .url(url)
            .header("User-Agent", effectiveUa)
            .header("Accept", "application/json,text/html,application/xhtml+xml,*/*;q=0.9")
        if (referer.isNotBlank()) {
            builder.header("Referer", referer)
        }
        // Only apply headers explicitly supplied by the caller; never auto-inject Origin on GETs.
        headers.forEach { (k, v) -> builder.header(k, v) }
        return builder.build()
    }

    companion object {
        const val MOBILE_UA =
            "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/137.0.0.0 Mobile Safari/537.36"
        const val DESKTOP_UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/137.0.0.0 Safari/537.36"

        fun enc(value: String): String = URLEncoder.encode(value, StandardCharsets.UTF_8.name())

        fun originFrom(url: String): String = runCatching {
            val uri = URI(url)
            if (!uri.scheme.isNullOrBlank() && !uri.host.isNullOrBlank()) {
                val portPart = if (uri.port > 0) ":${uri.port}" else ""
                "${uri.scheme}://${uri.host}$portPart"
            } else {
                ""
            }
        }.getOrDefault("")
    }
}
