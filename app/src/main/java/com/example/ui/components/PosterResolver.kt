package com.example.ui.components

import android.content.Context
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.ColorDrawable
import android.os.Build
import androidx.annotation.DrawableRes
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.platform.ViewConfiguration
import coil.Coil
import coil.compose.AsyncImage
import coil.memory.MemoryCache
import coil.request.CachePolicy
import coil.request.ImageRequest
import coil.size.Precision
import coil.size.Scale
import coil.size.Size
import com.example.R
import com.example.util.AniLabPerfConfig
import com.example.util.LocalIsTv
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.delay

object PosterResolver {
    @Volatile
    var dynamicAssetHost: String = ""
        private set

    @Volatile
    private var imageLoaderReady: Boolean = false

    fun markImageLoaderReady() {
        imageLoaderReady = true
    }

    fun isImageLoaderReady(): Boolean = imageLoaderReady

    private val loadedImageKeys = object : LinkedHashMap<String, Boolean>(256, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Boolean>?): Boolean = size > 800
    }

    fun markImageLoaded(key: String) {
        if (key.isBlank()) return
        synchronized(loadedImageKeys) {
            loadedImageKeys[key] = true
        }
    }

    fun hasLoadedImage(key: String): Boolean {
        if (key.isBlank()) return false
        return synchronized(loadedImageKeys) {
            loadedImageKeys.containsKey(key)
        }
    }

    private const val FAILED_URL_TTL_MS = 45_000L
    private val failedImageUrls = ConcurrentHashMap<String, Long>()

    fun markImageFailed(key: String) {
        val clean = key.trim()
        if (!isRemoteUrl(clean)) return
        failedImageUrls[clean] = System.currentTimeMillis()
        if (failedImageUrls.size > 300) {
            val cutoff = System.currentTimeMillis() - FAILED_URL_TTL_MS
            failedImageUrls.entries.removeIf { it.value < cutoff }
        }
    }

    fun hasRecentlyFailed(key: String): Boolean {
        val clean = key.trim()
        if (clean.isEmpty()) return false
        val failedAt = failedImageUrls[clean] ?: return false
        if (System.currentTimeMillis() - failedAt > FAILED_URL_TTL_MS) {
            failedImageUrls.remove(clean)
            return false
        }
        return true
    }

    private const val LAST_IMAGE_PREFS = "anilab_last_images"
    private const val PREFIX_POSTER = "p:"
    private const val PREFIX_BANNER = "b:"
    private data class CachedImageEntry(val url: String, val isPriority: Boolean)

    @Volatile
    private var lastImagePrefs: SharedPreferences? = null
    @Volatile
    private var lastImageInitialized: Boolean = false
    private val lastPosterCache = ConcurrentHashMap<String, CachedImageEntry>()
    private val lastBannerCache = ConcurrentHashMap<String, CachedImageEntry>()

    fun initLastImageCache(context: Context) {
        if (lastImageInitialized) return
        synchronized(this) {
            if (lastImageInitialized) return
            val prefs = context.applicationContext.getSharedPreferences(LAST_IMAGE_PREFS, Context.MODE_PRIVATE)
            lastImagePrefs = prefs
            runCatching {
                prefs.all.forEach { (k, v) ->
                    val raw = v as? String ?: return@forEach
                    val sep = raw.indexOf('|')
                    if (sep != 1) return@forEach
                    val isPrio = raw[0] == '1'
                    val url = raw.substring(2).trim()
                    if (!isRemoteUrl(url)) return@forEach
                    when {
                        k.startsWith(PREFIX_POSTER) -> lastPosterCache[k.removePrefix(PREFIX_POSTER)] = CachedImageEntry(url, isPrio)
                        k.startsWith(PREFIX_BANNER) -> lastBannerCache[k.removePrefix(PREFIX_BANNER)] = CachedImageEntry(url, isPrio)
                    }
                }
            }
            lastImageInitialized = true
        }
    }

    fun isAniZipArtworkUrl(url: String?): Boolean {
        val clean = url?.trim()?.lowercase().orEmpty()
        if (clean.isEmpty()) return false
        return clean.contains("thetvdb.com") ||
            clean.contains("fanart.tv") ||
            clean.contains("tmdb.org") ||
            clean.contains("artworks") ||
            clean.contains("ani.zip") ||
            clean.contains("kitsu.app") ||
            clean.contains("kitsu.io")
    }

    private val homeCardPosters = ConcurrentHashMap<String, String>()

    fun recordHomeCardPoster(animeId: String, posterUrl: String?) {
        val cleanId = animeId.trim()
        val cleanUrl = posterUrl?.trim().orEmpty()
        if (cleanId.isEmpty() || !isRemoteUrl(cleanUrl) || isAniZipArtworkUrl(cleanUrl)) return
        homeCardPosters[cleanId] = cleanUrl
    }

    fun peekHomeCardPoster(animeId: String): String? {
        val cleanId = animeId.trim()
        if (cleanId.isEmpty()) return null
        return homeCardPosters[cleanId]?.takeIf { isRemoteUrl(it) && !isAniZipArtworkUrl(it) }
    }

    private fun recordImage(
        map: ConcurrentHashMap<String, CachedImageEntry>,
        prefPrefix: String,
        animeId: String,
        malId: Int?,
        url: String?,
        isPriority: Boolean
    ) {
        val cleanUrl = url?.trim().orEmpty()
        if (!isRemoteUrl(cleanUrl)) return
        val effectivePriority = isPriority || isAniZipArtworkUrl(cleanUrl)
        val keys = buildList {
            if (animeId.isNotBlank()) add("id:$animeId")
            if (malId != null && malId > 0) add("mal:$malId")
        }
        if (keys.isEmpty()) return

        var editor: SharedPreferences.Editor? = null
        val encoded = "${if (effectivePriority) '1' else '0'}|$cleanUrl"
        keys.forEach { key ->
            val existing = map[key]
            // Preserve priority (ani.zip) artwork; never let a lower-priority source downgrade it.
            if (existing != null && existing.isPriority && !effectivePriority) return@forEach
            if (existing?.url == cleanUrl && existing.isPriority == effectivePriority) return@forEach
            map[key] = CachedImageEntry(cleanUrl, effectivePriority)
            lastImagePrefs?.let { prefs ->
                if (editor == null) editor = prefs.edit()
                editor?.putString("$prefPrefix$key", encoded)
            }
        }
        editor?.apply()
    }

    fun recordLastPoster(animeId: String, malId: Int?, url: String?, isPriority: Boolean = false) {
        recordImage(lastPosterCache, PREFIX_POSTER, animeId, malId, url, isPriority)
    }

    fun recordLastBanner(animeId: String, malId: Int?, url: String?, isPriority: Boolean = false) {
        recordImage(lastBannerCache, PREFIX_BANNER, animeId, malId, url, isPriority)
    }

    private fun peekImage(
        map: ConcurrentHashMap<String, CachedImageEntry>,
        animeId: String,
        malId: Int?
    ): CachedImageEntry? {
        val byId = animeId.takeIf { it.isNotBlank() }?.let { map["id:$it"] }
        val byMal = malId?.takeIf { it > 0 }?.let { map["mal:$it"] }
        return when {
            byId != null && byId.isPriority -> byId
            byMal != null && byMal.isPriority -> byMal
            else -> byId ?: byMal
        }
    }

    fun peekLastPoster(animeId: String, malId: Int? = null): String? =
        peekImage(lastPosterCache, animeId, malId)?.url

    fun peekLastBanner(animeId: String, malId: Int? = null): String? =
        peekImage(lastBannerCache, animeId, malId)?.url

    fun resolvePreferredImageUrl(
        animeId: String,
        malId: Int?,
        candidate: String,
        isBanner: Boolean
    ): String {
        val clean = candidate.trim()
        val cached = peekImage(if (isBanner) lastBannerCache else lastPosterCache, animeId, malId)
        if (cached != null) {
            // If cached image is priority (ani.zip) or candidate is empty, always prefer cached.
            if (cached.isPriority && !isAniZipArtworkUrl(clean)) return cached.url
            if (clean.isBlank()) return cached.url
        }
        return clean
    }

    fun clearLastImagesForAnime(animeId: String, malId: Int?) {
        val keys = buildList {
            if (animeId.isNotBlank()) add("id:$animeId")
            if (malId != null && malId > 0) add("mal:$malId")
        }
        if (keys.isEmpty()) return
        var editor: SharedPreferences.Editor? = null
        keys.forEach { key ->
            lastPosterCache.remove(key)
            lastBannerCache.remove(key)
            lastImagePrefs?.let { prefs ->
                if (editor == null) editor = prefs.edit()
                editor?.remove("$PREFIX_POSTER$key")
                editor?.remove("$PREFIX_BANNER$key")
            }
        }
        editor?.apply()
    }

    fun isLastImagePriority(animeId: String, malId: Int?, isBanner: Boolean): Boolean =
        peekImage(if (isBanner) lastBannerCache else lastPosterCache, animeId, malId)?.isPriority == true

    fun setDynamicAssetHost(hostOrUrl: String?) {
        val raw = hostOrUrl?.trim().orEmpty()
        if (raw.isBlank()) {
            dynamicAssetHost = ""
            return
        }
        val schemeEnd = raw.indexOf("://")
        dynamicAssetHost = if (schemeEnd > 0) {
            val pathStart = raw.indexOf('/', schemeEnd + 3)
            if (pathStart > 0) raw.substring(0, pathStart) else raw
        } else {
            raw.trimEnd('/')
        }
    }

    @DrawableRes
    fun resolveDrawable(key: String): Int = when (key) {
        "img_anime_crimson" -> R.drawable.img_anime_crimson
        "img_anime_cyber" -> R.drawable.img_anime_cyber
        "img_anime_celestial" -> R.drawable.img_anime_celestial
        "img_anime_blade" -> R.drawable.img_anime_blade
        else -> R.drawable.img_anime_crimson
    }

    fun resolveImageData(keyOrUrl: String): Any {
        val clean = keyOrUrl.trim()
        return when {
            clean.startsWith("http://", ignoreCase = true) ||
                clean.startsWith("https://", ignoreCase = true) -> clean
            clean.startsWith("/") -> {
                val host = dynamicAssetHost
                if (host.isNotBlank()) "$host$clean" else resolveDrawable(clean)
            }
            else -> resolveDrawable(clean)
        }
    }

    fun isRemoteUrl(keyOrUrl: String): Boolean {
        val clean = keyOrUrl.trim()
        return clean.startsWith("http://", ignoreCase = true) ||
            clean.startsWith("https://", ignoreCase = true)
    }

    /**
     * Generates a safe alternate URL when a high-res CDN URL fails (e.g. AniList /cover/large/
     * missing -> /cover/medium/, or MAL large 'l.jpg' -> '.jpg').
     */
    fun fallbackUrlFor(url: String): String? {
        val clean = url.trim()
        if (!isRemoteUrl(clean)) return null
        if (clean.contains("anilist", ignoreCase = true) && clean.contains("/cover/large/")) {
            return clean.replace("/cover/large/", "/cover/medium/")
        }
        if (clean.contains("myanimelist", ignoreCase = true)) {
            val lMatch = Regex("""l\.(jpg|jpeg|webp)(\?.*)?$""", RegexOption.IGNORE_CASE).find(clean)
            if (lMatch != null) {
                val ext = lMatch.groupValues[1]
                val query = lMatch.groupValues[2]
                return clean.substring(0, lMatch.range.first) + ".$ext$query"
            }
        }
        return null
    }

    fun memoryCacheKey(
        imageData: Any,
        widthPx: Int,
        heightPx: Int,
        scale: Scale = Scale.FILL,
        bitmapModeTag: String = AniLabPerfConfig.bitmapMode.tag
    ): String = "${imageData}_${widthPx}x${heightPx}_${scale.name}_$bitmapModeTag"

    fun drawableMemoryCacheKey(
        @DrawableRes drawableResId: Int,
        widthPx: Int,
        heightPx: Int,
        scale: Scale = Scale.FILL,
        bitmapModeTag: String = AniLabPerfConfig.bitmapMode.tag
    ): String = "drawable_${drawableResId}_${widthPx}x${heightPx}_${scale.name}_$bitmapModeTag"

    fun parseAccentColor(hex: String, fallback: Color = Color(0xFFFF5E3A)): Color {
        return runCatching {
            val cleaned = hex.removePrefix("#")
            val parsedLong = cleaned.toLong(16)
            when (cleaned.length) {
                6 -> Color((0xFF000000L or parsedLong).toInt())
                8 -> Color(parsedLong.toInt())
                else -> fallback
            }
        }.getOrDefault(fallback)
    }

    fun formatTimeSeconds(totalSeconds: Int): String {
        val safe = totalSeconds.coerceAtLeast(0)
        val hours = safe / 3600
        val minutes = (safe % 3600) / 60
        val seconds = safe % 60
        return if (hours > 0) {
            "%d:%02d:%02d".format(hours, minutes, seconds)
        } else {
            "%02d:%02d".format(minutes, seconds)
        }
    }
}

object AniLabImageLoadPacer {
    fun setTransitioning(transitioning: Boolean) {
        // Coil bounded dispatchers + hardware bitmaps handle decode pacing cleanly.
    }
}

private val PosterPlaceholderDrawable = ColorDrawable(0xFF1F222A.toInt())

@Composable
fun TrackImageScrollPacing(state: LazyListState) = Unit

@Composable
fun TrackImageScrollPacing(state: LazyGridState) = Unit

@Composable
fun TrackImageScrollPacing(state: ScrollState) = Unit

internal val KineMasterTransformEasing = CubicBezierEasing(0.22f, 1.0f, 0.36f, 1.0f)

/**
 * Shared KineMaster-style fast smooth image transform:
 * Keeps the previous image fully opaque while gently drifting outward (1.00 -> 1.03x)
 * and dissolves the new image over top (alpha 0 -> 1, scale 1.045 -> 1.00x) using GPU layers
 * only so there is zero dark dip, zero gray flash, and zero per-frame recomposition.
 */
@Composable
fun SmoothTransformImagePair(
    prevBitmap: Bitmap,
    nextBitmap: Bitmap,
    progressProvider: () -> Float,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Crop
) {
    if (prevBitmap.isRecycled && nextBitmap.isRecycled) return
    val prevImage = remember(prevBitmap) {
        if (!prevBitmap.isRecycled) prevBitmap.asImageBitmap() else null
    }
    val nextImage = remember(nextBitmap) {
        if (!nextBitmap.isRecycled) nextBitmap.asImageBitmap() else null
    }
    Box(modifier = modifier.clipToBounds()) {
        if (prevImage != null) {
            Image(
                bitmap = prevImage,
                contentDescription = null,
                contentScale = contentScale,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        val p = progressProvider().coerceIn(0f, 1f)
                        val s = 1f + 0.03f * p
                        scaleX = s
                        scaleY = s
                        alpha = 1f
                    }
            )
        }
        if (nextImage != null) {
            Image(
                bitmap = nextImage,
                contentDescription = contentDescription,
                contentScale = contentScale,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        val p = progressProvider().coerceIn(0f, 1f)
                        val s = 1.045f - 0.045f * p
                        scaleX = s
                        scaleY = s
                        alpha = p
                    }
            )
        }
    }
}

/**
 * Decodes local raster drawables OR remote HTTP/HTTPS posters asynchronously using configured
 * bitmap mode, scaled resolution, hardware layers, and smooth KineMaster-style previous-to-new
 * image transforms whenever a source URL changes.
 */
@Composable
fun AsyncPosterImage(
    posterKeyOrUrl: String,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    targetWidthPx: Int = 225,
    targetHeightPx: Int = 300,
    contentScale: ContentScale = ContentScale.Crop,
    scale: Scale = Scale.FILL,
    precision: Precision = Precision.INEXACT,
    crossfadeEnabled: Boolean = true,
    fallbackKeyOrUrl: String? = null
) {
    val context = LocalContext.current
    val perfSignature = LocalPerfSignature.current
    val reduceAnimations = LocalReduceAnimations.current
    val isTv = LocalIsTv.current
    val candidates = remember(posterKeyOrUrl, fallbackKeyOrUrl) {
        val raw = buildList {
            val primary = posterKeyOrUrl.trim()
            if (primary.isNotEmpty()) {
                add(primary)
                PosterResolver.fallbackUrlFor(primary)?.let(::add)
            }
            val fb = fallbackKeyOrUrl?.trim().orEmpty()
            if (fb.isNotEmpty()) {
                add(fb)
                PosterResolver.fallbackUrlFor(fb)?.let(::add)
            }
        }.distinct()
        val healthy = raw.filterNot { PosterResolver.hasRecentlyFailed(it) }
        if (healthy.isNotEmpty()) healthy + raw.filter { PosterResolver.hasRecentlyFailed(it) } else raw
    }
    var candidateIndex by remember(candidates) { mutableIntStateOf(0) }
    val activeKey = candidates.getOrNull(candidateIndex).orEmpty()
    val isRemote = PosterResolver.isRemoteUrl(activeKey)

    // Keep last decoded frame alive across URL/source swaps so the previous image smoothly
    // transforms into the new image instead of flashing gray or cutting harshly.
    var displayedKey by remember { mutableStateOf<String?>(null) }
    var displayedBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var outgoingBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var transformActive by remember { mutableStateOf(false) }
    var transformSeq by remember { mutableIntStateOf(0) }
    val transformProgress = remember { Animatable(0f) }

    LaunchedEffect(transformSeq) {
        if (transformSeq <= 0) return@LaunchedEffect
        try {
            transformProgress.snapTo(0f)
            // Wait 1 second showing the previous image steadily before transforming
            delay(1000L)
            transformProgress.animateTo(
                targetValue = 1f,
                animationSpec = tween(
                    durationMillis = 240,
                    easing = KineMasterTransformEasing
                )
            )
        } finally {
            transformActive = false
            outgoingBitmap = null
            transformProgress.snapTo(0f)
        }
    }

    val request = remember(activeKey, isRemote, targetWidthPx, targetHeightPx, scale, precision, crossfadeEnabled, perfSignature, isTv, context) {
        val imageData = PosterResolver.resolveImageData(activeKey)
        val useOriginal = AniLabPerfConfig.isOriginalPosterQuality()
        val scaledWidth = AniLabPerfConfig.scaledPx(targetWidthPx)
        val scaledHeight = AniLabPerfConfig.scaledPx(targetHeightPx)
        val useHardwareBitmaps = AniLabPerfConfig.shouldUseHardwareBitmaps() && !isTv
        val useRgb565 = AniLabPerfConfig.shouldUseRgb565() && !isTv
        val memCacheKey = if (useOriginal) {
            PosterResolver.memoryCacheKey(
                imageData = imageData,
                widthPx = 0,
                heightPx = 0,
                scale = scale,
                bitmapModeTag = "${AniLabPerfConfig.bitmapMode.tag}_orig"
            )
        } else {
            PosterResolver.memoryCacheKey(
                imageData = imageData,
                widthPx = scaledWidth,
                heightPx = scaledHeight,
                scale = scale,
                bitmapModeTag = AniLabPerfConfig.bitmapMode.tag
            )
        }
        val alreadyTracked = PosterResolver.hasLoadedImage(activeKey)
        val inMemory = if (!alreadyTracked && PosterResolver.isImageLoaderReady()) {
            runCatching {
                Coil.imageLoader(context).memoryCache?.get(MemoryCache.Key(memCacheKey)) != null
            }.getOrDefault(false)
        } else {
            false
        }
        val hasDisplayedPrev = displayedBitmap != null && displayedBitmap?.isRecycled == false
        val alreadyLoadedOnce = alreadyTracked || inMemory
        val crossfadeMs = if (!hasDisplayedPrev && !alreadyLoadedOnce && crossfadeEnabled && AniLabPerfConfig.imageCrossfadeEnabled && !AniLabPerfConfig.reduceAnimations) {
            140
        } else {
            0
        }
        ImageRequest.Builder(context)
            .data(imageData)
            .memoryCacheKey(memCacheKey)
            .apply {
                when {
                    inMemory -> placeholderMemoryCacheKey(memCacheKey)
                    !hasDisplayedPrev && !alreadyLoadedOnce -> placeholder(PosterPlaceholderDrawable)
                }
                if (useOriginal) {
                    size(Size.ORIGINAL)
                    precision(Precision.EXACT)
                } else {
                    size(scaledWidth, scaledHeight)
                    precision(precision)
                }
            }
            .scale(scale)
            .allowHardware(useHardwareBitmaps)
            .allowRgb565(useRgb565)
            .memoryCachePolicy(CachePolicy.ENABLED)
            .diskCachePolicy(CachePolicy.ENABLED)
            .networkCachePolicy(CachePolicy.ENABLED)
            .apply {
                if (!hasDisplayedPrev) {
                    if (isRemote) {
                        error(PosterPlaceholderDrawable)
                    } else {
                        error(R.drawable.img_anime_crimson)
                    }
                }
            }
            .crossfade(crossfadeMs)
            .build()
    }

    val activePrev = outgoingBitmap?.takeIf { !it.isRecycled }
    val activeCurr = displayedBitmap?.takeIf { !it.isRecycled }
    val isTransforming = transformActive && activePrev != null && activeCurr != null

    Box(modifier = modifier.clipToBounds()) {
        // Hold previous image steadily underneath while a replacement source loads
        if (!isTransforming && activeCurr != null && displayedKey != activeKey) {
            val holdImage = remember(activeCurr) { activeCurr.asImageBitmap() }
            Image(
                bitmap = holdImage,
                contentDescription = null,
                contentScale = contentScale,
                modifier = Modifier.fillMaxSize()
            )
        }

        AsyncImage(
            model = request,
            contentDescription = contentDescription,
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    alpha = if (isTransforming) 0f else 1f
                },
            contentScale = contentScale,
            onSuccess = { state ->
                PosterResolver.markImageLoaded(activeKey)
                val nextBmp = (state.result.drawable as? BitmapDrawable)?.bitmap
                    ?.takeIf { !it.isRecycled }
                val prevBmp = displayedBitmap?.takeIf { !it.isRecycled }
                val prevKey = displayedKey
                if (nextBmp != null &&
                    prevBmp != null &&
                    prevKey != null &&
                    prevKey != activeKey &&
                    !reduceAnimations
                ) {
                    outgoingBitmap = prevBmp
                    displayedBitmap = nextBmp
                    displayedKey = activeKey
                    transformActive = true
                    transformSeq += 1
                } else {
                    displayedBitmap = nextBmp
                    displayedKey = activeKey
                }
            },
            onError = {
                PosterResolver.markImageFailed(activeKey)
                if (candidateIndex + 1 < candidates.size) {
                    candidateIndex += 1
                }
            }
        )

        if (isTransforming && activePrev != null && activeCurr != null) {
            SmoothTransformImagePair(
                prevBitmap = activePrev,
                nextBitmap = activeCurr,
                progressProvider = { transformProgress.value },
                contentDescription = contentDescription,
                contentScale = contentScale,
                modifier = Modifier.fillMaxSize()
            )
        }
    }
}

/**
 * Decodes local raster drawables asynchronously on IO threads at bounded card dimensions
 * so opening Welcome / Login / Profile never blocks the main UI thread.
 */
@Composable
fun AsyncDrawableImage(
    @DrawableRes drawableResId: Int,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    targetWidthPx: Int = 300,
    targetHeightPx: Int = 400,
    contentScale: ContentScale = ContentScale.Crop,
    scale: Scale = Scale.FILL,
    precision: Precision = Precision.INEXACT
) {
    val context = LocalContext.current
    val perfSignature = LocalPerfSignature.current
    val request = remember(drawableResId, targetWidthPx, targetHeightPx, scale, precision, perfSignature, context) {
        val scaledWidth = AniLabPerfConfig.scaledPx(targetWidthPx)
        val scaledHeight = AniLabPerfConfig.scaledPx(targetHeightPx)
        val useHardwareBitmaps = AniLabPerfConfig.shouldUseHardwareBitmaps()
        val useRgb565 = AniLabPerfConfig.shouldUseRgb565()
        val memKey = PosterResolver.drawableMemoryCacheKey(
            drawableResId = drawableResId,
            widthPx = scaledWidth,
            heightPx = scaledHeight,
            scale = scale,
            bitmapModeTag = AniLabPerfConfig.bitmapMode.tag
        )
        ImageRequest.Builder(context)
            .data(drawableResId)
            .memoryCacheKey(memKey)
            .size(scaledWidth, scaledHeight)
            .precision(precision)
            .scale(scale)
            .allowHardware(useHardwareBitmaps)
            .allowRgb565(useRgb565)
            .memoryCachePolicy(CachePolicy.ENABLED)
            .diskCachePolicy(CachePolicy.ENABLED)
            .crossfade(false)
            .build()
    }
    AsyncImage(
        model = request,
        contentDescription = contentDescription,
        modifier = modifier,
        contentScale = contentScale
    )
}

/**
 * Raises the drag slop inside horizontal carousels nested inside a vertical scroll container so
 * slightly angled vertical swipes scroll vertically without snagging sideways.
 */
@Composable
fun VerticalPriorityHorizontalScroll(
    slopMultiplier: Float = 2.4f,
    content: @Composable () -> Unit
) {
    val base = LocalViewConfiguration.current
    val adjusted = remember(base, slopMultiplier) {
        object : ViewConfiguration by base {
            override val touchSlop: Float
                get() = base.touchSlop * slopMultiplier
        }
    }
    CompositionLocalProvider(LocalViewConfiguration provides adjusted) {
        content()
    }
}
