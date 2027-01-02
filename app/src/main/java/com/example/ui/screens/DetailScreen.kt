package com.example.ui.screens

import android.content.Intent
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import com.example.ui.components.AniLabIcons
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import kotlinx.coroutines.delay
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import com.example.util.LocalIsTv
import com.example.util.tvFocusGlow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.size.Scale
import com.example.R
import com.example.data.local.RelatedLayoutMode
import com.example.data.model.AnimeComment
import com.example.data.model.EpisodeItem
import com.example.data.model.ServerMode
import com.example.data.model.WatchlistStatus
import com.example.ui.components.AniLabEpisodesRowSkeleton
import com.example.ui.components.AniLabErrorState
import com.example.ui.components.AniLabLoadingSkeleton
import com.example.ui.components.AnimePosterCard
import com.example.ui.components.AsyncPosterImage
import com.example.ui.components.LiquidMorphPosterImage
import com.example.ui.components.LocalNavigateToDownloads
import com.example.data.model.LiveChatMessage
import com.example.data.model.SharedAnimeCard
import com.example.ui.components.AnimeCharactersRow
import com.example.ui.components.AnimeCommentThreadItem
import com.example.ui.components.CommentCardHeaderChip
import com.example.ui.components.CommentListSkeleton
import com.example.ui.components.CommentModeIconButtons
import com.example.ui.components.CommentNameRequiredDialog
import com.example.ui.components.CommentTabMode
import com.example.ui.components.DetailRarityAmbientOverlay
import com.example.ui.components.EnhancedCommentComposer
import com.example.ui.components.LiveChatThreadItem
import com.example.ui.components.LocalReduceAnimations
import com.example.ui.components.groupLiveChatThreads
import com.example.ui.components.PosterResolver
import com.example.ui.components.RarityBadgePill
import com.example.ui.components.SfwGifPickerSheet
import com.example.ui.components.ShuffleRarity
import com.example.ui.components.VerticalPriorityHorizontalScroll
import com.example.ui.theme.AniLabAvatarBg
import com.example.ui.theme.AniLabButtonGray
import com.example.ui.theme.AniLabCard
import com.example.ui.theme.AniLabFiller
import com.example.ui.theme.AniLabRed
import com.example.ui.theme.AniLabSurface
import com.example.ui.theme.AniLabTextBody
import com.example.ui.theme.AniLabTextMuted
import com.example.ui.theme.AniLabTextSecondary
import com.example.data.remote.comments.ProfanityFilter
import com.example.data.remote.comments.ReservedNameFilter
import com.example.ui.viewmodel.DetailUiState
import com.example.ui.viewmodel.DetailViewModel
import kotlinx.coroutines.launch

private val DetailEpisodeCardShape = RoundedCornerShape(12.dp)
private val DetailFillerBadgeShape = RoundedCornerShape(6.dp)
private val DetailPillShape = RoundedCornerShape(100.dp)
private val DetailBackdropTopBrush = Brush.verticalGradient(
    colors = listOf(Color(0xBB181A20), Color.Transparent)
)
private val DetailEpisodeScrimBrush = Brush.verticalGradient(
    colors = listOf(Color(0x22121318), Color.Transparent, Color(0xCC121318))
)

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun DetailScreen(
    viewModel: DetailViewModel,
    onBack: () -> Unit,
    onPlayEpisode: (String, Int) -> Unit,
    onRelatedAnimeClick: (String) -> Unit,
    onGenreClick: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val reduceAnimations = LocalReduceAnimations.current
    val isTv = LocalIsTv.current

    AnimatedContent(
        targetState = state,
        contentKey = { it::class },
        transitionSpec = {
            if (reduceAnimations) {
                fadeIn(tween(1)) togetherWith fadeOut(tween(1))
            } else {
                fadeIn(tween(90)) togetherWith fadeOut(tween(60))
            }
        },
        label = "detail_state_transition"
    ) { current ->
        when (current) {
            is DetailUiState.Loading -> AniLabLoadingSkeleton(modifier = modifier)
            is DetailUiState.Error -> AniLabErrorState(
                message = current.message,
                onRetry = viewModel::loadDetail,
                onResetServerMode = if (current.serverMode != ServerMode.NORMAL) {
                    viewModel::restoreNormalServerAndReload
                } else {
                    null
                },
                modifier = modifier
            )
            is DetailUiState.Success -> {
            val anime = current.anime
            val inWatchlist = current.watchlistEntry != null
            val summonRarity = remember(current.summonRarityTitle) {
                ShuffleRarity.fromTitle(current.summonRarityTitle)
            }
            var episodeQuery by remember { mutableStateOf("") }
            var showFullSynopsisSheet by remember { mutableStateOf(false) }
            var showDownloadSheet by remember { mutableStateOf(false) }
            var showRatingSheet by remember { mutableStateOf(false) }
            var selectedBottomTab by remember { mutableIntStateOf(0) } // 0 = More like this, 1 = Comments
            var commentDraft by remember { mutableStateOf("") }
            var selectedGifUrl by remember { mutableStateOf<String?>(null) }
            var attachAnimeEnabled by remember { mutableStateOf(false) }
            var replyToLive by remember { mutableStateOf<LiveChatMessage?>(null) }
            var replyToAnime by remember { mutableStateOf<Pair<String, String>?>(null) }
            var showGifPicker by remember { mutableStateOf(false) }
            var showNameRequiredDialog by remember { mutableStateOf(false) }
            var statusMessage by remember { mutableStateOf<String?>(null) }
            val playButtonFocusRequester = remember { FocusRequester() }
            LaunchedEffect(anime.id, isTv) {
                if (isTv) {
                    delay(120)
                    runCatching { playButtonFocusRequester.requestFocus() }
                }
            }
            val navigateToDownloads = LocalNavigateToDownloads.current
            val commentsExtras = current.commentsExtras
            val currentAnimeShareCard = remember(anime.id, anime.title, anime.posterKey, anime.type, current.watchProgress?.episodeNumber) {
                SharedAnimeCard(
                    id = anime.id,
                    title = anime.title,
                    posterUrl = anime.posterKey,
                    type = anime.type,
                    episodeTag = current.watchProgress?.episodeNumber?.let { "Ep $it" }
                )
            }
            val top5CommentIds = remember(current.comments) {
                current.comments
                    .filter { it.likes > 0 }
                    .sortedWith(compareByDescending<AnimeComment> { it.likes }.thenByDescending { it.createdAtMs })
                    .take(5)
                    .map { it.id }
                    .toSet()
            }

            val filteredEpisodes = remember(anime.episodes, episodeQuery) {
                if (episodeQuery.isBlank()) {
                    anime.episodes
                } else {
                    anime.episodes.filter {
                        it.number.toString().contains(episodeQuery.trim()) ||
                            it.title.contains(episodeQuery.trim(), ignoreCase = true)
                    }
                }
            }

            val detailListState = rememberLazyListState()
            val episodesRowState = rememberLazyListState()
            val coroutineScope = rememberCoroutineScope()
            val nextEpisodeToPlay = current.watchProgress?.episodeNumber ?: 1

            // Hoisted above LazyColumn so scrolling down & back up never resets the hero poster
            val clickedCardPoster = remember(anime.id) {
                PosterResolver.peekHomeCardPoster(anime.id)
            }
            var allowDetailBackdrop by remember(anime.id) {
                mutableStateOf(clickedCardPoster == null)
            }
            val showDetailTitleArt = com.example.ui.components.LocalShowDetailTitleArt.current
            val showEpisodeImages = com.example.ui.components.LocalShowEpisodeImages.current
            var detailTitleLogoUrl by remember(anime.id) { mutableStateOf<String?>(null) }
            androidx.compose.runtime.LaunchedEffect(anime.id, anime.malId, showDetailTitleArt) {
                if (showDetailTitleArt && detailTitleLogoUrl == null) {
                    detailTitleLogoUrl = viewModel.fetchTitleLogoUrl(anime.id, anime.malId)
                }
            }
            androidx.compose.runtime.LaunchedEffect(anime.id) {
                if (clickedCardPoster != null && !allowDetailBackdrop) {
                    kotlinx.coroutines.delay(2000L)
                    allowDetailBackdrop = true
                }
            }

            androidx.compose.runtime.LaunchedEffect(commentsExtras.isGifAllow) {
                if (!commentsExtras.isGifAllow) {
                    selectedGifUrl = null
                    showGifPicker = false
                }
            }

            androidx.compose.runtime.LaunchedEffect(commentsExtras.commentPostSuccessNonce) {
                if (commentsExtras.commentPostSuccessNonce > 0 && selectedBottomTab == 1) {
                    val composerIndex = if (commentsExtras.isCharactersLoading || commentsExtras.characters.isNotEmpty()) 6 else 5
                    runCatching { detailListState.animateScrollToItem(composerIndex) }
                }
            }

            fun dispatchCurrentDetailSend() {
                val isLive = commentsExtras.commentMode == CommentTabMode.LIVE
                val hasProfanity = commentDraft.trim().isNotEmpty() && ProfanityFilter.containsProfanity(commentDraft)
                if (isLive) {
                    viewModel.sendLiveMessage(
                        content = commentDraft,
                        gifUrl = if (commentsExtras.isGifAllow) selectedGifUrl else null,
                        replyTo = replyToLive,
                        attachAnimeCard = if (attachAnimeEnabled) currentAnimeShareCard else null
                    )
                    if (!hasProfanity) replyToLive = null
                } else {
                    viewModel.addComment(
                        content = commentDraft,
                        gifUrl = if (commentsExtras.isGifAllow) selectedGifUrl else null,
                        parentCommentId = replyToAnime?.first,
                        replyToAuthor = replyToAnime?.second
                    )
                    if (!hasProfanity) replyToAnime = null
                }
                if (!hasProfanity) {
                    commentDraft = ""
                    selectedGifUrl = null
                }
            }

            LazyColumn(
                state = detailListState,
                modifier = modifier
                    .fillMaxSize()
                    .background(AniLabSurface)
                    .imePadding()
                    .testTag("detail_list"),
                contentPadding = PaddingValues(bottom = 32.dp)
            ) {
                // 320dp full-bleed backdrop + top bar (fragment_movie_detail.xml: Back + Cast)
                item(key = "backdrop", contentType = "backdrop") {
                    var hideRarityGlow by remember(anime.id, summonRarity) { mutableStateOf(false) }
                    val rarityGlowAlpha by androidx.compose.animation.core.animateFloatAsState(
                        targetValue = if (hideRarityGlow) 0f else 1f,
                        animationSpec = androidx.compose.animation.core.tween(durationMillis = 1400),
                        label = "detail_rarity_glow_fade"
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(320.dp)
                            .clipToBounds()
                            .background(AniLabCard)
                            .then(
                                if (summonRarity != null) {
                                    Modifier.clickable(
                                        interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                                        indication = null
                                    ) { hideRarityGlow = !hideRarityGlow }
                                } else {
                                    Modifier
                                }
                            )
                            .testTag("detail_backdrop_box")
                    ) {
                        val rawBackdrop = anime.bannerKey.ifBlank { anime.posterKey }
                        val allowAniZipCache = current.catalogSource != com.example.data.local.CatalogSource.MAL &&
                            !current.isSequelOrDerived
                        val backdropUrl = remember(anime.id, anime.malId, rawBackdrop, allowAniZipCache) {
                            if (!allowAniZipCache) {
                                rawBackdrop
                            } else {
                                com.example.ui.components.PosterResolver.resolvePreferredImageUrl(
                                    animeId = anime.id,
                                    malId = anime.malId,
                                    candidate = rawBackdrop,
                                    isBanner = true
                                ).ifBlank {
                                    com.example.ui.components.PosterResolver.resolvePreferredImageUrl(
                                        animeId = anime.id,
                                        malId = anime.malId,
                                        candidate = anime.posterKey,
                                        isBanner = false
                                    )
                                }
                            }
                        }
                        val displayBackdropUrl = if (!allowDetailBackdrop && clickedCardPoster != null) {
                            clickedCardPoster
                        } else {
                            backdropUrl
                        }
                        LiquidMorphPosterImage(
                            posterKeyOrUrl = displayBackdropUrl,
                            contentDescription = anime.title,
                            targetWidthPx = 1080,
                            targetHeightPx = 640,
                            modifier = Modifier.fillMaxSize(),
                            contentScale = ContentScale.Crop,
                            scale = Scale.FIT,
                            fallbackKeyOrUrl = clickedCardPoster ?: anime.posterKey,
                            preMorphDelayMs = 0L
                        )

                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(110.dp)
                                .background(DetailBackdropTopBrush)
                        )

                        val detailSurface = AniLabSurface
                        val detailBottomBrush = remember(detailSurface) {
                            Brush.verticalGradient(colors = listOf(Color.Transparent, detailSurface))
                        }
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(200.dp)
                                .align(Alignment.BottomCenter)
                                .background(detailBottomBrush)
                        )

                        if (summonRarity != null && rarityGlowAlpha > 0.005f) {
                            DetailRarityAmbientOverlay(
                                rarity = summonRarity,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .graphicsLayer { alpha = rarityGlowAlpha }
                            )
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(2.5.dp)
                                    .align(Alignment.BottomCenter)
                                    .graphicsLayer { alpha = rarityGlowAlpha }
                                    .background(
                                        Brush.horizontalGradient(
                                            colors = listOf(
                                                Color.Transparent,
                                                summonRarity.primaryColor.copy(alpha = 0.85f),
                                                summonRarity.secondaryColor.copy(alpha = 0.70f),
                                                Color.Transparent
                                            )
                                        )
                                    )
                            )
                            RarityBadgePill(
                                rarity = summonRarity,
                                compact = false,
                                modifier = Modifier
                                    .align(Alignment.BottomStart)
                                    .padding(start = 24.dp, bottom = 12.dp)
                                    .graphicsLayer { alpha = rarityGlowAlpha }
                                    .testTag("detail_rarity_badge")
                            )
                        }

                        if (isTv) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .align(Alignment.BottomStart)
                                    .padding(horizontal = 36.dp, vertical = 22.dp),
                                verticalAlignment = Alignment.Bottom,
                                horizontalArrangement = Arrangement.spacedBy(28.dp)
                            ) {
                                LiquidMorphPosterImage(
                                    posterKeyOrUrl = anime.posterKey.ifBlank { displayBackdropUrl },
                                    fallbackKeyOrUrl = anime.bannerKey.ifBlank { displayBackdropUrl },
                                    contentDescription = anime.title,
                                    targetWidthPx = 360,
                                    targetHeightPx = 520,
                                    contentScale = ContentScale.Crop,
                                    scale = Scale.FILL,
                                    modifier = Modifier
                                        .width(156.dp)
                                        .height(224.dp)
                                        .clip(RoundedCornerShape(14.dp))
                                        .border(1.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(14.dp))
                                        .background(AniLabCard)
                                )
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    val activeTvLogo = if (showDetailTitleArt && allowDetailBackdrop) {
                                        detailTitleLogoUrl?.takeIf { it.isNotBlank() }
                                    } else {
                                        null
                                    }
                                    androidx.compose.animation.Crossfade(
                                        targetState = activeTvLogo,
                                        animationSpec = androidx.compose.animation.core.tween(durationMillis = 1200),
                                        label = "detail_tv_title_art_fade"
                                    ) { logoUrl ->
                                        if (!logoUrl.isNullOrBlank()) {
                                            coil.compose.AsyncImage(
                                                model = coil.request.ImageRequest.Builder(context)
                                                    .data(logoUrl)
                                                    .allowHardware(false)
                                                    .crossfade(false)
                                                    .build(),
                                                contentDescription = anime.title,
                                                contentScale = ContentScale.Fit,
                                                alignment = Alignment.CenterStart,
                                                modifier = Modifier
                                                    .width(300.dp)
                                                    .height(74.dp)
                                            )
                                        } else {
                                            Text(
                                                text = anime.title,
                                                style = MaterialTheme.typography.headlineLarge.copy(
                                                    fontSize = 30.sp,
                                                    lineHeight = 34.sp,
                                                    fontWeight = FontWeight.ExtraBold
                                                ),
                                                color = Color.White,
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        Row(
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(6.dp))
                                                .tvFocusGlow(shape = RoundedCornerShape(6.dp), focusedScale = 1.06f, borderWidth = 1.5.dp)
                                                .clickable { showRatingSheet = true }
                                                .padding(horizontal = 4.dp, vertical = 2.dp)
                                                .testTag("detail_rating_trigger"),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                                        ) {
                                            Image(
                                                painter = painterResource(id = R.drawable.ic_star),
                                                contentDescription = null,
                                                modifier = Modifier.size(16.dp)
                                            )
                                            Text(
                                                text = "%.1f".format(anime.rating),
                                                fontSize = 14.sp,
                                                fontWeight = FontWeight.Bold,
                                                color = AniLabRed
                                            )
                                        }
                                        Text(
                                            text = "${anime.year}",
                                            fontSize = 14.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = Color.White.copy(alpha = 0.9f)
                                        )
                                        DetailOutlineTag(anime.ageRating)
                                        DetailOutlineTag(anime.quality)
                                        DetailOutlineTag(anime.type)
                                    }
                                    if (anime.synopsis.isNotBlank()) {
                                        Text(
                                            text = anime.synopsis,
                                            fontSize = 13.sp,
                                            lineHeight = 19.sp,
                                            color = Color.White.copy(alpha = 0.78f),
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                                        modifier = Modifier.padding(top = 4.dp)
                                    ) {
                                        Button(
                                            onClick = { onPlayEpisode(anime.id, nextEpisodeToPlay) },
                                            colors = ButtonDefaults.buttonColors(
                                                containerColor = AniLabRed,
                                                contentColor = Color.White
                                            ),
                                            shape = RoundedCornerShape(100.dp),
                                            contentPadding = PaddingValues(horizontal = 24.dp, vertical = 0.dp),
                                            modifier = Modifier
                                                .height(44.dp)
                                                .focusRequester(playButtonFocusRequester)
                                                .tvFocusGlow(shape = RoundedCornerShape(100.dp), glowColor = Color.White, focusedScale = 1.05f)
                                                .testTag("detail_watch_button")
                                        ) {
                                            Image(
                                                painter = painterResource(id = R.drawable.ic_play_home),
                                                contentDescription = null,
                                                modifier = Modifier.size(18.dp),
                                                colorFilter = ColorFilter.tint(Color.White)
                                            )
                                            Spacer(modifier = Modifier.width(8.dp))
                                            Text(
                                                text = if (current.watchProgress != null) {
                                                    "Play Ep ${current.watchProgress.episodeNumber}"
                                                } else {
                                                    "Play"
                                                },
                                                fontSize = 15.sp,
                                                fontWeight = FontWeight.Bold
                                            )
                                        }
                                        val allDownloaded = anime.episodes.isNotEmpty() &&
                                            current.downloadedEpisodeNumbers.size >= anime.episodes.size
                                        OutlinedButton(
                                            onClick = { showDownloadSheet = true },
                                            shape = RoundedCornerShape(100.dp),
                                            border = BorderStroke(1.5.dp, AniLabRed),
                                            colors = ButtonDefaults.outlinedButtonColors(
                                                containerColor = Color.Black.copy(alpha = 0.25f),
                                                contentColor = AniLabRed
                                            ),
                                            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 0.dp),
                                            modifier = Modifier
                                                .height(44.dp)
                                                .tvFocusGlow(shape = RoundedCornerShape(100.dp), glowColor = AniLabRed, focusedScale = 1.05f)
                                                .testTag("detail_download_button")
                                        ) {
                                            Image(
                                                painter = painterResource(id = R.drawable.ic_download_fill),
                                                contentDescription = null,
                                                modifier = Modifier.size(18.dp),
                                                colorFilter = ColorFilter.tint(AniLabRed)
                                            )
                                            Spacer(modifier = Modifier.width(8.dp))
                                            Text(
                                                text = if (allDownloaded) "Downloaded" else "Download",
                                                fontSize = 15.sp,
                                                fontWeight = FontWeight.Bold,
                                                color = AniLabRed
                                            )
                                        }
                                        IconButton(
                                            onClick = {
                                                if (inWatchlist) {
                                                    viewModel.removeFromWatchlist()
                                                    statusMessage = "Removed from My List"
                                                } else {
                                                    viewModel.setWatchlistStatus(anime, WatchlistStatus.PLAN_TO_WATCH)
                                                    statusMessage = if (summonRarity != null) {
                                                        "Added to My List as ★ ${summonRarity.title}"
                                                    } else {
                                                        "Added to My List"
                                                    }
                                                }
                                            },
                                            modifier = Modifier
                                                .size(44.dp)
                                                .tvFocusGlow(shape = CircleShape, glowColor = AniLabRed, focusedScale = 1.09f)
                                                .clip(CircleShape)
                                                .background(Color.Black.copy(alpha = 0.35f))
                                                .border(1.dp, if (inWatchlist) AniLabRed else Color.White.copy(alpha = 0.3f), CircleShape)
                                                .testTag("detail_bookmark_button")
                                        ) {
                                            Image(
                                                painter = painterResource(id = R.drawable.ic_bookmark),
                                                contentDescription = if (inWatchlist) "Remove from My List" else "Add to My List",
                                                modifier = Modifier.size(20.dp),
                                                colorFilter = ColorFilter.tint(if (inWatchlist) AniLabRed else Color.White)
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        // Top Bar: Back (start) + Cast (end) matching fragment_movie_detail.xml
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .statusBarsPadding()
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            IconButton(
                                onClick = onBack,
                                modifier = Modifier
                                    .size(44.dp)
                                    .minimumInteractiveComponentSize()
                                    .focusProperties { canFocus = !isTv }
                                    .testTag("detail_back_button")
                            ) {
                                Image(
                                    painter = painterResource(id = R.drawable.ic_back),
                                    contentDescription = "Back",
                                    modifier = Modifier.size(26.dp)
                                )
                            }

                            if (!isTv) {
                                IconButton(
                                    onClick = { statusMessage = "Cast ready on local stream server" },
                                    modifier = Modifier
                                        .size(44.dp)
                                        .minimumInteractiveComponentSize()
                                        .testTag("detail_cast_button")
                                ) {
                                    Image(
                                        painter = painterResource(id = R.drawable.ic_cast),
                                        contentDescription = "Cast",
                                        modifier = Modifier.size(24.dp),
                                        colorFilter = ColorFilter.tint(Color.White)
                                    )
                                }
                            }
                        }
                    }
                }

                // Title + Bookmark & Share beside title (fragment_movie_detail.xml), rating/meta pills, Play & Download
                item(key = "info_block") {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 24.dp)
                    ) {
                        if (!isTv) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            val activeMobileLogo = if (showDetailTitleArt && allowDetailBackdrop) {
                                detailTitleLogoUrl?.takeIf { it.isNotBlank() }
                            } else {
                                null
                            }
                            androidx.compose.animation.Crossfade(
                                targetState = activeMobileLogo,
                                animationSpec = androidx.compose.animation.core.tween(durationMillis = 1200),
                                modifier = Modifier.weight(1f),
                                label = "detail_mobile_title_art_fade"
                            ) { logoUrl ->
                                if (!logoUrl.isNullOrBlank()) {
                                    coil.compose.AsyncImage(
                                        model = coil.request.ImageRequest.Builder(context)
                                            .data(logoUrl)
                                            .crossfade(false)
                                            .build(),
                                        contentDescription = anime.title,
                                        contentScale = ContentScale.Fit,
                                        alignment = Alignment.CenterStart,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(54.dp)
                                    )
                                } else {
                                    Text(
                                        text = anime.title,
                                        style = MaterialTheme.typography.headlineSmall.copy(
                                            fontSize = 24.sp,
                                            fontWeight = FontWeight.Bold
                                        ),
                                        color = Color.White,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.width(8.dp))
                            IconButton(
                                onClick = {
                                    if (inWatchlist) {
                                        viewModel.removeFromWatchlist()
                                        statusMessage = "Removed from My List"
                                    } else {
                                        viewModel.setWatchlistStatus(anime, WatchlistStatus.PLAN_TO_WATCH)
                                        statusMessage = if (summonRarity != null) {
                                            "Added to My List as ★ ${summonRarity.title}"
                                        } else {
                                            "Added to My List"
                                        }
                                    }
                                },
                                modifier = Modifier
                                    .size(42.dp)
                                    .minimumInteractiveComponentSize()
                                    .tvFocusGlow(shape = CircleShape, focusedScale = 1.1f)
                                    .testTag("detail_bookmark_button")
                            ) {
                                Image(
                                    painter = painterResource(id = R.drawable.ic_bookmark),
                                    contentDescription = if (inWatchlist) "Remove from My List" else "Add to My List",
                                    modifier = Modifier.size(22.dp),
                                    colorFilter = ColorFilter.tint(if (inWatchlist) AniLabRed else Color.White)
                                )
                            }
                            if (!isTv) {
                                IconButton(
                                    onClick = {
                                        val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                            type = "text/plain"
                                            putExtra(
                                                Intent.EXTRA_TEXT,
                                                "Watch ${anime.title} on AniLab (${anime.rating}★)"
                                            )
                                        }
                                        runCatching {
                                            context.startActivity(Intent.createChooser(shareIntent, "Share Anime"))
                                        }
                                    },
                                    modifier = Modifier
                                        .size(42.dp)
                                        .minimumInteractiveComponentSize()
                                        .testTag("detail_share_button")
                                ) {
                                    Image(
                                        painter = painterResource(id = R.drawable.ic_share),
                                        contentDescription = "Share",
                                        modifier = Modifier.size(22.dp),
                                        colorFilter = ColorFilter.tint(Color.White)
                                    )
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(10.dp))

                        // Star + Rating + Arrow (opens RatingBottomSheet) + Year + Outlined red tags
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .clickable { showRatingSheet = true }
                                    .padding(vertical = 2.dp)
                                    .testTag("detail_rating_trigger"),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Image(
                                    painter = painterResource(id = R.drawable.ic_star),
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    text = "%.1f".format(anime.rating),
                                    style = MaterialTheme.typography.bodyMedium.copy(
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.Bold
                                    ),
                                    color = AniLabRed
                                )
                                Image(
                                    painter = painterResource(id = R.drawable.ic_arrow_right),
                                    contentDescription = "Give rating",
                                    modifier = Modifier.size(16.dp),
                                    colorFilter = ColorFilter.tint(AniLabRed)
                                )
                            }
                            Text(
                                text = "${anime.year}",
                                style = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.sp),
                                color = Color.White
                            )
                            DetailOutlineTag(anime.ageRating)
                            DetailOutlineTag(anime.quality)
                            DetailOutlineTag(anime.type)
                        }

                        Spacer(modifier = Modifier.height(16.dp))

                        // Equal Play & Download 38dp pill buttons (fragment_movie_detail.xml)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Button(
                                onClick = { onPlayEpisode(anime.id, nextEpisodeToPlay) },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = AniLabRed,
                                    contentColor = Color.White
                                ),
                                shape = RoundedCornerShape(100.dp),
                                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 0.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(40.dp)
                                    .focusRequester(playButtonFocusRequester)
                                    .tvFocusGlow(shape = RoundedCornerShape(100.dp), focusedScale = 1.04f)
                                    .testTag("detail_watch_button")
                            ) {
                                Image(
                                    painter = painterResource(id = R.drawable.ic_play_home),
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                    colorFilter = ColorFilter.tint(Color.White)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = if (current.watchProgress != null) {
                                        "Play Ep ${current.watchProgress.episodeNumber}"
                                    } else {
                                        "Play"
                                    },
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }

                            val allDownloaded = anime.episodes.isNotEmpty() &&
                                current.downloadedEpisodeNumbers.size >= anime.episodes.size

                            OutlinedButton(
                                onClick = { showDownloadSheet = true },
                                shape = RoundedCornerShape(100.dp),
                                border = BorderStroke(1.5.dp, AniLabRed),
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = AniLabRed),
                                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 0.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(40.dp)
                                    .tvFocusGlow(shape = RoundedCornerShape(100.dp), focusedScale = 1.04f)
                                    .testTag("detail_download_button")
                            ) {
                                Image(
                                    painter = painterResource(id = R.drawable.ic_download_fill),
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                    colorFilter = ColorFilter.tint(AniLabRed)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = if (allDownloaded) "Downloaded" else "Download",
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = AniLabRed
                                )
                            }
                        }
                        }

                        if (statusMessage != null) {
                            Spacer(modifier = Modifier.height(8.dp))
                            val isDownloadStatus = statusMessage?.startsWith("Downloading") == true
                            Text(
                                text = if (isDownloadStatus && navigateToDownloads != null) {
                                    "${statusMessage.orEmpty()} • View"
                                } else {
                                    statusMessage.orEmpty()
                                },
                                style = MaterialTheme.typography.bodySmall.copy(
                                    fontWeight = if (isDownloadStatus) FontWeight.SemiBold else FontWeight.Normal
                                ),
                                color = AniLabRed,
                                modifier = if (isDownloadStatus && navigateToDownloads != null) {
                                    Modifier.clickable { navigateToDownloads() }
                                } else {
                                    Modifier
                                }
                            )
                        }

                        Spacer(modifier = Modifier.height(14.dp))

                        // Inline clickable comma-separated genres matching Subfix v2 detail panel
                        if (anime.genres.isNotEmpty()) {
                            @OptIn(ExperimentalLayoutApi::class)
                            FlowRow(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                                verticalArrangement = Arrangement.spacedBy(3.dp)
                            ) {
                                Text(
                                    text = "Genre:",
                                    style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Bold),
                                    color = Color.White
                                )
                                anime.genres.forEachIndexed { idx, genre ->
                                    val slug = genre.lowercase().replace(Regex("[^a-z0-9]+"), "_").trim('_')
                                    val suffix = if (idx < anime.genres.lastIndex) "," else ""
                                    Text(
                                        text = "$genre$suffix",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = AniLabTextBody,
                                        modifier = Modifier
                                            .tvFocusGlow(shape = RoundedCornerShape(6.dp), focusedScale = 1.06f, borderWidth = 1.5.dp)
                                            .clip(RoundedCornerShape(6.dp))
                                            .clickable { onGenreClick(genre) }
                                            .padding(horizontal = if (isTv) 4.dp else 0.dp, vertical = if (isTv) 2.dp else 0.dp)
                                            .testTag("detail_genre_$slug")
                                    )
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(8.dp))

                        Text(
                            text = anime.synopsis,
                            style = MaterialTheme.typography.bodyMedium.copy(
                                fontSize = 13.sp,
                                lineHeight = 19.sp
                            ),
                            color = AniLabTextBody,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "... View More",
                            style = MaterialTheme.typography.bodySmall.copy(
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold
                            ),
                            color = AniLabRed,
                            modifier = Modifier
                                .padding(top = 4.dp)
                                .tvFocusGlow(shape = RoundedCornerShape(6.dp), focusedScale = 1.05f, borderWidth = 1.5.dp)
                                .clip(RoundedCornerShape(6.dp))
                                .clickable { showFullSynopsisSheet = true }
                                .padding(horizontal = if (isTv) 6.dp else 0.dp, vertical = if (isTv) 2.dp else 0.dp)
                        )
                    }
                }

                // MAL Characters only (no staff) — tap any character to set chat avatar + name
                if (commentsExtras.isCharactersLoading || commentsExtras.characters.isNotEmpty()) {
                    item(key = "characters_section") {
                        Spacer(modifier = Modifier.height(20.dp))
                        AnimeCharactersRow(
                            characters = commentsExtras.characters,
                            isLoading = commentsExtras.isCharactersLoading,
                            selectedAvatarUrl = commentsExtras.selectedAvatarUrl,
                            onSelectCharacter = { ch ->
                                viewModel.setChatCharacterAvatar(ch)
                                statusMessage = "Chat avatar set to ${ch.name}"
                            }
                        )
                    }
                }

                // Episodes Header + Search episode pill + 150x113dp landscape episode cards
                item(key = "episodes_section") {
                    Spacer(modifier = Modifier.height(22.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 24.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "Episodes",
                            style = MaterialTheme.typography.titleMedium.copy(
                                fontSize = 18.sp,
                                fontWeight = FontWeight.Bold
                            ),
                            color = Color.White
                        )
                        Row(
                            modifier = Modifier
                                .width(185.dp)
                                .height(42.dp)
                                .tvFocusGlow(shape = RoundedCornerShape(100.dp), focusedScale = 1.04f, borderWidth = 2.dp)
                                .clip(RoundedCornerShape(100.dp))
                                .background(AniLabCard)
                                .padding(horizontal = 14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(modifier = Modifier.weight(1f)) {
                                if (episodeQuery.isEmpty()) {
                                    Text(
                                        text = "Search episode",
                                        style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp),
                                        color = AniLabTextMuted
                                    )
                                }
                                BasicTextField(
                                    value = episodeQuery,
                                    onValueChange = { episodeQuery = it },
                                    singleLine = true,
                                    cursorBrush = SolidColor(AniLabRed),
                                    textStyle = MaterialTheme.typography.bodySmall.copy(
                                        color = Color.White,
                                        fontSize = 13.sp
                                    ),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("detail_episode_search")
                                )
                            }
                            Image(
                                painter = painterResource(id = R.drawable.ic_search),
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                                colorFilter = ColorFilter.tint(AniLabTextMuted)
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(14.dp))

                    AnimatedContent(
                        targetState = current.isEpisodesLoading && filteredEpisodes.isEmpty(),
                        transitionSpec = {
                            if (reduceAnimations) {
                                fadeIn(tween(1)) togetherWith fadeOut(tween(1))
                            } else {
                                fadeIn(tween(220)) togetherWith fadeOut(tween(140))
                            }
                        },
                        label = "detail_episodes_transition"
                    ) { showEpSkeleton ->
                        if (showEpSkeleton) {
                            AniLabEpisodesRowSkeleton()
                        } else {
                            VerticalPriorityHorizontalScroll {
                                LazyRow(
                                    state = episodesRowState,
                                    contentPadding = if (isTv) PaddingValues(horizontal = 24.dp, vertical = 10.dp) else PaddingValues(horizontal = 24.dp),
                                    horizontalArrangement = Arrangement.spacedBy(if (isTv) 14.dp else 10.dp),
                                    modifier = Modifier.testTag("detail_episodes_row")
                                ) {
                                    itemsIndexed(
                                        items = filteredEpisodes,
                                        key = { index, ep -> "ep_${ep.number}_$index" },
                                        contentType = { _, _ -> "episode_card" }
                                    ) { _, episode ->
                                        val isDownloaded = episode.number in current.downloadedEpisodeNumbers
                                        val onPlayEp = remember(onPlayEpisode, anime.id, episode.number) {
                                            { onPlayEpisode(anime.id, episode.number) }
                                        }
                                        val onToggleEpDownload = remember(viewModel, anime, episode, isDownloaded, current.defaultQuality) {
                                            {
                                                viewModel.toggleDownloadEpisode(
                                                    anime = anime,
                                                    episode = episode,
                                                    isDownloaded = isDownloaded,
                                                    quality = current.defaultQuality
                                                )
                                            }
                                        }
                                        val episodeImageKey = if (showEpisodeImages && episode.thumbnailUrl.isNotBlank()) {
                                            episode.thumbnailUrl
                                        } else {
                                            anime.bannerKey.ifBlank { anime.posterKey }
                                        }
                                        AniLabEpisodeCard(
                                            bannerKey = episodeImageKey,
                                            fallbackPosterKey = anime.posterKey,
                                            episode = episode,
                                            isDownloaded = isDownloaded,
                                            onPlay = onPlayEp,
                                            onToggleDownload = onToggleEpDownload
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // "More like this" / "Comments" red-underline TabRow (fragment_movie_detail.xml)
                item(key = "bottom_tabs", contentType = "bottom_tabs") {
                    Spacer(modifier = Modifier.height(24.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 24.dp)
                    ) {
                        DetailUnderlineTab(
                            title = "More like this",
                            selected = selectedBottomTab == 0,
                            onClick = { selectedBottomTab = 0 },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("detail_tab_related")
                        )
                        val tabCommentCount = maxOf(commentsExtras.totalCommentsCount, current.comments.size)
                        DetailUnderlineTab(
                            title = if (tabCommentCount > 0) "Comments ($tabCommentCount)" else "Comments",
                            selected = selectedBottomTab == 1,
                            onClick = {
                                selectedBottomTab = 1
                                viewModel.onCommentsTabOpened()
                            },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("detail_tab_comments")
                        )
                    }
                    Spacer(modifier = Modifier.height(16.dp))
                }

                if (selectedBottomTab == 0) {
                    if (current.related.isEmpty()) {
                        item(key = "related_empty") {
                            Text(
                                text = "No similar anime listed yet.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = AniLabTextMuted,
                                modifier = Modifier.padding(horizontal = 24.dp, vertical = 12.dp)
                            )
                        }
                    } else if (current.relatedLayoutMode == RelatedLayoutMode.SLIDER) {
                        item(key = "related_slider", contentType = "related_slider") {
                            VerticalPriorityHorizontalScroll {
                                LazyRow(
                                    contentPadding = PaddingValues(horizontal = 24.dp),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    modifier = Modifier.testTag("detail_related_slider")
                                ) {
                                    itemsIndexed(
                                        items = current.related,
                                        key = { index, rel -> "rel_slide_${rel.id}_$index" },
                                        contentType = { _, _ -> "related_poster" }
                                    ) { _, rel ->
                                        val onRelatedClick = remember(onRelatedAnimeClick, rel.id) {
                                            { onRelatedAnimeClick(rel.id) }
                                        }
                                        AnimePosterCard(
                                            anime = rel,
                                            onClick = onRelatedClick,
                                            modifier = Modifier.width(128.dp),
                                            aspectRatio = 5f / 7f
                                        )
                                    }
                                }
                            }
                        }
                    } else {
                        val columns = if (current.relatedLayoutMode == RelatedLayoutMode.GRID_2) 2 else 3
                        val rows = current.related.chunked(columns)
                        val gridTag = if (columns == 2) "detail_related_grid_2" else "detail_related_grid_3"
                        itemsIndexed(
                            items = rows,
                            key = { index, row -> "rel_${columns}_${index}_" + row.joinToString("_") { it.id } },
                            contentType = { _, _ -> "related_row" }
                        ) { rowIdx, rowItems ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 24.dp, vertical = 5.dp)
                                    .then(if (rowIdx == 0) Modifier.testTag(gridTag) else Modifier),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                rowItems.forEach { rel ->
                                    val onRelatedClick = remember(onRelatedAnimeClick, rel.id) { { onRelatedAnimeClick(rel.id) } }
                                    AnimePosterCard(
                                        anime = rel,
                                        onClick = onRelatedClick,
                                        modifier = Modifier.weight(1f),
                                        aspectRatio = 5f / 7f
                                    )
                                }
                                repeat(columns - rowItems.size) {
                                    Spacer(modifier = Modifier.weight(1f))
                                }
                            }
                        }
                    }
                } else {
                    item(key = "comment_mode_switcher") {
                        val isLive = commentsExtras.commentMode == CommentTabMode.LIVE
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 16.dp, end = 8.dp, top = 2.dp, bottom = 2.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = if (isLive) {
                                    "Live Chat"
                                } else {
                                    "Comments (${maxOf(commentsExtras.totalCommentsCount, current.comments.size)})"
                                },
                                style = MaterialTheme.typography.titleMedium.copy(
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Bold
                                ),
                                color = Color.White,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            if (isLive) {
                                CommentCardHeaderChip(
                                    enabled = attachAnimeEnabled,
                                    onToggle = { attachAnimeEnabled = !attachAnimeEnabled },
                                    modifier = Modifier.padding(end = 4.dp)
                                )
                            }
                            CommentModeIconButtons(
                                selectedMode = commentsExtras.commentMode,
                                isLiveConnected = commentsExtras.isLiveConnected,
                                onSelectMode = { mode ->
                                    replyToLive = null
                                    replyToAnime = null
                                    viewModel.switchCommentMode(mode)
                                }
                            )
                        }
                    }

                    item(key = "comment_composer") {
                        val isLive = commentsExtras.commentMode == CommentTabMode.LIVE
                        EnhancedCommentComposer(
                            draft = commentDraft,
                            onDraftChange = {
                                commentDraft = it
                                if (commentsExtras.statusError != null) viewModel.clearCommentError()
                            },
                            placeholder = if (isLive) "Chat live with everyone..." else "Add a comment...",
                            isLiveMode = isLive,
                            attachAnimeEnabled = attachAnimeEnabled,
                            onToggleAttachAnime = { attachAnimeEnabled = !attachAnimeEnabled },
                            currentAnimeCard = currentAnimeShareCard,
                            selectedGifUrl = selectedGifUrl,
                            onClearGif = { selectedGifUrl = null },
                            onOpenGifPicker = {
                                showGifPicker = true
                                if (commentsExtras.gifPicker.gifs.isEmpty()) {
                                    viewModel.loadGifs()
                                }
                            },
                            replyingToAuthor = if (isLive) replyToLive?.author else replyToAnime?.second,
                            replyingToPreview = null,
                            onCancelReply = {
                                replyToLive = null
                                replyToAnime = null
                            },
                            statusError = commentsExtras.statusError,
                            isGifAllow = commentsExtras.isGifAllow,
                            onInputFocusChanged = { focused ->
                                if (focused) {
                                    val composerIndex = if (commentsExtras.isCharactersLoading || commentsExtras.characters.isNotEmpty()) 6 else 5
                                    coroutineScope.launch {
                                        kotlinx.coroutines.delay(180L)
                                        runCatching {
                                            detailListState.animateScrollToItem(composerIndex)
                                        }
                                    }
                                }
                            },
                            onSend = {
                                val hasContent = commentDraft.trim().isNotEmpty() ||
                                    (commentsExtras.isGifAllow && !selectedGifUrl.isNullOrBlank())
                                if (!hasContent) return@EnhancedCommentComposer
                                val needsName = ReservedNameFilter.isPlaceholderOrEmpty(commentsExtras.profileDisplayName) ||
                                    ReservedNameFilter.isReserved(commentsExtras.profileDisplayName)
                                if (needsName) {
                                    showNameRequiredDialog = true
                                    return@EnhancedCommentComposer
                                }
                                dispatchCurrentDetailSend()
                            },
                            modifier = Modifier.padding(horizontal = 16.dp)
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                    }

                    if (commentsExtras.commentMode == CommentTabMode.LIVE) {
                        if (commentsExtras.isLiveHistoryLoading && commentsExtras.liveMessages.isEmpty()) {
                            item(key = "live_skeleton") {
                                CommentListSkeleton(
                                    count = 4,
                                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                                )
                            }
                        } else if (commentsExtras.liveMessages.isEmpty()) {
                            item(key = "live_empty") {
                                Text(
                                    text = "No live messages yet. Say hi or share what you're watching!",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = AniLabTextMuted,
                                    modifier = Modifier.padding(horizontal = 24.dp, vertical = 14.dp)
                                )
                            }
                        } else {
                            val liveThreads = groupLiveChatThreads(commentsExtras.liveMessages)
                            itemsIndexed(
                                liveThreads,
                                key = { index, thread -> "live_${thread.root.id}_$index" }
                            ) { _, thread ->
                                LiveChatThreadItem(
                                    thread = thread,
                                    likedIds = commentsExtras.likedLiveIds,
                                    ownIds = commentsExtras.ownLiveIds,
                                    currentUserId = commentsExtras.currentUserId,
                                    onToggleLike = { viewModel.toggleLiveLike(it) },
                                    onReply = { replyToLive = it },
                                    onDelete = { viewModel.deleteLiveMessage(it) },
                                    onAnimeCardClick = onRelatedAnimeClick,
                                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 5.dp)
                                )
                            }
                        }
                    } else {
                        if (commentsExtras.isAnimeCommentsLoading && current.comments.isEmpty()) {
                            item(key = "comments_skeleton") {
                                CommentListSkeleton(
                                    count = 4,
                                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                                )
                            }
                        } else if (current.comments.isEmpty()) {
                            item(key = "comments_empty") {
                                Text(
                                    text = "Be the first to leave a comment on ${anime.title}.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = AniLabTextMuted,
                                    modifier = Modifier.padding(horizontal = 24.dp, vertical = 14.dp)
                                )
                            }
                        } else {
                            itemsIndexed(
                                current.comments,
                                key = { index, comment -> "${comment.id}_$index" }
                            ) { _, comment ->
                                val isLiked = comment.id in current.likedCommentIds
                                val isOwn = comment.id in current.ownCommentIds ||
                                    comment.author == "You" ||
                                    (commentsExtras.currentUserId.isNotBlank() && comment.userId == commentsExtras.currentUserId)
                                AnimeCommentThreadItem(
                                    comment = comment,
                                    isLiked = isLiked,
                                    isOwn = isOwn,
                                    likedReplyIds = commentsExtras.likedReplyIds,
                                    ownReplyIds = commentsExtras.ownReplyIds,
                                    isTopPinned = comment.id in top5CommentIds,
                                    onToggleLike = { viewModel.toggleCommentLike(comment.id) },
                                    onReply = { parentId, author -> replyToAnime = parentId to author },
                                    onDelete = { viewModel.deleteComment(comment.id) },
                                    onReport = { viewModel.reportComment(comment.id) },
                                    onToggleReplyLike = { replyId -> viewModel.toggleReplyLike(comment.id, replyId) },
                                    onDeleteReply = { replyId -> viewModel.deleteReply(comment.id, replyId) },
                                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 5.dp)
                                )
                            }
                        }
                    }
                }

                item(key = "detail_bottom_nav_spacer", contentType = "bottom_spacer") {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Spacer(modifier = Modifier.height(24.dp))
                        Spacer(modifier = Modifier.navigationBarsPadding())
                    }
                }
            }

            val downloadOptions by viewModel.downloadOptions.collectAsStateWithLifecycle()

            if (showNameRequiredDialog) {
                CommentNameRequiredDialog(
                    initialName = commentsExtras.profileDisplayName,
                    onSave = { validName ->
                        showNameRequiredDialog = false
                        viewModel.saveCommentDisplayName(validName) {
                            dispatchCurrentDetailSend()
                        }
                    },
                    onDismiss = { showNameRequiredDialog = false }
                )
            }

            if (showGifPicker && commentsExtras.isGifAllow) {
                SfwGifPickerSheet(
                    gifs = commentsExtras.gifPicker.gifs,
                    isLoading = commentsExtras.gifPicker.isLoading,
                    blockedNsfw = commentsExtras.gifPicker.blockedNsfw,
                    onSearch = { q ->
                        viewModel.loadGifs(
                            category = "happy",
                            query = q
                        )
                    },
                    onPickGif = { url ->
                        selectedGifUrl = url
                        showGifPicker = false
                    },
                    onDismiss = { showGifPicker = false },
                    showBranding = commentsExtras.showBranding
                )
            }

            if (showDownloadSheet) {
                DownloadEpisodesBottomSheet(
                    anime = anime,
                    downloadedNumbers = current.downloadedEpisodeNumbers,
                    initialAudio = current.selectedAudio,
                    initialQuality = current.defaultQuality,
                    downloadOptions = downloadOptions,
                    onProbeOptions = { ep, serverId, audio -> viewModel.probeDownloadOptions(ep, serverId, audio) },
                    onDismiss = { showDownloadSheet = false },
                    onConfirmDownload = { episodes, serverId, audioType, subtitleLang, qualityLabel, targetHeight, subtitleTargets, probedEp ->
                        viewModel.downloadEpisodesWithOptions(
                            anime = anime,
                            episodes = episodes,
                            preferredServerId = serverId,
                            audioType = audioType,
                            subtitleLanguage = subtitleLang,
                            qualityLabel = qualityLabel,
                            targetHeight = targetHeight,
                            subtitleTargets = subtitleTargets,
                            probedEpisodeNumber = probedEp
                        )
                        statusMessage = "Downloading ${episodes.size} episode(s) ($qualityLabel • $audioType)"
                    }
                )
            }

            if (showRatingSheet) {
                RatingBottomSheet(
                    anime = anime,
                    onDismiss = { showRatingSheet = false },
                    onSubmitRating = { stars ->
                        statusMessage = "Submitted $stars/5 rating for ${anime.title}"
                    }
                )
            }

            if (showFullSynopsisSheet) {
                FullDetailBottomSheet(
                    title = anime.title,
                    synopsis = anime.synopsis,
                    onDismiss = { showFullSynopsisSheet = false }
                )
            }
        }
    }
    }
}

@Composable
private fun DetailOutlineTag(text: String) {
    if (text.isBlank()) return
    Box(
        modifier = Modifier
            .border(1.dp, AniLabRed, RoundedCornerShape(6.dp))
            .padding(horizontal = 7.dp, vertical = 2.dp)
    ) {
        Text(
            text = text,
            fontFamily = FontFamily.SansSerif,
            fontWeight = FontWeight.ExtraBold,
            fontSize = 11.sp,
            lineHeight = 13.sp,
            color = AniLabRed
        )
    }
}

@Composable
private fun DetailUnderlineTab(
    title: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .tvFocusGlow(shape = RoundedCornerShape(10.dp), focusedScale = 1.03f, borderWidth = 2.dp)
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(top = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium.copy(
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold
            ),
            color = if (selected) AniLabRed else AniLabTextSecondary,
            maxLines = 1
        )
        Spacer(modifier = Modifier.height(10.dp))
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(if (selected) 4.dp else 2.dp)
                .background(if (selected) AniLabRed else Color(0xFF35383F))
        )
    }
}

/**
 * Matches AniLab res/layout/item_episode.xml (150x113dp landscape card, center play, bottom "Ep N", Filler badge)
 */
@Composable
private fun AniLabEpisodeCard(
    bannerKey: String,
    fallbackPosterKey: String,
    episode: EpisodeItem,
    isDownloaded: Boolean,
    onPlay: () -> Unit,
    onToggleDownload: () -> Unit
) {
    val safePrimary = remember(bannerKey, fallbackPosterKey) {
        bannerKey.trim().ifBlank { fallbackPosterKey.trim() }
    }
    Box(
        modifier = Modifier
            .width(150.dp)
            .height(113.dp)
            .tvFocusGlow(shape = DetailEpisodeCardShape, glowColor = AniLabRed, focusedScale = 1.07f)
            .clip(DetailEpisodeCardShape)
            .background(AniLabCard)
            .clickable(onClick = onPlay)
            .testTag("episode_card_${episode.number}")
    ) {
        AsyncPosterImage(
            posterKeyOrUrl = safePrimary,
            fallbackKeyOrUrl = fallbackPosterKey.takeIf { it.isNotBlank() && it != safePrimary },
            contentDescription = "Episode ${episode.number}",
            targetWidthPx = 300,
            targetHeightPx = 226,
            modifier = Modifier.fillMaxSize(),
            contentScale = ContentScale.Crop,
            scale = Scale.FILL
        )
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(DetailEpisodeScrimBrush)
        )

        Image(
            painter = painterResource(id = R.drawable.ic_play_episode),
            contentDescription = "Play episode ${episode.number}",
            modifier = Modifier
                .size(38.dp)
                .align(Alignment.Center)
        )

        if (episode.isFiller) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(8.dp)
                    .clip(DetailFillerBadgeShape)
                    .background(AniLabFiller)
                    .padding(horizontal = 6.dp, vertical = 2.dp)
            ) {
                Text(
                    text = "Filler",
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold
                    ),
                    color = Color.White
                )
            }
        }

        Box(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(6.dp)
                .tvFocusGlow(shape = CircleShape, glowColor = AniLabRed, focusedScale = 1.15f, borderWidth = 2.dp)
                .size(26.dp)
                .clip(CircleShape)
                .background(Color(0x88121318))
                .clickable(onClick = onToggleDownload)
                .testTag("episode_download_${episode.number}"),
            contentAlignment = Alignment.Center
        ) {
            if (isDownloaded) {
                Icon(
                    imageVector = AniLabIcons.DownloadDone,
                    contentDescription = "Downloaded",
                    tint = AniLabRed,
                    modifier = Modifier.size(15.dp)
                )
            } else {
                Image(
                    painter = painterResource(id = R.drawable.ic_download_fill),
                    contentDescription = "Download episode",
                    modifier = Modifier.size(14.dp),
                    colorFilter = ColorFilter.tint(Color.White)
                )
            }
        }

        Text(
            text = "Ep ${episode.number}",
            style = MaterialTheme.typography.titleSmall.copy(
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold
            ),
            color = Color.White,
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(horizontal = 12.dp, vertical = 10.dp)
        )
    }
}

@Composable
fun CommentRowItem(
    comment: AnimeComment,
    isLiked: Boolean = false,
    isOwn: Boolean = false,
    onToggleLike: () -> Unit = {},
    onDelete: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Top
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(CircleShape)
                .background(AniLabAvatarBg),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = comment.avatarInitials,
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                color = AniLabRed
            )
        }
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = comment.author,
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                    color = Color.White
                )
                Text(
                    text = comment.timeAgo,
                    style = MaterialTheme.typography.bodySmall,
                    color = AniLabTextSecondary
                )
                comment.episodeTag?.let { tag ->
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(4.dp))
                            .background(AniLabButtonGray)
                            .padding(horizontal = 6.dp, vertical = 1.dp)
                    ) {
                        Text(tag, fontSize = 10.sp, color = Color.White)
                    }
                }
                Spacer(modifier = Modifier.weight(1f))
                if (isOwn) {
                    Image(
                        painter = painterResource(id = R.drawable.ic_delete),
                        contentDescription = "Delete your comment",
                        modifier = Modifier
                            .size(16.dp)
                            .clickable(onClick = onDelete)
                            .testTag("detail_comment_delete_${comment.id}"),
                        colorFilter = ColorFilter.tint(AniLabTextSecondary)
                    )
                }
            }
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = comment.content,
                style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.sp),
                color = AniLabTextBody
            )
            Spacer(modifier = Modifier.height(6.dp))
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .clickable(onClick = onToggleLike)
                    .padding(horizontal = 4.dp, vertical = 3.dp)
                    .testTag("detail_comment_like_${comment.id}"),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Image(
                    painter = painterResource(
                        id = if (isLiked) R.drawable.ic_liked else R.drawable.ic_unlike
                    ),
                    contentDescription = if (isLiked) "Unlike comment" else "Like comment",
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(5.dp))
                Text(
                    text = "${comment.likes}",
                    style = MaterialTheme.typography.bodySmall,
                    color = if (isLiked) AniLabRed else AniLabTextSecondary
                )
            }
        }
    }
}
