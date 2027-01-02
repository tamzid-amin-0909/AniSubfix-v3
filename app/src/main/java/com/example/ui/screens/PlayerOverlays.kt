package com.example.ui.screens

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
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed as gridItemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.foundation.focusGroup
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import com.example.util.LocalIsTv
import com.example.util.tvFocusGlow
import kotlinx.coroutines.delay
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.model.AnimeComment
import com.example.data.model.CommentReply
import com.example.data.model.EpisodeStreamResponse
import com.example.data.model.LiveChatMessage
import com.example.data.model.SharedAnimeCard
import com.example.data.model.StreamServer
import com.example.ui.components.AnimeCommentThreadItem
import com.example.ui.components.AsyncPosterImage
import com.example.ui.components.CommentCardHeaderChip
import com.example.ui.components.CommentListSkeleton
import com.example.ui.components.CommentModeIconButtons
import com.example.ui.components.CommentNameRequiredDialog
import com.example.ui.components.CommentTabMode
import com.example.ui.components.EnhancedCommentComposer
import com.example.ui.components.LiveChatThreadItem
import com.example.ui.components.SfwGifPickerSheet
import com.example.ui.components.groupLiveChatThreads
import com.example.data.remote.comments.ProfanityFilter
import com.example.data.remote.comments.ReservedNameFilter
import com.example.ui.viewmodel.CommentsExtrasState
import com.example.util.NetworkUtils
import com.example.ui.theme.AniLabBorder
import com.example.ui.theme.AniLabButtonGray
import com.example.ui.theme.AniLabCard
import com.example.ui.theme.AniLabChipInactive
import com.example.ui.theme.AniLabFiller
import com.example.ui.theme.AniLabRed
import com.example.ui.theme.AniLabRedOpacity
import com.example.ui.theme.AniLabSurface
import com.example.ui.theme.AniLabTextMuted
import com.example.ui.theme.AniLabTextSecondary
import com.example.ui.viewmodel.PlayerAudioOption
import com.example.ui.viewmodel.PlayerSubtitleOption
import com.example.ui.viewmodel.PlayerVideoQualityOption

private val DrawerChipShape8 = RoundedCornerShape(8.dp)
private val DrawerChipShape7 = RoundedCornerShape(7.dp)
private val DrawerEpCardShape10 = RoundedCornerShape(10.dp)
private val DrawerTagShape4 = RoundedCornerShape(4.dp)
private val DrawerSavedGreen = Color(0xFF4CAF50)
private val DrawerSavedBadgeGreen = Color(0xFF2E7D32)
private val DrawerBackdropScrim = Color(0x99121318)
private val DrawerNormalScrimBrush = Brush.verticalGradient(
    colors = listOf(Color(0x33121318), Color(0xCC121318))
)
private val DrawerFillerScrimBrush = Brush.verticalGradient(
    colors = listOf(AniLabFiller.copy(alpha = 0.45f), AniLabFiller.copy(alpha = 0.88f))
)

enum class PlayerOverlayPanel {
    NONE,
    QUALITY_SETTINGS,
    SUBTITLES,
    SPEED,
    EPISODES,
    SUB_SYNC
}

/**
 * Compact right-sided Quality + Audio + Server selector drawer so options fit in landscape without scrolling.
 */
@Composable
fun PlayerQualityDrawer(
    qualityOptions: List<PlayerVideoQualityOption>,
    selectedQualityId: String,
    audioOptions: List<PlayerAudioOption>,
    servers: List<StreamServer>,
    selectedServer: StreamServer?,
    onSelectQuality: (PlayerVideoQualityOption) -> Unit,
    onSelectAudio: (PlayerAudioOption) -> Unit,
    onSelectServer: (StreamServer) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val qualityRows = remember(qualityOptions) { qualityOptions.chunked(2) }
    val audioRows = remember(audioOptions) { audioOptions.chunked(2) }
    val serverRows = remember(servers) { servers.chunked(2) }
    val listState = rememberLazyListState()
    val isTv = LocalIsTv.current
    val initialFocusRequester = remember { FocusRequester() }
    LaunchedEffect(isTv) {
        if (isTv) {
            delay(100L)
            runCatching { initialFocusRequester.requestFocus() }
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(DrawerBackdropScrim)
            .clickable(onClick = onDismiss)
    ) {
        Column(
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .width(276.dp)
                .fillMaxHeight()
                .focusGroup()
                .onPreviewKeyEvent { ev ->
                    if (isTv && ev.type == KeyEventType.KeyDown && (ev.key == Key.Back || ev.key == Key.Escape)) {
                        onDismiss()
                        true
                    } else false
                }
                .background(AniLabCard)
                .clickable(enabled = false) {}
                .padding(horizontal = 12.dp, vertical = 10.dp)
                .testTag("player_quality_drawer")
        ) {
            Text(
                text = "Quality & Audio",
                style = MaterialTheme.typography.titleMedium.copy(
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold
                ),
                color = Color.White
            )
            Spacer(modifier = Modifier.height(6.dp))
            LazyColumn(
                state = listState,
                verticalArrangement = Arrangement.spacedBy(5.dp),
                modifier = Modifier.weight(1f)
            ) {
                itemsIndexed(qualityRows, key = { index, row -> "q_${index}_" + row.joinToString("_") { it.id } }) { rowIdx, row ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        row.forEachIndexed { colIdx, quality ->
                            val selected = selectedQualityId == quality.id
                            val isFirst = rowIdx == 0 && colIdx == 0
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(if (isTv) 40.dp else 30.dp)
                                    .clip(DrawerChipShape8)
                                    .then(if (isFirst && isTv) Modifier.focusRequester(initialFocusRequester) else Modifier)
                                    .tvFocusGlow(shape = DrawerChipShape8, focusedScale = 1.05f)
                                    .background(if (selected) AniLabRed else AniLabChipInactive)
                                    .clickable {
                                        onSelectQuality(quality)
                                        onDismiss()
                                    }
                                    .padding(horizontal = 10.dp)
                                    .testTag("player_quality_${quality.id}"),
                                contentAlignment = Alignment.CenterStart
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = quality.label,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = Color.White,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                    if (selected) {
                                        Image(
                                            painter = painterResource(id = R.drawable.ic_tick_red),
                                            contentDescription = "Selected",
                                            modifier = Modifier.size(13.dp),
                                            colorFilter = ColorFilter.tint(Color.White)
                                        )
                                    }
                                }
                            }
                        }
                        if (row.size == 1) {
                            Spacer(modifier = Modifier.weight(1f))
                        }
                    }
                }

                if (audioOptions.isNotEmpty()) {
                    item {
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "Audio",
                            style = MaterialTheme.typography.labelLarge.copy(
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold
                            ),
                            color = AniLabTextSecondary
                        )
                    }
                    itemsIndexed(audioRows, key = { index, row -> "q_audio_row_${index}_" + row.joinToString("_") { it.id } }) { _, row ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            row.forEach { audio ->
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(if (isTv) 40.dp else 30.dp)
                                        .clip(DrawerChipShape8)
                                        .tvFocusGlow(shape = DrawerChipShape8, focusedScale = 1.05f)
                                        .background(if (audio.isSelected) AniLabRedOpacity else AniLabChipInactive)
                                        .border(
                                            1.dp,
                                            if (audio.isSelected) AniLabRed else Color.Transparent,
                                            DrawerChipShape8
                                        )
                                        .clickable {
                                            onSelectAudio(audio)
                                            onDismiss()
                                        }
                                        .padding(horizontal = 8.dp)
                                        .testTag("player_quality_audio_${audio.id}"),
                                    contentAlignment = Alignment.CenterStart
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = audio.label,
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = Color.White,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f)
                                        )
                                        if (audio.isSelected) {
                                            Image(
                                                painter = painterResource(id = R.drawable.ic_tick_red),
                                                contentDescription = "Selected",
                                                modifier = Modifier.size(12.dp)
                                            )
                                        }
                                    }
                                }
                            }
                            if (row.size == 1) {
                                Spacer(modifier = Modifier.weight(1f))
                            }
                        }
                    }
                }

                if (servers.isNotEmpty()) {
                    item {
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "Stream Server",
                            style = MaterialTheme.typography.labelLarge.copy(
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold
                            ),
                            color = AniLabTextSecondary
                        )
                    }
                    itemsIndexed(serverRows, key = { index, row -> "srv_row_${index}_" + row.joinToString("_") { it.id } }) { _, row ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            row.forEach { server ->
                                val selected = selectedServer?.id == server.id
                                val tag = when {
                                    server.kind.equals("ondemand", true) -> "On-demand"
                                    server.kind.equals("embed", true) || server.kind.equals("iframe", true) -> "Embed"
                                    else -> server.quality.ifBlank { "Ready" }
                                }
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(if (isTv) 46.dp else 34.dp)
                                        .clip(DrawerChipShape8)
                                        .tvFocusGlow(shape = DrawerChipShape8, focusedScale = 1.05f)
                                        .background(if (selected) AniLabRedOpacity else AniLabChipInactive)
                                        .border(
                                            1.dp,
                                            if (selected) AniLabRed else Color.Transparent,
                                            DrawerChipShape8
                                        )
                                        .clickable {
                                            onSelectServer(server)
                                            onDismiss()
                                        }
                                        .padding(horizontal = 8.dp)
                                        .testTag("player_server_${server.id}"),
                                    contentAlignment = Alignment.CenterStart
                                ) {
                                    Column {
                                        Text(
                                            text = server.name,
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = Color.White,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = "${server.audioType} • $tag",
                                            fontSize = 9.sp,
                                            color = AniLabTextSecondary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                            if (row.size == 1) {
                                Spacer(modifier = Modifier.weight(1f))
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Compact right-sided Subtitle & Audio track drawer in 2-column grid so tracks fit without scrolling.
 */
@Composable
fun PlayerSubtitleDrawer(
    subtitleOptions: List<PlayerSubtitleOption>,
    selectedSubtitleCode: String?,
    selectedEmbeddedSubId: String?,
    audioOptions: List<PlayerAudioOption>,
    subtitleDelaySeconds: Float,
    onSelectSubtitle: (PlayerSubtitleOption) -> Unit,
    onSelectAudio: (PlayerAudioOption) -> Unit,
    onOpenSubtitleDelay: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    selectedSubtitleId: String? = null
) {
    val subRows = remember(subtitleOptions) { subtitleOptions.chunked(2) }
    val showAudioSection = audioOptions.size >= 2 || audioOptions.any { !it.isServerTrack }
    val audioRows = remember(audioOptions) { audioOptions.chunked(2) }
    val listState = rememberLazyListState()
    val isTv = LocalIsTv.current
    val initialFocusRequester = remember { FocusRequester() }
    LaunchedEffect(isTv) {
        if (isTv) {
            delay(100L)
            runCatching { initialFocusRequester.requestFocus() }
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(DrawerBackdropScrim)
            .clickable(onClick = onDismiss)
    ) {
        Column(
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .width(292.dp)
                .fillMaxHeight()
                .focusGroup()
                .onPreviewKeyEvent { ev ->
                    if (isTv && ev.type == KeyEventType.KeyDown && (ev.key == Key.Back || ev.key == Key.Escape)) {
                        onDismiss()
                        true
                    } else false
                }
                .background(AniLabCard)
                .clickable(enabled = false) {}
                .padding(horizontal = 12.dp, vertical = 10.dp)
                .testTag("player_subtitle_drawer")
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Subtitles & Audio",
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold
                    ),
                    color = Color.White
                )
                Row(
                    modifier = Modifier
                        .height(26.dp)
                        .clip(DrawerChipShape8)
                        .background(AniLabChipInactive)
                        .border(1.dp, AniLabBorder, DrawerChipShape8)
                        .clickable { onOpenSubtitleDelay() }
                        .padding(horizontal = 8.dp)
                        .testTag("subtitle_sheet_delay_button"),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Delay ",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Color.White
                    )
                    Text(
                        text = "${if (subtitleDelaySeconds >= 0f) "+" else ""}${"%.1f".format(subtitleDelaySeconds)}s",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = AniLabRed
                    )
                }
            }
            Spacer(modifier = Modifier.height(6.dp))

            LazyColumn(
                state = listState,
                verticalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier.weight(1f)
            ) {
                item {
                    Text(
                        text = "Subtitles",
                        style = MaterialTheme.typography.labelLarge.copy(
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold
                        ),
                        color = AniLabTextSecondary
                    )
                    if (subtitleOptions.none { !it.isOff }) {
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = "No subtitle tracks from current servers yet.",
                            style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp),
                            color = AniLabTextMuted
                        )
                    }
                }

                itemsIndexed(subRows, key = { index, row -> "sub_row_${index}_" + row.joinToString("_") { it.id } }) { rowIdx, row ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        row.forEachIndexed { colIdx, sub ->
                            val selected = when {
                                sub.isOff -> selectedSubtitleCode == "OFF"
                                !selectedSubtitleId.isNullOrBlank() -> selectedSubtitleId == sub.id
                                sub.isEmbeddedTrack -> selectedEmbeddedSubId == sub.id
                                else -> false
                            }
                            val isFirst = rowIdx == 0 && colIdx == 0
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(if (isTv) 40.dp else 28.dp)
                                    .clip(DrawerChipShape7)
                                    .then(if (isFirst && isTv) Modifier.focusRequester(initialFocusRequester) else Modifier)
                                    .tvFocusGlow(shape = DrawerChipShape7, focusedScale = 1.05f)
                                    .background(if (selected) AniLabRed else AniLabChipInactive)
                                    .clickable {
                                        onSelectSubtitle(sub)
                                        onDismiss()
                                    }
                                    .padding(horizontal = 8.dp)
                                    .testTag("player_sub_${sub.id}"),
                                contentAlignment = Alignment.CenterStart
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = sub.label,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = Color.White,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                    if (selected) {
                                        Image(
                                            painter = painterResource(id = R.drawable.ic_tick_red),
                                            contentDescription = "Selected",
                                            modifier = Modifier.size(12.dp),
                                            colorFilter = ColorFilter.tint(Color.White)
                                        )
                                    }
                                }
                            }
                        }
                        if (row.size == 1) {
                            Spacer(modifier = Modifier.weight(1f))
                        }
                    }
                }

                if (showAudioSection) {
                    item {
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "Audio",
                            style = MaterialTheme.typography.labelLarge.copy(
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold
                            ),
                            color = AniLabTextSecondary
                        )
                    }
                    itemsIndexed(audioRows, key = { index, row -> "sub_audio_row_${index}_" + row.joinToString("_") { it.id } }) { _, row ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            row.forEach { audio ->
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(if (isTv) 40.dp else 28.dp)
                                        .clip(DrawerChipShape7)
                                        .tvFocusGlow(shape = DrawerChipShape7, focusedScale = 1.05f)
                                        .background(if (audio.isSelected) AniLabRedOpacity else AniLabChipInactive)
                                        .border(
                                            1.dp,
                                            if (audio.isSelected) AniLabRed else Color.Transparent,
                                            DrawerChipShape7
                                        )
                                        .clickable {
                                            onSelectAudio(audio)
                                            onDismiss()
                                        }
                                        .padding(horizontal = 8.dp)
                                        .testTag("player_sub_drawer_audio_${audio.id}"),
                                    contentAlignment = Alignment.CenterStart
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = audio.label,
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = Color.White,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f)
                                        )
                                        if (audio.isSelected) {
                                            Image(
                                                painter = painterResource(id = R.drawable.ic_tick_red),
                                                contentDescription = "Selected",
                                                modifier = Modifier.size(12.dp)
                                            )
                                        }
                                    }
                                }
                            }
                            if (row.size == 1) {
                                Spacer(modifier = Modifier.weight(1f))
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Compact AniLab Exo playback speed selection overlay
 */
@Composable
fun PlayerSpeedDrawer(
    currentSpeed: Float,
    onSelectSpeed: (Float) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val speedRows = remember { listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 2.0f).chunked(2) }
    val isTv = LocalIsTv.current
    val initialFocusRequester = remember { FocusRequester() }
    LaunchedEffect(isTv) {
        if (isTv) {
            delay(100L)
            runCatching { initialFocusRequester.requestFocus() }
        }
    }
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(DrawerBackdropScrim)
            .clickable(onClick = onDismiss)
    ) {
        Column(
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .width(236.dp)
                .fillMaxHeight()
                .focusGroup()
                .onPreviewKeyEvent { ev ->
                    if (isTv && ev.type == KeyEventType.KeyDown && (ev.key == Key.Back || ev.key == Key.Escape)) {
                        onDismiss()
                        true
                    } else false
                }
                .background(AniLabCard)
                .clickable(enabled = false) {}
                .padding(horizontal = 12.dp, vertical = 10.dp)
                .testTag("player_speed_drawer")
        ) {
            Text(
                text = "Playback speed",
                style = MaterialTheme.typography.titleMedium.copy(
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold
                ),
                color = Color.White
            )
            Spacer(modifier = Modifier.height(8.dp))
            LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                itemsIndexed(speedRows, key = { index, row -> "spd_${index}_" + row.joinToString("_") }) { _, row ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        row.forEach { speed ->
                            val selected = currentSpeed == speed
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(if (isTv) 42.dp else 32.dp)
                                    .clip(DrawerChipShape8)
                                    .then(if (selected && isTv) Modifier.focusRequester(initialFocusRequester) else Modifier)
                                    .tvFocusGlow(shape = DrawerChipShape8, focusedScale = 1.06f)
                                    .background(if (selected) AniLabRed else AniLabChipInactive)
                                    .clickable {
                                        onSelectSpeed(speed)
                                        onDismiss()
                                    }
                                    .padding(horizontal = 10.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = if (speed == 1.0f) "1.0x Normal" else "${speed}x",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = Color.White,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Matches AniLab activity_player.xml #layoutSubSync
 */
@Composable
fun PlayerSubtitleDelayOverlay(
    pendingDelaySeconds: Float,
    onAdjustDelay: (Float) -> Unit,
    onApply: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color(0x66121318))
            .clickable(onClick = onDismiss)
    ) {
        Column(
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .width(240.dp)
                .fillMaxHeight()
                .background(Color(0xCC121318))
                .clickable(enabled = false) {}
                .padding(horizontal = 24.dp, vertical = 24.dp)
                .testTag("player_sub_sync_overlay"),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = "Subtitle delay",
                style = MaterialTheme.typography.titleLarge.copy(
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold
                ),
                color = Color.White
            )
            Spacer(modifier = Modifier.height(22.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center
            ) {
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .clip(CircleShape)
                        .background(AniLabRed)
                        .clickable { onAdjustDelay(-0.5f) }
                        .testTag("player_sub_delay_minus"),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "−",
                        fontSize = 22.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color.White
                    )
                }
                Text(
                    text = "${if (pendingDelaySeconds >= 0f) "+" else ""}${"%.1f".format(pendingDelaySeconds)} s",
                    style = MaterialTheme.typography.titleLarge.copy(
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Bold
                    ),
                    color = Color.White,
                    modifier = Modifier.width(88.dp),
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center
                )
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .clip(CircleShape)
                        .background(AniLabRed)
                        .clickable { onAdjustDelay(0.5f) }
                        .testTag("player_sub_delay_plus"),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "+",
                        fontSize = 22.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color.White
                    )
                }
            }
            Spacer(modifier = Modifier.height(22.dp))
            Button(
                onClick = onApply,
                colors = ButtonDefaults.buttonColors(containerColor = AniLabRed, contentColor = Color.White),
                shape = RoundedCornerShape(10.dp),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 0.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(38.dp)
                    .testTag("player_sub_delay_apply")
            ) {
                Text("Apply", fontSize = 14.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}

/**
 * Matches AniLab activity_player.xml #recyclerChooseEpisode + item_select_episode.xml
 */
@Composable
fun PlayerEpisodesDrawer(
    stream: EpisodeStreamResponse,
    currentEpisodeNumber: Int,
    onSelectEpisode: (Int) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val totalEps = stream.totalAvailableEpisodes.coerceAtLeast(1)
    val episodeList = remember(totalEps, stream.downloadedEpisodeNumbers) {
        if (stream.downloadedEpisodeNumbers.isNotEmpty() && !NetworkUtils.isOnline(context)) {
            stream.downloadedEpisodeNumbers.sorted()
        } else {
            (1..totalEps).toList()
        }
    }
    val initialIndex = remember(currentEpisodeNumber, episodeList) {
        episodeList.indexOf(currentEpisodeNumber).coerceAtLeast(0)
    }
    val gridState = rememberLazyGridState(initialFirstVisibleItemIndex = initialIndex)
    val isTv = LocalIsTv.current
    val currentEpFocusRequester = remember { FocusRequester() }
    LaunchedEffect(isTv, currentEpisodeNumber) {
        if (isTv) {
            delay(120L)
            runCatching { currentEpFocusRequester.requestFocus() }
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(DrawerBackdropScrim)
            .clickable(onClick = onDismiss)
    ) {
        Column(
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .width(340.dp)
                .fillMaxHeight()
                .focusGroup()
                .onPreviewKeyEvent { ev ->
                    if (isTv && ev.type == KeyEventType.KeyDown && (ev.key == Key.Back || ev.key == Key.Escape)) {
                        onDismiss()
                        true
                    } else false
                }
                .background(AniLabCard)
                .clickable(enabled = false) {}
                .padding(16.dp)
                .testTag("player_episodes_drawer")
        ) {
            Text(
                text = "Episodes",
                style = MaterialTheme.typography.titleLarge.copy(
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold
                ),
                color = Color.White
            )
            Spacer(modifier = Modifier.height(12.dp))
            LazyVerticalGrid(
                state = gridState,
                columns = GridCells.Fixed(2),
                contentPadding = if (isTv) PaddingValues(horizontal = 6.dp, vertical = 8.dp) else PaddingValues(0.dp),
                verticalArrangement = Arrangement.spacedBy(if (isTv) 12.dp else 10.dp),
                horizontalArrangement = Arrangement.spacedBy(if (isTv) 12.dp else 10.dp)
            ) {
                gridItemsIndexed(
                    items = episodeList,
                    key = { index, epNum -> "ep_${epNum}_$index" },
                    contentType = { _, _ -> "drawer_ep_card" }
                ) { _, epNum ->
                    val selected = epNum == currentEpisodeNumber
                    val isFiller = epNum in stream.fillerEpisodes
                    val isSavedOffline = epNum in stream.downloadedEpisodeNumbers
                    Box(
                        modifier = Modifier
                            .height(if (isTv) 110.dp else 98.dp)
                            .then(if (selected && isTv) Modifier.focusRequester(currentEpFocusRequester) else Modifier)
                            .tvFocusGlow(
                                shape = DrawerEpCardShape10,
                                glowColor = AniLabRed,
                                focusedScale = 1.07f,
                                borderWidth = 3.5.dp
                            )
                            .clip(DrawerEpCardShape10)
                            .background(if (isFiller && !selected) AniLabFiller else AniLabChipInactive)
                            .then(
                                when {
                                    selected -> Modifier.border(2.dp, AniLabRed, DrawerEpCardShape10)
                                    isSavedOffline -> Modifier.border(1.5.dp, DrawerSavedGreen, DrawerEpCardShape10)
                                    isFiller -> Modifier.border(2.dp, AniLabFiller, DrawerEpCardShape10)
                                    else -> Modifier
                                }
                            )
                            .clickable {
                                onSelectEpisode(epNum)
                                onDismiss()
                            }
                            .testTag("drawer_ep_$epNum")
                    ) {
                        val epFallback = remember(stream.animeId) {
                            com.example.ui.components.PosterResolver.peekHomeCardPoster(stream.animeId)
                                ?: com.example.ui.components.PosterResolver.peekLastPoster(stream.animeId)
                        }
                        AsyncPosterImage(
                            posterKeyOrUrl = stream.posterKey.ifBlank { epFallback.orEmpty() },
                            fallbackKeyOrUrl = epFallback,
                            contentDescription = "Episode $epNum",
                            modifier = Modifier
                                .fillMaxSize()
                                .drawWithContent {
                                    drawContent()
                                    drawRect(
                                        brush = if (isFiller && !selected) DrawerFillerScrimBrush else DrawerNormalScrimBrush
                                    )
                                },
                            targetWidthPx = 280,
                            targetHeightPx = 170,
                            contentScale = ContentScale.Crop
                        )
                        if (selected) {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .background(Color(0x55121318)),
                                contentAlignment = Alignment.Center
                            ) {
                                Image(
                                    painter = painterResource(id = R.drawable.ic_tick_red),
                                    contentDescription = "Playing",
                                    modifier = Modifier.size(34.dp)
                                )
                            }
                        } else if (isSavedOffline) {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .padding(6.dp)
                                    .clip(DrawerTagShape4)
                                    .background(DrawerSavedBadgeGreen)
                                    .padding(horizontal = 6.dp, vertical = 2.dp)
                            ) {
                                Text(
                                    text = "SAVED",
                                    fontSize = 9.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = Color.White
                                )
                            }
                        } else if (isFiller) {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .padding(6.dp)
                                    .clip(DrawerTagShape4)
                                    .background(AniLabFiller)
                                    .padding(horizontal = 6.dp, vertical = 2.dp)
                            ) {
                                Text(
                                    text = "FILLER",
                                    fontSize = 9.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = Color.White
                                )
                            }
                        }
                        Text(
                            text = "Ep $epNum",
                            style = MaterialTheme.typography.labelLarge.copy(
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold
                            ),
                            color = Color.White,
                            modifier = Modifier
                                .align(Alignment.BottomStart)
                                .padding(horizontal = 8.dp, vertical = 6.dp)
                        )
                    }
                }
            }
        }
    }
}

/**
 * Matches AniLab fragment_comment.xml + item_comment.xml + item_reply_comment.xml + bottom_sheet_action_comment.xml
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlayerCommentsOverlay(
    comments: List<AnimeComment>,
    likedCommentIds: Set<String>,
    likedReplyIds: Set<String>,
    ownCommentIds: Set<String>,
    ownReplyIds: Set<String>,
    commentsExtras: CommentsExtrasState,
    currentAnimeCard: SharedAnimeCard,
    onClose: () -> Unit,
    onSelectMode: (CommentTabMode) -> Unit,
    onSendComment: (content: String, gifUrl: String?, parentCommentId: String?, replyToAuthor: String?) -> Unit,
    onSendLiveMessage: (content: String, gifUrl: String?, replyTo: LiveChatMessage?, attachAnimeCard: SharedAnimeCard?) -> Unit,
    onLikeComment: (String) -> Unit,
    onLikeReply: (parentCommentId: String, replyId: String) -> Unit,
    onDeleteComment: (String) -> Unit,
    onDeleteReply: (parentCommentId: String, replyId: String) -> Unit,
    onReportComment: (String) -> Unit,
    onToggleLiveLike: (String) -> Unit,
    onDeleteLiveMessage: (String) -> Unit,
    onLoadGifs: (String) -> Unit,
    onClearError: () -> Unit,
    onAnimeCardClick: (String) -> Unit,
    onSaveDisplayName: (name: String, onSaved: () -> Unit) -> Unit = { _, _ -> },
    onInputFocusChanged: (Boolean) -> Unit = {},
    modifier: Modifier = Modifier
) {
    var draft by remember { mutableStateOf("") }
    var selectedGifUrl by remember { mutableStateOf<String?>(null) }
    var attachAnimeEnabled by remember { mutableStateOf(false) }
    var replyToLive by remember { mutableStateOf<LiveChatMessage?>(null) }
    var replyToAnime by remember { mutableStateOf<Pair<String, String>?>(null) }
    var showGifPicker by remember { mutableStateOf(false) }
    var showNameRequiredDialog by remember { mutableStateOf(false) }
    val commentsListState = rememberLazyListState()
    val isLive = commentsExtras.commentMode == CommentTabMode.LIVE

    val top5CommentIds = remember(comments) {
        comments
            .filter { it.likes > 0 }
            .sortedWith(compareByDescending<AnimeComment> { it.likes }.thenByDescending { it.createdAtMs })
            .take(5)
            .map { it.id }
            .toSet()
    }

    androidx.compose.runtime.LaunchedEffect(commentsExtras.isGifAllow) {
        if (!commentsExtras.isGifAllow) {
            selectedGifUrl = null
            showGifPicker = false
        }
    }

    androidx.compose.runtime.LaunchedEffect(commentsExtras.commentPostSuccessNonce) {
        if (commentsExtras.commentPostSuccessNonce > 0) {
            runCatching { commentsListState.animateScrollToItem(0) }
        }
    }

    fun dispatchCurrentSend() {
        val hasProfanity = draft.trim().isNotEmpty() && ProfanityFilter.containsProfanity(draft)
        if (isLive) {
            onSendLiveMessage(
                draft,
                if (commentsExtras.isGifAllow) selectedGifUrl else null,
                replyToLive,
                if (attachAnimeEnabled) currentAnimeCard else null
            )
            if (!hasProfanity) replyToLive = null
        } else {
            onSendComment(
                draft,
                if (commentsExtras.isGifAllow) selectedGifUrl else null,
                replyToAnime?.first,
                replyToAnime?.second
            )
            if (!hasProfanity) replyToAnime = null
        }
        if (!hasProfanity) {
            draft = ""
            selectedGifUrl = null
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(AniLabSurface)
            .navigationBarsPadding()
            .imePadding()
            .testTag("player_comments_panel")
    ) {
        // Header: [Back] [Title] [Space] [Live icon] [This Anime icon] [Close]
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 4.dp, end = 4.dp, top = 2.dp, bottom = 2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(
                onClick = onClose,
                modifier = Modifier.testTag("player_comments_back")
            ) {
                Image(
                    painter = painterResource(id = R.drawable.ic_back),
                    contentDescription = "Back",
                    modifier = Modifier.size(20.dp)
                )
            }
            Text(
                text = if (isLive) "Live Chat" else "Comments (${maxOf(commentsExtras.totalCommentsCount, comments.size)})",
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
                    onSelectMode(mode)
                }
            )
            IconButton(
                onClick = onClose,
                modifier = Modifier.testTag("player_comments_close")
            ) {
                Image(
                    painter = painterResource(id = R.drawable.ic_clear),
                    contentDescription = "Close comments",
                    modifier = Modifier.size(16.dp),
                    colorFilter = ColorFilter.tint(Color.White)
                )
            }
        }

        LazyColumn(
            state = commentsListState,
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (isLive) {
                if (commentsExtras.isLiveHistoryLoading && commentsExtras.liveMessages.isEmpty()) {
                    item(key = "player_live_skeleton") {
                        CommentListSkeleton(
                            count = 5,
                            modifier = Modifier.padding(vertical = 8.dp, horizontal = 4.dp)
                        )
                    }
                } else if (commentsExtras.liveMessages.isEmpty()) {
                    item(key = "player_live_empty") {
                        Text(
                            text = "No live messages yet. Say hi or share what you're watching!",
                            style = MaterialTheme.typography.bodyMedium,
                            color = AniLabTextMuted,
                            modifier = Modifier.padding(vertical = 18.dp, horizontal = 8.dp)
                        )
                    }
                } else {
                    val liveThreads = groupLiveChatThreads(commentsExtras.liveMessages)
                    itemsIndexed(
                        liveThreads,
                        key = { index, thread -> "plive_${thread.root.id}_$index" }
                    ) { _, thread ->
                        LiveChatThreadItem(
                            thread = thread,
                            likedIds = commentsExtras.likedLiveIds,
                            ownIds = commentsExtras.ownLiveIds,
                            currentUserId = commentsExtras.currentUserId,
                            onToggleLike = onToggleLiveLike,
                            onReply = { replyToLive = it },
                            onDelete = onDeleteLiveMessage,
                            onAnimeCardClick = onAnimeCardClick
                        )
                    }
                }
            } else {
                if (commentsExtras.isAnimeCommentsLoading && comments.isEmpty()) {
                    item(key = "player_comments_skeleton") {
                        CommentListSkeleton(
                            count = 5,
                            modifier = Modifier.padding(vertical = 8.dp, horizontal = 4.dp)
                        )
                    }
                } else if (comments.isEmpty()) {
                    item(key = "player_comments_empty") {
                        Text(
                            text = "Be the first to comment on ${currentAnimeCard.title}.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = AniLabTextMuted,
                            modifier = Modifier.padding(vertical = 18.dp, horizontal = 8.dp)
                        )
                    }
                } else {
                    itemsIndexed(
                        comments,
                        key = { index, comment -> "pcmt_${comment.id}_$index" }
                    ) { _, comment ->
                        val isLiked = comment.id in likedCommentIds
                        val isOwn = comment.id in ownCommentIds ||
                            comment.author == "You" ||
                            (commentsExtras.currentUserId.isNotBlank() && comment.userId == commentsExtras.currentUserId)
                        AnimeCommentThreadItem(
                            comment = comment,
                            isLiked = isLiked,
                            isOwn = isOwn,
                            likedReplyIds = likedReplyIds,
                            ownReplyIds = ownReplyIds,
                            isTopPinned = comment.id in top5CommentIds,
                            onToggleLike = { onLikeComment(comment.id) },
                            onReply = { parentId, author -> replyToAnime = parentId to author },
                            onDelete = { onDeleteComment(comment.id) },
                            onReport = { onReportComment(comment.id) },
                            onToggleReplyLike = { replyId -> onLikeReply(comment.id, replyId) },
                            onDeleteReply = { replyId -> onDeleteReply(comment.id, replyId) }
                        )
                    }
                }
            }
        }

        Surface(
            color = AniLabSurface,
            modifier = Modifier.fillMaxWidth()
        ) {
            EnhancedCommentComposer(
                draft = draft,
                onDraftChange = {
                    draft = it
                    if (commentsExtras.statusError != null) onClearError()
                },
                placeholder = if (isLive) "Chat live with everyone..." else "Add a comment...",
                isLiveMode = isLive,
                attachAnimeEnabled = attachAnimeEnabled,
                onToggleAttachAnime = { attachAnimeEnabled = !attachAnimeEnabled },
                currentAnimeCard = currentAnimeCard,
                selectedGifUrl = selectedGifUrl,
                onClearGif = { selectedGifUrl = null },
                onOpenGifPicker = {
                    showGifPicker = true
                    if (commentsExtras.gifPicker.gifs.isEmpty()) {
                        onLoadGifs("")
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
                onInputFocusChanged = onInputFocusChanged,
                onSend = {
                    val hasContent = draft.trim().isNotEmpty() ||
                        (commentsExtras.isGifAllow && !selectedGifUrl.isNullOrBlank())
                    if (!hasContent) return@EnhancedCommentComposer
                    val needsName = ReservedNameFilter.isPlaceholderOrEmpty(commentsExtras.profileDisplayName) ||
                        ReservedNameFilter.isReserved(commentsExtras.profileDisplayName)
                    if (needsName) {
                        showNameRequiredDialog = true
                        return@EnhancedCommentComposer
                    }
                    dispatchCurrentSend()
                },
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
            )
        }
    }

    if (showNameRequiredDialog) {
        CommentNameRequiredDialog(
            initialName = commentsExtras.profileDisplayName,
            onSave = { validName ->
                showNameRequiredDialog = false
                onSaveDisplayName(validName) {
                    dispatchCurrentSend()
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
            onSearch = { q -> onLoadGifs(q) },
            onPickGif = { url ->
                selectedGifUrl = url
                showGifPicker = false
            },
            onDismiss = { showGifPicker = false },
            showBranding = commentsExtras.showBranding
        )
    }
}
