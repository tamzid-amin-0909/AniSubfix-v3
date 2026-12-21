package com.example.data.player

import java.net.URI

private val CHROMIUM_MAJOR_REGEX = Regex("(?:Chrome|Chromium)/(\\d+)")

/** Builds the browser-shaped request profile shared by playback and offline downloads. */
internal fun mediaRequestHeaders(
    referer: String?,
    userAgent: String,
    extraHeaders: Map<String, String> = emptyMap(),
    defaultReferer: String? = null
): Map<String, String> {
    val safeReferer = referer?.takeIf(String::isNotBlank)
        ?: defaultReferer?.takeIf(String::isNotBlank)
        ?: return extraHeaders
    val refererUri = runCatching { URI(safeReferer) }.getOrNull()
    val origin = if (refererUri?.scheme != null && refererUri.host != null) {
        val port = if (refererUri.port > 0) ":${refererUri.port}" else ""
        "${refererUri.scheme}://${refererUri.host}$port"
    } else {
        safeReferer
    }
    val merged = linkedMapOf<String, String>()
    fun putCI(key: String, value: String) {
        if (key.isBlank() || value.isBlank()) return
        merged.keys.firstOrNull { it.equals(key, ignoreCase = true) }?.let { merged.remove(it) }
        merged[key] = value
    }
    putCI("Referer", safeReferer)
    putCI("Origin", origin)
    if (refererUri?.host.orEmpty().endsWith("flixcloud.cc", ignoreCase = true)) {
        val chromiumMajor = CHROMIUM_MAJOR_REGEX.find(userAgent)?.groupValues?.get(1) ?: "137"
        putCI("Accept", "*/*")
        putCI("Accept-Language", "en-US,en;q=0.9")
        putCI(
            "Sec-CH-UA",
            "\"Not;A=Brand\";v=\"8\", \"Chromium\";v=\"$chromiumMajor\", " +
                "\"Android WebView\";v=\"$chromiumMajor\""
        )
        putCI("Sec-CH-UA-Mobile", "?1")
        putCI("Sec-CH-UA-Platform", "\"Android\"")
        putCI("Sec-Fetch-Dest", "empty")
        putCI("Sec-Fetch-Mode", "cors")
        putCI("Sec-Fetch-Site", "same-site")
        putCI("X-Requested-With", "io.github.anilifecommunity.anilife")
    }
    extraHeaders.forEach { (k, v) -> putCI(k, v) }
    return merged
}
