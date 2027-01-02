package com.example.ui.screens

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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed as gridItemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import com.example.util.LocalIsTv
import com.example.util.tvFocusGlow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.data.model.AnimeItem
import com.example.data.model.ServerMode
import com.example.ui.components.AniLabEmptyState
import com.example.ui.components.AniLabErrorState
import com.example.ui.components.AniLabSearchSkeleton
import com.example.ui.components.AnimePosterCard
import com.example.ui.components.AsyncPosterImage
import com.example.ui.theme.AniLabCard
import com.example.ui.theme.AniLabChipInactive
import com.example.ui.theme.AniLabRed
import com.example.ui.theme.AniLabRedOpacity
import com.example.ui.theme.AniLabSurface
import com.example.ui.theme.AniLabTextMuted
import com.example.ui.viewmodel.ExploreViewModel
import com.example.util.AniLabDiagnosticLogger
import com.example.util.DiagnosticScreen
import com.example.util.TrackLazyGridScrollPerformance
import com.example.util.TrackLazyListScrollPerformance
import kotlinx.coroutines.delay

private val TopSearchThumbShape = RoundedCornerShape(12.dp)
private val TopSearchThumbScrimColor = Color(0x44121318)

@Composable
fun SearchScreen(
    viewModel: ExploreViewModel,
    onBack: () -> Unit,
    onFilterClick: () -> Unit,
    onAnimeClick: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val history by viewModel.searchHistory.collectAsStateWithLifecycle()
    val focusRequester = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val topSearchListState = rememberLazyListState()
    val resultsGridState = rememberLazyGridState()

    var hasAutoFocusedOnce by rememberSaveable { mutableStateOf(false) }
    var textFieldValue by rememberSaveable(stateSaver = TextFieldValue.Saver) {
        mutableStateOf(TextFieldValue(text = state.query, selection = TextRange(state.query.length)))
    }

    LaunchedEffect(state.query) {
        if (textFieldValue.text != state.query) {
            textFieldValue = TextFieldValue(
                text = state.query,
                selection = TextRange(state.query.length)
            )
        }
    }

    LaunchedEffect(Unit) {
        if (!hasAutoFocusedOnce) {
            hasAutoFocusedOnce = true
            delay(220L)
            textFieldValue = textFieldValue.copy(selection = TextRange(textFieldValue.text.length))
            runCatching { focusRequester.requestFocus() }
        }
    }

    LaunchedEffect(
        state.isLoading,
        state.query,
        state.items.size,
        state.searchThreeColumnGrid,
        state.errorMessage
    ) {
        if (!state.isLoading) {
            val cols = if (state.searchThreeColumnGrid) 3 else 2
            AniLabDiagnosticLogger.logSearchResults(
                event = if (state.errorMessage != null) "SEARCH_ERROR" else "SEARCH_RESULTS_UPDATED",
                details = "query='${state.query}' results=${state.items.size} cols=$cols err=${state.errorMessage ?: "none"}"
            )
        }
    }

    LaunchedEffect(resultsGridState, state.hasNextPage, state.isLoading, state.isLoadingMore) {
        snapshotFlow {
            val info = resultsGridState.layoutInfo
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
        // Top search bar matching fragment_search.xml: ic_back + 56dp #1F222A search box + 56x56dp Filter button
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 8.dp, end = 16.dp, top = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            val isTv = LocalIsTv.current
            IconButton(
                onClick = onBack,
                modifier = Modifier
                    .size(44.dp)
                    .minimumInteractiveComponentSize()
                    .focusProperties { canFocus = !isTv }
                    .testTag("search_back_button")
            ) {
                Image(
                    painter = painterResource(id = R.drawable.ic_back),
                    contentDescription = "Back",
                    modifier = Modifier.size(26.dp)
                )
            }

            Spacer(modifier = Modifier.width(4.dp))

            val searchBoxShape = RoundedCornerShape(16.dp)
            Row(
                modifier = Modifier
                    .weight(1f)
                    .height(56.dp)
                    .tvFocusGlow(shape = searchBoxShape, glowColor = AniLabRed, focusedScale = 1.02f, borderWidth = 2.dp)
                    .clip(searchBoxShape)
                    .background(AniLabCard)
                    .padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(modifier = Modifier.weight(1f)) {
                    if (state.query.isEmpty()) {
                        Text(
                            text = "Search",
                            style = MaterialTheme.typography.bodyLarge.copy(
                                fontSize = 16.sp,
                                fontWeight = FontWeight.SemiBold
                            ),
                            color = AniLabTextMuted
                        )
                    }
                    BasicTextField(
                        value = textFieldValue,
                        onValueChange = { incoming ->
                            textFieldValue = incoming
                            if (incoming.text != state.query) {
                                viewModel.updateQuery(incoming.text)
                            }
                        },
                        singleLine = true,
                        cursorBrush = SolidColor(AniLabRed),
                        textStyle = MaterialTheme.typography.bodyLarge.copy(
                            color = Color.White,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.SemiBold
                        ),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(
                            onSearch = {
                                focusManager.clearFocus()
                                keyboardController?.hide()
                                viewModel.submitSearch(state.query)
                            }
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .focusRequester(focusRequester)
                            .testTag("search_input")
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                if (state.query.isNotEmpty()) {
                    Image(
                        painter = painterResource(id = R.drawable.ic_clear),
                        contentDescription = "Clear search",
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .tvFocusGlow(shape = RoundedCornerShape(100.dp), glowColor = AniLabRed, focusedScale = 1.1f, borderWidth = 2.dp)
                            .size(22.dp)
                            .clickable {
                                textFieldValue = TextFieldValue("", TextRange(0))
                                viewModel.updateQuery("")
                            }
                            .testTag("search_clear_button"),
                        colorFilter = ColorFilter.tint(Color.White)
                    )
                } else {
                    Image(
                        painter = painterResource(id = R.drawable.ic_search),
                        contentDescription = null,
                        modifier = Modifier.size(20.dp),
                        colorFilter = ColorFilter.tint(AniLabTextMuted)
                    )
                }
            }

            Spacer(modifier = Modifier.width(10.dp))

            val filterBtnShape = RoundedCornerShape(16.dp)
            Box(
                modifier = Modifier
                    .size(56.dp)
                    .tvFocusGlow(shape = filterBtnShape, glowColor = AniLabRed, focusedScale = 1.06f, borderWidth = 2.dp)
                    .clip(filterBtnShape)
                    .background(AniLabRedOpacity)
                    .clickable(onClick = onFilterClick)
                    .testTag("search_filter_button"),
                contentAlignment = Alignment.Center
            ) {
                Image(
                    painter = painterResource(id = R.drawable.ic_filter),
                    contentDescription = "Sort & Filter",
                    modifier = Modifier.size(24.dp),
                    colorFilter = ColorFilter.tint(AniLabRed)
                )
            }
        }

        if (state.hasActiveFilters) {
            val activeDesc = listOfNotNull(
                state.selectedCategory.takeIf { it != "All" },
                state.selectedGenre.takeIf { it != "All" },
                state.selectedType.takeIf { it != "All" },
                state.selectedStatus.takeIf { it != "All" },
                state.selectedMinRating.takeIf { it != "All" }?.let { "★ $it" },
                state.selectedAgeRating.takeIf { it != "All" },
                state.selectedNsfwMode.takeIf { it != "Include" },
                state.selectedSeason.takeIf { it != "All" },
                state.selectedYear.takeIf { it != "All" },
                state.selectedCountry.takeIf { it != "All" }
            ).joinToString(" • ")
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "Filtered: $activeDesc",
                    style = MaterialTheme.typography.bodySmall,
                    color = AniLabTextMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                val clearChipShape = RoundedCornerShape(8.dp)
                Text(
                    text = "Clear filters",
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                    color = AniLabRed,
                    modifier = Modifier
                        .tvFocusGlow(shape = clearChipShape, glowColor = AniLabRed, focusedScale = 1.06f, borderWidth = 2.dp)
                        .clip(clearChipShape)
                        .clickable { viewModel.clearFiltersKeepQuery() }
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                )
            }
        }

        val gridCols = if (state.searchThreeColumnGrid) 3 else 2
        when {
            state.isLoading -> AniLabSearchSkeleton(
                columns = gridCols,
                showTopSearchesLayout = state.query.isBlank() && !state.hasActiveFilters
            )
            state.errorMessage != null -> AniLabErrorState(
                message = state.errorMessage ?: "Search error.",
                onRetry = viewModel::loadCatalog,
                onResetServerMode = if (state.serverMode != ServerMode.NORMAL) {
                    viewModel::restoreNormalServerAndReload
                } else {
                    null
                }
            )
            state.query.isBlank() && !state.hasActiveFilters -> {
                if (history.isNotEmpty()) {
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 24.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        itemsIndexed(history, key = { index, item -> "${item.query}_$index" }) { _, item ->
                            val chipShape = RoundedCornerShape(100.dp)
                            Box(
                                modifier = Modifier
                                    .height(32.dp)
                                    .tvFocusGlow(shape = chipShape, glowColor = AniLabRed, focusedScale = 1.06f, borderWidth = 2.dp)
                                    .clip(chipShape)
                                    .background(AniLabChipInactive)
                                    .clickable { viewModel.updateQuery(item.query) }
                                    .padding(horizontal = 14.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = item.query,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = Color.White,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = "Top Searches",
                    style = MaterialTheme.typography.titleLarge.copy(
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Bold
                    ),
                    color = Color.White,
                    modifier = Modifier.padding(horizontal = 24.dp)
                )
                Spacer(modifier = Modifier.height(12.dp))

                if (state.items.isEmpty()) {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        AniLabEmptyState(
                            title = "Not found",
                            subtitle = "No trending titles available right now.",
                            drawableResId = R.drawable.ic_not_found
                        )
                    }
                } else {
                    TrackLazyListScrollPerformance(
                        state = topSearchListState,
                        screenTag = DiagnosticScreen.SEARCH_RESULTS.tag,
                        screenFile = DiagnosticScreen.SEARCH_RESULTS.fileName
                    )
                    LazyColumn(
                        state = topSearchListState,
                        contentPadding = PaddingValues(horizontal = 24.dp, vertical = 6.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                        modifier = Modifier.testTag("top_searches_list")
                    ) {
                        itemsIndexed(
                            items = state.items,
                            key = { index, item -> "${item.id}_$index" },
                            contentType = { _, _ -> "top_search_row" }
                        ) { _, anime ->
                            val onRowClick = remember(onAnimeClick, anime.id) {
                                {
                                    focusManager.clearFocus()
                                    keyboardController?.hide()
                                    onAnimeClick(anime.id)
                                }
                            }
                            TopSearchRow(
                                anime = anime,
                                onClick = onRowClick
                            )
                        }
                    }
                }
            }
            state.items.isEmpty() -> {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    AniLabEmptyState(
                        title = "Not found",
                        subtitle = "Sorry, the keyword \"${state.query}\" cannot be found, please check again or search with another keyword.",
                        drawableResId = R.drawable.ic_not_found
                    )
                }
            }
            else -> {
                val isTvGrid = LocalIsTv.current
                val spacing = if (isTvGrid) 14.dp else if (gridCols == 2) 12.dp else 10.dp
                val ratio = if (isTvGrid) 150f / 200f else if (gridCols == 2) 0.70f else 5f / 7f
                TrackLazyGridScrollPerformance(
                    state = resultsGridState,
                    screenTag = DiagnosticScreen.SEARCH_RESULTS.tag,
                    screenFile = DiagnosticScreen.SEARCH_RESULTS.fileName
                )
                LazyVerticalGrid(
                    state = resultsGridState,
                    columns = if (isTvGrid) GridCells.Adaptive(minSize = 158.dp) else GridCells.Fixed(gridCols),
                    contentPadding = if (isTvGrid) PaddingValues(horizontal = 28.dp, vertical = 14.dp) else PaddingValues(horizontal = 16.dp, vertical = 14.dp),
                    horizontalArrangement = Arrangement.spacedBy(spacing),
                    verticalArrangement = Arrangement.spacedBy(if (isTvGrid) 18.dp else spacing),
                    modifier = Modifier.testTag("search_results_grid")
                ) {
                    gridItemsIndexed(
                        items = state.items,
                        key = { index, item -> "${item.id}_$index" },
                        contentType = { _, _ -> "poster_card" }
                    ) { _, anime ->
                        val onCardClick = remember(onAnimeClick, anime.id) {
                            {
                                focusManager.clearFocus()
                                keyboardController?.hide()
                                viewModel.submitSearch(viewModel.uiState.value.query)
                                onAnimeClick(anime.id)
                            }
                        }
                        if (isTvGrid) {
                            Column(modifier = Modifier.fillMaxWidth()) {
                                AnimePosterCard(
                                    anime = anime,
                                    onClick = onCardClick,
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
                                onClick = onCardClick,
                                modifier = Modifier.fillMaxWidth(),
                                aspectRatio = ratio
                            )
                        }
                    }
                    if (state.isLoadingMore) {
                        item(
                            key = "search_loading_more",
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
                    }
                }
            }
        }
    }
}

@Composable
private fun TopSearchRow(
    anime: AnimeItem,
    onClick: () -> Unit
) {
    val rowShape = RoundedCornerShape(12.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(112.5.dp)
            .tvFocusGlow(shape = rowShape, glowColor = AniLabRed, focusedScale = 1.02f, borderWidth = 2.dp)
            .clip(rowShape)
            .clickable(onClick = onClick)
            .testTag("top_search_${anime.id}"),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .width(150.dp)
                .height(112.5.dp)
                .clip(TopSearchThumbShape)
                .background(AniLabCard)
        ) {
            AsyncPosterImage(
                posterKeyOrUrl = anime.posterKey,
                contentDescription = anime.title,
                modifier = Modifier.fillMaxSize(),
                targetWidthPx = 225,
                targetHeightPx = 170,
                contentScale = ContentScale.Crop
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(TopSearchThumbScrimColor)
            )
            Image(
                painter = painterResource(id = R.drawable.ic_play_episode),
                contentDescription = null,
                modifier = Modifier
                    .size(38.dp)
                    .align(Alignment.Center)
            )
        }
        Spacer(modifier = Modifier.width(16.dp))
        Text(
            text = anime.title,
            style = MaterialTheme.typography.titleMedium.copy(
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold
            ),
            color = Color.White,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
    }
}
