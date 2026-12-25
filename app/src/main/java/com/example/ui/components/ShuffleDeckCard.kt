package com.example.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.platform.ViewConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.size.Precision
import coil.size.Scale
import com.example.data.model.AnimeItem
import com.example.ui.theme.AniLabBorder
import com.example.ui.theme.AniLabCard
import com.example.ui.theme.AniLabCardElevated
import com.example.ui.theme.AniLabRed
import com.example.ui.theme.AniLabSurface
import com.example.ui.theme.AniLabTextSecondary
import com.example.ui.viewmodel.ShuffleSessionState
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random

private val DeckCardShape = RoundedCornerShape(20.dp)
private val DeckPillShape = RoundedCornerShape(100.dp)
private val DeckGreenAccent = Color(0xFF22C55E)
private val DeckSkipAccent = Color(0xFFEF4444)

/**
 * Compact icon-only floating Shuffle button on the right side of HomeScreen.
 * Clicking it opens [ShuffleDeckOverlay] with summon opening animations and rarity badges.
 */
@Composable
fun ShuffleFloatingButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = AniLabRed,
        shadowElevation = 8.dp,
        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.22f)),
        modifier = modifier
            .minimumInteractiveComponentSize()
            .size(54.dp)
            .semantics { contentDescription = "Open anime shuffle deck" }
            .testTag("home_shuffle_fab")
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.fillMaxSize()
        ) {
            ShuffleDiceIcon(
                color = Color.White,
                modifier = Modifier.size(24.dp)
            )
        }
    }
}

/**
 * Gacha/Summon-style Shuffle overlay sized to sit strictly ABOVE the bottom navigation menu:
 * - Randomly picks a non-Hentai genre and fetches fresh anime while playing an opening animation
 * - Assigns rarity tier based on rating (Legendary, Platinum, Epic, Rare, Common) with glowing art
 * - Rotated stacked peeking cards behind the top card
 * - Swipe left to Skip, swipe right (or tap Save) to save in Watchlist WITH its rarity title
 * - Tap revealed card to open Details (no Watch button clutter)
 */
@Composable
fun ShuffleDeckOverlay(
    session: ShuffleSessionState,
    fallbackPool: List<AnimeItem>,
    availableGenres: List<String>,
    watchlistIds: Set<String>,
    onFetchRandomGenre: suspend (List<String>) -> Pair<String, List<AnimeItem>>?,
    onUpdateDeck: (String, List<AnimeItem>) -> Unit,
    onOpeningCompleted: () -> Unit,
    onAdvance: () -> Unit,
    onUndo: () -> Boolean,
    onReshuffle: () -> Unit,
    onAnimeClick: (AnimeItem, ShuffleRarity) -> Unit,
    onSaveWithRarity: (AnimeItem, String) -> Unit,
    onRemoveWatchlist: (AnimeItem) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier
) {
    BackHandler(enabled = true, onBack = onClose)

    val safeFallbackPool = remember(fallbackPool) {
        fallbackPool.filter(::isSafeNonRxAnime).shuffled(Random(System.currentTimeMillis()))
    }
    if (session.deck.isEmpty() && safeFallbackPool.isEmpty() && availableGenres.none(::isSafeShuffleGenre)) {
        LaunchedEffect(Unit) { onClose() }
        return
    }

    val context = LocalContext.current
    val reduceAnimations = LocalReduceAnimations.current
    val bottomChromePadding = LocalBottomChromePadding.current

    val deck = session.deck.ifEmpty { safeFallbackPool }
    val currentGenre = session.currentGenre
    val history = session.history

    var isFetchingGenre by remember { mutableStateOf(false) }
    var summonLabel by remember { mutableStateOf("Opening your anime...") }
    var isOpening by remember { mutableStateOf(session.shouldPlayOpening && !reduceAnimations) }

    val flipRotation = remember { Animatable(0f) }
    val offsetX = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()

    val safeIndex = if (deck.isNotEmpty()) session.currentIndex.mod(deck.size) else 0
    val topAnime = deck.getOrNull(safeIndex)
    val topRarity = remember(topAnime?.id, topAnime?.rating) {
        ShuffleRarity.fromRating(topAnime?.rating ?: 0.0)
    }
    val isInWatchlist = topAnime != null && topAnime.id in watchlistIds

    val density = LocalDensity.current
    val baseViewConfig = LocalViewConfiguration.current
    val cardViewConfig = remember(baseViewConfig, density) {
        object : ViewConfiguration by baseViewConfig {
            override val touchSlop: Float
                get() = with(density) { 8.dp.toPx() }
        }
    }

    // Continuous monotonic clock — never jumps, pauses, or resets like a looping GIF
    val timeSec = rememberContinuousTimeSec(paused = reduceAnimations)

    suspend fun triggerRandomGenreFetch(labelOverride: String? = null) {
        isFetchingGenre = true
        summonLabel = labelOverride ?: "Picking a random genre..."
        val fetched = runCatching { onFetchRandomGenre(availableGenres) }.getOrNull()
        if (fetched != null && fetched.second.isNotEmpty()) {
            val (genre, items) = fetched
            val clean = items.filter(::isSafeNonRxAnime)
            if (clean.isNotEmpty()) {
                val merged = (clean + safeFallbackPool.shuffled()).distinctBy { item ->
                    val malId = item.malId
                    if (malId != null && malId > 0) "mal:$malId" else "id:${item.id}"
                }
                onUpdateDeck(genre, merged)
                summonLabel = "Found $genre!"
            }
        }
        isFetchingGenre = false
    }

    // Only play the opening animation & random genre fetch when opening fresh or reshuffling.
    // Returning from DetailScreen keeps shouldPlayOpening = false so the exact card stays put.
    // Keying only on summonTrigger ensures onOpeningCompleted() never cancels the flip spring or fetch job.
    LaunchedEffect(session.summonTrigger) {
        offsetX.snapTo(0f)
        if (!session.shouldPlayOpening) {
            isOpening = false
            flipRotation.snapTo(0f)
            return@LaunchedEffect
        }
        if (reduceAnimations) {
            isOpening = false
            flipRotation.snapTo(0f)
            val label = if (session.summonTrigger <= 1) null else "Opening again..."
            triggerRandomGenreFetch(label)
            onOpeningCompleted()
            return@LaunchedEffect
        }
        isOpening = true
        flipRotation.snapTo(0f)
        summonLabel = if (session.summonTrigger <= 1) "Opening your anime..." else "Opening again..."
        val fetchJob = launch { triggerRandomGenreFetch(summonLabel) }
        delay(680L)
        if (fetchJob.isActive) {
            delay(420L)
        }
        // 3D flip reveal into actual poster
        flipRotation.animateTo(
            targetValue = 90f,
            animationSpec = tween(durationMillis = 180, easing = LinearEasing)
        )
        isOpening = false
        onOpeningCompleted()
        flipRotation.snapTo(-90f)
        flipRotation.animateTo(
            targetValue = 0f,
            animationSpec = spring(
                dampingRatio = Spring.DampingRatioMediumBouncy,
                stiffness = Spring.StiffnessMediumLow
            )
        )
    }

    fun skipOpeningToReveal() {
        if (!isOpening) return
        scope.launch {
            isOpening = false
            onOpeningCompleted()
            flipRotation.snapTo(0f)
        }
    }

    fun saveCurrentWithToast(anime: AnimeItem) {
        val rarity = ShuffleRarity.fromRating(anime.rating)
        onSaveWithRarity(anime, rarity.title)
        android.widget.Toast.makeText(
            context,
            "Saved as ★ ${rarity.title}",
            android.widget.Toast.LENGTH_SHORT
        ).show()
    }

    fun performSwipeOut(direction: Float, addToWatchlist: Boolean, widthPx: Float) {
        val targetAnime = deck.getOrNull(safeIndex) ?: return
        val alreadyListed = targetAnime.id in watchlistIds
        scope.launch {
            val exitX = if (widthPx > 0f) widthPx * 1.25f * direction else 800f * direction
            offsetX.animateTo(
                targetValue = exitX,
                animationSpec = tween(durationMillis = 220)
            )
            if (addToWatchlist && !alreadyListed) {
                saveCurrentWithToast(targetAnime)
            }
            onAdvance()
            offsetX.snapTo(0f)
        }
    }

    fun performUndo() {
        if (history.isEmpty() || isOpening) return
        if (!onUndo()) return
        scope.launch {
            offsetX.snapTo(-with(density) { 100.dp.toPx() })
            offsetX.animateTo(
                targetValue = 0f,
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioMediumBouncy,
                    stiffness = Spring.StiffnessMediumLow
                )
            )
        }
    }

    fun performReshuffle() {
        if (isFetchingGenre) return
        onReshuffle()
    }

    fun openAnimeDetail(anime: AnimeItem, rarity: ShuffleRarity) {
        ShufflePreviewRegistry.markOpenedFromShuffle(anime.id, rarity.title)
        onAnimeClick(anime, rarity)
    }

    // Reserve exact bottomChromePadding so Home / Schedule / My List / Profile menu stays visible!
    Box(
        modifier = modifier
            .fillMaxSize()
            .padding(bottom = bottomChromePadding)
            .background(AniLabSurface.copy(alpha = 0.96f))
            .clickable(enabled = false) {}
            .testTag("shuffle_deck_overlay")
    ) {
        // Ambient starburst rays, orbital rings & sparkles colored by rarity
        ShuffleEnergyBackdrop(
            rarity = topRarity,
            timeSec = timeSec,
            intensity = if (isOpening) 1.0f else 0.88f,
            modifier = Modifier.fillMaxSize()
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .padding(horizontal = 18.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // Top bar: Genre pill / Counter / Close
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 520.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Surface(
                        shape = DeckPillShape,
                        color = Color(0xCC11131A),
                        border = BorderStroke(1.dp, topRarity.primaryColor.copy(alpha = 0.5f))
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 11.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            ShuffleDiceIcon(
                                color = topRarity.primaryColor,
                                modifier = Modifier.size(14.dp)
                            )
                            Text(
                                text = currentGenre ?: "Random",
                                color = Color.White,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1
                            )
                        }
                    }

                    if (deck.size > 1 && !isOpening) {
                        Surface(
                            shape = DeckPillShape,
                            color = AniLabCard.copy(alpha = 0.85f),
                            border = BorderStroke(1.dp, AniLabBorder)
                        ) {
                            Text(
                                text = "${safeIndex + 1}/${deck.size}",
                                color = AniLabTextSecondary,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp)
                            )
                        }
                    }
                }

                Surface(
                    onClick = onClose,
                    shape = CircleShape,
                    color = AniLabCard.copy(alpha = 0.9f),
                    border = BorderStroke(1.dp, AniLabBorder),
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .size(48.dp)
                        .semantics { contentDescription = "Close shuffle" }
                        .testTag("shuffle_overlay_close_button")
                ) {
                    Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(6.dp))

            // Floating status / rarity header pill matching the reference screenshots
            if (isOpening) {
                OpeningStatusPill(
                    label = if (isFetchingGenre && currentGenre != null) {
                        "Opening $currentGenre..."
                    } else {
                        summonLabel
                    },
                    accentColor = topRarity.primaryColor
                )
            } else {
                RarityBadgePill(rarity = topRarity, compact = false)
            }

            Spacer(modifier = Modifier.height(10.dp))

            // Compact stacked rotated card area positioned high so everything fits above bottom bar
            CompositionLocalProvider(LocalViewConfiguration provides cardViewConfig) {
                BoxWithConstraints(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .widthIn(max = 360.dp),
                    contentAlignment = Alignment.Center
                ) {
                    val containerWidthPx = with(density) { maxWidth.toPx() }.coerceAtLeast(1f)
                    val cardHeight = (maxHeight - 24.dp).coerceIn(190.dp, 330.dp)
                    val cardWidth = (cardHeight * 0.69f).coerceAtMost(maxWidth - 36.dp)
                    val cardWidthPx = with(density) { cardWidth.toPx() }.coerceAtLeast(1f)
                    val thresholdPx = cardWidthPx * 0.30f
                    val progress = (abs(offsetX.value) / thresholdPx).coerceIn(0f, 1f)

                    if (isOpening) {
                        MysterySummonCard(
                            rarity = topRarity,
                            showMysteryRarity = !isFetchingGenre || deck.isNotEmpty(),
                            timeSec = timeSec,
                            modifier = Modifier
                                .width(cardWidth)
                                .height(cardHeight)
                                .graphicsLayer {
                                    rotationY = flipRotation.value
                                    rotationZ = 4.2f * sin(timeSec * 2.3f)
                                    cameraDistance = 14f * density.density
                                }
                                .clickable { skipOpeningToReveal() }
                                .testTag("shuffle_mystery_card")
                        )
                    } else if (topAnime != null) {
                        // Rotated peeking background cards for clear glimpse of next cards
                        val peekLayers = if (deck.size >= 3) 2 else if (deck.size == 2) 1 else 0
                        for (layer in peekLayers downTo 1) {
                            val peekAnime = deck[(safeIndex + layer).mod(deck.size)]
                            val peekRarity = ShuffleRarity.fromRating(peekAnime.rating)
                            val baseScale = if (layer == 1) 0.93f else 0.87f
                            val targetScale = if (layer == 1) 1.0f else 0.93f
                            val animatedScale = baseScale + (targetScale - baseScale) * progress

                            val baseOffsetX = if (layer == 1) 20.dp else (-20).dp
                            val targetOffsetX = if (layer == 1) 0.dp else 20.dp
                            val animatedOffsetX = baseOffsetX + (targetOffsetX - baseOffsetX) * progress

                            val baseOffsetY = if (layer == 1) 8.dp else 14.dp
                            val targetOffsetY = if (layer == 1) 0.dp else 8.dp
                            val animatedOffsetY = baseOffsetY + (targetOffsetY - baseOffsetY) * progress

                            val baseRot = if (layer == 1) 6.5f else -7.5f
                            val targetRot = if (layer == 1) 0f else 6.5f
                            val animatedRot = baseRot + (targetRot - baseRot) * progress

                            val peekAlpha = if (layer == 1) 0.80f + 0.20f * progress else 0.56f + 0.24f * progress

                            key("peek_${peekAnime.id}_$layer") {
                                Box(
                                    modifier = Modifier
                                        .width(cardWidth)
                                        .height(cardHeight)
                                        .offset(x = animatedOffsetX, y = animatedOffsetY)
                                        .scale(animatedScale)
                                        .rotate(animatedRot)
                                        .alpha(peekAlpha)
                                        .clip(DeckCardShape)
                                        .background(AniLabCard)
                                        .border(
                                            width = 1.5.dp,
                                            color = peekRarity.primaryColor.copy(alpha = 0.55f),
                                            shape = DeckCardShape
                                        )
                                ) {
                                    AsyncPosterImage(
                                        posterKeyOrUrl = peekAnime.posterKey,
                                        fallbackKeyOrUrl = peekAnime.bannerKey.takeIf { it.isNotBlank() && it != peekAnime.posterKey },
                                        contentDescription = null,
                                        targetWidthPx = 420,
                                        targetHeightPx = 600,
                                        modifier = Modifier.fillMaxSize(),
                                        contentScale = ContentScale.Crop,
                                        scale = Scale.FILL,
                                        precision = Precision.INEXACT
                                    )
                                    Box(
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .background(Color.Black.copy(alpha = 0.24f))
                                    )
                                }
                            }
                        }

                        // Active revealed anime card with glowing rarity border
                        key("top_${topAnime.id}_$safeIndex") {
                            val dragFraction = (offsetX.value / containerWidthPx).coerceIn(-1.2f, 1.2f)
                            val skipStampAlpha = ((-offsetX.value) / thresholdPx).coerceIn(0f, 1f)
                            val saveStampAlpha = (offsetX.value / thresholdPx).coerceIn(0f, 1f)

                            val auraPulse = 0.78f + 0.22f * sin(timeSec * 1.85f)
                            Box(
                                modifier = Modifier
                                    .width(cardWidth)
                                    .height(cardHeight)
                                    .offset { IntOffset(offsetX.value.roundToInt(), 0) }
                                    .graphicsLayer {
                                        rotationY = flipRotation.value
                                        rotationZ = dragFraction * 13f
                                        cameraDistance = 14f * density.density
                                    }
                                    .drawBehind {
                                        val pad = 16.dp.toPx()
                                        drawRoundRect(
                                            brush = Brush.radialGradient(
                                                colors = listOf(
                                                    topRarity.glowColor.copy(alpha = 0.52f * auraPulse),
                                                    topRarity.primaryColor.copy(alpha = 0.24f * auraPulse),
                                                    Color.Transparent
                                                ),
                                                center = Offset(size.width / 2f, size.height / 2f),
                                                radius = size.maxDimension * 0.72f
                                            ),
                                            topLeft = Offset(-pad, -pad),
                                            size = Size(size.width + pad * 2f, size.height + pad * 2f),
                                            cornerRadius = CornerRadius(30.dp.toPx(), 30.dp.toPx())
                                        )
                                    }
                                    .clip(DeckCardShape)
                                    .background(AniLabCardElevated)
                                    .border(
                                        width = 2.8.dp,
                                        brush = topRarity.cardBorderBrush(),
                                        shape = DeckCardShape
                                    )
                                    .pointerInput(topAnime.id, safeIndex, cardWidthPx) {
                                        detectHorizontalDragGestures(
                                            onDragEnd = {
                                                when {
                                                    offsetX.value >= thresholdPx -> {
                                                        performSwipeOut(
                                                            direction = 1f,
                                                            addToWatchlist = true,
                                                            widthPx = cardWidthPx
                                                        )
                                                    }
                                                    offsetX.value <= -thresholdPx -> {
                                                        performSwipeOut(
                                                            direction = -1f,
                                                            addToWatchlist = false,
                                                            widthPx = cardWidthPx
                                                        )
                                                    }
                                                    else -> {
                                                        scope.launch {
                                                            offsetX.animateTo(
                                                                targetValue = 0f,
                                                                animationSpec = spring(
                                                                    dampingRatio = Spring.DampingRatioMediumBouncy,
                                                                    stiffness = Spring.StiffnessMedium
                                                                )
                                                            )
                                                        }
                                                    }
                                                }
                                            },
                                            onDragCancel = {
                                                scope.launch {
                                                    offsetX.animateTo(
                                                        targetValue = 0f,
                                                        animationSpec = spring(
                                                            dampingRatio = Spring.DampingRatioMediumBouncy,
                                                            stiffness = Spring.StiffnessMedium
                                                        )
                                                    )
                                                }
                                            },
                                            onHorizontalDrag = { change, dragAmount ->
                                                change.consume()
                                                scope.launch {
                                                    offsetX.snapTo(offsetX.value + dragAmount)
                                                }
                                            }
                                        )
                                    }
                                    .clickable { openAnimeDetail(topAnime, topRarity) }
                                    .testTag("shuffle_overlay_top_card")
                            ) {
                                AsyncPosterImage(
                                    posterKeyOrUrl = topAnime.posterKey,
                                    fallbackKeyOrUrl = topAnime.bannerKey.takeIf { it.isNotBlank() && it != topAnime.posterKey },
                                    contentDescription = topAnime.title,
                                    targetWidthPx = 600,
                                    targetHeightPx = 860,
                                    modifier = Modifier.fillMaxSize(),
                                    contentScale = ContentScale.Crop,
                                    scale = Scale.FILL,
                                    precision = Precision.INEXACT
                                )

                                // Top badges matching card settings (reverted PG-13 pill)
                                val showRating = LocalShowRatingBadge.current
                                val showHd = LocalShowHdBadge.current
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .align(Alignment.TopCenter)
                                        .padding(10.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.Top
                                ) {
                                    if (showRating && topAnime.ageRating.isNotBlank()) {
                                        PosterRatingBadge(text = topAnime.ageRating)
                                    } else {
                                        Spacer(modifier = Modifier.width(1.dp))
                                    }
                                    if (showHd && topAnime.quality.isNotBlank()) {
                                        PosterQualityBadge(text = topAnime.quality)
                                    }
                                }

                                // Right-swipe WATCHLIST stamp
                                if (saveStampAlpha > 0.04f) {
                                    Box(
                                        modifier = Modifier
                                            .align(Alignment.TopStart)
                                            .padding(14.dp)
                                            .rotate(-12f)
                                            .alpha(saveStampAlpha)
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(Color.Black.copy(alpha = 0.56f))
                                            .border(2.dp, DeckGreenAccent, RoundedCornerShape(8.dp))
                                            .padding(horizontal = 10.dp, vertical = 4.dp)
                                    ) {
                                        Text(
                                            text = if (isInWatchlist) "SAVED" else "WATCHLIST",
                                            color = DeckGreenAccent,
                                            fontSize = 13.sp,
                                            fontWeight = FontWeight.ExtraBold,
                                            letterSpacing = 0.8.sp
                                        )
                                    }
                                }

                                // Left-swipe SKIP stamp
                                if (skipStampAlpha > 0.04f) {
                                    Box(
                                        modifier = Modifier
                                            .align(Alignment.TopEnd)
                                            .padding(14.dp)
                                            .rotate(12f)
                                            .alpha(skipStampAlpha)
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(Color.Black.copy(alpha = 0.56f))
                                            .border(2.dp, DeckSkipAccent, RoundedCornerShape(8.dp))
                                            .padding(horizontal = 10.dp, vertical = 4.dp)
                                    ) {
                                        Text(
                                            text = "SKIP",
                                            color = DeckSkipAccent,
                                            fontSize = 13.sp,
                                            fontWeight = FontWeight.ExtraBold,
                                            letterSpacing = 0.8.sp
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            // Revealed Title, Genres & Rating line (matching screenshot 3!)
            if (topAnime != null && !isOpening) {
                Text(
                    text = topAnime.title,
                    style = MaterialTheme.typography.titleLarge.copy(
                        fontSize = 19.sp,
                        fontWeight = FontWeight.ExtraBold
                    ),
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 360.dp)
                        .clickable { openAnimeDetail(topAnime, topRarity) }
                )

                val displayGenres = topAnime.genres.filter(::isSafeShuffleGenre).take(3)
                if (displayGenres.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(6.dp))
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        displayGenres.forEach { genre ->
                            Box(
                                modifier = Modifier
                                    .clip(DeckPillShape)
                                    .background(Color.White.copy(alpha = 0.13f))
                                    .border(1.dp, Color.White.copy(alpha = 0.18f), DeckPillShape)
                                    .padding(horizontal = 10.dp, vertical = 3.dp)
                            ) {
                                Text(
                                    text = genre,
                                    color = Color.White.copy(alpha = 0.92f),
                                    fontSize = 10.5.sp,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                }

                val epCount = if (topAnime.totalEpisodes > 0) topAnime.totalEpisodes else topAnime.subEpisodes
                val statsLine = remember(topAnime.id, topAnime.rating, epCount) {
                    buildList {
                        if (topAnime.rating > 0.0) {
                            add("${String.format(Locale.US, "%.1f", topAnime.rating)}/10")
                        }
                        if (epCount > 0) {
                            add("$epCount Episodes")
                        }
                    }.joinToString("  |  ")
                }
                if (statsLine.isNotBlank()) {
                    Spacer(modifier = Modifier.height(5.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        if (topAnime.rating > 0.0) {
                            Icon(
                                imageVector = Icons.Rounded.Star,
                                contentDescription = null,
                                tint = topRarity.primaryColor,
                                modifier = Modifier.size(14.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                        }
                        Text(
                            text = statsLine,
                            color = Color.White.copy(alpha = 0.88f),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1
                        )
                    }
                }
            } else {
                Spacer(modifier = Modifier.height(48.dp))
            }

            Spacer(modifier = Modifier.height(10.dp))

            // Compact action bar (NO Watch / Watch Now button — tap the card to view Details!)
            val fallbackWidthPx = with(density) { 300.dp.toPx() }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 360.dp)
                    .padding(bottom = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp, Alignment.CenterHorizontally)
            ) {
                DeckCircleButton(
                    onClick = ::performUndo,
                    enabled = history.isNotEmpty() && !isOpening,
                    borderColor = if (history.isNotEmpty()) AniLabBorder else AniLabBorder.copy(alpha = 0.35f),
                    containerColor = AniLabCard,
                    sizeDp = 48,
                    contentDesc = "Undo last skip",
                    testTag = "shuffle_undo_button"
                ) {
                    UndoArrowIcon(
                        color = if (history.isNotEmpty()) Color.White else AniLabTextSecondary.copy(alpha = 0.4f),
                        modifier = Modifier.size(19.dp)
                    )
                }

                DeckCircleButton(
                    onClick = {
                        performSwipeOut(
                            direction = -1f,
                            addToWatchlist = false,
                            widthPx = fallbackWidthPx
                        )
                    },
                    enabled = deck.size > 1 && !isOpening,
                    borderColor = DeckSkipAccent.copy(alpha = 0.7f),
                    containerColor = DeckSkipAccent.copy(alpha = 0.16f),
                    sizeDp = 52,
                    contentDesc = "Skip anime",
                    testTag = "shuffle_skip_button"
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = null,
                        tint = DeckSkipAccent,
                        modifier = Modifier.size(25.dp)
                    )
                }

                DeckCircleButton(
                    onClick = {
                        val anime = topAnime ?: return@DeckCircleButton
                        if (isInWatchlist) {
                            onRemoveWatchlist(anime)
                        } else {
                            saveCurrentWithToast(anime)
                        }
                    },
                    enabled = topAnime != null && !isOpening,
                    borderColor = if (isInWatchlist) DeckGreenAccent else topRarity.primaryColor,
                    containerColor = if (isInWatchlist) {
                        DeckGreenAccent.copy(alpha = 0.22f)
                    } else {
                        topRarity.badgeBg
                    },
                    sizeDp = 52,
                    contentDesc = if (isInWatchlist) "Remove from My List" else "Save with ${topRarity.title} title",
                    testTag = "shuffle_save_button"
                ) {
                    Icon(
                        imageVector = if (isInWatchlist) Icons.Rounded.Check else Icons.Rounded.Add,
                        contentDescription = null,
                        tint = if (isInWatchlist) DeckGreenAccent else topRarity.primaryColor,
                        modifier = Modifier.size(24.dp)
                    )
                }

                DeckCircleButton(
                    onClick = ::performReshuffle,
                    enabled = !isFetchingGenre,
                    borderColor = topRarity.primaryColor.copy(alpha = 0.65f),
                    containerColor = AniLabCard,
                    sizeDp = 48,
                    contentDesc = "Open another random genre anime",
                    testTag = "shuffle_reshuffle_button"
                ) {
                    ShuffleDiceIcon(
                        color = topRarity.primaryColor,
                        modifier = Modifier.size(19.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun DeckCircleButton(
    onClick: () -> Unit,
    enabled: Boolean,
    borderColor: Color,
    containerColor: Color,
    sizeDp: Int,
    contentDesc: String,
    testTag: String,
    content: @Composable () -> Unit
) {
    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = CircleShape,
        color = containerColor,
        border = BorderStroke(1.3.dp, borderColor),
        modifier = Modifier
            .minimumInteractiveComponentSize()
            .size(sizeDp.dp)
            .semantics { contentDescription = contentDesc }
            .testTag(testTag)
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.fillMaxSize()
        ) {
            content()
        }
    }
}

@Composable
private fun ShuffleDiceIcon(
    color: Color,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier) {
        val stroke = 1.8.dp.toPx()
        val pad = stroke / 2f
        drawRoundRect(
            color = color,
            topLeft = Offset(pad, pad),
            size = Size(size.width - stroke, size.height - stroke),
            cornerRadius = CornerRadius(3.5.dp.toPx(), 3.5.dp.toPx()),
            style = Stroke(width = stroke)
        )
        val r = (size.width * 0.085f).coerceAtLeast(1.2f)
        val lo = size.width * 0.30f
        val mid = size.width * 0.50f
        val hi = size.width * 0.70f
        drawCircle(color, r, Offset(lo, lo))
        drawCircle(color, r, Offset(hi, lo))
        drawCircle(color, r, Offset(mid, mid))
        drawCircle(color, r, Offset(lo, hi))
        drawCircle(color, r, Offset(hi, hi))
    }
}

@Composable
private fun UndoArrowIcon(
    color: Color,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val stroke = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
        val arcPath = Path().apply {
            moveTo(w * 0.20f, h * 0.36f)
            cubicTo(
                w * 0.45f, h * 0.10f,
                w * 0.88f, h * 0.20f,
                w * 0.84f, h * 0.60f
            )
            cubicTo(
                w * 0.80f, h * 0.84f,
                w * 0.52f, h * 0.90f,
                w * 0.30f, h * 0.78f
            )
        }
        drawPath(path = arcPath, color = color, style = stroke)

        val headPath = Path().apply {
            moveTo(w * 0.14f, h * 0.18f)
            lineTo(w * 0.18f, h * 0.40f)
            lineTo(w * 0.42f, h * 0.36f)
        }
        drawPath(path = headPath, color = color, style = stroke)
    }
}
