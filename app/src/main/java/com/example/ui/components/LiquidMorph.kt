package com.example.ui.components

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.os.Build
import android.os.SystemClock
import androidx.annotation.RequiresApi
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.changedToDown
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import coil.imageLoader
import coil.request.CachePolicy
import coil.request.ImageRequest
import coil.request.SuccessResult
import coil.size.Precision
import com.example.util.LocalIsTv
import coil.size.Scale
import coil.size.Size
import com.example.R
import com.example.data.local.MorphPage
import com.example.data.local.MorphStyle
import com.example.ui.theme.AniLabCard
import com.example.ui.theme.AniLabSurface
import com.example.util.AniLabPerfConfig
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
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
    morphStyle: MorphStyle = LocalMorphStyle.current,
    showEdgeGlow: Boolean = LocalMorphEdgeGlowEnabled.current,
    fallbackKeyOrUrl: String? = null,
    preMorphDelayMs: Long = 1000L
) {
    val context = LocalContext.current
    val perfSignature = LocalPerfSignature.current
    val reduceAnimations = LocalReduceAnimations.current
    val isTv = LocalIsTv.current
    val disabledPages = LocalMorphDisabledPages.current
    val posterMorphAllowed = MorphPage.DETAIL_POSTERS.tag !in disabledPages
    val resolvedKey = posterKeyOrUrl.trim()

    var currentFrame by remember { mutableStateOf<LoadedPosterFrame?>(null) }
    var previousFrame by remember { mutableStateOf<LoadedPosterFrame?>(null) }
    var morphActive by remember { mutableStateOf(false) }
    val morphProgress = remember { Animatable(1f) }

    val candidates = remember(resolvedKey, fallbackKeyOrUrl) {
        val raw = buildList {
            if (resolvedKey.isNotEmpty()) {
                add(resolvedKey)
                PosterResolver.fallbackUrlFor(resolvedKey)?.let(::add)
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

    LaunchedEffect(candidates, targetWidthPx, targetHeightPx, scale, precision, perfSignature, reduceAnimations, morphStyle, durationMs, isTv) {
        if (candidates.isEmpty()) return@LaunchedEffect
        val primaryKey = candidates.first()
        if (currentFrame?.key == primaryKey) return@LaunchedEffect

        val useOriginal = AniLabPerfConfig.isOriginalPosterQuality()
        val scaledWidth = AniLabPerfConfig.scaledPx(targetWidthPx)
        val scaledHeight = AniLabPerfConfig.scaledPx(targetHeightPx)
        val useRgb565 = AniLabPerfConfig.shouldUseRgb565() && !isTv
        val allowHardware = !isTv && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            AniLabPerfConfig.shouldUseHardwareBitmaps()

        var loadedKey: String? = null
        var loadedDrawable: Drawable? = null
        for (candidate in candidates) {
            if (currentFrame?.key == candidate) return@LaunchedEffect
            val imageData = PosterResolver.resolveImageData(candidate)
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
            val req = ImageRequest.Builder(context)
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
                .build()
            val result = context.imageLoader.execute(req)
            if (result is SuccessResult) {
                loadedKey = candidate
                loadedDrawable = result.drawable
                break
            } else if (!PosterResolver.isRemoteUrl(candidate) && result.drawable != null) {
                loadedKey = candidate
                loadedDrawable = result.drawable
                break
            } else {
                PosterResolver.markImageFailed(candidate)
            }
        }
        val finalKey = loadedKey ?: return@LaunchedEffect
        val nextBitmap = loadedDrawable?.toSafeBitmap() ?: return@LaunchedEffect
        val existing = currentFrame

        val useShaderMorph = existing != null &&
            morphStyle != MorphStyle.OFF &&
            posterMorphAllowed &&
            LiquidMorphMath.shouldMorphImageChange(existing.key, finalKey) &&
            !reduceAnimations
        val useSmoothTransform = existing != null &&
            !useShaderMorph &&
            LiquidMorphMath.shouldMorphImageChange(existing.key, finalKey) &&
            !reduceAnimations

        if (useShaderMorph || useSmoothTransform) {
            try {
                morphProgress.snapTo(0f)
                previousFrame = existing
                currentFrame = LoadedPosterFrame(finalKey, nextBitmap)
                morphActive = true
                if (preMorphDelayMs > 0L) {
                    kotlinx.coroutines.delay(preMorphDelayMs)
                }
                morphProgress.animateTo(
                    targetValue = 1f,
                    animationSpec = if (useShaderMorph) {
                        tween(
                            durationMillis = durationMs.coerceIn(MorphStyle.MIN_DURATION_MS, MorphStyle.MAX_DURATION_MS),
                            easing = LinearEasing
                        )
                    } else {
                        tween(
                            durationMillis = 900,
                            easing = CubicBezierEasing(0.37f, 0f, 0.63f, 1f)
                        )
                    }
                )
            } finally {
                morphActive = false
                previousFrame = null
            }
        } else {
            previousFrame = null
            currentFrame = LoadedPosterFrame(finalKey, nextBitmap)
            morphActive = false
            morphProgress.snapTo(1f)
        }
    }

    val activePrev = previousFrame
    val activeCurr = currentFrame
    val showShaderMorph = morphActive && activePrev != null && morphStyle != MorphStyle.OFF && posterMorphAllowed && morphProgress.value < 0.999f
    val showSmoothTransform = morphActive && activePrev != null && !(morphStyle != MorphStyle.OFF && posterMorphAllowed)

    Box(modifier = modifier.clipToBounds().background(AniLabCard)) {
        when {
            activeCurr == null -> {
                Box(modifier = Modifier.fillMaxSize().background(AniLabCard))
            }
            showShaderMorph && activePrev != null -> {
                MorphImagePairCanvas(
                    prevBitmap = activePrev.bitmap,
                    nextBitmap = activeCurr.bitmap,
                    progress = LiquidMorphMath.easeInOutCubic(morphProgress.value),
                    morphStyle = morphStyle,
                    intensity = intensity,
                    showEdgeGlow = showEdgeGlow,
                    modifier = Modifier.fillMaxSize()
                )
            }
            showSmoothTransform && activePrev != null -> {
                SmoothTransformImagePair(
                    prevBitmap = activePrev.bitmap,
                    nextBitmap = activeCurr.bitmap,
                    progressProvider = { morphProgress.value },
                    contentDescription = contentDescription,
                    contentScale = contentScale,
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
    showEdgeGlow: Boolean = false,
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
            showEdgeGlow = showEdgeGlow,
            modifier = modifier
        )
    } else {
        val prevImage = remember(prevBitmap) { prevBitmap.asImageBitmap() }
        val nextImage = remember(nextBitmap) { nextBitmap.asImageBitmap() }
        UnifiedMorphCanvas(
            prevImage = prevImage,
            nextImage = nextImage,
            progress = progress,
            morphStyle = morphStyle,
            intensity = intensity,
            showEdgeGlow = showEdgeGlow,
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
    showEdgeGlow: Boolean,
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
        UnifiedMorphCanvas(
            prevImage = prevImage,
            nextImage = nextImage,
            progress = progress,
            morphStyle = morphStyle,
            intensity = intensity,
            showEdgeGlow = showEdgeGlow,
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
        shader.setFloatUniform("uGlowEnabled", if (showEdgeGlow) 1f else 0f)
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
 * - The exact moment [routeKey] changes, freezes [prevLayer] (Screen A), attaches and records
 *   the new screen into [nextLayer] (Screen B) underneath an opaque cover so Screen B never flashes
 *   early while guaranteeing RenderThread rasterizes [nextLayer] before capture.
 * - Captures both bitmaps and blends Screen A directly into Screen B through [MorphImagePairCanvas].
 * - Any touch or swipe immediately cancels an active capture/morph without consuming the pointer event,
 *   and edge-swipe / active-pointer navigation skips launching the morph cleanly.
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
    showEdgeGlow: Boolean = LocalMorphEdgeGlowEnabled.current,
    disabledPages: Set<String> = emptySet(),
    content: @Composable () -> Unit
) {
    val activeStyleEnabled = enabled && morphStyle != MorphStyle.OFF
    val prevLayer = rememberGraphicsLayer()
    val nextLayer = rememberGraphicsLayer()
    val currentTargetReady by rememberUpdatedState(isTargetReady)
    val latestRouteKey by rememberUpdatedState(routeKey)
    val latestDurationMs by rememberUpdatedState(durationMs)
    val latestStyle by rememberUpdatedState(morphStyle)
    val latestDisabledPages by rememberUpdatedState(disabledPages)
    val scope = rememberCoroutineScope()

    var recordedRoute by remember { mutableStateOf<String?>(null) }
    var morphPhase by remember { mutableStateOf(ScreenMorphPhase.IDLE) }
    var transitionPrevBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var transitionNextBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var activeMorphJob by remember { mutableStateOf<Job?>(null) }
    var isPointerDown by remember { mutableStateOf(false) }
    var lastEdgeSwipeReleaseMs by remember { mutableLongStateOf(0L) }
    var captureTick by remember { mutableIntStateOf(0) }
    var prevLayerHasFrame by remember { mutableStateOf(false) }
    val nextLayerRecordedTick = remember { intArrayOf(0) }
    val morphProgress = remember { Animatable(1f) }

    val cancelActiveMorph: () -> Unit = remember(scope, morphProgress) {
        {
            activeMorphJob?.cancel()
            activeMorphJob = null
            recordedRoute = latestRouteKey
            morphPhase = ScreenMorphPhase.IDLE
            transitionPrevBitmap = null
            transitionNextBitmap = null
            scope.launch { morphProgress.snapTo(1f) }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            activeMorphJob?.cancel()
            activeMorphJob = null
        }
    }

    LaunchedEffect(routeKey, activeStyleEnabled, skipShaderForRoute) {
        val prev = recordedRoute
        if (!activeStyleEnabled || skipShaderForRoute || prev == null || routeKey == null || prev == routeKey) {
            activeMorphJob?.cancel()
            activeMorphJob = null
            recordedRoute = routeKey
            morphPhase = ScreenMorphPhase.IDLE
            transitionPrevBitmap = null
            transitionNextBitmap = null
            morphProgress.snapTo(1f)
            return@LaunchedEffect
        }

        // Smart swipe handling: skip morphing if the user is actively pressing/swiping
        // (e.g., predictive back swipe from Details -> Home) or just released an edge swipe.
        // Also respect per-page morph toggles.
        val nowMs = SystemClock.uptimeMillis()
        val swipeInProgress = isPointerDown || (nowMs - lastEdgeSwipeReleaseMs) in 0L..260L
        val allowedByPageToggle = MorphPage.isEnabledForTransition(prev, routeKey, latestDisabledPages)
        if (swipeInProgress || !prevLayerHasFrame || !allowedByPageToggle) {
            activeMorphJob?.cancel()
            activeMorphJob = null
            recordedRoute = routeKey
            morphPhase = ScreenMorphPhase.IDLE
            transitionPrevBitmap = null
            transitionNextBitmap = null
            morphProgress.snapTo(1f)
            return@LaunchedEffect
        }

        activeMorphJob?.cancel()
        val targetRoute = routeKey
        lateinit var job: Job
        job = scope.launch {
            try {
                morphPhase = ScreenMorphPhase.CAPTURING_NEXT
                // Snapshot outgoing Screen A right away while prevLayer is frozen and untouched.
                val bmpA = withTimeoutOrNull(450) { prevLayer.toSafeAndroidBitmap() }
                if (bmpA == null || isPointerDown) return@launch

                // Wait until NavHost removes the outgoing backstack entry (crucial for Detail -> Home).
                var waited = 0
                while (!currentTargetReady && waited < 24) {
                    if (isPointerDown) return@launch
                    withFrameNanos { }
                    waited++
                }

                // Force nextLayer to re-record the settled incoming screen and verify draw executed.
                val requiredTick = captureTick + 1
                captureTick = requiredTick
                var drawWait = 0
                while (nextLayerRecordedTick[0] < requiredTick && drawWait < 8) {
                    if (isPointerDown) return@launch
                    withFrameNanos { }
                    drawWait++
                }
                // Let RenderThread rasterize full incoming content (prevents blank/dark Home frames).
                withFrameNanos { }
                withFrameNanos { }
                withFrameNanos { }
                if (isPointerDown) return@launch

                var bmpB = withTimeoutOrNull(450) { nextLayer.toSafeAndroidBitmap() }

                // If readable software frames look identical or uniform dark/blank, retry a few frames.
                var retries = 0
                while (bmpB != null &&
                    (areBitmapsEffectivelyIdentical(bmpA, bmpB) || isBitmapMostlyUniform(bmpB)) &&
                    retries < 6
                ) {
                    if (isPointerDown) return@launch
                    val retryTick = captureTick + 1
                    captureTick = retryTick
                    withFrameNanos { }
                    withFrameNanos { }
                    bmpB = withTimeoutOrNull(300) { nextLayer.toSafeAndroidBitmap() }
                    retries++
                }

                // Never morph into a uniform black/gray blank frame.
                if (bmpB != null && !isBitmapMostlyUniform(bmpB) && !isPointerDown && latestStyle != MorphStyle.OFF) {
                    transitionPrevBitmap = bmpA
                    transitionNextBitmap = bmpB
                    morphPhase = ScreenMorphPhase.MORPHING
                    morphProgress.snapTo(0f)
                    morphProgress.animateTo(
                        targetValue = 1f,
                        animationSpec = tween(
                            durationMillis = latestDurationMs.coerceIn(
                                MorphStyle.MIN_DURATION_MS,
                                MorphStyle.MAX_DURATION_MS
                            ),
                            easing = LinearEasing
                        )
                    )
                }
            } finally {
                if (activeMorphJob === job) {
                    activeMorphJob = null
                    recordedRoute = targetRoute
                    morphPhase = ScreenMorphPhase.IDLE
                    transitionPrevBitmap = null
                    transitionNextBitmap = null
                    morphProgress.snapTo(1f)
                }
            }
        }
        activeMorphJob = job
    }

    val transitionAllowed = recordedRoute == null ||
        routeKey == recordedRoute ||
        MorphPage.isEnabledForTransition(recordedRoute, routeKey, disabledPages)

    val holdPrevLayer = activeStyleEnabled &&
        !skipShaderForRoute &&
        transitionAllowed &&
        recordedRoute != null &&
        routeKey != recordedRoute &&
        prevLayerHasFrame &&
        morphPhase != ScreenMorphPhase.MORPHING

    Box(
        modifier = modifier.pointerInput(activeStyleEnabled, skipShaderForRoute) {
            if (!activeStyleEnabled || skipShaderForRoute) return@pointerInput
            val edgeZonePx = 40.dp.toPx()
            val touchSlop = viewConfiguration.touchSlop
            var dragStartX: Float? = null
            var dragStartY: Float? = null
            var edgeSwipeDetected = false
            awaitPointerEventScope {
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    val changes = event.changes
                    val anyPressed = changes.any { it.pressed }
                    val freshDown = changes.any { it.changedToDown() }
                    val firstPressed = changes.firstOrNull { it.pressed }

                    if (freshDown && firstPressed != null) {
                        dragStartX = firstPressed.position.x
                        dragStartY = firstPressed.position.y
                        edgeSwipeDetected = false
                    } else if (anyPressed && firstPressed != null && dragStartX != null && dragStartY != null) {
                        val startX = dragStartX!!
                        val startY = dragStartY!!
                        val dx = firstPressed.position.x - startX
                        val dy = firstPressed.position.y - startY
                        val startedAtEdge = startX <= edgeZonePx || startX >= size.width - edgeZonePx
                        if (startedAtEdge && abs(dx) > touchSlop && abs(dx) > abs(dy) * 1.2f) {
                            edgeSwipeDetected = true
                        }
                    }

                    isPointerDown = anyPressed
                    if (!anyPressed) {
                        if (edgeSwipeDetected) {
                            lastEdgeSwipeReleaseMs = SystemClock.uptimeMillis()
                        }
                        dragStartX = null
                        dragStartY = null
                        edgeSwipeDetected = false
                    }

                    // Observe-only cancel: never consumes the event so touches/swipes pass straight through.
                    val userInteractedDuringMorph = morphPhase != ScreenMorphPhase.IDLE &&
                        (freshDown || (anyPressed && changes.any { it.positionChanged() }))
                    if (userInteractedDuringMorph) {
                        cancelActiveMorph()
                    }
                }
            }
        }
    ) {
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
                            // Keep incoming screen live underneath while overlay blends both frames.
                            drawContent()
                        }
                        holdPrevLayer || morphPhase == ScreenMorphPhase.CAPTURING_NEXT -> {
                            // Read captureTick so Compose re-records nextLayer deterministically after target is ready.
                            val activeTick = captureTick
                            nextLayer.record {
                                drawRect(color = AniLabSurface)
                                this@drawWithContent.drawContent()
                            }
                            nextLayerRecordedTick[0] = activeTick
                            // Attach nextLayer behind opaque prevLayer (never draw a bare dark rect in between).
                            drawLayer(nextLayer)
                            drawLayer(prevLayer)
                        }
                        else -> {
                            // Normal settled frame: record opaque Screen A continuously so it's ready before navigation.
                            prevLayer.record {
                                drawRect(color = AniLabSurface)
                                this@drawWithContent.drawContent()
                            }
                            prevLayerHasFrame = true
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
                showEdgeGlow = showEdgeGlow,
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

private fun isBitmapMostlyUniform(bitmap: Bitmap): Boolean {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && bitmap.config == Bitmap.Config.HARDWARE) {
        return false
    }
    if (bitmap.isRecycled || bitmap.width <= 1 || bitmap.height <= 1) return true
    return runCatching {
        val sample = bitmap.getPixel(bitmap.width / 2, bitmap.height / 2)
        val xs = intArrayOf(bitmap.width / 6, bitmap.width / 3, bitmap.width / 2, (bitmap.width * 2) / 3, (bitmap.width * 5) / 6)
        val ys = intArrayOf(bitmap.height / 6, bitmap.height / 3, bitmap.height / 2, (bitmap.height * 2) / 3, (bitmap.height * 5) / 6)
        var sameCount = 0
        var total = 0
        for (x in xs) {
            for (y in ys) {
                total++
                if (bitmap.getPixel(x, y) == sample) sameCount++
            }
        }
        sameCount >= total - 1
    }.getOrDefault(false)
}
