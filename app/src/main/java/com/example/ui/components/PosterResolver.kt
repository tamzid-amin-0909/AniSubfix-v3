package com.example.ui.components

import android.graphics.drawable.ColorDrawable
import android.os.Build
import androidx.annotation.DrawableRes
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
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

object PosterResolver {
    @Volatile
    var dynamicAssetHost: String = ""
        private set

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

/**
 * Decodes local raster drawables OR remote HTTP/HTTPS posters asynchronously using configured
 * bitmap mode, scaled resolution, hardware layers, and optional crossfade.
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
    val candidates = remember(posterKeyOrUrl, fallbackKeyOrUrl) {
        buildList {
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
    }
    var candidateIndex by remember(candidates) { mutableIntStateOf(0) }
    val activeKey = candidates.getOrNull(candidateIndex).orEmpty()
    val isRemote = PosterResolver.isRemoteUrl(activeKey)
    val request = remember(activeKey, isRemote, targetWidthPx, targetHeightPx, scale, precision, crossfadeEnabled, perfSignature, context) {
        val imageData = PosterResolver.resolveImageData(activeKey)
        val useOriginal = AniLabPerfConfig.isOriginalPosterQuality()
        val scaledWidth = AniLabPerfConfig.scaledPx(targetWidthPx)
        val scaledHeight = AniLabPerfConfig.scaledPx(targetHeightPx)
        val useHardwareBitmaps = AniLabPerfConfig.shouldUseHardwareBitmaps()
        val useRgb565 = AniLabPerfConfig.shouldUseRgb565()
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
        val inMemory = runCatching {
            Coil.imageLoader(context).memoryCache?.get(MemoryCache.Key(memCacheKey)) != null
        }.getOrDefault(false)
        val alreadyLoadedOnce = inMemory || PosterResolver.hasLoadedImage(activeKey)
        val crossfadeMs = if (!alreadyLoadedOnce && crossfadeEnabled && AniLabPerfConfig.imageCrossfadeEnabled && !AniLabPerfConfig.reduceAnimations) 100 else 0
        ImageRequest.Builder(context)
            .data(imageData)
            .memoryCacheKey(memCacheKey)
            .apply {
                if (inMemory) {
                    placeholderMemoryCacheKey(memCacheKey)
                } else if (!alreadyLoadedOnce) {
                    placeholder(PosterPlaceholderDrawable)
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
                if (isRemote) {
                    error(PosterPlaceholderDrawable)
                } else {
                    error(R.drawable.img_anime_crimson)
                }
            }
            .crossfade(crossfadeMs)
            .build()
    }

    AsyncImage(
        model = request,
        contentDescription = contentDescription,
        modifier = modifier,
        contentScale = contentScale,
        onSuccess = {
            PosterResolver.markImageLoaded(activeKey)
        },
        onError = {
            if (candidateIndex + 1 < candidates.size) {
                candidateIndex += 1
            }
        }
    )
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
