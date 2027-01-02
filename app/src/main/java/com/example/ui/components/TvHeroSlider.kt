package com.example.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.CachePolicy
import coil.request.ImageRequest
import coil.size.Precision
import coil.size.Scale
import com.example.R
import com.example.data.model.AnimeItem
import com.example.data.model.ServerMode
import com.example.ui.theme.AniLabRed
import com.example.ui.theme.AniLabSurface
import com.example.util.AniLabPerfConfig
import com.example.util.tvFocusGlow
import kotlinx.coroutines.delay
import kotlin.math.abs

private val TvHeroEasing = CubicBezierEasing(0.22f, 1.0f, 0.36f, 1.0f)
private val TvPillShape = RoundedCornerShape(100.dp)
private val TvImageCardShape = RoundedCornerShape(18.dp)

/**
 * Dedicated Android TV / TV OS Hero Slider:
 * - Left side shows the framed/contained slider artwork so lower-res art never stretches or bursts.
 * - Right side shows a theme-color tinted backdrop with transparent PNG title logo (falling back to
 *   bold typography), metadata badges, genres, synopsis, and focus-glowing action buttons.
 *
 * Rendered ONLY when LocalIsTv.current == true so mobile UI stays 100% untouched.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun TvHeroSlider(
    items: List<AnimeItem>,
    watchlistIds: Set<String>,
    serverMode: ServerMode,
    isHeroVisibleProvider: () -> Boolean,
    isParentScrollingProvider: () -> Boolean,
    onFetchLogoUrl: suspend (AnimeItem) -> String?,
    onPlayClick: (AnimeItem) -> Unit,
    onToggleWatchlist: (AnimeItem, Boolean) -> Unit,
    onBannerClick: (AnimeItem) -> Unit,
    onLogoClick: () -> Unit,
    onSearchClick: () -> Unit,
    onNotificationsClick: () -> Unit,
    modifier: Modifier = Modifier,
    playButtonFocusRequester: FocusRequester? = null,
    onHeroActionFocused: (() -> Unit)? = null
) {
    val reduceAnimations = LocalReduceAnimations.current
    val showSliderTitleArt = LocalShowSliderTitleArt.current
    val heroAutoSlideEnabled = AniLabPerfConfig.heroAutoSlideEnabled
    val pagerState = rememberPagerState(pageCount = { items.size })
    val logoUrls = remember { mutableStateMapOf<String, String>() }
    val logoLoadSuccess = remember { mutableStateMapOf<String, String>() }

    val currentPage by remember { derivedStateOf { pagerState.currentPage.coerceIn(0, items.lastIndex) } }
    val currentAnime = items[currentPage]
    val inWatchlist = currentAnime.id in watchlistIds
    val themeColor = remember(currentAnime.id, currentAnime.accentColor) {
        parseThemeAccentColor(currentAnime.accentColor)
    }

    // Lazily fetch transparent wordmark logo URLs (AniZip ClearLogo/Logo) for active + adjacent slides
    LaunchedEffect(currentPage, items, showSliderTitleArt) {
        if (!showSliderTitleArt) return@LaunchedEffect
        val indices = listOf(currentPage, (currentPage + 1) % items.size).distinct()
        indices.forEach { idx ->
            val anime = items.getOrNull(idx) ?: return@forEach
            val existing = logoUrls[anime.id]
            if (existing == null) {
                val resolved = runCatching { onFetchLogoUrl(anime) }.getOrNull().orEmpty()
                logoUrls[anime.id] = resolved
            }
        }
    }

    LaunchedEffect(items.size, reduceAnimations, heroAutoSlideEnabled) {
        if (items.size > 1 && heroAutoSlideEnabled) {
            while (true) {
                delay(6500L)
                if (!pagerState.isScrollInProgress &&
                    isHeroVisibleProvider() &&
                    !isParentScrollingProvider()
                ) {
                    val nextPage = (pagerState.currentPage + 1) % items.size
                    if (reduceAnimations) {
                        pagerState.scrollToPage(nextPage)
                    } else {
                        pagerState.animateScrollToPage(
                            page = nextPage,
                            animationSpec = tween(durationMillis = 480, easing = TvHeroEasing)
                        )
                    }
                }
            }
        }
    }

    val surfaceColor = AniLabSurface
    val ambientAccent = remember(themeColor) { themeColor.copy(alpha = 0.24f) }
    val backdropHorizontalBrush = remember(surfaceColor, ambientAccent) {
        Brush.horizontalGradient(
            colors = listOf(
                surfaceColor.copy(alpha = 0.94f),
                surfaceColor.copy(alpha = 0.78f),
                ambientAccent.copy(alpha = 0.30f),
                surfaceColor.copy(alpha = 0.88f)
            )
        )
    }
    val bottomBlendBrush = remember(surfaceColor) {
        Brush.verticalGradient(
            colors = listOf(
                Color.Transparent,
                surfaceColor.copy(alpha = 0.45f),
                surfaceColor
            )
        )
    }
    val topBlendBrush = remember(surfaceColor) {
        Brush.verticalGradient(
            colors = listOf(
                surfaceColor.copy(alpha = 0.68f),
                Color.Transparent
            )
        )
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(450.dp)
            .background(surfaceColor)
    ) {
        // Cinema full-bleed ambient backdrop image crossfading per active slide
        AnimatedContent(
            targetState = currentAnime,
            transitionSpec = {
                fadeIn(tween(500)) togetherWith fadeOut(tween(400))
            },
            label = "tv_hero_ambient_backdrop"
        ) { bgAnime ->
            AsyncPosterImage(
                posterKeyOrUrl = bgAnime.bannerKey.ifBlank { bgAnime.posterKey },
                fallbackKeyOrUrl = bgAnime.posterKey,
                contentDescription = null,
                targetWidthPx = 960,
                targetHeightPx = 540,
                contentScale = ContentScale.Crop,
                scale = Scale.FILL,
                precision = Precision.INEXACT,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer { alpha = 0.38f }
            )
        }

        // Layered AniLab obsidian scrim + subtle anime theme-color wash
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(backdropHorizontalBrush)
        )
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(96.dp)
                .align(Alignment.TopCenter)
                .background(topBlendBrush)
        )
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(140.dp)
                .align(Alignment.BottomCenter)
                .background(bottomBlendBrush)
        )

        // Split Cinema TV layout: Left framed poster, Right logo + metadata + focus actions
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(start = 36.dp, end = 42.dp, top = 76.dp, bottom = 36.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(38.dp)
        ) {
            // Left: Framed crisp poster card with focus glow
            HorizontalPager(
                state = pagerState,
                beyondViewportPageCount = 1,
                modifier = Modifier
                    .fillMaxHeight()
                    .aspectRatio(0.70f)
                    .tvFocusGlow(shape = TvImageCardShape, glowColor = AniLabRed, focusedScale = 1.05f)
                    .shadow(24.dp, TvImageCardShape, ambientColor = themeColor, spotColor = themeColor)
                    .clip(TvImageCardShape)
                    .border(1.dp, Color.White.copy(alpha = 0.14f), TvImageCardShape)
                    .background(Color(0xFF14151C))
            ) { page ->
                val anime = items[page]
                AsyncPosterImage(
                    posterKeyOrUrl = anime.posterKey.ifBlank { anime.bannerKey },
                    fallbackKeyOrUrl = anime.bannerKey.takeIf { it.isNotBlank() },
                    contentDescription = anime.title,
                    targetWidthPx = 420,
                    targetHeightPx = 600,
                    modifier = Modifier
                        .fillMaxSize()
                        .combinedClickable(
                            onClick = { onBannerClick(anime) },
                            onLongClick = { onToggleWatchlist(anime, anime.id in watchlistIds) }
                        ),
                    contentScale = ContentScale.Crop,
                    scale = Scale.FILL,
                    precision = Precision.INEXACT
                )
            }

            // Right: Custom title logo PNG (or styled title) + metadata + synopsis + actions
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight(),
                verticalArrangement = Arrangement.Center
            ) {
                AnimatedContent(
                    targetState = currentAnime,
                    transitionSpec = {
                        fadeIn(tween(320)) togetherWith fadeOut(tween(180))
                    },
                    label = "tv_hero_details"
                ) { anime ->
                    val logoUrl = if (showSliderTitleArt) logoUrls[anime.id].orEmpty() else ""
                    val logoLoaded = logoUrl.isNotBlank() && logoLoadSuccess[anime.id] == logoUrl
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Box(
                            modifier = Modifier
                                .heightIn(min = 56.dp, max = 96.dp)
                                .widthIn(max = 460.dp),
                            contentAlignment = Alignment.CenterStart
                        ) {
                            if (!logoLoaded) {
                                Text(
                                    text = anime.title,
                                    style = MaterialTheme.typography.headlineLarge.copy(
                                        fontSize = 36.sp,
                                        lineHeight = 40.sp,
                                        fontWeight = FontWeight.ExtraBold
                                    ),
                                    color = Color.White,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            if (showSliderTitleArt && logoUrl.isNotBlank()) {
                                AsyncImage(
                                    model = ImageRequest.Builder(LocalContext.current)
                                        .data(logoUrl)
                                        .allowHardware(false)
                                        .crossfade(false)
                                        .memoryCachePolicy(CachePolicy.ENABLED)
                                        .diskCachePolicy(CachePolicy.ENABLED)
                                        .build(),
                                    contentDescription = anime.title,
                                    contentScale = ContentScale.Fit,
                                    alignment = Alignment.CenterStart,
                                    onSuccess = {
                                        logoLoadSuccess[anime.id] = logoUrl
                                    },
                                    onError = {
                                        if (logoLoadSuccess[anime.id] == logoUrl) {
                                            logoLoadSuccess.remove(anime.id)
                                        }
                                    },
                                    modifier = Modifier
                                        .height(92.dp)
                                        .widthIn(max = 420.dp)
                                )
                            }
                        }

                        // Metadata pills row
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            if (anime.rating > 0.0) {
                                Text(
                                    text = "★ %.1f".format(anime.rating),
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = Color(0xFFFFC107)
                                )
                            }
                            if (anime.year > 0) {
                                Text(
                                    text = anime.year.toString(),
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = Color.White.copy(alpha = 0.85f)
                                )
                            }
                            if (anime.type.isNotBlank()) {
                                BadgePill(
                                    text = anime.type,
                                    backgroundColor = themeColor.copy(alpha = 0.28f),
                                    contentColor = Color.White,
                                    borderColor = themeColor.copy(alpha = 0.7f)
                                )
                            }
                            if (anime.quality.isNotBlank()) {
                                BadgePill(
                                    text = anime.quality,
                                    backgroundColor = AniLabRed,
                                    contentColor = Color.White
                                )
                            }
                        }

                        if (anime.genres.isNotEmpty()) {
                            Text(
                                text = anime.genres.take(4).joinToString("  •  "),
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Medium,
                                color = Color.White.copy(alpha = 0.82f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        if (anime.synopsis.isNotBlank()) {
                            Text(
                                text = anime.synopsis,
                                fontSize = 14.sp,
                                lineHeight = 20.sp,
                                color = Color.White.copy(alpha = 0.74f),
                                maxLines = 3,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.widthIn(max = 560.dp)
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(22.dp))

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Button(
                        onClick = { onPlayClick(currentAnime) },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = AniLabRed,
                            contentColor = Color.White
                        ),
                        shape = TvPillShape,
                        contentPadding = PaddingValues(horizontal = 24.dp, vertical = 12.dp),
                        modifier = Modifier
                            .then(
                                if (playButtonFocusRequester != null) {
                                    Modifier.focusRequester(playButtonFocusRequester)
                                } else {
                                    Modifier
                                }
                            )
                            .tvFocusGlow(shape = TvPillShape, glowColor = Color.White, focusedScale = 1.07f)
                            .testTag("tv_hero_play_button")
                    ) {
                        Image(
                            painter = painterResource(id = R.drawable.ic_play_home),
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                            colorFilter = ColorFilter.tint(Color.White)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Play", fontSize = 15.sp, fontWeight = FontWeight.Bold)
                    }

                    OutlinedButton(
                        onClick = { onToggleWatchlist(currentAnime, inWatchlist) },
                        shape = TvPillShape,
                        border = BorderStroke(1.5.dp, if (inWatchlist) AniLabRed else Color.White.copy(alpha = 0.85f)),
                        colors = ButtonDefaults.outlinedButtonColors(
                            containerColor = Color.Black.copy(alpha = 0.25f),
                            contentColor = if (inWatchlist) AniLabRed else Color.White
                        ),
                        contentPadding = PaddingValues(horizontal = 22.dp, vertical = 12.dp),
                        modifier = Modifier
                            .tvFocusGlow(shape = TvPillShape, glowColor = themeColor, focusedScale = 1.07f)
                            .testTag("tv_hero_mylist_button")
                    ) {
                        if (inWatchlist) {
                            Icon(
                                imageVector = Icons.Rounded.Check,
                                contentDescription = null,
                                tint = AniLabRed,
                                modifier = Modifier.size(18.dp)
                            )
                        } else {
                            Image(
                                painter = painterResource(id = R.drawable.ic_add),
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                                colorFilter = ColorFilter.tint(Color.White)
                            )
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = if (inWatchlist) "In My List" else "My List",
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }

                    OutlinedButton(
                        onClick = { onBannerClick(currentAnime) },
                        shape = TvPillShape,
                        border = BorderStroke(1.2.dp, Color.White.copy(alpha = 0.45f)),
                        colors = ButtonDefaults.outlinedButtonColors(
                            containerColor = Color.Black.copy(alpha = 0.2f),
                            contentColor = Color.White
                        ),
                        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 12.dp),
                        modifier = Modifier
                            .focusProperties { right = FocusRequester.Cancel }
                            .tvFocusGlow(shape = TvPillShape, glowColor = themeColor, focusedScale = 1.07f)
                            .testTag("tv_hero_details_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Info,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Details", fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                    }
                }

                Spacer(modifier = Modifier.height(18.dp))
                TvHeroPagerDots(count = items.size, pagerState = pagerState, accentColor = themeColor)
            }
        }

        // Top floating bar (logo + search + notifications) with TV focus glow
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 42.dp, vertical = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .tvFocusGlow(shape = CircleShape, glowColor = themeColor, focusedScale = 1.12f)
                        .clip(CircleShape)
                        .clickable(onClick = onLogoClick)
                        .testTag("home_logo_toggle_source"),
                    contentAlignment = Alignment.Center
                ) {
                    Image(
                        painter = painterResource(id = R.drawable.ic_app),
                        contentDescription = "Switch anime data source",
                        modifier = Modifier.size(40.dp)
                    )
                }
                if (serverMode != ServerMode.NORMAL) {
                    Spacer(modifier = Modifier.width(12.dp))
                    ServerModePill(serverMode = serverMode)
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                IconButton(
                    onClick = onSearchClick,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .tvFocusGlow(shape = CircleShape, glowColor = AniLabRed, focusedScale = 1.12f)
                        .testTag("top_search_button")
                ) {
                    Image(
                        painter = painterResource(id = R.drawable.ic_search),
                        contentDescription = "Search anime",
                        modifier = Modifier.size(22.dp)
                    )
                }
                IconButton(
                    onClick = onNotificationsClick,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .tvFocusGlow(shape = CircleShape, glowColor = AniLabRed, focusedScale = 1.12f)
                        .testTag("top_notification_button")
                ) {
                    Image(
                        painter = painterResource(id = R.drawable.ic_notification),
                        contentDescription = "Notifications",
                        modifier = Modifier.size(24.dp),
                        colorFilter = ColorFilter.tint(Color.White)
                    )
                }
            }
        }
    }
}

@Composable
private fun TvHeroPagerDots(
    count: Int,
    pagerState: PagerState,
    accentColor: Color
) {
    if (count <= 0) return
    val totalWidthDp = remember(count) { (13 * count + 6).dp }
    val inactiveColor = Color.White.copy(alpha = 0.38f)
    Canvas(
        modifier = Modifier
            .width(totalWidthDp)
            .height(6.dp)
    ) {
        val h = size.height
        val baseW = 7.dp.toPx()
        val extraW = 12.dp.toPx()
        val gap = 6.dp.toPx()
        val r = CornerRadius(h / 2f, h / 2f)
        val activePos = (pagerState.currentPage + pagerState.currentPageOffsetFraction)
            .coerceIn(0f, (count - 1).toFloat())
        var x = 0f
        for (i in 0 until count) {
            val weight = (1f - abs(activePos - i)).coerceIn(0f, 1f)
            val w = baseW + extraW * weight
            drawRoundRect(
                color = lerp(inactiveColor, accentColor, weight),
                topLeft = Offset(x, 0f),
                size = Size(w, h),
                cornerRadius = r
            )
            x += w + gap
        }
    }
}

private fun parseThemeAccentColor(hex: String): Color {
    val clean = hex.trim().removePrefix("#")
    if (clean.length != 6 && clean.length != 8) return AniLabRed
    return runCatching {
        Color(android.graphics.Color.parseColor("#$clean"))
    }.getOrDefault(AniLabRed)
}
