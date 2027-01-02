package com.example.ui.screens

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed as gridItemsIndexed
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.platform.testTag
import com.example.util.LocalIsTv
import com.example.util.tvFocusGlow
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.data.model.ServerMode
import com.example.data.model.SortOption
import com.example.ui.components.AniLabEmptyState
import com.example.ui.components.AniLabErrorState
import com.example.ui.components.AniLabSearchSkeleton
import com.example.ui.components.AnimePosterCard
import com.example.ui.theme.AniLabBorder
import com.example.ui.theme.AniLabButtonGray
import com.example.ui.theme.AniLabChipInactive
import com.example.ui.theme.AniLabRed
import com.example.ui.theme.AniLabRedOpacity
import com.example.ui.theme.AniLabSurface
import com.example.ui.viewmodel.ExploreViewModel
import com.example.util.AniLabDiagnosticLogger
import com.example.util.DiagnosticScreen
import com.example.util.TrackLazyGridScrollPerformance

/**
 * Matches AniLab fragment_filter_result.xml & fragment_category_detail.xml
 */
@Composable
fun ExploreScreen(
    viewModel: ExploreViewModel,
    title: String = "Filter",
    onBack: (() -> Unit)? = null,
    onFilterClick: (() -> Unit)? = null,
    onSearchClick: (() -> Unit)? = null,
    gridColumns: Int = 3,
    onAnimeClick: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val gridState = rememberLazyGridState()

    LaunchedEffect(
        title,
        state.isLoading,
        state.items.size,
        state.selectedGenre,
        state.selectedType,
        state.selectedStatus,
        state.selectedSort,
        state.errorMessage
    ) {
        if (!state.isLoading) {
            AniLabDiagnosticLogger.logSeeAll(
                event = if (state.errorMessage != null) "SEE_ALL_ERROR" else "SEE_ALL_LOADED",
                details = "title=$title cols=$gridColumns items=${state.items.size} genre=${state.selectedGenre} type=${state.selectedType} status=${state.selectedStatus} sort=${state.selectedSort.label} err=${state.errorMessage ?: "none"}"
            )
        }
    }

    TrackLazyGridScrollPerformance(
        state = gridState,
        screenTag = DiagnosticScreen.SEE_ALL.tag,
        screenFile = DiagnosticScreen.SEE_ALL.fileName
    )

    LaunchedEffect(gridState, state.hasNextPage, state.isLoading, state.isLoadingMore) {
        snapshotFlow {
            val info = gridState.layoutInfo
            val lastVisible = info.visibleItemsInfo.lastOrNull()?.index ?: -1
            lastVisible to info.totalItemsCount
        }.distinctUntilChanged().collect { (lastVisible, total) ->
            if (total > 0 && lastVisible >= total - 4 && state.hasNextPage && !state.isLoading && !state.isLoadingMore) {
                viewModel.loadMore()
            }
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(AniLabSurface)
            .statusBarsPadding()
    ) {
        // Header: Back + 24sp bold white Title + optional top-right Search icon
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.weight(1f)
            ) {
                if (onBack != null) {
                    val isTv = LocalIsTv.current
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier
                            .size(44.dp)
                            .minimumInteractiveComponentSize()
                            .focusProperties { canFocus = !isTv }
                            .testTag("filter_result_back")
                    ) {
                        Image(
                            painter = painterResource(id = R.drawable.ic_back),
                            contentDescription = "Back",
                            modifier = Modifier.size(26.dp)
                        )
                    }
                    Spacer(modifier = Modifier.width(6.dp))
                }
                Text(
                    text = title,
                    style = MaterialTheme.typography.headlineSmall.copy(
                        fontSize = 24.sp,
                        fontWeight = FontWeight.Bold
                    ),
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (onSearchClick != null) {
                IconButton(
                    onClick = onSearchClick,
                    modifier = Modifier
                        .size(44.dp)
                        .minimumInteractiveComponentSize()
                        .tvFocusGlow(shape = CircleShape, glowColor = AniLabRed, focusedScale = 1.08f, borderWidth = 2.dp)
                        .testTag("category_detail_search")
                ) {
                    Image(
                        painter = painterResource(id = R.drawable.ic_search),
                        contentDescription = "Search anime",
                        modifier = Modifier.size(22.dp)
                    )
                }
            }
        }

        // Active Filter pills + 56dp ic_filter button (fragment_filter_result.xml)
        if (onFilterClick != null) {
            val activePills = buildList {
                add(state.selectedSort.label)
                if (state.selectedCategory != "All") add(state.selectedCategory)
                if (state.selectedType != "All") add(state.selectedType)
                if (state.selectedStatus != "All") add(state.selectedStatus)
                if (state.selectedSeason != "All") add(state.selectedSeason)
                if (state.selectedYear != "All") add(state.selectedYear)
                if (state.selectedCountry != "All") add(state.selectedCountry)
                if (state.selectedMinRating != "All") add("★ ${state.selectedMinRating}")
                if (state.selectedAgeRating != "All") add(state.selectedAgeRating)
                if (state.selectedGenre != "All") add(state.selectedGenre)
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                LazyRow(
                    modifier = Modifier.weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    itemsIndexed(activePills, key = { index, pill -> "${pill}_$index" }) { _, pill ->
                        Box(
                            modifier = Modifier
                                .height(36.dp)
                                .clip(RoundedCornerShape(100.dp))
                                .background(AniLabRed)
                                .padding(horizontal = 16.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = pill,
                                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                                color = Color.White
                            )
                        }
                    }
                }
                Spacer(modifier = Modifier.width(10.dp))
                val filterBtnShape = RoundedCornerShape(14.dp)
                Box(
                    modifier = Modifier
                        .size(50.dp)
                        .tvFocusGlow(shape = filterBtnShape, glowColor = AniLabRed, focusedScale = 1.06f, borderWidth = 2.dp)
                        .clip(filterBtnShape)
                        .background(AniLabRedOpacity)
                        .clickable(onClick = onFilterClick)
                        .testTag("open_filter_sheet_button"),
                    contentAlignment = Alignment.Center
                ) {
                    Image(
                        painter = painterResource(id = R.drawable.ic_filter),
                        contentDescription = "Sort & Filter",
                        modifier = Modifier.size(22.dp),
                        colorFilter = ColorFilter.tint(AniLabRed)
                    )
                }
            }
        }

        when {
            state.isLoading -> AniLabSearchSkeleton(columns = gridColumns, showTopSearchesLayout = false)
            state.errorMessage != null -> AniLabErrorState(
                message = state.errorMessage ?: "Unable to load catalog.",
                onRetry = viewModel::loadCatalog,
                onResetServerMode = if (state.serverMode != ServerMode.NORMAL) {
                    viewModel::restoreNormalServerAndReload
                } else {
                    null
                }
            )
            state.items.isEmpty() -> Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                AniLabEmptyState(
                    title = "Not found",
                    subtitle = "No anime matched your selected filters.",
                    drawableResId = R.drawable.ic_not_found,
                    actionLabel = "Reset Filter",
                    onAction = viewModel::clearFilters
                )
            }
            else -> {
                val isTvGrid = LocalIsTv.current
                val safeCols = gridColumns.coerceIn(2, 4)
                val spacing = if (isTvGrid) 14.dp else if (safeCols == 2) 12.dp else 10.dp
                val ratio = if (isTvGrid) 150f / 200f else if (safeCols == 2) 0.70f else 5f / 7f
                LazyVerticalGrid(
                    state = gridState,
                    columns = if (isTvGrid) GridCells.Adaptive(minSize = 158.dp) else GridCells.Fixed(safeCols),
                    contentPadding = if (isTvGrid) PaddingValues(horizontal = 28.dp, vertical = 14.dp) else PaddingValues(horizontal = 16.dp, vertical = 14.dp),
                    horizontalArrangement = Arrangement.spacedBy(spacing),
                    verticalArrangement = Arrangement.spacedBy(if (isTvGrid) 18.dp else spacing),
                    modifier = Modifier.testTag("explore_grid")
                ) {
                    gridItemsIndexed(
                        items = state.items,
                        key = { index, item -> "${item.id}_$index" },
                        contentType = { _, _ -> "poster_card" }
                    ) { _, anime ->
                        val itemClick = remember(anime.id, onAnimeClick) { { onAnimeClick(anime.id) } }
                        if (isTvGrid) {
                            Column(modifier = Modifier.fillMaxWidth()) {
                                AnimePosterCard(
                                    anime = anime,
                                    onClick = itemClick,
                                    modifier = Modifier.fillMaxWidth(),
                                    aspectRatio = ratio,
                                    scaleBadgesWithCard = true
                                )
                                Spacer(modifier = Modifier.height(6.dp))
                                Text(
                                    text = anime.title,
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
                        } else {
                            AnimePosterCard(
                                anime = anime,
                                onClick = itemClick,
                                modifier = Modifier.fillMaxWidth(),
                                aspectRatio = ratio
                            )
                        }
                    }
                    if (state.isLoadingMore) {
                        item(
                            key = "explore_loading_more",
                            span = { GridItemSpan(maxLineSpan) },
                            contentType = "loading_footer"
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 16.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                CircularProgressIndicator(
                                    color = AniLabRed,
                                    strokeWidth = 2.5.dp,
                                    modifier = Modifier.size(28.dp)
                                )
                            }
                        }
                    } else if (state.hasNextPage) {
                        item(
                            key = "explore_load_more_button",
                            span = { GridItemSpan(maxLineSpan) },
                            contentType = "load_more_footer"
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 12.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                val loadMoreShape = RoundedCornerShape(100.dp)
                                Button(
                                    onClick = viewModel::loadMore,
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = AniLabChipInactive,
                                        contentColor = Color.White
                                    ),
                                    shape = loadMoreShape,
                                    modifier = Modifier
                                        .tvFocusGlow(shape = loadMoreShape, glowColor = AniLabRed, focusedScale = 1.05f, borderWidth = 2.dp)
                                        .testTag("explore_load_more_button")
                                ) {
                                    Text("Load more", fontSize = 13.sp, fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Matches AniLab fragment_filter.xml ("Sort & Filter" with Reset GrayButton + Apply RedButton)
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun FilterScreen(
    viewModel: ExploreViewModel,
    onBack: () -> Unit,
    onApply: () -> Unit,
    modifier: Modifier = Modifier
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val types = listOf("All", "TV", "Movie", "ONA", "OVA", "Special")
    val statuses = listOf("All", "Ongoing", "Completed", "Upcoming")
    val ratings = listOf("All", "9.0+", "8.0+", "7.0+", "6.0+", "5.0+")
    val ageRatings = listOf("All", "G", "PG", "PG-13", "R", "R+", "Rx")
    val seasons = listOf("All", "Winter", "Spring", "Summer", "Fall")
    val years = listOf("All", "2026", "2025", "2024", "2023", "2022", "2021", "2020", "2010s", "2000s", "Classic")
    val countries = listOf("All", "Japan", "China", "Korea")
    val genres = state.availableGenres.ifEmpty {
        listOf("All") + com.example.data.remote.anilist.AniListMapper.DEFAULT_ANILIST_GENRES
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(AniLabSurface)
            .statusBarsPadding()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            val isTv = LocalIsTv.current
            IconButton(
                onClick = onBack,
                modifier = Modifier
                    .size(44.dp)
                    .minimumInteractiveComponentSize()
                    .focusProperties { canFocus = !isTv }
                    .testTag("filter_back_button")
            ) {
                Image(
                    painter = painterResource(id = R.drawable.ic_back),
                    contentDescription = "Back",
                    modifier = Modifier.size(26.dp)
                )
            }
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = "Sort & Filter",
                style = MaterialTheme.typography.headlineSmall.copy(
                    fontSize = 24.sp,
                    fontWeight = FontWeight.Bold
                ),
                color = Color.White
            )
        }

        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(22.dp)
        ) {
            FilterChipSection(
                title = "Sort",
                options = SortOption.entries.map { it.label },
                selected = state.selectedSort.label,
                onSelect = { label ->
                    SortOption.entries.find { it.label == label }?.let(viewModel::selectSort)
                }
            )

            FilterChipSection(
                title = "Category",
                options = ExploreViewModel.CATEGORY_LABELS,
                selected = state.selectedCategory,
                onSelect = viewModel::selectCategory
            )

            FilterChipSection(
                title = "Type",
                options = types,
                selected = state.selectedType,
                onSelect = viewModel::selectType
            )

            FilterChipSection(
                title = "Status",
                options = statuses,
                selected = state.selectedStatus,
                onSelect = viewModel::selectStatus
            )

            FilterChipSection(
                title = "Rating",
                options = ratings,
                selected = state.selectedMinRating,
                onSelect = viewModel::selectMinRating
            )

            FilterChipSection(
                title = "Age Rating",
                options = ageRatings,
                selected = state.selectedAgeRating,
                onSelect = viewModel::selectAgeRating
            )

            FilterChipSection(
                title = "Season",
                options = seasons,
                selected = state.selectedSeason,
                onSelect = viewModel::selectSeason
            )

            FilterChipSection(
                title = "Year",
                options = years,
                selected = state.selectedYear,
                onSelect = viewModel::selectYear
            )

            FilterChipSection(
                title = "Country",
                options = countries,
                selected = state.selectedCountry,
                onSelect = viewModel::selectCountry
            )

            FilterChipSection(
                title = "Genre",
                options = genres,
                selected = state.selectedGenre,
                onSelect = viewModel::selectGenre
            )

            Spacer(modifier = Modifier.height(12.dp))
        }

        // Bottom Reset & Apply bar (fragment_filter.xml)
        HorizontalDivider(color = AniLabBorder)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(AniLabSurface)
                .navigationBarsPadding()
                .padding(horizontal = 24.dp, vertical = 18.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            val pillShape = RoundedCornerShape(100.dp)
            Button(
                onClick = viewModel::clearFilters,
                colors = ButtonDefaults.buttonColors(
                    containerColor = AniLabButtonGray,
                    contentColor = Color.White
                ),
                shape = pillShape,
                modifier = Modifier
                    .weight(1f)
                    .height(54.dp)
                    .tvFocusGlow(shape = pillShape, glowColor = AniLabRed, focusedScale = 1.03f, borderWidth = 2.dp)
                    .testTag("filter_reset_button")
            ) {
                Text(
                    text = "Reset",
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold
                )
            }
            Button(
                onClick = onApply,
                colors = ButtonDefaults.buttonColors(
                    containerColor = AniLabRed,
                    contentColor = Color.White
                ),
                shape = pillShape,
                modifier = Modifier
                    .weight(1f)
                    .height(54.dp)
                    .tvFocusGlow(shape = pillShape, glowColor = AniLabRed, focusedScale = 1.03f, borderWidth = 2.dp)
                    .testTag("filter_apply_button")
            ) {
                Text(
                    text = "Apply",
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FilterChipSection(
    title: String,
    options: List<String>,
    selected: String,
    onSelect: (String) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleLarge.copy(
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold
            ),
            color = Color.White
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            options.forEach { option ->
                val isSelected = option == selected
                val chipShape = RoundedCornerShape(100.dp)
                Box(
                    modifier = Modifier
                        .height(36.dp)
                        .tvFocusGlow(shape = chipShape, glowColor = AniLabRed, focusedScale = 1.06f, borderWidth = 2.dp)
                        .clip(chipShape)
                        .background(if (isSelected) AniLabRed else AniLabChipInactive)
                        .clickable { onSelect(option) }
                        .padding(horizontal = 18.dp)
                        .testTag("filter_chip_${title.lowercase()}_$option"),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = option,
                        style = MaterialTheme.typography.labelLarge.copy(
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold
                        ),
                        color = Color.White
                    )
                }
            }
        }
    }
}
