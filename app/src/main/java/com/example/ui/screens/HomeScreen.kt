package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeOut
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.Coil
import coil.request.CachePolicy
import coil.request.ImageRequest
import coil.request.SuccessResult
import com.example.R
import com.example.data.model.AnimeItem
import com.example.data.model.ServerMode
import com.example.ui.components.AniLabEmptyState
import com.example.ui.components.AniLabErrorState
import com.example.ui.components.AniLabHomeSkeleton
import com.example.ui.components.AnimePosterCard
import com.example.ui.components.AsyncPosterImage
import com.example.ui.components.ContinueWatchingCard
import com.example.ui.components.LocalBottomChromePadding
import com.example.ui.components.LocalHomeCardScale
import com.example.ui.components.LocalPerfSignature
import com.example.ui.components.LocalReduceAnimations
import com.example.ui.components.LocalShowHomeCardTitle
import com.example.ui.components.PosterResolver
import com.example.ui.components.SectionHeader
import com.example.ui.components.ServerModePill
import com.example.ui.components.ShuffleDeckOverlay
import com.example.ui.components.ShuffleFloatingButton
import com.example.ui.components.ShufflePreviewRegistry
import com.example.ui.components.TvHeroSlider
import com.example.ui.components.VerticalPriorityHorizontalScroll
import com.example.ui.components.isSafeNonRxAnime
import com.example.ui.components.isSafeShuffleGenre
import com.example.ui.theme.AniLabRed
import com.example.ui.theme.AniLabSurface
import com.example.ui.viewmodel.HomeUiState
import com.example.ui.viewmodel.HomeViewModel
import coil.size.Precision
import coil.size.Scale
import coil.size.Size as CoilSize
import com.example.util.AniLabDiagnosticLogger
import com.example.util.AniLabPerfConfig
import com.example.util.DiagnosticScreen
import com.example.util.LocalIsTv
import com.example.util.TrackLazyListScrollPerformance
import com.example.util.TrackPagerScrollPerformance
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.abs

private val HomePillShape = RoundedCornerShape(100.dp)
private val HomeOvershootEasing = CubicBezierEasing(0.22f, 1.0f, 0.36f, 1.0f)
private val HeroButtonPadding = PaddingValues(horizontal = 16.dp, vertical = 0.dp)
private val RowContentPadding = PaddingValues(horizontal = 24.dp)

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun HomeScreen(
    viewModel: HomeViewModel,
    onAnimeClick: (String) -> Unit,
    onWatchClick: (String, Int) -> Unit,
    onSeeAllClick: (String, String) -> Unit,
    onSearchClick: () -> Unit,
    onNotificationsClick: () -> Unit,
    showPostSplashSkeleton: Boolean = false,
    onPostSplashSkeletonFinished: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = androidx.compose.ui.platform.LocalContext.current
    val cardScale = LocalHomeCardScale.current
    val onLogoClick = remember(viewModel, context) {
        {
            viewModel.toggleCatalogSource { next ->
                android.widget.Toast.makeText(
                    context,
                    "Data source: ${next.label}",
                    android.widget.Toast.LENGTH_SHORT
                ).show()
            }
        }
    }

    val shuffleSession by viewModel.shuffleSession.collectAsStateWithLifecycle()
    val onDirectAnimeClick = remember(onAnimeClick) {
        { animeId: String ->
            ShufflePreviewRegistry.clearForAnime(animeId)
            onAnimeClick(animeId)
        }
    }

    val homeListState = rememberLazyListState()
    val continueRowState = rememberLazyListState()
    val topTvRowState = rememberLazyListState()
    val latestRowState = rememberLazyListState()
    val trendingRowState = rememberLazyListState()
    val topHitsRowState = rememberLazyListState()
    val seasonalRowState = rememberLazyListState()
    val topAllTimeRowState = rememberLazyListState()
    val upcomingRowState = rememberLazyListState()
    val moviesRowState = rememberLazyListState()
    val ovaRowState = rememberLazyListState()
    val specialsRowState = rememberLazyListState()
    val suggestionsRowState = rememberLazyListState()
    val isTvHome = LocalIsTv.current
    val tvHeroPlayFocusRequester = remember { FocusRequester() }
    val restoreFocusRequester = remember { FocusRequester() }
    var restoredInitialTvFocus by remember { mutableStateOf(false) }

    val onHeroPlayClick = remember(onWatchClick) { { anime: AnimeItem -> onWatchClick(anime.id, 1) } }
    val onHeroBannerClick = remember(onDirectAnimeClick) { { anime: AnimeItem -> onDirectAnimeClick(anime.id) } }
    val onSeeAllTopTv = remember(onSeeAllClick) { { onSeeAllClick("Top TV Series", "top_tv") } }
    val onSeeAllLatest = remember(onSeeAllClick) { { onSeeAllClick("New Releases", "latest") } }
    val onSeeAllTrending = remember(onSeeAllClick) { { onSeeAllClick("Most Favorite", "most_favorite") } }
    val onSeeAllTopHits = remember(onSeeAllClick) { { onSeeAllClick("Top Hits Anime", "top_hits") } }
    val onSeeAllSeasonal = remember(onSeeAllClick) { { title: String -> onSeeAllClick(title, "seasonal_current") } }
    val onSeeAllTopAllTime = remember(onSeeAllClick) { { onSeeAllClick("Top All-Time", "top_all_time") } }
    val onSeeAllUpcoming = remember(onSeeAllClick) { { onSeeAllClick("Top Upcoming", "top_upcoming") } }
    val onSeeAllMovies = remember(onSeeAllClick) { { onSeeAllClick("Top Movies", "movies") } }
    val onSeeAllOva = remember(onSeeAllClick) { { onSeeAllClick("Top OVA", "top_ova") } }
    val onSeeAllSpecials = remember(onSeeAllClick) { { onSeeAllClick("Top Specials", "top_specials") } }
    val onSeeAllSuggestions = remember(onSeeAllClick) { { onSeeAllClick("Suggested For You", "mal_suggestions") } }

    when (val current = state) {
        is HomeUiState.Loading -> {
            AniLabHomeSkeleton(modifier = modifier.fillMaxSize())
        }
        is HomeUiState.Error -> {
            AniLabErrorState(
                message = current.message,
                onRetry = viewModel::refresh,
                onResetServerMode = if (current.serverMode != ServerMode.NORMAL) {
                    viewModel::restoreNormalServerAndRefresh
                } else {
                    null
                },
                modifier = modifier
            )
        }
        is HomeUiState.Success -> {
            val rawFeed = current.feed
            val safeGenres = remember(rawFeed.genres) {
                rawFeed.genres.filter(::isSafeShuffleGenre)
            }
            val feed = remember(rawFeed) {
                rawFeed.copy(
                    spotlight = rawFeed.spotlight.filter {
                        isSafeNonRxAnime(it) && (hasValidHomePoster(it) || hasValidHomeImageValue(it.bannerKey))
                    },
                    trending = rawFeed.trending.filter { isSafeNonRxAnime(it) && hasValidHomePoster(it) },
                    latestEpisodes = rawFeed.latestEpisodes.filter { isSafeNonRxAnime(it) && hasValidHomePoster(it) },
                    topAiring = rawFeed.topAiring.filter { isSafeNonRxAnime(it) && hasValidHomePoster(it) },
                    popularMovies = rawFeed.popularMovies.filter { isSafeNonRxAnime(it) && hasValidHomePoster(it) },
                    top100Mal = rawFeed.top100Mal.filter { isSafeNonRxAnime(it) && hasValidHomePoster(it) },
                    topTvSeries = rawFeed.topTvSeries.filter { isSafeNonRxAnime(it) && hasValidHomePoster(it) },
                    seasonalAnime = rawFeed.seasonalAnime.filter { isSafeNonRxAnime(it) && hasValidHomePoster(it) },
                    topUpcoming = rawFeed.topUpcoming.filter { isSafeNonRxAnime(it) && hasValidHomePoster(it) },
                    topOva = rawFeed.topOva.filter { isSafeNonRxAnime(it) && hasValidHomePoster(it) },
                    topSpecials = rawFeed.topSpecials.filter { isSafeNonRxAnime(it) && hasValidHomePoster(it) },
                    personalizedSuggestions = rawFeed.personalizedSuggestions.filter { isSafeNonRxAnime(it) && hasValidHomePoster(it) },
                    customSections = rawFeed.customSections.mapNotNull { sec ->
                        val clean = sec.items.filter { isSafeNonRxAnime(it) && hasValidHomePoster(it) }
                        if (clean.isEmpty()) null else sec.copy(items = clean)
                    }
                )
            }
            val hasAnyShuffleSource = feed.spotlight.isNotEmpty() ||
                feed.trending.isNotEmpty() ||
                feed.topTvSeries.isNotEmpty() ||
                feed.latestEpisodes.isNotEmpty() ||
                feed.topAiring.isNotEmpty() ||
                feed.seasonalAnime.isNotEmpty() ||
                feed.popularMovies.isNotEmpty()
            val shufflePool = remember(feed, shuffleSession.isOpen) {
                if (!shuffleSession.isOpen) {
                    emptyList()
                } else {
                    buildHomeShufflePool(feed)
                }
            }
            val isFeedEmpty = feed.spotlight.isEmpty() &&
                feed.trending.isEmpty() &&
                feed.latestEpisodes.isEmpty() &&
                feed.topTvSeries.isEmpty() &&
                feed.seasonalAnime.isEmpty() &&
                feed.popularMovies.isEmpty()
            if (isFeedEmpty) {
                Box(
                    modifier = modifier
                        .fillMaxSize()
                        .background(AniLabSurface)
                ) {
                    HomeOverlayTopBar(
                        serverMode = current.serverMode,
                        onLogoClick = onLogoClick,
                        onSearchClick = onSearchClick,
                        onNotificationsClick = onNotificationsClick
                    )
                    AniLabEmptyState(
                        title = "No Anime Available",
                        subtitle = "The local test server returned an empty home feed (Empty Test Mode).",
                        actionLabel = "Reload Catalog",
                        onAction = viewModel::restoreNormalServerAndRefresh,
                        modifier = Modifier.align(Alignment.Center)
                    )
                }
            } else {
                val bottomChromePadding = LocalBottomChromePadding.current
                val isHeroVisible by remember(homeListState) {
                    derivedStateOf { homeListState.firstVisibleItemIndex == 0 }
                }
                TrackLazyListScrollPerformance(
                    state = homeListState,
                    screenTag = "HOME_VERTICAL",
                    screenFile = DiagnosticScreen.HOME.fileName
                )
                TrackLazyListScrollPerformance(
                    state = continueRowState,
                    screenTag = "HOME_CONTINUE_ROW",
                    screenFile = DiagnosticScreen.HOME.fileName
                )
                TrackLazyListScrollPerformance(
                    state = topTvRowState,
                    screenTag = "HOME_TOP_TV_ROW",
                    screenFile = DiagnosticScreen.HOME.fileName
                )
                TrackLazyListScrollPerformance(
                    state = latestRowState,
                    screenTag = "HOME_LATEST_ROW",
                    screenFile = DiagnosticScreen.HOME.fileName
                )
                TrackLazyListScrollPerformance(
                    state = trendingRowState,
                    screenTag = "HOME_TRENDING_ROW",
                    screenFile = DiagnosticScreen.HOME.fileName
                )
                TrackLazyListScrollPerformance(
                    state = topHitsRowState,
                    screenTag = "HOME_TOP_HITS_ROW",
                    screenFile = DiagnosticScreen.HOME.fileName
                )
                TrackLazyListScrollPerformance(
                    state = seasonalRowState,
                    screenTag = "HOME_SEASONAL_ROW",
                    screenFile = DiagnosticScreen.HOME.fileName
                )
                TrackLazyListScrollPerformance(
                    state = topAllTimeRowState,
                    screenTag = "HOME_TOP_ALL_TIME_ROW",
                    screenFile = DiagnosticScreen.HOME.fileName
                )
                TrackLazyListScrollPerformance(
                    state = moviesRowState,
                    screenTag = "HOME_MOVIES_ROW",
                    screenFile = DiagnosticScreen.HOME.fileName
                )
                LaunchedEffect(isTvHome, feed.spotlight.isNotEmpty(), showPostSplashSkeleton) {
                    if (!isTvHome || showPostSplashSkeleton || restoredInitialTvFocus) return@LaunchedEffect
                    restoredInitialTvFocus = true
                    kotlinx.coroutines.delay(140L)
                    val savedKey = HomeTvFocusMemory.lastFocusedKey
                    if (savedKey != null && savedKey != "hero_play") {
                        runCatching { restoreFocusRequester.requestFocus() }.onFailure {
                            if (feed.spotlight.isNotEmpty()) {
                                runCatching { tvHeroPlayFocusRequester.requestFocus() }
                            }
                        }
                    } else if (feed.spotlight.isNotEmpty()) {
                        runCatching { tvHeroPlayFocusRequester.requestFocus() }
                    }
                }
                Box(modifier = modifier.fillMaxSize()) {
                    VerticalPriorityHorizontalScroll {
                        LazyColumn(
                            state = homeListState,
                            contentPadding = PaddingValues(bottom = 84.dp + bottomChromePadding),
                            modifier = Modifier
                                .fillMaxSize()
                                .background(AniLabSurface)
                                .testTag("home_list")
                        ) {
                        if (feed.spotlight.isNotEmpty()) {
                            item(key = "hero_spotlight", contentType = "hero_spotlight") {
                                if (LocalIsTv.current) {
                                    TvHeroSlider(
                                        items = feed.spotlight,
                                        watchlistIds = current.watchlistIds,
                                        serverMode = current.serverMode,
                                        isHeroVisibleProvider = { isHeroVisible },
                                        isParentScrollingProvider = { homeListState.isScrollInProgress },
                                        onFetchLogoUrl = viewModel::fetchTitleLogoUrl,
                                        onPlayClick = { anime ->
                                            HomeTvFocusMemory.lastFocusedKey = "hero_play"
                                            onHeroPlayClick(anime)
                                        },
                                        onToggleWatchlist = viewModel::toggleWatchlist,
                                        onBannerClick = { anime ->
                                            HomeTvFocusMemory.lastFocusedKey = "hero_play"
                                            onHeroBannerClick(anime)
                                        },
                                        onLogoClick = onLogoClick,
                                        onSearchClick = onSearchClick,
                                        onNotificationsClick = onNotificationsClick,
                                        playButtonFocusRequester = tvHeroPlayFocusRequester
                                    )
                                } else {
                                    HomeHeroSlider(
                                        items = feed.spotlight,
                                        watchlistIds = current.watchlistIds,
                                        serverMode = current.serverMode,
                                        isHeroVisibleProvider = { isHeroVisible },
                                        isParentScrollingProvider = { homeListState.isScrollInProgress },
                                        onPlayClick = onHeroPlayClick,
                                        onToggleWatchlist = viewModel::toggleWatchlist,
                                        onBannerClick = onHeroBannerClick,
                                        onLogoClick = onLogoClick,
                                        onSearchClick = onSearchClick,
                                        onNotificationsClick = onNotificationsClick
                                    )
                                }
                            }
                        }

                        if (current.continueWatching.isNotEmpty()) {
                            item(key = "continue_watching", contentType = "continue_watching") {
                                Column(modifier = Modifier.fillMaxWidth()) {
                                    Spacer(modifier = Modifier.height(22.dp))
                                    SectionHeader(
                                        title = "Continue Watching",
                                        actionLabel = null
                                    )
                                    Spacer(modifier = Modifier.height(12.dp))
                                    val isTvRow = LocalIsTv.current
                                    LazyRow(
                                        state = continueRowState,
                                        contentPadding = if (isTvRow) PaddingValues(horizontal = 28.dp, vertical = 10.dp) else RowContentPadding,
                                        horizontalArrangement = Arrangement.spacedBy(if (isTvRow) 14.dp else 12.dp)
                                    ) {
                                        itemsIndexed(
                                            items = current.continueWatching,
                                            key = { index, progress -> "${progress.animeId}_$index" },
                                            contentType = { _, _ -> "continue_card" }
                                        ) { cwIndex, progress ->
                                            val focusKey = "cw_${progress.animeId}"
                                            val isLastCw = cwIndex == current.continueWatching.lastIndex
                                            val onResume = remember(onWatchClick, progress.animeId, progress.episodeNumber, focusKey) {
                                                {
                                                    HomeTvFocusMemory.lastFocusedKey = focusKey
                                                    onWatchClick(progress.animeId, progress.episodeNumber)
                                                }
                                            }
                                            val onDetail = remember(onDirectAnimeClick, progress.animeId, focusKey) {
                                                {
                                                    HomeTvFocusMemory.lastFocusedKey = focusKey
                                                    onDirectAnimeClick(progress.animeId)
                                                }
                                            }
                                            val onRemove = remember(viewModel, progress.animeId) {
                                                { viewModel.removeContinueWatching(progress.animeId) }
                                            }
                                            ContinueWatchingCard(
                                                progress = progress,
                                                onResumeClick = onResume,
                                                onDetailClick = onDetail,
                                                onRemove = onRemove,
                                                modifier = Modifier
                                                    .then(
                                                        if (isTvRow && HomeTvFocusMemory.lastFocusedKey == focusKey) {
                                                            Modifier.focusRequester(restoreFocusRequester)
                                                        } else {
                                                            Modifier
                                                        }
                                                    )
                                                    .then(
                                                        if (isTvRow && isLastCw) {
                                                            Modifier.focusProperties { right = FocusRequester.Cancel }
                                                        } else {
                                                            Modifier
                                                        }
                                                    )
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        if (feed.customSections.isNotEmpty()) {
                            itemsIndexed(
                                items = feed.customSections,
                                key = { index, sec -> "custom_${sec.id}_$index" },
                                contentType = { _, _ -> "poster_row" }
                            ) { secIdx, sec ->
                                val rowState = rememberLazyListState()
                                val seeAllKey = sec.seeAllKey.ifBlank { "top_tv" }
                                HomePosterSection(
                                    title = sec.title,
                                    items = sec.items,
                                    listState = rowState,
                                    sectionKey = "custom_${sec.id}",
                                    isBottomRow = secIdx == feed.customSections.lastIndex,
                                    restoreFocusRequester = restoreFocusRequester,
                                    onSeeAllClick = { onSeeAllClick(sec.title, seeAllKey) },
                                    onAnimeClick = onDirectAnimeClick
                                )
                            }
                        } else {
                        val bottomSectionKey = when {
                            feed.personalizedSuggestions.isNotEmpty() -> "mal_suggestions"
                            feed.topSpecials.isNotEmpty() -> "top_specials"
                            feed.topOva.isNotEmpty() -> "top_ova"
                            feed.popularMovies.isNotEmpty() -> "top_movies"
                            feed.topUpcoming.isNotEmpty() -> "top_upcoming"
                            feed.top100Mal.isNotEmpty() -> "top_all_time"
                            feed.seasonalAnime.isNotEmpty() -> "seasonal_current"
                            feed.topTvSeries.isNotEmpty() && feed.topAiring.isNotEmpty() -> "top_hits"
                            feed.trending.isNotEmpty() -> "most_favorite"
                            feed.latestEpisodes.isNotEmpty() -> "latest_episodes"
                            else -> "top_tv"
                        }
                        val topTvItems = feed.topTvSeries.ifEmpty { feed.topAiring }
                        if (topTvItems.isNotEmpty()) {
                            item(key = "top_tv", contentType = "poster_row") {
                                HomePosterSection(
                                    title = "Top TV Series",
                                    items = topTvItems,
                                    listState = topTvRowState,
                                    sectionKey = "top_tv",
                                    isBottomRow = bottomSectionKey == "top_tv",
                                    restoreFocusRequester = restoreFocusRequester,
                                    onSeeAllClick = onSeeAllTopTv,
                                    onAnimeClick = onDirectAnimeClick
                                )
                            }
                        }

                        if (feed.latestEpisodes.isNotEmpty()) {
                            item(key = "latest_episodes", contentType = "poster_row") {
                                HomePosterSection(
                                    title = "New Releases",
                                    items = feed.latestEpisodes,
                                    listState = latestRowState,
                                    sectionKey = "latest_episodes",
                                    isBottomRow = bottomSectionKey == "latest_episodes",
                                    restoreFocusRequester = restoreFocusRequester,
                                    onSeeAllClick = onSeeAllLatest,
                                    onAnimeClick = onDirectAnimeClick
                                )
                            }
                        }

                        if (feed.trending.isNotEmpty()) {
                            item(key = "most_favorite", contentType = "poster_row") {
                                HomePosterSection(
                                    title = "Most Favorite",
                                    items = feed.trending,
                                    listState = trendingRowState,
                                    sectionKey = "most_favorite",
                                    isBottomRow = bottomSectionKey == "most_favorite",
                                    restoreFocusRequester = restoreFocusRequester,
                                    onSeeAllClick = onSeeAllTrending,
                                    onAnimeClick = onDirectAnimeClick
                                )
                            }
                        }
                        if (feed.topTvSeries.isNotEmpty() && feed.topAiring.isNotEmpty()) {
                            item(key = "top_hits", contentType = "poster_row") {
                                HomePosterSection(
                                    title = "Top Hits Anime",
                                    items = feed.topAiring,
                                    listState = topHitsRowState,
                                    sectionKey = "top_hits",
                                    isBottomRow = bottomSectionKey == "top_hits",
                                    restoreFocusRequester = restoreFocusRequester,
                                    onSeeAllClick = onSeeAllTopHits,
                                    onAnimeClick = onDirectAnimeClick
                                )
                            }
                        }

                        if (feed.seasonalAnime.isNotEmpty()) {
                            val seasonTitle = feed.seasonalTitle.ifBlank { "Current Season" }
                            item(key = "seasonal_current", contentType = "poster_row") {
                                HomePosterSection(
                                    title = seasonTitle,
                                    items = feed.seasonalAnime,
                                    listState = seasonalRowState,
                                    sectionKey = "seasonal_current",
                                    isBottomRow = bottomSectionKey == "seasonal_current",
                                    restoreFocusRequester = restoreFocusRequester,
                                    onSeeAllClick = { onSeeAllSeasonal(seasonTitle) },
                                    onAnimeClick = onDirectAnimeClick
                                )
                            }
                        }

                        if (feed.top100Mal.isNotEmpty()) {
                            item(key = "top_all_time", contentType = "poster_row") {
                                HomePosterSection(
                                    title = "Top All-Time",
                                    items = feed.top100Mal,
                                    listState = topAllTimeRowState,
                                    sectionKey = "top_all_time",
                                    isBottomRow = bottomSectionKey == "top_all_time",
                                    restoreFocusRequester = restoreFocusRequester,
                                    onSeeAllClick = onSeeAllTopAllTime,
                                    onAnimeClick = onDirectAnimeClick
                                )
                            }
                        }

                        if (feed.topUpcoming.isNotEmpty()) {
                            item(key = "top_upcoming", contentType = "poster_row") {
                                HomePosterSection(
                                    title = "Top Upcoming",
                                    items = feed.topUpcoming,
                                    listState = upcomingRowState,
                                    sectionKey = "top_upcoming",
                                    isBottomRow = bottomSectionKey == "top_upcoming",
                                    restoreFocusRequester = restoreFocusRequester,
                                    onSeeAllClick = onSeeAllUpcoming,
                                    onAnimeClick = onDirectAnimeClick
                                )
                            }
                        }

                        if (feed.popularMovies.isNotEmpty()) {
                            item(key = "top_movies", contentType = "poster_row") {
                                HomePosterSection(
                                    title = "Top Movies",
                                    items = feed.popularMovies,
                                    listState = moviesRowState,
                                    sectionKey = "top_movies",
                                    isBottomRow = bottomSectionKey == "top_movies",
                                    restoreFocusRequester = restoreFocusRequester,
                                    onSeeAllClick = onSeeAllMovies,
                                    onAnimeClick = onDirectAnimeClick
                                )
                            }
                        }

                        if (feed.topOva.isNotEmpty()) {
                            item(key = "top_ova", contentType = "poster_row") {
                                HomePosterSection(
                                    title = "Top OVA",
                                    items = feed.topOva,
                                    listState = ovaRowState,
                                    sectionKey = "top_ova",
                                    isBottomRow = bottomSectionKey == "top_ova",
                                    restoreFocusRequester = restoreFocusRequester,
                                    onSeeAllClick = onSeeAllOva,
                                    onAnimeClick = onDirectAnimeClick
                                )
                            }
                        }

                        if (feed.topSpecials.isNotEmpty()) {
                            item(key = "top_specials", contentType = "poster_row") {
                                HomePosterSection(
                                    title = "Top Specials",
                                    items = feed.topSpecials,
                                    listState = specialsRowState,
                                    sectionKey = "top_specials",
                                    isBottomRow = bottomSectionKey == "top_specials",
                                    restoreFocusRequester = restoreFocusRequester,
                                    onSeeAllClick = onSeeAllSpecials,
                                    onAnimeClick = onDirectAnimeClick
                                )
                            }
                        }

                        if (feed.personalizedSuggestions.isNotEmpty()) {
                            item(key = "mal_suggestions", contentType = "poster_row") {
                                HomePosterSection(
                                    title = "Suggested For You",
                                    items = feed.personalizedSuggestions,
                                    listState = suggestionsRowState,
                                    sectionKey = "mal_suggestions",
                                    isBottomRow = true,
                                    restoreFocusRequester = restoreFocusRequester,
                                    onSeeAllClick = onSeeAllSuggestions,
                                    onAnimeClick = onDirectAnimeClick
                                )
                            }
                        }
                        }
                    }
                    }

                    if (hasAnyShuffleSource && !shuffleSession.isOpen) {
                        ShuffleFloatingButton(
                            onClick = { viewModel.openShuffleOverlay(buildHomeShufflePool(feed)) },
                            modifier = Modifier
                                .align(Alignment.BottomEnd)
                                .padding(end = 18.dp, bottom = bottomChromePadding + 14.dp)
                        )
                    }

                    if (shuffleSession.isOpen && (shuffleSession.deck.isNotEmpty() || shufflePool.isNotEmpty() || safeGenres.isNotEmpty())) {
                        ShuffleDeckOverlay(
                            session = shuffleSession,
                            fallbackPool = shufflePool,
                            availableGenres = safeGenres,
                            watchlistIds = current.watchlistIds,
                            onFetchRandomGenre = viewModel::fetchRandomGenreShuffleBatch,
                            onUpdateDeck = viewModel::updateShuffleDeck,
                            onOpeningCompleted = viewModel::markShuffleOpeningCompleted,
                            onAdvance = viewModel::advanceShuffleCard,
                            onUndo = viewModel::undoShuffleCard,
                            onReshuffle = viewModel::triggerShuffleReshuffle,
                            onAnimeClick = { anime, rarity ->
                                // Keep Shuffle session open so Back resumes on the exact same card!
                                ShufflePreviewRegistry.markOpenedFromShuffle(anime.id, rarity.title)
                                onAnimeClick(anime.id)
                            },
                            onSaveWithRarity = viewModel::saveShuffleWatchlistWithRarity,
                            onRemoveWatchlist = { anime -> viewModel.toggleWatchlist(anime, true) },
                            onClose = viewModel::closeShuffleOverlay,
                            modifier = Modifier.fillMaxSize()
                        )
                    }

                    // One-shot post-splash skeleton overlay: keeps cached Home mounted underneath
                    // while preloading above-the-fold hero + row posters so Home reveals smoothly
                    // with minimal crossfade and zero scroll lag.
                    var keepPostSplashSkeleton by remember { mutableStateOf(showPostSplashSkeleton) }
                    LaunchedEffect(showPostSplashSkeleton) {
                        if (!showPostSplashSkeleton) {
                            keepPostSplashSkeleton = false
                            return@LaunchedEffect
                        }
                        keepPostSplashSkeleton = true
                        val startMs = System.nanoTime() / 1_000_000L
                        val targets = buildList {
                            feed.spotlight.firstOrNull()?.let { hero ->
                                val key = hero.bannerKey.ifBlank { hero.posterKey }.trim()
                                if (key.isNotEmpty()) {
                                    add(Triple(key, 1080 to 640, Scale.FIT))
                                }
                            }
                            current.continueWatching.take(4).forEach { cw ->
                                val key = (PosterResolver.peekHomeCardPoster(cw.animeId) ?: cw.posterKey).trim()
                                if (key.isNotEmpty()) {
                                    add(Triple(key, 225 to 300, Scale.FILL))
                                }
                            }
                            val cardW = (225 * cardScale).toInt().coerceIn(180, 420)
                            val cardH = (300 * cardScale).toInt().coerceIn(240, 560)
                            val row1 = feed.topTvSeries.ifEmpty { feed.topAiring }
                            row1.take(4).forEach { item ->
                                val key = item.posterKey.trim()
                                if (key.isNotEmpty()) add(Triple(key, cardW to cardH, Scale.FILL))
                            }
                            feed.latestEpisodes.take(4).forEach { item ->
                                val key = item.posterKey.trim()
                                if (key.isNotEmpty()) add(Triple(key, cardW to cardH, Scale.FILL))
                            }
                        }.distinctBy { it.first }

                        val loader = Coil.imageLoader(context)
                        val useOriginal = AniLabPerfConfig.isOriginalPosterQuality()
                        val useHardware = AniLabPerfConfig.shouldUseHardwareBitmaps()
                        val useRgb565 = AniLabPerfConfig.shouldUseRgb565()
                        val bitmapTag = if (useOriginal) "${AniLabPerfConfig.bitmapMode.tag}_orig" else AniLabPerfConfig.bitmapMode.tag

                        withTimeoutOrNull(1400L) {
                            coroutineScope {
                                targets.map { (key, dims, imgScale) ->
                                    async {
                                        val imageData = PosterResolver.resolveImageData(key)
                                        val reqW = if (useOriginal) 0 else AniLabPerfConfig.scaledPx(dims.first)
                                        val reqH = if (useOriginal) 0 else AniLabPerfConfig.scaledPx(dims.second)
                                        val memKey = PosterResolver.memoryCacheKey(
                                            imageData = imageData,
                                            widthPx = reqW,
                                            heightPx = reqH,
                                            scale = imgScale,
                                            bitmapModeTag = bitmapTag
                                        )
                                        val req = ImageRequest.Builder(context)
                                            .data(imageData)
                                            .memoryCacheKey(memKey)
                                            .apply {
                                                if (useOriginal) {
                                                    size(CoilSize.ORIGINAL)
                                                    precision(Precision.EXACT)
                                                } else {
                                                    size(reqW, reqH)
                                                    precision(Precision.INEXACT)
                                                }
                                            }
                                            .scale(imgScale)
                                            .allowHardware(useHardware)
                                            .allowRgb565(useRgb565)
                                            .memoryCachePolicy(CachePolicy.ENABLED)
                                            .diskCachePolicy(CachePolicy.ENABLED)
                                            .networkCachePolicy(CachePolicy.ENABLED)
                                            .build()
                                        val res = runCatching { loader.execute(req) }.getOrNull()
                                        if (res is SuccessResult) {
                                            PosterResolver.markImageLoaded(key)
                                        }
                                    }
                                }.awaitAll()
                            }
                        }

                        val elapsed = (System.nanoTime() / 1_000_000L) - startMs
                        val minWait = 420L - elapsed
                        if (minWait > 0L) delay(minWait)
                        keepPostSplashSkeleton = false
                        delay(220L)
                        onPostSplashSkeletonFinished()
                    }

                    AnimatedVisibility(
                        visible = keepPostSplashSkeleton,
                        exit = fadeOut(animationSpec = tween(220)),
                        modifier = Modifier.fillMaxSize()
                    ) {
                        AniLabHomeSkeleton(
                            modifier = Modifier
                                .fillMaxSize()
                                .testTag("home_post_splash_skeleton")
                        )
                    }
                }
            }
        }
    }
}

private object HomeTvFocusMemory {
    var lastFocusedKey: String? = null
}

@Composable
private fun HomePosterSection(
    title: String,
    items: List<AnimeItem>,
    listState: LazyListState,
    onSeeAllClick: () -> Unit,
    onAnimeClick: (String) -> Unit,
    sectionKey: String = title,
    isBottomRow: Boolean = false,
    restoreFocusRequester: FocusRequester? = null
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Spacer(modifier = Modifier.height(22.dp))
        SectionHeader(
            title = title,
            actionLabel = "See all",
            onActionClick = onSeeAllClick
        )
        Spacer(modifier = Modifier.height(12.dp))
        HorizontalPosterRow(
            items = items,
            listState = listState,
            onAnimeClick = onAnimeClick,
            sectionKey = sectionKey,
            isBottomRow = isBottomRow,
            restoreFocusRequester = restoreFocusRequester
        )
    }
}

@Composable
private fun HomeOverlayTopBar(
    serverMode: ServerMode,
    onLogoClick: () -> Unit,
    onSearchClick: () -> Unit,
    onNotificationsClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(start = 24.dp, end = 16.dp, top = 12.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .minimumInteractiveComponentSize()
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
                Spacer(modifier = Modifier.width(10.dp))
                ServerModePill(serverMode = serverMode)
            }
        }

        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(
                onClick = onSearchClick,
                modifier = Modifier
                    .size(44.dp)
                    .minimumInteractiveComponentSize()
                    .testTag("top_search_button")
            ) {
                Image(
                    painter = painterResource(id = R.drawable.ic_search),
                    contentDescription = "Search anime",
                    modifier = Modifier.size(22.dp)
                )
            }
            Spacer(modifier = Modifier.width(8.dp))
            IconButton(
                onClick = onNotificationsClick,
                modifier = Modifier
                    .size(44.dp)
                    .minimumInteractiveComponentSize()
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

@Composable
private fun HomeHeroSlider(
    items: List<AnimeItem>,
    watchlistIds: Set<String>,
    serverMode: ServerMode,
    isHeroVisibleProvider: () -> Boolean,
    isParentScrollingProvider: () -> Boolean,
    onPlayClick: (AnimeItem) -> Unit,
    onToggleWatchlist: (AnimeItem, Boolean) -> Unit,
    onBannerClick: (AnimeItem) -> Unit,
    onLogoClick: () -> Unit,
    onSearchClick: () -> Unit,
    onNotificationsClick: () -> Unit
) {
    val reduceAnimations = LocalReduceAnimations.current
    val perfSignature = LocalPerfSignature.current
    val heroAutoSlideEnabled = AniLabPerfConfig.heroAutoSlideEnabled
    val pagerState = rememberPagerState(pageCount = { items.size })
    TrackPagerScrollPerformance(
        state = pagerState,
        screenTag = "HOME_HERO_PAGER",
        screenFile = DiagnosticScreen.HOME.fileName
    )
    LaunchedEffect(items.size, reduceAnimations, heroAutoSlideEnabled, perfSignature) {
        if (items.size > 1 && heroAutoSlideEnabled) {
            while (true) {
                delay(5000L)
                if (!pagerState.isScrollInProgress &&
                    isHeroVisibleProvider() &&
                    !isParentScrollingProvider()
                ) {
                    val nextPage = (pagerState.currentPage + 1) % items.size
                    AniLabDiagnosticLogger.recordUiAnimationEvent("HERO_AUTO_SLIDE", "page=$nextPage")
                    if (reduceAnimations) {
                        pagerState.scrollToPage(nextPage)
                    } else {
                        pagerState.animateScrollToPage(
                            page = nextPage,
                            animationSpec = tween(durationMillis = 420, easing = HomeOvershootEasing)
                        )
                    }
                }
            }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(400.dp)
    ) {
        HorizontalPager(
            state = pagerState,
            beyondViewportPageCount = if (reduceAnimations) 0 else 1,
            modifier = Modifier.fillMaxSize()
        ) { page ->
            val anime = items[page]
            val onClick = remember(onBannerClick, anime) { { onBannerClick(anime) } }
            AsyncPosterImage(
                posterKeyOrUrl = anime.bannerKey.ifBlank { anime.posterKey },
                contentDescription = anime.title,
                targetWidthPx = 1080,
                targetHeightPx = 640,
                modifier = Modifier
                    .fillMaxSize()
                    .clickable(onClick = onClick),
                contentScale = ContentScale.Crop,
                scale = Scale.FIT,
                precision = Precision.INEXACT
            )
        }

        // Seamless bottom blend into AniLabSurface (reactive for pure black vs gray theme)
        val surfaceColor = AniLabSurface
        val heroBottomFadeBrush = remember(surfaceColor) {
            Brush.verticalGradient(
                colors = listOf(
                    Color.Transparent,
                    surfaceColor.copy(alpha = 0.60f),
                    surfaceColor
                )
            )
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(176.dp)
                .align(Alignment.BottomCenter)
                .background(heroBottomFadeBrush)
        )

        // Floating top bar (ic_app + ic_search + ic_notification)
        HomeOverlayTopBar(
            serverMode = serverMode,
            onLogoClick = onLogoClick,
            onSearchClick = onSearchClick,
            onNotificationsClick = onNotificationsClick,
            modifier = Modifier.align(Alignment.TopCenter)
        )

        HomeHeroOverlayBottom(
            items = items,
            pagerState = pagerState,
            watchlistIds = watchlistIds,
            reduceAnimations = reduceAnimations,
            onPlayClick = onPlayClick,
            onToggleWatchlist = onToggleWatchlist,
            onBannerClick = onBannerClick,
            modifier = Modifier.align(Alignment.BottomStart)
        )
    }
}

@Composable
private fun HomeHeroOverlayBottom(
    items: List<AnimeItem>,
    pagerState: PagerState,
    watchlistIds: Set<String>,
    reduceAnimations: Boolean,
    onPlayClick: (AnimeItem) -> Unit,
    onToggleWatchlist: (AnimeItem, Boolean) -> Unit,
    onBannerClick: (AnimeItem) -> Unit,
    modifier: Modifier = Modifier
) {
    val currentPage by remember { derivedStateOf { pagerState.currentPage.coerceIn(0, items.lastIndex) } }
    val currentAnime = items[currentPage]
    val inWatchlist = currentAnime.id in watchlistIds
    val genreLine = remember(currentAnime.id) { currentAnime.genres.joinToString(", ") }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(start = 24.dp, end = 24.dp, bottom = 18.dp)
    ) {
        Text(
            text = currentAnime.title,
            style = MaterialTheme.typography.headlineSmall.copy(
                fontSize = 24.sp,
                fontWeight = FontWeight.Bold
            ),
            color = Color.White,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.clickable { onBannerClick(currentAnime) }
        )
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = genreLine,
            style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp),
            color = Color.White,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Spacer(modifier = Modifier.height(12.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Button(
                    onClick = { onPlayClick(currentAnime) },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = AniLabRed,
                        contentColor = Color.White
                    ),
                    shape = HomePillShape,
                    contentPadding = HeroButtonPadding,
                    modifier = Modifier
                        .height(34.dp)
                        .testTag("hero_play_button")
                ) {
                    Image(
                        painter = painterResource(id = R.drawable.ic_play_home),
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                        colorFilter = ColorFilter.tint(Color.White)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "Play",
                        style = MaterialTheme.typography.labelLarge.copy(
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold
                        )
                    )
                }

                OutlinedButton(
                    onClick = { onToggleWatchlist(currentAnime, inWatchlist) },
                    shape = HomePillShape,
                    border = BorderStroke(1.5.dp, if (inWatchlist) AniLabRed else Color.White),
                    colors = ButtonDefaults.outlinedButtonColors(
                        containerColor = Color.Transparent,
                        contentColor = if (inWatchlist) AniLabRed else Color.White
                    ),
                    contentPadding = HeroButtonPadding,
                    modifier = Modifier
                        .height(34.dp)
                        .testTag("hero_mylist_button")
                ) {
                    if (inWatchlist) {
                        Icon(
                            imageVector = Icons.Rounded.Check,
                            contentDescription = null,
                            tint = AniLabRed,
                            modifier = Modifier.size(16.dp)
                        )
                    } else {
                        Image(
                            painter = painterResource(id = R.drawable.ic_add),
                            contentDescription = null,
                            modifier = Modifier.size(14.dp),
                            colorFilter = ColorFilter.tint(Color.White)
                        )
                    }
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "My List",
                        style = MaterialTheme.typography.labelLarge.copy(
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold
                        ),
                        color = if (inWatchlist) AniLabRed else Color.White
                    )
                }
            }

            HomeHeroPagerDots(
                count = items.size,
                pagerState = pagerState,
                reduceAnimations = reduceAnimations
            )
        }
    }
}

@Composable
private fun HomeHeroPagerDots(
    count: Int,
    pagerState: PagerState,
    reduceAnimations: Boolean
) {
    if (count <= 0) return
    val totalWidthDp = remember(count) { (11 * count + 5).dp }
    val inactiveColor = Color.White.copy(alpha = 0.45f)

    Canvas(
        modifier = Modifier
            .width(totalWidthDp)
            .height(6.dp)
    ) {
        val dotHeight = size.height
        val baseWidth = 6.dp.toPx()
        val extraWidth = 10.dp.toPx()
        val gap = 5.dp.toPx()
        val radius = CornerRadius(dotHeight / 2f, dotHeight / 2f)
        val activePos = if (reduceAnimations) {
            pagerState.currentPage.coerceIn(0, count - 1).toFloat()
        } else {
            (pagerState.currentPage + pagerState.currentPageOffsetFraction)
                .coerceIn(0f, (count - 1).toFloat())
        }

        var x = 0f
        for (i in 0 until count) {
            val weight = (1f - abs(activePos - i)).coerceIn(0f, 1f)
            val width = baseWidth + extraWidth * weight
            val color = if (weight >= 0.99f) {
                AniLabRed
            } else if (weight <= 0.01f) {
                inactiveColor
            } else {
                lerp(inactiveColor, AniLabRed, weight)
            }
            drawRoundRect(
                color = color,
                topLeft = Offset(x, 0f),
                size = Size(width, dotHeight),
                cornerRadius = radius
            )
            x += width + gap
        }
    }
}

private fun hasValidHomeImageValue(raw: String): Boolean {
    val value = raw.trim()
    return value.isNotBlank() &&
        !value.equals("null", ignoreCase = true) &&
        (value.startsWith("http", ignoreCase = true) || value.startsWith("/") || value.startsWith("img_"))
}

private fun hasValidHomePoster(item: AnimeItem): Boolean = hasValidHomeImageValue(item.posterKey)

private fun buildHomeShufflePool(feed: com.example.data.model.HomeFeedResponse): List<AnimeItem> {
    val combined = buildList {
        addAll(feed.spotlight)
        addAll(feed.trending)
        addAll(feed.topTvSeries)
        addAll(feed.topAiring)
        addAll(feed.seasonalAnime)
        addAll(feed.latestEpisodes)
        addAll(feed.top100Mal)
        addAll(feed.popularMovies)
        addAll(feed.topUpcoming)
        addAll(feed.topOva)
        addAll(feed.topSpecials)
        addAll(feed.personalizedSuggestions)
    }
    return combined
        .filter { isSafeNonRxAnime(it) && hasValidHomePoster(it) }
        .distinctBy { item ->
            val malId = item.malId
            if (malId != null && malId > 0) "mal:$malId"
            else "id:${item.id}"
        }
}

@Composable
private fun HorizontalPosterRow(
    items: List<AnimeItem>,
    listState: LazyListState,
    onAnimeClick: (String) -> Unit,
    sectionKey: String = "row",
    isBottomRow: Boolean = false,
    restoreFocusRequester: FocusRequester? = null
) {
    val isTv = LocalIsTv.current
    val cardScale = LocalHomeCardScale.current
    val showCardTitle = LocalShowHomeCardTitle.current || isTv
    val baseWidth = if (isTv) 158f else 150f
    val cardWidthDp = remember(cardScale, isTv) { (baseWidth * cardScale).dp }
    val cardWidthModifier = remember(cardWidthDp) { Modifier.width(cardWidthDp) }
    LazyRow(
        state = listState,
        contentPadding = if (isTv) PaddingValues(horizontal = 28.dp, vertical = 10.dp) else RowContentPadding,
        horizontalArrangement = Arrangement.spacedBy(if (isTv) 14.dp else 8.dp)
    ) {
        itemsIndexed(
            items = items,
            key = { index, anime -> "${anime.id}_$index" },
            contentType = { _, _ -> "poster_card" }
        ) { index, anime ->
            val focusKey = "${sectionKey}_${anime.id}"
            val isLast = index == items.lastIndex
            val onCardClick = remember(onAnimeClick, anime.id, focusKey) {
                {
                    if (isTv) HomeTvFocusMemory.lastFocusedKey = focusKey
                    onAnimeClick(anime.id)
                }
            }
            Column(modifier = cardWidthModifier) {
                AnimePosterCard(
                    anime = anime,
                    onClick = onCardClick,
                    modifier = Modifier
                        .fillMaxWidth()
                        .then(
                            if (isTv && restoreFocusRequester != null && HomeTvFocusMemory.lastFocusedKey == focusKey) {
                                Modifier.focusRequester(restoreFocusRequester)
                            } else {
                                Modifier
                            }
                        )
                        .then(
                            if (isTv && (isLast || isBottomRow)) {
                                Modifier.focusProperties {
                                    if (isLast) right = FocusRequester.Cancel
                                    if (isBottomRow) down = FocusRequester.Cancel
                                }
                            } else {
                                Modifier
                            }
                        )
                        .then(
                            if (isTv) {
                                Modifier.onFocusChanged {
                                    if (it.isFocused) HomeTvFocusMemory.lastFocusedKey = focusKey
                                }
                            } else {
                                Modifier
                            }
                        ),
                    aspectRatio = 150f / 200f,
                    scaleBadgesWithCard = true
                )
                if (showCardTitle) {
                    Spacer(modifier = Modifier.height(if (isTv) 7.dp else 5.dp))
                    Text(
                        text = anime.title,
                        style = MaterialTheme.typography.bodySmall.copy(
                            fontSize = if (isTv) 13.sp else 12.sp,
                            fontWeight = if (isTv) FontWeight.SemiBold else FontWeight.Medium,
                            lineHeight = 16.sp
                        ),
                        color = Color.White.copy(alpha = 0.94f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }
    }
}

