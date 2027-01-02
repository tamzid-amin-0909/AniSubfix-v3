package com.example

import android.app.Application
import android.content.Context
import android.graphics.drawable.BitmapDrawable
import android.os.Build
import coil.Coil
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.decode.GifDecoder
import coil.decode.ImageDecoderDecoder
import coil.disk.DiskCache
import coil.intercept.Interceptor
import coil.memory.MemoryCache
import coil.request.CachePolicy
import coil.request.ImageRequest
import coil.request.ImageResult
import coil.request.SuccessResult
import coil.size.Precision
import com.example.data.repository.AniLabRepository
import com.example.ui.components.PosterResolver
import com.example.util.AniLabCrashReporter
import com.example.util.AniLabDiagnosticLogger
import com.example.util.AniLabPerfConfig
import com.example.util.TvUtils
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import okhttp3.Cache
import okhttp3.OkHttpClient
import java.io.File
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

internal class AniLabImagePerfInterceptor(
    private val appContext: Context
) : Interceptor {

    private val activeOffMemoryDecodes = AtomicInteger(0)

    override suspend fun intercept(chain: Interceptor.Chain): ImageResult {
        val request = chain.request
        val memKey = request.memoryCacheKey
        val inMemory = if (memKey != null) {
            runCatching { Coil.imageLoader(appContext).memoryCache?.get(memKey) != null }.getOrDefault(false)
        } else {
            false
        }

        if (!inMemory) {
            if (AniLabPerfConfig.paceImagesDuringScroll && AniLabDiagnosticLogger.isScrolling) {
                val maxSlices = if (AniLabDiagnosticLogger.isFastScrolling) 32 else 10
                var waited = 0
                while (AniLabDiagnosticLogger.isScrolling && waited < maxSlices) {
                    currentCoroutineContext().ensureActive()
                    delay(16L)
                    waited++
                }
            }

            currentCoroutineContext().ensureActive()
            var waitCount = 0
            while (activeOffMemoryDecodes.get() >= AniLabPerfConfig.imageDecodeConcurrency && waitCount < 24) {
                currentCoroutineContext().ensureActive()
                delay(15L)
                waitCount++
            }
            currentCoroutineContext().ensureActive()
        }

        val trackedSlot = !inMemory
        if (trackedSlot) {
            activeOffMemoryDecodes.incrementAndGet()
        }
        val startNs = System.nanoTime()
        return try {
            val result = chain.proceed(request)
            if (AniLabDiagnosticLogger.isLoggingEnabled() && result is SuccessResult) {
                val elapsedMs = (System.nanoTime() - startNs) / 1_000_000.0
                val bmp = (result.drawable as? BitmapDrawable)?.bitmap
                val cfg = bmp?.config?.name ?: result.drawable.javaClass.simpleName
                val sizeStr = if (bmp != null) "${bmp.width}x${bmp.height}" else "${chain.size.width}x${chain.size.height}"
                AniLabDiagnosticLogger.recordImageLoad(
                    posterKey = request.data.toString(),
                    elapsedMs = elapsedMs,
                    source = result.dataSource.name,
                    bitmapConfig = cfg,
                    sizeDesc = sizeStr,
                    duringScroll = AniLabDiagnosticLogger.isScrolling
                )
            }
            result
        } finally {
            if (trackedSlot) {
                activeOffMemoryDecodes.decrementAndGet()
            }
        }
    }
}

class AniLabApplication : Application(), ImageLoaderFactory {
    val repository: AniLabRepository by lazy {
        AniLabRepository(this)
    }

    private val appExceptionHandler = CoroutineExceptionHandler { _, throwable ->
        AniLabCrashReporter.recordHandledException("APP_SCOPE_COROUTINE", throwable)
    }

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO + appExceptionHandler)

    @OptIn(ExperimentalCoroutinesApi::class)
    override fun newImageLoader(): ImageLoader {
        val httpCacheDir = File(cacheDir, "anilab_http_image_cache")
        val imageOkHttp = OkHttpClient.Builder()
            .cache(Cache(httpCacheDir, 64L * 1024L * 1024L))
            .retryOnConnectionFailure(true)
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(25, TimeUnit.SECONDS)
            .addNetworkInterceptor { chain ->
                val original = chain.request()
                val host = original.url.host.lowercase()
                val builder = original.newBuilder()
                    .header(
                        "User-Agent",
                        "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"
                    )
                    .header("Accept", "image/webp,image/png,image/jpeg,image/apng,image/*;q=0.8")
                when {
                    host.contains("anilist.co") -> {
                        builder.header("Referer", "https://anilist.co/")
                    }
                    host.contains("myanimelist.net") -> {
                        builder.header("Referer", "https://myanimelist.net/")
                    }
                    host.contains("thetvdb.com") -> {
                        builder.header("Referer", "https://thetvdb.com/")
                    }
                }
                chain.proceed(builder.build())
            }
            .build()

        val isTv = TvUtils.isAndroidTv(this)
        val useHardwareBitmaps = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !isTv

        return ImageLoader.Builder(this)
            .okHttpClient(imageOkHttp)
            .components {
                add(AniLabImagePerfInterceptor(this@AniLabApplication))
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    add(ImageDecoderDecoder.Factory())
                } else {
                    add(GifDecoder.Factory())
                }
            }
            .bitmapFactoryMaxParallelism(if (isTv) 3 else 2)
            .fetcherDispatcher(Dispatchers.IO.limitedParallelism(if (isTv) 8 else 6))
            .decoderDispatcher(Dispatchers.Default.limitedParallelism(if (isTv) 4 else 3))
            .memoryCache {
                MemoryCache.Builder(this)
                    .maxSizePercent(0.25)
                    .build()
            }
            .diskCache {
                DiskCache.Builder()
                    .directory(File(cacheDir, "anilab_image_disk_cache"))
                    .maxSizeBytes(160L * 1024L * 1024L)
                    .build()
            }
            .memoryCachePolicy(CachePolicy.ENABLED)
            .diskCachePolicy(CachePolicy.ENABLED)
            .networkCachePolicy(CachePolicy.ENABLED)
            .respectCacheHeaders(false)
            .allowHardware(useHardwareBitmaps)
            .allowRgb565(!useHardwareBitmaps && !isTv)
            .crossfade(false)
            .build()
            .also { PosterResolver.markImageLoaderReady() }
    }

    override fun onCreate() {
        super.onCreate()
        AniLabCrashReporter.init(this)
        AniLabDiagnosticLogger.init(this)
        AniLabCrashReporter.addBreadcrumb("APP_CREATE", "onCreate")
        com.example.data.remote.providers.FlixcloudResolver.attachContext(this)
        com.example.data.remote.network.CloudflareClearanceStore.init(this, appScope)
        runCatching { com.anilili.data.AppGraph.ensureInit(this) }
            .onFailure { AniLabCrashReporter.recordHandledException("APP_GRAPH_INIT", it) }
        // Warm Coil ImageLoader, welcome backdrop (if onboarding pending), + DB/video caches off main thread
        appScope.launch {
            val loader = Coil.imageLoader(this@AniLabApplication)
            if (!repository.hasCompletedOnboarding()) {
                val useHardwareBitmaps = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                val welcomeKey = PosterResolver.drawableMemoryCacheKey(
                    drawableResId = R.drawable.background_movie_welcome,
                    widthPx = AniLabPerfConfig.scaledPx(720),
                    heightPx = AniLabPerfConfig.scaledPx(960)
                )
                loader.enqueue(
                    ImageRequest.Builder(this@AniLabApplication)
                        .data(R.drawable.background_movie_welcome)
                        .memoryCacheKey(welcomeKey)
                        .size(AniLabPerfConfig.scaledPx(720), AniLabPerfConfig.scaledPx(960))
                        .precision(Precision.INEXACT)
                        .scale(coil.size.Scale.FILL)
                        .allowHardware(useHardwareBitmaps)
                        .allowRgb565(!useHardwareBitmaps)
                        .diskCachePolicy(CachePolicy.ENABLED)
                        .memoryCachePolicy(CachePolicy.ENABLED)
                        .build()
                )
            }
            repository.warmStartupCaches()
        }
    }
}
