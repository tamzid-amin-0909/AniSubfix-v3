package com.example.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.ui.geometry.Offset
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.local.CardLayerMode
import com.example.data.local.WatchProgressEntity
import com.example.data.model.AnimeItem
import com.example.data.model.ServerMode
import com.example.util.AniLabDiagnosticLogger
import com.example.util.AniLabPerfConfig
import com.example.util.NetworkUtils
import com.example.ui.theme.AniLabBorder
import com.example.ui.theme.AniLabCard
import com.example.ui.theme.AniLabCardElevated
import com.example.ui.theme.AniLabFloatingBar
import com.example.ui.theme.AniLabObsidian
import com.example.ui.theme.AniLabRed
import com.example.ui.theme.AniLabRedOpacity
import com.example.ui.theme.AniLabSurface
import com.example.ui.theme.AniLabTextPrimary
import com.example.util.tvFocusGlow
import com.example.ui.theme.AniLabTextSecondary

@Composable
fun AniLabScreenHeader(
    title: String,
    serverMode: ServerMode = ServerMode.NORMAL,
    onSearchClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .background(AniLabSurface)
            .statusBarsPadding()
            .padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Image(
                painter = painterResource(id = R.drawable.ic_app),
                contentDescription = "AniLab logo",
                modifier = Modifier.size(40.dp)
            )
            Spacer(modifier = Modifier.width(12.dp))
            Text(
                text = title,
                style = MaterialTheme.typography.headlineSmall.copy(
                    fontSize = 24.sp,
                    fontWeight = FontWeight.Bold
                ),
                color = AniLabTextPrimary
            )
            if (serverMode != ServerMode.NORMAL) {
                Spacer(modifier = Modifier.width(8.dp))
                ServerModePill(serverMode = serverMode)
            }
        }

        if (onSearchClick != null) {
            IconButton(
                onClick = onSearchClick,
                modifier = Modifier
                    .size(44.dp)
                    .minimumInteractiveComponentSize()
                    .tvFocusGlow(shape = CircleShape, glowColor = AniLabRed, focusedScale = 1.08f, borderWidth = 2.dp)
                    .testTag("header_search_button")
            ) {
                Image(
                    painter = painterResource(id = R.drawable.ic_search),
                    contentDescription = "Search",
                    modifier = Modifier.size(22.dp)
                )
            }
        }
    }
}

@Composable
fun ServerModePill(serverMode: ServerMode, modifier: Modifier = Modifier) {
    val label = when (serverMode) {
        ServerMode.SLOW_NETWORK -> "SLOW"
        ServerMode.EMPTY -> "EMPTY"
        ServerMode.SERVER_ERROR -> "ERR 500"
        ServerMode.NORMAL -> ""
    }
    if (label.isEmpty()) return
    BadgePill(
        text = label,
        backgroundColor = AniLabRedOpacity,
        contentColor = AniLabRed,
        borderColor = AniLabRed.copy(alpha = 0.6f),
        modifier = modifier
    )
}

@Composable
fun SectionHeader(
    title: String,
    modifier: Modifier = Modifier,
    actionLabel: String? = "See all",
    onActionClick: (() -> Unit)? = null
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleLarge.copy(
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold
            ),
            color = AniLabTextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )

        if (actionLabel != null && onActionClick != null) {
            Text(
                text = actionLabel,
                style = MaterialTheme.typography.labelLarge.copy(
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold
                ),
                color = AniLabRed,
                modifier = Modifier
                    .clip(RoundedCornerShape(12.dp))
                    .tvFocusGlow(shape = RoundedCornerShape(12.dp), glowColor = AniLabRed, focusedScale = 1.08f, borderWidth = 1.5.dp)
                    .clickable(onClick = onActionClick)
                    .padding(horizontal = 8.dp, vertical = 6.dp)
                    .testTag("see_all_${title.lowercase().replace(" ", "_")}")
            )
        }
    }
}

private val ContinueCardScrimBrush = Brush.verticalGradient(
    colors = listOf(
        Color(0x66121318),
        Color.Transparent,
        Color(0xCC121318)
    )
)

private val PosterCardShape = RoundedCornerShape(12.dp)
private val PosterBadgeShape = RoundedCornerShape(6.dp)
private val PosterAgeTextStyle = TextStyle(
    fontFamily = FontFamily.SansSerif,
    fontWeight = FontWeight.ExtraBold,
    fontSize = 11.sp,
    lineHeight = 13.sp,
    color = Color.Black
)
private val PosterQualityTextStyle = TextStyle(
    fontFamily = FontFamily.SansSerif,
    fontWeight = FontWeight.ExtraBold,
    fontSize = 11.sp,
    lineHeight = 13.sp,
    color = Color.White
)
private val ContinueRemoveBg = Color(0x88121318)
private val ContinueTrackColor = Color(0xD9FFFFFF)

/**
 * Exact AniLab poster card matching res/layout/item_movie_home.xml & item_movie_large.xml:
 * Clean 3:4 / 5:7 rounded poster with ONLY top-left white ageRating pill and top-right red quality pill.
 */
@Composable
fun AnimePosterCard(
    anime: AnimeItem,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    aspectRatio: Float = 0.75f,
    scaleBadgesWithCard: Boolean = false
) {
    val composedOnce = remember { booleanArrayOf(false) }
    SideEffect {
        if (composedOnce[0]) {
            if (AniLabDiagnosticLogger.isLoggingEnabled()) {
                AniLabDiagnosticLogger.incrementRecomposition()
            }
        } else {
            composedOnce[0] = true
        }
    }
    val cardScale = LocalHomeCardScale.current
    val badgeScale = if (scaleBadgesWithCard) cardScale.coerceIn(0.65f, 1.35f) else 1.0f
    val useHwLayer = (LocalPerfSignature.current.isNotEmpty() || true) &&
        AniLabPerfConfig.cardLayerMode == CardLayerMode.HARDWARE_LAYER
    Box(
        modifier = modifier
            .aspectRatio(aspectRatio)
            .tvFocusGlow(shape = PosterCardShape, glowColor = AniLabRed, focusedScale = 1.06f)
            .then(
                if (useHwLayer) {
                    Modifier.graphicsLayer {
                        shape = PosterCardShape
                        clip = true
                        compositingStrategy = CompositingStrategy.Offscreen
                    }
                } else {
                    Modifier.clip(PosterCardShape)
                }
            )
            .background(AniLabCard)
            .clickable(onClick = onClick)
            .testTag("anime_card_${anime.id}")
    ) {
        remember(anime.id, anime.posterKey) {
            PosterResolver.recordHomeCardPoster(anime.id, anime.posterKey)
            true
        }
        AsyncPosterImage(
            posterKeyOrUrl = anime.posterKey,
            fallbackKeyOrUrl = anime.bannerKey.takeIf { it.isNotBlank() },
            contentDescription = anime.title,
            targetWidthPx = (225 * cardScale).toInt().coerceIn(180, 420),
            targetHeightPx = (300 * cardScale).toInt().coerceIn(240, 560),
            modifier = Modifier.fillMaxSize(),
            contentScale = ContentScale.Crop
        )

        val showRating = LocalShowRatingBadge.current
        val showHd = LocalShowHdBadge.current
        val cornerPad = (10f * badgeScale).dp

        // Top-left white pill: ageRating / ratingType (scales proportionally with Home card scale)
        if (showRating && anime.ageRating.isNotBlank()) {
            PosterRatingBadge(
                text = anime.ageRating,
                referenceHorizontalPadding = (8f * badgeScale).dp,
                badgeVerticalPadding = (5f * badgeScale).dp,
                baseFontSizeSp = 11f * badgeScale,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(cornerPad)
            )
        }

        // Top-right red pill: quality (background_rating, scales proportionally with Home card scale)
        if (showHd && anime.quality.isNotBlank()) {
            PosterQualityBadge(
                text = anime.quality,
                horizontalPadding = (10f * badgeScale).dp,
                verticalPadding = (5f * badgeScale).dp,
                fontSizeSp = 11f * badgeScale,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(cornerPad)
            )
        }
    }
}

@Composable
internal fun rememberHdBadgeWidthDp(
    horizontalPadding: Dp = 10.dp,
    fontSizeSp: Float = 11f
): Dp {
    val textMeasurer = rememberTextMeasurer()
    val density = LocalDensity.current
    return remember(textMeasurer, density, horizontalPadding, fontSizeSp) {
        val style = PosterQualityTextStyle.copy(fontSize = fontSizeSp.sp)
        val hdWidthPx = textMeasurer.measure(text = "HD", style = style, maxLines = 1).size.width
        with(density) { hdWidthPx.toDp() } + horizontalPadding * 2
    }
}

@Composable
fun PosterRatingBadge(
    text: String,
    modifier: Modifier = Modifier,
    referenceHorizontalPadding: Dp = 8.dp,
    badgeVerticalPadding: Dp = 5.dp,
    baseFontSizeSp: Float = 11f
) {
    Box(
        modifier = modifier
            .background(Color.White, PosterBadgeShape)
            .padding(horizontal = referenceHorizontalPadding, vertical = badgeVerticalPadding),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            style = PosterAgeTextStyle.copy(
                fontSize = baseFontSizeSp.sp,
                lineHeight = (baseFontSizeSp + 2f).sp
            ),
            maxLines = 1,
            softWrap = false,
            textAlign = TextAlign.Center
        )
    }
}

@Composable
fun PosterQualityBadge(
    text: String,
    modifier: Modifier = Modifier,
    horizontalPadding: Dp = 10.dp,
    verticalPadding: Dp = 5.dp,
    fontSizeSp: Float = 11f
) {
    Box(
        modifier = modifier
            .background(AniLabRed, PosterBadgeShape)
            .padding(horizontal = horizontalPadding, vertical = verticalPadding),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            style = PosterQualityTextStyle.copy(
                fontSize = fontSizeSp.sp,
                lineHeight = (fontSizeSp + 2f).sp
            ),
            maxLines = 1,
            softWrap = false
        )
    }
}

/**
 * Exact AniLab Continue Watching home card matching res/layout/item_continue_watch_home.xml:
 * 150x200dp vertical poster, top-right info icon, top-left close icon, "Ep X" label + thin red progress bar.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ContinueWatchingCard(
    progress: WatchProgressEntity,
    onResumeClick: () -> Unit,
    onDetailClick: () -> Unit,
    onRemove: () -> Unit,
    modifier: Modifier = Modifier
) {
    val composedOnce = remember { booleanArrayOf(false) }
    SideEffect {
        if (composedOnce[0]) {
            if (AniLabDiagnosticLogger.isLoggingEnabled()) {
                AniLabDiagnosticLogger.incrementRecomposition()
            }
        } else {
            composedOnce[0] = true
        }
    }
    val useHwLayer = (LocalPerfSignature.current.isNotEmpty() || true) &&
        AniLabPerfConfig.cardLayerMode == CardLayerMode.HARDWARE_LAYER
    val fraction = (progress.positionSeconds.toFloat() / progress.durationSeconds.coerceAtLeast(1).toFloat())
        .coerceIn(0.04f, 1f)

    val isTv = com.example.util.LocalIsTv.current
    val cardScale = LocalHomeCardScale.current
    val cwWidth = if (isTv) (240f * cardScale.coerceIn(0.85f, 1.25f)).dp else (150f * cardScale).dp
    val cwHeight = if (isTv) (142f * cardScale.coerceIn(0.85f, 1.25f)).dp else (200f * cardScale).dp
    var showTvMenu by remember(progress.animeId) { mutableStateOf(false) }
    Box(
        modifier = modifier
            .width(cwWidth)
            .height(cwHeight)
            .tvFocusGlow(shape = PosterCardShape, glowColor = AniLabRed, focusedScale = 1.06f)
            .then(
                if (useHwLayer) {
                    Modifier.graphicsLayer {
                        shape = PosterCardShape
                        clip = true
                        compositingStrategy = CompositingStrategy.Offscreen
                    }
                } else {
                    Modifier.clip(PosterCardShape)
                }
            )
            .background(AniLabCard)
            .then(
                if (isTv) {
                    Modifier.combinedClickable(
                        onClick = onResumeClick,
                        onLongClick = { showTvMenu = true }
                    )
                } else {
                    Modifier.clickable(onClick = onResumeClick)
                }
            )
            .testTag("continue_card_${progress.animeId}")
    ) {
        val safeContinuePoster = remember(progress.animeId, progress.posterKey) {
            PosterResolver.peekHomeCardPoster(progress.animeId) ?: progress.posterKey
        }
        AsyncPosterImage(
            posterKeyOrUrl = safeContinuePoster,
            fallbackKeyOrUrl = progress.posterKey.takeIf { it != safeContinuePoster },
            contentDescription = progress.title,
            targetWidthPx = if (isTv) 480 else 225,
            targetHeightPx = if (isTv) 284 else 300,
            modifier = Modifier.fillMaxSize(),
            contentScale = ContentScale.Crop
        )
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(ContinueCardScrimBrush)
        )

        // Top-left info icon (matches item_continue_watch_home.xml imageDetail top|start)
        Box(
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(8.dp)
                .size(28.dp)
                .clip(CircleShape)
                .clickable(onClick = onDetailClick)
                .testTag("info_progress_${progress.animeId}"),
            contentAlignment = Alignment.Center
        ) {
            Image(
                painter = painterResource(id = R.drawable.ic_info_round),
                contentDescription = "Anime details",
                modifier = Modifier.size(24.dp)
            )
        }

        // Top-right remove icon (matches item_continue_watch_home.xml imageClose top|end)
        Box(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .minimumInteractiveComponentSize()
                .padding(8.dp)
                .size(28.dp)
                .clip(CircleShape)
                .background(ContinueRemoveBg)
                .clickable(onClick = onRemove)
                .testTag("remove_progress_${progress.animeId}"),
            contentAlignment = Alignment.Center
        ) {
            Image(
                painter = painterResource(id = R.drawable.ic_clear),
                contentDescription = "Remove from continue watching",
                modifier = Modifier.size(14.dp)
            )
        }

        // Bottom "Ep N" + lightweight progress bar
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 12.dp)
        ) {
            Text(
                text = "Ep ${progress.episodeNumber}",
                style = MaterialTheme.typography.titleSmall.copy(
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold
                ),
                color = Color.White,
                maxLines = 1
            )
            Spacer(modifier = Modifier.height(8.dp))
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(2.5.dp)
            ) {
                val corner = CornerRadius(2.dp.toPx(), 2.dp.toPx())
                drawRoundRect(
                    color = ContinueTrackColor,
                    size = size,
                    cornerRadius = corner
                )
                drawRoundRect(
                    color = AniLabRed,
                    size = Size(width = size.width * fraction, height = size.height),
                    cornerRadius = corner
                )
            }
        }
    }
    if (isTv && showTvMenu) {
        AlertDialog(
            onDismissRequest = { showTvMenu = false },
            containerColor = Color(0xFF1A1C24),
            titleContentColor = Color.White,
            textContentColor = Color(0xFFD0D4DE),
            title = {
                Text(
                    text = progress.title,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Text("Episode ${progress.episodeNumber} — choose an action.")
            },
            confirmButton = {
                Button(
                    onClick = {
                        showTvMenu = false
                        onDetailClick()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = AniLabRed, contentColor = Color.White),
                    modifier = Modifier.tvFocusGlow(shape = RoundedCornerShape(100.dp), glowColor = Color.White, focusedScale = 1.06f)
                ) {
                    Text("Go to Info", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        showTvMenu = false
                        onRemove()
                    },
                    modifier = Modifier.tvFocusGlow(shape = RoundedCornerShape(100.dp), glowColor = AniLabRed, focusedScale = 1.06f)
                ) {
                    Text("Remove", color = AniLabRed, fontWeight = FontWeight.SemiBold)
                }
            }
        )
    }
}

/**
 * Exact AniLab floating continue watching bar above BottomNav (fragment_host.xml layoutContinue).
 */
@Composable
fun FloatingContinueBar(
    progress: WatchProgressEntity,
    onContinueClick: () -> Unit,
    onDismissClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val barShape = RoundedCornerShape(8.dp)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .tvFocusGlow(shape = barShape, glowColor = AniLabRed, focusedScale = 1.02f, borderWidth = 2.dp)
            .background(AniLabFloatingBar)
            .clickable(onClick = onContinueClick)
            .padding(start = 10.dp, top = 8.dp, bottom = 8.dp)
            .testTag("floating_continue_bar"),
        verticalAlignment = Alignment.CenterVertically
    ) {
        AsyncPosterImage(
            posterKeyOrUrl = progress.posterKey,
            contentDescription = progress.title,
            targetWidthPx = 240,
            targetHeightPx = 180,
            modifier = Modifier
                .width(80.dp)
                .height(58.dp)
                .clip(RoundedCornerShape(6.dp)),
            contentScale = ContentScale.Crop
        )

        Spacer(modifier = Modifier.width(12.dp))

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = progress.title,
                style = MaterialTheme.typography.titleMedium.copy(
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold
                ),
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Rounded.PlayArrow,
                    contentDescription = null,
                    tint = AniLabRed,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text(
                    text = "Continue • Ep ${progress.episodeNumber}",
                    style = MaterialTheme.typography.bodyMedium.copy(
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold
                    ),
                    color = AniLabRed,
                    maxLines = 1
                )
            }
        }

        val dismissShape = RoundedCornerShape(8.dp)
        Box(
            modifier = Modifier
                .width(64.dp)
                .height(58.dp)
                .tvFocusGlow(shape = dismissShape, glowColor = AniLabRed, focusedScale = 1.06f, borderWidth = 2.dp)
                .clip(dismissShape)
                .clickable(onClick = onDismissClick)
                .testTag("floating_continue_close"),
            contentAlignment = Alignment.Center
        ) {
            Image(
                painter = painterResource(id = R.drawable.ic_clear),
                contentDescription = "Dismiss continue bar",
                modifier = Modifier.size(20.dp),
                colorFilter = ColorFilter.tint(Color.White)
            )
        }
    }
}

@Composable
fun BadgePill(
    text: String,
    backgroundColor: Color,
    contentColor: Color,
    modifier: Modifier = Modifier,
    borderColor: Color? = null
) {
    val shape = RoundedCornerShape(6.dp)
    Box(
        modifier = modifier
            .clip(shape)
            .background(backgroundColor)
            .then(
                if (borderColor != null) Modifier.border(0.8.dp, borderColor, shape) else Modifier
            )
            .padding(horizontal = 7.dp, vertical = 3.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            fontFamily = FontFamily.SansSerif,
            fontWeight = FontWeight.ExtraBold,
            fontSize = 10.sp,
            lineHeight = 12.sp,
            color = contentColor,
            maxLines = 1
        )
    }
}

private val StaticSkeletonBrush = Brush.linearGradient(
    colors = listOf(Color(0xFF232732), Color(0xFF232732))
)

@Composable
internal fun rememberSkeletonShimmerBrush(): Brush {
    if (LocalReduceAnimations.current) {
        return StaticSkeletonBrush
    }
    val transition = rememberInfiniteTransition(label = "skeleton_shimmer")
    val shimmerOffset by transition.animateFloat(
        initialValue = -300f,
        targetValue = 1100f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1050, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "skeleton_shimmer_x"
    )
    return Brush.linearGradient(
        colors = listOf(
            Color(0xFF21242D),
            Color(0xFF2D313D),
            Color(0xFF21242D)
        ),
        start = Offset(shimmerOffset - 220f, 0f),
        end = Offset(shimmerOffset + 220f, 260f)
    )
}

@Composable
fun AniLabLoadingSkeleton(modifier: Modifier = Modifier) {
    AniLabHomeSkeleton(modifier = modifier)
}

@Composable
fun AniLabHomeSkeleton(modifier: Modifier = Modifier) {
    val shimmerBrush = rememberSkeletonShimmerBrush()

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(AniLabSurface)
            .testTag("home_skeleton")
    ) {
        // Hero spotlight placeholder matching 400dp HomeHeroSlider
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(360.dp)
                .background(shimmerBrush)
        ) {
            Column(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(horizontal = 24.dp, vertical = 18.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .width(210.dp)
                        .height(24.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(Color(0xFF2E323E))
                )
                Box(
                    modifier = Modifier
                        .width(150.dp)
                        .height(12.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(Color(0xFF2A2E39))
                )
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Box(
                        modifier = Modifier
                            .width(86.dp)
                            .height(34.dp)
                            .clip(RoundedCornerShape(100.dp))
                            .background(Color(0xFF332127))
                    )
                    Box(
                        modifier = Modifier
                            .width(96.dp)
                            .height(34.dp)
                            .clip(RoundedCornerShape(100.dp))
                            .background(Color(0xFF2B2F3B))
                    )
                }
            }
        }

        Column(
            modifier = Modifier.padding(horizontal = 24.dp, vertical = 18.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .width(170.dp)
                        .height(20.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(shimmerBrush)
                )
                Box(
                    modifier = Modifier
                        .width(48.dp)
                        .height(14.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(shimmerBrush)
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                repeat(3) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .aspectRatio(0.75f)
                            .clip(RoundedCornerShape(12.dp))
                            .background(shimmerBrush)
                    )
                }
            }
            Spacer(modifier = Modifier.height(6.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .width(140.dp)
                        .height(20.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(shimmerBrush)
                )
                Box(
                    modifier = Modifier
                        .width(48.dp)
                        .height(14.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(shimmerBrush)
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                repeat(3) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .aspectRatio(0.75f)
                            .clip(RoundedCornerShape(12.dp))
                            .background(shimmerBrush)
                    )
                }
            }
        }
    }
}

@Composable
fun AniLabSearchSkeleton(
    columns: Int = 2,
    showTopSearchesLayout: Boolean = false,
    modifier: Modifier = Modifier
) {
    val shimmerBrush = rememberSkeletonShimmerBrush()
    val safeCols = columns.coerceIn(2, 3)

    if (showTopSearchesLayout) {
        Column(
            modifier = modifier
                .fillMaxSize()
                .background(AniLabSurface)
                .padding(horizontal = 24.dp, vertical = 10.dp)
                .testTag("search_skeleton_top"),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Box(
                modifier = Modifier
                    .width(136.dp)
                    .height(22.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(shimmerBrush)
            )
            repeat(5) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(112.5.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .width(150.dp)
                            .height(112.5.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(shimmerBrush)
                    )
                    Spacer(modifier = Modifier.width(16.dp))
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(0.88f)
                                .height(18.dp)
                                .clip(RoundedCornerShape(6.dp))
                                .background(shimmerBrush)
                        )
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(0.55f)
                                .height(16.dp)
                                .clip(RoundedCornerShape(6.dp))
                                .background(shimmerBrush)
                        )
                    }
                }
            }
        }
    } else {
        val isTvGrid = com.example.util.LocalIsTv.current
        val cols = if (isTvGrid) 6 else safeCols
        val spacing = if (isTvGrid) 14.dp else if (safeCols == 2) 12.dp else 10.dp
        val vSpacing = if (isTvGrid) 18.dp else spacing
        val ratio = if (isTvGrid) 150f / 200f else if (safeCols == 2) 0.70f else 5f / 7f
        Column(
            modifier = modifier
                .fillMaxSize()
                .background(AniLabSurface)
                .padding(horizontal = if (isTvGrid) 28.dp else 16.dp, vertical = 14.dp)
                .testTag("search_skeleton_grid"),
            verticalArrangement = Arrangement.spacedBy(vSpacing)
        ) {
            repeat(if (isTvGrid) 2 else 3) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(spacing)
                ) {
                    repeat(cols) {
                        Column(modifier = Modifier.weight(1f)) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .aspectRatio(ratio)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(shimmerBrush)
                            )
                            if (isTvGrid) {
                                Spacer(modifier = Modifier.height(6.dp))
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth(0.75f)
                                        .height(12.dp)
                                        .clip(RoundedCornerShape(4.dp))
                                        .background(shimmerBrush)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun AniLabScheduleSkeleton(modifier: Modifier = Modifier) {
    val shimmerBrush = rememberSkeletonShimmerBrush()
    Column(
        modifier = modifier
            .fillMaxSize()
            .background(AniLabSurface)
            .testTag("schedule_skeleton")
    ) {
        Spacer(modifier = Modifier.height(10.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            repeat(6) { idx ->
                Box(
                    modifier = Modifier
                        .width(50.dp)
                        .height(78.dp)
                        .clip(RoundedCornerShape(100.dp))
                        .then(
                            if (idx == 2) {
                                Modifier.background(Color(0xFF3E2329))
                            } else {
                                Modifier
                                    .background(Color.Transparent)
                                    .border(1.5.dp, Color(0xFF2E323D), RoundedCornerShape(100.dp))
                            }
                        )
                )
            }
        }
        Spacer(modifier = Modifier.height(16.dp))
        AniLabScheduleSlotsSkeleton(shimmerBrush = shimmerBrush)
    }
}

@Composable
fun AniLabScheduleSlotsSkeleton(
    modifier: Modifier = Modifier,
    shimmerBrush: Brush = rememberSkeletonShimmerBrush()
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .background(AniLabSurface)
            .padding(horizontal = 24.dp, vertical = 8.dp)
            .testTag("schedule_slots_skeleton"),
        verticalArrangement = Arrangement.spacedBy(20.dp)
    ) {
        repeat(4) {
            Column(modifier = Modifier.fillMaxWidth()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .width(16.dp)
                            .height(6.dp)
                            .clip(RoundedCornerShape(100.dp))
                            .background(Color(0xFF47252B))
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Box(
                        modifier = Modifier
                            .width(64.dp)
                            .height(14.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .background(shimmerBrush)
                    )
                }
                Spacer(modifier = Modifier.height(12.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .width(150.dp)
                            .height(112.5.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(shimmerBrush)
                    )
                    Spacer(modifier = Modifier.width(16.dp))
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(0.9f)
                                .height(18.dp)
                                .clip(RoundedCornerShape(6.dp))
                                .background(shimmerBrush)
                        )
                        Box(
                            modifier = Modifier
                                .width(92.dp)
                                .height(14.dp)
                                .clip(RoundedCornerShape(6.dp))
                                .background(shimmerBrush)
                        )
                        Box(
                            modifier = Modifier
                                .width(96.dp)
                                .height(32.dp)
                                .clip(RoundedCornerShape(100.dp))
                                .background(Color(0xFF3A2329))
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun AniLabEpisodesRowSkeleton(modifier: Modifier = Modifier) {
    val shimmerBrush = rememberSkeletonShimmerBrush()
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp)
            .testTag("detail_episodes_skeleton"),
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        repeat(3) {
            Box(
                modifier = Modifier
                    .width(150.dp)
                    .height(113.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(shimmerBrush)
            )
        }
    }
}

val LocalNavigateToDownloads = staticCompositionLocalOf<(() -> Unit)?> { null }
val LocalReduceAnimations = staticCompositionLocalOf { false }
val LocalPerfSignature = staticCompositionLocalOf { "" }
val LocalMorphStyle = staticCompositionLocalOf { com.example.data.local.MorphStyle.OFF }
val LocalMorphIntensity = staticCompositionLocalOf { com.example.data.local.MorphStyle.DEFAULT_INTENSITY }
val LocalMorphDurationMs = staticCompositionLocalOf { com.example.data.local.MorphStyle.DEFAULT_DURATION_MS }
val LocalMorphEdgeGlowEnabled = staticCompositionLocalOf { false }
val LocalMorphDisabledPages = staticCompositionLocalOf<Set<String>> { emptySet() }
val LocalHomeCardScale = staticCompositionLocalOf { 1.0f }
val LocalShowRatingBadge = staticCompositionLocalOf { true }
val LocalShowHdBadge = staticCompositionLocalOf { true }
val LocalShowHomeCardTitle = staticCompositionLocalOf { false }
val LocalBottomChromePadding = staticCompositionLocalOf { 0.dp }

@Composable
fun AniLabErrorState(
    message: String,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
    onResetServerMode: (() -> Unit)? = null,
    onGoToDownloads: (() -> Unit)? = null
) {
    AnilabCouldntLoadScreen(
        onRetry = onRetry,
        modifier = modifier,
        onGoToDownloads = onGoToDownloads,
        onResetServerMode = onResetServerMode
    )
}

@Composable
fun AniLabEmptyState(
    title: String,
    subtitle: String,
    modifier: Modifier = Modifier,
    drawableResId: Int = R.drawable.ic_empty_my_list,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Image(
            painter = painterResource(id = drawableResId),
            contentDescription = title,
            modifier = Modifier.size(120.dp)
        )
        Spacer(modifier = Modifier.height(32.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.headlineSmall.copy(
                fontSize = 24.sp,
                fontWeight = FontWeight.Bold
            ),
            color = AniLabRed,
            textAlign = TextAlign.Center
        )
        Spacer(modifier = Modifier.height(14.dp))
        Text(
            text = subtitle,
            style = MaterialTheme.typography.bodyLarge.copy(fontSize = 16.sp),
            color = Color.White,
            textAlign = TextAlign.Center
        )
        if (actionLabel != null && onAction != null) {
            Spacer(modifier = Modifier.height(22.dp))
            val btnShape = RoundedCornerShape(100.dp)
            Button(
                onClick = onAction,
                colors = ButtonDefaults.buttonColors(containerColor = AniLabRed),
                shape = btnShape,
                contentPadding = PaddingValues(horizontal = 24.dp, vertical = 12.dp),
                modifier = Modifier
                    .tvFocusGlow(shape = btnShape, glowColor = AniLabRed, focusedScale = 1.05f, borderWidth = 2.dp)
                    .testTag("empty_action_button")
            ) {
                Text(actionLabel, color = Color.White, fontWeight = FontWeight.Bold)
            }
        }
    }
}
