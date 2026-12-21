package com.example.data.remote.network

import android.content.Context
import android.content.SharedPreferences
import android.webkit.CookieManager
import android.webkit.WebSettings
import com.example.util.AniLabDiagnosticLogger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.Interceptor
import okhttp3.Request
import okhttp3.Response
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap

data class CloudflareClearance(
    val cookie: String,
    val userAgent: String,
    val savedAtMs: Long = System.currentTimeMillis()
)

object CloudflareClearanceStore {
    private const val PREFS_NAME = "anilab_cf_clearance"
    private const val MAX_AGE_MS = 12 * 60 * 60_000L
    const val CLEARANCE_COOKIE = "cf_clearance"

    private val memory = ConcurrentHashMap<String, CloudflareClearance>()
    @Volatile
    private var prefs: SharedPreferences? = null
    @Volatile
    private var appContext: Context? = null
    @Volatile
    private var defaultUserAgent: String? = null

    fun attach(context: Context) {
        val app = context.applicationContext
        appContext = app
        if (prefs == null) {
            prefs = app.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        }
    }

    fun init(context: Context, scope: CoroutineScope) {
        attach(context)
        val app = context.applicationContext
        scope.launch(Dispatchers.IO) {
            defaultUserAgent = runCatching { WebSettings.getDefaultUserAgent(app) }.getOrNull()
        }
    }

    fun clearance(host: String): CloudflareClearance? {
        val key = host.lowercase()
        val now = System.currentTimeMillis()
        memory[key]?.let { c ->
            if (c.savedAtMs > 0L && now - c.savedAtMs < MAX_AGE_MS) return c
            memory.remove(key)
        }
        val raw = prefs?.getString(key, null) ?: return null
        val parsed = runCatching {
            val obj = JSONObject(raw)
            CloudflareClearance(
                cookie = obj.optString("cookie"),
                userAgent = obj.optString("userAgent"),
                savedAtMs = obj.optLong("savedAtMs", 0L)
            )
        }.getOrNull()
        if (parsed == null || parsed.cookie.isBlank() || parsed.savedAtMs <= 0L || now - parsed.savedAtMs >= MAX_AGE_MS) {
            prefs?.edit()?.remove(key)?.apply()
            return null
        }
        memory[key] = parsed
        return parsed
    }

    fun save(host: String, clearance: CloudflareClearance) {
        val key = host.lowercase()
        memory[key] = clearance
        val payload = JSONObject().apply {
            put("cookie", clearance.cookie)
            put("userAgent", clearance.userAgent)
            put("savedAtMs", clearance.savedAtMs)
        }.toString()
        prefs?.edit()?.putString(key, payload)?.apply()
        AniLabDiagnosticLogger.logWatchingEpisode("CF_CLEARANCE_SAVED", "host=$key")
    }

    fun forget(host: String) {
        val key = host.lowercase()
        memory.remove(key)
        prefs?.edit()?.remove(key)?.apply()
        AniLabDiagnosticLogger.logWatchingEpisode("CF_CLEARANCE_DROPPED", "host=$key")
    }

    fun harvest(url: String, host: String): CloudflareClearance? {
        val cookies = runCatching { CookieManager.getInstance().getCookie(url) }.getOrNull()
        if (cookies.isNullOrBlank() || !cookies.contains(CLEARANCE_COOKIE)) {
            return null
        }
        val agent = defaultUserAgent
            ?: appContext?.let { ctx -> runCatching { WebSettings.getDefaultUserAgent(ctx) }.getOrNull() }
                ?.also { defaultUserAgent = it }
            ?: return null
        return CloudflareClearance(
            cookie = cookies,
            userAgent = agent,
            savedAtMs = System.currentTimeMillis()
        ).also { save(host, it) }
    }

    fun resetForTest() {
        memory.clear()
        prefs?.edit()?.clear()?.apply()
    }
}

object CloudflareChallengeCoordinator {
    data class Challenge(val id: Long, val host: String, val url: String)

    private val _challenge = MutableStateFlow<Challenge?>(null)
    val challenge: StateFlow<Challenge?> = _challenge.asStateFlow()

    private val inFlight = ConcurrentHashMap<String, CompletableDeferred<CloudflareClearance?>>()
    private var nextId = 0L

    @Volatile
    private var pending: Pair<Challenge, CompletableDeferred<CloudflareClearance?>>? = null

    fun begin(host: String, url: String): CompletableDeferred<CloudflareClearance?> {
        val key = host.lowercase()
        inFlight[key]?.let { return it }
        val result = CompletableDeferred<CloudflareClearance?>()
        synchronized(this) {
            if (pending != null) return CompletableDeferred(null)
            inFlight.putIfAbsent(key, result)?.let { return it }
            val ch = Challenge(++nextId, key, url)
            pending = ch to result
            _challenge.value = ch
        }
        AniLabDiagnosticLogger.logWatchingEpisode("CF_CHALLENGE_SHOWN", "host=$key")
        return result
    }

    private fun finish(id: Long, outcome: CloudflareClearance?) {
        val current = synchronized(this) { pending } ?: return
        if (current.first.id != id) return
        synchronized(this) {
            if (pending?.first?.id == id) {
                pending = null
                _challenge.value = null
            }
        }
        inFlight.remove(current.first.host, current.second)
        current.second.complete(outcome)
    }

    fun submit(id: Long, clearance: CloudflareClearance) {
        val host = synchronized(this) { pending }?.takeIf { it.first.id == id }?.first?.host ?: return
        AniLabDiagnosticLogger.logWatchingEpisode("CF_CHALLENGE_SOLVED", "host=$host")
        finish(id, clearance)
    }

    fun cancel(id: Long) {
        val host = synchronized(this) { pending }?.takeIf { it.first.id == id }?.first?.host ?: return
        AniLabDiagnosticLogger.logWatchingEpisode("CF_CHALLENGE_CANCELLED", "host=$host")
        finish(id, null)
    }

    fun expire(host: String, expected: CompletableDeferred<CloudflareClearance?>) {
        val key = host.lowercase()
        val active = synchronized(this) {
            val current = pending
            if (current != null && current.first.host == key && current.second === expected) {
                pending = null
                _challenge.value = null
                current
            } else {
                null
            }
        }
        inFlight.remove(key, expected)
        if (!expected.isCompleted) {
            expected.complete(null)
        }
        if (active != null) {
            AniLabDiagnosticLogger.logWatchingEpisode("CF_CHALLENGE_EXPIRED", "host=$key")
        }
    }

    fun resetForTest() {
        synchronized(this) {
            pending?.second?.complete(null)
            pending = null
            _challenge.value = null
        }
        inFlight.values.forEach { it.complete(null) }
        inFlight.clear()
    }
}

/**
 * Replays stored `cf_clearance` cookies per host and invokes the WebView Cloudflare solver when challenged.
 */
class CloudflareInterceptor : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val rawRequest = chain.request()
        val suppressPrompt = rawRequest.header(NO_CF_PROMPT_HEADER) == "1"
        val request = if (suppressPrompt) {
            rawRequest.newBuilder().removeHeader(NO_CF_PROMPT_HEADER).build()
        } else {
            rawRequest
        }
        val host = request.url.host
        val stored = CloudflareClearanceStore.clearance(host)
        val first = chain.proceed(if (stored != null) request.withClearance(stored) else request)
        if (!isCloudflareChallenge(first)) return first

        if (stored != null) {
            CloudflareClearanceStore.forget(host)
        }
        if (suppressPrompt) {
            return first
        }

        val pending = CloudflareChallengeCoordinator.begin(host, request.url.toString())
        val earned = runBlocking {
            withTimeoutOrNull(SOLVE_WAIT_MS) { pending.await() }
        }
        if (earned == null) {
            val stillOpen = !pending.isCompleted
            CloudflareChallengeCoordinator.expire(host, pending)
            AniLabDiagnosticLogger.logWatchingEpisode(
                "CF_CHALLENGE_UNRESOLVED",
                "host=$host code=${first.code} stillOpen=$stillOpen"
            )
            return first
        }
        first.close()
        return chain.proceed(request.withClearance(earned))
    }

    private fun Request.withClearance(clearance: CloudflareClearance): Request {
        val existing = header("Cookie")?.takeIf { it.isNotBlank() }
        val merged = if (existing == null) clearance.cookie else "$existing; ${clearance.cookie}"
        return newBuilder()
            .header("Cookie", merged)
            .apply {
                if (clearance.userAgent.isNotBlank()) {
                    header("User-Agent", clearance.userAgent)
                }
            }
            .build()
    }

    private fun isCloudflareChallenge(response: Response): Boolean {
        if (response.code !in CHALLENGE_CODES) return false
        val server = response.header("Server").orEmpty().lowercase()
        if (CLOUDFLARE_SERVERS.none { server.contains(it) }) return false
        if (!response.header("cf-mitigated").isNullOrBlank()) return true
        val body = runCatching { response.peekBody(CHALLENGE_PEEK_BYTES).string() }.getOrNull().orEmpty()
        return CHALLENGE_MARKERS.any { body.contains(it, ignoreCase = true) }
    }

    companion object {
        const val NO_CF_PROMPT_HEADER = "X-AniLab-No-Cf-Prompt"
        const val SOLVE_WAIT_MS = 35_000L
        private const val CHALLENGE_PEEK_BYTES = 64L * 1024L
        private val CHALLENGE_CODES = setOf(403, 503)
        private val CLOUDFLARE_SERVERS = listOf("cloudflare", "cloudflare-nginx")
        private val CHALLENGE_MARKERS = listOf(
            "challenge-platform",
            "cf_chl_opt",
            "cf-challenge",
            "Just a moment",
            "__cf_chl"
        )
    }
}
