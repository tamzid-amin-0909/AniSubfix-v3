package com.example.data.remote

import android.content.Context
import com.example.BuildConfig
import com.example.data.model.AnimeDetailResponse
import com.example.data.model.CatalogResponse
import com.example.data.model.CommentsResponse
import com.example.data.model.EpisodeStreamResponse
import com.example.data.model.HomeFeedResponse
import com.example.data.model.NotificationsResponse
import com.example.data.model.ScheduleResponse
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import okhttp3.OkHttpClient
import okhttp3.logging.HttpLoggingInterceptor
import retrofit2.Retrofit
import retrofit2.converter.moshi.MoshiConverterFactory
import retrofit2.http.GET
import retrofit2.http.Path
import retrofit2.http.Query

interface AniLabApiService {

    @GET("home")
    suspend fun getHomeFeed(): HomeFeedResponse

    @GET("catalog")
    suspend fun getCatalog(
        @Query("q") query: String? = null,
        @Query("genre") genre: String? = null,
        @Query("type") type: String? = null,
        @Query("status") status: String? = null,
        @Query("sort") sort: String? = null
    ): CatalogResponse

    @GET("schedule")
    suspend fun getSchedule(@Query("date") date: String? = null): ScheduleResponse

    @GET("anime/{id}")
    suspend fun getAnimeDetail(@Path("id") animeId: String): AnimeDetailResponse

    @GET("anime/{id}/comments")
    suspend fun getAnimeComments(@Path("id") animeId: String): CommentsResponse

    @GET("notifications")
    suspend fun getNotifications(): NotificationsResponse

    @GET("stream/{id}/{episode}")
    suspend fun getEpisodeStream(
        @Path("id") animeId: String,
        @Path("episode") episodeNumber: Int
    ): EpisodeStreamResponse
}

class NetworkModule(context: Context) {

    init {
        com.example.data.remote.network.AppDns.attach(context)
        com.example.data.remote.network.CloudflareClearanceStore.attach(context)
    }

    val moshi: Moshi = Moshi.Builder()
        .addLast(KotlinJsonAdapterFactory())
        .build()

    val localTestServerInterceptor = LocalTestServerInterceptor(
        context = context.applicationContext,
        moshi = moshi
    )

    private val loggingInterceptor = HttpLoggingInterceptor().apply {
        level = if (BuildConfig.DEBUG) HttpLoggingInterceptor.Level.BASIC else HttpLoggingInterceptor.Level.NONE
    }

    val mediaOkHttpClient: OkHttpClient = with(com.example.data.remote.network.LegacyTrustAnchors) {
        OkHttpClient.Builder()
            .withLegacyTrustAnchors()
            .dns(com.example.data.remote.network.AppDns)
            .addInterceptor(com.example.data.remote.network.CloudflareInterceptor())
            .addInterceptor(com.example.data.remote.network.MegaPlayCdnHealthInterceptor())
            .addInterceptor(com.example.data.remote.network.AppDns.InterceptionRetry)
            .connectTimeout(20, java.util.concurrent.TimeUnit.SECONDS)
            .readTimeout(30, java.util.concurrent.TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }

    private val okHttpClient: OkHttpClient = OkHttpClient.Builder()
        .addInterceptor(localTestServerInterceptor)
        .addInterceptor(loggingInterceptor)
        .build()

    val apiService: AniLabApiService = Retrofit.Builder()
        .baseUrl("https://local.anilab.test/api/v1/")
        .client(okHttpClient)
        .addConverterFactory(MoshiConverterFactory.create(moshi))
        .build()
        .create(AniLabApiService::class.java)
}
