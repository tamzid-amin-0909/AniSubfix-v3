package com.example.data.remote.providers

import android.annotation.SuppressLint
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.webkit.JavascriptInterface
import android.webkit.WebView
import android.webkit.WebViewClient
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.lang.ref.WeakReference
import java.net.URI
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlin.coroutines.resumeWithException

data class BabaStreamSource(val url: String, val type: String, val origin: String)

internal data class BabaStreamConfig(val sid: String, val pk: String, val capBase: String?)
internal data class BabaStreamRoutes(val resolve: String?, val verify: String?)
internal data class BabaStreamCrypto(val ivLength: Int, val tagBits: Int)

internal fun parseBabaStreamConfig(html: String): BabaStreamConfig? =
    Regex("""\b(?:var|let|const)\s+\w+\s*=\s*(\{[^;]+\})\s*;""")
        .findAll(html)
        .firstNotNullOfOrNull { match ->
            val root = runCatching { JSONObject(match.groupValues[1]) }.getOrNull() ?: return@firstNotNullOfOrNull null
            val sid = root.optString("sid").trim()
            val pk = root.optString("pk").trim()
            if (sid.isBlank() || pk.isBlank()) return@firstNotNullOfOrNull null
            val cap = root.optString("cap").trim().ifBlank { null }
            BabaStreamConfig(sid, pk, cap)
        }

internal fun parseBabaStreamRoutes(html: String): BabaStreamRoutes {
    val routes = Regex("""fetch\(\s*["']([^"']+)["']""").findAll(html).map { it.groupValues[1] }.toList()
    return BabaStreamRoutes(
        resolve = routes.firstOrNull { it.contains("resolve", ignoreCase = true) },
        verify = routes.firstOrNull { it.contains("verify", ignoreCase = true) }
    )
}

internal fun parseBabaStreamCrypto(html: String): BabaStreamCrypto? {
    val algorithm = Regex("""name\s*:\s*["'](AES-[A-Z]+)["']""").find(html)?.groupValues?.get(1)
    if (!algorithm.equals("AES-GCM", ignoreCase = true)) return null
    val ivLength = Regex("""getRandomValues\(new Uint8Array\((\d+)\)\)""").find(html)
        ?.groupValues?.get(1)?.toIntOrNull()?.takeIf { it in 1..16 } ?: return null
    val tagBits = Regex("""tagLength\s*:\s*(\d+)""").find(html)?.groupValues?.get(1)?.toIntOrNull() ?: 128
    return BabaStreamCrypto(ivLength, tagBits)
}

internal fun babaStreamMediaType(url: String, responseType: String?): String = when {
    Regex("""\.m3u8(?:$|[?&])""", RegexOption.IGNORE_CASE).containsMatchIn(url) -> "hls"
    responseType.equals("embed", ignoreCase = true) -> "embed"
    else -> "mp4"
}

internal class BabaStreamTokenPool(
    private val client: OkHttpClient,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
    private val solvingAllowed: Boolean = true,
    private val budgetDigests: Long = DEFAULT_BUDGET_DIGESTS
) {
    private data class CachedToken(val value: String, val expiresAtMs: Long)

    private val gate = Mutex()
    private val shelf = ArrayDeque<CachedToken>()
    private val parallelism = Runtime.getRuntime().availableProcessors().coerceIn(1, 4)

    suspend fun take(capBase: String): String? {
        if (!solvingAllowed) return null
        val token = gate.withLock {
            dropExpired()
            shelf.removeFirstOrNull()?.value ?: solve(capBase)?.value
        }
        warm(capBase)
        return token
    }

    fun warm(capBase: String) {
        if (!solvingAllowed) return
        scope.launch {
            gate.withLock {
                dropExpired()
                while (shelf.size < POOL_TARGET) {
                    val token = solve(capBase) ?: return@withLock
                    shelf.addLast(token)
                }
            }
        }
    }

    private fun dropExpired() {
        val now = System.currentTimeMillis()
        shelf.removeAll { it.expiresAtMs - EXPIRY_MARGIN_MS <= now }
    }

    private suspend fun solve(capBase: String): CachedToken? = try {
        solveChallenge(capBase)
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }

    private suspend fun solveChallenge(capBase: String): CachedToken? {
        val challenge = postJson(join(capBase, "challenge"), "{}", capBase) ?: return null
        val token = challenge.optString("token").trim().ifBlank { null }
        val solutions = solutionsFor(challenge, token) ?: return null
        val redeemBody = JSONObject().apply {
            put("token", token.orEmpty())
            put("solutions", solutions)
        }.toString()
        val redeemed = postJson(join(capBase, "redeem"), redeemBody, capBase) ?: return null
        if (!redeemed.optBoolean("success", false)) return null
        val value = redeemed.optString("token").trim().ifBlank { return null }
        val expires = redeemed.optLong("expires", System.currentTimeMillis() + DEFAULT_TOKEN_LIFETIME_MS)
        return CachedToken(value, expires)
    }

    private suspend fun solutionsFor(challenge: JSONObject, token: String?): JSONArray? {
        val counted = challenge.optJSONObject("challenge")
        if (counted != null && token != null) {
            val count = counted.optInt("c", -1)
            val saltLength = counted.optInt("s", -1)
            val difficulty = counted.optInt("d", -1)
            if (count <= 0 || saltLength <= 0 || difficulty <= 0) return null
            if (CapProofOfWork.expectedDigests(count, difficulty) > budgetDigests) return null
            val nonces = solveAll(CapProofOfWork.capProofs(token, count, saltLength, difficulty))
            return JSONArray().apply { nonces.forEach { put(it) } }
        }
        val listed = challenge.optJSONArray("challenges") ?: return null
        val proofs = buildList {
            for (i in 0 until listed.length()) {
                val payload = listed.optJSONObject(i)?.optJSONObject("payload") ?: continue
                val salt = payload.optString("salt").ifBlank { continue }
                val target = payload.optString("target").ifBlank { continue }
                add(CapProofOfWork.CapProof(i, salt, target))
            }
        }
        if (proofs.size != listed.length() || proofs.isEmpty()) return null
        if (CapProofOfWork.expectedDigests(proofs.size, proofs.first().target.length) > budgetDigests) return null
        val nonces = solveAll(proofs)
        return JSONArray().apply {
            nonces.forEach { nonce -> put(JSONObject().apply { put("nonce", nonce) }) }
        }
    }

    private suspend fun solveAll(proofs: List<CapProofOfWork.CapProof>): List<Long> =
        withContext(Dispatchers.Default) {
            val lanes = proofs.groupBy { it.index % parallelism }.values
            val solved = coroutineScope {
                lanes.map { lane ->
                    async {
                        val digest = MessageDigest.getInstance("SHA-256")
                        lane.map { proof ->
                            ensureActive()
                            proof.index to CapProofOfWork.solveCapProof(proof, digest)
                        }
                    }
                }.awaitAll()
            }
            solved.flatten().sortedBy { it.first }.map { it.second }
        }

    private fun join(base: String, path: String): String =
        if (base.endsWith("/")) "$base$path" else "$base/$path"

    private suspend fun postJson(url: String, body: String, referer: String): JSONObject? {
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", CAP_USER_AGENT)
            .header("Accept", "application/json,*/*")
            .header("Referer", referer)
            .post(body.toRequestBody("application/json".toMediaType()))
            .build()
        val text = suspendCancellableCoroutine { cont ->
            val call = client.newCall(request)
            cont.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) = cont.resumeWithException(e)
                override fun onResponse(call: Call, response: Response) {
                    try {
                        val payload = response.use {
                            if (!it.isSuccessful) throw IOException("HTTP ${it.code} fetching $url")
                            it.body?.string().orEmpty()
                        }
                        cont.resumeWith(Result.success(payload))
                    } catch (e: Exception) {
                        cont.resumeWithException(e)
                    }
                }
            })
        }
        return runCatching { JSONObject(text) }.getOrNull()
    }

    private companion object {
        const val POOL_TARGET = 1
        const val EXPIRY_MARGIN_MS = 60_000L
        const val DEFAULT_TOKEN_LIFETIME_MS = 30 * 60 * 1000L
        const val DEFAULT_BUDGET_DIGESTS = 20_000_000L
        const val CAP_USER_AGENT =
            "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/137.0.0.0 Mobile Safari/537.36"
    }
}

internal class BabaStreamClient(
    private val client: OkHttpClient,
    private val tokens: BabaStreamTokenPool
) {
    suspend fun resolve(embedUrl: String, referer: String): BabaStreamSource? {
        val page = runCatching { get(embedUrl, referer) }.getOrElse { err ->
            if (err is CancellationException) throw err
            return null
        }
        val config = parseBabaStreamConfig(page) ?: return null
        val key = runCatching { Base64Compat.decode(config.pk) }.getOrNull()
            ?.takeIf { it.size == 16 || it.size == 24 || it.size == 32 } ?: return null
        val crypto = parseBabaStreamCrypto(page) ?: return null
        val routes = parseBabaStreamRoutes(page)
        val resolveRoute = routes.resolve ?: return null
        val origin = runCatching { URI(embedUrl).let { "${it.scheme}://${it.authority}" } }.getOrDefault("")

        suspend fun call(route: String, body: JSONObject): JSONObject? {
            val payload = JSONObject().apply {
                put("s", config.sid)
                put("d", encrypt(body.toString(), key, crypto))
            }
            val answer = runCatching {
                postJson("$origin$route", payload.toString(), embedUrl)
            }.getOrElse { err ->
                if (err is CancellationException) throw err
                return null
            }
            val sealed = answer.optString("d").ifBlank { return null }
            val plain = runCatching { decrypt(sealed, key, crypto) }.getOrNull() ?: return null
            return runCatching { JSONObject(plain) }.getOrNull()
        }

        fun stamp() = JSONObject().apply { put("ts", System.currentTimeMillis()) }

        var resolved = call(resolveRoute, stamp())
        if (resolved.needsVerification() && routes.verify != null && config.capBase != null) {
            val token = tokens.take(config.capBase) ?: return null
            val verified = call(
                routes.verify,
                JSONObject().apply {
                    put("ts", System.currentTimeMillis())
                    put("token", token)
                    put("mode", "invisible")
                }
            )
            if (verified?.optString("t") != "ok") return null
            resolved = call(resolveRoute, stamp())
        }
        val url = resolved?.optString("u")?.trim()?.takeIf { it.isNotBlank() } ?: return null
        val type = resolved.optString("t").trim().ifBlank { null }
        return BabaStreamSource(url, babaStreamMediaType(url, type), origin)
    }

    private fun JSONObject?.needsVerification(): Boolean {
        if (this == null) return true
        if (optString("t") != "error") return false
        return optString("m").contains("verify", ignoreCase = true)
    }

    private fun encrypt(plain: String, key: ByteArray, crypto: BabaStreamCrypto): String {
        val iv = ByteArray(crypto.ivLength).also { SecureRandom().nextBytes(it) }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(crypto.tagBits, iv))
        return Base64Compat.encode(iv + cipher.doFinal(plain.toByteArray(Charsets.UTF_8)))
    }

    private fun decrypt(sealed: String, key: ByteArray, crypto: BabaStreamCrypto): String {
        val raw = Base64Compat.decode(sealed)
        require(raw.size > crypto.ivLength + crypto.tagBits / 8) { "BabaStream payload is too short" }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(
            Cipher.DECRYPT_MODE,
            SecretKeySpec(key, "AES"),
            GCMParameterSpec(crypto.tagBits, raw, 0, crypto.ivLength)
        )
        return String(cipher.doFinal(raw, crypto.ivLength, raw.size - crypto.ivLength), Charsets.UTF_8)
    }

    private suspend fun get(url: String, referer: String): String = execute(
        Request.Builder().url(url)
            .header("User-Agent", BABASTREAM_USER_AGENT)
            .header("Accept", "text/html,*/*")
            .header("Referer", referer)
            .get()
            .build()
    )

    private suspend fun postJson(url: String, body: String, referer: String): JSONObject {
        val origin = ProviderHttpHelper.originFrom(referer)
        val text = execute(
            Request.Builder().url(url)
                .header("User-Agent", BABASTREAM_USER_AGENT)
                .header("Accept", "application/json,*/*")
                .header("Referer", referer)
                .apply {
                    if (origin.isNotBlank()) header("Origin", origin)
                }
                .post(body.toRequestBody("application/json".toMediaType()))
                .build()
        )
        return JSONObject(text)
    }

    private suspend fun execute(request: Request): String = suspendCancellableCoroutine { cont ->
        val call = client.newCall(request)
        cont.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) = cont.resumeWithException(e)
            override fun onResponse(call: Call, response: Response) {
                try {
                    val body = response.use {
                        if (!it.isSuccessful) throw IOException("HTTP ${it.code} fetching ${request.url}")
                        it.body?.string().orEmpty()
                    }
                    cont.resumeWith(Result.success(body))
                } catch (e: Exception) {
                    cont.resumeWithException(e)
                }
            }
        })
    }

    private companion object {
        const val BABASTREAM_USER_AGENT =
            "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/137.0.0.0 Mobile Safari/537.36"
    }
}

data class FlixcloudResolvedStream(val url: String, val playlistKey: String?)

/**
 * Headless WebView resolver for ReAnime/Flixcloud embeds (`window.__pk` + intercepted `.m3u8`).
 * Safely returns null if no Android Context has been attached (e.g., JVM unit tests).
 */
object FlixcloudResolver {
    @Volatile
    private var appContextRef: WeakReference<Context>? = null
    private val gate = Mutex()
    private val pending = ConcurrentHashMap<String, CompletableDeferred<FlixcloudResolvedStream?>>()

    fun attachContext(context: Context?) {
        if (context != null) {
            appContextRef = WeakReference(context.applicationContext)
        }
    }

    internal fun getAppContext(): Context? = appContextRef?.get()

    suspend fun resolve(embedUrl: String, referer: String, timeoutMs: Long = 8_500L): FlixcloudResolvedStream? {
        val ctx = appContextRef?.get() ?: return null
        return gate.withLock {
            val id = UUID.randomUUID().toString().replace("-", "")
            val deferred = CompletableDeferred<FlixcloudResolvedStream?>()
            pending[id] = deferred
            var webView: WebView? = null
            val main = Handler(Looper.getMainLooper())
            try {
                main.post {
                    runCatching {
                        val wv = createWebView(ctx, id)
                        webView = wv
                        wv.loadUrl(captureUrl(embedUrl), mapOf("Referer" to referer))
                    }.onFailure {
                        pending.remove(id)?.complete(null)
                    }
                }
                withTimeoutOrNull(timeoutMs) { deferred.await() }
            } finally {
                pending.remove(id)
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
    private fun createWebView(ctx: Context, requestId: String): WebView {
        val wv = WebView(ctx)
        wv.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            mediaPlaybackRequiresUserGesture = true
        }
        wv.addJavascriptInterface(Bridge(), "AndroidFlixcloud")
        wv.webViewClient = object : WebViewClient() {
            override fun onPageStarted(view: WebView?, url: String?, favicon: android.graphics.Bitmap?) {
                view?.evaluateJavascript(EARLY_GUARD_JS, null)
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                view?.evaluateJavascript(EARLY_GUARD_JS, null)
                view?.evaluateJavascript(captureScript(requestId), null)
            }
        }
        return wv
    }

    private class Bridge {
        @JavascriptInterface
        fun onResolved(id: String, url: String, playlistKey: String) {
            if (url.contains(".m3u8", ignoreCase = true)) {
                pending.remove(id)?.complete(
                    FlixcloudResolvedStream(url = url, playlistKey = playlistKey.trim().ifBlank { null })
                )
            }
        }
    }

    private fun captureUrl(embedUrl: String): String {
        val sep = if ('?' in embedUrl) "&" else "?"
        val params = buildList {
            if (!embedUrl.contains("autoPlay=")) add("autoPlay=true")
            if (!embedUrl.contains("skI=")) add("skI=false")
            if (!embedUrl.contains("skO=")) add("skO=false")
            if (!embedUrl.contains("kuudere_ts=")) add("kuudere_ts=${System.currentTimeMillis()}")
        }
        return if (params.isEmpty()) embedUrl else "$embedUrl$sep${params.joinToString("&")}"
    }

    private fun captureScript(id: String): String = """
        (function() {
          if (window.__aniliFlixHooked) return;
          window.__aniliFlixHooked = true;
          function report(value) {
            try {
              var url = String(value || '');
              if (url.indexOf('.m3u8') >= 0) {
                AndroidFlixcloud.onResolved('$id', url, String(window.__pk || ''));
              }
            } catch (e) {}
          }
          function quietVideos() {
            try {
              var videos = document.querySelectorAll('video');
              for (var i = 0; i < videos.length; i++) {
                videos[i].muted = true;
                videos[i].autoplay = false;
                if (!videos[i].paused) videos[i].pause();
              }
            } catch (e) {}
          }
          function hookHls() {
            try {
              if (window.Hls && window.Hls.prototype && !window.Hls.prototype.__aniliFlixHooked) {
                var original = window.Hls.prototype.loadSource;
                window.Hls.prototype.__aniliFlixHooked = true;
                window.Hls.prototype.loadSource = function(source) {
                  report(source);
                  return original.apply(this, arguments);
                };
              }
            } catch (e) {}
          }
          try {
            var originalFetch = window.fetch;
            if (originalFetch && !originalFetch.__aniliFlixHooked) {
              var wrappedFetch = function(input) {
                report(typeof input === 'string' ? input : input && input.url);
                return originalFetch.apply(this, arguments).then(function(response) {
                  report(response && response.url);
                  return response;
                });
              };
              wrappedFetch.__aniliFlixHooked = true;
              window.fetch = wrappedFetch;
            }
          } catch (e) {}
          try {
            var originalOpen = XMLHttpRequest.prototype.open;
            if (originalOpen && !originalOpen.__aniliFlixHooked) {
              XMLHttpRequest.prototype.open = function(method, url) {
                report(url);
                return originalOpen.apply(this, arguments);
              };
              XMLHttpRequest.prototype.open.__aniliFlixHooked = true;
            }
          } catch (e) {}
          hookHls();
          quietVideos();
          setInterval(function() { hookHls(); quietVideos(); }, 100);
        })();
    """.trimIndent()

    private val EARLY_GUARD_JS = """
        (function() {
          if (window.__aniliFlixEarlyGuard) return;
          window.__aniliFlixEarlyGuard = true;
          function quiet(v) {
            try { v.muted = true; v.defaultMuted = true; v.autoplay = false; if (!v.paused) v.pause(); } catch (e) {}
          }
          try {
            var media = HTMLMediaElement.prototype;
            if (!media.__aniliFlixPlayGuarded) {
              media.__aniliFlixPlayGuarded = true;
              media.play = function() { quiet(this); return Promise.resolve(); };
            }
          } catch (e) {}
        })();
    """.trimIndent()
}
