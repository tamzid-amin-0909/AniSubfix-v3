package com.example.data.testapi

import android.content.Context
import com.example.BuildConfig
import com.squareup.moshi.Moshi
import okhttp3.Cache
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.logging.HttpLoggingInterceptor
import retrofit2.Retrofit
import retrofit2.converter.moshi.MoshiConverterFactory
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.POST
import retrofit2.http.Path
import retrofit2.http.Query
import java.io.File
import java.util.concurrent.TimeUnit

interface AnifamTestApiService {

    @GET("app/home")
    suspend fun getHome(): AnifamHomeResponseDto

    @GET("app/anime/{id}")
    suspend fun getAnimeDetail(@Path("id") id: String): AnifamAnimeDto

    @GET("app/anime/{id}/episodes")
    suspend fun getAnimeEpisodes(
        @Path("id") id: String,
        @Query("page") page: Int? = null
    ): AnifamEpisodesResponseDto

    @POST("app/episodes/{episodeId}/play")
    suspend fun playEpisode(
        @Path("episodeId") episodeId: Long,
        @Body body: AnifamPlayRequest
    ): AnifamPlayResponseDto

    @GET("app/search/suggest")
    suspend fun searchSuggest(
        @Query("q") query: String,
        @Query("page") page: Int? = null
    ): AnifamSearchSuggestResponseDto

    @GET("app/search")
    suspend fun search(
        @Query("q") query: String,
        @Query("page") page: Int? = null
    ): AnifamSearchSuggestResponseDto

    @GET("app/schedule")
    suspend fun getSchedule(
        @Query("date") date: String? = null,
        @Query("tz") timeZone: String = java.util.TimeZone.getDefault().id
    ): AnifamScheduleResponseDto

    companion object {
        /**
         * Normalizes any remote `testUrl` from `updater.json` (for example ending in `/api/v1/app`
         * or `/api/v1/`) into:
         *  - Retrofit baseUrl ending with `/` before `app/`
         *  - Scheme + host + optional port for resolving relative poster/subtitle URLs.
         */
        fun normalizeBaseUrlAndHost(rawTestUrl: String): Pair<String, String>? {
            val trimmed = rawTestUrl.trim().trimEnd('/')
            if (trimmed.isEmpty()) return null
            val httpUrl = trimmed.toHttpUrlOrNull() ?: return null
            val hostBase = buildString {
                append(httpUrl.scheme).append("://").append(httpUrl.host)
                val isDefaultPort = (httpUrl.scheme == "https" && httpUrl.port == 443) ||
                    (httpUrl.scheme == "http" && httpUrl.port == 80)
                if (!isDefaultPort) {
                    append(':').append(httpUrl.port)
                }
            }
            val segments = httpUrl.pathSegments.filter { it.isNotBlank() }
            val prefixSegments = if (segments.lastOrNull()?.equals("app", ignoreCase = true) == true) {
                segments.dropLast(1)
            } else {
                segments
            }
            val baseUrl = buildString {
                append(hostBase)
                append('/')
                if (prefixSegments.isNotEmpty()) {
                    append(prefixSegments.joinToString("/"))
                    append('/')
                }
            }
            return baseUrl to hostBase
        }

        fun createClient(context: Context): OkHttpClient {
            val cacheDir = File(context.applicationContext.cacheDir, "anilab_api_http_cache")
            val logging = HttpLoggingInterceptor().apply {
                level = if (BuildConfig.DEBUG) HttpLoggingInterceptor.Level.BASIC else HttpLoggingInterceptor.Level.NONE
            }
            return OkHttpClient.Builder()
                .cache(Cache(cacheDir, 24L * 1024L * 1024L))
                .connectTimeout(20, TimeUnit.SECONDS)
                .readTimeout(25, TimeUnit.SECONDS)
                .addInterceptor { chain ->
                    val req = chain.request().newBuilder()
                        .header("User-Agent", "okhttp/4.12.0")
                        .header("Accept", "application/json")
                        .header("x-app-version", "28")
                        .header("x-app-platform", "android")
                        .build()
                    chain.proceed(req)
                }
                .addInterceptor(logging)
                .build()
        }

        fun create(
            context: Context,
            moshi: Moshi,
            rawTestUrl: String,
            sharedClient: OkHttpClient? = null
        ): AnifamTestApiService? {
            val (baseUrl, _) = normalizeBaseUrlAndHost(rawTestUrl) ?: return null
            val client = sharedClient ?: createClient(context)
            return Retrofit.Builder()
                .baseUrl(baseUrl)
                .client(client)
                .addConverterFactory(MoshiConverterFactory.create(moshi))
                .build()
                .create(AnifamTestApiService::class.java)
        }
    }
}
