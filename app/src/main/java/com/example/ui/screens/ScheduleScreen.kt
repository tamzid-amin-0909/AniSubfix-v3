package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import com.example.util.LocalIsTv
import com.example.util.tvFocusGlow
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.data.model.AnimeItem
import com.example.data.model.ScheduleSlot
import com.example.data.model.ServerMode
import com.example.ui.components.AniLabEmptyState
import com.example.ui.components.AniLabErrorState
import com.example.ui.components.AniLabScheduleSkeleton
import com.example.ui.components.AniLabScheduleSlotsSkeleton
import com.example.ui.components.AniLabScreenHeader
import com.example.ui.components.AsyncPosterImage
import com.example.ui.components.LocalBottomChromePadding
import com.example.ui.theme.AniLabCard
import com.example.ui.theme.AniLabRed
import com.example.ui.theme.AniLabSurface
import com.example.ui.theme.AniLabTextGray
import com.example.ui.viewmodel.ScheduleViewModel

@Composable
fun ScheduleScreen(
    viewModel: ScheduleViewModel,
    watchlistIds: Set<String>,
    onToggleWatchlist: (AnimeItem, Boolean) -> Unit,
    onAnimeClick: (String) -> Unit,
    onWatchClick: (String, Int) -> Unit,
    onSearchClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(AniLabSurface)
    ) {
        AniLabScreenHeader(
            title = "Schedule",
            serverMode = state.serverMode,
            onSearchClick = onSearchClick
        )

        when {
            state.isLoading -> AniLabScheduleSkeleton()
            state.errorMessage != null -> AniLabErrorState(
                message = state.errorMessage ?: "Unable to load release schedule.",
                onRetry = viewModel::loadSchedule,
                onResetServerMode = if (state.serverMode != ServerMode.NORMAL) {
                    viewModel::restoreNormalServerAndReload
                } else {
                    null
                }
            )
            else -> {
                Spacer(modifier = Modifier.height(10.dp))
                val dateStripState = rememberLazyListState(
                    initialFirstVisibleItemIndex = (state.selectedDayIndex - 2).coerceAtLeast(0)
                )
                LaunchedEffect(state.selectedDayIndex, state.days.size) {
                    if (state.days.isNotEmpty()) {
                        val target = (state.selectedDayIndex - 2).coerceIn(0, state.days.lastIndex)
                        dateStripState.animateScrollToItem(target)
                    }
                }

                val isTv = LocalIsTv.current
                // 50x78dp capsule date strip (-7 days before today .. Today .. +7 days after)
                LazyRow(
                    state = dateStripState,
                    contentPadding = PaddingValues(
                        horizontal = 24.dp,
                        vertical = if (isTv) 8.dp else 0.dp
                    ),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    itemsIndexed(state.days) { index, day ->
                        val selected = index == state.selectedDayIndex
                        val pillShape = RoundedCornerShape(100.dp)
                        Column(
                            modifier = Modifier
                                .width(50.dp)
                                .height(78.dp)
                                .tvFocusGlow(shape = pillShape, glowColor = AniLabRed, focusedScale = 1.07f, borderWidth = 2.dp)
                                .clip(pillShape)
                                .then(
                                    if (selected) {
                                        Modifier.background(AniLabRed)
                                    } else {
                                        Modifier
                                            .background(Color.Transparent)
                                            .border(1.5.dp, AniLabTextGray, pillShape)
                                    }
                                )
                                .clickable { viewModel.selectDay(index) }
                                .testTag("schedule_day_${day.dateIso.ifBlank { day.shortName }}"),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center
                        ) {
                            Text(
                                text = day.shortName,
                                style = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.sp),
                                color = if (selected) Color.White else AniLabTextGray
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = day.dateNumber.ifBlank { "${12 + index}" },
                                style = MaterialTheme.typography.titleSmall.copy(
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Bold
                                ),
                                color = if (selected) Color.White else AniLabTextGray
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))

                val activeDay = state.days.getOrNull(state.selectedDayIndex)
                val bottomChromePadding = LocalBottomChromePadding.current
                when {
                    state.isSwitchingDay -> {
                        AniLabScheduleSlotsSkeleton(modifier = Modifier.fillMaxSize())
                    }
                    activeDay == null || activeDay.slots.isEmpty() -> {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(bottom = 32.dp + bottomChromePadding),
                            contentAlignment = Alignment.Center
                        ) {
                            AniLabEmptyState(
                                title = "No Release Schedule",
                                subtitle = "There are no scheduled episodes on ${activeDay?.dayName ?: "this day"}.",
                                drawableResId = R.drawable.ic_no_release_calendar
                            )
                        }
                    }
                    else -> {
                        val slotsListState = rememberLazyListState()
                        LazyColumn(
                            state = slotsListState,
                            contentPadding = PaddingValues(
                                start = 24.dp,
                                end = 24.dp,
                                top = 8.dp,
                                bottom = 16.dp + bottomChromePadding
                            ),
                            verticalArrangement = Arrangement.spacedBy(20.dp),
                            modifier = Modifier.testTag("schedule_slots_list")
                        ) {
                            itemsIndexed(
                                items = activeDay.slots,
                                key = { index, slot -> "${slot.anime.id}_${slot.episodeNumber}_$index" },
                                contentType = { _, _ -> "schedule_slot" }
                            ) { _, slot ->
                                val inList = slot.anime.id in watchlistIds
                                val cardClick = remember(slot.anime.id, onAnimeClick) {
                                    { onAnimeClick(slot.anime.id) }
                                }
                                val toggleClick = remember(slot.anime, inList, onToggleWatchlist) {
                                    { onToggleWatchlist(slot.anime, inList) }
                                }
                                AniLabReleaseSlotItem(
                                    slot = slot,
                                    inWatchlist = inList,
                                    onCardClick = cardClick,
                                    onToggleWatchlist = toggleClick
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
internal fun AniLabReleaseSlotItem(
    slot: ScheduleSlot,
    inWatchlist: Boolean,
    onCardClick: () -> Unit,
    onToggleWatchlist: () -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        // Red 16x6dp dash + time header (item_release_calendar.xml)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .width(16.dp)
                    .height(6.dp)
                    .clip(RoundedCornerShape(100.dp))
                    .background(AniLabRed)
            )
            Spacer(modifier = Modifier.width(10.dp))
            Text(
                text = slot.airTime,
                style = MaterialTheme.typography.titleMedium.copy(
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Medium
                ),
                color = Color.White,
                maxLines = 1
            )
        }

        Spacer(modifier = Modifier.height(12.dp))

        val rowShape = RoundedCornerShape(12.dp)
        // 150x112.5dp thumbnail + title + Episode X + red My List pill button
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .tvFocusGlow(shape = rowShape, glowColor = AniLabRed, focusedScale = 1.02f, borderWidth = 2.dp)
                .clip(rowShape)
                .clickable(onClick = onCardClick)
                .padding(4.dp)
                .testTag("schedule_slot_${slot.anime.id}"),
            verticalAlignment = Alignment.CenterVertically
        ) {
            val thumbShape = RoundedCornerShape(12.dp)
            Box(
                modifier = Modifier
                    .width(150.dp)
                    .height(112.5.dp)
                    .tvFocusGlow(shape = thumbShape, glowColor = AniLabRed, focusedScale = 1.04f, borderWidth = 2.dp)
                    .clip(thumbShape)
                    .background(AniLabCard)
                    .clickable(onClick = onCardClick)
                    .testTag("schedule_slot_thumbnail_${slot.anime.id}")
            ) {
                AsyncPosterImage(
                    posterKeyOrUrl = slot.anime.posterKey,
                    contentDescription = slot.anime.title,
                    modifier = Modifier.fillMaxSize(),
                    targetWidthPx = 240,
                    targetHeightPx = 180,
                    contentScale = ContentScale.Crop
                )
            }

            Spacer(modifier = Modifier.width(16.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = slot.anime.title,
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold
                    ),
                    color = Color.White,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "Episode ${slot.episodeNumber}",
                    style = MaterialTheme.typography.bodyMedium.copy(
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold
                    ),
                    color = Color.White,
                    maxLines = 1
                )
                Spacer(modifier = Modifier.height(10.dp))
                val listBtnShape = RoundedCornerShape(100.dp)
                if (inWatchlist) {
                    OutlinedButton(
                        onClick = onToggleWatchlist,
                        shape = listBtnShape,
                        border = BorderStroke(1.5.dp, AniLabRed),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = AniLabRed),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                        modifier = Modifier
                            .height(32.dp)
                            .tvFocusGlow(shape = listBtnShape, glowColor = AniLabRed, focusedScale = 1.06f, borderWidth = 2.dp)
                            .testTag("schedule_mylist_${slot.anime.id}")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Check,
                            contentDescription = null,
                            tint = AniLabRed,
                            modifier = Modifier.size(15.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = "In List",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                } else {
                    Button(
                        onClick = onToggleWatchlist,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = AniLabRed,
                            contentColor = Color.White
                        ),
                        shape = listBtnShape,
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 0.dp),
                        modifier = Modifier
                            .height(32.dp)
                            .tvFocusGlow(shape = listBtnShape, glowColor = AniLabRed, focusedScale = 1.06f, borderWidth = 2.dp)
                            .testTag("schedule_mylist_${slot.anime.id}")
                    ) {
                        Image(
                            painter = painterResource(id = R.drawable.ic_add),
                            contentDescription = null,
                            modifier = Modifier.size(13.dp),
                            colorFilter = ColorFilter.tint(Color.White)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "My List",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }
    }
}
