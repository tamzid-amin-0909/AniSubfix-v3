package com.example.ui.screens

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed as gridItemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import com.example.ui.components.AniLabIcons
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import com.example.util.LocalIsTv
import com.example.util.tvFocusGlow
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.data.local.DownloadEntity
import com.example.data.local.WatchlistEntity
import com.example.data.model.WatchlistStatus
import com.example.ui.components.AniLabEmptyState
import com.example.ui.components.AniLabScreenHeader
import com.example.ui.components.AsyncPosterImage
import com.example.ui.components.BadgePill
import com.example.ui.components.LocalBottomChromePadding
import com.example.ui.theme.AniLabBorder
import com.example.ui.theme.AniLabCard
import com.example.ui.theme.AniLabChipInactive
import com.example.ui.theme.AniLabDialog
import com.example.ui.theme.AniLabRed
import com.example.ui.theme.AniLabRedOpacity
import com.example.ui.theme.AniLabSurface
import com.example.ui.theme.AniLabTextPrimary
import com.example.ui.theme.AniLabTextSecondary
import com.example.ui.viewmodel.MyListViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MyListScreen(
    viewModel: MyListViewModel,
    onAnimeClick: (String) -> Unit,
    onWatchClick: (String, Int) -> Unit,
    onWatchDownloadClick: (String, Int) -> Unit = onWatchClick,
    onSearchClick: () -> Unit,
    onExploreClick: () -> Unit,
    requestedTab: Int? = null,
    onRequestedTabConsumed: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val bottomChromePadding = LocalBottomChromePadding.current
    var selectedTab by rememberSaveable { mutableIntStateOf(0) }
    var actionTarget by remember { mutableStateOf<WatchlistEntity?>(null) }

    LaunchedEffect(requestedTab) {
        if (requestedTab != null) {
            selectedTab = requestedTab.coerceIn(0, 4)
            onRequestedTabConsumed()
        }
    }

    val tabs = listOf(
        "All (${state.allItems.size})",
        "Watching (${state.watching.size})",
        "Plan (${state.planToWatch.size})",
        "Completed (${state.completed.size})",
        "Downloads (${state.downloads.size})"
    )

    val isTv = LocalIsTv.current
    Column(
        modifier = modifier
            .fillMaxSize()
            .background(AniLabSurface)
    ) {
        AniLabScreenHeader(
            title = "My List",
            onSearchClick = onSearchClick
        )

        LazyRow(
            contentPadding = PaddingValues(
                horizontal = if (isTv) 24.dp else 16.dp,
                vertical = if (isTv) 10.dp else 6.dp
            ),
            horizontalArrangement = Arrangement.spacedBy(if (isTv) 10.dp else 8.dp)
        ) {
            items(tabs.size) { index ->
                val selected = selectedTab == index
                val tabShape = RoundedCornerShape(100.dp)
                Box(
                    modifier = Modifier
                        .height(34.dp)
                        .tvFocusGlow(shape = tabShape, glowColor = AniLabRed, focusedScale = 1.06f, borderWidth = 2.dp)
                        .clip(tabShape)
                        .background(if (selected) AniLabRed else AniLabChipInactive)
                        .clickable { selectedTab = index }
                        .padding(horizontal = 14.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = tabs[index],
                        style = MaterialTheme.typography.labelLarge.copy(
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold
                        ),
                        color = Color.White,
                        maxLines = 1
                    )
                }
            }
        }

        if (selectedTab == 4) {
            if (state.downloads.isEmpty()) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    AniLabEmptyState(
                        title = "No Downloads",
                        subtitle = "Download episodes from any anime detail page to watch offline.",
                        drawableResId = R.drawable.ic_empty_my_list
                    )
                }
            } else {
                val groupedDownloads = remember(state.downloads) {
                    state.downloads
                        .groupBy { it.animeId }
                        .values
                        .map { group -> group.sortedBy { it.episodeNumber } }
                }
                val totalSavedCount = remember(state.downloads) {
                    state.downloads.count { it.downloadState == "COMPLETED" }
                }
                val totalSavedMb = remember(state.downloads) {
                    state.downloads.filter { it.downloadState == "COMPLETED" }.sumOf { it.sizeMb }
                }
                val downloadsListState = rememberLazyListState()
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.TopCenter
                ) {
                LazyColumn(
                    state = downloadsListState,
                    contentPadding = PaddingValues(
                        start = if (isTv) 28.dp else 16.dp,
                        end = if (isTv) 28.dp else 16.dp,
                        top = 16.dp,
                        bottom = 16.dp + bottomChromePadding
                    ),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .then(if (isTv) Modifier.widthIn(max = 920.dp) else Modifier)
                        .testTag("downloads_list")
                ) {
                    item(key = "downloads_summary") {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(AniLabCard)
                                .border(1.dp, AniLabBorder, RoundedCornerShape(10.dp))
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "$totalSavedCount saved ${if (totalSavedCount == 1) "episode" else "episodes"}",
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                color = AniLabTextPrimary
                            )
                            Text(
                                text = "${groupedDownloads.size} anime • $totalSavedMb MB",
                                style = MaterialTheme.typography.labelMedium,
                                color = AniLabTextSecondary
                            )
                        }
                    }
                    itemsIndexed(
                        items = groupedDownloads,
                        key = { index, episodes -> "${episodes.first().animeId}_$index" },
                        contentType = { _, _ -> "download_group" }
                    ) { _, episodes ->
                        val animeId = episodes.first().animeId
                        val openAnime = remember(animeId, onAnimeClick) { { onAnimeClick(animeId) } }
                        val playEp = remember(onWatchDownloadClick) {
                            { dl: DownloadEntity -> onWatchDownloadClick(dl.animeId, dl.episodeNumber) }
                        }
                        val pauseEp = remember(viewModel) { { dl: DownloadEntity -> viewModel.pauseDownload(dl.id) } }
                        val resumeEp = remember(viewModel) { { dl: DownloadEntity -> viewModel.resumeDownload(dl.id) } }
                        val retryEp = remember(viewModel) { { dl: DownloadEntity -> viewModel.retryDownload(dl.id) } }
                        val deleteEp = remember(viewModel) { { dl: DownloadEntity -> viewModel.removeDownload(dl.id) } }
                        DownloadAnimeGroupCard(
                            downloads = episodes,
                            onAnimeClick = openAnime,
                            onPlayEpisode = playEp,
                            onPauseEpisode = pauseEp,
                            onResumeEpisode = resumeEp,
                            onRetryEpisode = retryEp,
                            onDeleteEpisode = deleteEp
                        )
                    }
                }
                }
            }
        } else {
            val activeItems = when (selectedTab) {
                1 -> state.watching
                2 -> state.planToWatch
                3 -> state.completed
                else -> state.allItems
            }

            if (activeItems.isEmpty()) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    AniLabEmptyState(
                        title = "Your List is Empty",
                        subtitle = "It seems that you haven't added any anime to your list.",
                        drawableResId = R.drawable.ic_empty_my_list,
                        actionLabel = "Browse Anime",
                        onAction = onExploreClick
                    )
                }
            } else {
                val myListGridState = rememberLazyGridState()
                LazyVerticalGrid(
                    state = myListGridState,
                    columns = if (isTv) GridCells.Adaptive(minSize = 158.dp) else GridCells.Fixed(3),
                    contentPadding = PaddingValues(
                        start = if (isTv) 28.dp else 16.dp,
                        end = if (isTv) 28.dp else 16.dp,
                        top = 14.dp,
                        bottom = 14.dp + bottomChromePadding
                    ),
                    horizontalArrangement = Arrangement.spacedBy(if (isTv) 14.dp else 10.dp),
                    verticalArrangement = Arrangement.spacedBy(if (isTv) 18.dp else 12.dp),
                    modifier = Modifier.testTag("mylist_grid")
                ) {
                    gridItemsIndexed(
                        items = activeItems,
                        key = { index, entry -> "${entry.animeId}_$index" },
                        contentType = { _, _ -> "watchlist_tile" }
                    ) { _, entry ->
                        val openAnime = remember(entry.animeId, onAnimeClick) { { onAnimeClick(entry.animeId) } }
                        val togglePin = remember(entry, viewModel) { { viewModel.togglePin(entry) } }
                        val openOptions = remember(entry) { { actionTarget = entry } }
                        MyListPosterTile(
                            entry = entry,
                            rarityTitle = state.summonRarities[entry.animeId],
                            onClick = openAnime,
                            onPinClick = togglePin,
                            onOptionClick = openOptions,
                            isTv = isTv
                        )
                    }
                }
            }
        }
    }

    // BottomSheet matching MyListActionBottomSheet in Anilab.zip
    actionTarget?.let { target ->
        ModalBottomSheet(
            onDismissRequest = { actionTarget = null },
            containerColor = AniLabDialog,
            contentColor = AniLabTextPrimary
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 8.dp)
            ) {
                Text(
                    text = target.title,
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(14.dp))

                // Pin / Unpin row
                SheetActionRow(
                    iconRes = if (target.isPinned) R.drawable.ic_pin else R.drawable.ic_pin_outline,
                    label = if (target.isPinned) "Unpin from top" else "Pin to top",
                    onClick = {
                        viewModel.togglePin(target)
                        actionTarget = null
                    }
                )

                // Status switchers
                WatchlistStatus.entries.forEach { status ->
                    val current = target.status == status.name
                    val rowShape = RoundedCornerShape(10.dp)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .tvFocusGlow(shape = rowShape, glowColor = AniLabRed, focusedScale = 1.02f, borderWidth = 2.dp)
                            .clip(rowShape)
                            .clickable {
                                viewModel.updateStatus(target, status)
                                actionTarget = null
                            }
                            .padding(vertical = 12.dp, horizontal = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "Move to ${status.label}",
                            style = MaterialTheme.typography.bodyLarge,
                            color = if (current) AniLabRed else Color.White
                        )
                        if (current) {
                            Icon(Icons.Rounded.Check, contentDescription = null, tint = AniLabRed)
                        }
                    }
                }

                // Remove from list
                val removeShape = RoundedCornerShape(10.dp)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .tvFocusGlow(shape = removeShape, glowColor = AniLabRed, focusedScale = 1.02f, borderWidth = 2.dp)
                        .clip(removeShape)
                        .clickable {
                            viewModel.removeFromWatchlist(target.animeId)
                            actionTarget = null
                        }
                        .padding(vertical = 12.dp, horizontal = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = AniLabIcons.BookmarkRemove,
                        contentDescription = null,
                        tint = AniLabRed
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Text(
                        text = "Remove from My List",
                        style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold),
                        color = AniLabRed
                    )
                }

                Spacer(modifier = Modifier.height(18.dp))
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MyListPosterTile(
    entry: WatchlistEntity,
    rarityTitle: String? = null,
    onClick: () -> Unit,
    onPinClick: () -> Unit,
    onOptionClick: () -> Unit,
    isTv: Boolean = LocalIsTv.current
) {
    val rarity = remember(rarityTitle) {
        com.example.ui.components.ShuffleRarity.fromTitle(rarityTitle)
    }
    val tileShape = RoundedCornerShape(12.dp)
    val baseModifier = Modifier
        .fillMaxWidth()
        .aspectRatio(if (isTv) 150f / 200f else 5f / 7f)
        .tvFocusGlow(shape = tileShape, glowColor = AniLabRed, focusedScale = 1.06f)
        .let { m ->
            if (rarity != null) {
                m.border(
                    width = 2.dp,
                    color = rarity.primaryColor.copy(alpha = 0.92f),
                    shape = tileShape
                )
            } else m
        }
        .clip(tileShape)
        .background(AniLabCard)
        .combinedClickable(
            onClick = onClick,
            onLongClick = onOptionClick
        )
        .testTag("watchlist_item_${entry.animeId}")

    Column(modifier = Modifier.fillMaxWidth()) {
        Box(modifier = baseModifier) {
            AsyncPosterImage(
                posterKeyOrUrl = entry.posterKey,
                contentDescription = entry.title,
                modifier = Modifier.fillMaxSize(),
                targetWidthPx = 225,
                targetHeightPx = 315,
                contentScale = ContentScale.Crop
            )

            // Top-left white ageRating pill
            if (com.example.ui.components.LocalShowRatingBadge.current && entry.ageRating.isNotBlank()) {
                com.example.ui.components.PosterRatingBadge(
                    text = entry.ageRating,
                    referenceHorizontalPadding = 7.dp,
                    badgeVerticalPadding = 2.dp,
                    baseFontSizeSp = 10f,
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(8.dp)
                )
            }

            // Bottom rarity badge for anime saved from Shuffle ("My Summons" look)
            if (rarity != null) {
                com.example.ui.components.RarityBadgePill(
                    rarity = rarity,
                    compact = true,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 8.dp)
                )
            }

            // Top-right Pin indicator & Option button (item_my_list.xml imagePin + imageOption)
            Row(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (entry.isPinned) {
                    Box(
                        modifier = Modifier
                            .size(28.dp)
                            .tvFocusGlow(shape = CircleShape, glowColor = AniLabRed, focusedScale = 1.08f, borderWidth = 2.dp)
                            .clip(CircleShape)
                            .background(Color(0x99121318))
                            .focusProperties { canFocus = !isTv }
                            .clickable(onClick = onPinClick),
                        contentAlignment = Alignment.Center
                    ) {
                        Image(
                            painter = painterResource(id = R.drawable.ic_pin),
                            contentDescription = "Pinned",
                            modifier = Modifier.size(16.dp),
                            colorFilter = ColorFilter.tint(AniLabRed)
                        )
                    }
                    Spacer(modifier = Modifier.width(2.dp))
                }
                Box(
                    modifier = Modifier
                        .size(30.dp)
                        .tvFocusGlow(shape = CircleShape, glowColor = AniLabRed, focusedScale = 1.08f, borderWidth = 2.dp)
                        .clip(CircleShape)
                        .background(Color(0x99121318))
                        .focusProperties { canFocus = !isTv }
                        .clickable(onClick = onOptionClick)
                        .testTag("mylist_option_${entry.animeId}"),
                    contentAlignment = Alignment.Center
                ) {
                    Image(
                        painter = painterResource(id = R.drawable.ic_option),
                        contentDescription = "Options for ${entry.title}",
                        modifier = Modifier.size(18.dp),
                        colorFilter = ColorFilter.tint(Color.White)
                    )
                }
            }
        }
        if (isTv) {
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = entry.title,
                style = MaterialTheme.typography.bodySmall.copy(
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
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

@Composable
private fun SheetActionRow(
    iconRes: Int,
    label: String,
    onClick: () -> Unit
) {
    val rowShape = RoundedCornerShape(10.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .tvFocusGlow(shape = rowShape, glowColor = AniLabRed, focusedScale = 1.02f, borderWidth = 2.dp)
            .clip(rowShape)
            .clickable(onClick = onClick)
            .padding(vertical = 12.dp, horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Image(
            painter = painterResource(id = iconRes),
            contentDescription = null,
            modifier = Modifier.size(20.dp),
            colorFilter = ColorFilter.tint(Color.White)
        )
        Spacer(modifier = Modifier.width(12.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.bodyLarge,
            color = Color.White
        )
    }
}

@Composable
private fun DownloadAnimeGroupCard(
    downloads: List<DownloadEntity>,
    onAnimeClick: () -> Unit,
    onPlayEpisode: (DownloadEntity) -> Unit,
    onPauseEpisode: (DownloadEntity) -> Unit,
    onResumeEpisode: (DownloadEntity) -> Unit,
    onRetryEpisode: (DownloadEntity) -> Unit,
    onDeleteEpisode: (DownloadEntity) -> Unit
) {
    val first = downloads.first()
    val savedEpisodes = downloads.filter { it.downloadState == "COMPLETED" }
    val savedCount = savedEpisodes.size
    val totalMb = savedEpisodes.sumOf { it.sizeMb }
    val firstPlayable = savedEpisodes.firstOrNull()

    Surface(
        color = AniLabCard,
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, AniLabBorder, RoundedCornerShape(14.dp))
            .testTag("download_group_${first.animeId}")
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            val headerRowShape = RoundedCornerShape(10.dp)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .tvFocusGlow(shape = headerRowShape, glowColor = AniLabRed, focusedScale = 1.02f, borderWidth = 2.dp)
                    .clip(headerRowShape)
                    .clickable(onClick = {
                        if (firstPlayable != null) onPlayEpisode(firstPlayable) else onAnimeClick()
                    })
                    .padding(4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                AsyncPosterImage(
                    posterKeyOrUrl = first.posterKey,
                    contentDescription = first.animeTitle,
                    modifier = Modifier
                        .width(64.dp)
                        .height(84.dp)
                        .clip(RoundedCornerShape(10.dp)),
                    targetWidthPx = 160,
                    targetHeightPx = 210,
                    contentScale = ContentScale.Crop
                )
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = first.animeTitle,
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                        color = AniLabTextPrimary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        BadgePill(
                            text = "$savedCount saved ${if (savedCount == 1) "ep" else "eps"}",
                            backgroundColor = AniLabRedOpacity,
                            contentColor = AniLabRed
                        )
                        if (totalMb > 0) {
                            BadgePill(
                                text = "$totalMb MB",
                                backgroundColor = AniLabChipInactive,
                                contentColor = Color.White
                            )
                        }
                    }
                }
                if (firstPlayable != null) {
                    IconButton(
                        onClick = { onPlayEpisode(firstPlayable) },
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .tvFocusGlow(shape = CircleShape, glowColor = AniLabRed, focusedScale = 1.08f, borderWidth = 2.dp)
                            .testTag("download_group_play_${first.animeId}")
                    ) {
                        Icon(
                            Icons.Rounded.PlayArrow,
                            contentDescription = "Play saved episode",
                            tint = AniLabRed
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))
            HorizontalDivider(color = AniLabBorder.copy(alpha = 0.6f), thickness = 0.6.dp)
            Spacer(modifier = Modifier.height(6.dp))

            downloads.forEachIndexed { idx, download ->
                if (idx > 0) {
                    HorizontalDivider(
                        color = AniLabBorder.copy(alpha = 0.35f),
                        thickness = 0.5.dp,
                        modifier = Modifier.padding(vertical = 4.dp)
                    )
                }
                val isCompleted = download.downloadState == "COMPLETED"
                val epRowShape = RoundedCornerShape(8.dp)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .then(
                            if (isCompleted) {
                                Modifier.tvFocusGlow(shape = epRowShape, glowColor = AniLabRed, focusedScale = 1.02f, borderWidth = 2.dp)
                            } else {
                                Modifier
                            }
                        )
                        .clip(epRowShape)
                        .clickable(enabled = isCompleted) { onPlayEpisode(download) }
                        .padding(vertical = 4.dp, horizontal = 4.dp)
                        .testTag("download_ep_row_${download.id}"),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Ep ${download.episodeNumber}: ${download.episodeTitle}",
                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = AniLabTextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        when (download.downloadState) {
                            "DOWNLOADING" -> {
                                LinearProgressIndicator(
                                    progress = { (download.progressPercent / 100f).coerceIn(0.02f, 1f) },
                                    color = AniLabRed,
                                    trackColor = AniLabChipInactive,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(4.dp)
                                        .clip(RoundedCornerShape(2.dp))
                                )
                                Spacer(modifier = Modifier.height(3.dp))
                                Text(
                                    text = "Downloading ${download.progressPercent}% • ${download.quality} • ${download.audioType}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = AniLabTextSecondary
                                )
                            }
                            "PAUSED" -> {
                                LinearProgressIndicator(
                                    progress = { (download.progressPercent / 100f).coerceIn(0.02f, 1f) },
                                    color = AniLabTextMutedCompat(),
                                    trackColor = AniLabChipInactive,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(4.dp)
                                        .clip(RoundedCornerShape(2.dp))
                                )
                                Spacer(modifier = Modifier.height(3.dp))
                                Text(
                                    text = "Paused (${download.progressPercent}%) • ${download.quality} • ${download.audioType}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = AniLabTextSecondary
                                )
                            }
                            "FAILED" -> {
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    BadgePill(
                                        text = "Download Failed",
                                        backgroundColor = AniLabRedOpacity,
                                        contentColor = AniLabRed
                                    )
                                    val errHint = download.errorMessage.orEmpty()
                                    if (errHint.isNotBlank()) {
                                        Text(
                                            text = errHint,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = AniLabTextSecondary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                            else -> {
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    BadgePill(
                                        text = download.quality,
                                        backgroundColor = AniLabRedOpacity,
                                        contentColor = AniLabRed
                                    )
                                    BadgePill(
                                        text = download.audioType,
                                        backgroundColor = AniLabChipInactive,
                                        contentColor = Color.White
                                    )
                                    BadgePill(
                                        text = "${download.sizeMb} MB",
                                        backgroundColor = AniLabChipInactive,
                                        contentColor = Color.White
                                    )
                                }
                            }
                        }
                    }

                    when (download.downloadState) {
                        "DOWNLOADING" -> {
                            IconButton(
                                onClick = { onPauseEpisode(download) },
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .tvFocusGlow(shape = CircleShape, glowColor = AniLabRed, focusedScale = 1.08f, borderWidth = 2.dp)
                                    .testTag("download_pause_${download.id}")
                            ) {
                                Icon(
                                    AniLabIcons.Pause,
                                    contentDescription = "Pause download",
                                    tint = AniLabRed
                                )
                            }
                        }
                        "PAUSED" -> {
                            IconButton(
                                onClick = { onResumeEpisode(download) },
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .tvFocusGlow(shape = CircleShape, glowColor = AniLabRed, focusedScale = 1.08f, borderWidth = 2.dp)
                                    .testTag("download_resume_${download.id}")
                            ) {
                                Icon(
                                    Icons.Rounded.PlayArrow,
                                    contentDescription = "Resume download",
                                    tint = AniLabRed
                                )
                            }
                            IconButton(
                                onClick = { onRetryEpisode(download) },
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .tvFocusGlow(shape = CircleShape, glowColor = AniLabRed, focusedScale = 1.08f, borderWidth = 2.dp)
                                    .testTag("download_retry_${download.id}")
                            ) {
                                Icon(
                                    Icons.Rounded.Refresh,
                                    contentDescription = "Retry download",
                                    tint = AniLabTextSecondary
                                )
                            }
                        }
                        "FAILED" -> {
                            IconButton(
                                onClick = { onRetryEpisode(download) },
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .tvFocusGlow(shape = CircleShape, glowColor = AniLabRed, focusedScale = 1.08f, borderWidth = 2.dp)
                                    .testTag("download_retry_${download.id}")
                            ) {
                                Icon(
                                    Icons.Rounded.Refresh,
                                    contentDescription = "Retry download",
                                    tint = AniLabRed
                                )
                            }
                        }
                        else -> {
                            IconButton(
                                onClick = { onPlayEpisode(download) },
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .tvFocusGlow(shape = CircleShape, glowColor = AniLabRed, focusedScale = 1.08f, borderWidth = 2.dp)
                                    .testTag("download_play_${download.id}")
                            ) {
                                Icon(
                                    Icons.Rounded.PlayArrow,
                                    contentDescription = "Play download",
                                    tint = AniLabRed
                                )
                            }
                        }
                    }

                    IconButton(
                        onClick = { onDeleteEpisode(download) },
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .tvFocusGlow(shape = CircleShape, glowColor = AniLabRed, focusedScale = 1.08f, borderWidth = 2.dp)
                            .testTag("download_delete_${download.id}")
                    ) {
                        Icon(
                            AniLabIcons.DeleteOutline,
                            contentDescription = "Delete download",
                            tint = AniLabTextSecondary
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun AniLabTextMutedCompat(): Color = AniLabTextSecondary
