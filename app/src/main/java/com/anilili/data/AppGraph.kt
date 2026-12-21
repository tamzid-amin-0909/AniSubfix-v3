package com.anilili.data

import android.content.Context
import com.anilili.data.cache.AppCache
import com.anilili.data.remote.AniListClient
import com.anilili.data.remote.AnivexaClient
import com.anilili.data.remote.AppDns
import com.anilili.data.remote.CloudflareClearanceStore
import com.anilili.data.remote.CloudflareInterceptor
import com.anilili.data.remote.KonohaClient
import com.anilili.data.remote.LegacyTrustAnchors.withLegacyTrustAnchors
import com.anilili.data.remote.MiruroEmbedResolver
import com.anilili.data.remote.PipeClient
import com.anilili.data.remote.ProviderResponseLimitInterceptor
import com.anilili.data.settings.SettingsStore
import com.example.data.remote.anilist.AniListGraphQlClient
import java.util.concurrent.TimeUnit
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient

/**
 * Lean singleton dependency graph for the embedded Anilife/Anilili streaming resolvers.
 * Mirrors the exact initialization sequence from the release APK (`o/dj.java`).
 */
object AppGraph {
    private const val MAX_PROVIDER_RESPONSE_BYTES = 12_582_912L // 12 MiB

    const val isTv: Boolean = false

    @Volatile
    private var initialized = false

    @Volatile
    private var aniListDelegate: AniListGraphQlClient? = null

    val json: Json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
        explicitNulls = false
    }

    lateinit var httpClient: OkHttpClient
        private set

    lateinit var cache: AppCache
        private set

    lateinit var konoha: KonohaClient
        private set

    lateinit var aniList: AniListClient
        private set

    lateinit var pipe: PipeClient
        private set

    lateinit var anivexa: AnivexaClient
        private set

    val isReady: Boolean
        get() = initialized

    fun attachAniList(client: AniListGraphQlClient) {
        aniListDelegate = client
    }

    fun ensureInit(context: Context) {
        if (initialized) return
        synchronized(this) {
            if (initialized) return
            val appContext = context.applicationContext
            SettingsStore.init(appContext)
            runCatching { DubIndex.load(appContext) }
            runCatching { AppDns.attach(appContext) }
            runCatching {
                CloudflareClearanceStore.init(
                    appContext,
                    kotlinx.coroutines.CoroutineScope(
                        kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.IO,
                    ),
                )
            }
            val builder = OkHttpClient.Builder()
                .addInterceptor(com.anilili.data.remote.MegaPlayCdnHealthInterceptor())
                .withLegacyTrustAnchors()
                .dns(AppDns)
                .addInterceptor(AppDns.InterceptionRetry)
                .addInterceptor(CloudflareInterceptor())
                .addInterceptor(ProviderResponseLimitInterceptor(MAX_PROVIDER_RESPONSE_BYTES))
                .cache(okhttp3.Cache(java.io.File(appContext.cacheDir, "anilili_http"), 50L * 1024L * 1024L))
                .connectTimeout(20, TimeUnit.SECONDS)
                .readTimeout(30, TimeUnit.SECONDS)
                .writeTimeout(20, TimeUnit.SECONDS)
                .callTimeout(45, TimeUnit.SECONDS)
                .followRedirects(true)
                .followSslRedirects(true)
                .retryOnConnectionFailure(true)
            httpClient = builder.build()
            cache = AppCache(json)
            konoha = KonohaClient(appContext, httpClient, json, cache)
            aniList = AniListClient { aniListDelegate }
            pipe = PipeClient(json, MiruroEmbedResolver(httpClient, json))
            anivexa = AnivexaClient(
                context = appContext,
                client = httpClient,
                json = json,
                aniList = aniList,
                cache = cache,
                konoha = konoha,
            )
            initialized = true
        }
    }
}
