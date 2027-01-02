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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.Color
import com.example.util.LocalIsTv
import com.example.util.tvFocusGlow
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.ui.components.AniLabEmptyState
import com.example.ui.components.AniLabErrorState
import com.example.ui.components.AniLabLoadingSkeleton
import com.example.ui.components.AsyncPosterImage
import com.example.ui.theme.AniLabCard
import com.example.ui.theme.AniLabRed
import com.example.ui.theme.AniLabRedOpacity
import com.example.ui.theme.AniLabSurface
import com.example.ui.viewmodel.NotificationsViewModel

@Composable
fun NotificationsScreen(
    viewModel: NotificationsViewModel,
    onBack: () -> Unit,
    onAnimeClick: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    var menuExpanded by remember { mutableStateOf(false) }
    val lifecycleOwner = LocalLifecycleOwner.current

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.loadNotifications(force = false)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(AniLabSurface)
            .statusBarsPadding()
    ) {
        // Header matching fragment_notification.xml (ic_back + "Notification" + ic_option_notification)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                val isTv = LocalIsTv.current
                IconButton(
                    onClick = onBack,
                    modifier = Modifier
                        .size(44.dp)
                        .minimumInteractiveComponentSize()
                        .focusProperties { canFocus = !isTv }
                        .testTag("notifications_back_button")
                ) {
                    Image(
                        painter = painterResource(id = R.drawable.ic_back),
                        contentDescription = "Back",
                        modifier = Modifier.size(24.dp)
                    )
                }
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = "Notification",
                    style = MaterialTheme.typography.headlineSmall.copy(
                        fontSize = 24.sp,
                        fontWeight = FontWeight.Bold
                    ),
                    color = Color.White
                )
            }

            Box {
                IconButton(
                    onClick = { menuExpanded = true },
                    modifier = Modifier
                        .size(44.dp)
                        .minimumInteractiveComponentSize()
                        .tvFocusGlow(shape = CircleShape, glowColor = AniLabRed, focusedScale = 1.08f, borderWidth = 2.dp)
                ) {
                    Image(
                        painter = painterResource(id = R.drawable.ic_option_notification),
                        contentDescription = "Notification options",
                        modifier = Modifier.size(22.dp)
                    )
                }
                DropdownMenu(
                    expanded = menuExpanded,
                    onDismissRequest = { menuExpanded = false },
                    containerColor = AniLabCard
                ) {
                    DropdownMenuItem(
                        text = { Text("Refresh notifications", color = Color.White) },
                        modifier = Modifier.tvFocusGlow(shape = RoundedCornerShape(8.dp), glowColor = AniLabRed, focusedScale = 1.02f, borderWidth = 2.dp),
                        onClick = {
                            menuExpanded = false
                            viewModel.loadNotifications()
                        }
                    )
                }
            }
        }

        when {
            state.isLoading -> AniLabLoadingSkeleton()
            state.errorMessage != null -> AniLabErrorState(
                message = state.errorMessage ?: "Failed to load notifications.",
                onRetry = viewModel::loadNotifications,
                onResetServerMode = viewModel::restoreNormalServerAndReload
            )
            state.items.isEmpty() -> Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                AniLabEmptyState(
                    title = "No Notifications",
                    subtitle = "New episode release alerts will appear here.",
                    drawableResId = R.drawable.ic_empty_my_list
                )
            }
            else -> {
                // Exact item_notification.xml: 150x112.5dp thumbnail with centered ic_play_episode + title/timeAgo/episode + red Update badge
                LazyColumn(
                    contentPadding = PaddingValues(horizontal = 24.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(18.dp),
                    modifier = Modifier.testTag("notifications_list")
                ) {
                    itemsIndexed(
                        items = state.items,
                        key = { index, item -> "${item.id}_$index" },
                        contentType = { _, _ -> "notification_row" }
                    ) { _, item ->
                        val openAnime = remember(item.animeId, onAnimeClick) { { onAnimeClick(item.animeId) } }
                        val rowShape = RoundedCornerShape(12.dp)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(112.dp)
                                .tvFocusGlow(shape = rowShape, glowColor = AniLabRed, focusedScale = 1.02f, borderWidth = 2.dp)
                                .clip(rowShape)
                                .clickable(onClick = openAnime),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .width(150.dp)
                                    .height(112.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(AniLabCard)
                            ) {
                                AsyncPosterImage(
                                    posterKeyOrUrl = item.posterKey,
                                    contentDescription = item.title,
                                    modifier = Modifier.fillMaxSize(),
                                    targetWidthPx = 240,
                                    targetHeightPx = 180,
                                    contentScale = ContentScale.Crop
                                )
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .background(Color(0x55121318))
                                )
                                Image(
                                    painter = painterResource(id = R.drawable.ic_play_episode),
                                    contentDescription = "Play",
                                    modifier = Modifier
                                        .size(38.dp)
                                        .align(Alignment.Center)
                                )
                            }

                            Spacer(modifier = Modifier.width(18.dp))

                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(112.dp),
                                verticalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = item.title,
                                        style = MaterialTheme.typography.titleMedium.copy(
                                            fontSize = 17.sp,
                                            fontWeight = FontWeight.Bold
                                        ),
                                        color = Color.White,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = item.timeAgo,
                                        fontSize = 10.sp,
                                        color = Color.White
                                    )
                                }

                                Text(
                                    text = item.message,
                                    style = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.sp),
                                    color = Color.White,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )

                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(AniLabRedOpacity)
                                        .padding(horizontal = 10.dp, vertical = 5.dp)
                                ) {
                                    Text(
                                        text = item.episodeBadge.ifBlank { "Update" },
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = AniLabRed
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
