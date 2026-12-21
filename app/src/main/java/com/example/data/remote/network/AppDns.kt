package com.example.data.remote.network

import android.content.Context
import android.content.SharedPreferences
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import com.example.data.remote.network.LegacyTrustAnchors.withLegacyTrustAnchors
import com.example.util.AniLabDiagnosticLogger
import okhttp3.Cache
import okhttp3.Dns
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Response
import okhttp3.dnsoverhttps.DnsOverHttps
import java.io.File
import java.net.InetAddress
import java.net.UnknownHostException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLPeerUnverifiedException

enum class DohProvider(
    val storedValue: String,
    val label: String,
    val url: String?,
    val bootstrap: List<String>
) {
    AUTO("auto", "Automatic", null, emptyList()),
    NONE("none", "None", null, emptyList()),
    GOOGLE("google", "Google", "https://dns.google/dns-query", listOf("8.8.8.8", "8.8.4.4")),
    CLOUDFLARE("cloudflare", "Cloudflare", "https://cloudflare-dns.com/dns-query", listOf("1.1.1.1", "1.0.0.1")),
    CLOUDFLARE_SECURITY(
        "cloudflare_security",
        "Cloudflare Security",
        "https://security.cloudflare-dns.com/dns-query",
        listOf("1.1.1.2", "1.0.0.2")
    ),
    ADGUARD("adguard", "AdGuard", "https://dns.adguard-dns.com/dns-query", listOf("94.140.14.14", "94.140.15.15")),
    QUAD9("quad9", "Quad9", "https://dns.quad9.net/dns-query", listOf("9.9.9.9", "149.112.112.112")),
    DNS_SB("dns_sb", "DNS.SB", "https://doh.dns.sb/dns-query", listOf("185.222.222.222", "45.11.45.11")),
    CANADIAN_SHIELD(
        "canadian_shield",
        "Canadian Shield",
        "https://private.canadianshield.cira.ca/dns-query",
        listOf("149.112.121.10", "149.112.122.10")
    );

    companion object {
        fun fromStored(value: String?): DohProvider =
            if (value == null) AUTO else entries.firstOrNull { it.storedValue == value } ?: AUTO
    }
}

/**
 * ISP-blocking-aware DNS resolver: uses system DNS first on clean networks, then promotes
 * per-network to Cloudflare/Google DoH whenever the system resolver sinkholes, blocks, or serves
 * an interception cert. Ported from anilifecommunity/android-and-tv.
 */
object AppDns : Dns {

    private const val CACHE_BYTES = 2L * 1024L * 1024L
    private const val NXDOMAIN_SUFFIX = ": NXDOMAIN"
    private const val AUTO_PREFS = "anilab_dns_auto"
    private const val AUTO_KEY = "engaged_networks"
    private const val AUTO_ENGAGED_TTL_MS = 30L * 24L * 60L * 60L * 1000L

    private val lock = Any()
    @Volatile
    private var appContext: Context? = null
    @Volatile
    private var cacheDir: File? = null
    @Volatile
    private var prefs: SharedPreferences? = null
    @Volatile
    private var resolver: DnsOverHttps? = null
    @Volatile
    private var degraded = false
    @Volatile
    var provider: DohProvider = DohProvider.AUTO
        private set

    private val engagedNetworks = ConcurrentHashMap<String, Long>()
    private val lastLookupWasSystem = ConcurrentHashMap<String, Boolean>()

    private val autoResolvers: List<DnsOverHttps> by lazy {
        listOf(DohProvider.CLOUDFLARE, DohProvider.GOOGLE).map {
            build(it, it.url!!, "doh-auto-${it.storedValue}")
        }
    }

    fun attach(context: Context) {
        val ctx = context.applicationContext
        appContext = ctx
        cacheDir = File(ctx.cacheDir, "doh").apply { mkdirs() }
        val sp = ctx.getSharedPreferences(AUTO_PREFS, Context.MODE_PRIVATE)
        prefs = sp
        val now = System.currentTimeMillis()
        sp.getStringSet(AUTO_KEY, emptySet()).orEmpty().forEach { entry ->
            val parts = entry.split('@', limit = 2)
            if (parts.size == 2) {
                val since = parts[1].toLongOrNull()
                if (since != null && now - since < AUTO_ENGAGED_TTL_MS) {
                    engagedNetworks[parts[0]] = since
                }
            }
        }
    }

    val active: Boolean
        get() = resolver != null || (provider == DohProvider.AUTO && isEngagedOnCurrentNetwork())

    fun select(value: DohProvider) {
        if (value == provider) return
        val replaced = synchronized(lock) {
            if (value == provider) return
            val prev = resolver
            resolver = value.url?.let { build(value, it) }
            provider = value
            degraded = false
            prev
        }
        replaced?.let { old ->
            runCatching { old.client.cache?.close() }
            runCatching { old.client.connectionPool.evictAll() }
        }
    }

    private fun currentNetworkKey(): String {
        val ctx = appContext ?: return "default"
        return runCatching {
            val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                ?: return@runCatching "default"
            val net = cm.activeNetwork ?: return@runCatching "offline"
            val caps = cm.getNetworkCapabilities(net) ?: return@runCatching "net_${net}"
            when {
                caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "wifi"
                caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "cell"
                caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "eth"
                caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN) -> "vpn"
                else -> "net_other"
            }
        }.getOrDefault("default")
    }

    private fun isEngagedOnCurrentNetwork(): Boolean {
        val key = currentNetworkKey()
        val since = engagedNetworks[key] ?: return false
        if (System.currentTimeMillis() - since >= AUTO_ENGAGED_TTL_MS) {
            engagedNetworks.remove(key)
            return false
        }
        return true
    }

    private fun engageCurrentNetwork() {
        val key = currentNetworkKey()
        engagedNetworks[key] = System.currentTimeMillis()
        persistAuto()
    }

    private fun persistAuto() {
        val sp = prefs ?: return
        val encoded = engagedNetworks.entries.map { "${it.key}@${it.value}" }.toSet()
        sp.edit().putStringSet(AUTO_KEY, encoded).apply()
    }

    fun interceptionSuspected(hostname: String): Boolean {
        if (provider != DohProvider.AUTO) return false
        if (lastLookupWasSystem[hostname] != true) return false
        engageCurrentNetwork()
        return true
    }

    object InterceptionRetry : Interceptor {
        override fun intercept(chain: Interceptor.Chain): Response {
            val request = chain.request()
            return try {
                chain.proceed(request)
            } catch (e: SSLPeerUnverifiedException) {
                if (!interceptionSuspected(request.url.host)) throw e
                chain.proceed(request)
            }
        }
    }

    override fun lookup(hostname: String): List<InetAddress> {
        if (provider == DohProvider.AUTO) {
            return lookupAuto(hostname)
        }
        val doh = resolver ?: return Dns.SYSTEM.lookup(hostname)
        return try {
            doh.lookup(hostname).also {
                lastLookupWasSystem[hostname] = false
                if (degraded) degraded = false
            }
        } catch (error: UnknownHostException) {
            if (isNameDenied(error)) throw error
            degrade(hostname, error)
            lastLookupWasSystem[hostname] = true
            Dns.SYSTEM.lookup(hostname)
        } catch (error: Exception) {
            degrade(hostname, error)
            lastLookupWasSystem[hostname] = true
            Dns.SYSTEM.lookup(hostname)
        }
    }

    private fun lookupAuto(hostname: String): List<InetAddress> {
        if (isEngagedOnCurrentNetwork()) {
            lookupViaAutoDoh(hostname)?.let {
                lastLookupWasSystem[hostname] = false
                return it
            }
        }
        return try {
            val sys = Dns.SYSTEM.lookup(hostname)
            if (sys.isNotEmpty() && sys.all { it.isAnyLocalAddress || it.isLoopbackAddress }) {
                lookupViaAutoDoh(hostname)?.also {
                    engageCurrentNetwork()
                    lastLookupWasSystem[hostname] = false
                } ?: sys
            } else {
                lastLookupWasSystem[hostname] = true
                sys
            }
        } catch (sysErr: UnknownHostException) {
            val secure = lookupViaAutoDoh(hostname)
            if (secure != null) {
                engageCurrentNetwork()
                lastLookupWasSystem[hostname] = false
                secure
            } else {
                throw sysErr
            }
        }
    }

    private fun lookupViaAutoDoh(hostname: String): List<InetAddress>? {
        for (doh in autoResolvers) {
            val result = runCatching { doh.lookup(hostname) }.getOrNull()
            if (!result.isNullOrEmpty()) return result
        }
        return null
    }

    internal fun isNameDenied(error: UnknownHostException): Boolean =
        error.message?.endsWith(NXDOMAIN_SUFFIX) == true

    private fun build(value: DohProvider, url: String, cacheName: String? = null): DnsOverHttps =
        DnsOverHttps.Builder()
            .client(buildDohClient(cacheName))
            .url(url.toHttpUrl())
            .bootstrapDnsHosts(value.bootstrap.map(InetAddress::getByName))
            .build()

    private fun buildDohClient(cacheName: String?): OkHttpClient = OkHttpClient.Builder()
        .withLegacyTrustAnchors()
        .cache(
            cacheDir?.let { dir -> cacheName?.let { File(dir.parentFile, it) } ?: dir }
                ?.let { dir -> runCatching { Cache(dir, CACHE_BYTES) }.getOrNull() }
        )
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(5, TimeUnit.SECONDS)
        .callTimeout(10, TimeUnit.SECONDS)
        .build()

    private fun degrade(hostname: String, error: Throwable) {
        if (degraded) return
        degraded = true
        AniLabDiagnosticLogger.logWatchingEpisode(
            "APP_DNS",
            "${provider.storedValue} unreachable at $hostname (${error.message}); using system DNS"
        )
    }
}
