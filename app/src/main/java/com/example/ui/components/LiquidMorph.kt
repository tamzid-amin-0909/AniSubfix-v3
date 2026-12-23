package com.example.ui.components

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.core.graphics.drawable.toBitmap
import coil.imageLoader
import coil.request.CachePolicy
import coil.request.ImageRequest
import coil.request.SuccessResult
import coil.size.Precision
import coil.size.Scale
import coil.size.Size
import com.example.R
import com.example.data.local.MorphStyle
import com.example.ui.theme.AniLabCard
import com.example.util.AniLabPerfConfig
import kotlin.math.PI
import kotlin.math.sin
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Pure math helpers for all Framer-inspired morphing transitions.
 */
object LiquidMorphMath {
    /** Smooth sinusoidal envelope peaking at 1f at midpoint and returning to 0f at both ends. */
    fun waveEnvelope(progress: Float): Float {
        val p = progress.coerceIn(0f, 1f)
        return sin(p * PI).toFloat().coerceIn(0f, 1f)
    }

    /** Smooth cubic ease-in-out curve for liquid melting progress. */
    fun easeInOutCubic(t: Float): Float {
        val x = t.coerceIn(0f, 1f)
        return if (x < 0.5f) {
            4f * x * x * x
        } else {
            val f = -2f * x + 2f
            1f - (f * f * f) / 2f
        }
    }

    /**
     * Guards against redundant morphs when a detail refresh returns the exact same image URL
     * as the poster already displayed on screen.
     */
    fun shouldMorphImageChange(previousKey: String?, nextKey: String?): Boolean {
        val prev = previousKey?.trim().orEmpty()
        val next = nextKey?.trim().orEmpty()
        return prev.isNotEmpty() && next.isNotEmpty() && prev != next
    }
}

private data class LoadedPosterFrame(
    val key: String,
    val bitmap: Bitmap
)

/**
 * Loads a poster or banner image via Coil and applies the selected [MorphStyle] (defaulting to
 * [MorphStyle.OFF]) whenever a genuinely new image URL finishes loading over a previous image.
 *
 * Respects user-configured [LocalMorphIntensity] and [LocalMorphDurationMs].
 */
@Composable
fun LiquidMorphPosterImage(
    posterKeyOrUrl: String,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    targetWidthPx: Int = 720,
    targetHeightPx: Int = 420,
    contentScale: ContentScale = ContentScale.Crop,
    scale: Scale = Scale.FIT,
    precision: Precision = Precision.INEXACT,
    durationMs: Int = LocalMorphDurationMs.current,
    intensity: Float = LocalMorphIntensity.current,
    morphStyle: MorphStyle = LocalMorphStyle.current
) {
    val context = LocalContext.current
    val perfSignature = LocalPerfSignature.current
    val reduceAnimations = LocalReduceAnimations.current
    val resolvedKey = posterKeyOrUrl.trim()

    var currentFrame by remember { mutableStateOf<LoadedPosterFrame?>(null) }
    var previousFrame by remember { mutableStateOf<LoadedPosterFrame?>(null) }
    var morphActive by remember { mutableStateOf(false) }
    val morphProgress = remember { Animatable(1f) }

    val imageRequest = remember(resolvedKey, targetWidthPx, targetHeightPx, scale, precision, perfSignature, context) {
        val imageData = PosterResolver.resolveImageData(resolvedKey)
        val useOriginal = AniLabPerfConfig.isOriginalPosterQuality()
        val scaledWidth = AniLabPerfConfig.scaledPx(targetWidthPx)
        val scaledHeight = AniLabPerfConfig.scaledPx(targetHeightPx)
        val useRgb565 = AniLabPerfConfig.shouldUseRgb565()
        val allowHardware = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            AniLabPerfConfig.shouldUseHardwareBitmaps()
        val memCacheKey = if (useOriginal) {
            PosterResolver.memoryCacheKey(
                imageData = imageData,
                widthPx = 0,
                heightPx = 0,
                scale = scale,
                bitmapModeTag = "${AniLabPerfConfig.bitmapMode.tag}_lm_orig"
            )
        } else {
            PosterResolver.memoryCacheKey(
                imageData = imageData,
                widthPx = scaledWidth,
                heightPx = scaledHeight,
                scale = scale,
                bitmapModeTag = "${AniLabPerfConfig.bitmapMode.tag}_lm"
            )
        }
        ImageRequest.Builder(context)
            .data(imageData)
            .memoryCacheKey(memCacheKey)
            .apply {
                if (useOriginal) {
                    size(Size.ORIGINAL)
                    precision(Precision.EXACT)
                } else {
                    size(scaledWidth, scaledHeight)
                    precision(precision)
                }
            }
            .scale(scale)
            .allowHardware(allowHardware)
            .allowRgb565(useRgb565)
            .memoryCachePolicy(CachePolicy.ENABLED)
            .diskCachePolicy(CachePolicy.ENABLED)
            .networkCachePolicy(CachePolicy.ENABLED)
            .error(R.drawable.img_anime_crimson)
            .build()
    }

    LaunchedEffect(imageRequest, resolvedKey, reduceAnimations, morphStyle, durationMs) {
        if (resolvedKey.isEmpty()) return@LaunchedEffect
        if (currentFrame?.key == resolvedKey) return@LaunchedEffect

        val result = context.imageLoader.execute(imageRequest)
        val drawable: Drawable? = when (result) {
            is SuccessResult -> result.drawable
            else -> result.drawable
        }
        val nextBitmap = drawable?.toSafeBitmap() ?: return@LaunchedEffect
        val existing = currentFrame

        if (existing != null &&
            morphStyle != MorphStyle.OFF &&
            LiquidMorphMath.shouldMorphImageChange(existing.key, resolvedKey) &&
            !reduceAnimations
        ) {
            previousFrame = existing
            currentFrame = LoadedPosterFrame(resolvedKey, nextBitmap)
            morphActive = true
            morphProgress.snapTo(0f)
            morphProgress.animateTo(
                targetValue = 1f,
                animationSpec = tween(
                    durationMillis = durationMs.coerceIn(MorphStyle.MIN_DURATION_MS, MorphStyle.MAX_DURATION_MS),
                    easing = LinearEasing
                )
            )
            morphActive = false
            previousFrame = null
        } else {
            previousFrame = null
            currentFrame = LoadedPosterFrame(resolvedKey, nextBitmap)
            morphActive = false
            morphProgress.snapTo(1f)
        }
    }

    val activePrev = previousFrame
    val activeCurr = currentFrame

    Box(modifier = modifier.background(AniLabCard)) {
        when {
            activeCurr == null -> {
                Box(modifier = Modifier.fillMaxSize().background(AniLabCard))
            }
            morphActive && activePrev != null && morphStyle != MorphStyle.OFF && morphProgress.value < 0.999f -> {
                MorphImagePairCanvas(
                    prevBitmap = activePrev.bitmap,
                    nextBitmap = activeCurr.bitmap,
                    progress = LiquidMorphMath.easeInOutCubic(morphProgress.value),
                    morphStyle = morphStyle,
                    intensity = intensity,
                    modifier = Modifier.fillMaxSize()
                )
            }
            else -> {
                val imageBitmap = remember(activeCurr.bitmap) { activeCurr.bitmap.asImageBitmap() }
                Image(
                    bitmap = imageBitmap,
                    contentDescription = contentDescription,
                    contentScale = contentScale,
                    modifier = Modifier.fillMaxSize()
                )
            }
        }
    }
}

/**
 * Renders an animated morph frame combining two bitmaps using the requested [MorphStyle].
 * Reused for details poster morphs, live Settings previews, AND true two-frame screen transitions.
 */
@Composable
fun MorphImagePairCanvas(
    prevBitmap: Bitmap,
    nextBitmap: Bitmap,
    progress: Float,
    morphStyle: MorphStyle,
    intensity: Float = MorphStyle.DEFAULT_INTENSITY,
    modifier: Modifier = Modifier
) {
    if (morphStyle == MorphStyle.OFF || prevBitmap.isRecycled || nextBitmap.isRecycled) {
        if (!nextBitmap.isRecycled) {
            val target = remember(nextBitmap) { nextBitmap.asImageBitmap() }
            Image(
                bitmap = target,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = modifier
            )
        }
        return
    }
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        AgslMorphImageCanvas(
            prevBitmap = prevBitmap,
            nextBitmap = nextBitmap,
            progress = progress,
            morphStyle = morphStyle,
            intensity = intensity,
            modifier = modifier
        )
    } else {
        val prevImage = remember(prevBitmap) { prevBitmap.asImageBitmap() }
        val nextImage = remember(nextBitmap) { nextBitmap.asImageBitmap() }
        LegacyMorphCanvas(
            prevImage = prevImage,
            nextImage = nextImage,
            progress = progress,
            morphStyle = morphStyle,
            modifier = modifier
        )
    }
}

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
@Composable
private fun AgslMorphImageCanvas(
    prevBitmap: Bitmap,
    nextBitmap: Bitmap,
    progress: Float,
    morphStyle: MorphStyle,
    intensity: Float,
    modifier: Modifier = Modifier
) {
    val shaderBundle = remember(prevBitmap, nextBitmap) {
        runCatching {
            val shader = RuntimeShader(MorphShaderSource.IMAGE_MORPH_SHADER)
            val prevShader = BitmapShader(prevBitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
            val nextShader = BitmapShader(nextBitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
            shader.setInputShader("uPrev", prevShader)
            shader.setInputShader("uNext", nextShader)
            shader.setFloatUniform("uPrevSize", prevBitmap.width.toFloat(), prevBitmap.height.toFloat())
            shader.setFloatUniform("uNextSize", nextBitmap.width.toFloat(), nextBitmap.height.toFloat())
            val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
            paint.shader = shader
            shader to paint
        }.getOrNull()
    }

    if (shaderBundle == null) {
        val prevImage = remember(prevBitmap) { prevBitmap.asImageBitmap() }
        val nextImage = remember(nextBitmap) { nextBitmap.asImageBitmap() }
        LegacyMorphCanvas(
            prevImage = prevImage,
            nextImage = nextImage,
            progress = progress,
            morphStyle = morphStyle,
            modifier = modifier
        )
        return
    }

    val (shader, paint) = shaderBundle
    Canvas(modifier = modifier) {
        shader.setFloatUniform("uSize", size.width.coerceAtLeast(1f), size.height.coerceAtLeast(1f))
        shader.setFloatUniform("uProgress", progress.coerceIn(0f, 1f))
        shader.setFloatUniform("uIntensity", intensity.coerceIn(MorphStyle.MIN_INTENSITY, MorphStyle.MAX_INTENSITY))
        shader.setFloatUniform("uMode", morphStyle.modeIndex.toFloat())
        drawIntoCanvas { canvas ->
            canvas.nativeCanvas.drawRect(0f, 0f, size.width, size.height, paint)
        }
    }
}

private fun Drawable.toSafeBitmap(): Bitmap? = runCatching {
    if (this is BitmapDrawable && bitmap != null && !bitmap.isRecycled) {
        bitmap
    } else {
        val w = intrinsicWidth.takeIf { it > 0 } ?: 256
        val h = intrinsicHeight.takeIf { it > 0 } ?: 256
        toBitmap(width = w.coerceAtMost(1440), height = h.coerceAtMost(1440))
    }
}.getOrNull()

private suspend fun GraphicsLayer.toSafeAndroidBitmap(): Bitmap? = runCatching {
    if (size.width <= 1 || size.height <= 1) return@runCatching null
    val raw = toImageBitmap().asAndroidBitmap()
    if (raw.isRecycled || raw.width <= 1 || raw.height <= 1) return@runCatching null
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU &&
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
        raw.config == Bitmap.Config.HARDWARE
    ) {
        raw.copy(Bitmap.Config.ARGB_8888, false)
    } else {
        raw
    }
}.getOrNull()

private enum class ScreenMorphPhase {
    IDLE,
    CAPTURING_NEXT,
    MORPHING
}

/**
 * True **two-frame combination** screen morph container:
 *
 * - Keeps the latest rendered frame of the current screen recorded into [prevLayer].
 * - The exact moment [routeKey] changes, freezes [prevLayer] (Screen A), records the new screen
 *   into [nextLayer] (Screen B) while holding [prevLayer] visible so Screen B never flashes early.
 * - Captures both bitmaps and blends Screen A directly into Screen B through [MorphImagePairCanvas]
 *   using the user's selected [MorphStyle], [intensity], and [durationMs].
 * - Completely zero-overhead when [morphStyle] is [MorphStyle.OFF].
 */
@Composable
fun LiquidScreenMorphContainer(
    routeKey: String?,
    morphStyle: MorphStyle,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    isTargetReady: Boolean = true,
    skipShaderForRoute: Boolean = false,
    intensity: Float = LocalMorphIntensity.current,
    durationMs: Int = LocalMorphDurationMs.current,
    content: @Composable () -> Unit
) {
    val activeStyleEnabled = enabled && morphStyle != MorphStyle.OFF
    val prevLayer = rememberGraphicsLayer()
    val nextLayer = rememberGraphicsLayer()
    val currentTargetReady by rememberUpdatedState(isTargetReady)

    var recordedRoute by remember { mutableStateOf<String?>(null) }
    var morphPhase by remember { mutableStateOf(ScreenMorphPhase.IDLE) }
    var transitionPrevBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var transitionNextBitmap by remember { mutableStateOf<Bitmap?>(null) }
    val morphProgress = remember { Animatable(1f) }

    LaunchedEffect(routeKey, activeStyleEnabled, skipShaderForRoute) {
        val prev = recordedRoute
        if (!activeStyleEnabled || skipShaderForRoute || prev == null || routeKey == null || prev == routeKey) {
            recordedRoute = routeKey
            morphPhase = ScreenMorphPhase.IDLE
            transitionPrevBitmap = null
            transitionNextBitmap = null
            morphProgress.snapTo(1f)
            return@LaunchedEffect
        }

        try {
            morphPhase = ScreenMorphPhase.CAPTURING_NEXT
            // Wait until NavHost removes the outgoing backstack entry (crucial when returning to Home),
            // so nextLayer records the real incoming screen instead of a second frame of the old screen.
            var waited = 0
            while (!currentTargetReady && waited < 18) {
                withFrameNanos { }
                waited++
            }
            // Wait two more frames after target is on top so layout & draw complete cleanly into nextLayer.
            withFrameNanos { }
            withFrameNanos { }

            val bmpA = withTimeoutOrNull(350) { prevLayer.toSafeAndroidBitmap() }
            var bmpB = withTimeoutOrNull(350) { nextLayer.toSafeAndroidBitmap() }

            // If readable software frames look identical, give the incoming screen up to 4 more frames to paint.
            var retries = 0
            while (bmpA != null && bmpB != null && areBitmapsEffectivelyIdentical(bmpA, bmpB) && retries < 4) {
                withFrameNanos { }
                bmpB = withTimeoutOrNull(200) { nextLayer.toSafeAndroidBitmap() }
                retries++
            }

            if (bmpA != null && bmpB != null) {
                transitionPrevBitmap = bmpA
                transitionNextBitmap = bmpB
                morphPhase = ScreenMorphPhase.MORPHING
                morphProgress.snapTo(0f)
                morphProgress.animateTo(
                    targetValue = 1f,
                    animationSpec = tween(
                        durationMillis = durationMs.coerceIn(MorphStyle.MIN_DURATION_MS, MorphStyle.MAX_DURATION_MS),
                        easing = LinearEasing
                    )
                )
            }
        } finally {
            recordedRoute = routeKey
            morphPhase = ScreenMorphPhase.IDLE
            transitionPrevBitmap = null
            transitionNextBitmap = null
            morphProgress.snapTo(1f)
        }
    }

    val holdPrevLayer = activeStyleEnabled &&
        !skipShaderForRoute &&
        recordedRoute != null &&
        routeKey != recordedRoute &&
        morphPhase != ScreenMorphPhase.MORPHING

    Box(modifier = modifier) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .drawWithContent {
                    if (!activeStyleEnabled || skipShaderForRoute) {
                        drawContent()
                        return@drawWithContent
                    }
                    when {
                        morphPhase == ScreenMorphPhase.MORPHING -> {
                            // Keep incoming screen drawn underneath while overlay blends both frames.
                            drawContent()
                        }
                        holdPrevLayer || morphPhase == ScreenMorphPhase.CAPTURING_NEXT -> {
                            // Freeze prevLayer (Screen A), capture Screen B into nextLayer offscreen.
                            nextLayer.record {
                                this@drawWithContent.drawContent()
                            }
                            drawLayer(prevLayer)
                        }
                        else -> {
                            // Normal settled frame: record Screen A continuously so it's ready before navigation.
                            prevLayer.record {
                                this@drawWithContent.drawContent()
                            }
                            drawLayer(prevLayer)
                        }
                    }
                }
        ) {
            content()
        }

        val bmpA = transitionPrevBitmap
        val bmpB = transitionNextBitmap
        if (activeStyleEnabled &&
            morphPhase == ScreenMorphPhase.MORPHING &&
            bmpA != null &&
            bmpB != null &&
            morphProgress.value < 0.999f
        ) {
            MorphImagePairCanvas(
                prevBitmap = bmpA,
                nextBitmap = bmpB,
                progress = LiquidMorphMath.easeInOutCubic(morphProgress.value),
                morphStyle = morphStyle,
                intensity = intensity,
                modifier = Modifier.fillMaxSize()
            )
        }
    }
}

private fun areBitmapsEffectivelyIdentical(a: Bitmap, b: Bitmap): Boolean {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
        (a.config == Bitmap.Config.HARDWARE || b.config == Bitmap.Config.HARDWARE)
    ) {
        return false
    }
    if (a.isRecycled || b.isRecycled || a.width != b.width || a.height != b.height) return false
    return runCatching {
        val xs = intArrayOf(a.width / 5, a.width / 2, (a.width * 4) / 5)
        val ys = intArrayOf(a.height / 5, a.height / 2, (a.height * 4) / 5)
        for (x in xs) {
            for (y in ys) {
                if (a.getPixel(x, y) != b.getPixel(x, y)) return@runCatching false
            }
        }
        true
    }.getOrDefault(false)
}
