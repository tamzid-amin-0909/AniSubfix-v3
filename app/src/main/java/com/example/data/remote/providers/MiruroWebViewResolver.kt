package com.example.data.remote.providers

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.View
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import com.example.data.player.PlayerMediaCache
import com.example.data.remote.network.CloudflareClearance
import com.example.data.remote.network.CloudflareClearanceStore
import com.example.util.AniLabDiagnosticLogger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import java.net.URI
import java.util.Collections
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

internal data class MiruroWebViewCatalogPayload(
    val origin: String,
    val configBytes: ByteArray?,
    val playBytes: ByteArray?,
    val sniffedStream: MiruroEmbedStream? = null
)

/**
 * Ephemeral Chromium WebView resolver for Miruro catalog APIs, watch pages (/api/secure/pipe SPA),
 * and embed players. Preserves Chromium's genuine User-Agent, gives the detached WebView a real
 * viewport size + WebChromeClient so Cloudflare Turnstile and SPA hydration run normally, and
 * destroys the WebView immediately afterward.
 * Safely returns null on JVM / Robolectric runs without a real Android WebView.
 */
internal object MiruroWebViewResolver {

    private val gate = Mutex()
    private val catalogPending = ConcurrentHashMap<String, CompletableDeferred<MiruroWebViewCatalogPayload?>>()
    private val embedPending = ConcurrentHashMap<String, CompletableDeferred<MiruroEmbedStream?>>()

    @Volatile
    var lastCatalogTrace: String = ""
        private set

    @Volatile
    var lastWatchTrace: String = ""
        private set

    private fun appContext(): Context? {
        if (Build.FINGERPRINT.equals("robolectric", ignoreCase = true)) return null
        return FlixcloudResolver.getAppContext()
    }

    private fun shortHost(url: String): String =
        runCatching { URI(url).host.orEmpty().removePrefix("www.") }.getOrDefault(url.take(24))

    suspend fun fetchCatalogAndPlay(
        candidateOrigins: List<String>,
        anilistId: Int,
        malId: Int?,
        episodeNumber: Int,
        totalTimeoutMs: Long = 10_500L,
        perOriginTimeoutMs: Long = 4_800L
    ): MiruroWebViewCatalogPayload? {
        val ctx = appContext() ?: run {
            lastCatalogTrace = "no_ctx"
            return null
        }
        val origins = candidateOrigins.map { it.trimEnd('/') }.filter { it.startsWith("http", true) }.distinct()
        if (origins.isEmpty()) {
            lastCatalogTrace = "no_origins"
            return null
        }
        val trace = Collections.synchronizedList(mutableListOf<String>())
        val deadlineMs = System.currentTimeMillis() + totalTimeoutMs
        val outcome = gate.withLock {
            for (origin in origins) {
                val remainingMs = deadlineMs - System.currentTimeMillis()
                if (remainingMs < 1_200L) {
                    trace += "${shortHost(origin)}=budget"
                    break
                }
                val attemptBudget = minOf(perOriginTimeoutMs, remainingMs)
                val (payload, err) = fetchSingleOriginCatalog(
                    ctx = ctx,
                    origin = origin,
                    targetUrl = "$origin/",
                    anilistId = anilistId,
                    malId = malId,
                    episodeNumber = episodeNumber,
                    timeoutMs = attemptBudget,
                    watchPageMode = false
                )
                if (payload?.playBytes != null && payload.playBytes.isNotEmpty()) {
                    lastCatalogTrace = "${shortHost(payload.origin)}=ok"
                    AniLabDiagnosticLogger.logWatchingEpisode(
                        "MIRURO_WV_CATALOG_OK",
                        "origin=${payload.origin} bytes=${payload.playBytes.size}"
                    )
                    return@withLock payload
                }
                trace += "${shortHost(origin)}=${err.ifBlank { "timeout" }}"
            }
            null
        }
        if (outcome == null) {
            lastCatalogTrace = trace.joinToString(",").take(120)
        }
        return outcome
    }

    /**
     * Fallback for Miruro SPA mirrors using encrypted /api/secure/pipe endpoints where direct
     * /api/v1/anime calls return 404/403. Loads both known watch URL formats and intercepts
     * decrypted JSON/stream URLs inside Chromium.
     */
    suspend fun sniffWatchPage(
        candidateOrigins: List<String>,
        anilistId: Int,
        episodeNumber: Int,
        totalTimeoutMs: Long = 8_500L,
        perOriginTimeoutMs: Long = 5_000L
    ): MiruroWebViewCatalogPayload? {
        val ctx = appContext() ?: run {
            lastWatchTrace = "no_ctx"
            return null
        }
        if (anilistId <= 0) {
            lastWatchTrace = "no_al_id"
            return null
        }
        val origins = candidateOrigins.map { it.trimEnd('/') }.filter { it.startsWith("http", true) }.distinct()
        if (origins.isEmpty()) {
            lastWatchTrace = "no_origins"
            return null
        }
        val trace = Collections.synchronizedList(mutableListOf<String>())
        val deadlineMs = System.currentTimeMillis() + totalTimeoutMs
        val outcome = gate.withLock {
            for (origin in origins) {
                val watchUrls = listOf(
                    "$origin/watch?id=$anilistId&ep=$episodeNumber",
                    "$origin/watch/$anilistId?ep=$episodeNumber"
                )
                for (watchUrl in watchUrls) {
                    val remainingMs = deadlineMs - System.currentTimeMillis()
                    if (remainingMs < 1_500L) {
                        trace += "${shortHost(origin)}=budget"
                        lastWatchTrace = trace.joinToString(",").take(120)
                        return@withLock null
                    }
                    val attemptBudget = minOf(perOriginTimeoutMs, remainingMs)
                    val (payload, err) = fetchSingleOriginCatalog(
                        ctx = ctx,
                        origin = origin,
                        targetUrl = watchUrl,
                        anilistId = anilistId,
                        malId = null,
                        episodeNumber = episodeNumber,
                        timeoutMs = attemptBudget,
                        watchPageMode = true
                    )
                    if ((payload?.playBytes != null && payload.playBytes.isNotEmpty()) ||
                        (payload?.sniffedStream != null && payload.sniffedStream.streamUrl.isNotBlank())
                    ) {
                        lastWatchTrace = "${shortHost(payload.origin)}=ok"
                        AniLabDiagnosticLogger.logWatchingEpisode(
                            "MIRURO_WV_WATCH_OK",
                            "origin=${payload.origin} hasPlay=${payload.playBytes != null} hasStream=${payload.sniffedStream != null}"
                        )
                        return@withLock payload
                    }
                    val tag = if (watchUrl.contains("watch?id=")) "q" else "p"
                    trace += "${shortHost(origin)}/$tag=${err.ifBlank { "timeout" }}"
                    // If DNS/connect failed on this origin, skip the alternate watch URL on the same dead host.
                    if (err.startsWith("net_-2") || err.startsWith("net_-6") || err.startsWith("net_-8")) {
                        break
                    }
                }
            }
            null
        }
        if (outcome == null) {
            lastWatchTrace = trace.joinToString(",").take(120)
        }
        return outcome
    }

    private suspend fun fetchSingleOriginCatalog(
        ctx: Context,
        origin: String,
        targetUrl: String,
        anilistId: Int,
        malId: Int?,
        episodeNumber: Int,
        timeoutMs: Long,
        watchPageMode: Boolean
    ): Pair<MiruroWebViewCatalogPayload?, String> {
        val id = UUID.randomUUID().toString().replace("-", "")
        val deferred = CompletableDeferred<MiruroWebViewCatalogPayload?>()
        catalogPending[id] = deferred
        var lastErr = ""
        var webView: WebView? = null
        var stopPolling: (() -> Unit)? = null
        val main = Handler(Looper.getMainLooper())
        try {
            main.post {
                runCatching {
                    val (wv, cancelPoll) = createCatalogWebView(
                        ctx = ctx,
                        main = main,
                        requestId = id,
                        origin = origin,
                        anilistId = anilistId,
                        malId = malId,
                        episodeNumber = episodeNumber,
                        watchPageMode = watchPageMode,
                        onErr = { reason -> if (lastErr.isBlank()) lastErr = reason }
                    )
                    webView = wv
                    stopPolling = cancelPoll
                    wv.loadUrl(targetUrl)
                }.onFailure { err ->
                    lastErr = "init_${err.javaClass.simpleName}"
                    AniLabDiagnosticLogger.logWatchingEpisode("MIRURO_WV_INIT_ERR", "${err.javaClass.simpleName}:${err.message?.take(80)}")
                    catalogPending.remove(id)?.complete(null)
                }
            }
            val result = withTimeoutOrNull(timeoutMs) { deferred.await() }
            if (result == null && lastErr.isBlank()) {
                lastErr = "timeout"
            }
            return result to lastErr
        } finally {
            catalogPending.remove(id)
            main.post {
                runCatching { stopPolling?.invoke() }
                runCatching {
                    webView?.stopLoading()
                    webView?.loadUrl("about:blank")
                    webView?.destroy()
                }
            }
        }
    }

    private fun prepareViewport(wv: WebView) {
        runCatching {
            val wSpec = View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY)
            val hSpec = View.MeasureSpec.makeMeasureSpec(1920, View.MeasureSpec.EXACTLY)
            wv.measure(wSpec, hSpec)
            wv.layout(0, 0, 1080, 1920)
            wv.onResume()
            wv.resumeTimers()
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun createCatalogWebView(
        ctx: Context,
        main: Handler,
        requestId: String,
        origin: String,
        anilistId: Int,
        malId: Int?,
        episodeNumber: Int,
        watchPageMode: Boolean,
        onErr: (String) -> Unit
    ): Pair<WebView, () -> Unit> {
        val wv = WebView(ctx)
        // Preserve Chromium's genuine User-Agent so Sec-CH-UA / TLS / HTTP2 match Cloudflare checks.
        wv.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            mediaPlaybackRequiresUserGesture = !watchPageMode
            allowFileAccess = false
            allowContentAccess = false
            mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
            useWideViewPort = true
            loadWithOverviewMode = true
        }
        wv.webChromeClient = WebChromeClient()
        prepareViewport(wv)
        val realUa = wv.settings.userAgentString.orEmpty().ifBlank { PlayerMediaCache.STREAM_USER_AGENT }
        runCatching {
            CookieManager.getInstance().setAcceptCookie(true)
            CookieManager.getInstance().setAcceptThirdPartyCookies(wv, true)
        }

        val discoveredSubs = Collections.synchronizedList(mutableListOf<MiruroEmbedSubtitle>())
        val bridge = CatalogBridge(
            requestId = requestId,
            fallbackOrigin = origin,
            userAgent = realUa,
            discoveredSubs = discoveredSubs,
            onErr = onErr
        )
        wv.addJavascriptInterface(bridge, "AndroidMiruro")

        var injectedScript = false
        var stopped = false

        fun harvestCookies(urlOrOrigin: String) {
            val activeOrigin = ProviderHttpHelper.originFrom(urlOrOrigin).ifBlank { origin }
            val cookies = runCatching { CookieManager.getInstance().getCookie(activeOrigin) }.getOrNull().orEmpty()
            if (cookies.contains(CloudflareClearanceStore.CLEARANCE_COOKIE)) {
                val host = runCatching { URI(activeOrigin).host.orEmpty() }.getOrDefault("")
                if (host.isNotBlank()) {
                    CloudflareClearanceStore.save(host, CloudflareClearance(cookies, realUa))
                }
                runCatching { CookieManager.getInstance().flush() }
            }
        }

        fun tryInjectWhenReady(view: WebView?, url: String?) {
            if (stopped || view == null) return
            val activeUrl = url.orEmpty().ifBlank { view.url.orEmpty() }
            val activeOrigin = ProviderHttpHelper.originFrom(activeUrl).ifBlank { origin }
            harvestCookies(activeOrigin)
            if (watchPageMode) {
                view.evaluateJavascript(WATCH_PAGE_SNIFF_JS, null)
                return
            }
            if (injectedScript) return
            val title = view.title.orEmpty()
            val looksLikeCfPage = isCloudflareTitle(title)
            if (looksLikeCfPage || activeUrl.isBlank() || activeUrl == "about:blank") {
                return
            }
            injectedScript = true
            view.evaluateJavascript(
                catalogFetchScript(
                    requestId = requestId,
                    origin = activeOrigin,
                    anilistId = anilistId,
                    malId = malId ?: 0,
                    episodeNumber = episodeNumber
                ),
                null
            )
        }

        val pollRunnable = object : Runnable {
            override fun run() {
                if (stopped || !catalogPending.containsKey(requestId)) return
                tryInjectWhenReady(wv, wv.url)
                if (!stopped && catalogPending.containsKey(requestId)) {
                    main.postDelayed(this, 650L)
                }
            }
        }

        val cancelPoll = {
            stopped = true
            main.removeCallbacks(pollRunnable)
        }

        wv.webViewClient = object : WebViewClient() {
            override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                if (watchPageMode) {
                    view?.evaluateJavascript(WATCH_PAGE_SNIFF_JS, null)
                }
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                tryInjectWhenReady(view, url)
                if (!stopped && catalogPending.containsKey(requestId) && !injectedScript) {
                    main.removeCallbacks(pollRunnable)
                    main.postDelayed(pollRunnable, 650L)
                }
            }

            override fun shouldInterceptRequest(
                view: WebView?,
                request: WebResourceRequest?
            ): WebResourceResponse? {
                if (watchPageMode) {
                    val reqUrl = request?.url?.toString().orEmpty()
                    if (reqUrl.isNotBlank()) {
                        if (looksLikeSubtitleUrl(reqUrl)) {
                            bridge.recordSubtitle(reqUrl)
                        } else if (looksLikePlayableStreamUrl(reqUrl)) {
                            val reqRef = request?.requestHeaders?.entries
                                ?.firstOrNull { it.key.equals("Referer", ignoreCase = true) }
                                ?.value
                                .orEmpty()
                            bridge.onWatchStream(reqUrl, "", reqRef.ifBlank { "$origin/" })
                        }
                    }
                }
                return super.shouldInterceptRequest(view, request)
            }

            override fun onReceivedError(
                view: WebView?,
                request: WebResourceRequest?,
                error: WebResourceError?
            ) {
                if (request?.isForMainFrame == true) {
                    val code = error?.errorCode ?: -1
                    onErr("net_$code")
                    AniLabDiagnosticLogger.logWatchingEpisode(
                        "MIRURO_WV_NET_ERR",
                        "$origin:$code:${error?.description?.toString()?.take(60)}"
                    )
                    catalogPending.remove(requestId)?.complete(null)
                }
            }

            override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                val scheme = request?.url?.scheme?.lowercase()
                return scheme != "http" && scheme != "https"
            }
        }

        // Kick off polling in case Cloudflare auto-solves in-place without a second onPageFinished.
        main.postDelayed(pollRunnable, 1_200L)
        return wv to cancelPoll
    }

    private fun isCloudflareTitle(title: String): Boolean =
        title.contains("Just a moment", ignoreCase = true) ||
            title.contains("Attention Required", ignoreCase = true) ||
            title.contains("Checking your browser", ignoreCase = true) ||
            title.contains("Security Check", ignoreCase = true)

    private class CatalogBridge(
        private val requestId: String,
        private val fallbackOrigin: String,
        private val userAgent: String,
        private val discoveredSubs: MutableList<MiruroEmbedSubtitle>,
        private val onErr: (String) -> Unit
    ) {
        private fun saveCfIfPresent(effectiveOrigin: String) {
            val cookies = runCatching { CookieManager.getInstance().getCookie(effectiveOrigin) }.getOrNull().orEmpty()
            if (cookies.contains(CloudflareClearanceStore.CLEARANCE_COOKIE)) {
                val host = runCatching { URI(effectiveOrigin).host.orEmpty() }.getOrDefault("")
                if (host.isNotBlank()) {
                    CloudflareClearanceStore.save(host, CloudflareClearance(cookies, userAgent))
                }
                runCatching { CookieManager.getInstance().flush() }
            }
        }

        @JavascriptInterface
        fun onResult(resolvedOrigin: String, configB64: String, playB64: String) {
            val effectiveOrigin = resolvedOrigin.trim().ifBlank { fallbackOrigin }
            saveCfIfPresent(effectiveOrigin)
            val cfgBytes = configB64.takeIf { it.isNotBlank() }?.let { runCatching { Base64Compat.decode(it) }.getOrNull() }
            val playBytes = playB64.takeIf { it.isNotBlank() }?.let { runCatching { Base64Compat.decode(it) }.getOrNull() }
            catalogPending.remove(requestId)?.complete(
                if (playBytes != null && playBytes.isNotEmpty()) {
                    MiruroWebViewCatalogPayload(
                        origin = effectiveOrigin,
                        configBytes = cfgBytes,
                        playBytes = playBytes
                    )
                } else {
                    null
                }
            )
        }

        @JavascriptInterface
        fun onWatchStream(url: String, playlistKey: String, customReferer: String) {
            val cleanUrl = url.trim()
            if (!looksLikePlayableStreamUrl(cleanUrl)) return
            val refToUse = customReferer.ifBlank { "$fallbackOrigin/" }
            val refOrigin = ProviderHttpHelper.originFrom(refToUse).ifBlank { fallbackOrigin }
            val hdrs = buildMap {
                if (refToUse.isNotBlank()) put("Referer", refToUse)
                if (refOrigin.isNotBlank()) put("Origin", refOrigin)
            }
            val kind = when {
                cleanUrl.contains(".mpd", true) && !cleanUrl.contains(".m3u8", true) -> "dash"
                cleanUrl.contains(".mp4", true) && !cleanUrl.contains(".m3u8", true) -> "mp4"
                else -> "hls"
            }
            saveCfIfPresent(fallbackOrigin)
            val subsSnapshot = synchronized(discoveredSubs) { discoveredSubs.distinctBy { it.url } }
            catalogPending.remove(requestId)?.complete(
                MiruroWebViewCatalogPayload(
                    origin = fallbackOrigin,
                    configBytes = null,
                    playBytes = null,
                    sniffedStream = MiruroEmbedStream(
                        streamUrl = cleanUrl,
                        kind = kind,
                        subtitles = subsSnapshot,
                        referer = refToUse,
                        headers = hdrs,
                        playlistKey = playlistKey.trim()
                    )
                )
            )
        }

        @JavascriptInterface
        fun recordSubtitle(subUrl: String) {
            val clean = subUrl.trim().replace(" ", "%20")
            if (!clean.startsWith("http", ignoreCase = true)) return
            if (clean.contains("sprite", true) || clean.contains("thumbnail", true)) return
            val fileLang = ProviderCryptoAndParsers.subtitleLanguageFromFilename(clean)
            val mapped = fileLang?.let { ProviderCryptoAndParsers.MIRURO_SUBTITLE_LANGUAGES[it] }
            discoveredSubs += MiruroEmbedSubtitle(
                label = mapped?.second ?: "English",
                language = mapped?.first ?: fileLang ?: "en",
                url = clean
            )
        }

        @JavascriptInterface
        fun decodeBytes(b64: String): String {
            if (b64.isBlank()) return ""
            val bytes = runCatching { Base64Compat.decode(b64) }.getOrNull() ?: return ""
            return runCatching { ProviderCryptoAndParsers.decodeMiruroCatalogBody(bytes) }.getOrDefault("")
        }

        @JavascriptInterface
        fun onError(reason: String) {
            val short = reason.take(64)
            onErr(short)
            AniLabDiagnosticLogger.logWatchingEpisode("MIRURO_WV_ERR", "$fallbackOrigin:$short")
            catalogPending.remove(requestId)?.complete(null)
        }
    }

    suspend fun sniffEmbedStream(
        embedUrl: String,
        referer: String,
        timeoutMs: Long = 6_500L
    ): MiruroEmbedStream? {
        val ctx = appContext() ?: return null
        if (!embedUrl.startsWith("http", ignoreCase = true)) return null
        return gate.withLock {
            val id = UUID.randomUUID().toString().replace("-", "")
            val deferred = CompletableDeferred<MiruroEmbedStream?>()
            embedPending[id] = deferred
            var webView: WebView? = null
            val main = Handler(Looper.getMainLooper())
            try {
                main.post {
                    runCatching {
                        val wv = createEmbedSniffWebView(ctx, id, embedUrl, referer)
                        webView = wv
                        val loadHeaders = if (referer.isNotBlank()) {
                            mapOf("Referer" to referer)
                        } else {
                            emptyMap()
                        }
                        wv.loadUrl(embedUrl, loadHeaders)
                    }.onFailure {
                        embedPending.remove(id)?.complete(null)
                    }
                }
                withTimeoutOrNull(timeoutMs) { deferred.await() }
            } finally {
                embedPending.remove(id)
                main.post {
                    runCatching {
                        webView?.stopLoading()
                        webView?.loadUrl("about:blank")
                        webView?.destroy()
                    }
                }
            }
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun createEmbedSniffWebView(
        ctx: Context,
        requestId: String,
        embedUrl: String,
        referer: String
    ): WebView {
        val wv = WebView(ctx)
        wv.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            mediaPlaybackRequiresUserGesture = false
            allowFileAccess = false
            allowContentAccess = false
            mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
            useWideViewPort = true
            loadWithOverviewMode = true
        }
        wv.webChromeClient = WebChromeClient()
        prepareViewport(wv)
        runCatching {
            CookieManager.getInstance().setAcceptCookie(true)
            CookieManager.getInstance().setAcceptThirdPartyCookies(wv, true)
        }
        val discoveredSubs = Collections.synchronizedList(mutableListOf<MiruroEmbedSubtitle>())
        val defaultOrigin = ProviderHttpHelper.originFrom(embedUrl)
        val defaultRef = if (defaultOrigin.isNotBlank()) "$defaultOrigin/" else referer

        fun maybeCompleteStream(candidateUrl: String, playlistKey: String, customReferer: String) {
            val cleanUrl = candidateUrl.trim()
            if (!looksLikePlayableStreamUrl(cleanUrl)) return
            val refToUse = customReferer.ifBlank { defaultRef }
            val refOrigin = ProviderHttpHelper.originFrom(refToUse).ifBlank { defaultOrigin }
            val hdrs = buildMap {
                if (refToUse.isNotBlank()) put("Referer", refToUse)
                if (refOrigin.isNotBlank()) put("Origin", refOrigin)
            }
            val kind = when {
                cleanUrl.contains(".mpd", true) && !cleanUrl.contains(".m3u8", true) -> "dash"
                cleanUrl.contains(".mp4", true) && !cleanUrl.contains(".m3u8", true) -> "mp4"
                else -> "hls"
            }
            val subsSnapshot = synchronized(discoveredSubs) { discoveredSubs.distinctBy { it.url } }
            embedPending.remove(requestId)?.complete(
                MiruroEmbedStream(
                    streamUrl = cleanUrl,
                    kind = kind,
                    subtitles = subsSnapshot,
                    referer = refToUse,
                    headers = hdrs,
                    playlistKey = playlistKey.trim()
                )
            )
        }

        fun recordSubtitle(subUrl: String) {
            val clean = subUrl.trim().replace(" ", "%20")
            if (!clean.startsWith("http", ignoreCase = true)) return
            if (clean.contains("sprite", true) || clean.contains("thumbnail", true)) return
            val fileLang = ProviderCryptoAndParsers.subtitleLanguageFromFilename(clean)
            val mapped = fileLang?.let { ProviderCryptoAndParsers.MIRURO_SUBTITLE_LANGUAGES[it] }
            discoveredSubs += MiruroEmbedSubtitle(
                label = mapped?.second ?: "English",
                language = mapped?.first ?: fileLang ?: "en",
                url = clean
            )
        }

        wv.addJavascriptInterface(
            object {
                @JavascriptInterface
                fun onStream(url: String, playlistKey: String) {
                    maybeCompleteStream(url, playlistKey, defaultRef)
                }

                @JavascriptInterface
                fun onSubtitle(url: String) {
                    recordSubtitle(url)
                }
            },
            "AndroidMiruroEmbed"
        )

        wv.webViewClient = object : WebViewClient() {
            override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                view?.evaluateJavascript(EARLY_GUARD_AND_SNIFF_JS, null)
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                view?.evaluateJavascript(EARLY_GUARD_AND_SNIFF_JS, null)
            }

            override fun shouldInterceptRequest(
                view: WebView?,
                request: WebResourceRequest?
            ): WebResourceResponse? {
                val reqUrl = request?.url?.toString().orEmpty()
                if (reqUrl.isNotBlank()) {
                    if (looksLikeSubtitleUrl(reqUrl)) {
                        recordSubtitle(reqUrl)
                    } else if (looksLikePlayableStreamUrl(reqUrl)) {
                        val reqRef = request?.requestHeaders?.entries
                            ?.firstOrNull { it.key.equals("Referer", ignoreCase = true) }
                            ?.value
                            .orEmpty()
                        maybeCompleteStream(reqUrl, "", reqRef.ifBlank { defaultRef })
                    }
                }
                return super.shouldInterceptRequest(view, request)
            }

            override fun onReceivedError(
                view: WebView?,
                request: WebResourceRequest?,
                error: WebResourceError?
            ) {
                if (request?.isForMainFrame == true) {
                    embedPending.remove(requestId)?.complete(null)
                }
            }

            override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                val scheme = request?.url?.scheme?.lowercase()
                return scheme != "http" && scheme != "https"
            }
        }
        return wv
    }

    private fun looksLikePlayableStreamUrl(url: String): Boolean {
        if (!url.startsWith("http://", true) && !url.startsWith("https://", true)) return false
        val lower = url.lowercase()
        if (lower.contains("novideo.mp4") ||
            lower.contains("favicon") ||
            lower.contains(".js") ||
            lower.contains(".css") ||
            lower.contains("blank.mp4") ||
            lower.contains("ads.") ||
            lower.contains("doubleclick")
        ) {
            return false
        }
        val path = runCatching { Uri.parse(url).path.orEmpty().lowercase() }.getOrDefault(lower)
        return path.endsWith(".m3u8") ||
            lower.contains(".m3u8?") ||
            lower.contains("/m3u8-proxy") ||
            lower.contains("playlist.m3u8") ||
            lower.contains("master.m3u8") ||
            path.endsWith(".mpd") ||
            path.endsWith(".mp4") ||
            lower.contains("mime=video/mp4")
    }

    private fun looksLikeSubtitleUrl(url: String): Boolean {
        val path = runCatching { Uri.parse(url).path.orEmpty().lowercase() }.getOrDefault(url.lowercase())
        return path.endsWith(".vtt") || path.endsWith(".srt") || path.endsWith(".ass")
    }

    private fun catalogFetchScript(
        requestId: String,
        origin: String,
        anilistId: Int,
        malId: Int,
        episodeNumber: Int
    ): String = """
        (async function() {
          if (window.__anilabMiruroFetching_$requestId) return;
          window.__anilabMiruroFetching_$requestId = true;
          function toB64(buf) {
            var bytes = new Uint8Array(buf);
            var bin = '';
            var chunk = 0x8000;
            for (var i = 0; i < bytes.length; i += chunk) {
              bin += String.fromCharCode.apply(null, bytes.subarray(i, i + chunk));
            }
            return btoa(bin);
          }
          function decodeBody(buf) {
            var bytes = new Uint8Array(buf);
            if (!bytes.length) return '';
            var head = String.fromCharCode.apply(null, bytes.subarray(0, Math.min(32, bytes.length))).trimStart();
            if (head.startsWith('{') || head.startsWith('[')) {
              return new TextDecoder().decode(bytes);
            }
            return AndroidMiruro.decodeBytes(toB64(buf)) || '';
          }
          try {
            var base = window.location.origin || '$origin';
            var fetchOpts = { credentials: 'include', headers: { 'Accept': 'application/json, application/octet-stream;q=0.9, */*;q=0.8' } };
            var lookupResp = null;
            if ($anilistId > 0) {
              lookupResp = await fetch(base + '/api/v1/anime?anilist_id_in=$anilistId&limit=100', fetchOpts);
              if (lookupResp.status === 404 || lookupResp.status === 400) {
                lookupResp = await fetch(base + '/api/v1/anime?anilist_id=$anilistId&limit=100', fetchOpts);
              }
            }
            if ((!lookupResp || !lookupResp.ok) && $malId > 0) {
              lookupResp = await fetch(base + '/api/v1/anime?mal_id_in=$malId&limit=100', fetchOpts);
            }
            if (!lookupResp || !lookupResp.ok) {
              AndroidMiruro.onError('lookup_http_' + (lookupResp ? lookupResp.status : 'none'));
              return;
            }
            var lookupBuf = await lookupResp.arrayBuffer();
            var lookupText = decodeBody(lookupBuf);
            var miruroId = '';
            if (lookupText) {
              var parsed = JSON.parse(lookupText);
              var arr = Array.isArray(parsed) ? parsed : (parsed.data || parsed.results || parsed.items || parsed.anime || []);
              if (arr && arr.length > 0) {
                var hit = ($anilistId > 0 ? arr.find(function(x) { return Number(x.anilist_id || x.anilistId) === $anilistId; }) : null)
                  || ($malId > 0 ? arr.find(function(x) { return Number(x.mal_id || x.malId) === $malId; }) : null)
                  || arr[0];
                miruroId = String((hit && (hit.id || hit._id || hit.slug)) || '');
              }
            }
            if (!miruroId) {
              AndroidMiruro.onError('miruro_id_empty');
              return;
            }
            var playResp = await fetch(base + '/api/v1/anime/' + encodeURIComponent(miruroId) + '/episodes/$episodeNumber/play', fetchOpts);
            if (!playResp.ok) {
              AndroidMiruro.onError('play_http_' + playResp.status);
              return;
            }
            var playBuf = await playResp.arrayBuffer();
            var cfgB64 = '';
            try {
              var cfgResp = await fetch(base + '/api/v1/config', fetchOpts);
              if (cfgResp.ok) {
                cfgB64 = toB64(await cfgResp.arrayBuffer());
              }
            } catch (e) {}
            AndroidMiruro.onResult(base, cfgB64, toB64(playBuf));
          } catch (err) {
            AndroidMiruro.onError(String(err && err.message || err));
          }
        })();
    """.trimIndent()

    private val WATCH_PAGE_SNIFF_JS = """
        (function() {
          if (window.__anilabMiruroWatchSniffed) return;
          window.__anilabMiruroWatchSniffed = true;
          function toB64(buf) {
            var bytes = new Uint8Array(buf);
            var bin = '';
            var chunk = 0x8000;
            for (var i = 0; i < bytes.length; i += chunk) {
              bin += String.fromCharCode.apply(null, bytes.subarray(i, i + chunk));
            }
            return btoa(bin);
          }
          function reportUrl(u, ref) {
            try {
              var raw = String(u || '');
              if (!raw) return;
              var s = raw;
              try { s = new URL(raw, window.location.href).href; } catch (e) {}
              if (s.indexOf('.vtt') >= 0 || s.indexOf('.srt') >= 0 || s.indexOf('.ass') >= 0) {
                AndroidMiruro.recordSubtitle(s);
              } else if (s.indexOf('.m3u8') >= 0 || s.indexOf('.mpd') >= 0 || s.indexOf('m3u8-proxy') >= 0 || s.indexOf('.mp4') >= 0) {
                AndroidMiruro.onWatchStream(s, String(window.__pk || ''), String(ref || window.location.origin || ''));
              }
            } catch (e) {}
          }
          function scanTextForStreams(text) {
            try {
              if (!text || text.length > 200000) return;
              if (text.indexOf('.m3u8') < 0 && text.indexOf('m3u8-proxy') < 0 && text.indexOf('.mpd') < 0) return;
              var matches = text.match(/https?:\/\/[^"'\s\\]+(?:\.m3u8|m3u8-proxy|\.mpd)[^"'\s\\]*/gi);
              if (matches) {
                for (var i = 0; i < matches.length; i++) {
                  reportUrl(matches[i].replace(/\\\//g, '/'));
                }
              }
              var subs = text.match(/https?:\/\/[^"'\s\\]+\.(?:vtt|srt|ass)(?:\?[^"'\s\\]*)?/gi);
              if (subs) {
                for (var j = 0; j < subs.length; j++) {
                  reportUrl(subs[j].replace(/\\\//g, '/'));
                }
              }
            } catch (e) {}
          }
          try {
            var origParse = JSON.parse;
            JSON.parse = function(text) {
              if (typeof text === 'string') scanTextForStreams(text);
              return origParse.apply(this, arguments);
            };
          } catch (e) {}
          function quiet(v) {
            try { v.muted = true; v.defaultMuted = true; v.autoplay = false; if (!v.paused) v.pause(); } catch (e) {}
          }
          try {
            var media = HTMLMediaElement.prototype;
            media.play = function() { quiet(this); reportUrl(this.currentSrc || this.src); return Promise.resolve(); };
          } catch (e) {}
          try {
            var origFetch = window.fetch;
            if (origFetch) {
              window.fetch = function(input) {
                var reqUrl = typeof input === 'string' ? input : (input && input.url) || '';
                reportUrl(reqUrl);
                return origFetch.apply(this, arguments).then(function(r) {
                  try {
                    var finalUrl = (r && r.url) || reqUrl;
                    reportUrl(finalUrl);
                    if (r && r.ok && finalUrl.indexOf('/api/v1/anime/') >= 0 && finalUrl.indexOf('/play') >= 0) {
                      r.clone().arrayBuffer().then(function(buf) {
                        if (buf && buf.byteLength > 0) {
                          AndroidMiruro.onResult(window.location.origin || '', '', toB64(buf));
                        }
                      }).catch(function(){});
                    }
                  } catch (e) {}
                  return r;
                });
              };
            }
          } catch (e) {}
          try {
            var origOpen = XMLHttpRequest.prototype.open;
            if (origOpen) {
              XMLHttpRequest.prototype.open = function(m, url) {
                reportUrl(url);
                return origOpen.apply(this, arguments);
              };
            }
          } catch (e) {}
          setInterval(function() {
            try {
              if (window.Hls && window.Hls.prototype && !window.Hls.prototype.__anilabHooked) {
                window.Hls.prototype.__anilabHooked = true;
                var origLoad = window.Hls.prototype.loadSource;
                window.Hls.prototype.loadSource = function(src) {
                  reportUrl(src);
                  return origLoad.apply(this, arguments);
                };
              }
              var vids = document.querySelectorAll('video, video source');
              for (var i = 0; i < vids.length; i++) {
                if (vids[i].tagName === 'VIDEO') quiet(vids[i]);
                reportUrl(vids[i].currentSrc || vids[i].src);
              }
              var iframes = document.querySelectorAll('iframe');
              for (var j = 0; j < iframes.length; j++) {
                var src = iframes[j].src || '';
                if (src.indexOf('.m3u8') >= 0 || src.indexOf('m3u8-proxy') >= 0) reportUrl(src);
              }
            } catch (e) {}
          }, 180);
        })();
    """.trimIndent()

    private val EARLY_GUARD_AND_SNIFF_JS = """
        (function() {
          if (window.__anilabMiruroSniffed) return;
          window.__anilabMiruroSniffed = true;
          function report(u) {
            try {
              var raw = String(u || '');
              if (!raw) return;
              var s = raw;
              try { s = new URL(raw, window.location.href).href; } catch (e) {}
              if (s.indexOf('.vtt') >= 0 || s.indexOf('.srt') >= 0 || s.indexOf('.ass') >= 0) {
                AndroidMiruroEmbed.onSubtitle(s);
              } else if (s.indexOf('.m3u8') >= 0 || s.indexOf('.mpd') >= 0 || s.indexOf('m3u8-proxy') >= 0 || s.indexOf('.mp4') >= 0) {
                AndroidMiruroEmbed.onStream(s, String(window.__pk || ''));
              }
            } catch (e) {}
          }
          function quiet(v) {
            try { v.muted = true; v.defaultMuted = true; v.autoplay = false; if (!v.paused) v.pause(); } catch (e) {}
          }
          try {
            var media = HTMLMediaElement.prototype;
            media.play = function() { quiet(this); report(this.currentSrc || this.src); return Promise.resolve(); };
          } catch (e) {}
          try {
            var origFetch = window.fetch;
            if (origFetch) {
              window.fetch = function(input) {
                report(typeof input === 'string' ? input : input && input.url);
                return origFetch.apply(this, arguments).then(function(r) {
                  report(r && r.url);
                  return r;
                });
              };
            }
          } catch (e) {}
          try {
            var origOpen = XMLHttpRequest.prototype.open;
            if (origOpen) {
              XMLHttpRequest.prototype.open = function(m, url) {
                report(url);
                return origOpen.apply(this, arguments);
              };
            }
          } catch (e) {}
          setInterval(function() {
            try {
              if (window.Hls && window.Hls.prototype && !window.Hls.prototype.__anilabHooked) {
                window.Hls.prototype.__anilabHooked = true;
                var origLoad = window.Hls.prototype.loadSource;
                window.Hls.prototype.loadSource = function(src) {
                  report(src);
                  return origLoad.apply(this, arguments);
                };
              }
              var vids = document.querySelectorAll('video, video source');
              for (var i = 0; i < vids.length; i++) {
                if (vids[i].tagName === 'VIDEO') quiet(vids[i]);
                report(vids[i].currentSrc || vids[i].src);
              }
            } catch (e) {}
          }, 150);
        })();
    """.trimIndent()
}
